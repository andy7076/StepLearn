package cn.step.learn;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Only the verified archive in the private update cache can be granted to the installer. */
public final class UpdateProvider extends ContentProvider {
    static final String MIME = "application/vnd.android.package-archive";
    private static final String AUTHORITY = "cn.step.learn.updates";
    private static final long MAX_AGE = 60 * 60_000L;

    static File directory(Context c) {
        return new File(c.getCacheDir(), "updates");
    }

    static Uri uri(File file) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(file.getName()).build();
    }

    static boolean expired(File file) {
        long age = System.currentTimeMillis() - file.lastModified();
        return age < 0 || age >= MAX_AGE;
    }

    private File resolve(Uri requested) {
        String name = requested.getLastPathSegment();
        if (name == null || !name.matches("[a-f0-9]{64}\\.apk")) return null;
        File file = new File(directory(getContext()), name);
        try {
            File expected = new File(directory(getContext()).getCanonicalFile(),name);
            if (uri(file).equals(requested) && expected.equals(file.getCanonicalFile())
                    && file.isFile() && !expired(file)) return file;
        } catch (IOException ignored) { }
        return null;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri request) {
        return resolve(request) != null ? MIME : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri request, String mode) throws FileNotFoundException {
        File file = resolve(request);
        if (!"r".equals(mode) || file == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri request, String[] columns, String where, String[] args, String order) {
        File file = resolve(request);
        if (file == null) return null;
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor result = new MatrixCursor(columns,1);
        MatrixCursor.RowBuilder row = result.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add("StepLearn.apk");
            else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
            else row.add(null);
        }
        return result;
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String where, String[] args) { throw new UnsupportedOperationException(); }
}
