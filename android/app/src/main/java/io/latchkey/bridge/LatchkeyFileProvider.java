package io.latchkey.bridge;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.webkit.MimeTypeMap;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public final class LatchkeyFileProvider extends ContentProvider {
    static final String AUTHORITY = "io.latchkey.bridge.fileprovider";

    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        MATCHER.addURI(AUTHORITY, "*", 1);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File fileFor(Uri uri) {
        if (uri == null) return null;
        String path = uri.getPath();
        if (path == null) {
            String encoded = uri.getEncodedPath();
            if (encoded == null) return null;
            path = Uri.decode(encoded);
        }
        if (!path.startsWith("/")) return null;
        File file = new File(path);
        if (!file.isFile()) return null;
        return file;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || MATCHER.match(uri) != 1) {
            throw new FileNotFoundException("unsupported file URI");
        }
        String path = Uri.decode(uri.getEncodedPath());
        if (path == null || path.length() <= 1) {
            throw new FileNotFoundException("missing file path");
        }
        try {
            File file = new File(path).getCanonicalFile();
            if (!file.isFile() || !file.canRead()) {
                throw new FileNotFoundException("file is not readable");
            }
            Context context = getContext();
            if (context == null) {
                throw new FileNotFoundException("provider is not available");
            }
            String shared = Environment.getExternalStorageDirectory().getCanonicalPath();
            String files = context.getFilesDir().getCanonicalPath();
            String canonical = file.getCanonicalPath();
            if (!inside(canonical, shared) && !inside(canonical, files)) {
                throw new FileNotFoundException("path is outside allowed roots");
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new FileNotFoundException("invalid file path");
        }
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null) return "*/*";
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "*/*";
        String extension = name.substring(dot + 1).toLowerCase();
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return type == null ? "*/*" : type;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = fileFor(uri);
        if (file == null) return null;
        String[] columns = projection;
        if (columns == null) {
            columns = new String[] {
                    OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE
            };
        }
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(columns[i])) {
                row[i] = Long.valueOf(file.length());
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    private static boolean inside(String path, String root) {
        return path.equals(root) || path.startsWith(root + File.separator);
    }
}
