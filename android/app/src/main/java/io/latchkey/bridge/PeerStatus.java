package io.latchkey.bridge;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PeerStatus {
    static final String ONLINE = "online";
    static final String OFFLINE = "offline";
    static final String UNKNOWN = "unknown";

    interface Callback {
        void onResult(String status);
    }

    private static final Map<String, String> CACHE = new HashMap<String, String>();
    private static final Map<String, Long> CACHE_AT = new HashMap<String, Long>();
    private static final long PROBE_MS = 2500L;
    private static final long FRESH_MS = 300000L;

    private PeerStatus() {
    }

    static synchronized void record(String type, String id, String status) {
        String idKey = key(type, id);
        CACHE.put(idKey, status);
        CACHE_AT.put(idKey, System.currentTimeMillis());
    }

    static synchronized String cached(String type, String id) {
        return CACHE.get(key(type, id));
    }

    static synchronized boolean fresh(String type, String id) {
        String idKey = key(type, id);
        if (!CACHE.containsKey(idKey)) return false;
        Long at = CACHE_AT.get(idKey);
        return at != null && System.currentTimeMillis() - at < FRESH_MS;
    }

    static void probeAsyncIfStale(final Context context, final String type, final String id,
                                  final Callback callback) {
        if (fresh(type, id)) {
            final String status = cached(type, id);
            if (callback != null && status != null) {
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() {
                        callback.onResult(status);
                    }
                });
            }
            return;
        }
        probeAsync(context, type, id, callback);
    }

    static String fromLastSeen(long lastSeen) {
        if (lastSeen <= 0L) return UNKNOWN;
        return System.currentTimeMillis() - lastSeen <= FRESH_MS ? ONLINE : OFFLINE;
    }

    static String effective(String type, String id, long lastSeen) {
        String value = cached(type, id);
        if (value != null) return value;
        return "lan".equals(type) ? fromLastSeen(lastSeen) : UNKNOWN;
    }

    static String label(String status) {
        if (ONLINE.equals(status)) return "(online)";
        if (OFFLINE.equals(status)) return "(offline)";
        return "(unknown)";
    }

    static int color(String status) {
        if (ONLINE.equals(status)) return Ui.TEAL;
        if (OFFLINE.equals(status)) return Ui.RED;
        return Ui.MUTED;
    }

    static void probeAsync(final Context context, final String type, final String id,
                           final Callback callback) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final String status = probe(app, type, id);
                record(type, id, status);
                if (callback != null) {
                    new Handler(Looper.getMainLooper()).post(new Runnable() {
                        public void run() {
                            callback.onResult(status);
                        }
                    });
                }
            }
        }, "latchkey-peer-status").start();
    }

    static String probe(Context context, String type, String id) {
        JSONObject request = Json.obj();
        Json.put(request, "peer", id);
        Json.put(request, "v", 1);
        Json.put(request, "id", UUID.randomUUID().toString());
        Json.put(request, "ts", System.currentTimeMillis());
        Json.put(request, "timeout", PROBE_MS);
        try {
            JSONObject response = "lan".equals(type)
                    ? LanProxy.handle(context, "lan-status", request)
                    : BtProxy.handle(context, "bt-status", request);
            String status = response.optString("status", UNKNOWN);
            return ONLINE.equals(status) ? ONLINE : (OFFLINE.equals(status) ? OFFLINE : UNKNOWN);
        } catch (Exception failure) {
            return OFFLINE;
        }
    }

    private static String key(String type, String id) {
        return type + ":" + id;
    }
}
