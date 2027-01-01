package org.visadahyu.datapavan.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppCollector
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Care
import org.visadahyu.datapavan.audit.Change
import org.visadahyu.datapavan.audit.ChangeKind
import org.visadahyu.datapavan.audit.DeviceCollector
import org.visadahyu.datapavan.audit.FloorReason
import org.visadahyu.datapavan.audit.HealthAnswer
import org.visadahyu.datapavan.audit.ItemState
import org.visadahyu.datapavan.audit.Journal
import org.visadahyu.datapavan.audit.JournalCodec
import org.visadahyu.datapavan.audit.JournalEntry
import org.visadahyu.datapavan.audit.JournalSession
import org.visadahyu.datapavan.audit.OpReads
import org.visadahyu.datapavan.audit.Outcome
import org.visadahyu.datapavan.audit.Plan
import org.visadahyu.datapavan.audit.PlanInput
import org.visadahyu.datapavan.audit.PlanItem
import org.visadahyu.datapavan.audit.PlanLevel
import org.visadahyu.datapavan.audit.PlanReason
import org.visadahyu.datapavan.audit.PlanResult
import org.visadahyu.datapavan.audit.Rules
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.SpecialAccess
import org.visadahyu.datapavan.audit.sensorOf
import org.visadahyu.datapavan.safety.SayWrongLine
import java.text.DateFormat
import java.util.Date

private enum class PlanStage { CHOOSE, CARD, SUMMARY }

/**
 * The plan's entry on the overview (ADR 0026, point 7): the question a few days after a session, a
 * note when a change has come back, and the first action of the next session, never a count.
 */
@Composable
internal fun PlanEntry(
    first: PlanItem?,
    due: JournalSession?,
    cameBack: Boolean,
    hasJournal: Boolean,
    onStart: () -> Unit,
    onJournal: () -> Unit,
    onAnswer: (HealthAnswer) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            if (due != null) {
                Text(stringResource(R.string.plan_health_question, dateText(due.start)), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onAnswer(HealthAnswer.WORKS) }) { Text(stringResource(R.string.plan_health_works)) }
                    TextButton(onClick = { onAnswer(HealthAnswer.SOMETHING_WRONG) }) { Text(stringResource(R.string.plan_health_wrong)) }
                }
            }
            if (cameBack) Text(stringResource(R.string.plan_came_back), style = MaterialTheme.typography.bodyMedium)
            Text(
                // On the overview, which whoever opens Datapavan sees first, no name of an app that may watch.
                first?.let { stringResource(R.string.plan_entry_first, if (namedOnOverview(it)) title(it) else stringResource(R.string.filter_control)) }
                    ?: stringResource(R.string.plan_entry_none),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onStart) { Text(stringResource(R.string.plan_open)) }
                if (hasJournal) TextButton(onClick = onJournal) { Text(stringResource(R.string.journal_title)) }
            }
        }
    }
}

/**
 * The remediation plan (ADR 0026): the user picks a level, sees the session's cards, and works
 * through them one by one. Each card opens system screens, reads again what the item concerns when
 * the user comes back, and goes into the journal. [state] is what each item concerned when the audit
 * ran, to leave out what the user kept; [onJournal] stores each change of the journal.
 */
