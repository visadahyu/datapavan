package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.Week
import org.visadahyu.datapavan.network.activity.WeekRows
import org.visadahyu.datapavan.network.activity.WeekSay
import org.visadahyu.datapavan.network.activity.WeekView
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/** How long the first sentence is one that a screen reader says by itself. */
private const val SAID_MS = 2_000L

/** What the page of the last seven days does: opens, closes, leads to an app's day (as days since 1970) and to the connection log's settings. */
internal class WeekActions(
    val onOpen: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onDay: (uid: Int, day: Long) -> Unit = { _, _ -> },
    val onLog: () -> Unit = {},
)

/** Where the user was on the page, held above it so that coming back from an app's page finds it: the list's place, and which lists are shown whole. */
internal class WeekPlace(val list: LazyListState, val whole: Set<Int>, val onWhole: (Int) -> Unit)

/**
 * "The last seven days" (ADR 0069): what Datapavan could see comes first, then what is new, then each app by the alphabet, and under them, always, what
 * this page is not. No number orders anything here, and nothing of the microphone or the cameras is on it (ADR 0061, decision 3a).
 */
@Composable
internal fun WeekScreen(view: WeekView, names: Map<Int?, AppNames.Named>, place: WeekPlace, actions: WeekActions) {
    if (view is WeekView.Read) {
        LazyColumn(
            state = place.list,
            modifier = Modifier.safeDrawingPadding().testTag("week"),
            contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Head(actions) }
            week(view, names, place, actions)
        }
        return
    }
    // Not in the list: with one item in it, the list would forget where the user was.
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp).testTag("week"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Head(actions)
        if (view is WeekView.Not) {
            Text(stringResource(view.why), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("week-not"))
            if (view.log) OutlinedButton(onClick = actions.onLog, modifier = Modifier.testTag("week-log")) { Text(stringResource(R.string.week_to_log)) }
        } else {
            Text(stringResource(R.string.week_reading), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun Head(actions: WeekActions) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    TextButton(onClick = actions.onClose, modifier = Modifier.testTag("week-back")) { Text(stringResource(R.string.history_back)) }
    Text(
        stringResource(R.string.week_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}

private fun LazyListScope.week(view: WeekView.Read, names: Map<Int?, AppNames.Named>, place: WeekPlace, actions: WeekActions) {
    val week = view.week
    item { Seen(view, names) }
    item { New(week, names, actions) }
    item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(R.string.week_unused)
            Text(stringResource(WeekRows.over(week)), style = MaterialTheme.typography.bodyMedium)
            if (week.apps.isNotEmpty() || week.browsers.isNotEmpty()) {
                Text(stringResource(R.string.past_means), style = MaterialTheme.typography.bodyMedium)
                if (WeekRows.notified(week)) Text(stringResource(R.string.week_notification_means), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    apps(week.apps, names, place, actions, R.string.week_all)
    if (week.browsers.isNotEmpty()) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading(R.string.week_browsers)
                Text(stringResource(R.string.week_browsers_what), style = MaterialTheme.typography.bodyMedium)
            }
        }
        apps(week.browsers, names, place, actions, R.string.week_all_browsers)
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
        // The reading's end, said once by a screen reader: its beginning promised as much as a minute.
        var said by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(SAID_MS)
            said = true
        }
        Text(stringResource(R.string.week_seen_hours, week.hours, week.of), style = body, modifier = if (said) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Text(stringResource(R.string.week_seen_days, dateText(week.first), dateText(week.first + Week.DAYS - 1)), style = body)
        if (week.hours < week.of) Text(stringResource(R.string.week_seen_rest), style = body)
        if (view.off) Text(stringResource(R.string.week_vpn_off), style = body)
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
    // Of these apps, so under what they are, and before the way to what can be done about them.
    Text(stringResource(R.string.week_new_noticed), style = MaterialTheme.typography.bodyMedium)
    val of = week.installed.associate { it.uid to label(names[it.uid], it.uid) }
    for (app in WeekRows.sorted(week.installed, { it.uid }, of::getValue)) {
        TextButton(onClick = { actions.onDay(app.uid, app.last) }) { Text(stringResource(R.string.week_new_day, of.getValue(app.uid), dateText(app.day))) }
        app.why?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * The apps by the alphabet, an item each: the first [WeekRows.FIRST], and all by a tap on the button over them, whose words are [all]. It stands over them and
 * stays there, so that whoever goes through the page by a screen reader keeps their place.
 */
private fun LazyListScope.apps(apps: List<Week.Sent>, names: Map<Int?, AppNames.Named>, place: WeekPlace, actions: WeekActions, all: Int) {
    if (apps.isEmpty()) return
    val sorted = WeekRows.sorted(apps, { it.uid }) { names[it]?.label.orEmpty() }
    val whole = all in place.whole
    if (sorted.size > WeekRows.FIRST) {
        item(key = "all-$all") {
            OutlinedButton(onClick = { place.onWhole(all) }, modifier = Modifier.testTag("week-all")) {
                Text(if (whole) stringResource(R.string.week_first) else stringResource(all, sorted.size))
            }
        }
    }
    items(if (whole) sorted else sorted.take(WeekRows.FIRST), key = { it.uid }) { app ->
        Column(Modifier.testTag("week-app"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { actions.onDay(app.uid, app.last) }) { Text(label(names[app.uid], app.uid)) }
            val together = names[app.uid]?.packages.orEmpty()
            if (together.size > 1) {
                Text(stringResource(R.string.now_app_together, together.joinToString(", ") { isolateLtr(it) }), style = MaterialTheme.typography.bodySmall)
            }
            for (say in WeekRows.says(app)) WeekLine(say)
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
