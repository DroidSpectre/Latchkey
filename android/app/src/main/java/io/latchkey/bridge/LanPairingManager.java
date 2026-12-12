package io.latchkey.bridge;

import android.content.Context;
import android.os.Build;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLSocket;

final class LanPairingManager {
    static final long OFFER_TTL_MS = 120000L;
    static final int MAX_OFFERS = 4;
    private static final SecureRandom RNG = new SecureRandom();
    private static final Map<String, Offer> OFFERS = new ConcurrentHashMap<String, Offer>();

    // Per-source-IP claim limiter (Dec 2026 hardening): an attacker on the LAN
    // can guess tokens without the loopback global lockout applying per-IP.
    // Mirrors PairingManager: 5 failures -> 60 s lockout for that source only.
    private static final int IP_MAX_FAILURES = 5;
    private static final long IP_LOCKOUT_MS = 60000L;
    private static final Map<String, Integer> IP_FAILURES = new ConcurrentHashMap<String, Integer>();
    private static final Map<String, Long> IP_LOCKED_UNTIL = new ConcurrentHashMap<String, Long>();

    static boolean ipLocked(String sourceIp) {
        Long until = IP_LOCKED_UNTIL.get(sourceIp);
        return until != null && System.currentTimeMillis() < until.longValue();
    }

    static void noteClaimFailure(String sourceIp, String reason) {
        int count = IP_FAILURES.getOrDefault(sourceIp, 0) + 1;
        IP_FAILURES.put(sourceIp, count);
        EventLog.warn("lan", "claim-failed",
                "source=" + sourceIp + " reason=" + reason + " failures=" + count);
        if (count >= IP_MAX_FAILURES) {
            IP_LOCKED_UNTIL.put(sourceIp, System.currentTimeMillis() + IP_LOCKOUT_MS);
            IP_FAILURES.remove(sourceIp);
            EventLog.warn("lan", "claim-lockout",
                    "source=" + sourceIp + " locked for 60s");
        }
    }

    static void noteClaimSuccess(String sourceIp) {
        IP_FAILURES.remove(sourceIp);
    }

    static final class Offer {
        final String code;
        final String offerId;
        final String deviceId;
        final String address;
        final int port;
        final String fingerprint;
        final long expiresAt;
        final byte[] token;

        Offer(String code, String offerId, String deviceId, String address, int port,
              String fingerprint, long expiresAt, byte[] token) {
            this.code = code;
            this.offerId = offerId;
            this.deviceId = deviceId;
            this.address = address;
            this.port = port;
            this.fingerprint = fingerprint;
            this.expiresAt = expiresAt;
            this.token = token;
        }

        boolean expired() {
            return System.currentTimeMillis() >= expiresAt;
        }

        long remainingMs() {
            return Math.max(0L, expiresAt - System.currentTimeMillis());
        }

        void wipe() {
            Arrays.fill(token, (byte) 0);
        }
    }

    static final class ClaimException extends LanException {
        final int status;

        ClaimException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private LanPairingManager() {
    }

    static Offer createOffer(Context context) throws LanException {
        LanNetwork.Candidate candidate = LanNetwork.select(context);
        if (candidate == null) {
            throw new LanException("Connect to Wi-Fi or start a hotspot first");
        }
        if (ServerRuntime.lanRunning && ServerRuntime.lanAddress != null
                && !candidate.hostAddress().equals(ServerRuntime.lanAddress)) {
            throw new LanException("LAN is switching interfaces; try again");
        }
        LanIdentity.EcIdentity identity = LanIdentity.loadOrCreateEc(context);
        LanIdentity.TlsIdentity tls = LanIdentity.loadOrCreateTls(context);
        purgeOffers();
        if (OFFERS.size() >= MAX_OFFERS) {
            Offer oldest = null;
            for (Offer offer : OFFERS.values()) {
                if (oldest == null || offer.expiresAt < oldest.expiresAt) {
                    oldest = offer;
                }
            }
            if (oldest != null) {
                invalidate(oldest.offerId);
            }
        }
        byte[] token = LanQrPayload.newToken();
        long expiresAt = System.currentTimeMillis() + OFFER_TTL_MS;
        String deviceId = PairStore.hostId(context);
        String name = LanQrPayload.cleanName(Build.MODEL);
        String code = LanQrPayload.create(deviceId, candidate.hostAddress(),
                LanNetwork.LAN_PORT, token, expiresAt, identity.point,
                tls.fingerprint, name);
        String offerId = hex(LanTls.sha256(token));
        Offer offer = new Offer(code, offerId, deviceId, candidate.hostAddress(),
                LanNetwork.LAN_PORT, tls.fingerprint, expiresAt, token.clone());
        OFFERS.put(offerId, offer);
        return offer;
    }

