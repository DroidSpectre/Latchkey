package io.latchkey.bridge;

import java.io.File;
import java.io.IOException;

final class RemovablePaths {
    private RemovablePaths() {
    }

    static String rootFromExternalFilesDir(String path, String packageName) throws IOException {
        if (path == null || packageName == null || packageName.length() == 0) {
            throw new IOException("invalid external files directory");
        }
        String canonical = new File(path).getCanonicalPath();
        String suffix = File.separator + "Android" + File.separator + "data"
                + File.separator + packageName + File.separator + "files";
        if (!canonical.endsWith(suffix)) {
            throw new IOException("not an app-specific external directory");
        }
        String root = canonical.substring(0, canonical.length() - suffix.length());
        if (root.length() == 0) throw new IOException("invalid removable root");
        return root;
    }
}
