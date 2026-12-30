package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.ask.MakerLetter
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/** The app that is asked about: its name, the [services] it was seen to contact, where Datapavan [looked], and its package. */
internal data class AskedApp(
    val label: String,
    val services: List<String>,
    val looked: MakerLetter.Looked,
    val packageName: String,
    /** All that Android counts as this one app: what is read here is theirs together. */
    val together: List<String> = listOf(packageName),
)

/**
 * Where Datapavan looked: one sentence for each thing that is so, and none that is not (ADR 0068, decision 1). The first counts the days that the log keeps.
 */
internal fun lookedLines(looked: MakerLetter.Looked): List<Int> = listOfNotNull(
    R.plurals.ask_looked_log.takeIf { looked.logDays > 0 },
    R.string.ask_looked_closed.takeIf { looked.closed > 0 },
    R.string.ask_looked_memory.takeIf { looked.memory },
    R.string.ask_looked_no_log.takeIf { looked.logDays == 0 },
    R.string.ask_looked_nowhere.takeIf { looked.logDays == 0 && !looked.memory },
    R.string.ask_looked_untold.takeIf { looked.untold },
)

/** Whether Datapavan had anything to look at: a day of the log that opened, or what it has in memory. */
internal fun looksAnywhere(looked: MakerLetter.Looked): Boolean = looked.logDays > looked.closed || looked.memory

/** The three pages: what it costs, the letter, and what to do with the answer. */
internal enum class AskMakerPage { BEFORE, LETTER, ANSWER }

/** What stands before the letter, in this order, and no way to the letter goes round it (ADR 0068, decision 3). */
internal val ASK_BEFORE = listOf(R.string.ask_before_mailbox, R.string.ask_before_known, R.string.ask_before_law, R.string.ask_before_answers)

/** "What came back?": each case with its words. The last names a place for letters to the trackers themselves, and what such a letter costs. */
internal val ASK_ANSWERS = listOf(
    R.string.ask_answer_none to R.string.ask_answer_none_body,
    R.string.ask_answer_cannot to R.string.ask_answer_cannot_body,
    R.string.ask_answer_card to R.string.ask_answer_card_body,
    R.string.ask_answer_came to R.string.ask_answer_came_body,
    R.string.ask_answer_trackers to R.string.ask_answer_trackers_body,
)

/** Where the authorities are listed, and where letters to trackers are: as text and no link, so that nothing opens by itself. */
internal const val AUTHORITIES = "edpb.europa.eu/about-edpb/about-edpb/members_en"
internal const val OTHER_LETTERS = "datarequests.org"

/** "Ask the maker what was sent" (ADR 0068). [app] is null while the days are read, and where that [failed]; [letter] where there is nothing to name, or no text to fill in. */
@Composable
internal fun AskMakerScreen(
    page: AskMakerPage,
    app: AskedApp?,
    failed: Boolean,
    letter: MakerLetter.Letter?,
    /** What to say after a tap: that it was copied, or that no app took it. */
    said: Int?,
    onBack: () -> Unit,
    onPage: (AskMakerPage) -> Unit,
    onSubject: (String) -> Unit,
    onBody: (String) -> Unit,
    onMail: () -> Unit,
    onCopy: () -> Unit,
    onStore: () -> Unit,
) = key(page) {
    // Each page begins at its top: the way to the next one stands at the foot of the one before.
    HoldingPage {
        TextButton(onClick = onBack, modifier = Modifier.testTag("ask-back")) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.say_wrong_back)) }
        when (page) {
            AskMakerPage.BEFORE -> Before(app, failed, letter != null, onPage)
            AskMakerPage.LETTER -> if (letter != null) TheLetter(letter, said, onSubject, onBody, onMail, onCopy, onStore, onPage)
            AskMakerPage.ANSWER -> Answers()
        }
    }
}

@Composable
private fun Title(words: Int) = Text(
    stringResource(words), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() },
)

