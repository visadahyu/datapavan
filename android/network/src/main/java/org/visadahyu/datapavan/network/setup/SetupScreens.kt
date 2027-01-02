package org.visadahyu.datapavan.network.setup

import android.os.Build
import android.text.BidiFormatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import org.visadahyu.datapavan.network.ui.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.chain.ToolSearch
import org.visadahyu.datapavan.network.guides.GuideLink
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.ShorterLog
import org.visadahyu.datapavan.network.tiles.Tiles
import org.visadahyu.datapavan.network.ui.AndroidLabelsNote
import org.visadahyu.datapavan.network.ui.chainGuideLinks
import org.visadahyu.datapavan.network.ui.quotedLabel
import org.visadahyu.datapavan.safety.ProfileAnswer
import org.visadahyu.datapavan.safety.ProfileQuestion
import org.visadahyu.datapavan.setup.SummaryChoice
import org.visadahyu.datapavan.ui.isolate

/**
 * Whether the screens of onboarding and the checklist say in their first line that every app is held until onboarding's
 * start step is passed (N5, the maintainer's decision of 2026-11-30, ADR 0047 decision 7): [SetupActivity] provides it
 * only while the running tunnel holds and the screen is behind Advanced's own code, so that whoever holds a locked phone
 * learns nothing of a wipe from it.
 */
internal val LocalHeld = androidx.compose.runtime.compositionLocalOf { false }

/** One screen of onboarding or the checklist: scrolled, its test tags as resource ids for the emulator checks. */
@Composable
internal fun Page(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp).testTag(tag),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (LocalHeld.current) HeldLine()
            content()
        }
    }
}

/** N5's first line, on onboarding's screens and the network screen: every app is held, and the way to let them go. */
@Composable
internal fun HeldLine() = Text(
    stringResource(R.string.held_start),
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.error,
    modifier = Modifier.testTag("held-start"),
)

