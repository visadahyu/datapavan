package org.visadahyu.datapavan.verifier

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor

/** What the page of the phone that checks asks of [AnswerReading], so that its steps are tested without Android. Each blocks. */
internal interface CodesReader<P> : AutoCloseable {
    /** Reads the code in [picture], which this closes. */
    fun add(picture: P): PictureRead

    /** Reads the code in [frame], whose memory is the reader's until this returns. */
    fun frame(frame: Frame): PictureRead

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
    /** Whether codes that were read before are gone: the reader's process ended, and another could not take them. */
    val lost: Boolean = false,
    /** What the live camera's frames come to, as often as a person can follow it ([Aiming]); null before the first. */
    val aim: PictureRead? = null,
    /** Why the live camera was turned off, where it was not the user. */
    val off: Off? = null,
    val work: Work? = null,
    val result: CheckResult? = null,
) {
    /** [SCAN] is the live camera, over the page of [READ], to which it leads back. */
    enum class Step { START, ASK, READ, SCAN, RESULT }
    enum class Work { READING, CHECKING }

    enum class Off {
        /** Nothing new was read for [CheckingFlow.SCANS_MS]. */
        IDLE,

        /** The reader's process ended with a frame, or could not look at it. */
        STOPPED,

        /** No camera could be opened, or it was taken away. */
        NO_CAMERA,
    }
}

/**
 * The page of the phone that checks, from what it says first to the result (ADR 0071, unit 2a), without anything of Android's. Its question, the codes
 * already read and a result outlive the page's being drawn anew, and Android's closing the app while the camera app has the screen: the page puts [saved]
 * into the state that Android keeps for it, never into a file, and [restore] takes it back. The codes stay unread here: they go back to a reader's own process.
 */
