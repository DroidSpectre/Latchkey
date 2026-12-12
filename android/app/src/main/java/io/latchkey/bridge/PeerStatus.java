package io.latchkey.bridge;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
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
    private static final Map<String, Boolean> IN_FLIGHT = new HashMap<String, Boolean>();
    private static final Map<String, List<Callback>> WAITERS =
            new HashMap<String, List<Callback>>();
    private static final long FRESH_MS = 300000L;
    private static final long BT_ONLINE_FRESH_MS = 300000L;
    private static final long BT_FAILURE_FRESH_MS = 10000L;
    private static final long PROBE_MS = 5000L;
    private static final int MAX_IN_FLIGHT = 4;
    private static int inFlightCount;
    private static long version;

    private PeerStatus() {
    }

    static synchronized void record(String type, String id, String status) {
        String idKey = key(type, id);
        CACHE.put(idKey, status);
        CACHE_AT.put(idKey, System.currentTimeMillis());
        version++;
    }

    static synchronized long version() {
        return version;
    }

    static synchronized String cached(String type, String id) {
        return CACHE.get(key(type, id));
    }

    static synchronized long checkedAt(String type, String id) {
        Long at = CACHE_AT.get(key(type, id));
        return at == null ? 0L : at;
    }

    static synchronized boolean fresh(String type, String id) {
        String idKey = key(type, id);
        if (!CACHE.containsKey(idKey)) return false;
        Long at = CACHE_AT.get(idKey);
        if (at == null) return false;
        String status = CACHE.get(idKey);
        long ttl;
        if ("lan".equals(type)) {
            ttl = FRESH_MS;
        } else {
            ttl = ONLINE.equals(status) ? BT_ONLINE_FRESH_MS : BT_FAILURE_FRESH_MS;
        }
        return System.currentTimeMillis() - at < ttl;
    }

    static synchronized void invalidate(String type, String id) {
        String idKey = key(type, id);
        CACHE.remove(idKey);
        CACHE_AT.remove(idKey);
        version++;
    }

    static synchronized void clearType(String type) {
        String prefix = type + ":";
        Iterator<Map.Entry<String, String>> cache = CACHE.entrySet().iterator();
        while (cache.hasNext()) {
            if (cache.next().getKey().startsWith(prefix)) cache.remove();
        }
        Iterator<String> times = CACHE_AT.keySet().iterator();
        while (times.hasNext()) {
            if (times.next().startsWith(prefix)) times.remove();
        }
        version++;
    }

    static void probeAsyncIfStale(final Context context, final String type, final String id,
                                  final Callback callback) {
        if (fresh(type, id)) {
            final String status = cached(type, id);
            if (callback != null && status != null) {
                post(callback, status);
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
        if (value != null) {
            return "lan".equals(type) || fresh(type, id) ? value : UNKNOWN;
        }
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
        final String idKey = key(type, id);
        synchronized (PeerStatus.class) {
            if (IN_FLIGHT.containsKey(idKey)) {
                List<Callback> waiters = WAITERS.get(idKey);
                if (waiters == null) {
                    waiters = new ArrayList<Callback>();
                    WAITERS.put(idKey, waiters);
                }
                if (callback != null) waiters.add(callback);
                return;
            }
            if (inFlightCount >= MAX_IN_FLIGHT) {
                post(callback, effective(type, id, 0L));
                return;
            }
            IN_FLIGHT.put(idKey, Boolean.TRUE);
            inFlightCount++;
        }
        new Thread(new Runnable() {
            public void run() {
                String status = UNKNOWN;
                try {
                    status = probe(app, type, id);
                } catch (Exception ignored) {
                }
                List<Callback> waiters;
                synchronized (PeerStatus.class) {
                    record(type, id, status);
                    IN_FLIGHT.remove(idKey);
                    inFlightCount = Math.max(0, inFlightCount - 1);
                    waiters = WAITERS.remove(idKey);
                }
                post(callback, status);
                if (waiters != null) {
                    for (int i = 0; i < waiters.size(); i++) {
                        post(waiters.get(i), status);
                    }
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
        String result;
        try {
            JSONObject response = "lan".equals(type)
                    ? LanProxy.handle(context, "lan-status", request)
                    : BtProxy.handle(context, "bt-status", request);
            String status = response.optString("status", UNKNOWN);
            result = ONLINE.equals(status) ? ONLINE
                    : (OFFLINE.equals(status) ? OFFLINE : UNKNOWN);
        } catch (RpcError failure) {
            result = "BT_OFFLINE".equals(failure.code) ? OFFLINE : UNKNOWN;
        } catch (Exception failure) {
            result = UNKNOWN;
        }
        // Record every synchronous probe (Dec 2026 D-04 fix): probeAsync's
        // thread wrapper used to be the only recorder, so the diagnostic's
        // direct probe() calls never refreshed the cache and freshness
        // WARNed forever on idle peers. probeAsync still records after
        // calling probe() — duplicate record is idempotent.
        record(type, id, result);
        return result;
    }

    private static void post(final Callback callback, final String status) {
        if (callback == null) return;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            public void run() {
                callback.onResult(status);
            }
        });
    }

    private static String key(String type, String id) {
        return type + ":" + id;
    }
}
