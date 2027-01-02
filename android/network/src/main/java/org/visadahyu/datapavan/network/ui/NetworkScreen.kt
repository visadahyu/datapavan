package org.visadahyu.datapavan.network.ui

import androidx.compose.ui.semantics.testTagsAsResourceId
import android.text.BidiFormatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.safety.WipeButton
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.network.PrivateDns
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.ShorterLog
import org.visadahyu.datapavan.ui.isolate

/**
 * The network part's one screen: what it is for, whether it is on, the switch, while it is on what Private DNS
 * hides from it (W3), the user's circumvention tool and the apps sent through it (W6), the WireGuard
 * configurations and each app's way (W7, part 2), what other apps see of a VPN and the apps left out (ADR
 * 0041), how long the connection log keeps its records, with its wipe (W4), and screenshots (ADR 0040). The switch
 * "Log where apps connect ..." is drawn where [LogSwitch.places] says, and brought into view when a row of "Now" or
 * the history linked to it ([logSwitch]); [onLogSwitchShown] is told once it was. Tracker blocking's settings and its
 * global pause follow the names' section ([blocking]; W8, part 3a).
 */
@Composable
internal fun NetworkScreen(
    running: Boolean,
    privateDns: PrivateDns?,
    refused: Boolean,
    retentionDays: Int,
    deleted: Boolean,
    logLock: ConnectionLog.Lock,
    screenLock: Boolean,
    chain: ChainView,
    chainActions: ChainActions,
    tunnels: TunnelsView,
    tunnelActions: TunnelActions,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetention: (Int) -> Unit,
    onDelete: () -> Unit,
    leftOut: Set<String>,
    choices: List<AppChoice>,
    onLoadApps: () -> Unit,
    onLeaveOut: (String, Boolean) -> Unit,
    /** The apps left out as the running tunnel has them, which [leftOut] may be ahead of; null while it is off. */
    leftOutNow: org.visadahyu.datapavan.network.LeftOutNow? = null,
    onLeftOutTurn: (org.visadahyu.datapavan.network.LeftOutTurn) -> Unit = {},
    onLeftOutListLeft: () -> Unit = {},
    onNow: () -> Unit,
    dns: DnsView,
    dnsActions: DnsActions,
    logSwitch: LogSwitch.View = LogSwitch.View(),
    onLogSwitchShown: () -> Unit = {},
    blocking: BlockingSettingsView = BlockingSettingsView(),
    blockingActions: BlockingSettingsActions = BlockingSettingsActions(),
    internet: org.visadahyu.datapavan.network.internet.InternetView = org.visadahyu.datapavan.network.internet.InternetView(),
    internetNames: Map<String, String> = emptyMap(),
    onInternetApp: (String) -> Unit = {},
    onInternetUnnamed: (Boolean) -> Unit = {},
    /** Apps installed from now on (ADR 0070): the taps, the new ones with no screen of their own, and whether Android shows Advanced's notifications. */
    newApps: NewAppsActions = NewAppsActions(),
    newWithNoScreen: Set<String> = emptySet(),
    noticesReach: Boolean = true,
    /** ADR 0047's switch (W9, part 1): the retention's choice hidden while it is on, "Delete everything now" shown. */
    profile: Boolean = false,
    /** Whether Advanced's own code is set, for "Lock now". */
    codeSet: Boolean = false,
    onLock: () -> Unit = {},
    onProfile: () -> Unit = {},
    onWipe: () -> Unit = {},
    /** The setup checklist's items that need attention (W9, part 2), and its way in. */
    setupAttention: Int = 0,
    onSetup: () -> Unit = {},
    /** Whether the running tunnel holds every app until onboarding's start step (N5, ADR 0047 decision 7). */
    held: Boolean = false,
    /** Whether the sealed settings were lost and the user has not read so (W9, part 3b), and the way to say it was read. */
    settingsLost: Boolean = false,
    onSettingsSeen: () -> Unit = {},
    /** Whether the sealed settings cannot be opened now, which holds every app until they open (W9, part 3b). */
    settingsClosed: Boolean = false,
    /** The chain's tool while the chain is on, which is never left out of the VPN (C1, the audit's J2). */
    chainTool: String? = null,
    /** Whether another app held the tool's port since the VPN started, and was sent nothing (the review's E9). */
    portStranger: Boolean = false,
    /** Each app's largest days, kept by a choice of its own (ADR 0061, decision 4), and its two taps. */
    baseline: BaselineView = BaselineView(),
    onBaseline: (Boolean) -> Unit = {},
    onBaselineAgain: () -> Unit = {},
) {
    val owners by org.visadahyu.datapavan.network.owner.Owners.view.collectAsState()
    val stoppedTool = org.visadahyu.datapavan.network.owner.OwnerStages.Line.STOPPED_TOOL in owners?.lines.orEmpty()
    val search = chain.search as? org.visadahyu.datapavan.network.chain.ToolSearch.Answering
    val ways = org.visadahyu.datapavan.network.tunnel.Routes.Chain(chain.on, chain.allApps, chain.apps, search?.found?.tool?.packageName)
    val toolName = search?.found?.tool?.name ?: chain.chainedName
    // The import's confirmation takes the screen until the user saves or cancels (W7, part 2).
    tunnels.pending?.let {
        ImportConfirmation(it, choices.filter { app -> app.packageName !in leftOut }, ways, toolName, leftOut, tunnels, tunnelActions)
        return
    }
    val places = LogSwitch.places(
        toolAnswers = search != null,
        tunnels = tunnels.configurations.isNotEmpty() && !tunnels.lost,
        proxiesSeen = logSwitch.proxiesSeen,
        asked = logSwitch.asked,
        on = chain.logDestinations,
        chosen = logSwitch.chosen > 0,
    )
    val target = LogSwitch.target(places)
    val requester = remember { BringIntoViewRequester() }
    // Brought into view once per link, after the tool's search, which may draw it in the tool's section instead.
    LaunchedEffect(logSwitch.asks, target, chain.search == null) {
        if (logSwitch.asks > 0 && target != null && chain.search != null) {
            // Once the place just drawn is laid out.
            withFrameNanos { }
            requester.bringIntoView()
            onLogSwitchShown()
        }
    }
    val at = { place: LogSwitch.Place -> requester.takeIf { place == target } }
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        HoldingPage {
            // N5, the maintainer's decision of 2026-11-30 (ADR 0047, decision 7): the first line, behind the code.
            if (held) org.visadahyu.datapavan.network.setup.HeldLine()
            // W9, part 3b: the settings sealed under key A could not be opened again, and every app waits until this is read.
            if (settingsLost) SettingsLostCard(onSettingsSeen)
            if (settingsClosed) {
                Text(
                    stringResource(R.string.settings_closed),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("settings-closed"),
                )
            }
            Text(
                stringResource(R.string.network_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.network_tagline), style = MaterialTheme.typography.bodyLarge)
            // The menu's three ways (W9, part 1): lock now, the profile's screen with the code and the panic app, and
            // with the profile on, "Delete everything now".
            if (codeSet) OutlinedButton(onClick = onLock, modifier = Modifier.testTag("lock-now")) { Text(stringResource(R.string.lock_now)) }
            OutlinedButton(onClick = onProfile, modifier = Modifier.testTag("profile-open")) { Text(stringResource(R.string.profile_open)) }
            if (profile) WipeButton(advanced = true, onWipe = onWipe)
            Text(
                stringResource(if (running) R.string.status_on else R.string.status_off),
                style = MaterialTheme.typography.titleMedium,
                // Read out when it changes, also when the change came from outside (another VPN).
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (running) {
                OutlinedButton(onClick = onStop) { Text(stringResource(R.string.turn_off)) }
            } else {
                Button(onClick = onStart) { Text(stringResource(R.string.turn_on)) }
            }
            // "Now" (ADR 0046, decision 2 (d)): what apps sent, and whether the user was using them.
            OutlinedButton(onClick = onNow) { Text(stringResource(R.string.now_open)) }
            // The setup checklist (W9, part 2), with what needs attention: it comes back when a state changes.
            OutlinedButton(onClick = onSetup, modifier = Modifier.testTag("setup-open")) { Text(stringResource(R.string.setup_checklist_open)) }
            if (setupAttention > 0) {
                Text(
                    pluralStringResource(R.plurals.setup_attention, setupAttention, setupAttention),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("setup-attention-count"),
                )
            }
            // Where the notice of a new app leads (ADR 0070, decision 6).
            if (!settingsClosed) Newcomers(internet, internetNames, newWithNoScreen, onInternetApp, newApps)
            // Strict Private DNS is said once, in the names' section below (W8's fix round, review R-m5).
            if (running && privateDns != null && privateDns != PrivateDns.Plain && privateDns !is PrivateDns.Strict) {
                PrivateDnsNote(privateDns)
            }
            // While the sealed settings cannot be opened, their sections would show the empty view's defaults, not the
            // user's settings, and every change of them is refused (W9 parts 3 and 3b's review, S1): they are not shown
            // until the settings open, as the line above says.
            if (!settingsClosed) {
                DnsSection(
                    dns, privateDns, dnsActions,
                    DnsAround(
                        servers = chain.on || tunnels.configurations.isNotEmpty(), stoppedTool = stoppedTool,
                        toolOut = owners?.toolOut == true, profile = profile,
                    ),
                )
                BlockingSection(blocking, blockingActions)
            }
            if (refused && !running) {
                Text(
                    stringResource(R.string.consent_refused_quoted, quotedLabel("always_on_vpn")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                AndroidLabelsNote("always_on_vpn")
            }
            if (!settingsClosed) {
                // What the routes say goes by the list the running tunnel has, not one it takes later (ADR 0041, amended on
                // 2026-12-22): an app taken back and still outside is not said to go through a tool.
                val outNow = leftOutNow?.apps ?: leftOut
                // An app's tunnel wins over the chain's choice: the chain's list shows it so (W7, part 2); an app waiting
                // for a removed configuration is said to wait, never to go through one (fix round, screens review m1).
                val (through, waiting) = org.visadahyu.datapavan.network.tunnel.Routes.split(tunnels.routes, tunnels.configurations.map { it.slot }, outNow)
                val tunnelled = through.mapValues { (_, slot) -> tunnels.names[slot] ?: stringResource(R.string.tunnel_closed_name) }
                // The tool left out that holds the chain: the chain's where known, else an installed tool's (K J-3).
                val toolOut = org.visadahyu.datapavan.network.chain.ChainStart.toolLeftOut(chain.on, chainTool, chain.tools.keys.toList(), outNow)
                ChainSection(
                    chain, privateDns, chainActions, tunnelled, waiting.keys, logSwitch = at(LogSwitch.Place.CHAIN), chosen = logSwitch.chosen,
                    toolLeftOut = toolOut?.let { chain.tools[it] ?: chain.chainedName ?: it },
                    portStranger = portStranger,
                )
                // One setting, shown alike in every place: the chain's, which every place's change goes through.
                TunnelsSection(
                    tunnels.copy(logDestinations = chain.logDestinations), tunnelActions, outNow, logSwitch = at(LogSwitch.Place.TUNNELS),
                    chosen = logSwitch.chosen,
                    onlyOdoh = TunnelNames(
                        asksNoOther = dns.status?.onlyOdoh == true && dns.status.pausedSeconds == null,
                        onPause = { dnsActions.onPause(true) },
                    ),
                )
                RoutesSection(
                    view = tunnels,
                    chain = ways,
                    toolName = toolName,
                    leftOut = outNow,
                    choices = choices,
                    actions = tunnelActions,
                )
                // ADR 0058, decision 8: where Android does not say which app a lookup is for, while a tunnel or the tool
                // carries some apps, where every app's lookups go; not while Private DNS is strict, when Android sends
                // them to its provider itself (the review of 2026-12-09, minor 9).
                val tunnelCarries = through.isNotEmpty() || waiting.isNotEmpty()
                val toolCarries = chain.on && (chain.allApps || chain.apps.isNotEmpty())
                if (running && !held && privateDns !is PrivateDns.Strict) {
                    val defaultName = tunnels.configurations.firstOrNull()?.slot?.let { tunnels.names[it] }
                        ?: stringResource(R.string.tunnel_closed_name)
                    val only = when {
                        dns.status?.onlyOdoh != true -> UnnamedLookups.OnlyOdoh.OFF
                        dns.status.pausedSeconds != null -> UnnamedLookups.OnlyOdoh.PAUSED
                        else -> UnnamedLookups.OnlyOdoh.ON
                    }
                    val lines = UnnamedLookups.lines(
                        android.os.Build.VERSION.SDK_INT, dns.status?.onlyResolverAsks == true, tunnelCarries, toolCarries, only, stoppedTool,
                    )
                    for (line in lines) UnnamedLookupsLine(line, defaultName)
                }
                LeftOutSection(
                    leftOut, choices, onLoadApps, onLeaveOut, chain.on, chainTool, chain.tools.keys,
                    // Nothing is taken while every app is held, and nothing waits.
                    waits = leftOutNow?.takeIf { !held && it.apps != leftOut },
                    routed = tunnelCarries || toolCarries,
                    onTurn = onLeftOutTurn,
                    onListLeft = onLeftOutListLeft,
                    limitedApps = internet.choices.keys,
                )
                NewAppsSection(internet, profile, noticesReach, newApps, onInternetUnnamed)
                InternetListSection(internet, internetNames, onInternetApp, onInternetUnnamed)
            }
            LogSettings(
                retentionDays, deleted, logLock, screenLock, onRetention, onDelete, profile = profile,
                baseline = { BaselineSection(baseline, onBaseline, onBaselineAgain) },
            ) {
                if (LogSwitch.Place.ALONE in places && !settingsClosed) {
                    LogSwitchAlone(
                        chain.logDestinations, chainActions.onLogDestinations, Modifier.bringingIntoView(at(LogSwitch.Place.ALONE)),
                        chosen = logSwitch.chosen,
                    )
                }
            }
            ScreenshotSetting()
        }
    }
}

/**
 * The one line under the routes where Android does not say which app a lookup is for (ADR 0058, decision 8): every app's
 * lookups then go the way [line] names, through the default tunnel [tunnelName] or by Datapavan's encrypted way, and
 * through the tool where it carries apps, and names on the network still go to the network.
 */
@Composable
private fun UnnamedLookupsLine(line: UnnamedLookups.Line, tunnelName: String) {
    val text = when (line) {
        UnnamedLookups.Line.ONLY_ODOH_ANDROID_10 -> stringResource(R.string.unnamed_lookups_only_odoh_android_10)
        UnnamedLookups.Line.ONLY_ODOH_THIS_PHONE -> stringResource(R.string.unnamed_lookups_only_odoh_this_phone)
        UnnamedLookups.Line.ONLY_ODOH_TUNNEL -> stringResource(R.string.unnamed_lookups_only_odoh_tunnel)
        UnnamedLookups.Line.ONLY_ODOH_PAUSED -> stringResource(R.string.unnamed_lookups_only_odoh_paused)
        UnnamedLookups.Line.STOPPED_TOOL -> stringResource(R.string.owners_stopped_tool)
        UnnamedLookups.Line.TUNNEL_ANDROID_10 -> stringResource(R.string.unnamed_lookups_tunnel_android_10, isolate(tunnelName))
        UnnamedLookups.Line.TUNNEL_THIS_PHONE -> stringResource(R.string.unnamed_lookups_tunnel_this_phone, isolate(tunnelName))
        UnnamedLookups.Line.TOOL_ANDROID_10 -> stringResource(R.string.unnamed_lookups_tool_android_10)
        UnnamedLookups.Line.TOOL_THIS_PHONE -> stringResource(R.string.unnamed_lookups_tool_this_phone)
        UnnamedLookups.Line.BOTH_ANDROID_10 -> stringResource(R.string.unnamed_lookups_both_android_10, isolate(tunnelName))
        UnnamedLookups.Line.BOTH_THIS_PHONE -> stringResource(R.string.unnamed_lookups_both_this_phone, isolate(tunnelName))
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("unnamed-lookups"))
}

/** Why the network part reads fewer names while Private DNS encrypts the lookups, and what it still names. */
@Composable
private fun PrivateDnsNote(privateDns: PrivateDns) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Android's own name for the setting, read from the phone (ADR 0054).
        Text(
            labelAlone("private_dns"),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            when (privateDns) {
                // The provider's name keeps its own direction inside a right-to-left sentence.
                is PrivateDns.Strict -> stringResource(
                    R.string.private_dns_strict_quoted, BidiFormatter.getInstance().unicodeWrap(privateDns.host), quotedLabel("private_dns"),
                )
                else -> stringResource(R.string.private_dns_network)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(stringResource(R.string.private_dns_still_named), style = MaterialTheme.typography.bodyMedium)
        AndroidLabelsNote("private_dns")
    }
}

/**
 * How long the connection log keeps its records, and its wipe, one tap away (ADR 0037). What it says
 * of earlier days is only what holds on this phone: shut while it is locked once the log's key pair is
 * tied to the lock and the phone has a screen lock; open at any time if the phone has none, or refused
 * that key pair ([screenLock] is whether it has one); nothing before the key pair exists. [baseline] draws what compares
 * an app's days without a log of 30 of them, which the log's wipe takes too. [logSwitch] draws the
 * switch "Log where apps connect ..." here where no other section does (LogSwitch).
 */
@Composable
private fun LogSettings(
    retentionDays: Int,
    deleted: Boolean,
    logLock: ConnectionLog.Lock,
    screenLock: Boolean,
    onRetention: (Int) -> Unit,
    onDelete: () -> Unit,
    profile: Boolean = false,
    baseline: @Composable () -> Unit = {},
    logSwitch: @Composable () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.log_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        if (retentionDays == 0) {
            Text(stringResource(R.string.log_not_kept), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringResource(R.string.log_encrypted), style = MaterialTheme.typography.bodyMedium)
            when {
                logLock == ConnectionLog.Lock.ANY_TIME -> Text(stringResource(R.string.log_lock_refused), style = MaterialTheme.typography.bodyMedium)
                // Where the screen lock is set, as Android names the setting (ADR 0054).
                !screenLock -> {
                    Text(stringResource(R.string.log_no_screen_lock_quoted, quotedLabel("screen_lock")), style = MaterialTheme.typography.bodyMedium)
                    AndroidLabelsNote("screen_lock")
                }
                logLock == ConnectionLog.Lock.UNLOCKED_ONLY -> Text(stringResource(R.string.log_locked), style = MaterialTheme.typography.bodyMedium)
                else -> Unit
            }
        }
        // Under ADR 0047's profile the log keeps nothing, and its choice is not shown (W9, part 1, decision 2).
        if (profile) Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_sets_this), style = MaterialTheme.typography.bodyMedium)
        if (!profile) Text(stringResource(R.string.log_keep), style = MaterialTheme.typography.bodyMedium)
        if (!profile) Column(Modifier.selectableGroup()) {
            for (days in ConnectionLog.RETENTION_CHOICES) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = days == retentionDays, role = Role.RadioButton) { onRetention(days) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The row is the control; the button only shows the choice.
                    RadioButton(selected = days == retentionDays, onClick = null)
                    Text(retentionLabel(days), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        if (retentionDays == 1) Text(stringResource(R.string.log_one_day_calls), style = MaterialTheme.typography.bodyMedium)
        // Before the choice, whatever it is now: what 30 days give and fewer do not, with what they cost.
        if (!profile) Text(stringResource(R.string.log_30_compares), style = MaterialTheme.typography.bodyMedium)
        if (!profile) baseline()
        logSwitch()
        OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.log_delete)) }
        if (deleted) {
            Text(
                stringResource(R.string.log_deleted),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The words of a retention's choice, wherever it is chosen or named. */
@Composable
internal fun retentionLabel(days: Int): String =
    if (days == 0) stringResource(R.string.log_keep_none) else pluralStringResource(R.plurals.log_keep_days, days, days)

/** Before a [shorter] retention is taken that does not keep every day of the log: which choice it was, and how many days go, at once and for good. */
@Composable
internal fun ShorterLogDialog(shorter: ShorterLog, onYes: () -> Unit, onNo: () -> Unit) {
    val choice = retentionLabel(shorter.days)
    AlertDialog(
        onDismissRequest = onNo,
        // The dialog is a window of its own: its tags as resource ids too, for the emulator check.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(stringResource(R.string.log_shorter_title), Modifier.semantics { heading() }) },
        text = {
            Text(
                shorter.lost?.let { pluralStringResource(R.plurals.log_shorter_days, it, it, choice) } ?: stringResource(R.string.log_shorter_unknown, choice),
                modifier = Modifier.testTag("log-shorter"),
            )
        },
        confirmButton = { TextButton(onClick = onYes, modifier = Modifier.testTag("log-shorter-confirm")) { Text(stringResource(R.string.log_shorter_yes)) } },
        dismissButton = {
            TextButton(onClick = onNo, modifier = Modifier.testTag("log-shorter-cancel")) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) }
        },
    )
}

