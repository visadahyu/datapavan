package org.visadahyu.datapavan.verifier

import android.content.Context
import org.visadahyu.datapavan.safety.Profile
import kotlin.concurrent.thread

/**
 * What the app does for the check from a second phone as its main process starts, in both editions: a process that was killed in the
 * middle of an answer left its key, and one killed while the camera had the screen may have left a photo; and one that was killed as
 * "Keep nothing on this phone" was turned on may have left what that deletes. None waits for the next
 * answer. On a thread of its own, since a keystore may take its time; an answer begun meanwhile waits for the sweep, and loses nothing
 * to it ([Answering]).
 */
internal object SecondPhoneStart {
    fun begin(context: Context) {
        thread(name = "second-phone-start", isDaemon = true) {
            sweep({ if (Profile.on(context)) SecondPhoneKept.forget(context) }, { recognisersOnThisPhone(context).sweep() }, { Pictures.photos.deleteOlder(context, Pictures.LEFT_AFTER_MS) })
        }
    }

    /** Each of [steps], whatever became of the one before: a phone whose keystore fails still loses its photos, and still starts. */
    fun sweep(vararg steps: () -> Unit) = steps.forEach { step ->
        try {
            step()
        } catch (_: Exception) {
            // The next start tries again.
        }
    }
}
