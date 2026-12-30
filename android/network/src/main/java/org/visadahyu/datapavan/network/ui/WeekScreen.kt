package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.Week
import org.visadahyu.datapavan.network.activity.WeekRows
import org.visadahyu.datapavan.network.activity.WeekSay
import org.visadahyu.datapavan.network.activity.WeekView
import org.visadahyu.datapavan.ui.isolate

/** What the page of the last seven days does: opens, closes, leads to an app's day (as days since 1970) and to the connection log's settings. */
internal class WeekActions(
    val onOpen: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onDay: (uid: Int, day: Long) -> Unit = { _, _ -> },
    val onLog: () -> Unit = {},
)

/**
 * "The last seven days" (ADR 0069): what Datapavan could see comes first, then what is new, then each app by the alphabet, and under them, always, what
 * this page is not. No number orders anything here, and nothing of the microphone or the cameras is on it (ADR 0061, decision 3a).
 */
@Composable
internal fun WeekScreen(view: WeekView, names: Map<Int?, AppNames.Named>, state: LazyListState, actions: WeekActions) {
    LazyColumn(
        state = state,
        modifier = Modifier.safeDrawingPadding().testTag("week"),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = actions.onClose, modifier = Modifier.testTag("week-back")) { Text(stringResource(R.string.history_back)) }
                Text(
                    stringResource(R.string.week_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                when (view) {
                    WeekView.Reading -> Text(stringResource(R.string.week_reading), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    is WeekView.Not -> {
                        Text(stringResource(view.why), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("week-not"))
                        if (view.log) OutlinedButton(onClick = actions.onLog, modifier = Modifier.testTag("week-log")) { Text(stringResource(R.string.week_to_log)) }
                    }
                    is WeekView.Read -> Unit
                }
            }
        }
        if (view is WeekView.Read) week(view, names, actions)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.week(view: WeekView.Read, names: Map<Int?, AppNames.Named>, actions: WeekActions) {
    val week = view.week
    item { Seen(view, names) }
    item { New(week, names, actions) }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(R.string.week_unused)
            Text(stringResource(if (week.apps.isEmpty()) R.string.week_unused_none else R.string.week_unused_order), style = MaterialTheme.typography.bodyMedium)
            if (week.apps.isNotEmpty()) Text(stringResource(R.string.past_means), style = MaterialTheme.typography.bodyMedium)
        }
    }
    item { Apps(week.apps, names, actions, "week-all") }
    if (week.browsers.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading(R.string.week_browsers)
                Text(stringResource(R.string.week_browsers_what), style = MaterialTheme.typography.bodyMedium)
                Apps(week.browsers, names, actions, "week-all-browsers")
            }
        }
    }
    item {
        // Always, whatever stands above: whoever looks for one app must not read its absence as an answer.
        Column(Modifier.testTag("week-limits"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(R.string.week_limits)
            Text(stringResource(R.string.week_not_spy), style = MaterialTheme.typography.bodyLarge)
            if (week.more > 0) Text(pluralStringResource(R.plurals.week_more, week.more, week.more), style = MaterialTheme.typography.bodyMedium)
            if (week.tools.isNotEmpty()) Text(stringResource(R.string.week_tools, named(week.tools, names)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.cannot_see_sender), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.cannot_see_split), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.cannot_see_gaps), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Heading(words: Int) = Text(stringResource(words), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

/** The names of [uids] in one line, in the order of the alphabet. */
@Composable
private fun named(uids: Collection<Int>, names: Map<Int?, AppNames.Named>): String {
    val of = uids.associateWith { label(names[it], it) }
    return WeekRows.sorted(uids, { it }, of::getValue).joinToString(", ") { of.getValue(it) }
}

@Composable
private fun Seen(view: WeekView.Read, names: Map<Int?, AppNames.Named>) {
    val week = view.week
    val context = LocalContext.current
    val body = MaterialTheme.typography.bodyLarge
    Column(Modifier.testTag("week-seen"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(R.string.week_seen)
        Text(stringResource(R.string.week_seen_hours, week.hours, week.of), style = body)
        Text(stringResource(R.string.week_seen_days, dateText(week.first), dateText(week.first + Week.DAYS - 1)), style = body)
        if (week.hours < week.of) Text(stringResource(R.string.week_seen_rest), style = body)
        if (view.outside.isNotEmpty()) Text(stringResource(R.string.week_outside, view.outside.joinToString(", ") { isolate(it) }), style = body)
        if (week.notKept.isNotEmpty()) Text(stringResource(R.string.week_not_kept, named(week.notKept, names)), style = body)
        if (week.unnamed > 0) Text(stringResource(R.string.week_unnamed, size(context, week.unnamed)), style = body)
        if (week.noState > 0) Text(stringResource(R.string.week_no_state, size(context, week.noState)), style = body)
    }
}

@Composable
private fun New(week: Week, names: Map<Int?, AppNames.Named>, actions: WeekActions) = Column(Modifier.testTag("week-new"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Heading(R.string.week_new)
    Text(stringResource(if (week.marked.isEmpty()) R.string.week_new_none else R.string.week_new_marked), style = MaterialTheme.typography.bodyMedium)
    for (mark in week.marked) {
        TextButton(onClick = { actions.onDay(mark.uid, mark.day) }) { Text(stringResource(R.string.week_new_day, label(names[mark.uid], mark.uid), dateText(mark.day))) }
    }
    if (week.installed.isEmpty()) return@Column
    Text(stringResource(R.string.week_new_installed), style = MaterialTheme.typography.bodyMedium)
    val of = week.installed.associate { it.uid to label(names[it.uid], it.uid) }
    for (app in WeekRows.sorted(week.installed, { it.uid }, of::getValue)) {
        TextButton(onClick = { actions.onDay(app.uid, app.last) }) { Text(stringResource(R.string.week_new_day, of.getValue(app.uid), dateText(app.day))) }
        if (!app.listed) Text(stringResource(R.string.week_no_state_only), style = MaterialTheme.typography.bodyMedium)
    }
    Text(stringResource(R.string.week_new_noticed), style = MaterialTheme.typography.bodyMedium)
}

/** The apps by the alphabet, the first [WeekRows.FIRST] and then all by a tap. */
@Composable
private fun Apps(apps: List<Week.Sent>, names: Map<Int?, AppNames.Named>, actions: WeekActions, tag: String) {
    if (apps.isEmpty()) return
    var all by rememberSaveable(tag) { mutableStateOf(false) }
    val of = apps.associate { it.uid to label(names[it.uid], it.uid) }
    val sorted = WeekRows.sorted(apps, { it.uid }, of::getValue)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (app in if (all) sorted else sorted.take(WeekRows.FIRST)) {
            Column(Modifier.testTag("week-app"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = { actions.onDay(app.uid, app.last) }) { Text(of.getValue(app.uid)) }
                val together = names[app.uid]?.packages.orEmpty()
                if (together.size > 1) {
                    Text(stringResource(R.string.now_app_together, together.joinToString(", ") { org.visadahyu.datapavan.ui.isolateLtr(it) }), style = MaterialTheme.typography.bodySmall)
                }
                for (say in WeekRows.says(app)) WeekLine(say)
            }
        }
        if (!all && sorted.size > WeekRows.FIRST) {
            OutlinedButton(onClick = { all = true }, modifier = Modifier.testTag(tag)) { Text(stringResource(R.string.week_all, sorted.size)) }
        }
    }
}

@Composable
private fun WeekLine(say: WeekSay) {
    val context = LocalContext.current
    val with = listOfNotNull(say.size?.let { size(context, it) }, say.kind?.let { stringResource(it) }, say.date?.let(::dateText)).toTypedArray()
    val text = if (say.number != null) pluralStringResource(say.words, say.number, say.number, *with) else stringResource(say.words, *with)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
