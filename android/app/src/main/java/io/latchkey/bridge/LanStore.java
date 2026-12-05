package io.latchkey.bridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class LanStore {
    static final String PREFS = "latchkey-lan-peers";
    static final String PREF_PEERS = "peers";
    static final String KEK_ALIAS = "latchkey_lan_peer_kek_v1";
    static final byte[] WRAP_AAD =
            "LATCHKEY/LAN/KEY/1".getBytes(StandardCharsets.UTF_8);
    static final int MAX_INBOUND = 8;
    static final int MAX_OUTBOUND = 8;
    static final String DIR_IN = "in";
    static final String DIR_OUT = "out";

    static final int CAP_READ = PeerCaps.CAP_READ;
    static final int CAP_WRITE = PeerCaps.CAP_WRITE;
    static final int CAP_DELETE = PeerCaps.CAP_DELETE;
    static final int CAP_LOGS = PeerCaps.CAP_LOGS;
    static final int CAP_PROXY = PeerCaps.CAP_PROXY;
    static final int CAP_ALL = PeerCaps.ALL;

    static final class Peer {
        final String id;
        final String cid;
        final String name;
        final String dir;
        final String ip;
        final int port;
        final long created;
        final long lastSeen;
        final int caps;
        final String fingerprint;

        Peer(String id, String cid, String name, String dir, String ip, int port,
             long created, long lastSeen, int caps, String fingerprint) {
            this.id = id;
            this.cid = cid;
            this.name = name;
            this.dir = dir;
            this.ip = ip;
            this.port = port;
            this.created = created;
            this.lastSeen = lastSeen;
            this.caps = caps;
            this.fingerprint = fingerprint;
        }

        boolean allows(String op) {
            return LanStore.allows(caps, op);
        }
    }

    private LanStore() {
    }

    static boolean allows(int caps, String op) {
        return PeerCaps.allows(caps, op);
    }

    static List<Peer> list(Context context) {
        return list(context, null);
    }

    static List<Peer> list(Context context, String dir) {
        List<Peer> out = new ArrayList<Peer>();
        JSONArray peers = read(context);
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            Peer peer = peer(record);
            if (peer == null) {
                continue;
            }
            if (dir == null || dir.equals(peer.dir)) {
                out.add(peer);
            }
        }
        return out;
    }

    static int count(Context context, String dir) {
        int count = 0;
        for (Peer peer : list(context, dir)) {
            count++;
        }
        return count;
    }

    static Peer findInbound(Context context, String cid) {
        if (cid == null) {
            return null;
        }
        for (Peer peer : list(context, DIR_IN)) {
            if (cid.equals(peer.cid)) {
                return peer;
            }
        }
        return null;
    }

    static Peer findOutbound(Context context, String peerId) {
        if (peerId == null) {
            return null;
        }
        for (Peer peer : list(context, DIR_OUT)) {
            if (peerId.equals(peer.id)) {
                return peer;
            }
        }
        return null;
    }

    static byte[] inboundKey(Context context, String cid) throws LanException {
        JSONObject record = record(context, DIR_IN, cid, false);
        if (record == null) {
            return null;
        }
        return unwrap(context, record.optString("blob", ""), cid);
    }

    static byte[] outboundKey(Context context, String peerId) throws LanException {
        JSONObject record = record(context, DIR_OUT, peerId, true);
        if (record == null) {
            return null;
        }
        return unwrap(context, record.optString("blob", ""), record.optString("cid", ""));
    }

    static Peer issueInbound(Context context, String peerId, String cid, String name,
                             byte[] key, String fingerprint, int caps)
            throws LanException {
        if (key == null || key.length != Crypto.KEY_BYTES) {
            throw new LanException("invalid peer key");
        }
        JSONArray peers = read(context);
        JSONArray next = new JSONArray();
        int count = 0;
        boolean replaced = false;
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            String dir = record.optString("dir", "");
            String existingCid = record.optString("cid", "");
            String existingId = record.optString("id", "");
            if (DIR_IN.equals(dir) && (cid.equals(existingCid) || peerId.equals(existingId))) {
                replaced = true;
                continue;
            }
            if (DIR_IN.equals(dir)) {
                count++;
            }
            next.put(record);
        }
        if (!replaced && count >= MAX_INBOUND) {
            throw new LanException("the LAN peer limit has been reached");
        }
        long now = System.currentTimeMillis();
        JSONObject record = new JSONObject();
        try {
            record.put("v", 1);
            record.put("dir", DIR_IN);
            record.put("id", peerId);
            record.put("cid", cid);
            record.put("name", LanQrPayload.cleanName(name));
            record.put("created", now);
            record.put("lastSeen", now);
            record.put("caps", caps);
            record.put("fp", fingerprint == null ? "" : fingerprint);
            record.put("blob", Base64.getEncoder().encodeToString(
                    wrap(context, key, cid)));
        } catch (Exception failure) {
            throw new LanException("could not store the LAN peer", failure);
        }
        next.put(record);
        commit(context, next);
        return peer(record);
    }

    static Peer putOutbound(Context context, String peerId, String cid, String name,
                            String ip, int port, byte[] key, String fingerprint, int caps)
            throws LanException {
        if (key == null || key.length != Crypto.KEY_BYTES) {
            throw new LanException("invalid peer key");
        }
        JSONArray peers = read(context);
        JSONArray next = new JSONArray();
        int count = 0;
        boolean replaced = false;
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            String dir = record.optString("dir", "");
            if (DIR_OUT.equals(dir)
                    && (peerId.equals(record.optString("id", ""))
                    || (cid != null && cid.equals(record.optString("cid", ""))))) {
                replaced = true;
                continue;
            }
            if (DIR_OUT.equals(dir)) {
                count++;
            }
            next.put(record);
        }
        if (!replaced && count >= MAX_OUTBOUND) {
            throw new LanException("the LAN peer limit has been reached");
        }
        long now = System.currentTimeMillis();
        JSONObject record = new JSONObject();
        try {
            record.put("v", 1);
            record.put("dir", DIR_OUT);
            record.put("id", peerId);
            record.put("cid", cid);
            record.put("name", LanQrPayload.cleanName(name));
            record.put("ip", ip);
            record.put("port", port);
            record.put("created", now);
            record.put("lastSeen", now);
            record.put("caps", caps);
            record.put("fp", fingerprint == null ? "" : fingerprint);
            record.put("blob", Base64.getEncoder().encodeToString(
                    wrap(context, key, cid)));
        } catch (Exception failure) {
            throw new LanException("could not store the LAN peer", failure);
        }
        next.put(record);
        commit(context, next);
        return peer(record);
    }

    static boolean setCaps(Context context, String peerId, String dir, int caps) {
        int chosen = caps == 15 ? CAP_ALL : caps;
        JSONArray peers = read(context);
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null || !peerId.equals(record.optString("id", ""))
                    || !dir.equals(record.optString("dir", ""))) continue;
            try {
                record.put("caps", chosen);
                peers.put(i, record);
            } catch (Exception failure) {
                return false;
            }
            try {
                commit(context, peers);
            } catch (LanException failure) {
                return false;
            }
            EventLog.info("lan", "caps",
                    "LAN peer " + peerId + " capabilities: " + PeerCaps.label(chosen));
            return true;
        }
        return false;
    }

    static boolean revoke(Context context, String peerId, String dir) {
        JSONArray peers = read(context);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            if (peerId.equals(record.optString("id", ""))
                    && (dir == null || dir.equals(record.optString("dir", "")))) {
                removed = true;
                continue;
            }
            next.put(record);
        }
        if (removed) {
            try {
                commit(context, next);
            } catch (LanException failure) {
                EventLog.error("lan", "revoke-failed", "could not persist the LAN peer list");
                return false;
            }
        }
        return removed;
    }

    static int revokeAll(Context context, String dir) {
        JSONArray peers = read(context);
        JSONArray next = new JSONArray();
        int removed = 0;
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            if (dir == null || dir.equals(record.optString("dir", ""))) {
                removed++;
                continue;
            }
            next.put(record);
        }
        if (removed > 0) {
            try {
                commit(context, next);
            } catch (LanException failure) {
                EventLog.error("lan", "revoke-all-failed",
                        "could not persist the LAN peer list");
                return 0;
            }
        }
        return removed;
    }

    static void touch(Context context, String peerId, String dir) {
        JSONArray peers = read(context);
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            if (peerId.equals(record.optString("id", ""))
                    && dir.equals(record.optString("dir", ""))) {
                if (now - record.optLong("lastSeen", 0L) > 60000L) {
                    try {
                        record.put("lastSeen", now);
                        changed = true;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        if (changed) {
            try {
                commit(context, peers);
            } catch (LanException ignored) {
            }
        }
    }

    private static JSONObject record(Context context, String dir, String id,
                                     boolean byPeerId) {
        JSONArray peers = read(context);
        for (int i = 0; i < peers.length(); i++) {
            JSONObject record = peers.optJSONObject(i);
            if (record == null) {
                continue;
            }
            if (!dir.equals(record.optString("dir", ""))) {
                continue;
            }
            if (byPeerId ? id.equals(record.optString("id", ""))
                    : id.equals(record.optString("cid", ""))) {
                return record;
            }
        }
        return null;
    }

    private static Peer peer(JSONObject record) {
        try {
            String id = record.optString("id", "");
            String cid = record.optString("cid", "");
            String dir = record.optString("dir", "");
            if (!id.matches("[0-9a-f]{32}") || !cid.matches("[0-9a-f]{32}")
                    || !(DIR_IN.equals(dir) || DIR_OUT.equals(dir))) {
                return null;
            }
            int storedCaps = record.optInt("caps", CAP_ALL);
            if (storedCaps == 15) storedCaps = CAP_ALL;
            return new Peer(id, cid, record.optString("name", "Android device"),
                    dir, record.optString("ip", ""), record.optInt("port", 0),
                    record.optLong("created", 0L), record.optLong("lastSeen", 0L),
                    storedCaps, record.optString("fp", ""));
        } catch (Exception failure) {
            return null;
        }
    }

    private static JSONArray read(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(PREF_PEERS, "");
        if (raw == null || raw.length() == 0) {
            return new JSONArray();
        }
        try {
            JSONArray parsed = new JSONArray(raw);
            return parsed == null ? new JSONArray() : parsed;
        } catch (Exception failure) {
            EventLog.error("lan", "store-corrupt", "LAN peer store is corrupt");
            return new JSONArray();
        }
    }

    private static void commit(Context context, JSONArray peers) throws LanException {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.edit().putString(PREF_PEERS, peers.toString()).commit()) {
            throw new LanException("could not persist the LAN peer list");
        }
    }

    private static SecretKey getOrCreateKek(Context context) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEK_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    KEK_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build();
            generator.init(spec);
            generator.generateKey();
            keyStore.load(null);
        }
        return (SecretKey) keyStore.getKey(KEK_ALIAS, null);
    }

    private static byte[] wrap(Context context, byte[] key, String cid) throws Exception {
        SecretKey kek = getOrCreateKek(context);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, kek);
        cipher.updateAAD(aad(cid));
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(key);
        byte[] out = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
        return out;
    }

    private static byte[] unwrap(Context context, String encoded, String cid)
            throws LanException {
        if (encoded == null || encoded.length() == 0) {
            throw new LanException("LAN peer key is missing");
        }
        try {
            byte[] blob = Base64.getDecoder().decode(encoded);
            if (blob.length <= Crypto.NONCE_BYTES) {
                throw new LanException("LAN peer key is malformed");
            }
            SecretKey kek = getOrCreateKek(context);
            byte[] iv = Arrays.copyOfRange(blob, 0, Crypto.NONCE_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, kek,
                    new GCMParameterSpec(Crypto.TAG_BITS, iv));
            cipher.updateAAD(aad(cid));
            return cipher.doFinal(blob, Crypto.NONCE_BYTES, blob.length - Crypto.NONCE_BYTES);
        } catch (LanException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new LanException("could not unwrap the LAN peer key", failure);
        }
    }

    private static byte[] aad(String cid) {
        byte[] id = cid == null ? new byte[0] : cid.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[WRAP_AAD.length + id.length];
        System.arraycopy(WRAP_AAD, 0, out, 0, WRAP_AAD.length);
        System.arraycopy(id, 0, out, WRAP_AAD.length, id.length);
        return out;
    }
}
