package org.visadahyu.datapavan.network.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.internet.InternetView

/** The way the user sends an app: directly, through their circumvention tool, or through the WireGuard configuration named. */
internal sealed interface AppWay {
    data object Direct : AppWay
    data object Tool : AppWay

    /** [name] null where the configurations cannot be opened now. */
    data class Tunnel(val name: String?) : AppWay
}

/** What the user set that can keep an app from working, in the order in which it may be the cause (ADR 0067, decision 5 (c)). */
internal enum class Cause { INTERNET, TRACKERS, UNNAMED, WAY, NAMES }

/**
 * The causes that stand for the app of [internet]: its own internet limited, and not let through for now; trackers blocked in it ([trackers]: covered, and not allowed for
 * now); traffic that Android names no app for refused, while any app is limited; its [way], where it is not the direct one; and names that get no answer where the
 * user's own way for them fails ([namesHeld]). Nothing of a limit where it does not hold: with the VPN off, and on an Android 10 that is no longer asked.
 */
internal fun causes(internet: AppInternet, all: InternetView, trackers: Boolean, way: AppWay, namesHeld: Boolean): List<Cause> = buildList {
    val holds = internet.running && internet.holds
    if (holds && internet.choice.cuts && internet.allowedUntil == null) add(Cause.INTERNET)
    if (trackers) add(Cause.TRACKERS)
    if (holds && all.choices.isNotEmpty() && !all.unnamedLet) add(Cause.UNNAMED)
    if (way != AppWay.Direct) add(Cause.WAY)
    if (namesHeld) add(Cause.NAMES)
}

/**
 * Whether a name that the app looks up can get no answer since the user's own way for names fails: only where they allow no other ([strict]), and for an app that goes directly, since the
 * tool and a WireGuard configuration look names up themselves. For every app where Private DNS has a [provider], whose own address Android asks Datapavan for.
 */
internal fun namesHeld(strict: Boolean, way: AppWay, provider: Boolean): Boolean = strict && (way == AppWay.Direct || provider)

/**
 * "This app does not work" on an app's page: what the user set that may be the cause, the likeliest first, each with its own undo; and where nothing is, how to tell whether it
 * is Datapavan at all. An app left out of the VPN is none of Datapavan's, nor is any while the VPN is off.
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
) {
    if (packages.isEmpty() || view.leftOut || blocking.internet.tries == null) return
    var open by rememberSaveable(view.app.uid) { mutableStateOf(false) }
    if (!open) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("not-working")) { Text(stringResource(R.string.not_working)) }
        return
    }
    val internet = blocking.internet.of(view.app.uid, packages)
    val trackers = app != null && app.undo && app.allowedUntil == null
    val found = causes(internet, blocking.internet, trackers, view.way, view.namesHeld)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("not-working-causes")) {
        Text(stringResource(R.string.not_working), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(stringResource(if (found.isEmpty()) R.string.not_working_nothing else R.string.not_working_try), style = MaterialTheme.typography.bodyMedium)
        for (cause in found) {
            when (cause) {
                Cause.INTERNET -> InternetRow(context, internet, packages, actions.internet)
                Cause.TRACKERS -> if (app != null) {
                    Text(stringResource(R.string.not_working_trackers), style = MaterialTheme.typography.bodyMedium)
                    AppBlockingLines(context, app, packages, actions, counts = false)
                }
                Cause.UNNAMED -> InternetUnnamed(blocking.internet.unnamedLet, actions.internet.onUnnamed)
                Cause.WAY -> {
                    val way = view.way
                    Text(
                        if (way is AppWay.Tunnel) stringResource(R.string.not_working_tunnel, way.name ?: stringResource(R.string.tunnel_closed_name)) else stringResource(R.string.not_working_tool),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Cause.NAMES -> Text(stringResource(R.string.not_working_names), style = MaterialTheme.typography.bodyMedium)
            }
        }
        // One button for both: the ways and the names are set there.
        if (Cause.WAY in found || Cause.NAMES in found) {
            OutlinedButton(onClick = onNetwork, modifier = Modifier.testTag("not-working-network")) { Text(stringResource(R.string.not_working_network)) }
        }
    }
}
