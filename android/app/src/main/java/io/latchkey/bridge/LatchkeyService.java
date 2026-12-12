package io.latchkey.bridge;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import io.latchkey.bridge.PairManager;
import io.latchkey.bridge.PairStore;
import io.latchkey.bridge.KeyStoreManager;

public final class LatchkeyService extends Service {
    private static final String TAG = "Latchkey";
    private static final String CHANNEL_ID = "latchkey_service";
    private static final int NOTIFICATION_ID = 39401;

    static final String ACTION_START = "io.latchkey.bridge.action.START";
    static final String ACTION_STOP = "io.latchkey.bridge.action.STOP";
    static final String ACTION_RESTART = "io.latchkey.bridge.action.RESTART";
    static final String ACTION_PAIR = "io.latchkey.bridge.action.PAIR";
    static final String ACTION_REVOKE = "io.latchkey.bridge.action.REVOKE";
    static final String ACTION_LAN_START = "io.latchkey.bridge.action.LAN_START";
    static final String ACTION_LAN_STOP = "io.latchkey.bridge.action.LAN_STOP";
    static final String ACTION_LAN_RESTART = "io.latchkey.bridge.action.LAN_RESTART";
    static final String ACTION_BT_START = "io.latchkey.bridge.action.BT_START";
    static final String ACTION_BT_STOP = "io.latchkey.bridge.action.BT_STOP";
    static final String ACTION_BT_RESTART = "io.latchkey.bridge.action.BT_RESTART";
    static final String BT_PREFS = "latchkey-bluetooth";
    static final String PREF_BT_ENABLED = "bt_enabled";
    private static final long LAN_RETRY_MS = 3000L;
    private static final int LAN_RETRY_MAX = 20;
    private static final long LAN_WATCH_MS = 10000L;

    private RpcServer server;
    private RpcHandler handler;
    private String keyFingerprint = "";
    private LanServer lanServer;
    private LanIdentity.TlsIdentity lanTlsIdentity;
    private LanNetwork.Candidate lanCandidate;
    private volatile boolean lanEnabled = false;
    private BluetoothRpcServer btServer;
    private Thread btThread;
    private BroadcastReceiver btAdapterReceiver;
    private static volatile boolean btRunning;
    private static volatile String btAddressLabel;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int lanRetries;
    private boolean lanWaitingLogged;
    private final Runnable lanRetry = new Runnable() {
        @Override
        public void run() {
            if (!lanEnabled(LatchkeyService.this) || lanServer != null) {
                return;
            }
            lanRetries++;
            startLanIfEnabled();
        }
    };
    private final Runnable lanWatch = new Runnable() {
        @Override
        public void run() {
            if (!lanEnabled(LatchkeyService.this)) {
                return;
            }
            if (lanServer == null) {
                startLanIfEnabled();
            } else if (!lanServer.isRunning()) {
                EventLog.info("lan", "restart", "LAN listener stopped; restarting");
                stopLan();
                startLanIfEnabled();
            } else {
                LanNetwork.Candidate current = LanNetwork.select(LatchkeyService.this);
                if (current == null
                        || !current.hostAddress().equals(ServerRuntime.lanAddress)) {
                    EventLog.info("lan", "restart", "LAN interface changed");
                    startLanIfEnabled();
                }
            }
            scheduleLanWatch();
        }
    };

