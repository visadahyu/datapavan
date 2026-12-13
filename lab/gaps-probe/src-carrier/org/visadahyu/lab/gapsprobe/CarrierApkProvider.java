package org.visadahyu.lab.gapsprobe;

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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/**
 * adb-trace (M3, the maintainer's decision on the review's M-4): the carrier's content provider, as the fixture's
 * (FixtureApkProvider), written by hand on the platform's ContentProvider (ADR 0048, decision 1: no AndroidX). It serves
 * one file, the fixture's APK that the installers control carries as an asset, copied whole into its own files. It is
 * not exported: only the app its intent grants read access to (the package installer) reads it, and only for reading.
 * Each open and query is one line, "adb-trace sideload provider &lt;op&gt; path=&lt;path&gt; caller=&lt;package&gt;
 * answer=served|refused ...".
 */
public final class CarrierApkProvider extends ContentProvider {
    static final String AUTHORITY = "org.visadahyu.lab.gapsprobe.installers.apk";
    static final String NAME = "gaps-fixture.apk";
    static final String TYPE = "application/vnd.android.package-archive";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/" + NAME);

    /** The asset copied into the carrier's own files: written to a temporary file, then renamed over the last copy. */
    static synchronized File copy(Context context) throws IOException {
        File file = new File(context.getFilesDir(), NAME);
        File part = new File(context.getFilesDir(), NAME + ".part");
        try (InputStream in = context.getAssets().open(NAME); OutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[16_384];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        if (!part.renameTo(file)) throw new IOException("rename failed: " + part.getName());
        return file;
    }

    /** The copy, made first if there is none yet. */
    static synchronized File file(Context context) throws IOException {
        File file = new File(context.getFilesDir(), NAME);
        return file.isFile() ? file : copy(context);
    }

    static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[16_384];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return isOurs(uri) ? TYPE : null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String head = "provider open path=" + VpnOwner.whole(uri.getPath()) + " mode=" + VpnOwner.whole(mode) + " caller=" + caller();
        if (!isOurs(uri) || !"r".equals(mode)) {
            GapsProbe.out("adb-trace", "sideload", head + " answer=refused reason=" + (isOurs(uri) ? "not-read-only" : "unknown-path"));
            throw new FileNotFoundException("the carrier serves " + NAME + " for reading only");
        }
        try {
            File file = file(getContext());
            ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            GapsProbe.out("adb-trace", "sideload", head + " answer=served bytes=" + file.length());
            return descriptor;
        } catch (IOException e) {
            GapsProbe.out("adb-trace", "sideload", head + " answer=refused " + VpnOwner.error(e));
            throw new FileNotFoundException(e.getClass().getName() + ": " + e.getMessage());
        }
    }

    /** OpenableColumns, as a file manager's provider answers them: the file's name and size. */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String head = "provider query path=" + VpnOwner.whole(uri.getPath()) + " caller=" + caller();
        if (!isOurs(uri)) {
            GapsProbe.out("adb-trace", "sideload", head + " answer=refused reason=unknown-path");
            return null;
        }
        long size;
        try {
            size = file(getContext()).length();
        } catch (IOException e) {
            GapsProbe.out("adb-trace", "sideload", head + " answer=refused " + VpnOwner.error(e));
            return null;
        }
        String[] columns = projection == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        Object[] row = new Object[columns.length];
        int known = 0;
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                row[i] = NAME;
                known++;
            } else if (OpenableColumns.SIZE.equals(columns[i])) {
                row[i] = size;
                known++;
            }
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(row);
        GapsProbe.out("adb-trace", "sideload", head + " answer=served columns=" + VpnOwner.whole(String.join(",", columns)) + " known=" + known);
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

    private static boolean isOurs(Uri uri) {
        return AUTHORITY.equals(uri.getAuthority()) && ("/" + NAME).equals(uri.getPath());
    }

    private String caller() {
        try {
            return VpnOwner.whole(getCallingPackage());
        } catch (RuntimeException e) {
            return "refused:" + e.getClass().getName();
        }
    }
}
