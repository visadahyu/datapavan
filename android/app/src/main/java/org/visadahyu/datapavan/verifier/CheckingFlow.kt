package org.visadahyu.datapavan.verifier

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor

/** What the page of the phone that checks asks of [AnswerReading], so that its steps are tested without Android. Each blocks. */
internal interface CodesReader<P> : AutoCloseable {
    /** Reads the code in [picture], which this closes. */
    fun add(picture: P): PictureRead

    /** The codes read so far, unread by the app, for [keep]; empty where there is none. */
    fun kept(): ByteArray

    /** Takes the codes that another reader's [kept] gave, and says what there is then, as after a picture. */
    fun keep(kept: ByteArray): PictureRead

    /** What the answer says, once every code was read. */
    fun result(): CheckResult
}

/** What the page of the phone that checks shows. */
internal data class Checking(
    val step: Step,
    /** The digits, until there is a result. */
    val question: Question? = null,
    /** How many codes of the answer were read, of how many; 0 of 0 until the first. */
    val have: Int = 0,
    val count: Int = 0,
    /** What the last pictures came to, one after another. */
    val reads: List<PictureRead> = emptyList(),
    val work: Work? = null,
    val result: CheckResult? = null,
) {
    enum class Step { START, ASK, READ, RESULT }
    enum class Work { READING, CHECKING }
}

/**
 * The page of the phone that checks, from what it says first to the result (ADR 0071, unit 2a), without anything of Android's. Its question, the codes
 * already read and a result outlive the page's being drawn anew, and Android's closing the app while the camera app has the screen: the page puts [saved]
 * into the state that Android keeps for it, never into a file, and [restore] takes it back. The codes stay unread here: they go back to a reader's own process.
 */
