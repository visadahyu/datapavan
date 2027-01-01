package org.visadahyu.datapavan.ui

import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.safety.NeverLearned
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.verifier.Checked
import org.visadahyu.datapavan.verifier.CheckedFlow
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.CheckingFlow
import org.visadahyu.datapavan.verifier.Held
import org.visadahyu.datapavan.verifier.RememberedPhone
import org.visadahyu.datapavan.verifier.RememberedPhones
import org.visadahyu.datapavan.verifier.Told
import org.visadahyu.datapavan.verifier.Yes
import java.time.LocalDate
import org.visadahyu.datapavan.shared.R as SharedR

/*
 * The pages of the memory of the check from a second phone (ADR 0071, unit 3b), over the two flows: on the phone that is checked what it is asked when it is known, and who can recognise it;
 * on the one that checks the phones that it remembers, and the offer under a result. None of them remembers, names or forgets anything but by a tap on it.
 */

/** What a phone that is remembered is called: as the user named it, or by its number. */
@Composable
internal fun phoneName(name: String?, number: Int): String = if (name == null) stringResource(R.string.second_phone_number, number) else isolate(name)

/** Digits to be compared with another phone's, in their sentence: seen as they are, and spelled by a screen reader, for which they would be a number. */
@Composable
internal fun DigitsLine(item: SecondItem.Digits) {
    val spoken = stringResource(item.words, spokenDigits(item.digits))
    Text(stringResource(item.words, isolateLtr(item.digits)), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { contentDescription = spoken })
}

/** A question before something is forgotten: [onYes] alone does it. In a window of its own, which is protected as the page beneath it is. */
@Composable
private fun ForgetDialog(@StringRes title: Int, @StringRes body: Int, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    modifier = Modifier.semantics { testTagsAsResourceId = true },
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(body)) },
    confirmButton = { TextButton(onClick = onYes, modifier = Modifier.testTag("second-forget-yes")) { Text(stringResource(R.string.second_forget)) } },
    dismissButton = { TextButton(onClick = onNo, modifier = Modifier.testTag("second-forget-no")) { Text(stringResource(SharedR.string.profile_cancel)) } },
)

/** The entries of one of the two lists, and nothing else: a screen reader says that it is a list, of how many, and where in it each one stands, by the modifier that [entry] gets. */
@Composable
private fun <T> Entries(all: List<T>, entry: @Composable (T, Modifier) -> Unit) = Column(
    Modifier.fillMaxWidth().semantics { collectionInfo = CollectionInfo(rowCount = all.size, columnCount = 1) }, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    all.forEachIndexed { at, one -> entry(one, Modifier.semantics { collectionItemInfo = CollectionItemInfo(rowIndex = at, rowSpan = 1, columnIndex = 0, columnSpan = 1) }) }
}

@Composable
private fun Entry(words: String, tag: String, enabled: Boolean, place: Modifier, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = place.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { ButtonWords(words) }

/** What takes the whole list away, beneath it and apart from it: by its place, its look and its words nobody takes it for one more entry. */
@Composable
private fun ForgetAll(enabled: Boolean, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    HorizontalDivider()
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("second-forget-all")) { ButtonWords(stringResource(R.string.second_forget_all)) }
}

/** A phone that can recognise this one asks again. Nothing was answered yet, and what each button does stands above both. */
@Composable
internal fun KnownPage(now: Checked, flow: CheckedFlow<ParcelFileDescriptor>, insets: PaddingValues, onBack: () -> Unit, onLeave: () -> Unit) {
    val known = now.known ?: return
    StepPage(R.string.second_known_title, "second-known", insets, onBack) {
        words(SecondPhoneWords.known(known, LocalDate.now()))
        item {
            Buttons {
                Main(R.string.second_go_on, "second-as-known", onClick = flow::asKnown)
                Other(R.string.second_as_new, "second-as-new", onClick = flow::asNew)
                Other(R.string.second_stop, "second-stop", onClick = onLeave)
            }
        }
    }
}

/** The two ways of a new phone: for now only, or over the page that says what it is to be recognised by a new key. Also where the key that there was does not work. */
@Composable
internal fun AsNewPage(now: Checked, flow: CheckedFlow<ParcelFileDescriptor>, insets: PaddingValues, onBack: () -> Unit, onLeave: () -> Unit) {
    val isEnded = now.step == Checked.Step.NOT_AS_KNOWN
    StepPage(if (isEnded) R.string.second_not_known_title else R.string.second_as_new, if (isEnded) "second-not-as-known" else "second-new", insets, onBack) {
        item { Words(SecondPhoneWords.asNew(isEnded)) }
        item {
            Buttons {
                if (isEnded) Main(R.string.second_try_again, "second-try-again", onClick = flow::asKnown)
                if (isEnded) Other(R.string.second_for_now, "second-for-now", onClick = flow::forNow) else Main(R.string.second_for_now, "second-for-now", onClick = flow::forNow)
                Other(R.string.second_choice_open, "second-choose", onClick = flow::choose)
                Other(R.string.second_stop, "second-stop", onClick = onLeave)
            }
        }
    }
}

