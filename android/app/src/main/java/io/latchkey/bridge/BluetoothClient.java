package io.latchkey.bridge;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Minimal RFCOMM client used to pair with another Latchkey phone. */
final class BluetoothClient {
    static final UUID SERVICE_UUID =
            UUID.fromString("5f3a1c2e-8b4d-4c7a-9e6f-2d1b0a9c8e71");
    static final int CONNECT_TIMEOUT_MS = 30000;
    static final int PAIR_TIMEOUT_MS = 75000;
    static final int RPC_TIMEOUT_MS = 120000;

    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "latchkey-bt-client-timeout");
                thread.setDaemon(true);
                return thread;
            });

    private BluetoothClient() {
    }

    static final class PairingException extends Exception {
        private static final long serialVersionUID = 1L;
        final String code;

        PairingException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    static JSONObject requestPairing(BluetoothAdapter adapter, String address,
                                     String clientId, String clientName, String appVersion)
            throws IOException, PairingException {
        BluetoothSocket socket = null;
        boolean connected = false;
        AtomicBoolean timedOut = new AtomicBoolean(false);
        ScheduledFuture<?> timeout = null;
        try {
            if (adapter == null || !adapter.isEnabled()) {
                throw new PairingException("bt_off", "turn bluetooth on");
            }
            if (adapter.isDiscovering()) adapter.cancelDiscovery();
            BluetoothDevice device = adapter.getRemoteDevice(address);
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID);
            timeout = closeAfter(socket, CONNECT_TIMEOUT_MS, timedOut);
            socket.connect();
            connected = true;
            EventLog.info("bluetooth", "pair_connect_ok",
                    "RFCOMM connected for " + clientId + " at " + address);
            timeout.cancel(false);
            timeout = closeAfter(socket, PAIR_TIMEOUT_MS, timedOut);
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 8192);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 8192);

            JSONObject request = new JSONObject();
            request.put("v", 1);
            request.put("scope", "bluetooth");
            request.put("clientId", clientId);
            request.put("clientName", clientName);
            request.put("appVersion", appVersion);
            BtFrames.write(out, BtFrames.PAIR_REQUEST,
                    request.toString().getBytes(StandardCharsets.UTF_8));
            EventLog.info("bluetooth", "pair_request_sent",
                    "pair request written for " + clientId);

            BtFrames.Frame frame = BtFrames.read(in, -1);
            EventLog.info("bluetooth", "pair_frame",
                    "pair response frame " + frame.kind + " for " + clientId);
            if (frame.kind == BtFrames.ERROR) {
                throw error(frame.payload);
            }
            if (frame.kind != BtFrames.PAIR_RESPONSE) {
                throw new PairingException("bad_frame", "unexpected pairing response");
            }
            JSONObject response = new JSONObject(
                    new String(frame.payload, StandardCharsets.UTF_8));
            if (!response.optBoolean("ok", false)) {
                throw new PairingException(
                        response.optString("code", "pairing_denied"),
                        response.optString("error", "pairing denied"));
            }
            EventLog.info("bluetooth", "pair_response_ok",
                    "pair response accepted for " + clientId);
            return response;
        } catch (SecurityException e) {
            throw new PairingException("bt_permission", "bluetooth permission missing");
        } catch (JSONException e) {
            throw new PairingException("bad_frame", "invalid pairing response");
        } catch (BtFrames.ProtocolException e) {
            throw new PairingException(e.code, e.getMessage());
        } catch (IOException e) {
            if (!connected) {
                throw new PairingException("remote_offline", "could not reach the other phone");
            }
            if (timedOut.get()) {
                throw new PairingException("pairing_timeout", "pairing timed out");
            }
            EventLog.warn("bluetooth", "pair_io",
                    "pairing IO failed for " + clientId + " at " + address
                            + " (" + e.getClass().getSimpleName() + ")");
            throw new PairingException("io_error", "pairing connection failed");
        } finally {
            if (timeout != null) timeout.cancel(false);
            closeQuietly(socket);
        }
    }

    static JSONObject rpc(BluetoothAdapter adapter, String address, byte[] key,
                          String clientId, JSONObject request) throws PairingException {
        return rpc(adapter, address, key, clientId, request, CONNECT_TIMEOUT_MS, RPC_TIMEOUT_MS);
    }

    static JSONObject rpc(BluetoothAdapter adapter, String address, byte[] key,
                          String clientId, JSONObject request, int connectMs, int rpcMs)
            throws PairingException {
        if (clientId == null || !clientId.matches("[a-f0-9]{16,64}")) {
            throw new PairingException("remote_unauthorized", "invalid Bluetooth client");
        }
        if (key == null || key.length != Crypto.KEY_BYTES) {
            throw new PairingException("remote_unauthorized", "missing Bluetooth peer key");
        }
        String requestId = request.optString("id", "");
        if (requestId.length() < 8) {
            throw new PairingException("bad_request", "missing request id");
        }
        byte[] aad = ("LATCHKEY/1|client:" + clientId).getBytes(StandardCharsets.UTF_8);
        byte[] ciphertext;
        try {
            ciphertext = Crypto.encrypt(key, aad,
                    request.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new PairingException("encrypt_failed", "could not encrypt the request");
        }
        BluetoothSocket socket = null;
        boolean connected = false;
        AtomicBoolean timedOut = new AtomicBoolean(false);
        ScheduledFuture<?> timeout = null;
        try {
            if (adapter == null || !adapter.isEnabled()) {
                throw new PairingException("bt_off", "turn bluetooth on");
            }
            if (adapter.isDiscovering()) adapter.cancelDiscovery();
            BluetoothDevice device = adapter.getRemoteDevice(address);
            socket = device.createRfcommSocketToServiceRecord(SERVICE_UUID);
            timeout = closeAfter(socket, connectMs, timedOut);
            socket.connect();
            connected = true;
            timeout.cancel(false);
            timeout = closeAfter(socket, rpcMs, timedOut);

            byte[] idBytes = clientId.getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            payload.write((idBytes.length >>> 8) & 0xff);
            payload.write(idBytes.length & 0xff);
            payload.write(idBytes);
            payload.write(ciphertext);
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 8192);
            BtFrames.write(out, BtFrames.RPC_REQUEST, payload.toByteArray());

            InputStream in = new BufferedInputStream(socket.getInputStream(), 8192);
            BtFrames.Frame frame = BtFrames.read(in, -1);
            if (frame.kind == BtFrames.ERROR) {
                throw error(frame.payload);
            }
            if (frame.kind != BtFrames.RPC_RESPONSE) {
                throw new PairingException("bad_frame", "unexpected RPC response");
            }
            byte[] plaintext;
            try {
                plaintext = Crypto.decrypt(key, aad, frame.payload);
            } catch (Exception e) {
                throw new PairingException("remote_unauthorized", "remote rejected the key");
            }
            JSONObject response = new JSONObject(new String(plaintext, StandardCharsets.UTF_8));
            String responseId = response.optString("id", "");
            if (responseId.length() > 0 && !responseId.equals(requestId)) {
                throw new PairingException("response_mismatch", "response id mismatch");
            }
            if (!response.optBoolean("ok", false)) {
                throw new PairingException(response.optString("code", "remote_error"),
                        response.optString("error", "remote request failed"));
            }
            return response;
        } catch (SecurityException e) {
            throw new PairingException("bt_permission", "bluetooth permission missing");
        } catch (JSONException e) {
            throw new PairingException("bad_response", "invalid RPC response");
        } catch (BtFrames.ProtocolException e) {
            throw new PairingException(e.code, e.getMessage());
        } catch (IOException e) {
            if (!connected) {
                throw new PairingException("remote_offline", "could not reach the other phone");
            }
            if (timedOut.get()) {
                throw new PairingException("rpc_timeout", "Bluetooth request timed out");
            }
            throw new PairingException("io_error", "Bluetooth request failed");
        } finally {
            if (timeout != null) timeout.cancel(false);
            closeQuietly(socket);
        }
    }

    private static PairingException error(byte[] payload) {
        String code = "io_error";
        String message = "bluetooth transport error";
        try {
            JSONObject value = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            code = value.optString("code", code);
            message = value.optString("error", message);
        } catch (JSONException ignored) {
        }
        return new PairingException(code, message);
    }

    private static ScheduledFuture<?> closeAfter(final BluetoothSocket socket, long millis,
                                                 final AtomicBoolean fired) {
        return TIMER.schedule(() -> {
            fired.set(true);
            closeQuietly(socket);
        }, millis, TimeUnit.MILLISECONDS);
    }

    private static void closeQuietly(BluetoothSocket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
