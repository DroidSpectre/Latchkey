package io.latchkey.bridge;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Environment;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class AgentAssets {
    public static final String SITE_INDEX_ASSET = "site/index.html";
    public static final String SITE_MD_ASSET = "site/info.md";
    public static final String SITE_JSON_ASSET = "site/info.json";
    public static final String TOOLBOX_ASSET = "site/toolbox.zip";
    public static final String CLIENT_KIT_ASSET = "site/client-kit.zip";
    public static final String SITE_INDEX_NAME = "index.html";
    public static final String SITE_MD_NAME = "info.md";
    public static final String SITE_JSON_NAME = "info.json";
    public static final String TOOLBOX_NAME = "toolbox.zip";
    public static final String CLIENT_KIT_NAME = "client-kit.zip";
    public static final String PAIRING_NAME = "pairing.json";
    public static final String WEBSITE_URL = "/";
    public static final String HEALTH_URL = "/health";
    public static final String INFO_URL = "/?format=json";
    public static final String TOOLBOX_URL = "/toolbox.zip";
    public static final String CLIENT_KIT_URL = "/client-kit.zip";

    private final Context context;

    public AgentAssets(Context context) {
        this.context = context.getApplicationContext();
    }

    public String siteIndex() throws IOException {
        return read(SITE_INDEX_ASSET);
    }

    public String siteMarkdown() throws IOException {
        return read(SITE_MD_ASSET);
    }

    public String siteJson() throws IOException {
        return read(SITE_JSON_ASSET);
    }

    public byte[] toolbox() throws IOException {
        return readBytes(TOOLBOX_ASSET);
    }

    public byte[] clientKit() throws IOException {
        return readBytes(CLIENT_KIT_ASSET);
    }

    /**
     * Behind-wall inventory for the paired `info` RPC (Dec 2026): file list
     * of the full toolbox zip. Parsed from the asset's own zip central
     * directory at call time — single source of truth, no duplication into
     * the public manifest. Returns null on any parse failure (info() then
     * simply omits the field).
     */
    public JSONObject toolboxInfo() {
        try (java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(toolbox()))) {
            org.json.JSONArray files = new org.json.JSONArray();
            java.util.zip.ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                JSONObject f = new JSONObject();
                f.put("path", entry.getName());
                f.put("size", entry.getSize());
                files.put(f);
            }
            JSONObject out = new JSONObject();
            out.put("filename", TOOLBOX_NAME);
            out.put("root", "latchkey-toolbox/");
            out.put("files", files);
            out.put("note", "paired-only inventory; public manifest shows existence+hash only");
            return out;
        } catch (Exception failure) {
            return null;
        }
    }

    public static File publishDir(Context context) {
        return new File(Environment.getExternalStorageDirectory(), "Download/Latchkey");
    }

    public static File pairingFile(Context context) {
        return new File(publishDir(context), PAIRING_NAME);
    }

    public static File toolboxFile(Context context) {
        return new File(publishDir(context), TOOLBOX_NAME);
    }

    public static File clientKitFile(Context context) {
        return new File(publishDir(context), CLIENT_KIT_NAME);
    }

    public static void publish(Context context) throws IOException {
        File dir = publishDir(context);
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("cannot create " + dir);
        }
        copyAsset(context, SITE_INDEX_ASSET, new File(dir, SITE_INDEX_NAME));
        copyAsset(context, SITE_MD_ASSET, new File(dir, SITE_MD_NAME));
        copyAsset(context, SITE_JSON_ASSET, new File(dir, SITE_JSON_NAME));
        // Two-archive split: ONLY the public client kit is published to shared
        // storage. The full toolbox stays asset-only, served post-pairing over
        // the encrypted RPC op "toolbox" (never at rest in public storage).
        copyAsset(context, CLIENT_KIT_ASSET, new File(dir, CLIENT_KIT_NAME));
        writePairing(context, new File(dir, PAIRING_NAME));
    }

    private String read(String asset) throws IOException {
        return new String(readBytes(asset), "UTF-8");
    }

    private byte[] readBytes(String asset) throws IOException {
        try (InputStream in = context.getAssets().open(asset)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = in.read(buffer)) >= 0) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    private static void copyAsset(Context context, String asset, File target) throws IOException {
        try (InputStream in = context.getAssets().open(asset);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = in.read(buffer)) >= 0) out.write(buffer, 0, count);
        }
    }

    private static void writePairing(Context context, File target) throws IOException {
        JSONObject meta = Json.obj();
        Json.put(meta, "app", "latchkey");
        Json.put(meta, "version", ServerRuntime.VERSION);
        Json.put(meta, "versionCode", versionCode(context));
        int port = ServerRuntime.port > 0 ? ServerRuntime.port : ServerRuntime.PORT;
        Json.put(meta, "loopback", "http://127.0.0.1:" + port);
        Json.put(meta, "health", HEALTH_URL);
        Json.put(meta, "website", WEBSITE_URL);
        Json.put(meta, "info", INFO_URL);
        Json.put(meta, "clientKit", CLIENT_KIT_URL);
        Json.put(meta, "toolbox", TOOLBOX_URL);
        Json.put(meta, "pairing", "clipboard-link");
        Json.put(meta, "note", "discovery metadata only; contains no token or key");
        byte[] body = (meta.toString() + "\n").getBytes("UTF-8");
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(body);
        }
    }

    private static long versionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception ignored) {
            return 0L;
        }
    }
}