@Composable
internal fun PlanScreen(
    input: PlanInput,
    usageMissing: Boolean,
    journal: Journal,
    state: (PlanItem) -> ItemState,
    insets: PaddingValues,
    onJournal: (Journal) -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onWrong: () -> Unit,
) {
    val context = LocalContext.current
    var level by rememberSaveable { mutableStateOf(journal.sessions.lastOrNull()?.level ?: PlanLevel.LIGHT) }
    var stage by rememberSaveable { mutableStateOf(PlanStage.CHOOSE) }
    var sessionStart by rememberSaveable { mutableLongStateOf(0L) }
    var keys by rememberSaveable { mutableStateOf(listOf<String>()) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var before by rememberSaveable(stateSaver = StateSaver) { mutableStateOf<ItemState?>(null) }
    var after by rememberSaveable(stateSaver = StateSaver) { mutableStateOf<ItemState?>(null) }
    var opened by rememberSaveable { mutableStateOf(listOf<Screen>()) }
    var careAccepted by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var left by rememberSaveable { mutableStateOf(false) }
    // At once where the card opened a system screen before: this screen was not there while another page stood over it, from which the user may have
    // gone to Android's settings and changed what the card concerns.
    var reading by remember { mutableStateOf(rereadsCard(stage == PlanStage.CARD, opened.isNotEmpty())) }
    // This session's cards whose VPN permission Android stopped showing while the user was away (the review's M2).
    var unseen by rememberSaveable { mutableStateOf(listOf<String>()) }
    // Each app's facts as the audit read them, for what Android on this phone does not show of it (ADR 0059).
    val apps = remember(input) { input.apps.associate { it.first.packageName to it.first } }
    val refusedHere = remember(input) { OpReads.refusedHere(input.apps.map { it.first }) }

    val result = remember(input, level) { Plan.items(input, level) }
    // The names of the apps each app is recorded as the installer of, for the card of ADR 0059's point 5.
    val installed = remember(input) {
        val apps = input.apps.map { it.first }
        val names = apps.associate { it.packageName to (it.label ?: it.packageName) }
        Rules.installedBy(apps).mapValues { (_, packages) -> packages.map(names::getValue) }
    }
    val pending = remember(result, journal) { Plan.pending(result.items, journal.kept(), state) }
    val session = pending.take(Plan.SESSION_CARDS)
    // Every level's items, so that a card is found again by its key.
    val byKey = remember(input) { Plan.items(input, PlanLevel.STRICT).items.associateBy(PlanItem::key) }
    val item = keys.getOrNull(index)?.let(byKey::get)

    // Coming back from a system screen reads again what the card concerns. Left counts from the pause, not the stop:
    // Android stops the plan's screen only once the system screen has settled, so a short visit can end with no stop
    // at all (CI run 50055542414, Android 12: Settings in front for 1.3 s, the accessibility service turned off there,
    // and the card, never stopped, read nothing again). A read after a pause that left nothing is the same read again.
    val page = rememberAccessPage()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (leavesCard(event, opened.isNotEmpty())) left = true
            if (event == Lifecycle.Event.ON_RESUME && left) {
                left = false
                reading = true
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(stage, index, reading) {
        if (stage != PlanStage.CARD) return@LaunchedEffect
        if (item == null) {
            // The item went away, for example after the audit ran again.
            stage = PlanStage.SUMMARY
            return@LaunchedEffect
        }
        if (before == null) before = withContext(Dispatchers.IO) { read(context, item).first }
        if (reading) {
            val (now, app) = withContext(Dispatchers.IO) { read(context, item) }
            val start = before ?: now
            // A VPN permission Android no longer shows is as it was, and the card cannot see whether it changed.
            after = Journal.reread(start, now, app)
            if (Journal.vpnUnseen(start, app)) unseen = (unseen + item.key).distinct()
            reading = false
        }
    }

    fun next(keep: Boolean) {
        val current = item ?: return
        val start = before ?: return
        val end = after ?: start
        val outcome = when {
            Journal.changes(start, end).isNotEmpty() -> Outcome.CHANGED
            keep -> Outcome.KEPT
            opened.isNotEmpty() -> Outcome.NOTHING_CHANGED
            else -> Outcome.SKIPPED
        }
        onJournal(journal.withEntry(JournalEntry(sessionStart, System.currentTimeMillis(), current.reason, current.app?.packageName, opened, start, end, outcome)))
        before = null
        after = null
        opened = emptyList()
        careAccepted = false
        if (index + 1 < keys.size) index++ else stage = PlanStage.SUMMARY
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets).testTag("plan"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { TextButton(onClick = if (stage == PlanStage.SUMMARY) onDone else onBack) { Text(stringResource(R.string.back)) } }
        item { Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() }) }
        when (stage) {
            PlanStage.CHOOSE -> {
                item { LevelChoice(level, usageMissing) { level = it } }
                item {
                    SectionTitle(R.string.plan_session_title)
                    if (session.isEmpty()) Text(stringResource(R.string.plan_empty), style = MaterialTheme.typography.bodyMedium)
                }
                items(session, key = { it.key }) { Text("· " + title(it), style = MaterialTheme.typography.bodyMedium) }
                item {
                    if (pending.size > session.size) Note(stringResource(R.string.plan_session_more))
                    if (session.isNotEmpty()) {
                        Button(onClick = {
                            sessionStart = System.currentTimeMillis()
                            onJournal(journal.withSession(JournalSession(sessionStart, level)))
                            keys = session.map { it.key }
                            unseen = emptyList()
                            more = pending.size > session.size
                            index = 0
                            stage = PlanStage.CARD
                        }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.plan_start)) }
                    }
                }
                if (result.leftAlone.isNotEmpty()) item { LeftAlone(result) }
            }
            PlanStage.CARD -> if (item != null) {
                item {
                    PlanCard(
                        item, installed[item.app?.packageName].orEmpty(), index, keys.size, before, after, item.key in unseen, reading,
                        careAccepted || item.care == null,
                        onAccept = { careAccepted = true },
                        heard = item.screens.any { page.heard(item.app?.packageName, it) },
                        onOpen = { screen ->
                            opened = (opened + screen).distinct()
                            item.app?.let { page.left(it, screen) }
                            open(context, screenIntent(context, screen, item.app?.packageName))
                        },
                        onNext = { next(keep = false) },
                        onKeep = { next(keep = true) },
                    )
                }
                item { SayWrongLine(onWrong) }
            }
            PlanStage.SUMMARY -> item {
                val summary = sessionSummary(journal.entriesOf(sessionStart)) { entry ->
                    entry.key in unseen || Journal.cannotSee(entry, entry.packageName?.let(apps::get), refusedHere)
                }
                Summary(summary, byKey, more, onDone = onDone)
            }
        }
    }
}

