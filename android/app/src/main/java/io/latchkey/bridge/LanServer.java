package io.latchkey.bridge;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

final class LanServer implements Runnable {
    private final Context context;
    private final RpcHandler handler;
    private final LanNetwork.Candidate candidate;
    private final LanIdentity.TlsIdentity tls;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final Semaphore slots = new Semaphore(12);
    private final Set<Socket> sockets =
            Collections.synchronizedSet(new HashSet<Socket>());

    private volatile boolean running;
    private SSLServerSocket serverSocket;
    private Thread acceptThread;

    LanServer(Context context, RpcHandler handler, LanNetwork.Candidate candidate,
              LanIdentity.TlsIdentity tls) {
        this.context = context;
        this.handler = handler;
        this.candidate = candidate;
        this.tls = tls;
    }

    void start() throws LanException {
        try {
            SSLContext context = LanTls.serverContext(tls);
            SSLServerSocket socket = LanTls.serverSocket(LanNetwork.LAN_PORT,
                    candidate.address, context);
            socket.setSoTimeout(1000);
            serverSocket = socket;
            running = true;
            acceptThread = new Thread(this, "LanServer-accept");
            acceptThread.start();
            JSONObject startData = Json.obj();
            Json.put(startData, "interface", candidate.iface);
            Json.put(startData, "address", candidate.hostAddress());
            Json.put(startData, "prefix", candidate.prefix);
            Json.put(startData, "protocols",
                    LanTls.joinProtocols(socket.getEnabledProtocols()));
            Json.put(startData, "needClientAuth", socket.getNeedClientAuth());
            Json.put(startData, "wantClientAuth", socket.getWantClientAuth());
            EventLog.info("lan", "start", "listening on " + candidate.hostAddress()
                    + ":" + LanNetwork.LAN_PORT, startData);
            // Startup self-check (Dec 2026): one loopback handshake proves
            // the listener serves TLS before any peer pairs. Result is
            // logged so "did LAN ever work?" is answerable from logs alone.
            // MUST run off the main thread (123 bug: NetworkOnMainThread-
            // Exception made every startup probe report FAILED spuriously).
            final Context probeContext = this.context;
            final LanNetwork.Candidate probeCandidate = candidate;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    // Give the accept loop a moment to enter accept().
                    try {
                        Thread.sleep(150L);
                    } catch (InterruptedException ignored) {
                    }
                    String probeResult = LanTlsProbe.probe(probeContext, probeCandidate);
                    EventLog.info("lan", "start-probe",
                            "startup handshake "
                                    + (probeResult.startsWith("ok") ? "ok" : "FAILED")
                                    + ": " + probeResult);
                }
            }, "latchkey-lan-probe").start();
        } catch (LanException failure) {
            running = false;
            closeSocketQuietly();
            throw failure;
        } catch (Exception failure) {
            running = false;
            closeSocketQuietly();
            throw new LanException("could not start the LAN server", failure);
        }
    }

    private void closeSocketQuietly() {
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (Exception ignored) {
        }
        serverSocket = null;
    }

    void stop() {
        running = false;
        closeSocketQuietly();
        try {
            if (acceptThread != null) {
                acceptThread.join(2000L);
            }
        } catch (Exception ignored) {
        }
        acceptThread = null;
        synchronized (sockets) {
            for (Socket socket : sockets) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
            sockets.clear();
        }
        workers.shutdownNow();
        try {
            workers.awaitTermination(2000L, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
        }
        EventLog.info("lan", "stop", "LAN server stopped");
    }

    boolean isRunning() {
        return running;
    }

    String address() {
        return candidate == null ? "" : candidate.hostAddress();
    }

    int port() {
        return LanNetwork.LAN_PORT;
    }

    @Override
    public void run() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                if (!(socket.getInetAddress() instanceof Inet4Address)
                        || !LanNetwork.isPrivate((Inet4Address) socket.getInetAddress())) {
                    EventLog.warn("lan", "rejected",
                            "LAN connection from a non-private address");
                    socket.close();
                    continue;
                }
                if (!slots.tryAcquire()) {
                    socket.close();
                    continue;
                }
                sockets.add(socket);
                workers.submit(new Handler(socket));
            } catch (SocketTimeoutException timeout) {
                continue;
            } catch (Exception failure) {
                if (running) {
                    EventLog.error("lan", "accept-failed", "accept loop failed");
                }
                running = false;
                closeSocketQuietly();
                break;
            }
        }
        EventLog.info("lan", "accept-exit", "accept loop exited");
    }

    private final class Handler implements Runnable {
        private final Socket socket;

        Handler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            String stage = "configure";
            String remote = socket.getInetAddress() == null
                    ? "unknown" : socket.getInetAddress().getHostAddress();
            try {
                socket.setSoTimeout(15000);
                stage = "handshake";
                javax.net.ssl.SSLSocket sslSocket = (javax.net.ssl.SSLSocket) socket;
                sslSocket.startHandshake();
                stage = "read-head";
                long deadline = System.currentTimeMillis() + 30000L;
                LanHttp.Head head = LanHttp.readHead(socket.getInputStream(),
                        socket.getOutputStream(), deadline);
                stage = "read-body";
                int max = "/pair/claim".equals(head.path)
                        ? 65536 : 8 * 1024 * 1024;
                byte[] body = LanHttp.readBody(socket.getInputStream(), head, max, deadline);
                stage = "dispatch";
                if ("/pair/claim".equals(head.path)) {
                    handleClaim(socket, body);
                } else if ("/rpc".equals(head.path)) {
                    handleRpc(socket, head, body);
                } else {
                    LanHttp.writeResponse(socket.getOutputStream(), 404,
                            error("not found").getBytes(StandardCharsets.UTF_8));
                }
            } catch (LanHttp.HttpException failure) {
                writeQuietly(failure.status, error(failure.getMessage()));
            } catch (LanException failure) {
                writeQuietly(400, error(failure.getMessage()));
            } catch (Exception failure) {
                JSONObject data = Json.obj();
                Json.put(data, "stage", stage);
                Json.put(data, "remote", remote);
                Json.put(data, "exception", failure.getClass().getName());
                Json.put(data, "cause", LanTls.causeChain(failure));
                try {
                    javax.net.ssl.SSLSocket sslSocket = (javax.net.ssl.SSLSocket) socket;
                    Json.put(data, "protocol", sslSocket.getSession().getProtocol());
                    Json.put(data, "cipher", sslSocket.getSession().getCipherSuite());
                } catch (Exception ignored) {
                }
                EventLog.error("lan", "handler-failed",
                        "LAN handler failed at " + stage, data);
                writeQuietly(500, error("internal task failure"));
            } finally {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
                slots.release();
                sockets.remove(socket);
            }
        }

        private void handleClaim(Socket socket, byte[] body) throws Exception {
            JSONObject request = new JSONObject(new String(body, StandardCharsets.UTF_8));
            try {
                String sourceIp = socket.getInetAddress() == null
                        ? "unknown" : socket.getInetAddress().getHostAddress();
                JSONObject response = LanPairingManager.acceptClaim(context, request, sourceIp);
                LanHttp.writeResponse(socket.getOutputStream(), 200,
                        response.toString().getBytes(StandardCharsets.UTF_8));
            } catch (LanPairingManager.ClaimException failure) {
                LanHttp.writeResponse(socket.getOutputStream(), failure.status,
                        error(failure.getMessage()).getBytes(StandardCharsets.UTF_8));
            } catch (LanException failure) {
                LanHttp.writeResponse(socket.getOutputStream(), 400,
                        error(failure.getMessage()).getBytes(StandardCharsets.UTF_8));
            }
        }

        private void handleRpc(Socket socket, LanHttp.Head head, byte[] body)
                throws Exception {
            String cid = head.headers.get("x-latchkey-peer");
            if (cid == null || !cid.matches("[0-9a-f]{32}")) {
                LanHttp.writeResponse(socket.getOutputStream(), 401,
                        error("missing LAN peer id").getBytes(StandardCharsets.UTF_8));
                return;
            }
            try {
                RpcHandler.Result result = handler.handleLan(body, cid);
                LanHttp.writeResponse(socket.getOutputStream(), 200, result.body);
            } catch (RpcHandler.AuthException failure) {
                LanHttp.writeResponse(socket.getOutputStream(), 401,
                        error("unauthorized").getBytes(StandardCharsets.UTF_8));
            }
        }

        private void writeQuietly(int status, String message) {
            try {
                LanHttp.writeResponse(socket.getOutputStream(), status,
                        error(message).getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {
            }
        }
    }

    private static String error(String message) {
        JSONObject error = new JSONObject();
        try {
            error.put("ok", false);
            error.put("error", message == null ? "error" : message);
        } catch (Exception ignored) {
        }
        return error.toString();
    }
}
