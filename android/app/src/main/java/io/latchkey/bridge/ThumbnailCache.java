package io.latchkey.bridge;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.ThumbnailUtils;
import android.provider.MediaStore;
import android.widget.ImageView;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

final class ThumbnailCache {
    private static final int MAX_ENTRIES = 64;

    private final Activity activity;
    private final Map<String, Bitmap> cache = new LinkedHashMap<String, Bitmap>(
            MAX_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private final LinkedBlockingQueue<Request> queue = new LinkedBlockingQueue<Request>();

    ThumbnailCache(Activity activity) {
        this.activity = activity;
        Thread worker = new Thread(new Runnable() {
            public void run() {
                while (true) {
                    try {
                        process(queue.take());
                    } catch (InterruptedException ignored) {
                        return;
                    }
                }
            }
        }, "latchkey-thumbnails");
        worker.setDaemon(true);
        worker.start();
    }

    void get(File file, int sizeDp, ImageView target) {
        final String key = file.getAbsolutePath();
        Bitmap cached;
        synchronized (cache) {
            cached = cache.get(key);
        }
        if (cached != null) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageResource(genericIcon(file));
        final Long token = Long.valueOf(System.nanoTime());
        target.setTag(token);
        queue.add(new Request(key, file, sizeDp, target, token));
    }

    private void process(Request request) {
        Bitmap bitmap = decode(request.file, request.sizeDp);
        if (bitmap != null) {
            synchronized (cache) {
                cache.put(request.key, bitmap);
            }
        }
        final Bitmap result = bitmap;
        activity.runOnUiThread(new Runnable() {
            public void run() {
                if (request.token.equals(request.target.getTag()) && result != null) {
                    request.target.setImageBitmap(result);
                }
            }
        });
    }

    private Bitmap decode(File file, int sizeDp) {
        String family = mimeFamily(file);
        if ("dir".equals(family)) return null;
        int target = Ui.dp(activity, sizeDp);
        if (target <= 0) return null;
        if ("video".equals(family)) {
            Bitmap video = ThumbnailUtils.createVideoThumbnail(file.getAbsolutePath(),
                    MediaStore.Images.Thumbnails.MINI_KIND);
            return video == null ? null : scale(video, target);
        }
        if ("apk".equals(family)) {
            PackageInfo info = activity.getPackageManager()
                    .getPackageArchiveInfo(file.getAbsolutePath(), 0);
            if (info == null || info.applicationInfo == null) return null;
            info.applicationInfo.sourceDir = file.getAbsolutePath();
            info.applicationInfo.publicSourceDir = file.getAbsolutePath();
            Drawable icon = activity.getPackageManager()
                    .getApplicationIcon(info.applicationInfo);
            Bitmap bitmap = drawableToBitmap(icon);
            return bitmap == null ? null : scale(bitmap, target);
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / target);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap image = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        return image == null ? null : scale(image, target);
    }

    private String mimeFamily(File file) {
        if (file.isDirectory()) return "dir";
        String name = file.getName().toLowerCase();
        if (name.endsWith(".apk")) return "apk";
        if (name.endsWith(".mp4") || name.endsWith(".mkv") || name.endsWith(".3gp")) {
            return "video";
        }
        return "image";
    }

    private Bitmap drawableToBitmap(Drawable drawable) {
        if (drawable == null) return null;
        if (drawable instanceof BitmapDrawable) {
            return ((BitmapDrawable) drawable).getBitmap();
        }
        int width = Math.max(1, drawable.getIntrinsicWidth());
        int height = Math.max(1, drawable.getIntrinsicHeight());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, width, height);
        drawable.draw(canvas);
        return bitmap;
    }

    private Bitmap scale(Bitmap source, int target) {
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= 0 || height <= 0) return null;
        if (width <= target && height <= target) return source;
        float ratio = Math.min((float) target / width, (float) target / height);
        int nextWidth = Math.max(1, Math.round(width * ratio));
        int nextHeight = Math.max(1, Math.round(height * ratio));
        Bitmap scaled = Bitmap.createScaledBitmap(source, nextWidth, nextHeight, true);
        if (scaled != source) source.recycle();
        return scaled;
    }

    private int genericIcon(File file) {
        return file.isDirectory()
                ? R.drawable.ic_folder
                : android.R.drawable.ic_menu_save;
    }

    private static final class Request {
        final String key;
        final File file;
        final int sizeDp;
        final ImageView target;
        final Long token;

        Request(String key, File file, int sizeDp, ImageView target, Long token) {
            this.key = key;
            this.file = file;
            this.sizeDp = sizeDp;
            this.target = target;
            this.token = token;
        }
    }
}
