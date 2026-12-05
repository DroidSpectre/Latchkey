package io.latchkey.bridge;

public final class DiagnosticReportTest {
    public static void main(String[] args) throws Exception {
        DiagnosticReport pass = new DiagnosticReport("v2.12.0+74", 74, "2.12.0");
        pass.add("build.version", "Build version", "PASS", "2.12.0");
        check("GREEN".equals(pass.status()), "pass-only report should be GREEN");

        pass.add("permission.files", "File access", "WARN", "not granted");
        check("YELLOW".equals(pass.status()), "warn should downgrade to YELLOW");

        DiagnosticReport agentOnly = new DiagnosticReport("v2.12.0+74", 74, "2.12.0");
        agentOnly.add("diagnostics.mcp", "MCP", "AGENT-ONLY", "run from CLI");
        check("YELLOW".equals(agentOnly.status()), "agent-only should not be GREEN");

        DiagnosticReport failed = new DiagnosticReport("v2.12.0+74", 74, "2.12.0");
        failed.add("crypto.roundtrip", "Crypto", "FAIL", "bad ciphertext");
        check("RED".equals(failed.status()), "fail should be RED");

        String redacted = pass.redact("latchkey://pair?tok=SECRET&x=1");
        check(redacted.contains("tok=[REDACTED]"), "token value should be masked");
        check(!redacted.contains("SECRET"), "raw token should not survive redaction");

        String markdown = pass.toMarkdown();
        check(markdown.contains("v2.12.0+74"), "markdown should include tag");
        check(markdown.contains("build.version"), "markdown should include check ids");
        check("1".equals(pass.summary().optString("PASS")), "summary should count PASS");
        check("1".equals(pass.summary().optString("WARN")), "summary should count WARN");
        System.out.println("diagnostic report model ok");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