@Composable
private fun Title(id: Int) {
    Text(
        stringResource(id),
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

/** Step 1: what Advanced does, and what others can see (ADR 0041, decision 1). */
@Composable
internal fun WhatScreen(onNext: () -> Unit) = Page("setup-what") {
    Title(R.string.setup_what_title)
    Body(stringResource(R.string.setup_what_vpn))
    Body(stringResource(R.string.setup_what_seen))
    Body(stringResource(R.string.setup_what_leave_out))
    Body(stringResource(R.string.setup_what_cannot))
    Body(stringResource(R.string.setup_what_one_vpn))
    // A preview until an independent review (the maintainer's decision D1 of 2026-11-30): said at the first run.
    Body(stringResource(R.string.setup_what_preview))
    Button(onClick = onNext, modifier = Modifier.testTag("setup-next")) { Text(stringResource(R.string.setup_next)) }
}

/**
 * Step 2: ADR 0047's question (the shared [ProfileQuestion]), with ADR 0046 (a)'s summary below it on the same screen:
 * what it shows and who can see it; on unless turned off without the profile, off with it. Below that its line on the microphone and the
 * cameras, off until turned on. [onDone] gets the answer and what the two switches showed.
 */
@Composable
internal fun ProfileStep(
    gated: (ProfileAnswer) -> Boolean,
    gate: @Composable (proceed: () -> Unit, cancel: () -> Unit) -> Unit,
    onStored: (ProfileAnswer) -> Unit,
    onDone: (ProfileAnswer, summary: Boolean, sensors: Boolean) -> Unit,
) = Page("setup-profile") {
    var wanted by rememberSaveable { mutableStateOf(true) }
    var sensors by rememberSaveable { mutableStateOf(false) }
    ProfileQuestion(
        advanced = true,
        onDone = { answer -> onDone(answer, wanted, sensors) },
        gated = gated,
        gate = gate,
        onStored = onStored,
        below = { answer ->
            val profile = answer != null && answer != ProfileAnswer.NO
            SummaryQuestion(profile, wanted, onWanted = { wanted = it })
            SensorsQuestion(profile, summary = wanted, wanted = sensors, onWanted = { sensors = it })
        },
    )
}

/** The summary's part of step 2, and its switch on the checklist. */
@Composable
internal fun SummaryQuestion(profile: Boolean, wanted: Boolean, onWanted: (Boolean) -> Unit, title: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title) Text(stringResource(R.string.setup_summary_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Note(stringResource(R.string.setup_summary_what))
        Note(stringResource(R.string.setup_summary_who))
        Choice(R.string.setup_summary_switch, "setup-summary-switch", on = wanted && !profile, enabled = !profile, onWanted)
        if (profile) Note(stringResource(R.string.setup_summary_profile))
    }
}

/** A switch with its words, one element for a screen reader. */
@Composable
private fun Choice(words: Int, tag: String, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(vertical = 4.dp)
        .testTag(tag),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(stringResource(words), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    Switch(checked = on, onCheckedChange = null, enabled = enabled)
}

/**
 * The summary's line on the microphone and the cameras, a choice of its own under the summary's (ADR 0060, decision 3): off for everybody until
 * turned on. **What it says and who else can read it stand before the switch,** and what most people do not think of: who put an app on this
 * phone may read it too, and see that it was noticed.
 */
@Composable
internal fun SensorsQuestion(profile: Boolean, summary: Boolean, wanted: Boolean, onWanted: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setup_sensors_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        for (words in SENSORS_WORDS) Note(stringResource(words))
        val enabled = summary && !profile
        Choice(R.string.setup_sensors_switch, "setup-sensors-switch", on = wanted && enabled, enabled = enabled, onWanted)
        if (profile) Note(stringResource(R.string.setup_sensors_profile)) else if (!summary) Note(stringResource(R.string.setup_sensors_needs_summary))
    }
}

/**
 * The notice of the uses of the microphone and the cameras (ADR 0046, decision 4), on the checklist alone: never asked at onboarding, off until
 * turned on, and with the way to Android's page where Android does not show it. Below it, whether the same notice counts the days marked in what apps
 * sent: a yes of its own, with the bound that each phone holds ([org.visadahyu.datapavan.network.summary.NoticeDays]) said before it.
 */
@Composable
private fun EventsQuestion(facts: Checklist.Facts, actions: ChecklistActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.setup_events_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Note(stringResource(R.string.setup_events_what))
        Note(stringResource(R.string.setup_events_who))
        Choice(R.string.setup_events_switch, "setup-events-switch", on = facts.events && !facts.profile, enabled = !facts.profile, actions.onEvents)
        Text(stringResource(R.string.setup_marks_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for (words in MARKS_WORDS) Note(stringResource(words))
        Choice(R.string.setup_marks_switch, "setup-marks-switch", on = facts.marks && !facts.profile, enabled = !facts.profile, actions.onMarks)
        Checklist.marksWords(facts)?.let { Note(stringResource(it)) }
        val words = Checklist.eventsWords(facts) ?: return@Column
        Note(stringResource(words))
        if (!facts.profile) OutlinedButton(onClick = actions.onEventsSettings, modifier = Modifier.testTag("setup-events-settings")) {
            Text(stringResource(R.string.setup_events_open))
        }
    }
}

/** What is said before the switch of the marks in the notice: what it counts, when it stops by itself, and what is kept for that. */
internal val MARKS_WORDS = listOf(R.string.setup_marks_what, R.string.setup_marks_bound, R.string.setup_marks_kept)

/** What is said before the switch of the summary's line on the sensors, in its order. */
internal val SENSORS_WORDS = listOf(R.string.setup_sensors_what, R.string.setup_sensors_who, R.string.setup_sensors_noticed, R.string.setup_sensors_gone)

/**
 * Step 3: how long the log keeps flows, each choice explained, none chosen in advance (ADR 0040, decision 2). In "Set up again" it stands at the
 * user's own answer, [present], and a shorter one is asked about first where it deletes days ([ShorterLogDialog]).
 */
@Composable
internal fun RetentionScreen(present: Int?, shorter: ShorterLog?, onYes: (ShorterLog) -> Unit, onNo: () -> Unit, onChosen: (Int) -> Unit) = Page("setup-retention") {
    var chosen by rememberSaveable { mutableStateOf(present) }
    shorter?.let { org.visadahyu.datapavan.network.ui.ShorterLogDialog(it, onYes = { onYes(it) }, onNo = onNo) }
    Title(R.string.setup_retention_title)
    Body(stringResource(R.string.setup_retention_body))
    RetentionChoice(chosen) { chosen = it }
    Button(enabled = chosen != null, onClick = { chosen?.let(onChosen) }, modifier = Modifier.testTag("setup-next")) {
        Text(stringResource(R.string.setup_next))
    }
}

/** The four retentions, each with what it means; [chosen] null for none yet. Also the checklist's and the profile's. */
@Composable
internal fun RetentionChoice(chosen: Int?, onChoose: (Int) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (days in ConnectionLog.RETENTION_CHOICES) {
            val note = when (days) {
                0 -> R.string.setup_retention_none
                1 -> R.string.setup_retention_day
                7 -> R.string.setup_retention_week
                else -> R.string.setup_retention_month
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = chosen == days, role = Role.RadioButton) { onChoose(days) }
                    .padding(vertical = 6.dp)
                    .testTag("setup-retention-$days"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = chosen == days, onClick = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(org.visadahyu.datapavan.network.ui.retentionLabel(days), style = MaterialTheme.typography.bodyLarge)
                    Note(stringResource(note))
                    if (days == 1) Note(stringResource(R.string.log_one_day_calls))
                    if (days == ConnectionLog.KEPT_TO_COMPARE) Note(stringResource(R.string.log_30_compares))
                }
            }
        }
    }
}

/** Step 4: the tool found, in words, and the guide of every installed tool of the table (ADR 0041 decision 8). */
@Composable
internal fun ToolScreen(search: ToolSearch?, guides: List<GuideLink>, onSearch: () -> Unit, onGuide: (GuideLink) -> Unit, onNext: () -> Unit) =
    Page("setup-tool") {
        Title(R.string.setup_tool_title)
        Body(stringResource(R.string.setup_tool_body))
        ToolFound(search)
        if (search != null) OutlinedButton(onClick = onSearch) { Text(stringResource(R.string.chain_search_again)) }
        GuideButtons(guides, onGuide)
        Button(onClick = onNext, enabled = search != null, modifier = Modifier.testTag("setup-next")) { Text(stringResource(R.string.setup_next)) }
    }

/** ToolFinder's answer in words: none installed, not answering, answering. */
@Composable
private fun ToolFound(search: ToolSearch?) {
    val bidi = BidiFormatter.getInstance()
    val words = when (search) {
        null -> stringResource(R.string.chain_searching)
        ToolSearch.NoneInstalled -> stringResource(R.string.chain_none)
        is ToolSearch.NotAnswering -> stringResource(R.string.chain_not_answering, search.installed.joinToString(", ") { bidi.unicodeWrap(it.name) })
        is ToolSearch.Answering -> stringResource(R.string.chain_found, bidi.unicodeWrap(search.found.tool.name), search.found.port)
    }
    Text(words, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("setup-tool-found"))
}

@Composable
private fun GuideButtons(guides: List<GuideLink>, onGuide: (GuideLink) -> Unit) {
    val links = chainGuideLinks(guides)
    if (links.isEmpty()) return
    Note(stringResource(R.string.chain_guides_title))
    val bidi = BidiFormatter.getInstance()
    for ((link, label) in links) {
        TextButton(onClick = { onGuide(link) }, modifier = Modifier.testTag("setup-guide-${link.guide}")) { Text(stringResource(label, bidi.unicodeWrap(link.name))) }
    }
}

/**
 * The start step's state: another VPN up, its confirmation open, a start under way (the user's own tap, [anyway] once
 * they confirmed that another VPN goes off), a refusal. Kept across a rotation ([save], [restore]), so that Android's
 * answers to the notifications dialog and the consent find the start they belong to (review O1 and its minors).
 */
internal data class StartView(
    val otherVpn: Boolean = false,
    val confirming: Boolean = false,
    val starting: Boolean = false,
    val refused: Boolean = false,
    val anyway: Boolean = false,
) {
    fun save(state: android.os.Bundle) {
        state.putBooleanArray(SAVED, booleanArrayOf(otherVpn, confirming, starting, refused, anyway))
    }

    companion object {
        private const val SAVED = "setup_start"

        fun restore(state: android.os.Bundle?): StartView {
            val saved = state?.getBooleanArray(SAVED)?.takeIf { it.size == 5 } ?: return StartView()
            return StartView(saved[0], saved[1], saved[2], saved[3], saved[4])
        }
    }
}

internal class StartActions(
    /** A tap on the start: [anyway] once the user confirmed that another VPN goes off. */
    val onStart: (anyway: Boolean) -> Unit,
    val onCancelConfirm: () -> Unit,
    val onSkip: () -> Unit,
    val onGuide: (GuideLink) -> Unit,
)

/**
 * Step 5: the start, with the notifications' ask in its context (ADR 0034 decision 4; ADR 0035). When a VPN that is not
 * Advanced's own is up, it says so and starts only on a second, explicit tap (the audit's critical 1); a refusal is
 * said and can be tried again; "Not now" goes on without the tunnel.
 */
@Composable
internal fun StartScreen(view: StartView, guides: List<GuideLink>, actions: StartActions) = Page("setup-start") {
    Title(R.string.setup_start_title)
    Body(stringResource(R.string.setup_start_body))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Note(stringResource(R.string.setup_start_notifications))
    if (view.otherVpn) {
        Text(
            stringResource(R.string.other_vpn_words),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("setup-other-vpn"),
        )
        GuideButtons(guides, actions.onGuide)
    }
    if (view.refused) {
        Text(
            stringResource(R.string.consent_refused_quoted, quotedLabel("always_on_vpn")),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("setup-refused"),
        )
        AndroidLabelsNote("always_on_vpn")
        Note(stringResource(R.string.setup_start_refused_later))
    }
    Button(enabled = !view.starting, onClick = { actions.onStart(false) }, modifier = Modifier.testTag("setup-start-button")) {
        Text(
            stringResource(
                when {
                    view.otherVpn -> R.string.other_vpn_start_anyway
                    view.refused -> R.string.setup_start_again
                    else -> R.string.setup_start_button
                },
            ),
        )
    }
    OutlinedButton(onClick = actions.onSkip, modifier = Modifier.testTag("setup-skip")) { Text(stringResource(R.string.setup_start_skip)) }
    if (view.confirming) OtherVpnDialog(onYes = { actions.onStart(true) }, onNo = actions.onCancelConfirm)
}

/**
 * The second, explicit tap before another VPN's slot is taken: what goes off, and that its apps would go out directly.
 * [maybe]: no other VPN is seen, but Android took the slot from the network part's last run, by another app or in its
 * settings (review T2), so one may still be connecting.
 */
@Composable
internal fun OtherVpnDialog(onYes: () -> Unit, onNo: () -> Unit, maybe: Boolean = false) {
    AlertDialog(
        onDismissRequest = onNo,
        // The dialog is a window of its own: its tags as resource ids too, for the emulator check.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(if (maybe) R.string.other_vpn_maybe_title else R.string.other_vpn_title), Modifier.semantics { heading() }) },
        text = {
            Text(
                stringResource(if (maybe) R.string.other_vpn_maybe_words else R.string.other_vpn_words),
                modifier = Modifier.testTag(if (maybe) "other-vpn-maybe" else "other-vpn-up"),
            )
        },
        confirmButton = {
            TextButton(onClick = onYes, modifier = Modifier.testTag("other-vpn-confirm")) {
                Text(stringResource(if (maybe) R.string.other_vpn_maybe_confirm else R.string.other_vpn_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) } },
    )
}

/** Under Android's lockdown, the stop's confirmation: no traffic until the network part starts again. */
@Composable
internal fun LockdownStopDialog(onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.lockdown_stop_title), Modifier.semantics { heading() }) },
        text = { Text(stringResource(R.string.lockdown_stop_body)) },
        confirmButton = { TextButton(onClick = onYes, modifier = Modifier.testTag("lockdown-stop-confirm")) { Text(stringResource(R.string.lockdown_stop_confirm)) } },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) } },
    )
}

