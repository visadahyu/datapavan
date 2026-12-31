package org.visadahyu.datapavan.network.tunnel.qr

import org.visadahyu.datapavan.qr.PhotoFiles
import org.visadahyu.datapavan.safety.Stores
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/**
 * A photo of a WireGuard configuration's QR code, taken by the phone's own camera app for the network part (W7, part 2;
 * ADR 0035, question 10): the network part never holds `CAMERA`. The camera writes the photo to a file of the network
 * part's own, in its cache, through a URI of the network part's FileProvider granted for writing to that one file, and
 * revoked once the camera answers. The photo holds the configuration's private key, so the file is deleted right after
 * it is read, when reading fails, when the camera is cancelled, and, for one a crash left, at the network part's next
 * start ([deleteLeftovers]). Since Android 11 only a preinstalled camera answers `ACTION_IMAGE_CAPTURE`; on Android 10
 * the intent names the preinstalled camera itself, so that on every version only the phone's own camera sees the
 * picture. How each step is done is [PhotoFiles]', which the check from a second phone uses too.
 */
object Capture {
    private val photos = PhotoFiles(Stores.QR_CAPTURE.name, "network.capture")

    /** The FileProvider's authority (the network module's manifest). */
    fun authority(context: Context) = photos.authority(context)

    /** A new, empty file for one photo, its name drawn at random. */
    fun newFile(context: Context): File = photos.newFile(context)

    fun uri(context: Context, file: File): Uri = photos.uri(context, file)

    /**
     * The camera's intent for [uri], granted for writing to it alone, or null when the phone has no preinstalled
     * camera that answers it.
     */
    fun intent(context: Context, uri: Uri): Intent? = photos.intent(context, uri)

    /** Takes the grant back, whatever the camera did. */
    fun revoke(context: Context, uri: Uri) = photos.revoke(context, uri)

    /**
     * What the camera's answer gives: the photo [file] read by [read] when the camera took it ([taken]), else nothing; the
     * file is deleted on every path, a read that fails or throws included.
     */
    fun <T> finish(file: File, taken: Boolean, read: (File) -> T): T? = PhotoFiles.finish(file, taken, read)

    /**
     * A photo whose camera never answered, as when the network screen finishes while the camera has it (its task
     * removed from Recents) and the network process lives on (fix round, security review m7): the write grant is taken
     * back by [revoke], so that the camera cannot write the file again, and the file is deleted, whatever the revoke
     * does.
     */
    fun abandon(file: File, revoke: () -> Unit) = PhotoFiles.abandon(file, revoke)

    /** Deletes every photo left but [keep], which a camera may still be writing for a screen that comes back. */
    fun deleteLeftovers(context: Context, keep: String? = null) = photos.deleteLeftovers(context, keep)

    /** Deletes every file in [folder] but [keep]. */
    fun deleteLeftovers(folder: File, keep: String?) = PhotoFiles.deleteLeftovers(folder, keep)
}