/**
 * In the place of the choice under "Keep nothing on this phone": that there is none, and the way on. Why stands behind a tap of its own, and not before, for no screen reader either: whoever
 * asked to be let may be looking on (ADR 0071, decision 8).
 */
@Composable
internal fun NoChoicePage(flow: CheckedFlow<ParcelFileDescriptor>, insets: PaddingValues, onBack: () -> Unit) {
    var asks by remember { mutableStateOf(false) }
    StepPage(R.string.second_choice_open, "second-no-choice", insets, onBack) {
        item { Words(SecondPhoneWords.noChoice()) }
        item {
            Buttons {
                Main(R.string.second_for_now, "second-for-now", onClick = flow::forNow)
                if (!asks) Other(R.string.second_why, "second-why") { asks = true }
            }
        }
        item { Said(listOfNotNull(R.string.second_here_setting.takeIf { asks }), "second-why-said") }
    }
}

/** The phones that can recognise this one: the last digits of each pair, which the other phone shows too, and no name or date (ADR 0071, decision 5). */
@Composable
internal fun RecognisersPage(now: Checked, flow: CheckedFlow<ParcelFileDescriptor>, insets: PaddingValues, onBack: () -> Unit) {
    var one by remember { mutableStateOf<String?>(null) }
    var all by remember { mutableStateOf(false) }
    val idle = now.work == null
    val pairs = now.pairs
    StepPage(R.string.second_list_title, "second-list", insets, onBack) {
        words(SecondPhoneWords.recognisers())
        if (!idle) item { Busy(R.string.second_memory_busy) }
        item { Said(listOfNotNull(R.string.second_not_done.takeIf { now.notDone }, R.string.second_list_unread.takeIf { idle && pairs == null }), "second-said") }
        if (idle && pairs == null) item { Buttons { Main(R.string.second_try_again, "second-try-again", onClick = flow::toList) } }
        if (pairs != null && pairs.isEmpty() && idle) item { Words(SecondItem.Line(R.string.second_list_none)) }
        if (!pairs.isNullOrEmpty()) {
            item {
                Entries(pairs) { pair, place ->
                    // The tag too, which every accessibility service can read.
                    val digits = SecondPhoneWords.ending(pair, pairs)
                    val spoken = stringResource(R.string.second_forget_one, spokenDigits(digits))
                    Entry(stringResource(R.string.second_forget_one, isolateLtr(digits)), "second-forget-$digits", idle, place.semantics { contentDescription = spoken }) { one = pair }
                }
            }
            item { ForgetAll(idle) { all = true } }
        }
    }
    one?.let { pair -> ForgetDialog(R.string.second_forget_one_title, R.string.second_forget_here, { one = null; flow.forget(pair) }) { one = null } }
    if (all) ForgetDialog(R.string.second_forget_all_title, R.string.second_forget_here, { all = false; flow.forgetAll() }) { all = false }
}

/** The phones that this one remembers: a later check begins at the page of one. */
@Composable
internal fun PhonesPage(now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, insets: PaddingValues) {
    var all by remember { mutableStateOf(false) }
    val isShort by Profile.state.collectAsState()
    val idle = now.work == null
    val held = now.held
    StepPage(R.string.second_phones, "second-phones", insets, { flow.back() }) {
        if (isShort) item { Words(SecondItem.Line(R.string.second_phones_short)) }
        if (!idle) item { Busy(R.string.second_memory_busy) }
        item { Said(listOfNotNull(R.string.second_not_done.takeIf { now.became == Checking.Became.NOT_DONE }, held?.takeIf { idle }?.let(SecondPhoneWords::unread)), "second-said") }
        if (held is Held.Phones && held.phones.isEmpty() && idle) item { Words(SecondItem.Line(R.string.second_phones_none)) }
        if (held is Held.Phones && held.phones.isNotEmpty()) {
            item { Entries(held.phones) { phone, place -> Entry(phoneName(phone.name, phone.number), "second-phone-${phone.number}", idle, place) { flow.open(phone) } } }
            item { ForgetAll(idle) { all = true } }
        }
        if (held != null && held !is Held.Phones) item {
            Buttons {
                Main(R.string.second_try_again, "second-try-again", enabled = idle, onClick = flow::toPhones)
                Other(R.string.second_forget_all, "second-forget-all", enabled = idle) { all = true }
            }
        }
    }
    if (all) ForgetDialog(R.string.second_forget_all_title, R.string.second_forget_there, { all = false; flow.forgetAll() }) { all = false }
}

