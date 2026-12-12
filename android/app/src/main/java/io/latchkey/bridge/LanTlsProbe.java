package io.latchkey.bridge;

import android.content.Context;

import org.json.JSONObject;

import javax.net.ssl.SSLSocket;

/**
 * In-process LAN TLS handshake self-probe (Dec 2026): connects to our own
 * LAN listener via the selected interface candidate and completes a full
 * TLS handshake (no HTTP). Result is cached for Diagnostics.peer.lan so
 * "enabled" stops masquerading as "healthy".
 *
 * Stateless w.r.t. pairing: no token, no claim — handshake only, closed
 * immediately. A live listener that aborts handshakes reports FAIL with
 * the staged cause chain.
 */
final class LanTlsProbe {
    private static volatile String lastState = "unknown";

    private LanTlsProbe() {
    }

    static String lastState() {
        return lastState;
    }

    static void recordSkipped() {
        lastState = "skipped";
    }

    static void recordFailure() {
        lastState = "fail";
    }

    /** Returns "ok <protocol> <cipher>" or "fail <stage> <cause>". Never throws. */
    static String probe(Context context, LanNetwork.Candidate candidate) {
        String stage = "load-identity";
        try {
            LanIdentity.TlsIdentity tls = LanIdentity.loadOrCreateTls(context);
            stage = "connect";
            SSLSocket socket = LanTls.connect(candidate.hostAddress(),
                    LanNetwork.LAN_PORT, LanTls.clientContext(tls.spkiHash), 5000);
            try {
                String protocol = socket.getSession().getProtocol();
                String cipher = socket.getSession().getCipherSuite();
                JSONObject data = Json.obj();
                Json.put(data, "target", candidate.hostAddress() + ":" + LanNetwork.LAN_PORT);
                Json.put(data, "protocol", protocol);
                Json.put(data, "cipher", cipher);
                EventLog.info("lan", "handshake-probe-ok",
                        "self-handshake ok " + protocol, data);
                lastState = "ok";
                return "ok " + protocol + " " + cipher;
            } finally {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception failure) {
            String cause = LanTls.causeChain(failure);
            JSONObject data = Json.obj();
            Json.put(data, "stage", stage);
            Json.put(data, "exception", failure.getClass().getName());
            Json.put(data, "cause", cause);
            EventLog.warn("lan", "handshake-probe-failed",
                    "self-handshake failed at " + stage, data);
            lastState = "fail";
            return "fail " + stage + " " + cause;
        }
    }
}