internal class ChecklistActions(
    val onRetention: (Int) -> Unit,
    val onNotifications: () -> Unit,
    val onSummary: (Boolean) -> Unit,
    val onSensors: (Boolean) -> Unit,
    val onEvents: (Boolean) -> Unit,
    val onMarks: (Boolean) -> Unit,
    val onEventsSettings: () -> Unit,
    val onLocalNetwork: () -> Unit,
    val onPrivateDns: () -> Unit,
    val onVpnSettings: () -> Unit,
    val onBatteryList: () -> Unit,
    val onAppPage: () -> Unit,
    val onPauseIfUnused: () -> Unit,
    val onAddTile: (String) -> Unit,
    val onNetworkScreen: () -> Unit,
)

/**
 * The setup checklist (ADR 0034's health check): each item with its state read from the phone, in words, and its action,
 * Android's own labels read from the phone where an item names a setting (ADR 0054).
 */
@Composable
internal fun ChecklistScreen(facts: Checklist.Facts?, battery: List<BatteryGuides.Step>, retentionDays: Int, actions: ChecklistActions) =
    Page("setup-checklist") {
        Title(R.string.setup_checklist_title)
        if (facts == null) {
            Note(stringResource(R.string.setup_checklist_reading))
            return@Page
        }
        val items = Checklist.items(facts)
        val attention = items.count { it.state == Checklist.State.ATTENTION }
        Text(
            if (attention == 0) stringResource(R.string.setup_checklist_all_set) else pluralStringResource(R.plurals.setup_attention, attention, attention),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("setup-attention"),
        )
        Choices(facts, retentionDays)
        for (item in items) {
            HorizontalDivider()
            Item(item, facts, battery, actions)
        }
        HorizontalDivider()
        Button(onClick = actions.onNetworkScreen, modifier = Modifier.testTag("setup-network-screen")) { Text(stringResource(R.string.setup_open_network)) }
    }

