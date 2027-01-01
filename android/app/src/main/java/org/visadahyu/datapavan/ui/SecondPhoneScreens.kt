package org.visadahyu.datapavan.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.SayWrongLine
import org.visadahyu.datapavan.verifier.AnswerCodes
import org.visadahyu.datapavan.verifier.CameraRight
import org.visadahyu.datapavan.verifier.Checked
import org.visadahyu.datapavan.verifier.CheckedFlow
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.CheckingFlow
import org.visadahyu.datapavan.verifier.DrawnCodes
import org.visadahyu.datapavan.verifier.PictureRead
import org.visadahyu.datapavan.verifier.Question
import org.visadahyu.datapavan.verifier.QuestionReading
import org.visadahyu.datapavan.verifier.ScanCamera
import org.visadahyu.datapavan.verifier.Told
import org.visadahyu.datapavan.verifier.Yes
import org.visadahyu.datapavan.verifier.checkingOnThisPhone
import org.visadahyu.datapavan.verifier.recognisersOnThisPhone
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Which of the two phones this one is in a check from a second phone (ADR 0071): Basic is either, Advanced is only ever checked. */
internal enum class SecondRole { CHECKING, CHECKED }

/** The two ways in, on the phone's page in Basic, under the hardware check. */
@Composable
internal fun SecondPhoneEntry(onOpen: (SecondRole) -> Unit) {
    Column(Modifier.testTag("second-entry")) {
        Text(stringResource(R.string.second_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
        TextButton(onClick = { onOpen(SecondRole.CHECKING) }, modifier = Modifier.testTag("second-check-other")) { Text(stringResource(R.string.second_check_other)) }
        TextButton(onClick = { onOpen(SecondRole.CHECKED) }, modifier = Modifier.testTag("second-be-checked")) { Text(stringResource(R.string.second_be_checked)) }
    }
}

/**
 * The check from a second phone, on this side of it, until [onLeave]. A result has the line that leads to [onWrong], as each page that shows what Datapavan found. That page takes this
 * one's place, and the check waits beneath it: [isCovered] says, as this page goes, whether it went for that.
 */
@Composable
internal fun SecondPhonePage(role: SecondRole, insets: PaddingValues, onLeave: () -> Unit, onWrong: () -> Unit, isCovered: () -> Boolean) {
    // Advanced never checks, whatever the state says that Android kept.
    if (role == SecondRole.CHECKING && !BuildConfig.ADVANCED) CheckingPage(insets, onLeave, onWrong, isCovered) else CheckedPage(insets, onLeave)
}

/** What holds the check that is open across its screen's being drawn anew. */
@Composable
internal fun secondPhoneModel(): SecondPhoneModel {
    val activity = LocalActivity.current as ComponentActivity
    return remember(activity) { ViewModelProvider(activity)[SecondPhoneModel::class.java] }
}

/** A thread for what blocks on one page, which ends when it is idle. */
private fun pageWorker() = ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "second-phone-page").apply { isDaemon = true } }

/** Whether nothing on the screen is to move by itself: the user has turned animations off, or a screen reader has the touches. */
private fun standsStill(context: Context): Boolean =
    !ValueAnimator.areAnimatorsEnabled() || context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled

/**
 * The phone that is checked. Its answer is in this app's memory alone, where a rotation leaves it ([SecondPhoneModel]): the other phone is reading it just
 * then, and many people turn a phone to show a code. It ends as the page is left, and where Android ends the screen; the page then says so ([CheckedFlow.saved]).
 */
