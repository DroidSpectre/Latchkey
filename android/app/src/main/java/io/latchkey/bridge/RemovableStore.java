package io.latchkey.bridge;

import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class RemovableStore {
    private RemovableStore() {
    }

    static List<String> roots(Context context) {
        List<String> out = new ArrayList<String>();
        File[] externalDirs = context.getExternalFilesDirs(null);
        if (externalDirs != null) {
            for (int i = 1; i < externalDirs.length; i++) {
                if (externalDirs[i] == null) continue;
                try {
                    add(out, RemovablePaths.rootFromExternalFilesDir(
                            externalDirs[i].getAbsolutePath(), context.getPackageName()));
                } catch (IOException ignored) {
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            StorageManager manager = (StorageManager) context.getSystemService(
                    Context.STORAGE_SERVICE);
            if (manager != null) {
                List<StorageVolume> volumes = manager.getStorageVolumes();
                for (int i = 0; i < volumes.size(); i++) {
                    StorageVolume volume = volumes.get(i);
                    if (!volume.isRemovable()) continue;
                    String state = volume.getState();
                    if (!Environment.MEDIA_MOUNTED.equals(state)
                            && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)) continue;
                    File directory = volume.getDirectory();
                    if (directory != null) add(out, directory.getAbsolutePath());
                }
            }
        }
        return out;
    }

    private static void add(List<String> out, String path) {
        try {
            String canonical = new File(path).getCanonicalPath();
            if (!out.contains(canonical)) out.add(canonical);
        } catch (IOException ignored) {
        }
    }
}
