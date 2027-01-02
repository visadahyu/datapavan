package org.visadahyu.datapavan.safety

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.visadahyu.datapavan.shared.R
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/**
 * ADR 0047's switch, "Keep nothing on this phone", with what it changes and costs (decisions 1, 2 and 8), and the one
 * confirmation before it is turned on, which names what goes (decision 4). [onTurnOn] runs once the user confirmed;
 * in Advanced the caller then asks for a code where none is set ([advanced]).
 */
@Composable
fun ProfileSection(on: Boolean, advanced: Boolean, onTurnOn: () -> Unit, onTurnOff: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = on, role = Role.Switch, onValueChange = { wanted -> if (wanted) confirming = true else onTurnOff() })
                .padding(vertical = 4.dp)
                .testTag("profile-switch"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.profile_switch), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = null)
        }
        Text(stringResource(R.string.profile_what), style = MaterialTheme.typography.bodyMedium)
        if (!on) Text(stringResource(R.string.profile_off_note), style = MaterialTheme.typography.bodyMedium)
        ProfileCosts(advanced)
        // Decision 8's honest limits beside the switch too, not only before the question's answers (W9, part 3).
        ProfileLimits(advanced)
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.profile_on_title), Modifier.semantics { heading() }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.profile_on_body))
                    if (advanced) Text(stringResource(R.string.profile_on_body_advanced))
                    Text(stringResource(if (advanced) R.string.profile_on_body_phones_advanced else R.string.profile_on_body_phones))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onTurnOn()
                    },
                    modifier = Modifier.testTag("profile-on-confirm"),
                ) { Text(stringResource(R.string.profile_on_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.profile_cancel)) } },
        )
    }
}

/** What the profile costs and cannot hide (decisions 1 and 8), shown beside the switch and after "I'm not sure". */
@Composable
fun ProfileCosts(advanced: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.profile_costs_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.profile_costs), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(if (advanced) R.string.profile_costs_phones_advanced else R.string.profile_costs_phones), style = MaterialTheme.typography.bodyMedium)
        if (advanced) {
            Text(stringResource(R.string.profile_costs_advanced), style = MaterialTheme.typography.bodyMedium)
            // Where the tool connects shows in Now under the profile too (decision 8's fourth limit; W9, part 3).
            Text(stringResource(R.string.profile_tool_servers), style = MaterialTheme.typography.bodyMedium)
        }
        // Android holds the word of it for a process in the background (decision 3's limit), and the lines above say "until the screen turns off".
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Text(stringResource(R.string.profile_costs_late), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_limits), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_keyboard), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_other_edition), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * The one screen after "I'm not sure" (W9, part 1, decision 1): the profile is on, what that costs, and the one switch
 * that turns it off. Part 2's onboarding and part 3's question in Basic show it. It takes the question's place in the
 * caller's scrolling column, where "Continue" was tapped at the question's foot: its title is brought into view once as
 * it opens, so that it is read from its start, not from part way down its costs and limits (W9, part 3).
 */
@Composable
fun ProfileUnsure(advanced: Boolean, onTurnOff: () -> Unit) {
    val title = remember { BringIntoViewRequester() }
    var brought by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!brought) {
            title.bringIntoView()
            brought = true
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.profile_unsure_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.bringIntoViewRequester(title).semantics { heading() },
        )
        Text(stringResource(R.string.profile_unsure_body), style = MaterialTheme.typography.bodyMedium)
        ProfileSection(on = true, advanced = advanced, onTurnOn = {}, onTurnOff = onTurnOff)
    }
}

/** "Delete everything now", with its one confirmation (ADR 0047, decision 7). */
@Composable
fun WipeButton(advanced: Boolean, onWipe: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { confirming = true }, modifier = Modifier.testTag("wipe-now")) { Text(stringResource(R.string.wipe_now)) }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.wipe_title), Modifier.semantics { heading() }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.wipe_body))
                    if (advanced) Text(stringResource(R.string.wipe_body_advanced))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onWipe()
                    },
                    modifier = Modifier.testTag("wipe-confirm"),
                ) { Text(stringResource(R.string.wipe_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.profile_cancel)) } },
        )
    }
}

/** What the PanicKit settings show: the pinned app and its name, the trigger apps installed, the switch, the edition. */
data class PanicView(
    val pin: PanicPin?,
    val pinnedName: String?,
    val triggerApps: List<Pair<String, String>>,
    val profileOn: Boolean,
    val advanced: Boolean,
)

class PanicActions(
    val onConnect: (String) -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onAnswer: (PanicAnswer) -> Unit = {},
)

/**
 * The PanicKit responder's settings (ADR 0040, decision 3; W9, part 1, decision 5): the connected app, or the trigger
 * apps installed to connect one from here (the library's `setTriggerPackageName` flow), the answer to its signal while
 * the profile is off, greyed at "Delete everything" while it is on, and what any other app's signal does. A trigger app
 * is connected only through the same confirmation the trigger app's own request gets, with its package and its
 * certificate's first bytes, never by one tap on its label (W9, part 1, review C8). [codeSet] says, in Advanced, whether
 * a code is set.
 */