/** What was chosen, with where to change it. */
@Composable
private fun Choices(facts: Checklist.Facts, retentionDays: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.setup_choices_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Note(
            stringResource(
                if (facts.profile) R.string.setup_choice_profile_on else R.string.setup_choice_profile_off,
                stringResource(org.visadahyu.datapavan.shared.R.string.profile_switch),
            ),
        )
        if (!facts.profile && facts.retentionAsked) {
            val kept = if (retentionDays == 0) stringResource(R.string.log_keep_none) else pluralStringResource(R.plurals.log_keep_days, retentionDays, retentionDays)
            Note(stringResource(R.string.setup_choice_retention, kept))
        }
    }
}

@Composable
private fun ItemTitle(id: Int, state: Checklist.State, tag: String) {
    val stateWords = when (state) {
        Checklist.State.OK -> R.string.setup_state_ok
        Checklist.State.ATTENTION -> R.string.setup_state_attention
        Checklist.State.INFO -> R.string.setup_state_info
    }
    Text(
        stringResource(R.string.setup_item_title, stringResource(id), stringResource(stateWords)),
        style = MaterialTheme.typography.titleMedium,
        color = if (state == Checklist.State.ATTENTION) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.semantics { heading() }.testTag("setup-item-$tag-${state.name.lowercase()}"),
    )
}

