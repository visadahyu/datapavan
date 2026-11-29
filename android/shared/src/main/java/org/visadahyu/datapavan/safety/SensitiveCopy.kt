package org.visadahyu.datapavan.safety

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Every copy either edition makes to the clipboard (ADR 0047's table, decision 7 of W9's part 1): the only caller of
 * `setPrimaryClip`, which `scripts/check.sh android` holds to this file. A secret (the chain's password) is always
 * marked sensitive, as before; with the profile on every copy is, so that Android's clipboard preview does not show
 * it. The extra is `ClipDescription.EXTRA_IS_SENSITIVE` from Android 13, and its string on 10 to 12, which some
 * keyboards read.
 */
object SensitiveCopy {
    /** The extra's name on Android 10 to 12, where the constant does not exist yet. */
    const val EXTRA_BEFORE_33 = "android.content.extra.IS_SENSITIVE"

    /** Whether this process copied something since it started: a wipe then clears the clipboard ([forget]). */
    @Volatile
    private var copied = false

    /** Copies [text] under [label]; [secret] marks it sensitive whatever the profile says. */
    fun copy(context: Context, label: String, text: String, secret: Boolean) {
        val clip = ClipData.newPlainText(label, text)
        if (secret || Profile.on(context)) {
            clip.description.extras = PersistableBundle().apply { putBoolean(extra(), true) }
        }
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        copied = true
    }

    /**
     * At a wipe (decision 4's audit, minor): the clipboard is cleared where this process copied to it. Android lets an
     * app in the background clear the clipboard but not read it, so a copy another app made after Datapavan's goes too.
     */
    fun forget(context: Context) {
        if (!copied) return
        context.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip()
        copied = false
    }

    private fun extra(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else EXTRA_BEFORE_33
}
