package org.visadahyu.datapavan.verifier

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.qr.QrModules
import java.util.concurrent.Executor

/** A picture on its way to a reader: [open] gives it, or null where it cannot be opened; [drop] lets go of one that nobody will read any more. */
internal class Picture<P>(val drop: () -> Unit = {}, val open: () -> P?)

/**
 * An answer's codes as they stand on the screen, one at a time (ADR 0071, decision 3): they change by themselves until one is [held], and there may be
 * larger ones. A value that nothing keeps: the page that shows it holds the only one.
 */
internal class ShownCodes private constructor(private val sizes: Map<DrawnCodes.Size, List<QrModules>>, val size: DrawnCodes.Size, val at: Int, val held: Boolean) {
    private val codes get() = sizes.getValue(size)
    val code: QrModules get() = codes[at]
    val count: Int get() = codes.size

    /** Whether there is a coarser size: the longest answers do not fit into the codes of one. */
    val hasLarger: Boolean get() = DrawnCodes.Size.LARGE in sizes

    private fun with(size: DrawnCodes.Size = this.size, at: Int = this.at, held: Boolean = this.held) = ShownCodes(sizes, size, at, held)

    /** What stands there half a second later. */
    fun later(): ShownCodes = if (held) this else with(at = (at + 1) % count)

    /** The next one, which then stays: whoever steps through them would lose it again at once. */
    fun next(): ShownCodes = with(at = (at + 1) % count, held = true)

    fun hold(held: Boolean): ShownCodes = with(held = held)

    /** The same answer in codes of another [size], from the first on. */
    fun resized(size: DrawnCodes.Size): ShownCodes = if (size in sizes) with(size = size, at = 0) else this

    companion object {
        /** The codes of [answer], or null where it does not fit into any. */
        fun of(answer: ByteArray, held: Boolean): ShownCodes? {
            val sizes = DrawnCodes.Size.entries.mapNotNull { size -> DrawnCodes.of(answer, size)?.let { size to it } }.toMap()
            return if (DrawnCodes.Size.MEDIUM in sizes) ShownCodes(sizes, DrawnCodes.Size.MEDIUM, 0, held) else null
        }
    }
}

/** What the pages of the phone that is checked show. */
internal data class Checked(
    val step: Step,
    /** What is under way on the page of [step], which stays meanwhile. */
    val work: Work? = null,
    /** Why the last picture gave no digits. */
    val said: PictureFailure? = null,
    /** The digits came from a photo, and stand in the field now. */
    val found: Boolean = false,
    /** An answer was there, or on its way, and Android ended the page with it. */
    val ended: Boolean = false,
    /** The phone that asks can recognise this one: since when. */
    val known: Recognisers.Known? = null,
    val codes: ShownCodes? = null,
    /** Why there is no answer. */
    val why: IntegrityFailure? = null,
    /** There is none, since the keystore did not say whether the phone that asks can recognise this one: nothing was asked of the hardware. */
    val untold: Boolean = false,
    /** What this phone has of the check for a later one, with the codes and after them. */
    val kept: Kept = Kept.NOTHING,
    /** The five digits of each phone that can recognise this one, in the order of the digits; null before they were read, and where the keystore does not say. */
    val pairs: List<String>? = null,
    /** What was to be forgotten is not. */
    val notDone: Boolean = false,
) {
    /**
     * [NO_ANSWER] says why there is none, with another try. [KNOWN] says that the phone that asks can recognise this one, before anything is answered. [AS_NEW] and [NOT_AS_KNOWN], where its lasting key does not work, have the same two ways on: for
     * now only, and over [CHOICE] to a new lasting key. [LIST] is that of the phones that can recognise this one.
     */
    enum class Step { BEFORE, DIGITS, KNOWN, AS_NEW, NOT_AS_KNOWN, CHOICE, MAKING, CODES, NO_ANSWER, AFTER, LIST }
    enum class Work { READING, LOOKING, KEYS }
    enum class Kept {
        NOTHING,

        /** A lasting key, made for this answer. */
        NEW_KEY,

        /** The lasting key that there was. */
        AS_BEFORE,
    }
}

/**
 * The pages of the phone that is checked, from what they say first to their end (ADR 0071, units 2a and 3b), without anything of Android's. The answer is in this
 * object alone, and goes with [end], which the page calls as it is left: nothing is saved but its step ([saved]), never the digits, a code, the answer or who can recognise this phone.
 *
 * As it comes, an answer is for now only. A lasting key is made by [recognise] alone, with the yes of the page that says what it is; and a phone that can recognise this one is answered as
 * known by [asKnown] alone, from the page that says so first.
 */
