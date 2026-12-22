package org.visadahyu.lab.installsource;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Serves the two versions of the app the store fixture carries to the phone's package installer, for reading only
 * ({@link InstallSourceAct}'s act=open). Not exported: only an app its intent grants the file to reads it.
 */
public final class InstallSourceApks extends ContentProvider {
    @Override
    public boolean onCreate() {
        return true;
    }

    /** The carried file {@code uri} names, copied out of the assets; null for any other path. */
    private File file(Uri uri) throws IOException {
        String name = uri.getLastPathSegment();
        if (!InstallSourceAct.asset(1).equals(name) && !InstallSourceAct.asset(2).equals(name)) return null;
        File file = new File(getContext().getFilesDir(), name);
        if (!file.isFile()) {
            File part = new File(getContext().getFilesDir(), name + ".part");
            try (InputStream in = getContext().getAssets().open(name); OutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[16_384];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            }
            if (!part.renameTo(file)) throw new IOException("rename failed: " + name);
        }
        return file;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public synchronized ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        try {
            File file = "r".equals(mode) ? file(uri) : null;
            if (file == null) throw new FileNotFoundException("only the carried app, for reading");
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            throw new FileNotFoundException(String.valueOf(e.getMessage()));
        }
    }

    /** OpenableColumns, as a file manager's provider answers them. */
    @Override
    public synchronized Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = file(uri);
        } catch (IOException e) {
            return null;
        }
        if (file == null) return null;
        String[] columns = projection == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = file.getName();
            else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = file.length();
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read only");
    }
}
