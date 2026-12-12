package io.latchkey.bridge;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

final class Diagnostics {
    private Diagnostics() {
    }

    static DiagnosticReport run(Context context, String tag) {
        int code = 0;
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            code = Build.VERSION.SDK_INT >= 28
                    ? (int) info.getLongVersionCode() : info.versionCode;
        } catch (Exception ignored) {
        }
        DiagnosticReport report = new DiagnosticReport(tag, code, ServerRuntime.VERSION);
        checkBuild(context, report);
        checkPermissions(context, report);
        checkKeysAndPairing(context, report);
        checkServer(context, report);
        checkCryptoAndRpc(context, report);
        checkFileApi(context, report);
        checkLogs(context, report);
        checkPeers(context, report);
        checkBluetoothDetails(context, report);
        checkLanTlsProbe(context, report);
        checkAssets(context, report);
        // MCP adapter is agent-facing only; covered by the CLI suite
        // (mcp.mcp_serve). No stub row here: an AGENT-ONLY check would make
        // GREEN unreachable in-app by construction (see DiagnosticReport).
        return report;
    }

    private static void checkBuild(Context context, DiagnosticReport report) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            String version = info.versionName == null ? "" : info.versionName;
            long code = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            boolean match = version.equals(ServerRuntime.VERSION);
            report.add("build.version", "Build version", match ? "PASS" : "FAIL",
                    "package " + version + " (" + code + ")");
            Signature[] signatures = info.signatures;
            String fingerprint = signatures == null || signatures.length == 0
                    ? "" : sha256(signatures[0].toByteArray());
            report.add("build.signature", "Signing certificate",
                    fingerprint.length() > 0 ? "PASS" : "WARN",
                    fingerprint.isEmpty() ? "no signature reported"
                            : "SHA-256 " + fingerprint.substring(0, 16));
        } catch (Exception failure) {
            report.add("build.version", "Build version", "FAIL", message(failure));
        }
    }

    private static void checkPermissions(Context context, DiagnosticReport report) {
        boolean files = Build.VERSION.SDK_INT < 30
                || android.os.Environment.isExternalStorageManager();
        report.add("permission.files", "All-files access", files ? "PASS" : "WARN",
                files ? "granted" : "not granted");
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean notifications = manager == null || manager.areNotificationsEnabled();
        report.add("permission.notifications", "Notifications",
                notifications ? "PASS" : "WARN", notifications ? "enabled" : "disabled");
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        boolean battery = power == null || power.isIgnoringBatteryOptimizations(
                context.getPackageName());
        report.add("permission.battery", "Battery exemption", battery ? "PASS" : "WARN",
                battery ? "exempt" : "not exempt");
        boolean nearby = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
        report.add("permission.nearby", "Nearby devices", nearby ? "PASS" : "WARN",
                nearby ? "granted" : "not granted");
        boolean camera = context.checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        report.add("permission.camera", "Camera for QR", camera ? "PASS" : "WARN",
                camera ? "granted" : "not granted");
    }

    private static void checkKeysAndPairing(Context context, DiagnosticReport report) {
        boolean persisted = KeyStoreManager.isPersisted();
        report.add("key.legacy", "Legacy key", persisted ? "PASS" : "WARN",
                KeyStoreManager.storageWarning());
        report.add("key.keystore", "Keystore wrapper", persisted ? "PASS" : "WARN",
                persisted ? "wrapped" : "session-only");
        int clients = PairStore.count(context);
        report.add("pairing.clients", "Paired clients", clients <= 8 ? "PASS" : "FAIL",
                clients + " client(s)");
        int full = 0;
        int restricted = 0;
        for (PairStore.Client client : PairStore.list(context)) {
            if (client.policy == PairStore.Policy.FULL) full++;
            else restricted++;
        }
        report.add("pairing.policy", "Client policies", "PASS",
                full + " full, " + restricted + " restricted");
        JSONObject state = PairingManager.status(context);
        boolean open = state.optBoolean("enabled", true);
        boolean active = state.optBoolean("active", false);
        report.add("pairing.state", "Pairing state", "PASS",
                (open ? "open" : "closed") + (active ? ", link active" : ""));
    }

    private static void checkServer(Context context, DiagnosticReport report) {
        boolean running = ServerRuntime.running;
        report.add("server.running", "Loopback server", running ? "PASS" : "WARN",
                running ? "running" : "stopped");
        int port = ServerRuntime.port;
        boolean loopback = port == 39401 || port == 39402 || port == 39408
                || port == 39409 || port == 39410;
        report.add("server.loopback", "Loopback port", loopback ? "PASS" : "FAIL",
                "127.0.0.1:" + port);
        if (!running) {
            report.add("server.health", "Health route", "SKIP", "server is stopped");
            return;
        }
        // Raw-socket health probe (Dec 2026): HttpURLConnection is subject to
        // the per-device cleartext policy (usesCleartextTraffic=false) and
        // false-FAILed loopback health on one handset while the server was
        // healthy. A plain socket to 127.0.0.1 measures the listener itself.
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            socket.setSoTimeout(1000);
            OutputStream out = socket.getOutputStream();
            out.write("GET /health HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(),
                            StandardCharsets.US_ASCII));
            String statusLine = reader.readLine();
            int status = -1;
            if (statusLine != null && statusLine.startsWith("HTTP/")) {
                String[] parts = statusLine.split(" ");
                if (parts.length >= 2) {
                    try {
                        status = Integer.parseInt(parts[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            report.add("server.health", "Health route", status == 200 ? "PASS" : "FAIL",
                    status >= 0 ? "HTTP " + status : "no HTTP status line");
        } catch (Exception failure) {
            report.add("server.health", "Health route", "FAIL", message(failure));
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void checkCryptoAndRpc(Context context, DiagnosticReport report) {
        try {
            String encoded = KeyStoreManager.getOrCreateKey(context);
            byte[] key = Crypto.decodeKey(encoded);
            byte[] blob = Crypto.encrypt(key, Crypto.AAD, "diagnostic".getBytes(
                    StandardCharsets.UTF_8));
            byte[] plain = Crypto.decrypt(key, blob);
            boolean roundTrip = "diagnostic".equals(new String(plain, StandardCharsets.UTF_8));
            report.add("crypto.roundtrip", "AES-GCM round trip",
                    roundTrip ? "PASS" : "FAIL", roundTrip ? "encrypted and decrypted" : "mismatch");
            String fingerprint = Crypto.fingerprint(key);
            report.add("crypto.fingerprint", "Key fingerprint",
                    fingerprint != null && fingerprint.length() == 16 ? "PASS" : "FAIL",
                    "SHA-256 " + fingerprint);
            Arrays.fill(plain, (byte) 0);
            Arrays.fill(blob, (byte) 0);

            RpcHandler handler = new RpcHandler(context, key, fingerprint);
            report.add("rpc.ping", "RPC ping", rpcCheck(handler, key, "ping") ? "PASS" : "FAIL",
                    "direct encrypted round trip");
            report.add("rpc.info", "RPC info", rpcCheck(handler, key, "info") ? "PASS" : "FAIL",
                    "direct encrypted round trip");
            boolean wrongAadRejected = false;
            try {
                String request = request("ping");
                byte[] bad = Crypto.encrypt(key, "WRONG/AAD",
                        request.getBytes(StandardCharsets.UTF_8));
                handler.handle(bad);
            } catch (RpcHandler.AuthException expected) {
                wrongAadRejected = true;
            }
            report.add("rpc.wrong_aad", "Wrong AAD rejection",
                    wrongAadRejected ? "PASS" : "FAIL",
                    wrongAadRejected ? "rejected" : "accepted");
            Arrays.fill(key, (byte) 0);
        } catch (Exception failure) {
            report.add("crypto.roundtrip", "AES-GCM round trip", "FAIL", message(failure));
        }
    }

    private static boolean rpcCheck(RpcHandler handler, byte[] key, String op) throws Exception {
        String request = request(op);
        byte[] blob = Crypto.encrypt(key, Crypto.AAD,
                request.getBytes(StandardCharsets.UTF_8));
        RpcHandler.Result result = handler.handle(blob);
        byte[] response = Crypto.decrypt(key, result.body);
        JSONObject json = new JSONObject(new String(response, StandardCharsets.UTF_8));
        Arrays.fill(response, (byte) 0);
        return result.ok && json.optBoolean("ok", false) && op.equals(result.op);
    }

    private static String request(String op) {
        JSONObject request = new JSONObject();
        try {
            request.put("v", 1);
            request.put("id", UUID.randomUUID().toString());
            request.put("ts", System.currentTimeMillis());
            request.put("op", op);
        } catch (Exception ignored) {
        }
        return request.toString();
    }

    private static void checkFileApi(Context context, DiagnosticReport report) {
        try {
            String encoded = KeyStoreManager.getOrCreateKey(context);
            byte[] key = Crypto.decodeKey(encoded);
            String fingerprint = Crypto.fingerprint(key);
            FileApi api = new FileApi(context, fingerprint);
            String shared = Environment.getExternalStorageDirectory().getAbsolutePath();
            JSONObject list = new JSONObject();
            list.put("v", 1);
            list.put("op", "list");
            list.put("path", shared);
            list.put("limit", 1);
            JSONObject result = api.handle(list);
            report.add("fileapi.list", "Shared storage listing",
                    result.optJSONArray("entries") != null ? "PASS" : "FAIL",
                    result.optInt("total") + " entries reported");
            Arrays.fill(key, (byte) 0);

            boolean immutable = arrayContains("IMMUTABLE_ROOTS", "/");
            boolean force = arrayContains("FORCE_ROOTS", "/sdcard/Android");
            boolean writeDenied = arrayContains("WRITE_DENY_PREFIXES", "/data");
            report.add("fileapi.protected", "Protected roots",
                    immutable && force ? "PASS" : "FAIL",
                    "immutable=" + immutable + ", force=" + force);
            report.add("fileapi.android_data", "Android/data write deny",
                    writeDenied ? "PASS" : "FAIL", "writeDeny=/data");
        } catch (Exception failure) {
            report.add("fileapi.list", "Shared storage listing", "FAIL", message(failure));
        }
        File shared = Environment.getExternalStorageDirectory();
        File trash = new File(new File(shared, "Android"), ".Trash");
        report.add("fileapi.trash_root", "Device trash root",
                trash.isDirectory() ? "PASS" : "WARN",
                trash.isDirectory() ? "found" : "not present");
        List<String> roots = RemovableStore.roots(context);
        report.add("fileapi.removable", "Removable storage", "PASS",
                roots.size() + " public root(s)");
    }

    private static boolean arrayContains(String field, String value) {
        try {
            Field member = FileApi.class.getDeclaredField(field);
            member.setAccessible(true);
            String[] values = (String[]) member.get(null);
            return Arrays.asList(values).contains(value);
        } catch (Exception failure) {
            return false;
        }
    }

    private static void checkLogs(Context context, DiagnosticReport report) {
        JSONObject chain = EventLog.verifyChain(context.getFilesDir());
        report.add("log.chain", "Activity log chain",
                chain.optBoolean("ok", false) ? "PASS" : "FAIL",
                chain.optInt("entries") + " entries");
        File privateLog = new File(context.getFilesDir(), "events.log");
        File sharedLog = new File(Environment.getExternalStorageDirectory(),
                "Latchkey/events.log");
        report.add("log.private", "Private log storage",
                privateLog.exists() && !sharedLog.exists() ? "PASS" : "WARN",
                "app-private events.log");
    }

    private static void checkPeers(Context context, DiagnosticReport report) {
        boolean lanEnabled = LatchkeyService.lanEnabled(context);
        List<LanStore.Peer> lan = LanStore.list(context);
        // Honest LAN state (Dec 2026): "enabled" alone is not health — the
        // TLS listener accepted TCP but aborted every handshake for years
        // while this row said PASS. Reflect the handshake probe result.
        String probeState = LanTlsProbe.lastState();
        String lanState = !lanEnabled ? "PASS"
                : ("fail".equals(probeState) ? "FAIL" : "PASS");
        report.add("peer.lan", "LAN peers", lanState,
                (lanEnabled ? "enabled" : "disabled") + ", " + lan.size() + " peer(s)"
                        + ", handshake=" + probeState);
        List<BtPeerStore.Peer> bt = BtPeerStore.list(context);
        report.add("peer.bt", "Bluetooth peers", "PASS", bt.size() + " peer(s)");
        int invalid = 0;
        for (LanStore.Peer peer : lan) {
            if (peer.caps != PeerCaps.ALL && peer.caps <= 0) invalid++;
        }
        for (BtPeerStore.Peer peer : bt) {
            if (peer.caps != PeerCaps.ALL && peer.caps <= 0) invalid++;
        }
        report.add("peer.caps", "Peer capabilities", invalid == 0 ? "PASS" : "FAIL",
                invalid + " invalid mask(s)");
    }

    private static void checkBluetoothDetails(Context context, DiagnosticReport report) {
        boolean sharing = LatchkeyService.isBtRunning();
        report.add("bluetooth.sharing", "Bluetooth sharing", sharing ? "PASS" : "WARN",
                sharing ? "RFCOMM server enabled" : "disabled");
        List<BtPeerStore.Peer> peers = BtPeerStore.list(context);
        // Probe-on-diagnose (D-04): a diagnostic that only re-measures its own
        // cache would WARN forever on an idle peer. Probe stale peers now
        // (bounded by PeerStatus flush window), then judge freshness.
        for (BtPeerStore.Peer peer : peers) {
            if (!PeerStatus.fresh("bt", peer.id)) {
                PeerStatus.probe(context, "bt", peer.id);
            }
        }
        int fresh = 0;
        for (BtPeerStore.Peer peer : peers) {
            if (PeerStatus.fresh("bt", peer.id)) fresh++;
        }
        report.add("bluetooth.status_cache", "Peer status cache",
                peers.isEmpty() || fresh == peers.size() ? "PASS" : "WARN",
                fresh + "/" + peers.size() + " fresh");
        File opened = new File(Environment.getExternalStorageDirectory(),
                "Download/Latchkey/opened");
        report.add("bluetooth.open_dir", "Remote open directory",
                opened.isDirectory() || opened.mkdirs() ? "PASS" : "WARN",
                opened.getAbsolutePath());
        boolean provider = context.getPackageManager().resolveContentProvider(
                LatchkeyFileProvider.AUTHORITY, 0) != null;
        report.add("bluetooth.provider", "File open provider", provider ? "PASS" : "FAIL",
                LatchkeyFileProvider.AUTHORITY);
    }

    /**
     * LAN TLS sign-probe (Dec 2026 debug): asks the AndroidKeyStore TLS key
     * to sign known bytes. PASS = key signs (failure is elsewhere: protocol
     * negotiation). FAIL = the key itself cannot sign (H1 confirmed).
     * Detail carries signature length + first 8 hex chars (not secret).
     */
    private static void checkLanTlsProbe(Context context, DiagnosticReport report) {
        String detail;
        String state;
        try {
            LanIdentity.TlsIdentity tls = LanIdentity.loadOrCreateTls(context);
            java.security.Signature signer =
                    java.security.Signature.getInstance("SHA256withECDSA");
            signer.initSign(tls.privateKey);
            byte[] probe = "latchkey-lan-tls-probe".getBytes(StandardCharsets.UTF_8);
            signer.update(probe);
            byte[] signature = signer.sign();
            java.security.Signature verifier =
                    java.security.Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(tls.certificate.getPublicKey());
            verifier.update(probe);
            boolean verified = verifier.verify(signature);
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < Math.min(8, signature.length); i++) {
                hex.append(String.format("%02x", signature[i] & 0xff));
            }
            detail = "signed " + signature.length + "B sha256withECDSA"
                    + " verify=" + verified + " sig=" + hex;
            state = verified ? "PASS" : "FAIL";
        } catch (Exception failure) {
            detail = failure.getClass().getSimpleName() + ": " + failure.getMessage();
            state = "FAIL";
        }
        report.add("lan.tls_sign_probe", "LAN TLS key sign probe", state, detail);
        // Handshake self-probe: connect to our own LAN listener over the
        // selected interface and complete a TLS handshake. This is the check
        // whose absence let a dead handshake ship as PASS for years.
        try {
            LanNetwork.Candidate candidate = LanNetwork.select(context);
            if (candidate == null) {
                report.add("lan.handshake_probe", "LAN TLS handshake probe",
                        "SKIP", "no LAN interface");
            } else if (!LatchkeyService.lanEnabled(context)) {
                report.add("lan.handshake_probe", "LAN TLS handshake probe",
                        "SKIP", "LAN disabled");
                LanTlsProbe.recordSkipped();
            } else {
                String hsDetail = LanTlsProbe.probe(context, candidate);
                boolean hsOk = hsDetail.startsWith("ok");
                report.add("lan.handshake_probe", "LAN TLS handshake probe",
                        hsOk ? "PASS" : "FAIL", hsDetail);
            }
        } catch (Exception failure) {
            report.add("lan.handshake_probe", "LAN TLS handshake probe", "FAIL",
                    failure.getClass().getSimpleName() + ": " + failure.getMessage());
            LanTlsProbe.recordFailure();
        }
    }

    private static void checkAssets(Context context, DiagnosticReport report) {
        report.add("assets.site", "Discovery site",
                assetExists(context, AgentAssets.SITE_INDEX_ASSET)
                        && assetExists(context, AgentAssets.SITE_JSON_ASSET) ? "PASS" : "FAIL",
                "index.html + info.json");
        report.add("assets.toolbox", "Toolbox archive",
                assetExists(context, AgentAssets.TOOLBOX_ASSET) ? "PASS" : "FAIL",
                "toolbox.zip");
        report.add("assets.public_key", "Release public key",
                assetExists(context, "site/docs/release-public-key.pem") ? "PASS" : "WARN",
                "site/docs/release-public-key.pem");
    }

    private static boolean assetExists(Context context, String name) {
        InputStream stream = null;
        try {
            stream = context.getAssets().open(name);
            return true;
        } catch (Exception failure) {
            return false;
        } finally {
            if (stream != null) {
                try { stream.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static String sha256(byte[] data) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder out = new StringBuilder(hash.length * 2);
        for (byte value : hash) {
            String part = Integer.toHexString(value & 0xff);
            if (part.length() == 1) out.append('0');
            out.append(part);
        }
        return out.toString();
    }

    private static String message(Throwable failure) {
        String text = failure.getMessage();
        return text == null || text.length() == 0
                ? failure.getClass().getSimpleName() : text;
    }
}