internal class CheckingFlow<P>(
    /** A new question, from now on ([Asked.ask]). */
    private val ask: () -> Asked,
    /** One that was shown before, by when it was ([Asked.again]). */
    private val again: (Question, Long) -> Asked,
    private val reader: (Asked) -> CodesReader<P>,
    /** A result from its record, or null where it is none ([ResultRecord.decode]). */
    private val result: (ByteArray) -> CheckResult?,
    /** Where everything that blocks runs, one after the other: never the main thread. */
    private val worker: Executor,
    /** Milliseconds that only go forward, for what is said to who aims the camera. */
    private val clock: () -> Long,
) {
    private val shown = MutableStateFlow(Checking(Checking.Step.START))
    val state: StateFlow<Checking> = shown.asStateFlow()

    private var asked: Asked? = null
    private var codes: CodesReader<P>? = null

    /** The codes that [codes] holds, for [saved]. */
    private var kept = NONE

    /** Moves whenever what is under way is given up, so that what it brings later is dropped. */
    private var turn = 0

    private var aiming = Aiming(clock)

    /** When the live camera last read something new, or began. */
    private var newAt = 0L

    /** Whether nothing is left that a camera could read: before there are digits, once every code was read, and once the digits hold no more. */
    val isOver: Boolean
        @Synchronized get() = shown.value.let { it.step == Checking.Step.START || it.step == Checking.Step.RESULT || it.work == Checking.Work.CHECKING } || asked?.holds == false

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
        if (shown.value.step == Checking.Step.READ) shown.value = shown.value.copy(step = Checking.Step.ASK, reads = emptyList(), lost = false, off = null)
    }

    /** From the reading to the live camera, which Android lets this app have by now. */
    @Synchronized
    fun toScan() {
        if (shown.value.step != Checking.Step.READ || shown.value.work != null) return
        aiming = Aiming(clock)
        newAt = clock()
        shown.value = shown.value.copy(step = Checking.Step.SCAN, reads = emptyList(), lost = false, aim = null, off = null)
    }

    /** Back from the live camera to the reading, with the codes that were read; and why, where it was not the user. */
    @Synchronized
    fun endScan(off: Checking.Off? = null) {
        if (shown.value.step == Checking.Step.SCAN) shown.value = shown.value.copy(step = Checking.Step.READ, aim = null, off = off)
    }

    /** Has the reader read [frame] of the live camera, and calls [done] once its memory may be written again, whatever became of it. */
    @Synchronized
    fun frame(frame: Frame, done: () -> Unit) {
        val codes = codes
        if (codes == null || shown.value.step != Checking.Step.SCAN) return done()
        val turn = turn
        worker.execute {
            // A camera that was left since has nothing read any more.
            val became = try {
                if (goesOn(turn) && shown.value.step == Checking.Step.SCAN) codes.frame(frame) else null
            } catch (_: Exception) {
                PictureRead.Failed(PictureFailure.STOPPED)
            } finally {
                done()
            }
            if (became != null && took(codes, turn, became) { it.scanned(became) }) check(codes, turn)
        }
    }

    /** The page after a frame that came to [read]. The camera may have been left meanwhile: then the count alone is the frame's. */
    private fun Checking.scanned(read: PictureRead): Checking = when {
        step != Checking.Step.SCAN -> this
        // A process that ends of what the camera sees would end of it again: the user looks first, and begins anew. And one that could not look at a frame at all,
        // since it has no memory of it or the camera's sizes are out of bounds, has not seen that there is no code.
        read is PictureRead.Failed && read.why !in SEEN -> copy(step = Checking.Step.READ, aim = null, off = Checking.Off.STOPPED)
        else -> {
            if (read is PictureRead.Code && read.read == AnswerCodes.Read.NEW) newAt = clock()
            copy(aim = aiming.heard(read))
        }
    }

    /**
     * Whether the digits still hold, looked at now and then while the page is in front: where their time is over, the page says it before anybody works for
     * nothing. And whether the live camera still reads something, which keeps the screen on: a phone that was put down turns it off.
     */
    @Synchronized
    fun look() {
        val now = shown.value
        if (now.step !in setOf(Checking.Step.ASK, Checking.Step.READ, Checking.Step.SCAN) || now.work != null) return
        if (asked?.holds != false) {
            if (now.step == Checking.Step.SCAN && clock() - newAt >= SCANS_MS) endScan(Checking.Off.IDLE)
            return
        }
        letGo()
        shown.value = Checking(Checking.Step.RESULT, result = CheckResult.NotMade(WhyNot.TOO_LATE))
    }

    /** Forgets the codes that were read, for the same digits: the other phone shows others now. */
    @Synchronized
    fun restart() {
        val asked = asked ?: return
        val step = shown.value.step
        if (step != Checking.Step.READ && step != Checking.Step.SCAN) return
        begin(asked)
        shown.value = Checking(Checking.Step.READ, asked.question)
        // The live camera goes on, with what it says and its time begun anew.
        if (step == Checking.Step.SCAN) toScan()
    }

    /** Reads [pictures], one after the other, and checks the answer as soon as nothing of it is missing. */
    @Synchronized
    fun pictures(pictures: List<Picture<P>>) {
        val codes = codes
        if (codes == null || shown.value.step != Checking.Step.READ || shown.value.work != null) return pictures.forEach { it.drop() }
        shown.value = shown.value.copy(reads = emptyList(), lost = false, off = null, work = Checking.Work.READING)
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
                // What came from before the page is no picture, of which nothing is said.
                whole = took(codes, turn, became, before) { if (before && became.losesCodes) it else it.copy(reads = it.reads + became) }
            }
            if (whole) check(codes, turn) else change(turn) { it.copy(work = if (before) it.work else null) }
        }
    }

    private val PictureRead.losesCodes: Boolean get() = this is PictureRead.Failed && why.losesCodes

    /** Takes over what a picture or a frame [became], which [shows] puts on the page, with the codes that there are now. Whether nothing is missing of them. */
    private fun took(codes: CodesReader<P>, turn: Int, became: PictureRead, before: Boolean = false, shows: (Checking) -> Checking): Boolean {
        // All of it asked for before the page may change: another process answers, and it may take its time.
        val stopped = became.losesCodes
        val had = if (stopped) heldNow() else NONE
        // The process that ended had these codes. They are given to the next one, but not a second time where taking them is what ended it.
        val held = if (!stopped) became as? PictureRead.Code else if (before || had.isEmpty()) null else keptBy(codes, had)
        val now = if (held != null) codes.kept() else if (stopped) NONE else null
        change(turn) {
            if (now != null) kept = now
            val read = shows(it).run { copy(lost = lost || stopped && held == null && had.isNotEmpty()) }
            if (now == null) read else read.copy(have = held?.have ?: 0, count = held?.count ?: 0)
        }
        return held != null && held.isWhole
    }

    @Synchronized
    private fun heldNow() = kept

    /** What the process that [codes] has now makes of the codes that the one before it had [held], or null where it ends of them too. */
    private fun keptBy(codes: CodesReader<P>, held: ByteArray): PictureRead.Code? = try {
        codes.keep(held) as? PictureRead.Code
    } catch (_: Exception) {
        null
    }

    private fun check(codes: CodesReader<P>, turn: Int) {
        // The live camera has nothing left to read: it goes off as the page of the reading comes back.
        change(turn) { it.copy(step = if (it.step == Checking.Step.SCAN) Checking.Step.READ else it.step, aim = null, work = Checking.Work.CHECKING) }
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

    /**
     * What [restore] takes, in values that Android can hold for the page: the step, the digits, when they were shown, the codes unread, the result's record.
     * It is asked for on the main thread, also while an answer is checked, and waits for nothing. An answer that is checked just then was not shown yet: the
     * page that comes back checks it again.
     */
    @Synchronized
    fun saved(): ArrayList<Any?> {
        val now = shown.value
        // A page that comes back does not turn a camera on by itself.
        val step = if (now.step == Checking.Step.SCAN) Checking.Step.READ else now.step
        return arrayListOf(step.name, now.question?.digits, asked?.since, kept, now.result?.let(ResultRecord::encode))
    }

    /** The page as [saved] left it. Whatever is no such thing leaves it at its first page. */
    @Synchronized
    fun restore(saved: List<*>) {
        when (saved.getOrNull(0)) {
            Checking.Step.ASK.name, Checking.Step.READ.name -> {
                val question = (saved.getOrNull(1) as? String)?.let(Question::read) ?: return
                begin(again(question, saved.getOrNull(2) as? Long ?: return))
                shown.value = Checking(Checking.Step.valueOf(saved[0] as String), question)
                val before = saved.getOrNull(3) as? ByteArray
                val codes = codes
                if (codes == null || before == null || before.isEmpty()) return
                // Held from now on, not only once they were read again: Android may close the page a second time meanwhile.
                kept = before
                work(codes, listOf(Given({}) { codes.keep(before) }), before = true)
            }
            Checking.Step.RESULT.name -> (saved.getOrNull(4) as? ByteArray)?.let(result)?.let { shown.value = Checking(Checking.Step.RESULT, result = it) }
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

    companion object {
        /** How long the live camera stays on with nothing new to read: long enough to find a code by words alone. */
        const val SCANS_MS = 3 * 60 * 1000L
        private val NONE = ByteArray(0)

        /** What a frame came to that was looked at. */
        private val SEEN = setOf(PictureFailure.NO_CODE, PictureFailure.TOO_SMALL, PictureFailure.NOT_STEADY)
    }
}
