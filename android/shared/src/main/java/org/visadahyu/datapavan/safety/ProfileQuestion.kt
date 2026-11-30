package org.visadahyu.datapavan.safety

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
 * first confirm what turning it on deletes (decision 4). [beforeStore] runs with the answer and what stores it, so that
 * Advanced asks for its own code before the switch turns on (decision 6); [below] draws what the edition asks on the
 * same screen (Advanced's summary, ADR 0046 (a)) for the answer chosen so far. After "I'm not sure" the one screen of
 * part 1 says what that costs and offers the switch to turn it off ([ProfileUnsure]); [onDone] runs when the user goes
 * on from it, or at once for the other answers.
 */
@Composable
fun ProfileQuestion(
    advanced: Boolean,
    onDone: (ProfileAnswer) -> Unit,
    beforeStore: (ProfileAnswer, store: () -> Unit) -> Unit = { _, store -> store() },
    below: @Composable (ProfileAnswer?) -> Unit = {},
) {
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf<ProfileAnswer?>(null) }
    var unsure by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (unsure) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ProfileUnsure(advanced = advanced, onTurnOff = { Profile.set(context, false) })
            Button(onClick = { onDone(ProfileAnswer.UNSURE) }, modifier = Modifier.testTag("profile-unsure-continue")) {
                Text(stringResource(R.string.profile_question_continue))
            }
        }
        return
    }
    val store = { answer: ProfileAnswer ->
        beforeStore(answer) {
            Profile.answer(context, answer)
            if (answer == ProfileAnswer.UNSURE) unsure = true else onDone(answer)
        }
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
                // Turning it on again on a phone that kept things deletes them: confirmed first, as the switch does.
                if (answer != ProfileAnswer.NO && Profile.value(context) == ProfileValue.OFF) confirming = true else store(answer)
            },
            modifier = Modifier.testTag("profile-question-continue"),
        ) { Text(stringResource(R.string.profile_question_continue)) }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.profile_on_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.profile_on_body))
                    if (advanced) Text(stringResource(R.string.profile_on_body_advanced))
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
        Text(stringResource(R.string.profile_limit_aim), style = MaterialTheme.typography.bodyMedium)
        if (advanced) Text(stringResource(R.string.profile_limit_tool), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_limit_uninstall), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(if (advanced) R.string.profile_limit_private_space_advanced else R.string.profile_limit_private_space_basic),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