    static void start(Context context) {
        Intent intent = new Intent(context, LatchkeyService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    static void stop(Context context) {
        Intent intent = new Intent(context, LatchkeyService.class).setAction(ACTION_STOP);
        context.startService(intent);
    }

    static void restart(Context context) {
        Intent intent = new Intent(context, LatchkeyService.class).setAction(ACTION_RESTART);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        EventLog.init(this);
        EventLog.info("service", "create", "foreground service created");
        createChannel();
        registerBtAdapterReceiver();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            EventLog.info("service", "stop", "server stop requested; keeping controls");
            stopServer();
            notifyStatus(this, statusText(this), false);
            return START_STICKY;
        }

        EventLog.info("service", "start", "action=" + action);
        startForegroundCompat(notification(this, statusText(this), ServerRuntime.running));

        if (ACTION_RESTART.equals(action)) {
            EventLog.info("service", "restart", "restarting server with current key");
            stopServer();
        }

        if (ACTION_LAN_RESTART.equals(action)) {
            EventLog.info("lan", "restart", "LAN interface changed; restarting LAN server");
            lanRetries = 0;
            lanWaitingLogged = false;
            stopLan();
            if (!ensureServer()) {
                return START_STICKY;
            }
            startLanIfEnabled();
            scheduleLanWatch();
            return START_STICKY;
        }

        if (ACTION_PAIR.equals(action)) {
            EventLog.info("pair", "link", "pairing link requested from notification");
            try {
                String link = PairManager.createLink(this, appFingerprint(),
                        ServerRuntime.port);
                PairManager.copyLink(this, link);
                EventLog.info("pair", "link-copied",
                        "pairing link copied from notification");
                notifyStatus(this, "Pairing link copied", ServerRuntime.running);
            } catch (Exception e) {
                EventLog.error("pair", "link-failed", e.getMessage());
                notifyStatus(this, "Could not create pairing link", ServerRuntime.running);
            }
            return START_STICKY;
        }

        if (ACTION_REVOKE.equals(action)) {
            EventLog.info("pair", "revoke", "revoke requested from notification");
            int revoked = PairManager.revokeAll(this);
            String newKey = PairManager.regenerateKey(this);
            EventLog.warn("key", "regenerate",
                    "access key regenerated from notification revoke");
            keyFingerprint = PairManager.currentFingerprint(this);
            BtBindingStore.clear(this);
            EventLog.info("service", "revoke",
                    "revoked " + revoked + " client(s) and regenerated the legacy key");
            notifyStatus(this, statusText(this), ServerRuntime.running);
            return START_STICKY;
        }

        if (ACTION_LAN_START.equals(action)) {
            EventLog.info("lan", "start", "LAN start requested from notification");
            lanRetries = 0;
            lanWaitingLogged = false;
            if (!ensureServer()) {
                return START_STICKY;
            }
            startLanIfEnabled();
            scheduleLanWatch();
            return START_STICKY;
        }
        if (ACTION_LAN_STOP.equals(action)) {
            EventLog.info("lan", "stop", "LAN stop requested from notification");
            stopLan();
            return START_STICKY;
        }

        if (ACTION_BT_START.equals(action)) {
            EventLog.info("bluetooth", "start", "Bluetooth start requested");
            if (!ensureServer()) return START_STICKY;
            startBtIfEnabled();
            return START_STICKY;
        }
        if (ACTION_BT_STOP.equals(action)) {
            EventLog.info("bluetooth", "stop", "Bluetooth stop requested");
            stopBtServer();
            notifyStatus(this, statusText(this), ServerRuntime.running);
            return START_STICKY;
        }
        if (ACTION_BT_RESTART.equals(action)) {
            EventLog.info("bluetooth", "restart", "restarting Bluetooth listener");
            stopBtServer();
            if (!ensureServer()) return START_STICKY;
            startBtIfEnabled();
            return START_STICKY;
        }

        if (!ensureServer()) {
            return START_STICKY;
        }
        startLanIfEnabled();
        scheduleLanWatch();
        startBtIfEnabled();
        return START_STICKY;
    }

    private boolean ensureServer() {
        if (server != null) {
            notifyStatus(this, statusText(this), ServerRuntime.running);
            return true;
        }
        try {
            String encodedKey = KeyStoreManager.getOrCreateKey(this);
            byte[] key = Crypto.decodeKey(encodedKey);
            keyFingerprint = Crypto.fingerprint(key);
            handler = new RpcHandler(this, key, keyFingerprint);
            RpcServer newServer = new RpcServer(this, ServerRuntime.PORT, handler);
            newServer.start();
            server = newServer;
            try {
                AgentAssets.publish(this);
            } catch (Exception publishFailure) {
                EventLog.warn("agent", "publish-failed",
                        "could not publish agent assets to shared storage");
            }
            EventLog.info("service", "started", "server is listening",
                    Json.put(Json.put(Json.obj(), "port", ServerRuntime.port),
                            "keyFingerprint", keyFingerprint));
            notifyStatus(this, statusText(this), true);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "could not start server", e);
            String message = e.getMessage();
            if (message == null || message.length() == 0) {
                message = e.getClass().getSimpleName();
            }
            ServerRuntime.setError(message);
            EventLog.error("service", "start-failed", message);
            notifyStatus(this, "Could not start: " + message, false);
            return false;
        }
    }