@Composable
private fun CheckedPage(insets: PaddingValues, onLeave: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val model = secondPhoneModel()
    val flow = rememberSaveable(
        saver = Saver<CheckedFlow<ParcelFileDescriptor>, String>({ it.saved() }, { saved -> model.checked ?: model.begin(checkedFlow(context, model, saved)) }),
    ) { model.begin(checkedFlow(context, model, null)) }
    WhenLeftForGood(flow) { if (model.checked === flow) model.end() }
    val now by flow.state.collectAsState()
    val onBack = { if (!flow.back()) onLeave() }
    BackHandler(onBack = onBack)
    // Read behind the taps alone that lead to a new key, and by no page before: two people look at the one with the digits (ADR 0071, decision 8).
    val keepsNothing by Profile.state.collectAsState()
    if (keepsNothing && now.step in NEW_KEYS) {
        NoChoicePage(flow, insets, onBack)
        return
    }
    when (now.step) {
        Checked.Step.BEFORE -> StepPage(R.string.second_be_checked, "second-before", insets, onLeave) {
            words(SecondPhoneWords.beforeAnswering())
            item { Buttons { Main(R.string.second_go_on, "second-go-on", onClick = flow::goOn); Other(R.string.second_stop, "second-stop", onClick = onLeave) } }
            item { Buttons { Other(R.string.second_list_title, "second-to-list", onClick = flow::toList) } }
        }
        Checked.Step.LIST -> RecognisersPage(now, flow, insets, onBack)
        Checked.Step.KNOWN -> KnownPage(now, flow, insets, onBack, onLeave)
        Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN -> AsNewPage(now, flow, insets, onBack, onLeave)
        Checked.Step.CHOICE -> StepPage(R.string.second_choice_open, "second-choice", insets, onBack) {
            words(SecondPhoneWords.choice(renews = now.kept == Checked.Kept.AS_BEFORE))
            item {
                Buttons {
                    // The one place from which another phone is let recognise this one.
                    Main(R.string.second_choice_yes, "second-recognise") { flow.recognise(Yes.given()) }
                    Other(R.string.second_for_now, "second-for-now", onClick = flow::forNow)
                }
            }
        }
        Checked.Step.DIGITS -> DigitsPage(now, flow, model.typed, insets, onLeave)
        Checked.Step.MAKING -> StepPage(R.string.second_showing_title, "second-making", insets, onLeave) { item { Busy(R.string.second_making) } }
        Checked.Step.CODES -> CodesPage(now, flow, insets, onLeave)
        Checked.Step.NO_ANSWER -> StepPage(R.string.second_no_answer_title, "second-no-answer", insets, onLeave) {
            SecondPhoneWords.noAnswer(now)?.let { why -> item { Words(SecondItem.Line(why)) } }
            item { Buttons { Main(R.string.second_try_again, "second-try-again", onClick = flow::again); Other(R.string.second_stop, "second-stop", onClick = onLeave) } }
        }
        Checked.Step.AFTER -> StepPage(R.string.second_title, "second-after", insets, onLeave) {
            item { Words(SecondPhoneWords.after(now.kept)) }
            item { Buttons { Main(R.string.second_done, "second-leave", onClick = onLeave) } }
        }
    }
}

/** The pages from which a new key would be made, and that say what becomes of one: under "Keep nothing on this phone" none is, and what they say would be untrue. */
private val NEW_KEYS = setOf(Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN, Checked.Step.CHOICE)

private fun checkedFlow(context: Context, model: SecondPhoneModel, saved: String?) = CheckedFlow<ParcelFileDescriptor>(
    { QuestionReading.read(context, it) }, { recognisersOnThisPhone(context) }, pageWorker(), { model.typed.value = it }, { standsStill(context) }, saved,
)

