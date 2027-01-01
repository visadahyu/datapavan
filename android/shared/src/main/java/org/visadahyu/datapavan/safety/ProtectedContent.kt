package org.visadahyu.datapavan.safety

import android.content.ClipboardManager
import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.AndroidClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/**
 * The root of every screen of both editions (ADR 0047's table, the keyboard and clipboard rows; W9, part 1, decision
 * 7). With the profile on, every Compose text field beneath asks the keyboard not to learn from what is typed
 * (`IME_FLAG_NO_PERSONALIZED_LEARNING`), as Signal's "Incognito keyboard" does, so that a field added later is covered
 * with no change of its own. Keyboards may ignore the flag, and the profile's screen says so. It covers Compose's
 * fields only; neither edition has another kind.
 *
 * Every copy Compose makes beneath (a selection's "Copy", a text field's) goes through [SensitiveCopy], marked
 * sensitive under the profile, as the app's own copies are (review C3).
 *
 * Both are in place whatever the switch says, and the switch is read as each field opens the keyboard
 * ([Profile.state]), so that turning it on or off does not make the screen anew (review C4).
 */
@Composable
fun ProtectedContent(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val clipboard = remember(context) { SensitiveClipboard(context) }
    CompositionLocalProvider(LocalClipboard provides clipboard) {
        Learning({ !Profile.state.value }, content)
    }
}

/**
 * A field beneath this asks the keyboard not to learn from what is typed whatever the switch says: what it holds is somebody else's, and would stay in the keyboard's suggestions, and
 * perhaps in its account, after it was forgotten here.
 */
@Composable
fun NeverLearned(content: @Composable () -> Unit) = Learning({ false }, content)

/** The keyboard may learn from what is typed beneath this only where it [may], asked as each field opens it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Learning(may: () -> Boolean, content: @Composable () -> Unit) {
    // One and the same for as long as it stands: Compose begins the keyboard's session anew where another one comes while somebody types.
    val interceptor = remember(may) {
        PlatformTextInputInterceptor { request, nextHandler ->
            val quiet = object : PlatformTextInputMethodRequest by request {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
                    request.createInputConnection(outAttributes).also { if (!may()) noLearning(outAttributes) }
            }
            nextHandler.startInputMethod(quiet)
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

/**
 * Compose's clipboard for [ProtectedContent]: read as the platform's, written only through [SensitiveCopy]. It is an
 * [AndroidClipboard], which Compose marks as visible for tests, because Foundation's text fields reach the platform's
 * clipboard through that interface alone (`nativeClipboardManager`, to offer Paste) and fail on any other.
 */
@android.annotation.SuppressLint("VisibleForTests")
private class SensitiveClipboard(private val context: Context) : AndroidClipboard {
    override val clipboardManager: ClipboardManager
        get() = checkNotNull(context.getSystemService(ClipboardManager::class.java))

    override suspend fun getClipEntry(): ClipEntry? = clipboardManager.primaryClip?.let(::ClipEntry)

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val clip = clipEntry?.clipData
        if (clip == null) SensitiveCopy.forget(context) else SensitiveCopy.copy(context, clip, secret = false)
    }
}

/** Adds the flag to a field's attributes; pure, for the JVM tests. */
fun noLearning(attributes: EditorInfo) {
    attributes.imeOptions = attributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
}
