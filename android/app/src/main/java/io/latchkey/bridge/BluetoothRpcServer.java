package io.latchkey.bridge;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Secure RFCOMM listener for paired Latchkey peers. */
final class BluetoothRpcServer implements Runnable, Closeable {
    interface Listener {
        void onState(String state);
    }

    private static final int SOCKET_TIMEOUT_MS = 130000;
    private static final int MAX_RPC_BODY = BtFrames.MAX_FRAME - 67;
    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "latchkey-bt-timeout");
                    thread.setDaemon(true);
                    return thread;
                }
            });

    private final Context context;
    private final RpcHandler handler;
    private final Listener listener;
    private final BluetoothServerSocket server;
    private final ThreadPoolExecutor workers;
    private final Set<BluetoothSocket> active = ConcurrentHashMap.newKeySet();
    private volatile boolean running = true;

    boolean isAlive() {
        return running;
    }

    BluetoothRpcServer(Context context, BluetoothAdapter adapter,
                       RpcHandler handler, Listener listener) throws IOException {
        this.context = context.getApplicationContext();
        this.handler = handler;
        this.listener = listener;
        this.server = adapter.listenUsingRfcommWithServiceRecord(
                "Latchkey", BluetoothClient.SERVICE_UUID);
        this.workers = new ThreadPoolExecutor(2, 4, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(8),
                new NamedThreads("latchkey-bt-rpc-"),
                new ThreadPoolExecutor.AbortPolicy());
    }

    @Override
    public void run() {
        state("listening");
        EventLog.info("bluetooth", "listening", "listening for secure RFCOMM");
        while (running) {
            try {
                final BluetoothSocket socket = server.accept();
                if (socket == null) break;
                active.add(socket);
                EventLog.info("bluetooth", "bt_accept", "accepted RFCOMM socket");
                try {
                    workers.execute(new Runnable() {
                        @Override
                        public void run() {
                            handle(socket);
                        }
                    });
                } catch (RejectedExecutionException e) {
                    active.remove(socket);
                    closeQuietly(socket);
                }
            } catch (IOException e) {
                if (running) EventLog.warn("bluetooth", "accept-failed", "accept failed");
                break;
            } catch (SecurityException e) {
                if (running) {
                    EventLog.warn("bluetooth", "accept-denied", "accept permission denied");
                }
                break;
            }
        }
        running = false;
        state("stopped");
        EventLog.info("bluetooth", "stopped", "Bluetooth listener stopped");
    }

    private void handle(BluetoothSocket socket) {
        final ScheduledFuture<?> timeout = closeAfter(socket, SOCKET_TIMEOUT_MS);
        try (BluetoothSocket ignored = socket) {
            String address;
            BluetoothDevice device;
            try {
                device = socket.getRemoteDevice();
                address = BtBindingStore.normalize(device.getAddress());
            } catch (SecurityException e) {
                sendError(socket, "bt_permission", "bluetooth permission missing");
                return;
            }
            int bondState;
            try {
                bondState = device.getBondState();
            } catch (SecurityException e) {
                sendError(socket, "bt_permission", "bluetooth permission missing");
                return;
            }
            if (bondState != BluetoothDevice.BOND_BONDED) {
                sendError(socket, "bt_not_bonded", "device is not bonded");
                return;
            }

            InputStream in = new BufferedInputStream(socket.getInputStream(), 8192);
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 8192);
            BtFrames.Frame frame;
            try {
                frame = BtFrames.read(in, -1);
            } catch (BtFrames.ProtocolException e) {
                sendError(out, e.code, "invalid frame");
                return;
            } catch (IOException e) {
                EventLog.warn("bluetooth", "bt_read_failed",
                        "RFCOMM frame read failed from " + address + " (" + e.toString() + ")");
                return;
            }

            if (frame.kind == BtFrames.PAIR_REQUEST) {
                handlePair(out, device, address, frame.payload);
            } else if (frame.kind == BtFrames.RPC_REQUEST) {
                handleRpc(out, address, frame.payload);
            } else {
                sendError(out, "bad_frame", "unexpected frame kind");
            }
        } catch (IOException ignored) {
        } finally {
            timeout.cancel(false);
            active.remove(socket);
            closeQuietly(socket);
        }
    }

    private void handlePair(OutputStream out, BluetoothDevice device,
                            String address, byte[] payload) {
        if (payload.length > 8192) {
            try {
                sendPairError(out, "bad_request", "pairing request too large");
            } catch (IOException ignored) {
            }
            return;
        }
        try {
            JSONObject request = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            if (request.optInt("v", 0) != 1
                    || !"bluetooth".equals(request.optString("scope", ""))) {
                sendPairError(out, "bad_request", "unsupported pairing request");
                return;
            }
            String clientId = request.optString("clientId", "");
            String clientName = request.optString("clientName", "android");
            String appVersion = request.optString("appVersion", "");
            if (!clientId.matches("[a-f0-9]{16,64}")) {
                sendPairError(out, "bad_client", "invalid client id");
                return;
            }

            String deviceName;
            try {
                deviceName = device.getName();
            } catch (SecurityException e) {
                deviceName = "Bluetooth device";
            }
            BluetoothPairing.Decision decision = BluetoothPairing.request(
                    context, address, deviceName, clientId, clientName, appVersion);
            if (!decision.allowed) {
                sendPairError(out, decision.code, "pairing was not approved");
                return;
            }

            PairStore.Issued issued = PairStore.issue(context, clientId, clientName);
            byte[] key = issued.key;
            try {
                BtBindingStore.put(context, clientId, address);
                JSONObject response = Json.obj();
                Json.put(response, "v", 1);
                Json.put(response, "ok", true);
                Json.put(response, "key", Crypto.encodeKey(key));
                Json.put(response, "fingerprint", issued.fingerprint);
                JSONObject server = Json.obj();
                String model = android.os.Build.MODEL;
                Json.put(server, "name",
                        model == null || model.length() == 0 ? "Latchkey" : model);
                Json.put(server, "appVersion", ServerRuntime.VERSION);
                Json.put(response, "server", server);
                BtFrames.write(out, BtFrames.PAIR_RESPONSE,
                        response.toString().getBytes(StandardCharsets.UTF_8));
                JSONObject event = Json.obj();
                Json.put(event, "client", clientId);
                Json.put(event, "name", clientName);
                Json.put(event, "address", address);
                EventLog.info("bluetooth", "bt_pair_success",
                        "paired Bluetooth client " + clientName, event);
            } finally {
                Arrays.fill(key, (byte) 0);
            }
        } catch (PairStore.TooManyClientsException e) {
            try {
                sendPairError(out, "too_many_clients", "the paired-client limit was reached");
            } catch (IOException ignored) {
            }
        } catch (JSONException e) {
            try {
                sendPairError(out, "bad_request", "invalid pairing request");
            } catch (IOException ignored) {
            }
        } catch (IOException e) {
            EventLog.warn("bluetooth", "pairing-failed", "pairing response failed");
        } catch (Exception e) {
            EventLog.error("bluetooth", "pairing-error", "could not pair Bluetooth client");
            try {
                sendPairError(out, "pairing_failed", "pairing failed");
            } catch (IOException ignored) {
            }
        }
    }

    private void handleRpc(OutputStream out, String address, byte[] payload) {
        try {
            if (payload.length < 3) {
                sendError(out, "bad_frame", "truncated rpc request");
                return;
            }
            int idLength = ((payload[0] & 0xff) << 8) | (payload[1] & 0xff);
            if (idLength < 16 || idLength > 64 || payload.length < 2 + idLength) {
                sendError(out, "bad_frame", "invalid client id");
                return;
            }
            String clientId = new String(payload, 2, idLength, StandardCharsets.US_ASCII);
            if (!clientId.matches("[a-f0-9]{16,64}")) {
                sendError(out, "bad_frame", "invalid client id");
                return;
            }
            int bodyLength = payload.length - 2 - idLength;
            if (bodyLength <= 0 || bodyLength > MAX_RPC_BODY) {
                sendError(out, "bad_frame", "invalid rpc body");
                return;
            }
            String bound = BtBindingStore.get(context, clientId);
            if (bound == null || !bound.equals(address)) {
                JSONObject event = Json.obj();
                Json.put(event, "client", clientId);
                Json.put(event, "address", address);
                EventLog.warn("bluetooth", "address-mismatch",
                        "Bluetooth client key is bound to another device", event);
                sendError(out, "bt_address_mismatch",
                        "client key is bound to another device");
                return;
            }

            byte[] body = new byte[bodyLength];
            System.arraycopy(payload, 2 + idLength, body, 0, bodyLength);
            byte[] response;
            try {
                response = handler.handleBluetooth(body, clientId).body;
            } catch (RpcHandler.AuthException e) {
                sendError(out, "remote_unauthorized", "unauthorized");
                return;
            }
            BtFrames.write(out, BtFrames.RPC_RESPONSE, response);
        } catch (BtFrames.ProtocolException e) {
            try {
                sendError(out, e.code, "invalid frame");
            } catch (IOException ignored) {
            }
        } catch (IOException e) {
            EventLog.warn("bluetooth", "rpc-response-failed", "RPC response failed");
        }
    }

    private static void sendPairError(OutputStream out, String code, String message)
            throws IOException {
        JSONObject body = Json.obj();
        Json.put(body, "ok", false);
        Json.put(body, "code", code);
        Json.put(body, "error", message);
        BtFrames.write(out, BtFrames.PAIR_RESPONSE,
                body.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void sendError(BluetoothSocket socket, String code, String message) {
        try {
            sendError(socket.getOutputStream(), code, message);
        } catch (IOException ignored) {
        } catch (SecurityException ignored) {
        }
    }

    private static void sendError(OutputStream out, String code, String message)
            throws IOException {
        JSONObject body = Json.obj();
        Json.put(body, "ok", false);
        Json.put(body, "code", code);
        Json.put(body, "error", message);
        BtFrames.write(out, BtFrames.ERROR, body.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void state(String value) {
        if (listener == null) return;
        try {
            listener.onState(value);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void close() {
        running = false;
        try {
            server.close();
        } catch (IOException ignored) {
        }
        for (BluetoothSocket socket : active) closeQuietly(socket);
        active.clear();
        workers.shutdownNow();
    }

    private static ScheduledFuture<?> closeAfter(final BluetoothSocket socket, long millis) {
        return TIMER.schedule(new Runnable() {
            @Override
            public void run() {
                closeQuietly(socket);
            }
        }, millis, TimeUnit.MILLISECONDS);
    }

    private static void closeQuietly(BluetoothSocket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static final class NamedThreads implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger counter = new AtomicInteger();

        NamedThreads(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
