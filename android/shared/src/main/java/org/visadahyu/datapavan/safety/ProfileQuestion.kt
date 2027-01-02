package org.visadahyu.datapavan.safety

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import org.visadahyu.datapavan.shared.R

/** The answers in the order the question shows them, each with its words and its test tag. */
internal val ANSWERS = listOf(
    ProfileAnswer.YES to R.string.profile_answer_yes,
    ProfileAnswer.NO to R.string.profile_answer_no,
    ProfileAnswer.UNSURE to R.string.profile_answer_unsure,
)

/**
 * ADR 0047's question, decision 1 (W9, part 2; part 3 composes it in Basic): about the user's own situation, never a
 * place, with what the profile changes and costs (decision 8) before the answers. The answer is chosen, then stored by
 * "Continue" through [Profile.answer]; "Yes" and "I'm not sure" on a phone where the switch is off now (a second run)
 * first confirm what turning it on deletes (decision 4). Where [gated] says so for an answer, [gate] is drawn in the
 * question's place first, so that Advanced asks for its own code before the switch turns on (decision 6), and the answer
 * is stored when the gate goes on; the answer waiting there is kept across a rotation (W9 part 2's review, the minor of
 * `pendingStore`). [onStored] runs as soon as an answer is stored, so that the edition's lock guards the screen from
 * then on (review O4). [below] draws what the edition asks on the same screen (Advanced's summary, ADR 0046 (a)) for the
 * answer chosen so far. After "I'm not sure" the one screen of part 1 says what that costs and offers the switch to turn
 * it off ([ProfileUnsure]); [onDone] runs when the user goes on from it, or at once for the other answers.
 */
@Composable
fun ProfileQuestion(
    advanced: Boolean,
    onDone: (ProfileAnswer) -> Unit,
    gated: (ProfileAnswer) -> Boolean = { false },
    gate: @Composable (proceed: () -> Unit, cancel: () -> Unit) -> Unit = { _, _ -> },
    onStored: (ProfileAnswer) -> Unit = {},
    below: @Composable (ProfileAnswer?) -> Unit = {},
    keeps: Boolean = false,
) {
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf<ProfileAnswer?>(null) }
    var unsure by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var waiting by rememberSaveable { mutableStateOf<ProfileAnswer?>(null) }
    if (unsure) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ProfileUnsure(advanced = advanced, onTurnOff = { Profile.set(context, false) })
            Button(onClick = { onDone(ProfileAnswer.UNSURE) }, modifier = Modifier.testTag("profile-unsure-continue")) {
                Text(stringResource(R.string.profile_question_continue))
            }
        }
        return
    }
    val write = { answer: ProfileAnswer ->
        storeAnswer(answer, write = { Profile.answer(context, it) }, onStored = onStored, showUnsure = { unsure = true }, onDone = onDone)
    }
    val store = { answer: ProfileAnswer -> if (gated(answer)) waiting = answer else write(answer) }
    // The gate in the question's place while an answer waits for it; the answer chosen is kept meanwhile.
    waiting?.let { answer ->
        // An answer kept waiting across a rotation whose gate was passed meanwhile (a code set as the screen was made
        // again): stored now, as the user asked.
        LaunchedEffect(answer) {
            if (!gated(answer)) {
                waiting = null
                write(answer)
            }
        }
        gate(
            {
                waiting = null
                write(answer)
            },
            { waiting = null },
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.profile_question_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.profile_question_examples), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.profile_question_what), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_what), style = MaterialTheme.typography.bodyMedium)
        ProfileCosts(advanced)
        ProfileLimits(advanced)
        Text(
            stringResource(R.string.profile_question_answers),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Column(Modifier.selectableGroup()) {
            for ((answer, words) in ANSWERS) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = chosen == answer, role = Role.RadioButton) { chosen = answer }
                        .padding(vertical = 8.dp)
                        .testTag("profile-answer-${answer.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = chosen == answer, onClick = null)
                    Text(stringResource(words), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
        Text(stringResource(R.string.profile_question_later), style = MaterialTheme.typography.bodyMedium)
        below(chosen)
        Button(
            enabled = chosen != null,
            onClick = {
                val answer = chosen ?: return@Button
                // Turning it on again on a phone that kept things deletes them: confirmed first, as the switch does; and
                // on a phone where 0.1.x kept a journal, a review or a scan before the question was ever asked ([keeps]).
                if (answer != ProfileAnswer.NO && confirmsDeletion(Profile.value(context), keeps)) confirming = true else store(answer)
            },
            modifier = Modifier.testTag("profile-question-continue"),
        ) { Text(stringResource(R.string.profile_question_continue)) }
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
                        chosen?.let(store)
                    },
                    modifier = Modifier.testTag("profile-on-confirm"),
                ) { Text(stringResource(R.string.profile_on_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.profile_cancel)) } },
        )
    }
}

/**
 * What storing [answer] does, in its order (W9 part 2's review O4): written ([write]), then [onStored] at once, so that
 * the edition's lock guards the screen from that moment, "I'm not sure"'s screen of costs and its switch included;
 * then that screen ([showUnsure]), or [onDone].
 */
internal fun storeAnswer(
    answer: ProfileAnswer,
    write: (ProfileAnswer) -> Unit,
    onStored: (ProfileAnswer) -> Unit,
    showUnsure: () -> Unit,
    onDone: (ProfileAnswer) -> Unit,
) {
    write(answer)
    onStored(answer)
    if (answer == ProfileAnswer.UNSURE) showUnsure() else onDone(answer)
}

/**
 * Whether an answer that turns the switch on asks first, naming what goes (decision 4): the switch was off, or it was
 * never asked and the phone keeps what the profile deletes ([keeps], W9 part 3: 0.1.x's journal, sensor review or
 * scan file, read off the main thread by the caller).
 */
fun confirmsDeletion(value: ProfileValue, keeps: Boolean): Boolean =
    value == ProfileValue.OFF || (value == ProfileValue.UNASKED && keeps)

/** ADR 0047 decision 8's honest limits, told before the answer, as the question's screen must. */
@Composable
fun ProfileLimits(advanced: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.profile_limit_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.profile_limit_found), style = MaterialTheme.typography.bodyMedium)
        if (advanced) Text(stringResource(R.string.profile_limit_found_advanced), style = MaterialTheme.typography.bodyMedium)
        // Basic alone has a live camera (ADR 0071, unit 2b), and Android's dashboard is there from 12 on.
        if (!advanced && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Text(stringResource(R.string.profile_limit_camera), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_limit_aim), style = MaterialTheme.typography.bodyMedium)
        // Only Advanced has a sensor log; Android's own dashboard is there from Android 12 on.
        if (advanced) {
            Text(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stringResource(R.string.profile_limit_sensors)
                else stringResource(R.string.profile_limit_sensors_no_list, Build.VERSION.RELEASE),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(stringResource(R.string.profile_limit_uninstall), style = MaterialTheme.typography.bodyMedium)
        // What removing each edition loses, and where Google Play's stays (W9, part 3, the audit's major 7).
        Text(
            stringResource(if (advanced) R.string.profile_limit_uninstall_advanced else R.string.profile_limit_uninstall_basic),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (Profile.play(LocalContext.current)) Text(stringResource(R.string.profile_limit_uninstall_play), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(if (advanced) R.string.profile_limit_private_space_advanced else R.string.profile_limit_private_space_basic),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