internal class CheckingFlow<P>(
    /** A new question, from now on ([Asked.ask]). */
    private val ask: () -> Asked,
    /** One that was shown before, by when it was and whether it had its answer ([Asked.again]). */
    private val again: (Question, Long, Boolean) -> Asked,
    private val reader: (Asked) -> CodesReader<P>,
    /** A result from its record, or null where it is none ([ResultRecord.decode]). */
    private val result: (ByteArray) -> CheckResult?,
    /** Where everything that blocks runs, one after the other: never the main thread. */
    private val worker: Executor,
) {
    private val shown = MutableStateFlow(Checking(Checking.Step.START))
    val state: StateFlow<Checking> = shown.asStateFlow()

    private var asked: Asked? = null
    private var codes: CodesReader<P>? = null

    /** The codes that [codes] holds, for [saved]. */
    private var kept = NONE

    /** Moves whenever what is under way is given up, so that what it brings later is dropped. */
    private var turn = 0

    /** New digits, and a reader that has read nothing: from the first page, or after a result. */
    @Synchronized
    fun newQuestion() {
        val asked = ask()
        begin(asked)
        shown.value = Checking(Checking.Step.ASK, asked.question)
    }

    /** From the digits to the reading. */
    @Synchronized
    fun toReading() {
        if (shown.value.step == Checking.Step.ASK) shown.value = shown.value.copy(step = Checking.Step.READ)
    }

    /** Back to the digits, which are still the same, as are the codes read. */
    @Synchronized
    fun toQuestion() {
        if (shown.value.step == Checking.Step.READ) shown.value = shown.value.copy(step = Checking.Step.ASK, reads = emptyList())
    }

    /** Forgets the codes that were read, for the same digits: the other phone shows others now. */
    @Synchronized
    fun restart() {
        val asked = asked ?: return
        if (shown.value.step != Checking.Step.READ) return
        begin(asked)
        shown.value = Checking(Checking.Step.READ, asked.question)
    }

    /** Reads [pictures], one after the other, and checks the answer as soon as nothing of it is missing. */
    @Synchronized
    fun pictures(pictures: List<Picture<P>>) {
        val codes = codes
        if (codes == null || shown.value.step != Checking.Step.READ || shown.value.work != null) return pictures.forEach { it.drop() }
        shown.value = shown.value.copy(reads = emptyList(), work = Checking.Work.READING)
        work(codes, pictures.map { picture -> Given(picture.drop) { picture.open()?.let(codes::add) ?: PictureRead.Failed(PictureFailure.NOT_A_PICTURE) } })
    }

    /** One thing that the reader is given: a picture, or the codes of a reader before it. */
    private class Given(val drop: () -> Unit, val read: () -> PictureRead)

    /**
     * Gives [given] to [codes] in turn. What is [before] every picture, the codes from another process, holds none back: the photo for which Android closed
     * the app comes back with the page, and is read after them.
     */
    private fun work(codes: CodesReader<P>, given: List<Given>, before: Boolean = false) {
        val turn = turn
        worker.execute {
            var whole = false
            for (one in given) {
                if (whole || !goesOn(turn)) {
                    one.drop()
                    continue
                }
                val became = try {
                    one.read()
                } catch (_: Exception) {
                    PictureRead.Failed(PictureFailure.NOT_A_PICTURE)
                }
                // Asked for before the page may change: another process answers it, and it may take its time.
                val now = when (became) {
                    is PictureRead.Code -> codes.kept()
                    is PictureRead.Failed -> if (became.why.losesCodes) NONE else null
                }
                change(turn) {
                    if (now != null) kept = now
                    val read = it.copy(reads = it.reads + became)
                    when {
                        became is PictureRead.Code -> read.copy(have = became.have, count = became.count)
                        now != null -> read.copy(have = 0, count = 0)
                        else -> read
                    }
                }
                whole = became is PictureRead.Code && became.isWhole
            }
            change(turn) { it.copy(work = if (whole) Checking.Work.CHECKING else if (before) it.work else null) }
            if (whole) check(codes, turn)
        }
    }

    private fun check(codes: CodesReader<P>, turn: Int) {
        val result = try {
            codes.result()
        } catch (_: Exception) {
            CheckResult.NotMade(WhyNot.READER_STOPPED)
        }
        // The codes are of no more use: every way on from here begins with new digits.
        change(turn) {
            letGo()
            Checking(Checking.Step.RESULT, result = result)
        }
    }

    /** The page is left: the question and the codes go, and what is still under way brings nothing. */
    @Synchronized
    fun end() {
        letGo()
        asked = null
        shown.value = Checking(Checking.Step.START)
    }

    /** What [restore] takes, in values that Android can hold for the page: the step, the digits, when they were shown, whether they had their answer, the codes unread, the result's record. */
    @Synchronized
    fun saved(): ArrayList<Any?> {
        val now = shown.value
        return arrayListOf(now.step.name, now.question?.digits, asked?.since, asked?.isAnswered, kept, now.result?.let(ResultRecord::encode))
    }

    /** The page as [saved] left it. Whatever is no such thing leaves it at its first page. */
    @Synchronized
    fun restore(saved: List<*>) {
        when (saved.getOrNull(0)) {
            Checking.Step.ASK.name, Checking.Step.READ.name -> {
                val question = (saved.getOrNull(1) as? String)?.let(Question::read) ?: return
                begin(again(question, saved.getOrNull(2) as? Long ?: return, saved.getOrNull(3) as? Boolean ?: return))
                shown.value = Checking(Checking.Step.valueOf(saved[0] as String), question)
                val before = saved.getOrNull(4) as? ByteArray
                val codes = codes
                if (codes == null || before == null || before.isEmpty()) return
                // Held from now on, not only once they were read again: Android may close the page a second time meanwhile.
                kept = before
                work(codes, listOf(Given({}) { codes.keep(before) }), before = true)
            }
            Checking.Step.RESULT.name -> (saved.getOrNull(5) as? ByteArray)?.let(result)?.let { shown.value = Checking(Checking.Step.RESULT, result = it) }
        }
    }

    private fun begin(asked: Asked) {
        letGo()
        this.asked = asked
        codes = reader(asked)
    }

    /** Lets the reader go, whose process ends with it, once it has done what it is at. */
    private fun letGo() {
        turn++
        kept = NONE
        codes?.let { gone -> worker.execute { gone.close() } }
        codes = null
    }

    /** Changes what the page shows, unless what asks for it was given up; whether it was not. */
    @Synchronized
    private fun change(turn: Int, change: (Checking) -> Checking): Boolean {
        if (!goesOn(turn)) return false
        shown.value = change(shown.value)
        return true
    }

    @Synchronized
    private fun goesOn(turn: Int) = turn == this.turn

    private companion object {
        val NONE = ByteArray(0)
    }
}
