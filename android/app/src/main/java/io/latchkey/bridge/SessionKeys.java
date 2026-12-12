package io.latchkey.bridge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Day-session derivation (Dec 2026): identity keys (long-lived, Keystore-
 * wrapped, never sent per-request) derive short-lived session keys.
 *
 * sessionKey = HKDF-SHA256(identityKey, salt=windowIndex-be64,
 *                            info="LATCHKEY/SESSION/1|<aad-scope>")
 *
 * The window index is the UTC day number (epochMillis / 86400000). Both
 * sides derive independently from the shared identity key — no extra
 * round-trip, no client state beyond the identity credential. A leaked
 * session key is useful for at most one window (≤24 h, ≤48 h across the
 * boundary grace); identity compromise still requires revoke (identity
 * cryptoperiod per NIST SP 800-57: years, rotate on suspicion).
 *
 * Boundary grace: the verifier accepts window N and N-1 (clock skew,
 * long sessions), never future windows (prevents pre-play).
 */
final class SessionKeys {
    static final long WINDOW_MS = 86400000L; // 24 h

    private SessionKeys() {
    }

    static long windowIndex(long nowMs) {
        return nowMs / WINDOW_MS;
    }

    static byte[] derive(byte[] identityKey, String aadScope, long window) throws Exception {
        byte[] salt = new byte[8];
        long w = window;
        for (int i = 7; i >= 0; i--) {
            salt[i] = (byte) (w & 0xff);
            w >>>= 8;
        }
        byte[] info = ("LATCHKEY/SESSION/1|" + aadScope).getBytes(StandardCharsets.UTF_8);
        try {
            return hkdf(identityKey, salt, info, 32);
        } finally {
            Arrays.fill(salt, (byte) 0);
        }
    }

    /**
     * Try candidate windows N and N-1. Returns the matching session key and
     * fills matched[0] with the window used, or null if none decrypts.
     * Callers must wipe returned keys after use (existing discipline).
     */
    static byte[] tryDecrypt(byte[] identityKey, String aadScope, byte[] blob,
                             String aad, long[] matchedWindow) throws Exception {
        long now = System.currentTimeMillis();
        long current = windowIndex(now);
        for (long w = current; w >= current - 1; w--) {
            byte[] sessionKey = derive(identityKey, aadScope, w);
            try {
                byte[] plain = Crypto.decrypt(sessionKey, aad, blob);
                if (matchedWindow != null && matchedWindow.length > 0) {
                    matchedWindow[0] = w;
                }
                Arrays.fill(sessionKey, (byte) 0);
                return plain;
            } catch (Exception mismatch) {
                Arrays.fill(sessionKey, (byte) 0);
            }
        }
        return null;
    }

    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        byte[] actualSalt = (salt == null || salt.length == 0) ? new byte[32] : salt;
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
    }
}
