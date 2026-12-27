package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import org.visadahyu.datapavan.network.activity.SendingRows
import org.visadahyu.datapavan.network.activity.SendingSay
import org.visadahyu.datapavan.ui.isolate

/** That an app kept sending, on its row in "Now" and on its own page, in the words of [SendingRows]: no colour, no mark, and all of them together. */
@Composable
internal fun SendingLines(says: List<SendingSay>, tag: String) {
    if (says.isEmpty()) return
    val numbers = NumberFormat.getIntegerInstance()
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (say in says) {
            val with = listOfNotNull(say.seconds?.let { lengthText(it) }) + say.numbers.map { isolate(numbers.format(it)) }
            val text = if (say.many != null) pluralStringResource(say.many, say.times, say.times) else stringResource(say.words, *with.toTypedArray())
            if (say.heading) {
                Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            } else {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