    static void invalidate() {
        for (Offer offer : OFFERS.values()) {
            offer.wipe();
        }
        OFFERS.clear();
    }

    static void invalidate(String offerId) {
        Offer offer = OFFERS.remove(offerId);
        if (offer != null) {
            offer.wipe();
        }
    }

    static boolean isCurrent(String offerId) {
        Offer offer = OFFERS.get(offerId);
        return offer != null && !offer.expired();
    }

    static void invalidateIfCurrent(String offerId) {
        Offer offer = OFFERS.get(offerId);
        if (offer != null) {
            invalidate(offerId);
        }
    }

    private static void purgeOffers() {
        Iterator<Map.Entry<String, Offer>> iterator = OFFERS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Offer> entry = iterator.next();
            if (entry.getValue().expired()) {
                entry.getValue().wipe();
                iterator.remove();
            }
        }
    }

    static LanStore.Peer claim(Context context, LanQrPayload payload) throws LanException {
        JSONObject claimData = Json.obj();
        Json.put(claimData, "address", payload.address.getHostAddress());
        Json.put(claimData, "port", payload.port);
        Json.put(claimData, "deviceIdPrefix",
                payload.deviceId.length() > 8 ? payload.deviceId.substring(0, 8) : payload.deviceId);
        Json.put(claimData, "fingerprintPrefix",
                payload.fingerprint.length() > 8 ? payload.fingerprint.substring(0, 8)
                        : payload.fingerprint);
        Json.put(claimData, "expiresInMs", payload.expiresAt - System.currentTimeMillis());
        EventLog.info("lan", "claim-start", "LAN claim started", claimData);
        if (payload.expiresAt < System.currentTimeMillis()) {
            throw new LanException("pairing QR has expired");
        }
        ECPublicKey hostPublic = LanIdentity.decodePoint(payload.publicKey);
        KeyPair ephemeral = ephemeralPair();
        byte[] shared = LanIdentity.agree(ephemeral.getPrivate(), hostPublic);
        byte[] prk = hkdf(shared, payload.token, info(payload.deviceId, payload.token), 32);
        Arrays.fill(shared, (byte) 0);
        byte[] pairKey = hkdf(prk, new byte[0], concat(info(payload.deviceId, payload.token),
                "|pair".getBytes(StandardCharsets.UTF_8)), 32);
        Arrays.fill(prk, (byte) 0);
        SSLSocket socket = null;
        try {
            JSONObject request = new JSONObject();
            request.put("v", 1);
            request.put("op", "pair-claim");
            request.put("host", payload.deviceId);
            request.put("id", PairStore.hostId(context));
            request.put("tok", LanQrPayload.b64(payload.token));
            request.put("nm", LanQrPayload.cleanName(Build.MODEL));
            request.put("pk", LanQrPayload.b64(LanIdentity.encodePoint(
                    (ECPublicKey) ephemeral.getPublic())));
            request.put("ver", ServerRuntime.VERSION);
            request.put("path", "/pair/claim");
            byte[] bytes = request.toString().getBytes(StandardCharsets.UTF_8);
            socket = LanTls.connect(payload.address.getHostAddress(), payload.port,
                    LanTls.clientContext(hexToBytes(payload.fingerprint)));
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Content-Type", "application/json");
            LanHttp.writeRequest(socket.getOutputStream(), "POST", "/pair/claim",
                    payload.address.getHostAddress(), headers, bytes);
            LanHttp.Response response = LanHttp.readResponse(socket.getInputStream(),
                    65536, System.currentTimeMillis() + 15000L);
            if (response.status != 200) {
                throw new LanException(errorMessage(response.body,
                        "peer rejected the pairing request"));
            }
            JSONObject json = new JSONObject(new String(response.body, StandardCharsets.UTF_8));
            if (!json.optBoolean("ok", false)) {
                throw new LanException(json.optString("error", "peer rejected the pairing request"));
            }
            String cid = json.optString("cid", "");
            if (!cid.matches("[0-9a-f]{32}")) {
                throw new LanException("peer returned an invalid client id");
            }
            LanStore.Peer peer = LanStore.putOutbound(context, payload.deviceId, cid,
                    payload.name, payload.address.getHostAddress(), payload.port,
                    pairKey, payload.fingerprint, LanStore.CAP_ALL);
            EventLog.info("lan", "paired-out", "paired with " + payload.name);
            return peer;
        } catch (LanException failure) {
            EventLog.warn("lan", "claim-failed",
                    "claim failed: " + failure.getMessage(),
                    failData("claim", failure));
            throw failure;
        } catch (Exception failure) {
            EventLog.warn("lan", "claim-failed",
                    "claim failed: " + failure.getMessage(),
                    failData("claim", failure));
            throw new LanException("could not complete LAN pairing", failure);
        } finally {
            Arrays.fill(pairKey, (byte) 0);
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
            payload.wipe();
        }
    }