internal class CheckedFlow<P>(
    /** The question in a picture, which this closes ([QuestionReading.read]). Blocks. */
    private val read: (P) -> QuestionReading.Read,
    /** What answers, and knows who can recognise this phone ([Recognisers]): opened each time, which may fail as a keystore does. */
    private val answers: () -> Answers,
    /** Where all that blocks runs, one after the other: never the main thread. */
    private val worker: Executor,
    /** Takes the digits that a photo gave into the field where they are typed. */
    private val typed: (String) -> Unit = {},
    /** Whether the codes stand still until they are asked to change: for a person who has turned off animations, or whom a screen reader reads them to. */
    private val heldAtFirst: () -> Boolean = { false },
    saved: String? = null,
) {
    private val shown = MutableStateFlow(restored(saved))
    val state: StateFlow<Checked> = shown.asStateFlow()

    /** The question under way, and how it was answered last, for another try at the same. */
    private var question: Question? = null
    private var way = Way.FOR_NOW

    /** Which of the two ways on from the digits was taken: for now only, or to the page of [Checked.Step.CHOICE]. */
    private var opens = false

    /** Whether the new key that was last asked for is to take the place of one that there is, which its page says. */
    private var renews = false

    /** The yes to the lasting key that is being made, which ends as the page is left. */
    private var yes: Yes? = null

    /** Moves whenever what is under way is given up, so that what it brings later is dropped. */
    private var turn = 0

    private enum class Way { FOR_NOW, FIRST, LATER }

    /** What the page comes back to where Android ended it with this object: the step, why there was no answer, and whether this phone can be recognised since. */
    @Synchronized
    fun saved(): String = when (val step = shown.value.step) {
        // The digits are gone with the page, and the list is read anew by who wants it.
        Checked.Step.BEFORE, Checked.Step.LIST -> Checked.Step.BEFORE.name
        Checked.Step.DIGITS, Checked.Step.KNOWN, Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN, Checked.Step.CHOICE -> Checked.Step.DIGITS.name
        Checked.Step.AFTER -> "${step.name} ${shown.value.kept.name}"
        // The answer is gone with the page.
        Checked.Step.MAKING, Checked.Step.CODES -> ENDED
        Checked.Step.NO_ANSWER -> "${step.name} ${shown.value.why?.name}"
    }

    /** The yes to what the other phone will learn. */
    @Synchronized
    fun goOn() {
        if (shown.value.step == Checked.Step.BEFORE) shown.value = Checked(Checked.Step.DIGITS)
    }

    /** One page back; whether there is one within the check. */
    @Synchronized
    fun back(): Boolean {
        val to = when (shown.value.step) {
            Checked.Step.KNOWN, Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN, Checked.Step.CHOICE -> Checked.Step.DIGITS
            Checked.Step.LIST -> Checked.Step.BEFORE
            else -> return false
        }
        forget(to)
        return true
    }

    /** Reads the digits from a [picture] of their code, into the field where they are typed: what becomes of them is said there. */
    @Synchronized
    fun picture(picture: Picture<P>) {
        val now = shown.value
        if (now.step != Checked.Step.DIGITS || now.work != null) return picture.drop()
        shown.value = Checked(Checked.Step.DIGITS, work = Checked.Work.READING)
        val turn = turn
        worker.execute {
            if (!goesOn(turn)) return@execute picture.drop()
            val read = try {
                picture.open()?.let(read)
            } catch (_: Exception) {
                null
            } ?: QuestionReading.Read.Failed(PictureFailure.NOT_A_PICTURE)
            synchronized(this) {
                if (!goesOn(turn)) return@execute
                if (read is QuestionReading.Read.Whole) typed(read.question.digits)
                shown.value = Checked(Checked.Step.DIGITS, said = (read as? QuestionReading.Read.Failed)?.why, found = read is QuestionReading.Read.Whole)
            }
        }
    }

    /** Answers [question] for now only; but where its phone can recognise this one, that is said first. */
    fun answer(question: Question) = look(question, opens = false)

    /** Opens what it means to let the phone of [question] recognise this one; but where it can already, that is said first. */
    fun choose(question: Question) = look(question, opens = true)

    @Synchronized
    private fun look(question: Question, opens: Boolean) {
        val now = shown.value
        if (now.step != Checked.Step.DIGITS || now.work != null) return
        this.question = question
        this.opens = opens
        look(question)
    }

    /** Looks whether the phone of [question] can recognise this one, and goes on where it cannot. Where the keystore does not say, nothing goes on, and the page says so. */
    private fun look(question: Question) {
        shown.value = Checked(Checked.Step.DIGITS, work = Checked.Work.LOOKING)
        val turn = ++turn
        worker.execute {
            if (!goesOn(turn)) return@execute
            val known = told { it.known(question.pair) } ?: Recognisers.Whether.NotTold
            synchronized(this) {
                if (!goesOn(turn)) return@execute
                when (known) {
                    is Recognisers.Known -> shown.value = Checked(Checked.Step.KNOWN, known = known)
                    Recognisers.Whether.NotTold -> shown.value = Checked(Checked.Step.NO_ANSWER, untold = true)
                    Recognisers.Whether.No -> if (opens) shown.value = Checked(Checked.Step.CHOICE) else make(Way.FOR_NOW)
                }
            }
        }
    }

    /** From what was said of the phone that asks again to the two ways of a new one. */
    @Synchronized
    fun asNew() {
        if (shown.value.step == Checked.Step.KNOWN) shown.value = Checked(Checked.Step.AS_NEW)
    }

    /** From there to what it means to let it recognise this phone by a new key. */
    @Synchronized
    fun choose() {
        if (shown.value.step in RENEWS) shown.value = Checked(Checked.Step.CHOICE, kept = Checked.Kept.AS_BEFORE)
    }

    /** As the phone that the other one knows. */
    @Synchronized
    fun asKnown() {
        if (shown.value.step == Checked.Step.KNOWN || shown.value.step == Checked.Step.NOT_AS_KNOWN) make(Way.LATER)
    }

    /** For now only, from any page that offers another way. */
    @Synchronized
    fun forNow() {
        if (shown.value.step in RENEWS || shown.value.step == Checked.Step.CHOICE) make(Way.FOR_NOW)
    }

    /** Lets the other phone recognise this one from now on, by the [yes] of the page that says what that is. */
    @Synchronized
    fun recognise(yes: Yes) {
        val now = shown.value
        if (now.step != Checked.Step.CHOICE) return
        renews = now.kept == Checked.Kept.AS_BEFORE
        make(Way.FIRST, yes)
    }

    private fun make(way: Way, yes: Yes? = null) {
        val question = question ?: return
        this.way = way
        this.yes = yes
        shown.value = Checked(Checked.Step.MAKING)
        val turn = ++turn
        worker.execute {
            if (!goesOn(turn)) return@execute
            val answered = told { answers ->
                when (way) {
                    Way.FOR_NOW -> answers.forNowOnly(question)
                    Way.FIRST -> answers.first(question, requireNotNull(yes)) { shows(turn, way, it) }
                    Way.LATER -> answers.later(question)
                }
            } ?: Answered.NotMade(IntegrityFailure.FAILED)
            // A first one is on the page already, or was made for now only.
            if (answered is Answered.Answer && shows(turn, way, answered)) return@execute
            synchronized(this) {
                if (!goesOn(turn)) return@execute
                shown.value = if (answered == Answered.NotAsKnown) Checked(Checked.Step.NOT_AS_KNOWN)
                else Checked(Checked.Step.NO_ANSWER, why = (answered as? Answered.NotMade)?.why ?: IntegrityFailure.FAILED)
            }
        }
    }

    /** Puts the codes of [answer] on the page; whether they stand there: not once that was left, and not where the answer fits into none. */
    private fun shows(turn: Int, way: Way, answer: Answered.Answer): Boolean {
        if (isShown(turn)) return true
        val codes = ShownCodes.of(answer.bytes, heldAtFirst()) ?: return false
        return synchronized(this) {
            // What is kept is the answer's word, and not that of the way that was asked for: under "Keep nothing on this phone" each is for now only.
            goesOn(turn).also { if (it) shown.value = Checked(Checked.Step.CODES, codes = codes, kept = kept(way, answer)) }
        }
    }

    @Synchronized
    private fun isShown(turn: Int) = goesOn(turn) && shown.value.step == Checked.Step.CODES

    private fun kept(way: Way, answer: Answered.Answer): Checked.Kept = when {
        !answer.isTied -> Checked.Kept.NOTHING
        way == Way.FIRST -> Checked.Kept.NEW_KEY
        else -> Checked.Kept.AS_BEFORE
    }

    /**
     * Once more after no answer: to the same digits, or to the digits where the page was drawn anew since. A yes was to one answer alone, so that is asked for again, on a page that still
     * says what it is to. Where the keystore did not say who can recognise this phone, that is asked first again.
     */
    @Synchronized
    fun again() {
        val now = shown.value
        if (now.step != Checked.Step.NO_ANSWER) return
        val question = question
        when {
            question == null -> shown.value = Checked(Checked.Step.DIGITS)
            now.untold -> look(question)
            way == Way.FIRST -> shown.value = Checked(Checked.Step.CHOICE, kept = if (renews) Checked.Kept.AS_BEFORE else Checked.Kept.NOTHING)
            else -> make(way)
        }
    }

    /** Turns the codes over by [change]. */
    @Synchronized
    fun codes(change: ShownCodes.() -> ShownCodes) {
        val codes = shown.value.codes ?: return
        shown.value = shown.value.copy(codes = codes.change())
    }

    /** The other phone has read them all. */
    @Synchronized
    fun done() {
        val now = shown.value
        if (now.step != Checked.Step.CODES) return
        forget(Checked.Step.AFTER)
        shown.value = Checked(Checked.Step.AFTER, kept = now.kept)
    }

    /** The list of the phones that can recognise this one, from the first page; and the same read once more. */
    @Synchronized
    fun toList() {
        if (shown.value.step == Checked.Step.BEFORE || shown.value.step == Checked.Step.LIST && shown.value.work == null) keys { true }
    }

    /** "Forget" for the phone of [pair], and for all of them. */
    fun forget(pair: String) = ofTheList { it.forget(pair) }
    fun forgetAll() = ofTheList { it.forgetAll() }

    @Synchronized
    private fun ofTheList(forget: (Answers) -> Boolean) {
        if (shown.value.step == Checked.Step.LIST && shown.value.work == null) keys(forget)
    }

    /** Does [first] with the lasting keys, and shows those that there are then. */
    private fun keys(first: (Answers) -> Boolean) {
        shown.value = Checked(Checked.Step.LIST, work = Checked.Work.KEYS, pairs = shown.value.pairs)
        val turn = ++turn
        worker.execute {
            // Said on the page before: it is done, whether or not the page is there still.
            val isDone = told(first) == true
            val pairs = told { it.pairs() }
            synchronized(this) { if (goesOn(turn)) shown.value = Checked(Checked.Step.LIST, pairs = pairs, notDone = !isDone) }
        }
    }

    /** What [ask] gives, or null where the keystore fails, or cannot even be opened. */
    private fun <T> told(ask: (Answers) -> T?): T? = try {
        ask(answers())
    } catch (_: Exception) {
        null
    }

    /** The page is left: the answer goes, and what is still under way brings nothing. A yes to a lasting key whose answer does not stand there yet is taken back with it ([Recognisers.first]). */
    @Synchronized
    fun end() = forget(Checked.Step.BEFORE)

    private fun forget(step: Checked.Step) {
        turn++
        question = null
        yes?.end()
        yes = null
        shown.value = Checked(step)
    }

    @Synchronized
    private fun goesOn(turn: Int) = turn == this.turn

    private companion object {
        const val ENDED = "ENDED"

        /** The pages from which a phone that could recognise this one, or can, gets a new key. */
        val RENEWS = setOf(Checked.Step.AS_NEW, Checked.Step.NOT_AS_KNOWN)

        fun restored(saved: String?): Checked {
            val words = saved.orEmpty().split(' ')
            val why = IntegrityFailure.entries.firstOrNull { it.name == words.getOrNull(1) }
            return when (words[0]) {
                Checked.Step.DIGITS.name -> Checked(Checked.Step.DIGITS)
                Checked.Step.AFTER.name -> Checked.Kept.entries.firstOrNull { it.name == words.getOrNull(1) }?.let { Checked(Checked.Step.AFTER, kept = it) } ?: Checked(Checked.Step.BEFORE)
                Checked.Step.NO_ANSWER.name -> if (why == null) Checked(Checked.Step.DIGITS) else Checked(Checked.Step.NO_ANSWER, why = why)
                ENDED -> Checked(Checked.Step.DIGITS, ended = true)
                else -> Checked(Checked.Step.BEFORE)
            }
        }
    }
}
