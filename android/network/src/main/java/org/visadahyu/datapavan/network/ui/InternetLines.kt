package org.visadahyu.datapavan.network.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import org.visadahyu.datapavan.network.internet.InternetChoice
import org.visadahyu.datapavan.network.internet.InternetChoice.Use
import org.visadahyu.datapavan.network.internet.InternetView
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/** Whether an app can be given a choice, and why not (ADR 0067, decisions 1 (b), 1 (d) and 6). */
internal enum class InternetOffer {
    ALL,

    /** The keyboard in use: ADR 0046 counts it as used whenever the screen is on, so "only while you use it" would cut nothing. */
    KEYBOARD,

    /** Google Play services: the question before "No internet" says what stops. */
    PLAY_SERVICES,

    /** The circumvention tool, while other apps go through it. */
    TOOL,

    /** Left out of the VPN: a choice takes it back in, which the page says. */
    LEFT_OUT,

    /** Datapavan itself, Android's own parts, and what Android named no app for. */
    NONE,
}

/**
 * One app's internet, for its row in "Now" and its page (ADR 0067, decision 5): the [choice] kept, until when it is allowed for an hour, what
 * was refused so far ([tries], null where nothing counts it), and whether usage access is there for "only while you use it". And what of it does not hold here: nothing
 * once Android 10 is no longer asked ([holds]); the names it looks up ([namesTogether]); what Android names no app for, where the user lets it through ([unnamedLet]).
 */
internal data class AppInternet(
    val choice: InternetChoice,
    val allowedUntil: Long? = null,
    val tries: Long? = null,
    val offer: InternetOffer = InternetOffer.ALL,
    val usageAccess: Boolean = true,
    val holds: Boolean = true,
    val namesTogether: Boolean = false,
    val unnamedLet: Boolean = false,
)

/** The taps, by all the packages that share the app's UID. */
internal class InternetActions(
    val onChoose: (List<String>, InternetChoice) -> Unit = { _, _ -> },
    val onAllow: (List<String>) -> Unit = {},
    val onAgain: (List<String>) -> Unit = {},
    /** Whether what Android names no app for goes through. */
    val onUnnamed: (Boolean) -> Unit = {},
)

/** What the choice is called on an app's row and in the list of the apps with one. */
internal fun internetWords(choice: InternetChoice): Int = with(choice.plain()) {
    when (use) {
        Use.NEVER -> R.string.internet_never_yours
        Use.IN_USE -> when {
            offMobile -> R.string.internet_in_use_no_mobile_yours
            offWifi -> R.string.internet_in_use_no_wifi_yours
            else -> R.string.internet_in_use_yours
        }
        Use.ALWAYS -> when {
            offMobile -> R.string.internet_no_mobile_yours
            offWifi -> R.string.internet_no_wifi_yours
            else -> R.string.internet_allowed
        }
    }
}