@Composable
fun PanicSection(view: PanicView, actions: PanicActions, codeSet: Boolean = true) {
    var disconnecting by rememberSaveable { mutableStateOf(false) }
    var connecting by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.panic_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.panic_what), style = MaterialTheme.typography.bodyMedium)
        val pin = view.pin
        if (pin == null) {
            Text(stringResource(R.string.panic_none), style = MaterialTheme.typography.bodyMedium)
            if (view.triggerApps.isEmpty()) {
                Text(stringResource(R.string.panic_no_app), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.panic_connect), style = MaterialTheme.typography.titleSmall)
                for ((packageName, name) in view.triggerApps) {
                    OutlinedButton(onClick = { connecting = packageName }, modifier = Modifier.testTag("panic-connect-$packageName")) { Text(name) }
                }
            }
        } else {
            Text(stringResource(R.string.panic_connected, view.pinnedName?.let(::isolate) ?: isolateLtr(pin.packageName)), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { disconnecting = true }, modifier = Modifier.testTag("panic-disconnect")) { Text(stringResource(R.string.panic_disconnect)) }
            Text(stringResource(R.string.panic_answer_title), style = MaterialTheme.typography.titleSmall)
            val chosen = if (view.profileOn) PanicAnswer.WIPE else pin.answer
            Column(Modifier.selectableGroup()) {
                for (answer in PanicAnswer.entries) {
                    val label = when (answer) {
                        PanicAnswer.DEFAULT -> if (view.advanced) R.string.panic_answer_lock else R.string.panic_answer_close
                        PanicAnswer.WIPE -> R.string.panic_answer_wipe
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = chosen == answer, enabled = !view.profileOn, role = Role.RadioButton) { actions.onAnswer(answer) }
                            .padding(vertical = 4.dp)
                            .testTag("panic-answer-${answer.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = chosen == answer, onClick = null, enabled = !view.profileOn)
                        Text(stringResource(label), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (view.profileOn) Text(stringResource(R.string.profile_sets_this), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            stringResource(if (view.advanced) R.string.panic_others_advanced else R.string.panic_others_basic),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    connecting?.let { packageName ->
        val manager = LocalContext.current.packageManager
        val sha = remember(packageName) { PanicKit.signer(manager, packageName) }
        Dialog(onDismissRequest = { connecting = null }) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Box(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                    PanicConnectContent(
                        name = view.triggerApps.firstOrNull { it.first == packageName }?.second ?: packageName,
                        packageName = packageName,
                        fingerprint = sha?.let(PanicConnect::fingerprintStart) ?: "?",
                        profileOn = view.profileOn,
                        advanced = view.advanced,
                        codeSet = codeSet,
                        onYes = {
                            connecting = null
                            if (sha != null) actions.onConnect(packageName)
                        },
                        onNo = { connecting = null },
                    )
                }
            }
        }
    }
    if (disconnecting && view.pin != null) {
        PanicDisconnectDialog(view.pinnedName ?: view.pin.packageName, view.advanced, onYes = {
            disconnecting = false
            actions.onDisconnect()
        }, onNo = { disconnecting = false })
    }
}

/** The disconnection's confirmation, in Settings and when the connected app asks (behind Advanced's lock). */
@Composable
fun PanicDisconnectDialog(name: String, advanced: Boolean, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(R.string.panic_disconnect_title, isolate(name)), Modifier.semantics { heading() }) },
        text = { Text(stringResource(if (advanced) R.string.panic_disconnect_body_advanced else R.string.panic_disconnect_body_basic)) },
        confirmButton = { TextButton(onClick = onYes, modifier = Modifier.testTag("panic-disconnect-confirm")) { Text(stringResource(R.string.panic_disconnect)) } },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.profile_cancel)) } },
    )
}

/**
 * The connection's confirmation (decision 5): the app's name, its package and its certificate's first bytes, and
 * what its signal will do. [codeSet] says, in Advanced, whether locking would do anything yet.
 */
@Composable
fun PanicConnectContent(
    name: String,
    packageName: String,
    fingerprint: String,
    profileOn: Boolean,
    advanced: Boolean,
    codeSet: Boolean,
    onYes: () -> Unit,
    onNo: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.panic_connect_title, isolate(name)), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.panic_connect_body, isolate(name), isolateLtr(packageName), isolateLtr(fingerprint)), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(
                when {
                    profileOn -> R.string.panic_connect_does_wipe
                    advanced -> R.string.panic_connect_does_lock
                    else -> R.string.panic_connect_does_close
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (advanced && !codeSet && !profileOn) Text(stringResource(R.string.panic_connect_no_code), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onNo) { Text(stringResource(R.string.profile_cancel)) }
            OutlinedButton(onClick = onYes, modifier = Modifier.testTag("panic-connect-yes")) { Text(stringResource(R.string.panic_connect_yes)) }
        }
    }
}
