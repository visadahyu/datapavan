package org.visadahyu.datapavan.verifier

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import org.visadahyu.datapavan.qr.PhotoFiles
import org.visadahyu.datapavan.safety.Stores
import java.io.IOException

/**
 * Pictures of another phone's codes, beside the live camera that Basic has ([LiveCamera]; ADR 0071, decision 11): photos that the phone's own
 * camera app takes into a file of ours ([photos]), deleted once it is read, and pictures picked with Android's own picker
 * (`PickMultipleVisualMedia`), which stay where they are. Bounds on how many and how long they are come first, before anything of one
 * is read; the rest is [SecondPhoneService]'s.
 */
internal object Pictures {
    /** The photos of the codes; a question's is one too. */
    val photos = PhotoFiles(Stores.CODE_PHOTOS.name, "codes")

    /** The most pictures taken from the picker at once: every code of the longest answer, twice. */
    const val MOST = 2 * AnswerCodes.MOST

    /** The longest file that is opened, in bytes: a phone camera's largest photos are some 50 MB. */
    const val LONGEST = 64L shl 20

    /** Whether [picture]'s file is too long. A pipe has no length to say; its reader has only so much time. */
    fun isTooLong(picture: ParcelFileDescriptor): Boolean = picture.statSize > LONGEST

    /** The picture behind [uri], which Android's picker gave, or null where it cannot be opened. */
    fun open(context: Context, uri: Uri): ParcelFileDescriptor? = try {
        context.contentResolver.openFileDescriptor(uri, "r")
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * What a start of the app deletes of the photos: those older than a question holds. No younger one, since Android may end the app
     * while the camera has the screen, and the photo belongs to a screen that is coming back.
     */
    const val LEFT_AFTER_MS = Asked.HOLDS_MILLIS
}

/** The app's FileProvider for [Pictures.photos], a class of its own beside the network part's (AndroidManifest.xml). */
class CodePhotosProvider : FileProvider()
