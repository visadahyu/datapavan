package org.visadahyu.datapavan.safety

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import org.visadahyu.datapavan.shared.R
import org.visadahyu.datapavan.text.inAppLanguage

/**
 * Every text of the shared screens (ADR 0047's question, switch, wipe and PanicKit), marked as written in the language
 * of the strings shown, so that TalkBack reads it with that language's voice when the phone speaks another;
 * placeholders between isolates keep the phone's (inAppLanguage). The app's and the network part's own Text do the same
 * for theirs. Round B's TalkBack walk (W9 part 4, 2026-12-05) found these screens read in the phone's voice once their
 * strings were translated.
 */
@Composable
internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
) {
    // The language the strings shown are in, which Android chose from the phone's languages and this module's
    // translations; not the phone's first language, which may be one Datapavan has no strings in.
    val language = stringResource(R.string.text_language)
    androidx.compose.material3.Text(
        remember(text, language) { inAppLanguage(text, language) },
        modifier = modifier,
        color = color,
        style = style,
    )
}