@Composable
private fun Item(item: Checklist.Item, facts: Checklist.Facts, battery: List<BatteryGuides.Step>, actions: ChecklistActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (item.kind) {
            Checklist.Kind.OWNERS -> {
                ItemTitle(R.string.owners_title, item.state, "owners")
                org.visadahyu.datapavan.network.ui.OwnerLines(always = true, titled = false)
            }
            Checklist.Kind.RETENTION -> {
                ItemTitle(R.string.setup_item_retention, item.state, "retention")
                Note(stringResource(R.string.setup_retention_again))
                RetentionChoice(null, actions.onRetention)
            }
            Checklist.Kind.NOTIFICATIONS -> {
                ItemTitle(R.string.setup_item_notifications, item.state, "notifications")
                Note(stringResource(if (facts.notificationsAllowed) R.string.setup_notifications_on else R.string.setup_notifications_off))
                if (!facts.notificationsAllowed) OutlinedButton(onClick = actions.onNotifications, modifier = Modifier.testTag("setup-notifications")) {
                    Text(stringResource(R.string.setup_notifications_open))
                }
            }
            Checklist.Kind.SUMMARY -> {
                ItemTitle(R.string.setup_item_summary, item.state, "summary")
                SummaryQuestion(profile = facts.profile, wanted = facts.summary == SummaryChoice.ON, onWanted = actions.onSummary, title = false)
                if (facts.summary == SummaryChoice.ON && !facts.notificationsAllowed) Note(stringResource(R.string.setup_summary_needs_notifications))
                SensorsQuestion(facts.profile, summary = facts.summary == SummaryChoice.ON, wanted = facts.sensors, onWanted = actions.onSensors)
                EventsQuestion(facts, actions)
            }
            Checklist.Kind.LOCAL_NETWORK -> {
                ItemTitle(R.string.setup_item_local_network, item.state, "local-network")
                Note(stringResource(R.string.setup_local_body))
                Note(stringResource(R.string.setup_local_each_app))
                if (facts.localNetwork == false) OutlinedButton(onClick = actions.onLocalNetwork, modifier = Modifier.testTag("setup-local-network")) {
                    Text(stringResource(R.string.setup_local_allow))
                }
            }
            Checklist.Kind.PRIVATE_DNS -> {
                ItemTitle(R.string.setup_item_private_dns, item.state, "private-dns")
                val dnsLabel = quotedLabel("private_dns")
                val off = quotedLabel("private_dns_off")
                val automatic = quotedLabel("private_dns_automatic")
                for (words in Checklist.dnsWords(facts.dns)) {
                    Note(
                        when (words) {
                            R.string.setup_dns_strict_quoted, R.string.setup_dns_unknown_quoted -> stringResource(words, dnsLabel)
                            R.string.setup_dns_chain_quoted, R.string.setup_dns_plain_quoted -> stringResource(words, off, automatic)
                            else -> stringResource(words)
                        },
                    )
                }
                OutlinedButton(onClick = actions.onPrivateDns, modifier = Modifier.testTag("setup-private-dns")) {
                    Text(stringResource(R.string.setup_dns_open_quoted, quotedLabel("private_dns")))
                }
                AndroidLabelsNote("private_dns", "private_dns_off", "private_dns_automatic")
            }
            Checklist.Kind.ALWAYS_ON -> AlwaysOn(item.state, facts, actions)
            Checklist.Kind.BATTERY -> Battery(item.state, facts.battery, battery, actions)
            Checklist.Kind.TILES -> {
                ItemTitle(R.string.setup_item_tiles, item.state, "tiles")
                Note(stringResource(R.string.setup_tiles_body))
                if (facts.tilesAdded) {
                    Note(stringResource(R.string.setup_tiles_added))
                } else if (facts.sdk >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(onClick = { actions.onAddTile(Tiles.NETWORK) }, modifier = Modifier.testTag("setup-add-tile-network")) {
                        Text(stringResource(R.string.setup_tiles_add_network))
                    }
                    OutlinedButton(onClick = { actions.onAddTile(Tiles.PAUSE) }, modifier = Modifier.testTag("setup-add-tile-pause")) {
                        Text(stringResource(R.string.setup_tiles_add_pause))
                    }
                } else {
                    Note(stringResource(R.string.setup_tiles_by_hand))
                }
            }
        }
    }
}

