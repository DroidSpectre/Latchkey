package io.latchkey.bridge;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public final class LogChainTest {
    public static void main(String[] args) throws Exception {
        File base = Files.createTempDirectory("latchkey-logchain-").toFile();
        EventLog.initAt(base);
        EventLog.info("test", "one", "first");
        EventLog.info("test", "two", "second");
        EventLog.info("test", "three", "third");

        JSONObject valid = EventLog.verifyChain(base);
        check(valid.optBoolean("ok"), "fresh chain should verify");
        check(valid.optInt("entries") == 3, "fresh chain should contain three entries");

        File current = new File(base, "events.log");
        List<String> lines = Files.readAllLines(current.toPath(), StandardCharsets.UTF_8);
        lines.set(1, lines.get(1).replace("second", "TAMPERED"));
        Files.write(current.toPath(), lines, StandardCharsets.UTF_8);

        JSONObject tampered = EventLog.verifyChain(base);
        check(!tampered.optBoolean("ok"), "tampered chain should fail");
        check(tampered.optInt("firstBad") == 1, "tampered entry index should be reported");

        EventLog.clear();
        JSONObject afterClear = EventLog.verifyChain(base);
        check(afterClear.optBoolean("ok"), "cleared log should start a fresh chain");

        System.out.println("log chain verification ok");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
