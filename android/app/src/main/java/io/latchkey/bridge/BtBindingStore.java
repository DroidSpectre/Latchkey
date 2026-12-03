package io.latchkey.bridge;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/** Maps an issued Latchkey client ID to the bonded Bluetooth address. */
final class BtBindingStore {
    private static final String PREFS = "latchkey-bt-bindings";
    private static final String BINDINGS = "bindings";
    private static final Object LOCK = new Object();

    private BtBindingStore() {
    }

    static void put(Context context, String clientId, String address) {
        if (clientId == null || !clientId.matches("[a-f0-9]{16,64}")) return;
        if (!validAddress(address)) return;
        synchronized (LOCK) {
            JSONObject bindings = read(context);
            try {
                bindings.put(clientId, normalize(address));
                prefs(context).edit().putString(BINDINGS, bindings.toString()).apply();
            } catch (JSONException e) {
                EventLog.warn("bluetooth", "binding-failed", "could not store address binding");
            }
        }
    }

    static String get(Context context, String clientId) {
        if (clientId == null || !clientId.matches("[a-f0-9]{16,64}")) return null;
        synchronized (LOCK) {
            JSONObject bindings = read(context);
            String value = bindings.optString(clientId, "");
            return validAddress(value) ? normalize(value) : null;
        }
    }

    static void remove(Context context, String clientId) {
        if (clientId == null) return;
        synchronized (LOCK) {
            JSONObject bindings = read(context);
            if (!bindings.has(clientId)) return;
            bindings.remove(clientId);
            if (bindings.length() == 0) {
                prefs(context).edit().remove(BINDINGS).apply();
            } else {
                prefs(context).edit().putString(BINDINGS, bindings.toString()).apply();
            }
        }
    }

    static void clear(Context context) {
        synchronized (LOCK) {
            prefs(context).edit().remove(BINDINGS).apply();
        }
    }

    static void retain(Context context, Set<String> clientIds) {
        synchronized (LOCK) {
            JSONObject bindings = read(context);
            boolean changed = false;
            Iterator<String> keys = bindings.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                if (clientIds == null || !clientIds.contains(id)) {
                    keys.remove();
                    changed = true;
                }
            }
            if (!changed) return;
            if (bindings.length() == 0) {
                prefs(context).edit().remove(BINDINGS).apply();
            } else {
                prefs(context).edit().putString(BINDINGS, bindings.toString()).apply();
            }
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject read(Context context) {
        String raw = prefs(context).getString(BINDINGS, null);
        if (raw == null) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            EventLog.warn("bluetooth", "bindings-corrupt", "address bindings were corrupt; cleared");
            prefs(context).edit().remove(BINDINGS).apply();
            return new JSONObject();
        }
    }

    static boolean validAddress(String address) {
        return address != null && address.toUpperCase(Locale.US)
                .matches("([0-9A-F]{2}:){5}[0-9A-F]{2}");
    }

    static String normalize(String address) {
        return address == null ? "" : address.toUpperCase(Locale.US);
    }
}
