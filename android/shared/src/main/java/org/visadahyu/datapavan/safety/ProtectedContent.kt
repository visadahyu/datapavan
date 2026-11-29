package org.visadahyu.datapavan.safety

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/**
 * The root of every screen of both editions (ADR 0047's table, the keyboard row; W9, part 1, decision 7): with the
 * profile on, every Compose text field beneath asks the keyboard not to learn from what is typed
 * (`IME_FLAG_NO_PERSONALIZED_LEARNING`), as Signal's "Incognito keyboard" does, so that a field added later is covered
 * with no change of its own. Keyboards may ignore the flag, and the profile's screen says so. It covers Compose's
 * fields only; neither edition has another kind.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProtectedContent(content: @Composable () -> Unit) {
    val on by Profile.state.collectAsState()
    if (!on) {
        content()
        return
    }
    InterceptPlatformTextInput(
        interceptor = { request, nextHandler ->
            val quiet = object : PlatformTextInputMethodRequest by request {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
                    request.createInputConnection(outAttributes).also { noLearning(outAttributes) }
            }
            nextHandler.startInputMethod(quiet)
        },
        content = content,
    )
}

/** Adds the flag to a field's attributes; pure, for the JVM tests. */
fun noLearning(attributes: EditorInfo) {
    attributes.imeOptions = attributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
}
