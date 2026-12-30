package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.MarkRows
import org.visadahyu.datapavan.network.activity.PastRows
import org.visadahyu.datapavan.network.activity.PastSay
import org.visadahyu.datapavan.network.activity.PastView

/** The day shown of an app's history beside the days kept before it, in the words of [PastRows]: a mark is a heading over its sentences, and has no
 * colour. What is the same on every app's page opens behind one tap ([PastRows.how]). */
@Composable
internal fun PastLines(view: PastView) {
    Column(Modifier.testTag("history-past"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.past_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        for (say in PastRows.says(view)) PastLine(say)
        val how = PastRows.how(view)
        if (how.isNotEmpty()) {
            var open by rememberSaveable { mutableStateOf(false) }
            TextButton(
                onClick = { open = !open },
                modifier = Modifier.testTag("past-how").semantics { if (open) collapse { open = false; true } else expand { open = true; true } },
            ) { Text(stringResource(R.string.past_how)) }
            if (open) for (say in how) PastLine(say)
        }
    }
}

/** One line of the comparison, as an app's history and its row in "Now" say it. */
@Composable
internal fun PastLine(say: PastSay) {
    val context = LocalContext.current
    val with = say.sizes.map { size(context, it) } + listOfNotNull(say.date?.let(::dateText))
    val text = if (say.number != null) {
        pluralStringResource(say.words, say.number, say.number, *with.toTypedArray())
    } else {
        stringResource(say.words, *with.toTypedArray())
    }
    if (say.heading) {
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    } else {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Below the rows of "Now": the apps marked today or yesterday that have none of their own ([MarkRows.quiet]); a tap opens the history at the day. */
@Composable
internal fun MarkedQuiet(quiet: List<MarkRows.Quiet>, onMarked: (Int, Int) -> Unit) {
    if (quiet.isEmpty()) return
    Column(Modifier.testTag("now-marked-quiet"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.now_marked_quiet), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.now_marked_tap), style = MaterialTheme.typography.bodySmall)
        for (app in quiet) TextButton(onClick = { onMarked(app.uid, app.index) }) { Text(app.name) }
    }
}

/** A local day, given as days since 1970, as the phone writes a date. */
internal fun dateText(day: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(LocalDate.ofEpochDay(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()))