/** The digits, typed or photographed. What is [typed] outlives a rotation as the answer does, and nothing else. */
@Composable
private fun DigitsPage(now: Checked, flow: CheckedFlow<ParcelFileDescriptor>, typed: MutableState<String>, insets: PaddingValues, onLeave: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var text by typed
    var noCamera by remember { mutableStateOf(false) }
    val digits = Question.typed(text)
    // In Basic only where a check of another phone was given the camera: this page never asks for it (ADR 0071, decision 2).
    var photographs by remember(cameraIsHeld()) { mutableStateOf(CameraRight.opensCameraApp(context)) }
    val camera = rememberCodeCamera(flow::picture, onNone = { noCamera = true }, onRefused = { photographs = false })
    val idle = now.work == null
    val answer = { if (digits is Question.Typed.Whole) flow.answer(digits.question) }
    val keyboard = LocalSoftwareKeyboardController.current
    // What is wrong is said under the field, which the keyboard hides where the text is large: brought above it once its lines are laid out.
    val field = remember { BringIntoViewRequester() }
    LaunchedEffect(digits == Question.Typed.Wrong) {
        if (digits == Question.Typed.Wrong) { withFrameNanos { }; field.bringIntoView() }
    }
    StepPage(R.string.second_type_title, "second-digits-page", insets, onLeave) {
        if (now.ended) item { Said(listOf(R.string.second_ended), "second-ended") }
        item {
            val other = stringResource(R.string.second_check_other)
            Text(
                if (photographs) stringResource(R.string.second_type_help, other, stringResource(R.string.second_photo)) else stringResource(R.string.second_type_help_only, other),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        item {
            OutlinedTextField(
                value = text,
                // Digits alone, of whichever script the keyboard writes; room for a few too many, so that a digit left out can be put in before the wrong one goes.
                onValueChange = {
                    text = it.filter(Char::isDigit).take(Question.DIGITS + SPARE)
                    // Nothing is left to type, and the button stands beneath the keyboard.
                    if (Question.typed(text) is Question.Typed.Whole) keyboard?.hide()
                },
                enabled = idle,
                textStyle = digitsStyle(MaterialTheme.typography.titleLarge),
                label = { Text(stringResource(R.string.second_type_title)) },
                supportingText = {
                    val wrong = digits == Question.Typed.Wrong
                    Text(
                        if (wrong) stringResource(R.string.second_digits_wrong) else stringResource(R.string.second_digits, (digits as? Question.Typed.Short)?.digits ?: Question.DIGITS),
                        modifier = (if (wrong) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier).testTag("second-digits-said"),
                    )
                },
                isError = digits == Question.Typed.Wrong,
                visualTransformation = GroupedDigits,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { answer() }),
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(field).testTag("second-digits"),
            )
        }
        if (!idle) item { Busy(if (now.work == Checked.Work.READING) R.string.second_reading else R.string.second_looking) }
        item { Said(listOfNotNull(R.string.second_no_camera.takeIf { noCamera }, R.string.second_photo_read.takeIf { now.found }, now.said?.let(SecondPhoneWords::questionPicture)), "second-said") }
        item {
            Buttons {
                Main(R.string.second_go_on, "second-answer", enabled = digits is Question.Typed.Whole && idle, onClick = answer)
                if (photographs) Other(R.string.second_photo, "second-photo", enabled = idle, onClick = camera)
                Other(R.string.second_stop, "second-stop", onClick = onLeave)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // The same under "Keep nothing on this phone", whose page stands behind the button.
                for (words in SecondPhoneWords.underTheDigits()) Words(words)
                Buttons {
                    Other(R.string.second_choice_open, "second-choose", enabled = digits is Question.Typed.Whole && idle) { if (digits is Question.Typed.Whole) flow.choose(digits.question) }
                }
            }
        }
    }
}

/** How many digits too many the field takes. */
private const val SPARE = 4

/** The answer's codes. The code stands first, so that it is whole on the screen when the page opens, and on a phone that lies on its side it stands at the top. */
@Composable
private fun CodesPage(now: Checked, flow: CheckedFlow<ParcelFileDescriptor>, insets: PaddingValues, onLeave: () -> Unit) {
    val codes = now.codes ?: return
    val owner = LocalLifecycleOwner.current
    val several = codes.count > 1
    LaunchedEffect(codes.held, several) {
        if (!codes.held && several) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(CHANGE_MS)
                    flow.codes { later() }
                }
            }
        }
    }
    val larger = codes.size == DrawnCodes.Size.LARGE
    // Many turn a phone to show a code, and there the title above it would push its end off the screen.
    val list = rememberLazyListState()
    val window = LocalWindowInfo.current.containerDpSize
    LaunchedEffect(window) { list.scrollToItem(if (window.width > window.height) CODE_ITEM else 0) }
    StepPage(R.string.second_showing_title, "second-codes", insets, onLeave, list) {
        item {
            val name = stringResource(R.string.second_code_of, codes.at + 1, codes.count)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CodePicture(codes.code, name, "second-code", told = codes.held)
                // Said of the picture already.
                Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
            }
        }
        if (several) item {
            // Each keeps its place; the filled one is the next to be tapped.
            Buttons {
                if (codes.held) {
                    Other(R.string.second_resume, "second-hold") { flow.codes { hold(false) } }
                    Main(R.string.second_next, "second-next") { flow.codes { next() } }
                } else {
                    Main(R.string.second_pause, "second-hold") { flow.codes { hold(true) } }
                    Other(R.string.second_next, "second-next") { flow.codes { next() } }
                }
            }
        }
        item {
            Text(
                when {
                    !several -> stringResource(R.string.second_showing_one)
                    codes.held -> stringResource(R.string.second_showing_held, stringResource(R.string.second_next))
                    else -> stringResource(R.string.second_showing)
                },
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        SecondPhoneWords.showing(now.kept)?.let { item { Words(it) } }
        if (codes.hasLarger) item {
            Column {
                if (!larger) Text(stringResource(R.string.second_larger_help), style = MaterialTheme.typography.bodyMedium)
                Buttons {
                    Other(if (larger) R.string.second_smaller else R.string.second_larger, "second-size") {
                        flow.codes { resized(if (larger) DrawnCodes.Size.MEDIUM else DrawnCodes.Size.LARGE) }
                    }
                }
            }
        }

        item {
            Column {
                Text(stringResource(R.string.second_done_help), style = MaterialTheme.typography.bodyMedium)
                Buttons { Main(R.string.second_done, "second-done", onClick = flow::done) }
            }
        }
    }
}

