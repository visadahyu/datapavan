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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("not-working-causes")) {
        Text(stringResource(R.string.not_working), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        val account = view.account ?: return@Column
        val internet = blocking.internet.of(view.app.uid, packages)
        val trackers = app != null && app.undo && app.allowedUntil == null
        val found = causes(internet, blocking.internet, trackers, view.way, view.namesHeld)
        for (words in account.phone.flatMap(::phoneWords)) Text(words.text(context), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("saw-phone"))
        for (cause in account.refused) {
            Text(stringResource(refusedWords(cause)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("saw-refused"))
            // As it stands now: where the user let it through since, until when and the way back.
            if (cause == Cause.INTERNET) InternetRow(context, internet, packages, actions.internet) else if (app != null) AppBlockingLines(context, app, packages, actions, counts = false)
        }
        for ((at, said) in account.said.withIndex()) {
            val words = saidWords(said).joinToString(" ") { it.text(context) }
            // What "Look again" found, and of when it is, are said by themselves where they are new. Nothing else changes them.
            val live = if (at == 0 || said is Said.TenMinutes || said is Said.Between) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
            Text(words, style = MaterialTheme.typography.bodyMedium, modifier = live.testTag("saw-app"))
        }
        OutlinedButton(onClick = onLook, modifier = Modifier.testTag("saw-again")) { Text(stringResource(R.string.saw_again)) }
        Settings(context, packages, blocking, app, view, found - account.refused.toSet(), actions)
        val helps = helps(found, view.way, internet.choice.cuts, account.facts)
        if (found.isEmpty()) Text(stringResource(if (Help.VPN_OFF in helps) R.string.not_working_nothing else R.string.not_working_no_setting), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("not-working-says"))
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
                Text(
                    if (way is AppWay.Tunnel) stringResource(R.string.not_working_tunnel, way.name ?: stringResource(R.string.tunnel_closed_name)) else stringResource(R.string.not_working_tool),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Cause.NAMES -> Text(stringResource(R.string.not_working_names), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Words with what stands in them: a [count], of which they are the plural; the [times] of day; or the name of the configuration that the app goes through. */
internal data class Words(val id: Int, val count: Int? = null, val times: List<Long> = emptyList(), val tunnel: AppWay.Tunnel? = null) {
    fun text(context: Context): String = when {
        count != null -> context.resources.getQuantityString(id, count, count)
        tunnel != null -> context.getString(id, tunnel.name ?: context.getString(R.string.tunnel_closed_name))
        else -> context.getString(id, *times.map { whenText(context, it) }.toTypedArray())
    }
}

/** What is said of what holds for the whole phone, in lines. */
internal fun phoneWords(fact: PhoneFact): List<Words> = when (fact) {
    PhoneFact.NoNetwork -> listOf(Words(R.string.saw_no_network))
    PhoneFact.OwnHeld -> listOf(Words(R.string.cut_off_title), Words(R.string.cut_off_text))
    PhoneFact.SignIn -> listOf(Words(R.string.saw_sign_in))
    PhoneFact.NoInternet -> listOf(Words(R.string.saw_no_internet))
    is PhoneFact.Names -> listOf(Words(if (fact.all) R.string.saw_names_all else R.string.saw_names, times = listOf(fact.since)))
    is PhoneFact.Tunnel -> listOf(Words(R.string.saw_tunnel, tunnel = fact.way), Words(kindWords(fact.kind)))
}

internal fun refusedWords(cause: Cause): Int = if (cause == Cause.INTERNET) R.string.saw_refused_internet else R.string.saw_refused_trackers

/** One sentence of the account; two where the second is of the first's number. */
internal fun saidWords(said: Said): List<Words> = when (said) {
    Said.Unasked -> listOf(Words(R.string.saw_unasked))
    is Said.From -> listOf(Words(R.plurals.saw_places, said.places), Words(R.plurals.saw_places_silent, said.from))
    is Said.NoneOf -> listOf(Words(R.plurals.saw_places_none, said.places))
    is Said.EachOf -> listOf(Words(R.plurals.saw_places_each, said.places))
    Said.Back -> listOf(Words(R.string.saw_back))
    Said.NoneBack -> listOf(Words(R.string.saw_none_back))
    Said.NotKept -> listOf(Words(R.string.saw_not_kept))
    is Said.Nothing -> listOf(Words(if (said.beside) R.string.saw_nothing_beside else R.string.saw_nothing, times = listOf(said.since)))
    is Said.Datagrams -> listOf(Words(if (said.alone) R.string.saw_udp_alone else R.string.saw_udp))
    Said.RefusedApart -> listOf(Words(R.string.saw_refused_apart))
    is Said.TenMinutes -> listOf(Words(R.string.saw_ten_minutes, times = listOf(said.at)))
    is Said.Between -> listOf(Words(R.string.saw_between, times = listOf(said.since, said.at)))
    Said.Short -> listOf(Words(R.string.saw_short))
    Said.Late -> listOf(Words(R.string.saw_late))
    Said.LateTunnel -> listOf(Words(R.string.saw_late_tunnel))
    Said.Together -> listOf(Words(R.string.saw_together))
    Said.OthersBack -> listOf(Words(R.string.saw_others_back))
    Said.OthersNone -> listOf(Words(R.string.saw_others_none))
    is Said.CannotTell -> listOf(Words(if (said.beside) R.string.saw_cannot_tell_beside else R.string.saw_cannot_tell))
}

/** The words of what helps; null for the VPN turned off, which the sentence on the settings says itself. */
internal fun helpWords(help: Help): Int? = when (help) {
    Help.NETWORK -> R.string.not_working_other_network
    Help.TOOL -> R.string.not_working_through_tool
    Help.LEAVE_OUT -> R.string.not_working_leave_out
    Help.VPN_OFF -> null
}