    static JSONObject acceptClaim(Context context, JSONObject request, String sourceIp)
            throws LanException {
        if (ipLocked(sourceIp)) {
            throw new ClaimException(429, "too many pairing attempts from this source; wait 60s");
        }
        if (request.optInt("v", 0) != 1) {
            throw new ClaimException(400, "unsupported protocol version");
        }
        if (!"pair-claim".equals(request.optString("op", ""))) {
            throw new ClaimException(400, "unsupported operation");
        }
        String host = request.optString("host", "");
        String hostId = PairStore.hostId(context);
        if (!hostId.equals(host)) {
            throw new ClaimException(403, "this pairing code belongs to another device");
        }
        String clientId = request.optString("id", "");
        if (!clientId.matches("[0-9a-f]{32}")) {
            throw new ClaimException(400, "invalid client id");
        }
        String tokenText = request.optString("tok", "");
        byte[] token = LanQrPayload.unb64(tokenText);
        if (token == null || token.length != LanQrPayload.TOKEN_BYTES) {
            throw new ClaimException(400, "invalid pairing token");
        }
        String offerId = hex(LanTls.sha256(token));
        Offer offer = OFFERS.get(offerId);
        if (offer == null || offer.expired()) {
            Arrays.fill(token, (byte) 0);
            noteClaimFailure(sourceIp, "expired-or-used");
            throw new ClaimException(401, "pairing code is expired or already used");
        }
        if (!MessageDigest.isEqual(offer.token, token)) {
            Arrays.fill(token, (byte) 0);
            noteClaimFailure(sourceIp, "invalid-token");
            throw new ClaimException(401, "invalid pairing token");
        }
        noteClaimSuccess(sourceIp);
        Arrays.fill(token, (byte) 0);
        byte[] clientPoint = LanQrPayload.unb64(request.optString("pk", ""));
        ECPublicKey clientPublic;
        try {
            clientPublic = LanIdentity.decodePoint(clientPoint);
        } catch (LanException failure) {
            throw new ClaimException(400, "invalid client public key");
        } finally {
            if (clientPoint != null) {
                Arrays.fill(clientPoint, (byte) 0);
            }
        }
        LanIdentity.EcIdentity identity = LanIdentity.loadOrCreateEc(context);
        byte[] shared = LanIdentity.agree(identity.privateKey, clientPublic);
        byte[] tokenCopy = offer.token.clone();
        byte[] prk = hkdf(shared, tokenCopy, info(hostId, tokenCopy), 32);
        Arrays.fill(shared, (byte) 0);
        Arrays.fill(tokenCopy, (byte) 0);
        byte[] pairKey = hkdf(prk, new byte[0], concat(info(hostId, offer.token),
                "|pair".getBytes(StandardCharsets.UTF_8)), 32);
        Arrays.fill(prk, (byte) 0);
        try {
            byte[] cidBytes = new byte[16];
            RNG.nextBytes(cidBytes);
            String cid = hex(cidBytes);
            String name = LanQrPayload.cleanName(request.optString("nm", ""));
            LanStore.issueInbound(context, clientId, cid, name, pairKey, "", LanStore.CAP_ALL);
            invalidate(offer.offerId);
            EventLog.info("lan", "paired-in", "paired with " + name);
            JSONObject response = new JSONObject();
            response.put("ok", true);
            response.put("cid", cid);
            return response;
        } catch (LanException failure) {
            throw new ClaimException(409, failure.getMessage());
        } catch (Exception failure) {
            throw new LanException("could not store the LAN peer", failure);
        } finally {
            Arrays.fill(pairKey, (byte) 0);
        }
    }

    static JSONObject performRpc(Context context, String peerId, JSONObject request)
            throws LanException {
        return performRpc(context, peerId, request, 30000L);
    }