/** The code's place in its page: after the title. */
private const val CODE_ITEM = 1

/** Twice a second (ADR 0071, decision 3). */
private const val CHANGE_MS = 500L

/**
 * Holds either page across its screen's being drawn anew: that of the phone that checks with the reader's process and a picture that is being read, that of
 * the checked phone with its answer and the digits as [typed]. Where Android ends the whole app, or this screen of it, a page comes back from the state that
 * it saved ([CheckingFlow.saved], [CheckedFlow.saved]), which holds no answer.
 */
internal class SecondPhoneModel : ViewModel() {
    var checking: CheckingFlow<ParcelFileDescriptor>? = null
        private set

    fun begin(flow: CheckingFlow<ParcelFileDescriptor>): CheckingFlow<ParcelFileDescriptor> {
        end()
        checking = flow
        return flow
    }

    /**
     * The page of [flow] is gone for good, and the check with it. But not where the page on Datapavan's mistakes stands over it ([isCovered]): there it waits here as across a rotation,
     * since of a result that was held against what is remembered Android keeps nothing that it could come back from. Whoever takes the way back from that page away calls [end].
     */
    fun left(flow: CheckingFlow<ParcelFileDescriptor>, isCovered: Boolean) {
        if (checking === flow && !isCovered) end()
    }

    var checked: CheckedFlow<ParcelFileDescriptor>? = null
        private set

    val typed = mutableStateOf("")

    /** The name that is typed for a phone that is remembered, or is to be, and whose it is. */
    private val name = mutableStateOf("")
    private var named: Any? = null

    /** The field for the name of [whom], which begins with [start]: a rotation leaves what is typed in it, and another phone's page does not. */
    fun nameOf(whom: Any, start: String): MutableState<String> {
        if (named != whom) {
            named = whom
            name.value = start
        }
        return name
    }

    /** Whether the camera has nothing left to do for the check that is open on this phone as [second], or none is. A phone that is checked may be behind its camera app. */
    fun isOver(second: SecondRole?): Boolean = when (second) {
        null -> true
        SecondRole.CHECKING -> checking?.isOver != false
        SecondRole.CHECKED -> false
    }

    fun begin(flow: CheckedFlow<ParcelFileDescriptor>): CheckedFlow<ParcelFileDescriptor> {
        end()
        checked = flow
        return flow
    }

    fun end() {
        checking?.end()
        checking = null
        checked?.end()
        checked = null
        typed.value = ""
        name.value = ""
        named = null
    }

    public override fun onCleared() = end()
}