/** One phone that is remembered: its days, what is kept of it, its name, and the two things that can be done with it. */
@Composable
internal fun PhonePage(phone: RememberedPhone, now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, name: MutableState<String>, insets: PaddingValues) {
    var asks by remember { mutableStateOf(false) }
    val idle = now.work == null
    StepPage(R.string.second_phone_title, "second-phone", insets, { flow.back() }) {
        item { Words(SecondItem.Phone(phone)) }
        item {
            Buttons {
                Main(R.string.second_again, "second-again", enabled = idle, onClick = flow::checkAgain)
            }
        }
        words(SecondPhoneWords.phone(phone, (now.held as? Held.Phones)?.phones.orEmpty(), LocalDate.now()))
        item { NameField(name, idle) }
        if (!idle) item { Busy(if (now.work == Checking.Work.ASKING) R.string.second_asking else R.string.second_memory_busy) }
        item { Said(listOfNotNull(now.became?.let { if (it == Checking.Became.NAMED) R.string.second_name_saved else R.string.second_not_done }), "second-said") }
        item {
            Buttons {
                Other(R.string.second_name_save, "second-name-save", enabled = idle) { flow.rename(name.value) }
                Other(R.string.second_forget_phone, "second-forget", enabled = idle) { asks = true }
            }
        }
    }
    if (asks) ForgetDialog(R.string.second_forget_one_title, R.string.second_forget_there, { asks = false; flow.forget() }) { asks = false }
}

/**
 * A name, of one line and no longer than is kept. It is in this app's memory alone until it is saved, also across a rotation; and the keyboard is asked to learn nothing of it and to put
 * nothing in its place, whatever the setting says: in its suggestions it would outlive "Forget".
 */
@Composable
private fun NameField(name: MutableState<String>, enabled: Boolean) = NeverLearned {
    OutlinedTextField(
        value = name.value, onValueChange = { name.value = it.take(RememberedPhones.LONGEST_NAME) }, enabled = enabled, singleLine = true,
        label = { Text(stringResource(R.string.second_name)) }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), modifier = Modifier.fillMaxWidth().testTag("second-name"),
    )
}

/** Why there are no digits: what is remembered cannot be read now, or never again. */
@Composable
internal fun ClosedPage(now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, insets: PaddingValues, onLeave: () -> Unit) {
    var all by remember { mutableStateOf(false) }
    val idle = now.work == null
    StepPage(R.string.second_closed_title, "second-closed", insets, { flow.back() }) {
        item { Words(SecondItem.Line((now.held ?: Held.Closed).let(SecondPhoneWords::unread) ?: R.string.second_closed)) }
        if (!idle) item { Busy(R.string.second_asking) }
        item {
            Buttons {
                Main(R.string.second_try_again, "second-try-again", enabled = idle, onClick = flow::newQuestion)
                if (now.held == Held.Lost) Other(R.string.second_forget_all, "second-forget-all", enabled = idle) { all = true }
                Other(R.string.second_stop, "second-stop", onClick = onLeave)
            }
        }
    }
    if (all) ForgetDialog(R.string.second_forget_all_title, R.string.second_forget_there, { all = false; flow.forgetAll() }) { all = false }
}

/** Under a result: the offer to remember its phone, with a name that can stay empty, and what became of it. */
internal fun LazyListScope.rememberPart(told: Told, now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, name: MutableState<String>) {
    val isDone = now.remembering == RememberedPhones.Remembering.DONE
    if (!isDone) item {
        val isShort by Profile.state.collectAsState()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for (words in SecondPhoneWords.offer(told, isShort)) Words(words) }
    }
    // A phone that is remembered already keeps its name, unless another is typed here.
    if (!isDone && SecondPhoneWords.isOffered(told)) item { NameField(name, now.work == null) }
    now.remembering?.let { became ->
        item {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(SecondPhoneWords.remembering(became)), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("second-remembering"))
                now.phone?.takeIf { isDone }?.let { Words(SecondItem.Phone(it)) }
            }
        }
    }
    if (now.work == Checking.Work.MEMORY) item { Busy(R.string.second_memory_busy) }
    if (!isDone && SecondPhoneWords.isOffered(told)) item {
        Buttons {
            // The one place from which another phone is remembered.
            Other(if (told is Told.First) R.string.second_remember else R.string.second_remember_now, "second-remember", enabled = now.work == null) { flow.remember(Yes.given(), name.value) }
        }
    }
}
