package org.visadahyu.lab.bytefixture;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** What Android sends for an app: a file by its DownloadManager, and the lookups of names by its resolver. */
final class ByteAndroid {
    private static final long DOWNLOAD_WAIT_MS = 120_000;
    private static final long LOOKUPS_WAIT_MS = 60_000;

    private ByteAndroid() {}

    static void download(Context context, String server, String name, long asked, int pace, ByteWork.Moved moved) throws Exception {
        java.net.InetSocketAddress at = ByteTraffic.address(server);
        Uri uri = Uri.parse("http://" + at.getHostString() + ":" + at.getPort() + "/down/" + asked + "/" + name + "/" + pace);
        DownloadManager manager = context.getSystemService(DownloadManager.class);
        long id = manager.enqueue(new DownloadManager.Request(uri)
                .setTitle("Byte fixture (lab)")
                .setDestinationInExternalFilesDir(context, null, name + ".bin"));
        long deadline = SystemClock.elapsedRealtime() + DOWNLOAD_WAIT_MS;
        int status = 0;
        int reason = 0;
        try {
            while (SystemClock.elapsedRealtime() < deadline) {
                try (Cursor row = manager.query(new DownloadManager.Query().setFilterById(id))) {
                    if (row != null && row.moveToFirst()) {
                        status = row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        reason = row.getInt(row.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                        moved.bytes = Math.max(0, row.getLong(row.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)));
                    }
                }
                if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) break;
                SystemClock.sleep(300);
            }
        } finally {
            // Removes the file too.
            manager.remove(id);
        }
        if (status != DownloadManager.STATUS_SUCCESSFUL) moved.error = "download-status-" + status + "-reason-" + reason;
    }

    /**
     * Names under .invalid, which no resolver knows (RFC 6761), each asked once: no answer comes from a cache. No label may
     * pass 63 characters, or nothing is asked.
     */
    static void lookUp(String run, String name, long count, ByteWork.Moved moved) {
        long deadline = SystemClock.elapsedRealtime() + LOOKUPS_WAIT_MS;
        for (long i = 0; i < count && SystemClock.elapsedRealtime() < deadline; i++) {
            try {
                InetAddress.getByName(run + "-" + name + "-" + i + ".a-name-of-the-lab-that-does-not-exist.bh4.invalid");
            } catch (UnknownHostException e) {
                // As meant.
            }
            moved.datagrams++;
        }
        if (moved.datagrams < count) moved.error = "lookups-out-of-time";
    }
}