@Composable
private fun LevelChoice(level: PlanLevel, usageMissing: Boolean, onLevel: (PlanLevel) -> Unit) {
    Column {
        Text(stringResource(R.string.plan_intro), style = MaterialTheme.typography.bodyMedium)
        if (usageMissing) Note(stringResource(R.string.plan_no_usage))
        SectionTitle(R.string.plan_level)
        Column(Modifier.selectableGroup()) {
            PlanLevel.entries.forEach { choice ->
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = choice == level, onClick = { onLevel(choice) }, role = Role.RadioButton)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = choice == level, onClick = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(stringResource(levelName(choice)), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(levelBody(choice)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** One card; [installed] are the names of the apps its app is recorded as the installer of. */
@Composable
private fun PlanCard(
    item: PlanItem,
    installed: List<String>,
    index: Int,
    count: Int,
    before: ItemState?,
    after: ItemState?,
    vpnUnseen: Boolean,
    reading: Boolean,
    careDone: Boolean,
    /** Whether Android noted a change while the user was on one of the card's pages ([AccessPage]). */
    heard: Boolean,
    onAccept: () -> Unit,
    onOpen: (Screen) -> Unit,
    onNext: () -> Unit,
    onKeep: () -> Unit,
) {
    val context = LocalContext.current
    val collector = remember { AppCollector(context) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.plan_card_progress, index + 1, count), style = MaterialTheme.typography.labelMedium)
            Text(title(item), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            // Before what the card advises, since that is what is read first.
            if (item.care == Care.CONTROL) {
                Text(stringResource(R.string.plan_care_control), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
            }
            Text(bodyText(item, installed), style = MaterialTheme.typography.bodyMedium)
            // What Android shows the app holds, then apart what it may also hold, which Android on this phone does not
            // say; their pages follow the card's own buttons (ADR 0059, point 8).
            item.app?.let { app ->
                for (line in planHoldsLines(app)) Text(accessText(line, collector, ::isolate), style = MaterialTheme.typography.bodyMedium)
            }
            if (item.also.isNotEmpty()) {
                Note(stringResource(R.string.plan_also, item.also.map { stringResource(shortName(it)) }.joinedForUser()))
            }
            if (item.trackerPurpose) Note(stringResource(R.string.plan_tracker_note))
            Spacer(Modifier.height(8.dp))
            when {
                before == null -> Text(stringResource(R.string.plan_reading), style = MaterialTheme.typography.bodyMedium)
                !careDone -> {
                    if (item.care != Care.CONTROL) Text(stringResource(R.string.plan_care_untested), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onAccept) { Text(stringResource(R.string.plan_care_continue)) }
                }
                else -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.screens.filter { screenAvailable(it) }.forEach { screen ->
                            OutlinedButton(onClick = { onOpen(screen) }) { Text(screenText(screen)) }
                        }
                    }
                    if (item.app != null && Screen.APP_INFO in item.screens) Note(stringResource(R.string.plan_uninstall_note))
                    if (Screen.DEVICE_ADMINS in item.screens) Note(stringResource(R.string.plan_device_admins_note_quoted, quotedLabel("device_admin")))
                    // Android's labels in the card, said to be Android's own names where this phone gave none (ADR 0054).
                    AndroidLabelsNote(labelKeys(item))
                }
            }
            if (reading) Text(stringResource(R.string.plan_reading), style = MaterialTheme.typography.bodyMedium)
            if (before != null && after != null && !reading) {
                val changes = Journal.changes(before, after)
                Text(
                    when (outcomeText(changes.isEmpty(), item, vpnUnseen, heard)) {
                        R.string.plan_cannot_see -> stringResource(R.string.plan_cannot_see)
                        R.string.access_heard -> stringResource(R.string.access_heard)
                        R.string.plan_nothing_yet -> stringResource(R.string.plan_nothing_yet)
                        else -> stringResource(R.string.plan_changed, changesText(changes, collector))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = onNext, enabled = before != null && !reading) {
                    Text(stringResource(if (index + 1 < count) R.string.plan_next else R.string.plan_finish))
                }
                TextButton(onClick = onKeep, enabled = before != null && !reading) { Text(stringResource(R.string.plan_keep)) }
            }
        }
    }
}

/**
 * One session's cards by how they ended, for its summary (ADR 0026, point 7): those that changed something, those where
 * nothing Datapavan reads changed but something may have where it cannot see ([cannotSee], ADR 0059, the review's
 * M1), those kept, and those left for later, which no longer take the second.
 */
internal data class SessionSummary(
    val changed: List<JournalEntry>,
    val cannotSee: List<JournalEntry>,
    val kept: List<JournalEntry>,
    val later: List<JournalEntry>,
) {
    /** "Nothing changed in this session." only where no card changed and none may have where Datapavan cannot see. */
    val nothingChanged: Boolean get() = changed.isEmpty() && cannotSee.isEmpty()
}

/** [entries] grouped as [SessionSummary] says; [cannotSee] tells a card that ended with nothing read changed apart. */
internal fun sessionSummary(entries: List<JournalEntry>, cannotSee: (JournalEntry) -> Boolean): SessionSummary {
    val unseen = entries.filter { it.outcome == Outcome.NOTHING_CHANGED && cannotSee(it) }
    return SessionSummary(
        changed = entries.filter { it.outcome == Outcome.CHANGED },
        cannotSee = unseen,
        kept = entries.filter { it.outcome == Outcome.KEPT },
        later = entries.filter { (it.outcome == Outcome.SKIPPED || it.outcome == Outcome.NOTHING_CHANGED) && it !in unseen },
    )
}

/** What the session changed, kept and skipped, with the way into the journal. */
@Composable
private fun Summary(summary: SessionSummary, items: Map<String, PlanItem>, more: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val collector = remember { AppCollector(context) }
    Column {
        SectionTitle(R.string.plan_summary_title)
        if (summary.nothingChanged) Text(stringResource(R.string.plan_summary_nothing), style = MaterialTheme.typography.bodyMedium)
        summary.changed.forEach { entry ->
            Text(
                stringResource(R.string.plan_summary_line, entryName(entry, items), changesText(entry.changes, collector)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (summary.cannotSee.isNotEmpty()) {
            Text(stringResource(R.string.plan_summary_cannot_see, summary.cannotSee.map { entryName(it, items) }.joinedForUser()), style = MaterialTheme.typography.bodyMedium)
        }
        val kept = summary.kept
        if (kept.isNotEmpty()) Text(stringResource(R.string.plan_summary_kept, kept.map { entryName(it, items) }.joinedForUser()), style = MaterialTheme.typography.bodyMedium)
        val skipped = summary.later
        if (skipped.isNotEmpty()) Text(stringResource(R.string.plan_summary_skipped, skipped.map { entryName(it, items) }.joinedForUser()), style = MaterialTheme.typography.bodyMedium)
        if (more) Note(stringResource(R.string.plan_session_more))
        Note(stringResource(R.string.plan_summary_journal))
        Button(onClick = onDone, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.plan_done)) }
    }
}

@Composable
private fun LeftAlone(result: PlanResult) {
    Column {
        SectionTitle(R.string.plan_left_alone_title)
        Text(stringResource(R.string.plan_left_alone_body), style = MaterialTheme.typography.bodyMedium)
        result.leftAlone.forEach { (app, reason) ->
            Text(stringResource(R.string.plan_left_alone_line, isolate(app.label ?: app.packageName), stringResource(floorName(reason))), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * The journal (ADR 0026, point 8): every session's cards, newest first, with what changed, what has
 * come back since, and the screens that undo it. [current] is what each entry concerns now; [app] the facts of its app
 * now, which say what Android on this phone refuses to show of it, or null where it is gone; [refusedHere] whether the
 * audit saw Android refuse any app's access on this phone (ADR 0059).
 */
@Composable
internal fun JournalScreen(
    journal: Journal,
    labels: Map<String, String>,
    current: (JournalEntry) -> ItemState,
    app: (JournalEntry) -> AppFacts?,
    refusedHere: Boolean,
    insets: PaddingValues,
    onBack: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val collector = remember { AppCollector(context) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val latest = journal.entries.groupBy { it.key }.mapValues { (_, list) -> list.maxBy { it.at } }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.journal_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.journal_intro), style = MaterialTheme.typography.bodyMedium)
            if (journal.entries.isEmpty()) Text(stringResource(R.string.journal_empty), style = MaterialTheme.typography.bodyMedium)
        }
        journal.sessions.sortedByDescending { it.start }.forEach { session ->
            val entries = journal.entriesOf(session.start)
            if (entries.isEmpty()) return@forEach
            item(key = "session:${session.start}") {
                SectionTitle(R.string.journal_session)
                Text(stringResource(R.string.journal_session_line, dateText(session.start), stringResource(levelName(session.level))), style = MaterialTheme.typography.bodySmall)
            }
            items(entries, key = { "entry:${it.session}:${it.key}" }) { entry ->
                val name = entry.packageName?.let { labels[it] ?: it } ?: stringResource(R.string.journal_phone)
                JournalCard(entry, isolate(name), latest[entry.key] == entry, current(entry), Journal.cannotSee(entry, app(entry), refusedHere), collector)
            }
        }
        if (journal.entries.isNotEmpty() || journal.sessions.isNotEmpty()) {
            item {
                if (!confirming) {
                    TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.journal_delete)) }
                } else {
                    Text(stringResource(R.string.journal_delete_confirm), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { confirming = false; onDelete() }) { Text(stringResource(R.string.journal_delete_yes)) }
                        TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.journal_cancel)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalCard(entry: JournalEntry, name: String, latest: Boolean, current: ItemState, cannotSee: Boolean, collector: AppCollector) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(shortName(entry.reason)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val changes = entry.changes
            Text(
                when (val text = journalOutcomeText(entry, cannotSee)) {
                    R.string.plan_changed -> stringResource(R.string.plan_changed, changesText(changes, collector))
                    else -> stringResource(text)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            // Only the latest entry of an item says what came back, so that older ones do not contradict it.
            if (latest && entry.outcome == Outcome.CHANGED) {
                val back = changes.filter { Journal.cameBack(it, entry.after, current) }
                if (back.isNotEmpty()) Note(stringResource(R.string.journal_came_back, changesText(back, collector)))
                val undoable = changes.filter { it.kind != ChangeKind.UNINSTALLED && it !in back }
                if (undoable.isNotEmpty()) {
                    Note(stringResource(R.string.journal_undo, undoable.map { undoText(it, collector) }.distinct().joinedForUser()))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        entry.opened.filter { screenAvailable(it) }.forEach { screen ->
                            TextButton(onClick = { open(context, screenIntent(context, screen, entry.packageName)) }) { Text(screenText(screen)) }
                        }
                    }
                }
                if (changes.any { it.kind == ChangeKind.UNINSTALLED } && !current.installed) Note(stringResource(R.string.journal_uninstalled))
            }
            if (latest && Journal.debuggingUntold(entry, current, Build.VERSION.SDK_INT)) Note(stringResource(R.string.finding_debugging_untold_body, isolateLtr(Build.VERSION.RELEASE)))
        }
    }
}

/**
 * The journal's words for how a card ended, chosen when the journal is shown from the outcome it stores (JournalCodec,
 * unchanged): where nothing it could read changed and it may have changed where Datapavan cannot see ([cannotSee],
 * Journal.cannotSee), that Datapavan cannot see whether it changed, never that nothing did (ADR 0059, point 8; the
 * coordinator's decision of 2026-12-10).
 */
@StringRes
internal fun journalOutcomeText(entry: JournalEntry, cannotSee: Boolean): Int = when (entry.outcome) {
    Outcome.CHANGED -> R.string.plan_changed
    Outcome.NOTHING_CHANGED -> if (cannotSee) R.string.journal_cannot_see else R.string.journal_nothing_changed
    Outcome.KEPT -> R.string.journal_kept
    Outcome.SKIPPED -> R.string.journal_skipped
}

/**
 * Whether [event] leaves a card that [opened] a system screen, so that its next resume reads again what it concerns: the
 * pause, which every visit to another screen begins with, and not the stop, which Android sends only once that screen
 * has settled and a short visit may never bring (CI run 50055542414, Android 12).
 */
internal fun leavesCard(event: Lifecycle.Event, opened: Boolean): Boolean = opened && event == Lifecycle.Event.ON_PAUSE

/**
 * Whether the plan's screen, made anew [onCard], reads at once what the card concerns: only one that [opened] a system screen says whether something
 * changed. [leavesCard] sees nothing of what happens while the page "If Datapavan is wrong" stands in the plan's place.
 */
internal fun rereadsCard(onCard: Boolean, opened: Boolean): Boolean = onCard && opened

/**
 * Reads again what [item] concerns, off the main thread, with its app's facts: null for the phone's own items and an
 * app gone (the review's M2 of ADR 0059).
 */
private fun read(context: Context, item: PlanItem): Pair<ItemState, AppFacts?> {
    val app = item.app ?: return DeviceCollector(context).planState() to null
    val facts = AppCollector(context).reread(app.packageName)
    return (facts?.let { ItemState.of(it) } ?: ItemState.UNINSTALLED) to facts
}

@Composable
private fun entryName(entry: JournalEntry, items: Map<String, PlanItem>): String =
    entry.packageName?.let { isolate(items[entry.key]?.app?.label ?: it) } ?: stringResource(R.string.journal_phone)

@Composable
private fun title(item: PlanItem): String {
    val name = isolate(item.app?.let { it.label ?: it.packageName }.orEmpty())
    return when (item.reason) {
        PlanReason.WIRELESS_DEBUGGING -> stringResource(R.string.plan_wireless_title)
        PlanReason.CERTIFICATE_AUTHORITY -> stringResource(R.string.plan_authority_title)
        PlanReason.USB_DEBUGGING -> stringResource(R.string.plan_usb_title)
        PlanReason.CONTROL_ACCESS -> stringResource(R.string.plan_control_title, name)
        PlanReason.DOUBTFUL_COPY -> stringResource(R.string.plan_copy_title, name)
        PlanReason.INSTALLS_APPS -> stringResource(R.string.plan_installs_title, name)
        PlanReason.INSTALLED_APPS -> stringResource(R.string.plan_installed_title, name)
        PlanReason.TRAFFIC_SHARING -> stringResource(R.string.plan_sharing_title, name)
        PlanReason.NOT_OPENED_SENSITIVE, PlanReason.NOT_OPENED_OTHER -> {
            val days = item.notOpenedDays ?: 0
            pluralStringResource(R.plurals.plan_not_opened_title, days.toInt(), name, days)
        }
        PlanReason.PREINSTALLED -> stringResource(R.string.plan_preinstalled_title, name)
    }
}

/**
 * A card's text; the cards that send the user to a page or switch name it as Android does (ADR 0054). [installed] are the
 * names of the apps the card's app is recorded as the installer of (ADR 0059, point 5).
 */
@Composable
private fun bodyText(item: PlanItem, installed: List<String>): String = when (val reason = item.reason) {
    PlanReason.WIRELESS_DEBUGGING -> stringResource(R.string.plan_wireless_body_quoted, quotedLabel("developer_options"), quotedLabel("wireless_debugging"))
    PlanReason.CERTIFICATE_AUTHORITY -> stringResource(R.string.plan_authority_body_quoted, quotedLabel("encryption_credentials"))
    PlanReason.USB_DEBUGGING -> stringResource(R.string.plan_usb_body_quoted, quotedLabel("developer_options"), quotedLabel("usb_debugging"))
    PlanReason.CONTROL_ACCESS -> stringResource(R.string.plan_control_body)
    PlanReason.DOUBTFUL_COPY -> stringResource(R.string.plan_copy_body)
    PlanReason.INSTALLS_APPS -> stringResource(R.string.plan_installs_body)
    PlanReason.INSTALLED_APPS -> stringResource(R.string.plan_installed_body, installedNames(installed)) + " " + stringResource(R.string.installer_record_note)
    PlanReason.TRAFFIC_SHARING -> stringResource(R.string.plan_sharing_body)
    PlanReason.NOT_OPENED_SENSITIVE -> if (offersUnusedSwitch(item.screens, Build.VERSION.SDK_INT)) {
        stringResource(R.string.plan_not_opened_sensitive_body_quoted, quotedLabel("unused_app_setting"))
    } else {
        stringResource(R.string.plan_not_opened_sensitive_body_plain)
    }
    PlanReason.NOT_OPENED_OTHER -> stringResource(R.string.plan_not_opened_other_body)
    PlanReason.PREINSTALLED -> stringResource(R.string.plan_preinstalled_body)
}

/**
 * What a card says once the user is back, by whether nothing it can read changed ([unchanged]): never "Nothing has
 * changed yet." where its pages include a kind Android on this phone refused to show, or where the VPN permission its
 * app held can no longer be seen ([vpnUnseen], the review's M2), but that Datapavan cannot see whether it changed (ADR
 * 0059, point 8); or that Android noted a change there, where it did ([heard], [AccessPage]).
 */
@StringRes
internal fun outcomeText(unchanged: Boolean, item: PlanItem, vpnUnseen: Boolean = false, heard: Boolean = false): Int = when {
    !unchanged -> R.string.plan_changed
    vpnUnseen || item.app != null && item.screens.any { it in Plan.unreadScreens(item.app) } ->
        if (heard) R.string.access_heard else R.string.plan_cannot_see
    else -> R.string.plan_nothing_yet
}

/**
 * Whether the card for an app not opened can name the switch that lets Android take its permissions back: only where
 * the plan offers its page ([screens]) and Android has it (11 and later). Elsewhere, as on Android 10 or for a system
 * app, the card names no switch, which the user would look for and not find (the fix round's M2).
 */
internal fun offersUnusedSwitch(screens: List<Screen>, sdk: Int): Boolean =
    Screen.UNUSED_APP_SETTING in screens && screenAvailable(Screen.UNUSED_APP_SETTING, sdk)

/** The Android labels a card shows: those its text quotes, and those of its screens' buttons. */
internal fun labelKeys(item: PlanItem, sdk: Int = Build.VERSION.SDK_INT): List<String> {
    val quoted = when (item.reason) {
        PlanReason.WIRELESS_DEBUGGING -> listOf("developer_options", "wireless_debugging")
        PlanReason.CERTIFICATE_AUTHORITY -> listOf("encryption_credentials")
        PlanReason.USB_DEBUGGING -> listOf("developer_options", "usb_debugging")
        PlanReason.NOT_OPENED_SENSITIVE -> if (offersUnusedSwitch(item.screens, sdk)) listOf("unused_app_setting") else emptyList()
        else -> emptyList()
    }
    val devices = if (Screen.DEVICE_ADMINS in item.screens) listOf("device_admin") else emptyList()
    return quoted + devices + item.screens.filter { screenAvailable(it, sdk) }.mapNotNull(::screenLabel)
}

/** Whether the overview names [item]'s app: not one that holds access to the screen, to notifications or to manage the device. */
internal fun namedOnOverview(item: PlanItem): Boolean = item.care != Care.CONTROL

@StringRes
private fun shortName(reason: PlanReason) = when (reason) {
    PlanReason.WIRELESS_DEBUGGING -> R.string.plan_short_wireless
    PlanReason.CERTIFICATE_AUTHORITY -> R.string.plan_short_authority
    PlanReason.USB_DEBUGGING -> R.string.plan_short_usb
    PlanReason.CONTROL_ACCESS -> R.string.plan_short_control
    PlanReason.DOUBTFUL_COPY -> R.string.plan_short_copy
    PlanReason.INSTALLS_APPS -> R.string.plan_short_installs
    PlanReason.INSTALLED_APPS -> R.string.plan_short_installed
    PlanReason.TRAFFIC_SHARING -> R.string.plan_short_sharing
    PlanReason.NOT_OPENED_SENSITIVE, PlanReason.NOT_OPENED_OTHER -> R.string.plan_short_not_opened
    PlanReason.PREINSTALLED -> R.string.plan_short_preinstalled
}

@StringRes
private fun levelName(level: PlanLevel) = when (level) {
    PlanLevel.LIGHT -> R.string.plan_level_light
    PlanLevel.MEDIUM -> R.string.plan_level_medium
    PlanLevel.STRICT -> R.string.plan_level_strict
}

@StringRes
private fun levelBody(level: PlanLevel) = when (level) {
    PlanLevel.LIGHT -> R.string.plan_level_light_body
    PlanLevel.MEDIUM -> R.string.plan_level_medium_body
    PlanLevel.STRICT -> R.string.plan_level_strict_body
}

/**
 * The Android label a screen's button bears, the name of the page or switch it opens (ADR 0054); null for the app's
 * own page and the security settings, which Datapavan names in its own words: the first is the app's page, titled by
 * the app's name, and Android does not tell an app whether the second opens as "Security", "Security & privacy" or a
 * maker's own page.
 */
internal fun screenLabel(screen: Screen): String? = when (screen) {
    // The unused-apps button opens the app's page, where the switch is: named as the page, not as the switch, which
    // as a button would read as if it paused the app (the switch is quoted in the card's text).
    Screen.APP_INFO, Screen.DEVICE_ADMINS, Screen.SECURITY, Screen.UNUSED_APP_SETTING -> null
    Screen.ACCESSIBILITY -> "accessibility"
    Screen.NOTIFICATION_LISTENER -> "notification_access"
    Screen.INSTALL_UNKNOWN_APPS -> "install_unknown_apps"
    Screen.OVERLAY -> "overlay"
    Screen.USAGE_ACCESS -> "usage_access"
    Screen.ALL_FILES -> "all_files_access"
    Screen.BATTERY -> "battery_optimisation"
    Screen.VPN -> "vpn"
    Screen.DEVELOPER_OPTIONS -> "developer_options"
}

@Composable
private fun screenText(screen: Screen): String = screenLabel(screen)?.let { labelAlone(it) } ?: stringResource(
    when (screen) {
        Screen.DEVICE_ADMINS -> R.string.screen_device_admins
        Screen.SECURITY -> R.string.screen_security
        Screen.UNUSED_APP_SETTING -> R.string.screen_unused
        else -> R.string.screen_app_info
    },
)

@StringRes
private fun floorName(reason: FloorReason) = when (reason) {
    FloorReason.HOME -> R.string.floor_home
    FloorReason.PHONE -> R.string.floor_phone
    FloorReason.SMS -> R.string.floor_sms
    FloorReason.BROWSER -> R.string.floor_browser
    FloorReason.KEYBOARD -> R.string.floor_keyboard
    FloorReason.SCREEN_READER -> R.string.floor_screen_reader
    FloorReason.DEVICE_OWNER -> R.string.floor_device_owner
    FloorReason.PREINSTALLED_ADMIN -> R.string.floor_preinstalled_admin
    FloorReason.INSTALLER -> R.string.floor_installer
    FloorReason.PERMISSION_CONTROLLER -> R.string.floor_permissions
    FloorReason.DATAPAVAN -> R.string.floor_datapavan
    FloorReason.CORE -> R.string.floor_core
    FloorReason.TELEPHONY -> R.string.floor_telephony
    FloorReason.EMERGENCY -> R.string.floor_emergency
    FloorReason.UPDATES -> R.string.floor_updates
    FloorReason.SETUP -> R.string.floor_setup
    FloorReason.TIME_ZONE -> R.string.floor_time_zone
    FloorReason.CONNECTIVITY -> R.string.floor_connectivity
    FloorReason.DEVICE_LOCK -> R.string.floor_device_lock
}

/** A permission's name: a sensor's short name, or Android's label. */
@Composable
private fun permissionName(permission: String, collector: AppCollector): String =
    sensorOf(permission)?.let { stringResource(sensorName(it)) } ?: isolate(collector.permissionLabel(permission))

/** The changes as the user reads them; precise and approximate location both read as location. */
@Composable
private fun changesText(changes: List<Change>, collector: AppCollector): String =
    changes.map { changeText(it, collector) }.distinct().joinedForUser()

@Composable
private fun changeText(change: Change, collector: AppCollector): String = when (change.kind) {
    ChangeKind.UNINSTALLED -> stringResource(R.string.change_uninstalled)
    ChangeKind.DISABLED -> stringResource(R.string.change_disabled)
    ChangeKind.PERMISSION_REMOVED -> stringResource(R.string.change_permission, permissionName(change.detail.orEmpty(), collector))
    ChangeKind.SPECIAL_REMOVED -> stringResource(R.string.change_special, specialNamed(change.detail))
    ChangeKind.VPN_REMOVED -> stringResource(R.string.change_vpn)
    ChangeKind.USB_DEBUGGING_OFF -> stringResource(R.string.change_usb)
    ChangeKind.WIRELESS_DEBUGGING_OFF -> stringResource(R.string.change_wireless)
    ChangeKind.AUTHORITY_REMOVED -> stringResource(R.string.change_authority)
}

/** What to turn back on to undo [change]. */
@Composable
private fun undoText(change: Change, collector: AppCollector): String = when (change.kind) {
    ChangeKind.UNINSTALLED -> ""
    ChangeKind.DISABLED -> stringResource(R.string.undo_enable)
    ChangeKind.PERMISSION_REMOVED -> permissionName(change.detail.orEmpty(), collector)
    ChangeKind.SPECIAL_REMOVED -> specialNamed(change.detail)
    ChangeKind.VPN_REMOVED -> stringResource(R.string.dormant_vpn)
    // The switch to turn back on, as Android names it (ADR 0054).
    ChangeKind.USB_DEBUGGING_OFF -> labelInList("usb_debugging")
    ChangeKind.WIRELESS_DEBUGGING_OFF -> labelInList("wireless_debugging")
    ChangeKind.AUTHORITY_REMOVED -> stringResource(R.string.undo_authority)
}

@Composable
private fun specialNamed(name: String?): String =
    SpecialAccess.entries.firstOrNull { it.name == name }?.let { specialText(it) } ?: name.orEmpty()

@Composable
private fun dateText(millis: Long): String = isolate(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis)))

internal fun screenAvailable(screen: Screen, sdk: Int = Build.VERSION.SDK_INT): Boolean = when (screen) {
    Screen.UNUSED_APP_SETTING, Screen.ALL_FILES -> sdk >= Build.VERSION_CODES.R
    else -> true
}

/** Opens [screen] for the app [packageName], or Android's own list of that kind where [packageName] is null. */
internal fun openScreen(context: Context, screen: Screen, packageName: String?) = open(context, screenIntent(context, screen, packageName))

/**
 * The system screen for [screen], for the app [packageName] where Android offers a page per app, else Android's list of
 * that kind (the phone's item of ADR 0059, point 4, opens the lists). A notification listener's own page needs its
 * component, which the secure setting names.
 */
private fun screenIntent(context: Context, screen: Screen, packageName: String?): Intent {
    val pkg = packageName?.let { Uri.fromParts("package", it, null) }
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
    val r = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val intent = when (screen) {
        Screen.APP_INFO -> appInfo
        Screen.UNUSED_APP_SETTING -> if (r) Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, pkg) else appInfo
        Screen.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        Screen.NOTIFICATION_LISTENER -> {
            val listener = listenerOf(context, packageName)
            if (r && listener != null) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
        }
        Screen.DEVICE_ADMINS, Screen.SECURITY -> Intent(Settings.ACTION_SECURITY_SETTINGS)
        Screen.INSTALL_UNKNOWN_APPS -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg)
        Screen.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
        Screen.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkg)
        Screen.ALL_FILES -> when {
            !r -> appInfo
            pkg == null -> Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            else -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)
        }
        Screen.BATTERY -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        Screen.VPN -> Intent(Settings.ACTION_VPN_SETTINGS)
        Screen.DEVELOPER_OPTIONS -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    }
    if (intent.resolveActivity(context.packageManager) != null) return intent
    // Some makers leave out a screen: the app's page, or Settings itself, still leads there.
    return if (pkg != null) appInfo else Intent(Settings.ACTION_SETTINGS)
}

private fun listenerOf(context: Context, packageName: String?): ComponentName? {
    if (packageName == null) return null
    val setting = try {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    } catch (_: SecurityException) {
        null
    }
    return setting.orEmpty().split(':').mapNotNull(ComponentName::unflattenFromString).firstOrNull { it.packageName == packageName }
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

/** An [ItemState] saved as the journal's own text, so that a card survives recreation. */
private val StateSaver = Saver<ItemState?, String>(
    save = { it?.let(JournalCodec::encodeState) ?: "" },
    restore = { if (it.isEmpty()) null else JournalCodec.decodeState(it) },
)