    @Override
    public void onDestroy() {
        EventLog.info("service", "destroy", "foreground service destroyed");
        mainHandler.removeCallbacks(lanRetry);
        mainHandler.removeCallbacks(lanWatch);
        unregisterBtAdapterReceiver();
        stopServer();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopServer() {
        RpcServer current = server;
        server = null;
        if (current != null) {
            current.stop();
        }
        stopLan();
        stopBtServer();
    }

    private void startLanIfEnabled() {
        if (!lanEnabled(this)) {
            cancelLanRetry();
            return;
        }
        if (lanServer != null) {
            LanNetwork.Candidate current = LanNetwork.select(this);
            if (current != null && current.hostAddress().equals(ServerRuntime.lanAddress)) {
                cancelLanRetry();
                return;
            }
            EventLog.info("lan", "restart", "LAN interface changed");
            stopLan();
        }
        RpcHandler currentHandler = handler;
        if (currentHandler == null) {
            scheduleLanRetry();
            return;
        }
        LanNetwork.Candidate candidate = LanNetwork.select(this);
        if (candidate == null) {
            if (!lanWaitingLogged) {
                EventLog.info("lan", "waiting", "no LAN interface yet; retrying");
                lanWaitingLogged = true;
            }
            scheduleLanRetry();
            return;
        }
        lanCandidate = candidate;
        try {
            lanTlsIdentity = LanIdentity.loadOrCreateTls(this);
            lanServer = new LanServer(this, currentHandler, candidate, lanTlsIdentity);
            lanEnabled = true;
            lanServer.start();
            ServerRuntime.lanRunning = true;
            ServerRuntime.lanAddress = candidate.hostAddress();
            ServerRuntime.lanPort = LanNetwork.LAN_PORT;
            lanRetries = 0;
            lanWaitingLogged = false;
            mainHandler.removeCallbacks(lanRetry);
            EventLog.info("lan", "started", "LAN server on " + candidate.hostAddress()
                    + ":" + LanNetwork.LAN_PORT);
        } catch (LanException failure) {
            lanEnabled = false;
            lanServer = null;
            ServerRuntime.lanRunning = false;
            EventLog.error("lan", "start-failed", failure.getMessage());
            scheduleLanRetry();
        } catch (Exception failure) {
            lanEnabled = false;
            lanServer = null;
            ServerRuntime.lanRunning = false;
            EventLog.error("lan", "start-failed", failure.getMessage());
            scheduleLanRetry();
        }
        notifyStatus(this, statusText(this), ServerRuntime.running);
    }

    private void scheduleLanRetry() {
        if (lanServer != null || !lanEnabled(this)) {
            return;
        }
        if (lanRetries >= LAN_RETRY_MAX) {
            if (!lanWaitingLogged) {
                EventLog.info("lan", "retry-stop",
                        "LAN interface still unavailable; retry on next app open");
                lanWaitingLogged = true;
            }
            return;
        }
        mainHandler.removeCallbacks(lanRetry);
        mainHandler.postDelayed(lanRetry, LAN_RETRY_MS);
    }

    private void scheduleLanWatch() {
        if (!lanEnabled(this)) {
            mainHandler.removeCallbacks(lanWatch);
            return;
        }
        mainHandler.removeCallbacks(lanWatch);
        mainHandler.postDelayed(lanWatch, LAN_WATCH_MS);
    }

    private void cancelLanRetry() {
        mainHandler.removeCallbacks(lanRetry);
        lanRetries = 0;
        lanWaitingLogged = false;
    }

    private void stopLan() {
        cancelLanRetry();
        mainHandler.removeCallbacks(lanWatch);
        if (lanServer == null && !lanEnabled) {
            return;
        }
        lanEnabled = false;
        LanPairingManager.invalidate();
        LanServer current = lanServer;
        lanServer = null;
        if (current != null) {
            current.stop();
        }
        ServerRuntime.lanRunning = false;
        ServerRuntime.lanAddress = null;
        EventLog.info("lan", "stopped", "LAN server stopped");
        notifyStatus(this, statusText(this), ServerRuntime.running);
    }

    static boolean lanEnabled(Context context) {
        return context.getSharedPreferences(LanNetwork.PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_LAN_ENABLED, false);
    }

    static void setLanEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(LanNetwork.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_LAN_ENABLED, enabled).commit();
        if (enabled) {
            startServiceAction(context, ACTION_LAN_START);
        } else {
            context.startService(new Intent(context, LatchkeyService.class)
                    .setAction(ACTION_LAN_STOP));
        }
    }

