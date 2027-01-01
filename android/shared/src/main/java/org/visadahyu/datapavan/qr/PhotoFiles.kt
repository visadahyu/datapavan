package org.visadahyu.datapavan.qr

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.security.SecureRandom

/**
 * Photos of a QR code that the phone's own camera app takes for this one (ADR 0035, question 10, for Advanced's network part, which never
 * holds `CAMERA`; ADR 0071, decision 11, for the check from a second phone; each has a [folder] of its own, a store of
 * Stores.kt). The camera writes the photo to one file in the app's cache, through a URI of a FileProvider of the app's own
 * ([authority]) granted for writing to that one file, and revoked once the camera answers. Since Android 11 only a preinstalled
 * camera answers `ACTION_IMAGE_CAPTURE`; on Android 10 the intent names the preinstalled camera itself, so that on every version
 * only the phone's own camera sees the picture. The file is deleted right after it is read, and on every other path.
 */
class PhotoFiles(private val folder: String, private val authority: String) {
    private fun folder(context: Context) = File(context.cacheDir, folder) // Stores: QR_CAPTURE, CODE_PHOTOS

    /** The FileProvider's authority, by the app's package. */
    fun authority(context: Context) = "${context.packageName}.$authority"

    /** A new, empty file for one photo, its name drawn at random. */
    fun newFile(context: Context): File {
        val name = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return File(folder(context).apply { mkdirs() }, "$name.jpg").apply { createNewFile() }
    }

    /** The photo of that [name], which a page that is drawn anew still waits for, or null where the name is none of ours. */
    fun file(context: Context, name: String): File? = if (NAME.matches(name)) File(folder(context), name) else null

    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

    /**
     * The camera's intent for [uri], granted for writing to it alone, or null when the phone has no preinstalled
     * camera that answers it.
     */
    fun intent(context: Context, uri: Uri): Intent? {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        // The grant goes with the intent's ClipData; EXTRA_OUTPUT alone carries none.
        intent.clipData = ClipData.newRawUri("", uri)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val camera = preinstalledCamera(context.packageManager, intent) ?: return null
            intent.setPackage(camera)
        }
        return intent
    }

    /** Android 10: the package of a preinstalled app that answers [intent], the phone's own camera. */
    @SuppressLint("QueryPermissionsNeeded") // Every edition sees every app (the app's manifest), and Android 10 hides none.
    private fun preinstalledCamera(packages: PackageManager, intent: Intent): String? {
        @Suppress("DEPRECATION")
        val answering = packages.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return answering.map { it.activityInfo.applicationInfo }
            .firstOrNull { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
            ?.packageName
    }

    /** Takes the grant back, whatever the camera did. */
    fun revoke(context: Context, uri: Uri) {
        context.revokeUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Deletes every photo left but [keep], which a camera may still be writing for a screen that comes back. */
    fun deleteLeftovers(context: Context, keep: String? = null) = deleteLeftovers(folder(context), keep)

    /** Deletes every photo that was begun more than [age] milliseconds before [now]: at a start, when no screen can say yet which one it waits for. */
    fun deleteOlder(context: Context, age: Long, now: Long = System.currentTimeMillis()) = deleteOlder(folder(context), age, now)

    companion object {
        /** As [newFile] draws them. */
        internal val NAME = Regex("[0-9a-f]{24}\\.jpg")

        /**
         * What the camera's answer gives: the photo [file] read by [read] when the camera took it ([taken]), else nothing; the
         * file is deleted on every path, a read that fails or throws included.
         */
        fun <T> finish(file: File, taken: Boolean, read: (File) -> T): T? = try {
            if (taken && file.length() > 0) read(file) else null
        } finally {
            file.delete()
        }

        /**
         * A photo whose camera never answered, as when the screen that asked finishes while the camera has it (its task removed from
         * Recents) and the process lives on: the write grant is taken back by [revoke], so that the camera cannot write the file again,
         * and the file is deleted, whatever the revoke does.
         */
        fun abandon(file: File, revoke: () -> Unit) {
            try {
                revoke()
            } finally {
                file.delete()
            }
        }

        /** Deletes every file in [folder] but [keep]. */
        fun deleteLeftovers(folder: File, keep: String?) {
            folder.listFiles()?.forEach { if (it.name != keep) it.delete() }
        }

        /** Deletes every file in [folder] last written more than [age] milliseconds before [now], or, by a clock that was set back, after it. */
        fun deleteOlder(folder: File, age: Long, now: Long) {
            folder.listFiles()?.forEach { if (now - it.lastModified() !in 0..age) it.delete() }
        }
    }
}
