package io.latchkey.bridge;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

final class CrashLog {
    private static final String TAG = "Latchkey";
    private static final String FILE_NAME = "crash.log";
    private static final String BACKUP_NAME = "crash.log.1";
    private static final long MAX_FILE_BYTES = 256L * 1024L;
    private static final int MAX_REPORT_CHARS = 192 * 1024;
    private static final int MAX_EVENT_MESSAGE = 1800;
    private static final Pattern BEARER = Pattern.compile(
            "(?i)(authorization\\s*[:=]\\s*bearer\\s+)[^\\s,;]+");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)\\b(api[_-]?key|access[_-]?token|refresh[_-]?token|token|tok|secret|password|passwd|pairing)\\b(\\s*[=:]\\s*)[^\\s,;&]+");
    private static final Object LOCK = new Object();
    private static final ThreadLocal<Boolean> RECORDING = new ThreadLocal<Boolean>();
    private static File file;
    private static String version = "unknown";
    private static boolean installed;

    private CrashLog() {
    }

    static void install(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        String label = versionLabel(app);
        synchronized (LOCK) {
            if (installed) {
                return;
            }
            file = new File(app.getFilesDir(), FILE_NAME);
            version = label;
            installed = true;
        }
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                if (Boolean.TRUE.equals(RECORDING.get())) {
                    forward(previous, thread, error);
                    return;
                }
                RECORDING.set(Boolean.TRUE);
                try {
                    record(thread, error);
                } catch (Throwable failure) {
                    Log.e(TAG, "could not write crash report", failure);
                } finally {
                    RECORDING.remove();
                }
                forward(previous, thread, error);
            }
        });
    }

    private static void forward(Thread.UncaughtExceptionHandler previous,
                                Thread thread, Throwable error) {
        if (previous != null) {
            previous.uncaughtException(thread, error);
            return;
        }
        Log.e(TAG, "FATAL EXCEPTION: " + thread.getName(), error);
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(10);
    }

    private static void record(Thread thread, Throwable error) {
        StringWriter buffer = new StringWriter();
        PrintWriter writer = new PrintWriter(buffer);
        error.printStackTrace(writer);
        writer.flush();
        String trace = scrub(buffer.toString());
        if (trace.length() > MAX_REPORT_CHARS) {
            trace = trace.substring(0, MAX_REPORT_CHARS) + "\n... truncated ...\n";
        }

        StringBuilder report = new StringBuilder();
        report.append("===== ")
                .append(new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
                        .format(new Date()))
                .append(" =====\n");
        report.append("Latchkey ").append(version).append('\n');
        report.append("Android ").append(Build.VERSION.RELEASE)
                .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        report.append("thread=").append(thread == null ? "unknown" : thread.getName())
                .append('\n');
        report.append(trace);
        if (report.length() == 0 || report.charAt(report.length() - 1) != '\n') {
            report.append('\n');
        }
        append(report.toString());

        StringBuilder message = new StringBuilder(error.getClass().getName());
        String detail = error.getMessage();
        if (detail != null && detail.length() > 0) {
            message.append(": ").append(detail);
        }
        StackTraceElement[] frames = error.getStackTrace();
        for (int i = 0; i < frames.length && i < 5; i++) {
            message.append(" | ").append(frames[i]);
        }
        String summary = singleLine(scrub(message.toString()));
        if (summary.length() > MAX_EVENT_MESSAGE) {
            summary = summary.substring(0, MAX_EVENT_MESSAGE) + "...";
        }
        try {
            EventLog.error("app", "crash", summary);
        } catch (Throwable ignored) {
        }
    }

    private static void append(String report) {
        byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
        synchronized (LOCK) {
            File target = file;
            if (target == null) {
                return;
            }
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Log.w(TAG, "could not create crash log directory");
            }
            try {
                if (target.length() > 0L && target.length() + bytes.length > MAX_FILE_BYTES) {
                    File backup = new File(target.getParentFile(), BACKUP_NAME);
                    backup.delete();
                    target.renameTo(backup);
                }
                FileOutputStream out = new FileOutputStream(target, true);
                try {
                    out.write(bytes);
                    out.getFD().sync();
                } finally {
                    out.close();
                }
            } catch (Exception failure) {
                Log.e(TAG, "crash log write failed", failure);
            }
        }
    }

    static String scrub(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = BEARER.matcher(value).replaceAll("$1<redacted>");
        return ASSIGNMENT.matcher(cleaned).replaceAll("$1$2<redacted>");
    }

    private static String singleLine(String value) {
        return value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
    }

    private static String versionLabel(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            return info.versionName + " (" + code + ")";
        } catch (Exception ignored) {
            return ServerRuntime.VERSION;
        }
    }
}