    static void restartLan(Context context) {
        startServiceAction(context, ACTION_LAN_RESTART);
    }

    static void ensureLan(Context context) {
        if (ServerRuntime.running && lanEnabled(context)) {
            startServiceAction(context, ACTION_LAN_START);
        }
    }

    private static void startServiceAction(Context context, String action) {
        Intent intent = new Intent(context, LatchkeyService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    private static final String PREF_LAN_ENABLED = "lan_enabled";

    static boolean btEnabled(Context context) {
        return context.getSharedPreferences(BT_PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_BT_ENABLED, false);
    }

    static boolean isBtRunning() {
        return btRunning;
    }

    static String btAddressLabel() {
        return btAddressLabel;
    }

    static void setBtEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(BT_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_BT_ENABLED, enabled).commit();
        if (enabled) {
            startServiceAction(context, ACTION_BT_START);
        } else {
            context.startService(new Intent(context, LatchkeyService.class)
                    .setAction(ACTION_BT_STOP));
        }
    }

    static void restartBt(Context context) {
        startServiceAction(context, ACTION_BT_RESTART);
    }

    static void ensureBt(Context context) {
        if (ServerRuntime.running && btEnabled(context)) {
            startServiceAction(context, ACTION_BT_START);
        }
    }

    private void startBtIfEnabled() {
        if (!btEnabled(this)) return;
        if (btServer != null) {
            if (btServer.isAlive()) return;
            stopBtServer();
        }
        RpcHandler currentHandler = handler;
        if (currentHandler == null) return;
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) {
            EventLog.warn("bluetooth", "unavailable", "Bluetooth adapter unavailable");
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                EventLog.warn("bluetooth", "off", "Bluetooth is off");
                return;
            }
        } catch (SecurityException e) {
            EventLog.warn("bluetooth", "permission", "Bluetooth permission missing");
            return;
        }
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            EventLog.warn("bluetooth", "permission", "Bluetooth connect permission missing");
            return;
        }
        try {
            BluetoothRpcServer value = new BluetoothRpcServer(
                    this, adapter, currentHandler, this::onBtState);
            btServer = value;
            btRunning = true;
            btAddressLabel = adapterLabel(adapter);
            btThread = new Thread(value, "latchkey-bt-server");
            btThread.start();
            EventLog.info("bluetooth", "sharing-enabled", "Bluetooth sharing enabled");
            notifyStatus(this, statusText(this), ServerRuntime.running);
        } catch (Exception e) {
            btServer = null;
            btThread = null;
            btRunning = false;
            btAddressLabel = null;
            EventLog.error("bluetooth", "start-failed", "Could not start Bluetooth sharing");
            notifyStatus(this, "Could not start Bluetooth sharing", ServerRuntime.running);
        }
    }

    private void stopBtServer() {
        boolean wasRunning = btRunning || btServer != null;
        btRunning = false;
        btAddressLabel = null;
        BluetoothRpcServer current = btServer;
        btServer = null;
        if (current != null) current.close();
        Thread thread = btThread;
        btThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (wasRunning) {
            EventLog.info("bluetooth", "stopped", "Bluetooth sharing stopped");
            notifyStatus(this, statusText(this), ServerRuntime.running);
        }
    }

    private void onBtState(String state) {
        if ("listening".equals(state)) {
            btRunning = true;
            notifyStatus(this, statusText(this), ServerRuntime.running);
        } else if ("stopped".equals(state)) {
            btRunning = false;
            notifyStatus(this, statusText(this), ServerRuntime.running);
        }
    }

    private static String adapterLabel(BluetoothAdapter adapter) {
        String name = "Bluetooth";
        String address = "";
        try {
            String value = adapter.getName();
            if (value != null && value.length() > 0) name = value;
            address = adapter.getAddress();
        } catch (SecurityException ignored) {
        }
        return address == null || address.length() == 0 ? name : name + " · " + address;
    }

    private void registerBtAdapterReceiver() {
        if (btAdapterReceiver != null) return;
        btAdapterReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null
                        || !BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                    return;
                }
                int state = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_ON) {
                    if (btEnabled(LatchkeyService.this)) startBtIfEnabled();
                } else if (state == BluetoothAdapter.STATE_OFF) {
                    stopBtServer();
                }
            }
        };
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(btAdapterReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(btAdapterReceiver, filter);
            }
        } catch (Exception e) {
            btAdapterReceiver = null;
            EventLog.warn("bluetooth", "receiver-failed",
                    "Could not register Bluetooth state receiver");
        }
    }

    private void unregisterBtAdapterReceiver() {
        if (btAdapterReceiver == null) return;
        try {
            unregisterReceiver(btAdapterReceiver);
        } catch (Exception ignored) {
        }
        btAdapterReceiver = null;
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createChannel() {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Latchkey server", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Keeps the loopback file bridge running");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

private static void notifyStatus(Context context, String text, boolean running) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, notification(context, text, running));
        }
    }

    static void refreshNotification(Context context) {
        notifyStatus(context, statusText(context), ServerRuntime.running);
    }

    private static String statusText(Context context) {
        int clients = PairManager.count(context);
        String state = ServerRuntime.running ? "Active" : "Stale";
        String text = "Key · " + state + " · "
                + clients + " client" + (clients == 1 ? "" : "s") + " connected";
        if (ServerRuntime.lanRunning) {
            text = "Key · " + state + " · " + clients + " client" + (clients == 1 ? "" : "s")
                    + " connected · LAN " + ServerRuntime.lanAddress + ":" + ServerRuntime.lanPort;
        }
        if (btRunning) {
            text += " · Bluetooth";
        }
        return text;
    }

    private String appFingerprint() {
        return PairManager.appFingerprint(this);
    }

    private static Notification notification(Context context, String text, boolean running) {
        Intent openIntent = new Intent(context, MainActivity.class);
        PendingIntent open = PendingIntent.getActivity(context, 1, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_key)
                .setContentTitle("Latchkey")
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE);

        if (!running) {
            Intent startIntent = new Intent(context, LatchkeyService.class).setAction(ACTION_START);
            PendingIntent start = PendingIntent.getService(context, 6, startIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_media_play, "Start", start).build());
        } else {
            Intent stopIntent = new Intent(context, LatchkeyService.class).setAction(ACTION_STOP);
            PendingIntent stop = PendingIntent.getService(context, 2, stopIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop).build());

            Intent pairIntent = new Intent(context, LatchkeyService.class).setAction(ACTION_PAIR);
            PendingIntent pair = PendingIntent.getService(context, 4, pairIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_add, "Pair", pair).build());
        }

        Intent revokeIntent = new Intent(context, LatchkeyService.class).setAction(ACTION_REVOKE);
        PendingIntent revoke = PendingIntent.getService(context, 5, revokeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_delete, "Revoke", revoke).build());

        Intent deleteIntent = new Intent(context, LatchkeyService.class).setAction(ACTION_RESTART);
        PendingIntent delete = PendingIntent.getService(context, 3, deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.setDeleteIntent(delete);
        return builder.build();
    }
}
