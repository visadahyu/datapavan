package org.visadahyu.datapavan.network.ui

import android.text.format.DateUtils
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Date
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.KeptRows
import org.visadahyu.datapavan.network.activity.KeptSay
import org.visadahyu.datapavan.network.activity.KeptValue
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/*
 * The lines of "Now" on connections that apps kept open while they were not in use (DESIGN §13.3, BH7), whose words and rules are
 * [KeptRows]'. No colour, no count of such apps and no place of their own in the order of the apps: they are facts beside others.
 */

/** Under a destination, what is said of a connection to it that the app kept open, in the window shown. */
@Composable
internal fun KeptPlaceLines(kept: Snapshot.Kept?, view: NowView) {
    val snapshot = view.snapshot ?: return
    val said = KeptRows.shown(kept, snapshot, view.window) ?: return
    Column(Modifier.testTag("now-kept"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (say in KeptRows.lines(said, snapshot.taken)) Text(keptText(say, view), style = MaterialTheme.typography.bodySmall)
    }
}

/** In an app's row, what is said of its connections whose destination is not kept. */
@Composable
internal fun KeptAloneLines(app: Snapshot.App, view: NowView) {
    val lines = view.snapshot?.let { KeptRows.alone(app, it, view.window) }.orEmpty()
    if (lines.isEmpty()) return
    Column(Modifier.testTag("now-kept"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (say in lines) Text(keptText(say, view), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Once in the row of an app that kept a connection open: that it is a push service, if it is, and what such a connection can be. */
@Composable
internal fun KeptMeaning(app: Snapshot.App, view: NowView) {
    val snapshot = view.snapshot ?: return
    if (!KeptRows.any(app, snapshot, view.window)) return
    KeptRows.push(view.names[app.uid]?.packages.orEmpty(), view.push)?.let { Text(keptText(it, view), style = MaterialTheme.typography.bodyMedium) }
    Text(stringResource(R.string.kept_meaning), style = MaterialTheme.typography.bodySmall)
}

/** What ended while the screen was off, longer ago than any window shows: the first few, and all on request. [above]: the apps whose rows stand over it. */
@Composable
internal fun KeptWhileOff(view: NowView, above: List<Snapshot.App>) {
    val snapshot = view.snapshot ?: return
    val only = view.only
    val ended = KeptRows.ended(snapshot, only?.let { app -> { uid: Int -> view.names[uid]?.packages?.contains(app) == true } })
    if (ended.isEmpty()) return
    var all by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.testTag("now-kept-off"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.kept_off_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for (one in if (all) ended else ended.take(ENDED_SHOWN)) {
            Text(keptText(one.to, view), style = MaterialTheme.typography.bodyLarge)
            for (say in one.lines) Text(keptText(say, view), style = MaterialTheme.typography.bodySmall)
            KeptRows.push(view.names[one.uid]?.packages.orEmpty(), view.push)?.let { Text(keptText(it, view), style = MaterialTheme.typography.bodySmall) }
        }
        if (!all && ended.size > ENDED_SHOWN) {
            val more = ended.size - ENDED_SHOWN
            TextButton(onClick = { all = true }) { Text(pluralStringResource(R.plurals.kept_off_more, more, more)) }
        }
        Text(stringResource(R.string.kept_off_note), style = MaterialTheme.typography.bodySmall)
        if (KeptRows.meansBelow(above, snapshot, view.window)) Text(stringResource(R.string.kept_meaning), style = MaterialTheme.typography.bodySmall)
    }
}

/** A sentence in the app's language: times by the phone's own clock, each value isolated from the sentence around it. */
@Composable
private fun keptText(say: KeptSay, view: NowView): String {
    say.many?.let { return pluralStringResource(it, say.count, say.count) }
    val with = say.with.map { value -> valueText(value, view) }.toTypedArray()
    return stringResource(say.words, *with)
}

/** A length of time inside a sentence: under three minutes in seconds, which tell a rhythm or a short time from another. */
@Composable
internal fun lengthText(seconds: Int): String =
    isolate(if (seconds < 180) pluralStringResource(R.plurals.now_seconds, seconds, seconds) else duration(seconds * 1_000L))

@Composable
private fun valueText(value: KeptValue, view: NowView): String = when (value) {
    is KeptValue.Length -> lengthText((value.ms / 1_000).toInt())
    is KeptValue.Time -> isolate(
        if (value.day) {
            DateUtils.formatDateTime(LocalContext.current, value.wall, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE)
        } else {
            android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(Date(value.wall))
        },
    )
    is KeptValue.Size -> size(LocalContext.current, value.bytes)
    is KeptValue.App -> label(view.names[value.uid], value.uid)
    is KeptValue.Place -> isolateLtr(value.name)
    is KeptValue.Tunnel -> tunnelName(view, value.number)
}

/** How many of what ended while the screen was off show before the user asks for all. */
private const val ENDED_SHOWN = 3