@Composable
private fun Heading(words: Int) = Text(stringResource(words), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

@Suppress("UnusedReceiverParameter")
@Composable
private fun ColumnScope.Before(app: AskedApp?, failed: Boolean, ready: Boolean, onPage: (AskMakerPage) -> Unit) {
    val body = MaterialTheme.typography.bodyLarge
    Title(R.string.ask_title)
    Text(stringResource(R.string.ask_what), style = body)
    if (app == null) {
        Text(stringResource(if (failed) R.string.ask_failed else R.string.ask_reading), style = body, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    } else if (app.services.isEmpty()) {
        // Where there was nothing to look at, that is said in the place of what was not seen.
        if (looksAnywhere(app.looked)) Text(stringResource(R.string.ask_none, isolate(app.label)), style = body, modifier = Modifier.testTag("ask-none"))
        Looked(app.looked)
        Text(stringResource(R.string.ask_none_limits), style = body)
    } else {
        Text(stringResource(R.string.ask_seen, isolate(app.label)), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        TextAsIs(app.services.joinToString("\n"), style = body, modifier = Modifier.testTag("ask-services"))
        if (app.together.size > 1) Text(stringResource(R.string.now_app_together, app.together.joinToString(", ") { isolateLtr(it) }), style = body)
        Looked(app.looked)
        Text(stringResource(R.string.ask_counted), style = body)
        Heading(R.string.ask_before)
        for (line in ASK_BEFORE) Text(stringResource(line), style = body)
        if (ready) Button(onClick = { onPage(AskMakerPage.LETTER) }, modifier = Modifier.testTag("ask-letter")) { Text(stringResource(R.string.ask_show)) }
        else Text(stringResource(R.string.ask_no_text), color = MaterialTheme.colorScheme.error, style = body)
    }
    OutlinedButton(onClick = { onPage(AskMakerPage.ANSWER) }, modifier = Modifier.testTag("ask-answers")) { Text(stringResource(R.string.ask_answers)) }
}

@Composable
private fun Looked(looked: MakerLetter.Looked) {
    for (line in lookedLines(looked)) {
        Text(if (line == R.plurals.ask_looked_log) pluralStringResource(line, looked.logDays, looked.logDays) else stringResource(line), style = MaterialTheme.typography.bodyLarge)
    }
}

@Suppress("UnusedReceiverParameter")
@Composable
private fun ColumnScope.TheLetter(
    letter: MakerLetter.Letter, said: Int?, onSubject: (String) -> Unit, onBody: (String) -> Unit, onMail: () -> Unit, onCopy: () -> Unit, onStore: () -> Unit, onPage: (AskMakerPage) -> Unit,
) {
    val body = MaterialTheme.typography.bodyLarge
    Title(R.string.ask_letter_title)
    Text(stringResource(R.string.ask_letter_means), style = body)
    Text(stringResource(R.string.ask_letter_name), style = body)
    // English, whichever language Datapavan is in: from left to right, and read so by a screen reader.
    val english = MaterialTheme.typography.bodyMedium.merge(TextStyle(localeList = LocaleList("en"), textDirection = TextDirection.Ltr))
    OutlinedTextField(
        value = letter.subject,
        onValueChange = onSubject,
        textStyle = english,
        label = { Text(stringResource(R.string.ask_letter_subject)) },
        modifier = Modifier.fillMaxWidth().heldWhileTyped().testTag("ask-subject"),
    )
    OutlinedTextField(
        value = letter.body,
        onValueChange = onBody,
        textStyle = english,
        label = { Text(stringResource(R.string.ask_letter_field)) },
        modifier = Modifier.fillMaxWidth().heldWhileTyped().testTag("ask-body"),
    )
    Button(onClick = onMail, modifier = Modifier.testTag("ask-mail")) { Text(stringResource(R.string.ask_mail)) }
    OutlinedButton(onClick = onCopy, modifier = Modifier.testTag("ask-copy")) { Text(stringResource(R.string.ask_copy)) }
    said?.let { Text(stringResource(it), style = body, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("ask-said")) }
    Heading(R.string.ask_where)
    Text(stringResource(R.string.ask_where_body), style = body)
    // Before the button, which leaves this page: what the maker says there is no answer to what was seen, in either direction.
    Text(stringResource(R.string.ask_store_says), style = body)
    OutlinedButton(onClick = onStore, modifier = Modifier.testTag("ask-store")) { Text(stringResource(R.string.ask_store)) }
    OutlinedButton(onClick = { onPage(AskMakerPage.ANSWER) }, modifier = Modifier.testTag("ask-answers")) { Text(stringResource(R.string.ask_answers)) }
}

@Suppress("UnusedReceiverParameter")
@Composable
private fun ColumnScope.Answers() {
    Title(R.string.ask_answers)
    Text(stringResource(R.string.ask_answers_keeps), style = MaterialTheme.typography.bodyLarge)
    for ((title, words) in ASK_ANSWERS) {
        Heading(title)
        val address = when (words) {
            R.string.ask_answer_none_body -> AUTHORITIES
            R.string.ask_answer_trackers_body -> OTHER_LETTERS
            else -> null
        }
        Text(if (address == null) stringResource(words) else stringResource(words, isolateLtr(address)), style = MaterialTheme.typography.bodyLarge)
    }
}