/** The phone that checks, in Basic alone. */
@Composable
private fun CheckingPage(insets: PaddingValues, onLeave: () -> Unit, onWrong: () -> Unit, isCovered: () -> Boolean) {
    val context = LocalContext.current.applicationContext
    val model = secondPhoneModel()
    val flow = rememberSaveable(
        saver = Saver<CheckingFlow<ParcelFileDescriptor>, ArrayList<Any?>>(
            { it.saved() },
            { saved -> model.checking ?: model.begin(checkingOnThisPhone(context, pageWorker())).apply { restore(saved) } },
        ),
    ) { model.begin(checkingOnThisPhone(context, pageWorker())) }
    WhenLeftForGood(flow) { model.left(flow, isCovered()) }
    val now by flow.state.collectAsState()
    BackHandler {
        when (now.step) {
            Checking.Step.SCAN -> flow.endScan()
            Checking.Step.READ -> flow.toQuestion()
            else -> if (!flow.back()) onLeave()
        }
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(flow) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                flow.look()
                delay(LOOK_MS)
            }
        }
    }
    when (now.step) {
        Checking.Step.START -> StepPage(R.string.second_check_other, "second-start", insets, onLeave) {
            if (now.ended) item { Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("second-gone")) { Words(SecondPhoneWords.gone()) } }
            words(SecondPhoneWords.beforeAsking())
            if (now.work != null) item { Busy(R.string.second_asking) }
            item {
                Buttons {
                    Main(R.string.second_go_on, "second-go-on", enabled = now.work == null, onClick = flow::newQuestion)
                    Other(R.string.second_phones, "second-to-phones", enabled = now.work == null, onClick = flow::toPhones)
                    Other(R.string.second_stop, "second-stop", onClick = onLeave)
                }
            }
        }
        Checking.Step.PHONES -> PhonesPage(now, flow, insets)
        Checking.Step.PHONE -> now.phone?.let { PhonePage(it, now, flow, remember(it.pair) { model.nameOf(it.pair, it.name.orEmpty()) }, insets) }
        Checking.Step.CLOSED -> ClosedPage(now, flow, insets, onLeave)
        Checking.Step.ASK -> now.question?.let { QuestionPage(it, now, flow, insets, onLeave) }
        // One page for both, so that the camera's and the picker's answers find who waits for them.
        Checking.Step.READ -> ReadPage(now, flow, insets)
        Checking.Step.SCAN -> ScanPage(now, flow, insets)
        Checking.Step.RESULT -> now.told?.let { ResultPage(it, now, flow, remember(it) { model.nameOf(it, it.nameBefore.orEmpty()) }, insets, onLeave, onWrong) }
    }
}

/** How often the page looks whether its digits still hold: often enough beside their half hour. */
private const val LOOK_MS = 10_000L

