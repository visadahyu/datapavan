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

/** What the page of the phone that is checked shows. */
internal data class Checked(
    val step: Step,
    /** A picture of the digits' code is being read. */
    val reading: Boolean = false,
    /** Why the last one gave no digits. */
    val said: PictureFailure? = null,
    /** An answer was there, or on its way, and the page was drawn anew without it. */
    val ended: Boolean = false,
    val codes: ShownCodes? = null,
    /** Why there is no answer. */
    val why: IntegrityFailure? = null,
) {
    enum class Step { BEFORE, DIGITS, MAKING, CODES, NO_ANSWER, AFTER }
}

/**
 * The page of the phone that is checked, from what it says first to its end (ADR 0071, unit 2a), without anything of Android's. The answer is in this
 * object alone, and goes with [end], which the page calls as it is left: nothing outlives the page but its step ([saved]), never the digits, a code or the answer.
 */
internal class CheckedFlow<P>(
    /** The question in a picture, which this closes ([QuestionReading.read]). Blocks. */
    private val read: (P) -> QuestionReading.Read,
    /** The answer to a question ([Answering.forNowOnly]). Blocks, and may fail as a keystore does. */
    private val answer: (Question) -> Answered,
    /** Where the two run, one after the other: never the main thread. */
    private val worker: Executor,
    /** Whether the codes stand still until they are asked to change: for a person who has turned off animations, or whom a screen reader reads them to. */
    private val heldAtFirst: () -> Boolean = { false },
    saved: String? = null,
) {
    private val shown = MutableStateFlow(restored(saved))
    val state: StateFlow<Checked> = shown.asStateFlow()

    /** The question under way, for another try at the same one. */
    private var question: Question? = null

    /** Moves whenever what is under way is given up, so that what it brings later is dropped. */
    private var turn = 0

    /** What outlives the page's being drawn anew: the step it comes back to, and why there was no answer. */
    @Synchronized
    fun saved(): String = when (val step = shown.value.step) {
        Checked.Step.BEFORE, Checked.Step.DIGITS, Checked.Step.AFTER -> step.name
        // The answer is gone with the page.
        Checked.Step.MAKING, Checked.Step.CODES -> ENDED
        Checked.Step.NO_ANSWER -> "${step.name} ${shown.value.why?.name}"
    }

    /** The yes to what the other phone will learn. */
    @Synchronized
    fun goOn() {
        if (shown.value.step == Checked.Step.BEFORE) shown.value = Checked(Checked.Step.DIGITS)
    }

    /** Reads the digits from a [picture] of their code. */
    @Synchronized
    fun picture(picture: Picture<P>) {
        val now = shown.value
        if (now.step != Checked.Step.DIGITS || now.reading) return picture.drop()
        shown.value = Checked(Checked.Step.DIGITS, reading = true)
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
                shown.value = Checked(Checked.Step.DIGITS, said = (read as? QuestionReading.Read.Failed)?.why)
                if (read is QuestionReading.Read.Whole) answer(read.question)
            }
        }
    }

    /** Answers [question], which was typed or photographed. */
    @Synchronized
    fun answer(question: Question) {
        if (shown.value.step !in setOf(Checked.Step.DIGITS, Checked.Step.NO_ANSWER)) return
        this.question = question
        shown.value = Checked(Checked.Step.MAKING)
        val turn = ++turn
        worker.execute {
            if (!goesOn(turn)) return@execute
            val answered = try {
                answer.invoke(question)
            } catch (_: Exception) {
                // A keystore that cannot even be opened.
                Answered.NotMade(IntegrityFailure.FAILED)
            }
            val codes = (answered as? Answered.Answer)?.let { ShownCodes.of(it.bytes, heldAtFirst()) }
            synchronized(this) {
                if (!goesOn(turn)) return@execute
                shown.value = if (codes != null) {
                    Checked(Checked.Step.CODES, codes = codes)
                } else {
                    Checked(Checked.Step.NO_ANSWER, why = (answered as? Answered.NotMade)?.why ?: IntegrityFailure.FAILED)
                }
            }
        }
    }

    /** Once more after no answer: to the same digits, or to the digits where the page was drawn anew since. */
    @Synchronized
    fun again() {
        if (shown.value.step != Checked.Step.NO_ANSWER) return
        val question = question
        if (question == null) shown.value = Checked(Checked.Step.DIGITS) else answer(question)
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
        if (shown.value.step == Checked.Step.CODES) forget(Checked.Step.AFTER)
    }

    /** The page is left: the answer goes, and what is still under way brings nothing. */
    @Synchronized
    fun end() = forget(Checked.Step.BEFORE)

    private fun forget(step: Checked.Step) {
        turn++
        question = null
        shown.value = Checked(step)
    }

    @Synchronized
    private fun goesOn(turn: Int) = turn == this.turn

    private companion object {
        const val ENDED = "ENDED"

        fun restored(saved: String?): Checked {
            val words = saved.orEmpty().split(' ')
            val why = IntegrityFailure.entries.firstOrNull { it.name == words.getOrNull(1) }
            return when (words[0]) {
                Checked.Step.DIGITS.name -> Checked(Checked.Step.DIGITS)
                Checked.Step.AFTER.name -> Checked(Checked.Step.AFTER)
                Checked.Step.NO_ANSWER.name -> if (why == null) Checked(Checked.Step.DIGITS) else Checked(Checked.Step.NO_ANSWER, why = why)
                ENDED -> Checked(Checked.Step.DIGITS, ended = true)
                else -> Checked(Checked.Step.BEFORE)
            }
        }
    }
}
