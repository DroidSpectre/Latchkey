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

/** Stores outbound Bluetooth peer keys, wrapped by Android Keystore. */
final class BtPeerStore {
    static final class Peer {
        final String id;
        final String name;
        final String address;
        final String clientId;
        final String fingerprint;
        final long created;
        final int caps;

        Peer(String id, String name, String address, String clientId,
             String fingerprint, long created, int caps) {
            this.id = id;
            this.name = name;
            this.address = address;
            this.clientId = clientId;
            this.fingerprint = fingerprint;
            this.created = created;
            this.caps = caps;
        }
    }

    private static final String PREFS = "latchkey-bt-peers";
    private static final String PREF_PEERS = "peers";
    private static final String ALIAS = "latchkey_bt_peer_kek_v1";
    private static final int MAX_PEERS = 8;
    private static final Object LOCK = new Object();

    private BtPeerStore() {
    }

    private static int migrateCaps(JSONObject record) {
        int caps = record.optInt("caps", PeerCaps.ALL);
        return caps == 15 ? PeerCaps.ALL : caps;
    }

    static List<Peer> list(Context context) {
        synchronized (LOCK) {
            List<Peer> out = new ArrayList<Peer>();
            JSONArray peers = read(context);
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null) continue;
                out.add(new Peer(record.optString("id", ""),
                        record.optString("name", "Bluetooth phone"),
                        record.optString("address", ""),
                        record.optString("clientId", ""),
                        record.optString("fp", ""),
                        record.optLong("created", 0L), migrateCaps(record)));
            }
            return out;
        }
    }

    static Peer put(Context context, String id, String name, String address,
                    String clientId, byte[] key, String fingerprint) throws Exception {
        if (key == null || key.length != Crypto.KEY_BYTES) {
            throw new IllegalArgumentException("invalid peer key");
        }
        if (id == null || id.length() == 0 || !BtBindingStore.validAddress(address)) {
            throw new IllegalArgumentException("invalid peer");
        }
        if (clientId == null || !clientId.matches("[a-f0-9]{16,64}")) {
            throw new IllegalArgumentException("invalid client id");
        }
        synchronized (LOCK) {
            JSONArray peers = read(context);
            JSONArray next = new JSONArray();
            int count = 0;
            boolean replaced = false;
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null) continue;
                if (id.equals(record.optString("id", ""))
                        || address.equalsIgnoreCase(record.optString("address", ""))) {
                    replaced = true;
                    continue;
                }
                count++;
                next.put(record);
            }
            if (!replaced && count >= MAX_PEERS) {
                throw new IllegalStateException("the Bluetooth peer limit has been reached");
            }
            String wrapped;
            try {
                wrapped = Base64.getEncoder().encodeToString(wrap(context, key, clientId));
            } catch (Exception e) {
                throw new IllegalStateException("could not store the Bluetooth peer", e);
            }
            JSONObject record = new JSONObject();
            record.put("id", id);
            record.put("name", name == null ? "Bluetooth phone" : name);
            record.put("address", BtBindingStore.normalize(address));
            record.put("clientId", clientId);
            record.put("fp", fingerprint == null ? "" : fingerprint);
            record.put("created", System.currentTimeMillis());
            record.put("caps", PeerCaps.ALL);
            record.put("blob", wrapped);
            next.put(record);
            if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(PREF_PEERS, next.toString()).commit()) {
                throw new IllegalStateException("could not save the Bluetooth peer");
            }
            EventLog.info("bluetooth", "peer-paired", "paired with Bluetooth phone " + name);
            return new Peer(id, name, BtBindingStore.normalize(address), clientId,
                    fingerprint, record.optLong("created", 0L), PeerCaps.ALL);
        }
    }

    static Peer findByAddress(Context context, String address) {
        if (!BtBindingStore.validAddress(address)) return null;
        String normalized = BtBindingStore.normalize(address);
        synchronized (LOCK) {
            JSONArray peers = read(context);
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null) continue;
                if (!normalized.equals(BtBindingStore.normalize(
                        record.optString("address", "")))) {
                    continue;
                }
                return new Peer(record.optString("id", ""),
                        record.optString("name", "Bluetooth phone"),
                        record.optString("address", ""),
                        record.optString("clientId", ""),
                        record.optString("fp", ""),
                        record.optLong("created", 0L), migrateCaps(record));
            }
            return null;
        }
    }

    static boolean setCaps(Context context, String id, int caps) {
        if (id == null) return false;
        int chosen = caps;
        if (chosen == 15) chosen = PeerCaps.ALL;
        synchronized (LOCK) {
            JSONArray peers = read(context);
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null || !id.equals(record.optString("id", ""))) continue;
                try {
                    record.put("caps", chosen);
                    peers.put(i, record);
                } catch (Exception failure) {
                    return false;
                }
                if (!context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putString(PREF_PEERS, peers.toString()).commit()) {
                    return false;
                }
                EventLog.info("bluetooth", "caps",
                        "Bluetooth peer " + id + " capabilities: " + PeerCaps.label(chosen));
                return true;
            }
            return false;
        }
    }

    static boolean revoke(Context context, String id) {
        if (id == null) return false;
        synchronized (LOCK) {
            JSONArray peers = read(context);
            JSONArray next = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null) continue;
                if (id.equals(record.optString("id", ""))) {
                    removed = true;
                    continue;
                }
                next.put(record);
            }
            if (!removed) return false;
            if (next.length() == 0) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().remove(PREF_PEERS).apply();
            } else {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putString(PREF_PEERS, next.toString()).apply();
            }
            EventLog.info("bluetooth", "peer-forgotten", "forgot Bluetooth peer " + id);
            return true;
        }
    }

    static int count(Context context) {
        return read(context).length();
    }

    private static JSONArray read(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(PREF_PEERS, "");
        if (raw == null || raw.length() == 0) return new JSONArray();
        try {
            JSONArray parsed = new JSONArray(raw);
            return parsed == null ? new JSONArray() : parsed;
        } catch (Exception e) {
            EventLog.warn("bluetooth", "peers-corrupt", "Bluetooth peer store was corrupt; cleared");
            prefs.edit().remove(PREF_PEERS).apply();
            return new JSONArray();
        }
    }

    private static SecretKey getOrCreateKek() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build();
            generator.init(spec);
            generator.generateKey();
            keyStore.load(null);
        }
        return (SecretKey) keyStore.getKey(ALIAS, null);
    }

    private static byte[] wrap(Context context, byte[] key, String clientId) throws Exception {
        SecretKey kek = getOrCreateKek();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, kek);
        cipher.updateAAD((clientId + "|" + context.getPackageName())
                .getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(key);
        byte[] out = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
        return out;
    }

    static byte[] key(Context context, String id) {
        synchronized (LOCK) {
            JSONArray peers = read(context);
            for (int i = 0; i < peers.length(); i++) {
                JSONObject record = peers.optJSONObject(i);
                if (record == null || !id.equals(record.optString("id", ""))) continue;
                try {
                    byte[] blob = Base64.getDecoder().decode(record.optString("blob", ""));
                    if (blob.length <= Crypto.NONCE_BYTES) return null;
                    SecretKey kek = getOrCreateKek();
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, kek,
                            new GCMParameterSpec(Crypto.TAG_BITS,
                                    Arrays.copyOfRange(blob, 0, Crypto.NONCE_BYTES)));
                    cipher.updateAAD((record.optString("clientId", "") + "|"
                            + context.getPackageName()).getBytes(StandardCharsets.UTF_8));
                    return cipher.doFinal(blob, Crypto.NONCE_BYTES,
                            blob.length - Crypto.NONCE_BYTES);
                } catch (Exception e) {
                    EventLog.error("bluetooth", "peer-unwrap-failed",
                            "could not load a Bluetooth peer key");
                    return null;
                }
            }
            return null;
        }
    }
}