@Composable
private fun QuestionPage(question: Question, now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, insets: PaddingValues, onLeave: () -> Unit) {
    val code = remember(question) { DrawnCodes.of(question) }
    StepPage(R.string.second_ask_title, "second-ask", insets, onLeave) {
        now.phone?.let { phone ->
            item { Words(SecondItem.Phone(phone)) }
        }
        if (now.work != null) item { Busy(R.string.second_asking) }
        item {
            TextAsIs(
                inLines(question.digits),
                style = digitsStyle(MaterialTheme.typography.headlineMedium),
                modifier = Modifier.testTag("second-question").clearAndSetSemantics {
                    text = AnnotatedString(spokenDigits(question.digits))
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        item {
            Text(
                stringResource(R.string.second_ask, stringResource(R.string.second_be_checked), stringResource(R.string.section_device)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        item { CodePicture(code, stringResource(R.string.second_ask_code), "second-question-code") }
        item { Words(SecondItem.Line(R.string.second_ask_time)) }
        item { Words(SecondItem.Line(R.string.second_ask_none)) }
        item {
            Buttons {
                Main(R.string.second_read_title, "second-to-reading", enabled = now.work == null, onClick = flow::toReading)
                Other(R.string.second_new_code, "second-new-code", enabled = now.work == null, onClick = flow::newQuestion)
            }
        }
    }
}

@Composable
private fun ReadPage(now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, insets: PaddingValues) {
    val context = LocalContext.current.applicationContext
    val scans = remember { ScanCamera.of(context) != null }
    val held = cameraIsHeld()
    // Said after a no to Android's question, which only the button asks.
    var refused by remember { mutableStateOf(false) }
    val scan = rememberCameraQuestion(
        onYes = {
            refused = false
            flow.toScan()
        },
        onNo = { refused = true },
    )
    var noCamera by remember { mutableStateOf(false) }
    val camera = rememberCodeCamera({ flow.pictures(listOf(it)) }, onNone = { noCamera = true }, onRefused = { refused = true })
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberCodePicker(flow::pictures, onNone = { noPicker = true })
    val idle = now.work == null
    val said = listOfNotNull(R.string.second_no_camera.takeIf { noCamera }, R.string.second_no_picker.takeIf { noPicker }) + SecondPhoneWords.read(now.reads, now.lost)
    val isRefused = refused && !held
    // What is new stands above all else, and the buttons that bring it further down.
    val list = rememberLazyListState()
    LaunchedEffect(said, isRefused, now.off, now.have) { if (said.isNotEmpty() || isRefused || now.off != null || now.have > 0) list.scrollToItem(0) }
    StepPage(R.string.second_read_title, "second-read", insets, flow::toQuestion, list) {
        // One place that a screen reader hears change: why the camera went off, how many were read, and what the last picture came to.
        item {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                now.off?.let { off ->
                    Text(
                        stringResource(SecondPhoneWords.off(off), stringResource(R.string.second_larger), stringResource(R.string.second_read_pick)),
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("second-off"),
                    )
                }
                if (now.count > 0) {
                    Text(stringResource(R.string.second_read_count, now.have, now.count), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("second-count"))
                }
                Said(said, "second-said", live = false)
                if (isRefused) Text(
                    stringResource(R.string.second_scan_refused, stringResource(R.string.second_read_pick), stringResource(R.string.second_scan)),
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("second-refused"),
                )
            }
        }
        if (!idle) item { Busy(if (now.work == Checking.Work.CHECKING) R.string.second_checking else R.string.second_reading) }
        if (scans) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (words in SecondPhoneWords.beforeScanning(held, Build.VERSION.SDK_INT)) Words(words)
            }
        }
        if (scans || now.count > 0) item {
            Buttons {
                if (scans) Main(R.string.second_scan, "second-scan", enabled = idle, onClick = scan)
                if (now.count > 0) Other(R.string.second_read_restart, "second-restart", onClick = flow::restart)
            }
        }
        if (scans) item { Words(SecondItem.Heading(R.string.second_scan_or)) }
        item {
            Text(
                stringResource(R.string.second_read_how, stringResource(R.string.second_pause), stringResource(R.string.second_next)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        item {
            Buttons {
                if (held) Other(R.string.second_read_photo, "second-read-photo", enabled = idle, onClick = camera)
                if (scans) Other(R.string.second_read_pick, "second-read-pick", enabled = idle, onClick = picker)
                else Main(R.string.second_read_pick, "second-read-pick", enabled = idle, onClick = picker)
            }
        }
        item { Text(stringResource(R.string.second_read_gallery), style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * The live camera (ADR 0071, unit 2b). What to do stands above its picture, in words that a screen reader speaks as they change, as often as a person can follow
 * ([Checking.aim]). Not a list that is scrolled through: a part of one that is out of sight is taken away, and the camera with it.
 */
@Composable
private fun ScanPage(now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, insets: PaddingValues) {
    val context = LocalContext.current.applicationContext
    val camera = remember { ScanCamera.of(context) }
    // Where another window of this screen has the touches, this one is not in front, though Android does not pause it.
    val isFront = LocalWindowInfo.current.isWindowFocused
    // Told only where it lasts: for a moment it is so too as the page opens, after Android's question.
    var isAway by remember { mutableStateOf(false) }
    LaunchedEffect(isFront) {
        if (!isFront) delay(AWAY_MS)
        isAway = !isFront
    }
    Pane(stringResource(R.string.second_scan_title)) {
        Column(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).testTag("second-scanning").verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.second_scan_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            val aim = now.aim
            Text(
                when {
                    isAway -> stringResource(R.string.second_scan_off)
                    aim is PictureRead.Code && aim.read == AnswerCodes.Read.NEW -> stringResource(R.string.second_scan_count, aim.have, aim.count)
                    else -> stringResource(SecondPhoneWords.aim(aim))
                },
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("second-aim"),
            )
            if (camera == null) LaunchedEffect(flow) { flow.endScan(Checking.Off.NO_CAMERA) } else CameraPicture(camera, isFront, flow::frame) { flow.endScan(Checking.Off.NO_CAMERA) }
            // For the eye: a screen reader has just heard it.
            if (now.count > 0) Text(stringResource(R.string.second_read_count, now.have, now.count), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("second-count"))
            Buttons {
                Main(R.string.second_scan_end, "second-scan-end") { flow.endScan() }
                if (now.count > 0) Other(R.string.second_read_restart, "second-restart", onClick = flow::restart)
            }
        }
    }
}

/** How long the page may be without the touches before it says that the camera is off. */
private const val AWAY_MS = 1_000L

@Composable
private fun ResultPage(
    told: Told, now: Checking, flow: CheckingFlow<ParcelFileDescriptor>, name: MutableState<String>, insets: PaddingValues, onLeave: () -> Unit, onWrong: () -> Unit,
) {
    val items = remember(told) { SecondPhoneWords.result(told, LocalDate.now()) }
    StepPage(SecondPhoneWords.title(told), resultTag(told), insets, onLeave) {
        words(items)
        rememberPart(told, now, flow, name)
        item { Words(SecondItem.Line(R.string.second_result_stays)) }
        if (told is Told.NotMade && now.work != null) item { Busy(R.string.second_asking) }
        item {
            Buttons {
                if (told is Told.NotMade) Main(R.string.second_new_code, "second-new-code", enabled = now.work == null, onClick = flow::newQuestion)
                Other(R.string.second_done, "second-leave", onClick = onLeave)
            }
        }
        item { SayWrongLine(onWrong) }
    }
}

/** Each kind of result is a page of its own, so that none stands in the place of another. */
internal fun resultTag(told: Told): String = when (told) {
    is Told.First -> "second-result"
    is Told.NoChange -> "second-no-change"
    is Told.Changed -> "second-changed"
    is Told.NotRecognised -> "second-not-recognised"
    is Told.NotMade -> "second-not-made"
}

/** One step of either phone: a page of its own for a screen reader, which begins at its top. */
@Composable
internal fun StepPage(
    @StringRes title: Int, tag: String, insets: PaddingValues, onBack: () -> Unit, list: LazyListState? = null, content: LazyListScope.() -> Unit,
) = key(tag) {
    Pane(stringResource(title)) {
        LazyColumn(
            state = list ?: rememberLazyListState(),
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding().testTag(tag),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                TextButton(onClick = onBack, modifier = Modifier.testTag("second-back")) { Text(stringResource(R.string.back)) }
                Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            }
            content()
        }
    }
}

internal fun LazyListScope.words(all: List<SecondItem>) = items(all) { Words(it) }

@Composable
internal fun Words(item: SecondItem) {
    val body = MaterialTheme.typography.bodyLarge
    when (item) {
        is SecondItem.Heading -> Text(stringResource(item.words), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
        is SecondItem.Line -> Text(
            when {
                item.value != null -> stringResource(item.words, isolateLtr(item.value))
                item.names.isNotEmpty() -> stringResource(item.words, *item.names.map { stringResource(it) }.toTypedArray())
                else -> stringResource(item.words)
            },
            style = body,
            color = if (item.alarm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        is SecondItem.Digits -> DigitsLine(item)
        is SecondItem.Listed -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The mark of a list's line, which a screen reader leaves out.
            Text("•", style = body, modifier = Modifier.clearAndSetSemantics {})
            Text(stringResource(item.words), style = body)
        }
        is SecondItem.Phone -> TextAsIs(phoneName(item.name, item.number), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("second-phone-name"))
        is SecondItem.Model -> TextAsIs(item.name, style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr), modifier = Modifier.testTag("second-model"))
        is SecondItem.Key -> SelectionContainer { Text(stringResource(item.words, isolateLtr(item.key)), style = MaterialTheme.typography.bodyMedium) }
        // Never in a release build, whose answers are none of a test phone's; so in no language's strings.
        SecondItem.Test -> TextAsIs("Test answer: a release build refuses it.", style = body, modifier = Modifier.testTag("second-test"))
    }
}

/** Digits to be compared one by one: of one width, and from left to right in every language. */
private fun digitsStyle(style: TextStyle) = style.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr)

/** What went wrong, or changed, in words; said by a screen reader as it comes, unless what stands around it is ([live] false). */
@Composable
internal fun Said(words: List<Int>, tag: String, live: Boolean = true) {
    Column(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (one in words) Text(stringResource(one), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag(tag))
    }
}

@Composable
internal fun Busy(@StringRes words: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CircularProgressIndicator(Modifier.size(24.dp).clearAndSetSemantics {})
        Text(stringResource(words), style = MaterialTheme.typography.bodyLarge)
    }
}

/** What a button as wide as the page says: on two lines, as with large text, in the middle as on one. */
@Composable
internal fun ButtonWords(words: String) = Text(words, style = LocalTextStyle.current.copy(textAlign = TextAlign.Center))

/** Buttons one below the other, each as wide as the page and as high as its words, so that large text cuts none. */
@Composable
internal fun Buttons(buttons: @Composable () -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }

@Composable
internal fun Main(@StringRes words: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { ButtonWords(stringResource(words)) }

@Composable
internal fun Other(@StringRes words: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { ButtonWords(stringResource(words)) }
