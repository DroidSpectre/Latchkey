package io.latchkey.bridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Asks the user to approve an inbound Bluetooth client pairing. */
final class BluetoothPairing {
    static final String EXTRA_ID = "bt_pair_id";
    static final String CHANNEL = "latchkey-bt-pairing";
    private static final int NOTIFICATION_ID = 39402;
    private static final long TIMEOUT_MS = 60000L;
    private static final int MAX_PER_MINUTE = 3;
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, ArrayDeque<Long>> ATTEMPTS =
            new HashMap<String, ArrayDeque<Long>>();

    private static volatile Listener listener;
    private static Pending current;

    private BluetoothPairing() {
    }

    interface Listener {
        void onRequest(Request request);
    }

    static final class Request {
        final String id;
        final String address;
        final String name;
        final String clientId;
        final String clientName;
        final String appVersion;

        Request(String id, String address, String name, String clientId,
                String clientName, String appVersion) {
            this.id = id;
            this.address = address;
            this.name = name;
            this.clientId = clientId;
            this.clientName = clientName;
            this.appVersion = appVersion;
        }
    }

    static final class Decision {
        final boolean allowed;
        final String code;

        Decision(boolean allowed, String code) {
            this.allowed = allowed;
            this.code = code;
        }
    }

    private static final class Pending {
        final Request request;
        boolean decided;
        boolean allowed;

        Pending(Request request) {
            this.request = request;
        }
    }

    static void setListener(Listener value) {
        listener = value;
        if (value == null) return;
        Pending pending;
        synchronized (LOCK) {
            pending = current;
        }
        if (pending != null) {
            final Request request = pending.request;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    value.onRequest(request);
                }
            });
        }
    }

    static Request current() {
        synchronized (LOCK) {
            return current == null ? null : current.request;
        }
    }

    static Decision request(Context context, String address, String deviceName,
                            String clientId, String clientName, String appVersion) {
        address = BtBindingStore.normalize(address);
        if (!BtBindingStore.validAddress(address)) {
            return new Decision(false, "bad_request");
        }
        deviceName = safeName(deviceName, 48, "Bluetooth device");
        clientName = safeName(clientName, 64, "android");
        if (clientId == null || !clientId.matches("[a-f0-9]{16,64}")) {
            return new Decision(false, "bad_client");
        }
        if (!withinRate(address)) {
            log(context, "bt_pair_rate_limited", address, clientId);
            return new Decision(false, "pairing_denied");
        }

        Request request = new Request(
                UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.US),
                address, deviceName, clientId, clientName,
                appVersion == null ? "" : appVersion);
        Pending pending = new Pending(request);
        synchronized (LOCK) {
            if (current != null) {
                return new Decision(false, "pairing_busy");
            }
            current = pending;
        }

        log(context, "bt_pair_request", address, clientId);
        Listener active = listener;
        if (active != null) {
            final Request value = request;
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    active.onRequest(value);
                }
            });
        } else {
            postNotification(context, request);
        }

        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        boolean timedOut = false;
        synchronized (pending) {
            while (!pending.decided) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) break;
                try {
                    pending.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!pending.decided) {
                pending.decided = true;
                pending.allowed = false;
                timedOut = true;
            }
        }

        synchronized (LOCK) {
            if (current == pending) current = null;
        }
        cancelNotification(context);

        if (timedOut) {
            log(context, "bt_pair_timeout", address, clientId);
            return new Decision(false, "pairing_timeout");
        }
        if (pending.allowed) {
            log(context, "bt_pair_allowed", address, clientId);
            return new Decision(true, "ok");
        }
        log(context, "bt_pair_denied", address, clientId);
        return new Decision(false, "pairing_denied");
    }

    static boolean respond(String id, boolean allow) {
        Pending pending;
        synchronized (LOCK) {
            pending = current;
            if (pending == null || id == null || !id.equals(pending.request.id)) return false;
        }
        synchronized (pending) {
            if (pending.decided) return false;
            pending.decided = true;
            pending.allowed = allow;
            pending.notifyAll();
        }
        return true;
    }

    static void cancelNotification(Context context) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
    }

    private static boolean withinRate(String address) {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            ArrayDeque<Long> attempts = ATTEMPTS.get(address);
            if (attempts == null) {
                attempts = new ArrayDeque<Long>();
                ATTEMPTS.put(address, attempts);
            }
            while (!attempts.isEmpty() && now - attempts.peekFirst() > 60000L) {
                attempts.removeFirst();
            }
            if (attempts.size() >= MAX_PER_MINUTE) return false;
            attempts.addLast(now);
            return true;
        }
    }

    private static void postNotification(Context context, Request request) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Bluetooth pairing", NotificationManager.IMPORTANCE_HIGH));
        }

        Intent open = new Intent(context, MainActivity.class)
                .putExtra(EXTRA_ID, request.id)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, 10, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent allow = new Intent(context, BtPairingReceiver.class)
                .setAction(BtPairingReceiver.ACTION_ALLOW)
                .putExtra(EXTRA_ID, request.id);
        PendingIntent allowIntent = PendingIntent.getBroadcast(context, 11, allow,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent deny = new Intent(context, BtPairingReceiver.class)
                .setAction(BtPairingReceiver.ACTION_DENY)
                .putExtra(EXTRA_ID, request.id);
        PendingIntent denyIntent = PendingIntent.getBroadcast(context, 12, deny,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new Notification.Builder(context, CHANNEL)
                .setContentTitle("Bluetooth pairing request")
                .setContentText(request.name + " (" + request.address + ") wants to connect")
                .setSmallIcon(R.drawable.ic_bluetooth)
                .setContentIntent(content)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(
                                context, android.R.drawable.ic_menu_add),
                        "Allow", allowIntent).build())
                .addAction(new Notification.Action.Builder(
                        android.graphics.drawable.Icon.createWithResource(
                                context, android.R.drawable.ic_menu_close_clear_cancel),
                        "Deny", denyIntent).build())
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }

    private static void log(Context context, String event, String address, String clientId) {
        try {
            JSONObject data = Json.obj();
            Json.put(data, "address", address);
            Json.put(data, "client", clientId);
            EventLog.info("bluetooth", event, event, data);
        } catch (Exception ignored) {
        }
    }

    private static String safeName(String value, int limit, String fallback) {
        if (value == null) return fallback;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length() && out.length() < limit; i++) {
            char c = value.charAt(i);
            if (c >= 0x20 && c <= 0x7e) out.append(c);
        }
        return out.length() == 0 ? fallback : out.toString();
    }
}
