package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Split
import org.visadahyu.datapavan.network.activity.SplitRows
import org.visadahyu.datapavan.network.activity.SplitSay

/** What an app sent on one day of its history, by the kinds of its destinations, in the words of [SplitRows]: no colour and no mark. */
@Composable
internal fun SplitLines(split: Split?, tunnelNames: Map<Long, String>) = SplitColumn(SplitRows.says(split), tunnelNames, "history-split", headings = true)

/** The same of what it sent in the time that "Now" shows, on its row, whose name is above it: no order goes by it. */
@Composable
internal fun NowSplitLines(split: Split?) = SplitColumn(SplitRows.now(split), emptyMap(), "now-split", headings = false)

@Composable
private fun SplitColumn(says: List<SplitSay>, tunnelNames: Map<Long, String>, tag: String, headings: Boolean) {
    if (says.isEmpty()) return
    val context = LocalContext.current
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (say in says) {
            val with = say.sizes.map { size(context, it) } +
                listOfNotNull(say.tunnel?.let { tunnelNames[it] ?: stringResource(R.string.tunnel_removed_name) }, say.why?.let { whyName(it) })
            val text = stringResource(say.words, *with.toTypedArray())
            if (say.heading && headings) {
                Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            } else {
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
