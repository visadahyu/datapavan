package org.visadahyu.datapavan.network.tunnel

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import androidx.core.net.toUri

/**
 * The document the user chose for a configuration, as Android has it: its bytes, whether it may be deleted ([PickedFile.mayDelete])
 * and its deletion (ADR 0072, decision 1). No lasting leave to it is taken, since Android would keep a record of its address.
 * Each asks the document's provider: never on the main thread.
 */
internal object PickedDocument {
    /** The document's bytes, at most [Import.MAX_TEXT], within [DocumentRead.LIMIT_MS]. */
    fun read(context: Context, uri: Uri): DocumentRead.Result {
        val cancel = CancellationSignal()
        return DocumentRead.read(DocumentRead.LIMIT_MS, Import.MAX_TEXT, onLate = cancel::cancel) {
            context.contentResolver.openFileDescriptor(uri, "r", cancel)?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }
        }
    }

    /** Whether Android lets it be deleted, and it lies in the phone's own storage. */
    fun mayDelete(context: Context, uri: Uri): Boolean = try {
        PickedFile.mayDelete(
            uri.authority,
            document = { if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else null },
            // Android 11 and later tell of it because Advanced may see every app (QUERY_ALL_PACKAGES, ADR 0014): no <queries> entry names the two.
            systemApp = { authority ->
                val app = context.packageManager.resolveContentProvider(authority, 0)?.applicationInfo
                app != null && app.flags and ApplicationInfo.FLAG_SYSTEM != 0
            },
            supportsDelete = { flags(context, uri) and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0 },
            link = { link(context, uri) },
        )
    } catch (e: Exception) {
        // A document that its provider no longer has, or refuses, or whose place cannot be read.
        false
    }

    /** Where the file itself lies, as Linux says of it once its provider opened it for this process. */
    private fun link(context: Context, uri: Uri): String? =
        context.contentResolver.openFileDescriptor(uri, "r")?.use { Os.readlink("/proc/self/fd/${it.fd}") }

    private fun flags(context: Context, uri: Uri): Int =
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        } ?: 0

    /** Deletes [file], if it is still the one that was read ([PickedFile.delete]). */
    fun delete(context: Context, file: PickedFile): PickedFile.Deletion {
        val uri = file.address.toUri()
        return file.delete(
            mayDelete = { mayDelete(context, uri) },
            read = { read(context, uri) },
            delete = { DocumentsContract.deleteDocument(context.contentResolver, uri) },
        )
    }
}