/**
 * Always-on with "Block connections without VPN" (ADR 0034, ADR 0042; VPN.md's "Connectivity" row): recommended where
 * Advanced is the phone's one VPN, its state as the running tunnel read it, the one deliberate break named, and that it
 * keeps a tool from starting its own VPN mode.
 */
@Composable
private fun AlwaysOn(state: Checklist.State, facts: Checklist.Facts, actions: ChecklistActions) {
    ItemTitle(R.string.setup_item_always_on, state, "always-on")
    val now = Checklist.alwaysOnWords(facts)
    Text(stringResource(now, quotedLabel("always_on_vpn")), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("setup-always-on-state"))
    if (!facts.running && facts.alwaysOn != null && !facts.offSinceRestart) Note(stringResource(R.string.setup_always_on_last_run))
    // The block is advised only where no app is left out, with what it costs and what it may not stop (the maintainer,
    // 2026-12-22; ADR 0044, amended that day). The apps left out lose the internet under it (review K2).
    if (facts.leftOut == 0) {
        Note(stringResource(R.string.setup_block_how_quoted, quotedLabel("vpn"), quotedLabel("always_on_vpn"), quotedLabel("lockdown_vpn")))
        Note(stringResource(R.string.setup_block_price))
    } else {
        Note(stringResource(R.string.setup_always_on_how_alone_quoted, quotedLabel("vpn"), quotedLabel("always_on_vpn")))
        Text(
            pluralStringResource(R.plurals.setup_always_on_left_out, facts.leftOut, facts.leftOut, quotedLabel("lockdown_vpn")),
            style = MaterialTheme.typography.bodyMedium,
            color = if (facts.lockdown == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.testTag("setup-always-on-left-out"),
        )
    }
    Note(stringResource(R.string.setup_always_on_break))
    Note(stringResource(R.string.setup_always_on_tool))
    OutlinedButton(onClick = actions.onVpnSettings, modifier = Modifier.testTag("setup-vpn-settings")) {
        Text(stringResource(R.string.setup_open_quoted, quotedLabel("vpn")))
    }
    AndroidLabelsNote("vpn", "always_on_vpn", "lockdown_vpn")
}

/**
 * The battery item (ADR 0034's "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" and "Onboarding" bullets): each state Android
 * gives without a permission, in words; Android's list, never its one-app dialog; "Pause app activity if unused", from
 * which Android exempts no VPN app; then the maker's own battery manager, step by step where a sourced guide exists.
 */
@Composable
private fun Battery(state: Checklist.State, battery: Checklist.Battery, steps: List<BatteryGuides.Step>, actions: ChecklistActions) {
    ItemTitle(R.string.setup_item_battery, state, "battery")
    Note(
        stringResource(
            if (battery.ignoringOptimisations) R.string.setup_battery_not_optimised_quoted else R.string.setup_battery_optimised_quoted,
            quotedLabel("battery_optimisation"),
        ),
    )
    OutlinedButton(onClick = actions.onBatteryList, modifier = Modifier.testTag("setup-battery-list")) {
        Text(stringResource(R.string.setup_open_quoted, quotedLabel("battery_optimisation")))
    }
    if (battery.backgroundRestricted) {
        Text(stringResource(R.string.setup_battery_restricted), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    if (battery.restrictedBucket) {
        Text(stringResource(R.string.setup_battery_bucket), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    if (battery.backgroundRestricted || battery.restrictedBucket) {
        OutlinedButton(onClick = actions.onAppPage, modifier = Modifier.testTag("setup-app-page")) { Text(stringResource(R.string.setup_app_page)) }
    }
    battery.pauseIfUnusedOff?.let { off ->
        Text(
            stringResource(
                when {
                    off -> R.string.setup_battery_unused_off_quoted
                    // What it takes back, by version: from Android 17 the local-network grant; before, nothing Advanced
                    // holds (notifications are never taken back from 13), only the stop.
                    Build.VERSION.SDK_INT >= PhoneFacts.LOCAL_NETWORK_SDK -> R.string.setup_battery_unused_on_quoted
                    else -> R.string.setup_battery_unused_on_stops_quoted
                },
                quotedLabel("unused_app_setting"),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = if (off) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("setup-unused-${if (off) "off" else "on"}"),
        )
        if (!off) OutlinedButton(onClick = actions.onPauseIfUnused, modifier = Modifier.testTag("setup-unused")) {
            Text(stringResource(R.string.setup_open_quoted, quotedLabel("unused_app_setting")))
        }
    }
    AndroidLabelsNote("battery_optimisation", "unused_app_setting")
    MakerGuide(steps)
}

/** The maker's guide, its steps numbered, with where they come from and whether a phone showed them. */
@Composable
private fun MakerGuide(steps: List<BatteryGuides.Step>) {
    val first = steps.firstOrNull() ?: return
    val maker = BatteryGuides.NAMES[first.maker] ?: first.maker
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("setup-maker-guide")) {
        Text(stringResource(R.string.setup_maker_title, isolate(maker)), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for ((index, step) in steps.withIndex()) {
            Note(stringResource(R.string.setup_maker_step, index + 1, stepWords(step)))
        }
        Note(stringResource(R.string.setup_maker_names))
        if (steps.any { it.licence == BatteryGuides.Licence.MAKER }) Note(stringResource(R.string.setup_maker_source_maker, isolate(maker)))
        if (steps.any { it.licence == BatteryGuides.Licence.CC_BY }) Note(stringResource(R.string.setup_maker_source_dkma))
        if (steps.any { it.checkedOn == null }) Note(stringResource(R.string.setup_maker_unchecked))
    }
}

/** A step's words: its string, its places filled with the maker's labels quoted, a path's levels joined. */
@Composable
private fun stepWords(step: BatteryGuides.Step): String {
    val separator = stringResource(R.string.setup_maker_path_separator)
    val quote = stringResource(R.string.setup_maker_label)
    val labels = step.labels.map { path -> path.joinToString(separator) { quote.format(isolate(it)) } }
    return when (step.string) {
        "battery_step_open" -> stringResource(R.string.battery_step_open, labels[0])
        "battery_step_off" -> stringResource(R.string.battery_step_off, labels[0])
        "battery_step_on" -> stringResource(R.string.battery_step_on, labels[0])
        "battery_step_add" -> stringResource(R.string.battery_step_add, labels[0])
        "battery_step_add_either" -> stringResource(R.string.battery_step_add_either, labels[0], labels[1])
        "battery_step_remove" -> stringResource(R.string.battery_step_remove, labels[0], labels[1])
        "battery_step_app" -> stringResource(R.string.battery_step_app)
        "battery_step_on_app" -> stringResource(R.string.battery_step_on_app)
        "battery_step_choose" -> stringResource(R.string.battery_step_choose, labels[0])
        "battery_step_choose_for_app" -> stringResource(R.string.battery_step_choose_for_app, labels[0])
        else -> ""
    }
}
