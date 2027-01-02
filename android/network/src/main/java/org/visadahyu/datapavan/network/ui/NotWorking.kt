package org.visadahyu.datapavan.network.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.internet.InternetView

/**
 * The causes that stand for the app of [internet]: its own internet limited, and not let through for now; trackers blocked in it ([trackers]: covered, and not allowed for
 * now); traffic that Android names no app for refused, while any app is limited; its [way], where it is not the direct one; and names that get no answer where the
 * user's own way for them fails ([namesHeld]). Nothing of a limit where it does not hold: with the VPN off, and on an Android 10 that is no longer asked.
 */
internal fun causes(internet: AppInternet, all: InternetView, trackers: Boolean, way: AppWay, namesHeld: Boolean): List<Cause> = buildList {
    val holds = internet.running && internet.holds
    if (holds && internet.choice.cuts && internet.allowedUntil == null) add(Cause.INTERNET)
    if (trackers) add(Cause.TRACKERS)
    if (holds && all.limits && !all.unnamedLet) add(Cause.UNNAMED)
    if (way != AppWay.Direct) add(Cause.WAY)
    if (namesHeld) add(Cause.NAMES)
}

/**
 * Whether a name that the app looks up can get no answer since the user's own way for names fails: only where they allow no other ([strict]), and for an app that goes directly, since the
 * tool and a WireGuard configuration look names up themselves. For every app where Private DNS has a [provider], whose own address Android asks Datapavan for.
 */
internal fun namesHeld(strict: Boolean, way: AppWay, provider: Boolean): Boolean = strict && (way == AppWay.Direct || provider)

/**
 * "This app does not work" on an app's page (ADR 0067, decision 5 (c), and ADR 0073): what holds for the whole phone; what Datapavan refused this app, each with its undo; what it
 * saw of the app, and never why; then the other settings of the user's that may be the cause, and what helps to find it. An app left out of the VPN is none of Datapavan's,
 * nor is any while the VPN is off.
 *
 * **What was seen stands still while it is read** (ADR 0073, decision 11): it is [HistoryView.account], made by [onLook] as the page opens and at "Look again" alone, so that
 * nothing changes under a reader's eye and a screen reader says it once.
 */
@Composable
internal fun NotWorking(
    context: Context,
    packages: List<String>,
    blocking: BlockingView,
    app: AppBlocking?,
    view: HistoryView,
    actions: BlockingActions,
    onNetwork: () -> Unit,
    onLook: () -> Unit,
) {
    if (packages.isEmpty() || view.leftOut || blocking.internet.tries == null) return
    // That it is open, and nothing of what it says.
    var open by rememberSaveable(view.app.uid) { mutableStateOf(false) }
    if (!open) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("not-working")) { Text(stringResource(R.string.not_working)) }
        return
    }
    LaunchedEffect(view.app.uid, view.looks) { if (!view.looks) onLook() }
    val internet = blocking.internet.of(view.app.uid, packages)
    val trackers = app != null && app.undo && app.allowedUntil == null
    val found = causes(internet, blocking.internet, trackers, view.way, view.namesHeld)
    val account = view.account
    val left = found - account?.refused.orEmpty().mapNotNull { it.undo }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("not-working-causes")) {
        Text(stringResource(R.string.not_working), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (account != null) {
            for (line in accountLines(account, below = left.isNotEmpty())) {
                val live = if (line.spoken) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
                Text(line.words.joinToString(" ") { it.text(context) }, style = MaterialTheme.typography.bodyMedium, modifier = live.testTag(line.tag))
                // As it stands now: where the user let it through since, until when and the way back.
                when (line.undo) {
                    Cause.INTERNET -> InternetRow(context, internet, packages, actions.internet)
                    Cause.TRACKERS -> if (app != null) AppBlockingLines(context, app, packages, actions, counts = false)
                    else -> Unit
                }
            }
            OutlinedButton(onClick = onLook, modifier = Modifier.testTag("saw-again")) { Text(stringResource(R.string.saw_again)) }
        }
        // Whether the account is there or not: the undo of a setting waits for nothing.
        Settings(context, packages, blocking, app, view, left, actions)
        val helps = account?.let { helps(found, view.way, internet.choice, it.facts) }.orEmpty()
        if (found.isEmpty()) Text(stringResource(if (Help.VPN_OFF in helps) R.string.not_working_vpn_off else R.string.not_working_no_setting), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("not-working-says"))
        for (words in helps.mapNotNull(::helpWords)) Text(stringResource(words), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("not-working-help"))
        // One button for all: the ways, the names and the apps left out are set there.
        if (Cause.WAY in found || Cause.NAMES in found || Help.TOOL in helps || Help.LEAVE_OUT in helps) {
            OutlinedButton(onClick = onNetwork, modifier = Modifier.testTag("not-working-network")) { Text(stringResource(R.string.not_working_network)) }
        }
    }
}

/** The settings that stand but for those above already: what is [left], the likeliest first, each with its own undo. */
@Composable
private fun Settings(context: Context, packages: List<String>, blocking: BlockingView, app: AppBlocking?, view: HistoryView, left: List<Cause>, actions: BlockingActions) {
    if (left.isEmpty()) return
    Text(stringResource(R.string.not_working_try), style = MaterialTheme.typography.bodyMedium)
    for (cause in left) {
        when (cause) {
            Cause.INTERNET -> InternetRow(context, blocking.internet.of(view.app.uid, packages), packages, actions.internet)
            Cause.TRACKERS -> if (app != null) {
                Text(stringResource(R.string.not_working_trackers), style = MaterialTheme.typography.bodyMedium)
                AppBlockingLines(context, app, packages, actions, counts = false)
            }
            Cause.UNNAMED -> InternetUnnamed(blocking.internet.unnamedLet, actions.internet.onUnnamed)
            Cause.WAY -> {
                val way = view.way
                val name = (way as? AppWay.Tunnel)?.name
                val words = when {
                    name != null -> stringResource(R.string.not_working_tunnel, name)
                    way is AppWay.Tunnel -> stringResource(R.string.not_working_tunnel_closed)
                    else -> stringResource(R.string.not_working_tool)
                }
                Text(words, style = MaterialTheme.typography.bodyMedium)
            }
            Cause.NAMES -> Text(stringResource(R.string.not_working_names), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
