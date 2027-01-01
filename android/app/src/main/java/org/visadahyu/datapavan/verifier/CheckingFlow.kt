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

    /** What the answer says beside what this phone remembers, once every code was read. */
    fun told(): Told
}

/** What the pages of the phone that checks show. */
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
    val told: Told? = null,
    /** What became of the yes to remembering what was [told]; null before there was one. */
    val remembering: RememberedPhones.Remembering? = null,
    /** The phone that the page is about: whose digits these are, whose page is open, or the one that was just remembered. Null for one that nothing is remembered of. */
    val phone: RememberedPhone? = null,
    /** What this phone remembers, on the pages that show it, and on that of one of them, whose digits are told from the others'; null before it was read. */
    val held: Held? = null,
    /** What became of a name that was to be kept or of a phone that was to be forgotten. */
    val became: Became? = null,
    /** There was a result, and Android ended its page with it. */
    val ended: Boolean = false,
) {
    /**
     * [SCAN] is the live camera, over the page of [READ], to which it leads back. [PHONES] is the list of the phones that are remembered, and [PHONE] one of them. [CLOSED] says why no check
     * was begun: what is remembered cannot be read.
     */
    enum class Step { START, PHONES, PHONE, CLOSED, ASK, READ, SCAN, RESULT }

    /** [ASKING] stands for new digits, which wait for what is remembered, and [MEMORY] for whatever else is done with that. */
    enum class Work { ASKING, READING, CHECKING, MEMORY }
    enum class Became { NAMED, NOT_DONE }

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
 * The pages of the phone that checks, from what they say first to the result (ADR 0071, units 2a and 3b), without anything of Android's. Its question, the codes
 * already read and a result outlive the page's being drawn anew, and Android's closing the app while the camera app has the screen: the page puts [saved]
 * into the state that Android keeps for it, never into a file, and [restore] takes it back. The codes stay unread here: they go back to a reader's own process.
 * Nothing that is remembered is in that state, nor a result that was held against it or could be remembered.
 *
 * Nothing is remembered, named or forgotten but by a tap on the page that says so, and a phone is remembered by [remember] alone, with that tap's yes.
 */
internal class CheckingFlow<P>(
    /** A new question with the digits of a pair, from now on ([Asked.ask]). */
    private val ask: (String) -> Asked,
    /** One that was shown before, by when it was ([Asked.again]). */
    private val again: (Question, Long) -> Asked,
    private val reader: (Asked) -> CodesReader<P>,
    /** A result from its record, or null where it is none ([ResultRecord.decode]). */
    private val result: (ByteArray) -> CheckResult?,
    /** Where everything that blocks runs, one after the other: never the main thread. */
    private val worker: Executor,
    /** Milliseconds that only go forward, for what is said to who aims the camera. */
    private val clock: () -> Long,
    /** What this phone remembers of others: it waits for the keystore, so on [worker] alone. */
    private val memory: RememberedPhones,
) {
    private val shown = MutableStateFlow(Checking(Checking.Step.START))
    val state: StateFlow<Checking> = shown.asStateFlow()

    private var asked: Asked? = null
    private var codes: CodesReader<P>? = null

    /** The five digits of the last question's pair. New digits are for the same phone where it is remembered, and else of a new pair. */
    private var pair: String? = null

    /** The codes that [codes] holds, for [saved]. */
    private var kept = NONE

    /** Moves whenever what is under way is given up, so that what it brings later is dropped. */
    private var turn = 0

    private var aiming = Aiming(clock)

    /** When the live camera last read something new, or began. */
    private var newAt = 0L

    /**
     * Whether the camera's permission may go as the app is left, with which Android ends the app's process a minute later. So nothing may be left that a camera could read: that is before
     * there are digits, once every code was read, and once the digits hold no more. And a result on the page has to be one that comes back from what Android keeps for it ([recordOf]): with
     * one that was held against what is remembered, or could be remembered, the permission stays until its page is left.
     */
    val isOver: Boolean
        @Synchronized get() {
            val now = shown.value
            if (now.step == Checking.Step.RESULT) return now.told?.let(::recordOf) != null
            return now.step !in SCANNED || now.work == Checking.Work.CHECKING || asked?.holds == false
        }

    /**
     * New digits, and a reader that has read nothing: from the first page for a phone that nothing is remembered of, and later for the one that the digits before were for. Where Android
     * ended the page of a result nobody knows which that was, so it begins at the first page.
     */
    @Synchronized
    fun newQuestion() {
        val now = shown.value
        if (now.work != null) return
        when (now.step) {
            Checking.Step.START -> askFor(null)
            Checking.Step.RESULT -> if (pair == null) end() else askFor(pair)
            Checking.Step.ASK, Checking.Step.CLOSED -> askFor(pair)
            else -> return
        }
    }

    /** New digits for the phone whose page is open, which finds its lasting key by them. */
    @Synchronized
    fun checkAgain() {
        val now = shown.value
        if (now.step == Checking.Step.PHONE && now.work == null) askFor(now.phone?.pair)
    }

    /** Digits for the phone of [pair], or of a new pair where none is remembered by it. None at all where what is remembered cannot be read: the check would look like a first one. */
    private fun askFor(pair: String?) {
        letGo()
        asked = null
        this.pair = pair
        shown.value = shown.value.copy(work = Checking.Work.ASKING, became = null)
        val turn = turn
        worker.execute {
            if (!goesOn(turn)) return@execute
            val held = held()
            val phone = held.of(pair)
            val digits = if (held is Held.Phones) memory.pairFor(phone) else null
            synchronized(this) {
                if (!goesOn(turn)) return@execute
                if (digits == null) {
                    shown.value = Checking(Checking.Step.CLOSED, held = held.takeUnless { it is Held.Phones } ?: Held.Closed)
                } else {
                    val asked = ask(digits)
                    begin(asked)
                    shown.value = Checking(Checking.Step.ASK, asked.question, phone = phone)
                }
            }
        }
    }

    /** What is remembered. Whatever fails on the way is a memory that cannot be read now, and never an empty one. */
    private fun held(): Held = try {
        memory.held()
    } catch (_: Exception) {
        Held.Closed
    }

    private fun Held.of(pair: String?): RememberedPhone? = (this as? Held.Phones)?.phones?.firstOrNull { it.pair == pair }

    /** The list of the phones that are remembered, read anew: from the first page, and from the page of one. */
    @Synchronized
    fun toPhones() {
        val now = shown.value
        if (now.work == null && now.step in setOf(Checking.Step.START, Checking.Step.PHONES, Checking.Step.PHONE)) phones { true }
    }

    /** The page of [phone], out of the list. */
    @Synchronized
    fun open(phone: RememberedPhone) {
        val now = shown.value
        if (now.step == Checking.Step.PHONES && now.work == null && now.held.let { it is Held.Phones && phone in it.phones }) shown.value = Checking(Checking.Step.PHONE, phone = phone, held = now.held)
    }

    /** One page back from a page of what is remembered; whether it was one. */
    @Synchronized
    fun back(): Boolean {
        when (shown.value.step) {
            Checking.Step.PHONE -> {
                turn++
                phones { true }
            }
            Checking.Step.PHONES, Checking.Step.CLOSED -> end()
            else -> return false
        }
        return true
    }

    /** Calls the phone whose page is open [name], or by its number where that is empty. */
    @Synchronized
    fun rename(name: String) {
        val now = shown.value
        val phone = now.phone
        if (now.step != Checking.Step.PHONE || phone == null || now.work != null) return
        shown.value = now.copy(work = Checking.Work.MEMORY, became = null)
        val turn = turn
        worker.execute {
            val isDone = done { memory.rename(phone.pair, name) }
            val held = held()
            val named = held.of(phone.pair)
            change(turn) {
                it.copy(work = null, phone = named ?: phone, held = if (named == null) it.held else held, became = if (isDone && named != null) Checking.Became.NAMED else Checking.Became.NOT_DONE)
            }
        }
    }

    /** Forgets the phone whose page is open, and shows the others; where that was not done its page stays, and says so. */
    @Synchronized
    fun forget() {
        val now = shown.value
        val phone = now.phone
        if (now.step != Checking.Step.PHONE || phone == null || now.work != null) return
        shown.value = now.copy(work = Checking.Work.MEMORY, became = null)
        val turn = turn
        worker.execute {
            val isDone = done { memory.forget(phone.pair) }
            val held = held()
            change(turn) { if (isDone) Checking(Checking.Step.PHONES, held = held) else it.copy(work = null, became = Checking.Became.NOT_DONE) }
        }
    }

    /** Forgets all of them, also where they cannot be read. */
    @Synchronized
    fun forgetAll() {
        val now = shown.value
        if (now.work == null && (now.step == Checking.Step.PHONES || now.step == Checking.Step.CLOSED)) phones { memory.forgetAll() }
    }

    /** Does [first], and shows the list as it is then. */
    private fun phones(first: () -> Boolean) {
        shown.value = Checking(Checking.Step.PHONES, work = Checking.Work.MEMORY, held = shown.value.held)
        val turn = turn
        worker.execute {
            val isDone = done(first)
            val held = held()
            change(turn) { Checking(Checking.Step.PHONES, held = held, became = if (isDone) null else Checking.Became.NOT_DONE) }
        }
    }

    private fun done(what: () -> Boolean): Boolean = try {
        what()
    } catch (_: Exception) {
        false
    }

    /** Remembers the phone of the result that is shown, by the [yes] of the button under it, under [name], or by its number where that is empty. What came of it is said there. */
    @Synchronized
    fun remember(yes: Yes, name: String) {
        val now = shown.value
        val told = now.told ?: return
        if (now.step != Checking.Step.RESULT || now.work != null || now.remembering == RememberedPhones.Remembering.DONE) return
        shown.value = now.copy(work = Checking.Work.MEMORY, remembering = null)
        val turn = turn
        worker.execute {
            val became = try {
                memory.remember(told, yes, name)
            } catch (_: Exception) {
                RememberedPhones.Remembering.FAILED
            }
            val phone = if (became == RememberedPhones.Remembering.DONE) held().of(pairOf(told)) else null
            change(turn) { it.copy(work = null, remembering = became, phone = phone) }
        }
    }

    private fun pairOf(told: Told): String? = when (told) {
        is Told.First -> told.pair
        is Told.Changed -> told.phone.pair
        is Told.NotRecognised -> told.phone.pair
        is Told.NoChange, is Told.NotMade -> null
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
        shown.value = Checking(Checking.Step.RESULT, told = Told.NotMade(CheckResult.NotMade(WhyNot.TOO_LATE)))
    }

    /** Forgets the codes that were read, for the same digits: the other phone shows others now. */
    @Synchronized
    fun restart() {
        val asked = asked ?: return
        val step = shown.value.step
        if (step != Checking.Step.READ && step != Checking.Step.SCAN) return
        begin(asked)
        shown.value = Checking(Checking.Step.READ, asked.question, phone = shown.value.phone)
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
        val told = try {
            codes.told()
        } catch (_: Exception) {
            Told.NotMade(CheckResult.NotMade(WhyNot.READER_STOPPED))
        }
        // The codes are of no more use: every way on from here begins with new digits.
        change(turn) {
            letGo()
            Checking(Checking.Step.RESULT, told = told)
        }
    }

    /** The page is left: the question and the codes go, and what is still under way brings nothing. */
    @Synchronized
    fun end() {
        letGo()
        asked = null
        pair = null
        shown.value = Checking(Checking.Step.START)
    }

    /**
     * What [restore] takes, in values that Android can hold for the page: the step, the digits, when they were shown, the codes unread, the result's record.
     * It is asked for on the main thread, also while an answer is checked, and waits for nothing. An answer that is checked just then was not shown yet: the
     * page that comes back checks it again. Of a result that was held against what is remembered, or could be remembered, nothing is kept but that there was one.
     */
    @Synchronized
    fun saved(): ArrayList<Any?> {
        val now = shown.value
        val record = now.told?.let(::recordOf)
        val step = when (now.step) {
            // A page that comes back does not turn a camera on by itself.
            Checking.Step.SCAN -> Checking.Step.READ.name
            Checking.Step.PHONE -> Checking.Step.PHONES.name
            Checking.Step.CLOSED -> Checking.Step.START.name
            // New digits are on their way, and these hold no more.
            Checking.Step.ASK -> if (asked == null) Checking.Step.START.name else now.step.name
            Checking.Step.RESULT -> if (record == null) ENDED else now.step.name
            else -> now.step.name
        }
        return arrayListOf(step, now.question?.digits, asked?.since, kept, record)
    }

    /** The record of what was [told], where it speaks of no phone that is remembered and of no lasting key. */
    private fun recordOf(told: Told): ByteArray? = when (told) {
        is Told.NotMade -> told.result
        is Told.First -> told.facts.takeIf { it.tied == null }
        is Told.NoChange, is Told.Changed, is Told.NotRecognised -> null
    }?.let(ResultRecord::encode)

    /** What a [recordOf] comes back as: of an answer for now only there is nothing to remember, so its pair is of no use. */
    private fun toldOf(result: CheckResult): Told? = when (result) {
        is CheckResult.NotMade -> Told.NotMade(result)
        is CheckResult.Facts -> if (result.tied == null) Told.First("", result, MayRemember.NO_LASTING_KEY) else null
    }

    /** The page as [saved] left it. Whatever is no such thing leaves it at its first page. */
    @Synchronized
    fun restore(saved: List<*>) {
        when (saved.getOrNull(0)) {
            Checking.Step.ASK.name, Checking.Step.READ.name -> {
                val question = (saved.getOrNull(1) as? String)?.let(Question::read) ?: return
                begin(again(question, saved.getOrNull(2) as? Long ?: return))
                pair = question.pair
                shown.value = Checking(Checking.Step.valueOf(saved[0] as String), question)
                val turn = turn
                // Whose digits they are is not in what Android kept: it is looked up by them.
                worker.execute { held().of(question.pair)?.let { phone -> change(turn) { it.copy(phone = phone) } } }
                val before = saved.getOrNull(3) as? ByteArray
                val codes = codes
                if (codes == null || before == null || before.isEmpty()) return
                // Held from now on, not only once they were read again: Android may close the page a second time meanwhile.
                kept = before
                work(codes, listOf(Given({}) { codes.keep(before) }), before = true)
            }
            Checking.Step.RESULT.name -> (saved.getOrNull(4) as? ByteArray)?.let(result)?.let(::toldOf)?.let { shown.value = Checking(Checking.Step.RESULT, told = it) }
            Checking.Step.PHONES.name -> phones { true }
            ENDED -> shown.value = Checking(Checking.Step.START, ended = true)
        }
    }

    private fun begin(asked: Asked) {
        letGo()
        this.asked = asked
        pair = asked.question.pair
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
        private const val ENDED = "ENDED"

        /** The pages of a question whose codes a camera could still read. */
        private val SCANNED = setOf(Checking.Step.ASK, Checking.Step.READ, Checking.Step.SCAN)

        /** What a frame came to that was looked at. */
        private val SEEN = setOf(PictureFailure.NO_CODE, PictureFailure.TOO_SMALL, PictureFailure.NOT_STEADY)
    }
}