    static JSONObject performRpc(Context context, String peerId, JSONObject request,
                                 long timeoutMs) throws LanException {
        LanStore.Peer peer = LanStore.findOutbound(context, peerId);
        if (peer == null) {
            throw new LanException("unknown LAN peer");
        }
        String op = request.optString("op", "");
        if (op.startsWith("lan-")) {
            throw new LanException("LAN proxy operations cannot be forwarded");
        }
        if (!peer.allows(op)) {
            throw new LanException("this peer is not permitted to use " + op);
        }
        byte[] key = LanStore.outboundKey(context, peerId);
        if (key == null) {
            throw new LanException("unknown LAN peer");
        }
        byte[] aad = clientAad(peer.cid);
        SSLSocket socket = null;
        try {
            request.put("X-Latchkey-Peer", peer.cid);
            byte[] plaintext = request.toString().getBytes(StandardCharsets.UTF_8);
            byte[] body = Crypto.encrypt(key, aad, plaintext);
            int connectMs = (int) Math.max(500L, Math.min(timeoutMs, 8000L));
            socket = LanTls.connect(peer.ip, peer.port,
                    LanTls.clientContext(hexToBytes(peer.fingerprint)), connectMs);
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Content-Type", "application/octet-stream");
            headers.put("X-Latchkey-Peer", peer.cid);
            LanHttp.writeRequest(socket.getOutputStream(), "POST", "/rpc",
                    peer.ip, headers, body);
            LanHttp.Response response = LanHttp.readResponse(socket.getInputStream(),
                    12 * 1024 * 1024, System.currentTimeMillis() + timeoutMs);
            if (response.status != 200) {
                throw new LanException(errorMessage(response.body, "LAN peer rejected the request"));
            }
            byte[] decrypted = Crypto.decrypt(key, aad, response.body);
            JSONObject json = new JSONObject(new String(decrypted, StandardCharsets.UTF_8));
            if (!request.optString("id", "").equals(json.optString("id", ""))) {
                throw new LanException("LAN peer returned a mismatched response");
            }
            LanStore.touch(context, peerId, LanStore.DIR_OUT);
            return json;
        } catch (LanException failure) {
            EventLog.warn("lan", "rpc-failed",
                    "peer rpc failed op=" + op + ": " + failure.getMessage(),
                    failData("rpc:" + op, failure));
            throw failure;
        } catch (Exception failure) {
            EventLog.warn("lan", "rpc-failed",
                    "peer rpc failed op=" + op + ": " + failure.getMessage(),
                    failData("rpc:" + op, failure));
            throw new LanException("LAN request failed", failure);
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(aad, (byte) 0);
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static JSONObject failData(String stage, Throwable failure) {
        JSONObject data = Json.obj();
        Json.put(data, "stage", stage);
        Json.put(data, "exception", failure.getClass().getName());
        Json.put(data, "cause", LanTls.causeChain(failure));
        return data;
    }

    private static KeyPair ephemeralPair() throws LanException {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RNG);
            return generator.generateKeyPair();
        } catch (Exception failure) {
            throw new LanException("could not create an ephemeral key", failure);
        }
    }

    private static byte[] info(String deviceId, byte[] token) {
        return ("LATCHKEY/LAN/1|host:" + deviceId + "|token:"
                + LanQrPayload.b64(token)).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] clientAad(String cid) {
        return ("LATCHKEY/LAN/1|client:" + cid).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] out = new byte[left.length + right.length];
        System.arraycopy(left, 0, out, 0, left.length);
        System.arraycopy(right, 0, out, left.length, right.length);
        return out;
    }

    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length)
            throws LanException {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] actualSalt = salt == null || salt.length == 0
                    ? new byte[32] : salt;
            mac.init(new SecretKeySpec(actualSalt, "HmacSHA256"));
            byte[] prk = mac.doFinal(ikm);
            try {
                byte[] out = new byte[length];
                byte[] previous = new byte[0];
                int offset = 0;
                int counter = 1;
                while (offset < length) {
                    mac.init(new SecretKeySpec(prk, "HmacSHA256"));
                    mac.update(previous);
                    mac.update(info);
                    mac.update((byte) counter);
                    byte[] block = mac.doFinal();
                    byte[] next = block.clone();
                    int copy = Math.min(block.length, length - offset);
                    System.arraycopy(block, 0, out, offset, copy);
                    Arrays.fill(block, (byte) 0);
                    previous = next;
                    offset += copy;
                    counter++;
                }
                return out;
            } finally {
                Arrays.fill(prk, (byte) 0);
            }
        } catch (Exception failure) {
            throw new LanException("HKDF failed", failure);
        }
    }

    private static String errorMessage(byte[] body, String fallback) {
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            String error = json.optString("error", "");
            return error.length() == 0 ? fallback : error;
        } catch (Exception failure) {
            return fallback;
        }
    }

    static byte[] hexToBytes(String text) throws LanException {
        if (text == null || text.length() != 64) {
            throw new LanException("invalid certificate fingerprint");
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int high = Character.digit(text.charAt(i * 2), 16);
            int low = Character.digit(text.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new LanException("invalid certificate fingerprint");
            }
            out[i] = (byte) ((high << 4) | low);
        }
        return out;
    }

    static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte value : data) {
            String hex = Integer.toHexString(value & 0xff);
            if (hex.length() == 1) {
                out.append('0');
            }
            out.append(hex);
        }
        return out.toString();
    }
}