/**
 * Every screen blocks screenshots and screen recordings (ADR 0040). A person who needs a screenshot to ask
 * for help allows it here for one minute; it is blocked again then, or when the network part leaves the screen.
 */
@Composable
private fun ScreenshotSetting() {
    val lifted by ScreenProtection.lifted.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.screenshots_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(if (lifted) R.string.screenshots_allowed else R.string.screenshots_blocked),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (lifted) {
            OutlinedButton(onClick = ScreenProtection::protect) { Text(stringResource(R.string.screenshots_block)) }
        } else {
            OutlinedButton(onClick = ScreenProtection::lift) { Text(stringResource(R.string.screenshots_allow)) }
        }
    }
}

/**
 * Every app can tell that a VPN is on, and the network part cannot hide that (ADR 0041): this section says so, and
 * lets the user leave out an app that does not work with the network part. The list of apps opens on request. What is changed
 * in it while the tunnel runs is taken together once the list is left ([LeftOutTurn][org.visadahyu.datapavan.network.LeftOutTurn];
 * amended on 2026-12-22 and 23): [waits] is what the tunnel has and when it takes the list, null where it has it as it is, and
 * [routed] whether any app goes through a tool or a tunnel.
 */
@Composable
private fun LeftOutSection(
    leftOut: Set<String>,
    choices: List<AppChoice>,
    onLoadApps: () -> Unit,
    onLeaveOut: (String, Boolean) -> Unit,
    chainOn: Boolean = false,
    chainTool: String? = null,
    tools: Collection<String> = emptyList(),
    waits: org.visadahyu.datapavan.network.LeftOutNow? = null,
    routed: Boolean = false,
    onTurn: (org.visadahyu.datapavan.network.LeftOutTurn) -> Unit = {},
    onListLeft: () -> Unit = {},
    /** The apps whose internet the user limited (ADR 0067): outside the VPN nothing could, so they are not left out while they are. */
    limitedApps: Set<String> = emptySet(),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.left_out_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.vpn_seen), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.left_out_why), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.left_out_does), style = MaterialTheme.typography.bodyMedium)
        Text(
            if (leftOut.isEmpty()) {
                stringResource(R.string.left_out_none)
            } else {
                pluralStringResource(R.plurals.left_out_count, leftOut.size, leftOut.size)
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        waits?.let { LeftOutWaits(it, takesBack = (it.apps - leftOut).isNotEmpty(), routed, onTurn) }
        OutlinedButton(
            onClick = {
                open = !open
                if (open) onLoadApps() else onListLeft()
            },
            modifier = Modifier.testTag("left-out-list"),
        ) { Text(stringResource(if (open) R.string.left_out_done else R.string.left_out_choose)) }
        if (open) {
            for (app in choices) {
                val out = app.packageName in leftOut
                // The chain's tool cannot be left out (C1, the audit's J2), nor while the chain is on any installed tool it
                // can go through (K J-3); one left out before can be taken back in.
                val limited = !out && app.packageName in limitedApps
                val kept = limited || !out && !org.visadahyu.datapavan.network.chain.ChainStart.mayLeaveOut(app.packageName, chainOn, chainTool, tools)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = out, enabled = !kept, role = Role.Checkbox) { onLeaveOut(app.packageName, it) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The row is the control; the box only shows the choice.
                    Checkbox(checked = out, onCheckedChange = null, enabled = !kept)
                    Text(app.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
                if (kept) Text(stringResource(if (limited) R.string.internet_left_out_kept else R.string.left_out_tool_kept), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * What a changed list costs, when the running tunnel takes it ([now]), at the latest too where it [takesBack] an app, which goes out
 * past Datapavan until then, and the two other moments the user may choose.
 */
@Composable
private fun LeftOutWaits(
    now: org.visadahyu.datapavan.network.LeftOutNow,
    takesBack: Boolean,
    routed: Boolean,
    onTurn: (org.visadahyu.datapavan.network.LeftOutTurn) -> Unit,
) {
    val turn = now.turn
    val most = org.visadahyu.datapavan.network.LeftOutTurn.most(takesBack, routed)
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.testTag("left-out-waits"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (routed) R.string.left_out_moment_routed else R.string.left_out_moment), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(
                when (turn) {
                    org.visadahyu.datapavan.network.LeftOutTurn.QUIET -> R.string.left_out_waits_quiet
                    org.visadahyu.datapavan.network.LeftOutTurn.NEXT_START -> R.string.left_out_waits_next
                    else -> R.string.left_out_done_quiet
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (turn == org.visadahyu.datapavan.network.LeftOutTurn.QUIET && now.by != null) {
            val by = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now.by))
            Text(stringResource(R.string.left_out_waits_by, by), style = MaterialTheme.typography.bodyMedium)
        } else if (turn == org.visadahyu.datapavan.network.LeftOutTurn.NONE && most != null) {
            val minutes = (most / 60_000).toInt()
            Text(pluralStringResource(R.plurals.left_out_done_by, minutes, minutes), style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = { onTurn(org.visadahyu.datapavan.network.LeftOutTurn.NOW) }, modifier = Modifier.testTag("left-out-now")) {
            Text(stringResource(R.string.left_out_now))
        }
        if (routed && turn != org.visadahyu.datapavan.network.LeftOutTurn.NEXT_START) {
            OutlinedButton(
                onClick = { onTurn(org.visadahyu.datapavan.network.LeftOutTurn.NEXT_START) },
                modifier = Modifier.testTag("left-out-next"),
            ) { Text(stringResource(R.string.left_out_next)) }
        }
    }
}

/**
 * The network part's small settings, sealed under key A, can no longer be opened (W9, part 3b; `SealedSettings`): they
 * went, and every app is held until the user has read so here; the one button says it was read, and the apps then go
 * their way, as with nothing set. The first card of the screen, behind Advanced's own lock; it names no app and no
 * setting's value.
 */
@Composable
private fun SettingsLostCard(onSeen: () -> Unit) {
    androidx.compose.material3.Card(Modifier.fillMaxWidth().testTag("settings-lost")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_lost_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.settings_lost_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.settings_lost_note), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onSeen, modifier = Modifier.testTag("settings-lost-seen")) {
                Text(stringResource(R.string.settings_lost_seen))
            }
        }
    }
}
