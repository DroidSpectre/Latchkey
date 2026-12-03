package io.latchkey.bridge;

import org.json.JSONObject;

import java.net.Inet4Address;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

final class LanQrPayload {
    static final String PREFIX = "LK1:";
    static final int MAX_QR_CHARS = 4096;
    static final int TOKEN_BYTES = 32;

    final String deviceId;
    final Inet4Address address;
    final int port;
    final byte[] token;
    final long expiresAt;
    final byte[] publicKey;
    final String fingerprint;
    final String name;

    private LanQrPayload(String deviceId, Inet4Address address, int port, byte[] token,
                         long expiresAt, byte[] publicKey, String fingerprint, String name) {
        this.deviceId = deviceId;
        this.address = address;
        this.port = port;
        this.token = token;
        this.expiresAt = expiresAt;
        this.publicKey = publicKey;
        this.fingerprint = fingerprint;
        this.name = name;
    }

    static byte[] newToken() {
        byte[] token = new byte[TOKEN_BYTES];
        new SecureRandom().nextBytes(token);
        return token;
    }

    static String create(String deviceId, String ip, int port, byte[] token,
                         long expiresAt, byte[] publicKey, String fingerprint,
                         String name) throws LanException {
        Inet4Address address = LanNetwork.parsePrivateIpv4(ip);
        if (address == null) {
            throw new LanException("LAN address is not a private IPv4 literal");
        }
        if (port != LanNetwork.LAN_PORT) {
            throw new LanException("unexpected LAN port");
        }
        if (!deviceId.matches("[0-9a-f]{32}")) {
            throw new LanException("invalid device id");
        }
        if (token == null || token.length != TOKEN_BYTES) {
            throw new LanException("invalid pairing token");
        }
        if (publicKey == null || publicKey.length != 65 || publicKey[0] != 0x04) {
            throw new LanException("invalid ECDH public key");
        }
        if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) {
            throw new LanException("invalid certificate fingerprint");
        }
        JSONObject json = new JSONObject();
        try {
            json.put("v", 1);
            json.put("id", deviceId);
            json.put("ip", address.getHostAddress());
            json.put("port", port);
            json.put("tok", b64(token));
            json.put("exp", expiresAt);
            json.put("pk", b64(publicKey));
            json.put("fp", fingerprint);
            json.put("nm", cleanName(name));
        } catch (Exception failure) {
            throw new LanException("could not build the QR payload", failure);
        }
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(json.toString().getBytes(StandardCharsets.UTF_8));
        return PREFIX + encoded;
    }

    static LanQrPayload decode(String text) throws LanException {
        if (text == null || !text.startsWith(PREFIX)) {
            throw new LanException("not a LatchKey LAN QR code");
        }
        String encoded = text.substring(PREFIX.length()).trim();
        if (encoded.length() == 0 || encoded.length() > MAX_QR_CHARS) {
            throw new LanException("QR payload is missing or too large");
        }
        byte[] raw;
        try {
            raw = Base64.getUrlDecoder().decode(encoded);
        } catch (Exception failure) {
            throw new LanException("QR payload is not valid base64url");
        }
        if (raw.length > 3072) {
            throw new LanException("QR payload is too large");
        }
        JSONObject json;
        try {
            json = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        } catch (Exception failure) {
            throw new LanException("QR payload is not valid JSON");
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
        try {
            if (json.optInt("v", 0) != 1) {
                throw new LanException("unsupported QR version");
            }
            String deviceId = json.optString("id", "");
            if (!deviceId.matches("[0-9a-f]{32}")) {
                throw new LanException("invalid host id");
            }
            Inet4Address address = LanNetwork.parsePrivateIpv4(json.optString("ip", ""));
            if (address == null) {
                throw new LanException("refusing a non-private LAN address");
            }
            int port = json.optInt("port", 0);
            if (port != LanNetwork.LAN_PORT) {
                throw new LanException("refusing an unexpected LAN port");
            }
            byte[] token = decodeToken(json.optString("tok", ""));
            long expiresAt = json.optLong("exp", 0L);
            long now = System.currentTimeMillis();
            if (expiresAt <= 0L || expiresAt < now - 120000L) {
                throw new LanException("pairing QR has expired");
            }
            if (expiresAt > now + 15L * 60L * 1000L) {
                throw new LanException("pairing QR expiry is not plausible");
            }
            byte[] publicKey = unb64(json.optString("pk", ""));
            if (publicKey == null || publicKey.length != 65 || publicKey[0] != 0x04) {
                throw new LanException("invalid host ECDH key");
            }
            String fingerprint = json.optString("fp", "");
            if (!fingerprint.matches("[0-9a-f]{64}")) {
                throw new LanException("invalid host certificate fingerprint");
            }
            String name = cleanName(json.optString("nm", ""));
            return new LanQrPayload(deviceId, address, port, token, expiresAt,
                    publicKey, fingerprint, name);
        } catch (LanException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new LanException("could not parse the QR payload", failure);
        }
    }

    private static byte[] decodeToken(String text) throws LanException {
        if (text == null || text.length() != 43) {
            throw new LanException("invalid pairing token");
        }
        byte[] token = unb64(text);
        if (token == null || token.length != TOKEN_BYTES) {
            throw new LanException("invalid pairing token");
        }
        return token;
    }

    static String b64(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    static byte[] unb64(String text) {
        if (text == null || text.length() == 0 || !text.matches("[A-Za-z0-9_-]+")) {
            return null;
        }
        try {
            return Base64.getUrlDecoder().decode(text);
        } catch (Exception failure) {
            return null;
        }
    }

    static String cleanName(String value) {
        if (value == null) {
            return "Android device";
        }
        StringBuilder builder = new StringBuilder(value.length());
        for (int i = 0; i < value.length() && builder.length() < 64; i++) {
            char c = value.charAt(i);
            if (c >= 0x20 && c != 0x7f) {
                builder.append(c);
            }
        }
        String cleaned = builder.toString().trim();
        return cleaned.length() == 0 ? "Android device" : cleaned;
    }

    boolean publicKeyEquals(byte[] other) {
        return other != null && MessageDigest.isEqual(publicKey, other);
    }

    void wipe() {
        Arrays.fill(token, (byte) 0);
        Arrays.fill(publicKey, (byte) 0);
    }
}
