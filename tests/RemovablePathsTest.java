package io.latchkey.bridge;

import java.io.IOException;

/** JVM regression test for removable-root derivation. */
public final class RemovablePathsTest {
    public static void main(String[] args) throws Exception {
        String root = RemovablePaths.rootFromExternalFilesDir(
                "/storage/ABCD-1234/Android/data/io.latchkey.bridge/files",
                "io.latchkey.bridge");
        check("/storage/ABCD-1234".equals(root), "derived root: " + root);

        expectFailure(new Checked() {
            public void run() throws Exception {
                RemovablePaths.rootFromExternalFilesDir(null, "io.latchkey.bridge");
            }
        });
        expectFailure(new Checked() {
            public void run() throws Exception {
                RemovablePaths.rootFromExternalFilesDir(
                        "/storage/ABCD-1234/Android/data/io.latchkey.bridge/files", null);
            }
        });
        expectFailure(new Checked() {
            public void run() throws Exception {
                RemovablePaths.rootFromExternalFilesDir("/storage/emulated/0/Download",
                        "io.latchkey.bridge");
            }
        });
        expectFailure(new Checked() {
            public void run() throws Exception {
                RemovablePaths.rootFromExternalFilesDir(
                        "/storage/ABCD-1234/Android/data/com.other.app/files",
                        "io.latchkey.bridge");
            }
        });
        System.out.println("RemovablePathsTest OK");
    }

    private interface Checked {
        void run() throws Exception;
    }

    private static void expectFailure(Checked checked) throws Exception {
        try {
            checked.run();
            throw new Exception("expected IOException");
        } catch (IOException expected) {
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