/** An app's row in "Now": nothing for an app with no choice; else the choice, what it refused, and the hour's undo. */
@Composable
internal fun InternetRow(context: Context, internet: AppInternet, packages: List<String>, actions: InternetActions) {
    if (!internet.choice.cuts || packages.isEmpty()) return
    Text(stringResource(internetWords(internet.choice)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("internet-choice"))
    InternetOtherwise(internet)
    internet.tries?.takeIf { it > 0 }?.let { tries ->
        val n = tries.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        Text(pluralStringResource(R.plurals.internet_tries, n, n), style = MaterialTheme.typography.bodyMedium)
    }
    InternetHour(context, internet, packages, actions)
}

/** Where it is not as the choice says: it does not hold on this phone any more, or it waits for usage access. */
@Composable
private fun InternetOtherwise(internet: AppInternet) {
    val words = internetOtherwise(internet) ?: return
    Text(stringResource(words), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("internet-otherwise"))
}

internal fun internetOtherwise(internet: AppInternet): Int? = when {
    !internet.choice.cuts -> null
    !internet.holds -> R.string.internet_past
    !internet.usageAccess && internet.choice.plain().use == Use.IN_USE -> R.string.internet_no_access_waits
    else -> null
}

/** What the choice does not stop, on this phone and with these settings (ADR 0067, decision 6); [behind], where the app goes through a tool or a WireGuard configuration. */
internal fun internetLimits(internet: AppInternet, behind: Boolean): List<Int> = with(internet.choice.plain()) {
    listOfNotNull(
        R.string.internet_limit_vpn,
        R.string.internet_limit_others,
        R.string.internet_limit_carried,
        R.string.internet_limit_names.takeIf { internet.namesTogether },
        if (internet.unnamedLet) R.string.internet_limit_unnamed_let else R.string.internet_limit_unnamed,
        R.string.internet_limit_network.takeIf { behind && (offWifi || offMobile) },
        R.string.internet_limit_copies,
    )
}

/**
 * Under the apps of "Now" (ADR 0067, decision 5 (b)): the limited apps that have no row there, since nothing of theirs passed, but that tried, each with its choice, its
 * undo and its page; and what Android named no app for, which was refused beside them.
 */
@Composable
internal fun InternetQuiet(context: Context, internet: InternetView, rows: Set<Int?>, only: String?, actions: InternetActions, onApp: (Int?) -> Unit) {
    val quiet = internet.quiet(rows, only)
    // Of no app, so not where the user sees one alone.
    val unnamed = only == null && internet.choices.isNotEmpty() && (internet.unnamedTries > 0 || internet.unnamedLet)
    if (quiet.isEmpty() && !unnamed) return
    Column(Modifier.testTag("internet-quiet"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (quiet.isNotEmpty()) Text(stringResource(R.string.internet_quiet_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for (app in quiet) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onApp(app.uid) }) { Text(label(app, app.uid)) }
                InternetRow(context, internet.of(app.uid, app.packages), app.packages, actions)
            }
        }
        if (unnamed) {
            Text(stringResource(R.string.now_app_unnamed), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            if (internet.unnamedTries > 0) {
                val n = internet.unnamedTries.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                Text(pluralStringResource(R.plurals.internet_unnamed_tries, n, n), style = MaterialTheme.typography.bodyMedium)
            }
            InternetUnnamed(internet.unnamedLet, actions.onUnnamed)
        }
    }
}

/** What becomes of what Android names no app for while an app is limited, and the switch that lets it through. */
@Composable
internal fun InternetUnnamed(let: Boolean, onChange: (Boolean) -> Unit) {
    Text(stringResource(if (let) R.string.internet_unnamed_means_let else R.string.internet_unnamed_means), style = MaterialTheme.typography.bodySmall)
    Under(R.string.internet_unnamed_let, let, "internet-unnamed", start = 0, onChange)
}

/** "Allow for an hour", or until when it is allowed and the tap that ends it. */
@Composable
private fun InternetHour(context: Context, internet: AppInternet, packages: List<String>, actions: InternetActions) {
    val until = internet.allowedUntil
    if (until != null) {
        Text(
            stringResource(R.string.internet_allowed_until, whenText(context, until)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        OutlinedButton(onClick = { actions.onAgain(packages) }, modifier = Modifier.testTag("internet-again")) { Text(stringResource(R.string.internet_again)) }
    } else {
        OutlinedButton(onClick = { actions.onAllow(packages) }, modifier = Modifier.testTag("internet-allow")) { Text(stringResource(R.string.internet_allow)) }
    }
}

/** The choice on an app's page: the three, what stands under them, the hour's undo, and what a cut does not do. */
@Composable
internal fun InternetSection(context: Context, internet: AppInternet, packages: List<String>, behind: Boolean, actions: InternetActions) {
    if (internet.offer == InternetOffer.NONE || packages.isEmpty()) return
    var asking by rememberSaveable { mutableStateOf(false) }
    val choice = internet.choice.plain()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("internet-section")) {
        Text(stringResource(R.string.internet_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (internet.offer == InternetOffer.TOOL) {
            Text(stringResource(R.string.internet_tool), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        if (packages.size > 1) Text(stringResource(R.string.internet_together, packages.joinToString(", ") { isolateLtr(it) }), style = MaterialTheme.typography.bodyMedium)
        if (internet.offer == InternetOffer.LEFT_OUT) Text(stringResource(R.string.internet_left_out), style = MaterialTheme.typography.bodyMedium)
        val choose = { wanted: InternetChoice ->
            if (wanted.use == Use.NEVER && internet.offer == InternetOffer.PLAY_SERVICES) asking = true else actions.onChoose(packages, wanted)
        }
        val inUse = internet.offer != InternetOffer.KEYBOARD
        Column(Modifier.selectableGroup()) {
            Choice(R.string.internet_allowed, choice.use == Use.ALWAYS, "internet-always") { choose(choice.copy(use = Use.ALWAYS)) }
            // Shown where it cannot be made too, with why, if it stands from before.
            if (inUse || choice.use == Use.IN_USE) {
                Choice(R.string.internet_in_use, choice.use == Use.IN_USE, "internet-in-use", enabled = internet.usageAccess && inUse) { choose(choice.copy(use = Use.IN_USE)) }
            }
            Choice(R.string.internet_never, choice.use == Use.NEVER, "internet-never") { choose(InternetChoice.NONE) }
        }
        InternetOtherwise(internet)
        when {
            !inUse -> Text(stringResource(R.string.internet_keyboard), style = MaterialTheme.typography.bodySmall)
            !internet.usageAccess && choice.use == Use.IN_USE -> Unit
            !internet.usageAccess -> Text(stringResource(R.string.internet_needs_access), style = MaterialTheme.typography.bodySmall)
            else -> Text(stringResource(R.string.internet_in_use_means), style = MaterialTheme.typography.bodySmall)
        }
        if (choice.use != Use.NEVER) {
            Under(R.string.internet_no_mobile, choice.offMobile, "internet-no-mobile") { choose(choice.copy(offMobile = it)) }
            Under(R.string.internet_no_wifi, choice.offWifi, "internet-no-wifi") { choose(choice.copy(offWifi = it)) }
        }
        if (choice.use == Use.IN_USE) Under(R.string.internet_while_shown, choice.whileShown, "internet-while-shown") { choose(choice.copy(whileShown = it)) }
        if (choice.cuts) {
            InternetHour(context, internet, packages, actions)
            Text(stringResource(R.string.internet_limits_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            for (limit in internetLimits(internet, behind)) {
                Text(stringResource(limit), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            title = { Text(stringResource(R.string.internet_play_title)) },
            text = { Text(stringResource(R.string.internet_play_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        actions.onChoose(packages, InternetChoice.NONE)
                    },
                    modifier = Modifier.testTag("internet-play-confirm"),
                ) { Text(stringResource(R.string.internet_never)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) } },
        )
    }
}

/** The network screen's list of the apps with a choice, so that one forgotten for months is found (ADR 0067, decision 5 (b)): each with what was chosen, and its page. */
@Composable
internal fun InternetListSection(internet: InternetView, names: Map<String, String>, onApp: (String) -> Unit, onUnnamed: (Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.internet_list_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        if (internet.unread > 0) {
            Text(
                pluralStringResource(R.plurals.internet_list_unread, internet.unread, internet.unread),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (internet.choices.isEmpty()) {
            Text(stringResource(R.string.internet_list_none), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        Text(pluralStringResource(R.plurals.internet_list_count, internet.choices.size, internet.choices.size), style = MaterialTheme.typography.bodyMedium)
        if (!internet.holds) Text(stringResource(R.string.internet_past), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        InternetUnnamed(internet.unnamedLet, onUnnamed)
        // At once where one of them waits, which a notice says and leads here.
        if (!open && !internet.waits) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("internet-list")) { Text(stringResource(R.string.internet_list_open)) }
            return@Column
        }
        for ((packageName, choice) in internet.choices.entries.sortedBy { names[it.key]?.lowercase() ?: it.key }) {
            Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onApp(packageName) }.padding(vertical = 4.dp).testTag("internet-list-app"),
            ) {
                // An app that is not installed now keeps its choice for the day it is again.
                Text(names[packageName]?.let(::isolate) ?: isolateLtr(packageName), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(internetWords(choice)), style = MaterialTheme.typography.bodyMedium)
                if (internet.holds) InternetOtherwise(AppInternet(choice, usageAccess = internet.usageAccess))
            }
        }
    }
}

@Composable
private fun Choice(words: Int, selected: Boolean, tag: String, enabled: Boolean = true, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(stringResource(words), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Under(words: Int, on: Boolean, tag: String, start: Int = 36, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(start = start.dp, top = 4.dp, bottom = 4.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(words), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null)
    }
}
