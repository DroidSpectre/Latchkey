package io.latchkey.bridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class DiagnosticReport {
    private final String tag;
    private final int versionCode;
    private final String versionName;
    private final List<JSONObject> checks = new ArrayList<JSONObject>();

    DiagnosticReport(String tag, int versionCode, String versionName) {
        this.tag = tag == null ? "unknown" : tag;
        this.versionCode = versionCode;
        this.versionName = versionName == null ? "" : versionName;
    }

    void add(String id, String title, String state, String detail) {
        JSONObject check = new JSONObject();
        try {
            check.put("id", safe(id));
            check.put("title", safe(title));
            check.put("state", cleanState(state));
            check.put("detail", redact(safe(detail)));
        } catch (Exception failure) {
            return;
        }
        checks.add(check);
    }

    String status() {
        JSONObject counts = summary();
        if (counts.optInt("FAIL") > 0) return "RED";
        if (counts.optInt("WARN") > 0 || counts.optInt("SKIP") > 0
                || counts.optInt("AGENT-ONLY") > 0) return "YELLOW";
        return "GREEN";
    }

    static String redact(String value) {
        if (value == null) return "";
        String out = value.replaceAll("(?i)\\b(tok|token|key|password|secret)=([^&\\s]+)",
                "$1=[REDACTED]");
        out = out.replaceAll("[A-Za-z0-9_-]{40,}", "[REDACTED]");
        return out;
    }

    JSONObject summary() {
        JSONObject counts = new JSONObject();
        try {
            counts.put("PASS", 0);
            counts.put("WARN", 0);
            counts.put("FAIL", 0);
            counts.put("SKIP", 0);
            counts.put("AGENT-ONLY", 0);
            for (JSONObject check : checks) {
                String state = check.optString("state", "WARN");
                counts.put(state, counts.optInt(state, 0) + 1);
            }
        } catch (Exception failure) {
        }
        return counts;
    }

    JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("schema", "latchkey-diagnostic/1");
            out.put("generatedAt", System.currentTimeMillis());
            out.put("tag", tag);
            out.put("versionCode", versionCode);
            out.put("versionName", versionName);
            out.put("status", status());
            out.put("summary", summary());
            JSONArray rows = new JSONArray();
            for (JSONObject check : checks) rows.put(check);
            out.put("checks", rows);
        } catch (Exception failure) {
        }
        return out;
    }

    String toMarkdown() {
        JSONObject counts = summary();
        StringBuilder out = new StringBuilder();
        out.append("# LatchKey diagnostic — ").append(tag).append('\n');
        out.append('\n');
        out.append("Status: **").append(status()).append("**\n");
        out.append("Version: ").append(versionName).append(" (")
                .append(versionCode).append(")\n");
        out.append("Counts: ").append(counts.optInt("PASS")).append(" pass, ")
                .append(counts.optInt("WARN")).append(" warn, ")
                .append(counts.optInt("FAIL")).append(" fail, ")
                .append(counts.optInt("SKIP")).append(" skip, ")
                .append(counts.optInt("AGENT-ONLY")).append(" agent-only\n");
        out.append('\n');
        for (JSONObject check : checks) {
            out.append("- `").append(check.optString("id")).append("` ")
                    .append(check.optString("state")).append(" — ")
                    .append(check.optString("title"));
            String detail = check.optString("detail");
            if (detail.length() > 0) out.append(" — ").append(detail);
            out.append('\n');
        }
        return out.toString();
    }

    private static String cleanState(String state) {
        if ("PASS".equals(state) || "FAIL".equals(state) || "SKIP".equals(state)
                || "AGENT-ONLY".equals(state)) return state;
        return "WARN";
    }

    private static String safe(String value) {
        if (value == null) return "";
        return value.replace('\n', ' ').replace('\r', ' ');
    }
}
