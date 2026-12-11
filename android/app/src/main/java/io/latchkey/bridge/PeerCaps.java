package io.latchkey.bridge;

final class PeerCaps {
    static final int CAP_READ = 1;
    static final int CAP_WRITE = 2;
    static final int CAP_DELETE = 4;
    static final int CAP_LOGS = 8;
    static final int CAP_PROXY = 16;
    static final int ALL = 31;

    private static final int READ_OPS = CAP_READ;
    private static final int WRITE_OPS = CAP_WRITE;
    private static final int DELETE_OPS = CAP_DELETE;
    private static final int LOG_OPS = CAP_LOGS;
    private static final int PROXY_OPS = CAP_PROXY;

    private PeerCaps() {
    }

    static int parse(String value) {
        if (value == null || value.length() == 0) return ALL;
        String text = value.toLowerCase().trim();
        if ("all".equals(text) || "full".equals(text) || "31".equals(text)) return ALL;
        String[] parts = text.split("[,+ ]+");
        int out = 0;
        for (String part : parts) {
            if ("read".equals(part) || "ls".equals(part)) out |= CAP_READ;
            if ("write".equals(part)) out |= CAP_WRITE;
            if ("delete".equals(part)) out |= CAP_DELETE;
            if ("logs".equals(part)) out |= CAP_LOGS;
            if ("proxy".equals(part)) out |= CAP_PROXY;
        }
        return out;
    }

    static String label(int caps) {
        if (caps == ALL) return "All";
        if (caps == CAP_READ) return "Read only";
        if (caps == (CAP_READ | CAP_WRITE)) return "Read + write";
        if (caps == 0) return "None";
        return "Custom";
    }

    static boolean allows(int caps, String op) {
        if (op == null) return false;
        if ("ping".equals(op) || "info".equals(op) || "health".equals(op)
                || "ls".equals(op) || "list".equals(op)
                || "stat".equals(op) || "read".equals(op)
                || "search".equals(op) || "hash".equals(op)
                || "toolbox".equals(op)) {
            return (caps & READ_OPS) != 0;
        }
        if ("write".equals(op) || "mkdir".equals(op) || "move".equals(op)
                || "copy".equals(op)) {
            return (caps & WRITE_OPS) != 0;
        }
        if ("delete".equals(op) || "rm".equals(op)) {
            return (caps & DELETE_OPS) != 0;
        }
        if ("logs".equals(op) || "logs-clear".equals(op) || "logs-verify".equals(op)) {
            return (caps & LOG_OPS) != 0;
        }
        if (op.startsWith("lan-") || op.startsWith("bt-")) {
            return (caps & PROXY_OPS) != 0;
        }
        return false;
    }
}
