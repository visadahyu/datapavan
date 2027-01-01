package org.visadahyu.datapavan.workload;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.util.Base64;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;

/**
 * A place for files on Android's documents screen that an installed app offers, as a cloud folder's app does, with at most one
 * file in it (ADR 0072, decision 1; scripts/verify-wireguard-import.sh, step 1d). It says of the file that it can be deleted, and
 * deletes it when asked. Datapavan must not offer to: such a provider may stand for a server, and for every device of the user's.
 * {@link WorkActivity}'s extra "document" puts the file there, and "document-there" says whether it still is.
 */
public final class WorkDocuments extends DocumentsProvider {
    /** As the manifest has it. */
    private static final String AUTHORITY = "org.visadahyu.datapavan.workload.documents";
    private static final String NAME = "wg-import-own.conf";
    private static final String TITLE = "Datapavan workload files";
    private static final String DIRECTORY = "files";
    private static final String DOCUMENT = "own";
    private static final String[] ROOT = {
        Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON,
    };
    private static final String[] FILE = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    };

    private static File file(Context context) {
        return new File(context.getFilesDir(), NAME);
    }

    /** Puts a file with these bytes, in Base64, in the place. */
    static void keep(Context context, String base64) {
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            Files.write(file(context).toPath(), bytes);
            // The documents screen keeps the places that each provider named when it first asked, and asks again only when told.
            context.getContentResolver().notifyChange(DocumentsContract.buildRootsUri(AUTHORITY), null);
            Log.i(WorkActivity.TAG, "document kept " + bytes.length);
        } catch (IOException | IllegalArgumentException e) {
            Log.i(WorkActivity.TAG, "document failed " + e.getClass().getSimpleName());
        }
    }

    /** Says whether the file is still there. */
    static void say(Context context) {
        Log.i(WorkActivity.TAG, "document " + (file(context).isFile() ? "there" : "gone"));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        MatrixCursor roots = new MatrixCursor(projection == null ? ROOT : projection);
        // No place at all while it holds nothing, so that the other checks' documents screens are as they were.
        if (file(getContext()).isFile()) {
            roots.newRow().add(Root.COLUMN_ROOT_ID, "own").add(Root.COLUMN_DOCUMENT_ID, DIRECTORY).add(Root.COLUMN_TITLE, TITLE)
                .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY).add(Root.COLUMN_ICON, android.R.drawable.ic_menu_save);
        }
        return roots;
    }

    @Override
    public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor documents = new MatrixCursor(projection == null ? FILE : projection);
        if (DIRECTORY.equals(id)) {
            documents.newRow().add(Document.COLUMN_DOCUMENT_ID, DIRECTORY).add(Document.COLUMN_DISPLAY_NAME, TITLE)
                .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR).add(Document.COLUMN_FLAGS, 0);
        } else {
            add(documents, known(id));
        }
        return documents;
    }

    @Override
    public Cursor queryChildDocuments(String parent, String[] projection, String order) {
        MatrixCursor documents = new MatrixCursor(projection == null ? FILE : projection);
        if (DIRECTORY.equals(parent) && file(getContext()).isFile()) add(documents, file(getContext()));
        return documents;
    }

    private static void add(MatrixCursor documents, File file) {
        documents.newRow().add(Document.COLUMN_DOCUMENT_ID, DOCUMENT).add(Document.COLUMN_DISPLAY_NAME, NAME)
            .add(Document.COLUMN_MIME_TYPE, "application/octet-stream").add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_DELETE)
            .add(Document.COLUMN_SIZE, file.length()).add(Document.COLUMN_LAST_MODIFIED, file.lastModified());
    }

    private File known(String id) throws FileNotFoundException {
        File file = file(getContext());
        if (!DOCUMENT.equals(id) || !file.isFile()) throw new FileNotFoundException(id);
        return file;
    }

    @Override
    public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
        return ParcelFileDescriptor.open(known(id), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public void deleteDocument(String id) throws FileNotFoundException {
        boolean deleted = known(id).delete();
        Log.i(WorkActivity.TAG, "document deleted " + deleted);
    }
}
