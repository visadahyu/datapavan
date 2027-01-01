package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes.Read
import org.visadahyu.datapavan.verifier.Checking.Off
import org.visadahyu.datapavan.verifier.Checking.Step
import org.visadahyu.datapavan.verifier.Checking.Work
import java.nio.ByteBuffer
import java.time.LocalDate
import kotlin.concurrent.thread

/** The page of the phone that checks: every state it can be in, and what outlives it. */
class CheckingFlowTest {
    private val worker = Later()
    private var clock = 5_000L
    private val facts = CheckResult.Facts(
        AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa", bootHash = null, osVersion = null, osPatchLevel = null,
        vendorPatchLevel = null, bootPatchLevel = null, model = null, withdrawnKeysOf = LocalDate.of(2026, 12, 30), test = false,
    )
    private var said: CheckResult = facts
    private val events = mutableListOf<String>()
    private var readers = 0

    /** Runs as an answer was checked and before the page shows what came of it. */
    private var onChecked: () -> Unit = {}

    /** A reader's process of an answer of three codes, whose pictures are their numbers, or the name of a failure. */
    private inner class Reader(private val asked: Asked) : CodesReader<String> {
        private val number = readers++
        private val held = sortedSetOf<Int>()
        private var stopsAgain = false

        override fun add(picture: String): PictureRead {
            events += "read $picture"
            val failure = picture.substringBefore(" ")
            PictureFailure.entries.firstOrNull { it.name == failure }?.let {
                if (it.losesCodes) held.clear()
                stopsAgain = picture.endsWith("twice")
                return PictureRead.Failed(it)
            }
            Read.entries.firstOrNull { it.name == picture }?.let {
                if (it == Read.DO_NOT_FIT) held.clear()
                return PictureRead.Code(it, held.size, if (held.isEmpty()) 0 else 3)
            }
            return code(picture.toInt())
        }

        /** A frame is the picture whose place in [frames] is its width. */
        override fun frame(frame: Frame): PictureRead = add(frames[frame.width])

        private fun code(at: Int) = held.add(at).let { PictureRead.Code(if (it) Read.NEW else Read.KNOWN, held.size, 3) }

        override fun kept(): ByteArray = held.map { it.toByte() }.toByteArray()

        override fun keep(kept: ByteArray): PictureRead {
            events += "keep ${kept.toList()}"
            if (stopsAgain) return PictureRead.Failed(PictureFailure.STOPPED)
            return kept.map { code(it.toInt()) }.last()
        }

        override fun result(): CheckResult {
            events += "check"
            return asked.take { said }.also { onChecked() }
        }

        override fun close() {
            events += "close $number"
        }
    }

    private val questions = listOf(MadeStatements.QUESTION, Question.ask(), Question.ask())
    private var next = 0

    private fun flow() = CheckingFlow<String>(
        { Asked(questions[next++], { clock }) }, { question, since -> Asked(question, { clock }, since) }, { Reader(it) },
        { ResultRecord.decode(it, testAnswersCount = false) }, worker, { clock },
    )

    private val frames = mutableListOf<String>()
    private val memory = object : FrameMemory {
        override val room = 0
        override fun write(rows: ByteBuffer) = Unit
        override fun giveTo(process: ISecondPhone) = Unit
        override fun wipe() = Unit
    }

    /** One frame of the live camera after the other, each once the one before was read. */
    private fun CheckingFlow<String>.see(vararg names: String) = names.forEach { name ->
        frames += name
        frame(Frame(memory, frames.lastIndex, 1, 1)) { events += "done $name" }
        worker.run()
    }

    private fun scanning() = reading().apply { toScan() }

    /** What Android keeps for a page and gives back: values, never the objects themselves. */
    private fun again(flow: CheckingFlow<String>) = flow().apply { restore(ArrayList(flow.saved().map { (it as? ByteArray)?.copyOf() ?: it })) }

    private fun CheckingFlow<String>.read(vararg pictures: String) = pictures(pictures.map { name -> Picture({ events += "drop $name" }) { name } })
    private fun reading() = flow().apply {
        newQuestion()
        toReading()
    }
    private val CheckingFlow<*>.now get() = state.value

    @Test
    fun `from the digits over the codes to the result`() {
        val flow = flow()
        assertEquals(Checking(Step.START), flow.now)
        flow.toReading()
        flow.read("1")
        assertEquals("nothing is read before there are digits", Checking(Step.START) to listOf("drop 1"), flow.now to events.toList())
        events.clear()
        flow.newQuestion()
        assertEquals(Checking(Step.ASK, questions[0]), flow.now)
        flow.toReading()
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
        flow.read("2")
        assertEquals(Work.READING, flow.now.work)
        // One at a time: what is handed over meanwhile is let go.
        flow.read("1")
        worker.run()
        assertEquals(Checking(Step.READ, questions[0], 1, 3, listOf(PictureRead.Code(Read.NEW, 1, 3))), flow.now)
        flow.read("0", "2")
        worker.run()
        assertEquals(Checking(Step.READ, questions[0], 2, 3, listOf(PictureRead.Code(Read.NEW, 2, 3), PictureRead.Code(Read.KNOWN, 2, 3))), flow.now)
        // The last one makes the check, and what was picked beside it is not read any more.
        flow.read("1", "0")
        worker.run()
        assertEquals(Checking(Step.RESULT, result = facts), flow.now)
        assertEquals(listOf("drop 1", "read 2", "read 0", "read 2", "read 1", "drop 0", "check", "close 0"), events)
    }

    @Test
    fun `every result is shown, and the way on is new digits`() {
        val flow = flow()
        for ((at, result) in listOf(CheckResult.NotMade(WhyNot.TEST_KEY), facts).withIndex()) {
            said = result
            flow.newQuestion()
            flow.toReading()
            flow.read("0", "1", "2")
            worker.run()
            assertEquals(Checking(Step.RESULT, result = result), flow.now)
            flow.read("0")
            flow.toReading()
            flow.toQuestion()
            flow.restart()
            assertEquals("a result stands until new digits are asked for", Checking(Step.RESULT, result = result), flow.now)
            assertEquals(at + 1, next)
        }
    }

    @Test
    fun `what a picture came to is said, and costs the codes only where two readers ended of it`() {
        for (failure in PictureFailure.entries) for (twice in listOf("", " twice")) {
            val flow = reading()
            events.clear()
            flow.read("0", failure.name + twice, "1")
            worker.run()
            val lost = failure.losesCodes && twice.isNotEmpty()
            assertEquals("$failure$twice", listOf("read 0", "read $failure$twice") + (if (failure.losesCodes) listOf("keep [0]") else emptyList()) + "read 1", events)
            assertEquals("$failure$twice", (if (lost) 1 else 2) to 3, flow.now.have to flow.now.count)
            assertEquals("$failure$twice", listOf(PictureRead.Code(Read.NEW, 1, 3), PictureRead.Failed(failure)), flow.now.reads.take(2))
            assertEquals("$failure$twice", lost, flow.now.lost)
            assertEquals(null, flow.now.work)
            // What Android keeps for the page says the same as the page.
            assertEquals("$failure$twice", if (lost) 1 else 2, (flow.saved()[3] as ByteArray).size)
            flow.read("2")
            assertEquals("said once", false, flow.now.lost)
            worker.run()
            next = 0
        }
        // Nothing was read before, so nothing is lost.
        val first = reading()
        first.read("STOPPED")
        worker.run()
        assertEquals(Checking(Step.READ, questions[0], reads = listOf(PictureRead.Failed(PictureFailure.STOPPED))), first.now)
        next = 0
        val flow = reading()
        flow.read("0", Read.DO_NOT_FIT.name)
        worker.run()
        assertEquals(0 to 0, flow.now.have to flow.now.count)
        assertEquals(0, (flow.saved()[3] as ByteArray).size)
        // A picture that cannot be opened is none, and the next is read.
        flow.pictures(listOf(Picture<String> { null }, Picture { throw SecurityException("gone") }, Picture { "1" }))
        worker.run()
        val none = PictureRead.Failed(PictureFailure.NOT_A_PICTURE)
        assertEquals(listOf(none, none, PictureRead.Code(Read.NEW, 1, 3)), flow.now.reads)
    }

    @Test
    fun `the digits can be shown again, and the codes stay`() {
        val flow = reading()
        flow.read("0")
        worker.run()
        flow.toQuestion()
        assertEquals(Checking(Step.ASK, questions[0], 1, 3), flow.now)
        flow.toReading()
        flow.read("1", "2")
        worker.run()
        assertEquals(facts, flow.now.result)
    }

    @Test
    fun `reading anew forgets the codes and keeps the digits`() {
        val flow = reading()
        flow.read("0", Read.OF_ANOTHER_ANSWER.name)
        worker.run()
        flow.restart()
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
        worker.run()
        assertEquals("close 0", events.last())
        flow.read("0")
        // Given up while a picture is read: what it brings is another reading's.
        flow.restart()
        worker.run()
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
        flow.read("0", "1", "2")
        worker.run()
        assertEquals(facts, flow.now.result)
        assertEquals(1, next)
    }

    @Test
    fun `leaving the page ends the question, and what is under way brings nothing`() {
        val flow = reading()
        flow.read("0", "1", "2")
        flow.end()
        worker.run()
        assertEquals(Checking(Step.START), flow.now)
        assertEquals("no picture is read, and the reader's process ends", listOf("drop 0", "drop 1", "drop 2", "close 0"), events)
        assertEquals(listOf("START", null, null), flow.saved().take(3))
        assertEquals(0, (flow.saved()[3] as ByteArray).size)
    }

    /** ADR 0071, unit 2a: the question and the codes already read outlive the page's being drawn anew and Android's closing the app. */
    @Test
    fun `the question and the codes that were read outlive the page`() {
        val first = reading()
        first.read("0", "2")
        worker.run()
        val before = first.now
        val back = again(first)
        assertEquals("the digits at once", questions[0] to Step.READ, back.now.question to back.now.step)
        assertEquals("closed again before they were read again", listOf<Byte>(0, 2), (back.saved()[3] as ByteArray).toList())
        worker.run()
        assertEquals(before.have to before.count, back.now.have to back.now.count)
        assertEquals("keep [0, 2]", events.last())
        back.read("1")
        worker.run()
        assertEquals(facts, back.now.result)
        // The digits' page is as well, with no code or with some.
        val asking = flow().apply { newQuestion() }
        assertEquals(asking.now, again(asking).now)
    }

    /** The photo that the camera hands over once the app is back is read after the codes from before it. */
    @Test
    fun `a photo that comes back with the page completes the answer`() {
        val first = reading()
        first.read("0", "1")
        worker.run()
        val back = again(first)
        back.read("2")
        worker.run()
        assertEquals(facts, back.now.result)
    }

    @Test
    fun `the thirty minutes outlive the page too`() {
        val first = reading()
        first.read("0", "1")
        worker.run()
        clock += Asked.HOLDS_MILLIS + 1
        val late = again(first)
        worker.run()
        late.read("2")
        worker.run()
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), late.now.result)
    }

    /** Nobody shows digits that no longer hold, or photographs codes for them (the review of 2026-12-31, 6). */
    @Test
    fun `digits whose time is over are taken from the page, which says so`() {
        val late = Checking(Step.RESULT, result = CheckResult.NotMade(WhyNot.TOO_LATE))
        for (step in listOf(Step.ASK, Step.READ)) {
            clock = 5_000
            val flow = flow().apply { newQuestion() }
            if (step == Step.READ) flow.toReading()
            clock += Asked.HOLDS_MILLIS
            flow.look()
            assertEquals(step, flow.now.step)
            if (step == Step.READ) {
                // What is under way is not taken from under it: the check says it itself.
                flow.read("0")
                clock += 1
                flow.look()
                assertEquals(Work.READING, flow.now.work)
                worker.run()
            } else {
                clock += 1
            }
            flow.look()
            assertEquals(late, flow.now)
            worker.run()
            assertTrue("the reader's process ends", events.last().startsWith("close"))
            assertEquals(late, again(flow).now)
            next = 0
        }
        val flow = flow()
        flow.look()
        assertEquals("before there are digits", Checking(Step.START), flow.now)
    }

    /** Android asks for the page's state on the main thread, just then too: the result was not shown yet, so the page that comes back has to bring it (the review of 2026-12-31, 1). */
    @Test
    fun `a page that ended as its answer was checked still brings the result`() {
        val saved = mutableListOf<ArrayList<Any?>>()
        said = facts.copy(deviceLocked = false)
        val first = reading()
        onChecked = { thread { saved += first.saved() }.join(5_000) }
        first.read("0", "1", "2")
        worker.run()
        onChecked = {}
        assertEquals("READ", saved.single().first())
        val back = flow().apply { restore(saved.single()) }
        worker.run()
        assertEquals(said, back.now.result)
    }

    @Test
    fun `a page that ended while the answer was checked checks it again`() {
        val first = reading()
        first.read("0", "1")
        worker.run()
        val saved = first.saved().also { it[3] = byteArrayOf(0, 1, 2) }
        val back = flow().apply { restore(saved) }
        worker.run()
        assertEquals(facts, back.now.result)
    }

    @Test
    fun `a result outlives the page, and is held to its bounds again`() {
        for (result in listOf(facts, CheckResult.NotMade(WhyNot.OTHER_ROOT, LocalDate.of(2026, 12, 30)), CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = 2))) {
            said = result
            next = 0
            val first = reading()
            first.read("0", "1", "2")
            worker.run()
            assertEquals(Checking(Step.RESULT, result = result), again(first).now)
        }
        val test = reading().apply {
            said = facts.copy(test = true)
            read("0", "1", "2")
        }
        worker.run()
        assertEquals("a release build is not told of a test phone by its own state either", Checking(Step.START), again(test).now)
    }

    @Test
    fun `a state of any other shape begins at the first page`() {
        val saved = reading().saved()
        for (odd in listOf(
            emptyList(), listOf<Any?>(null), listOf("READ"), listOf("NOWHERE") + saved.drop(1), listOf("READ", "1234") + saved.drop(2), listOf("READ", 7) + saved.drop(2),
            saved.take(2), saved.take(2) + "now" + saved.drop(3), listOf("RESULT", null, null, null, null), listOf("RESULT", null, null, null, ByteArray(9)),
        )) {
            val flow = flow().apply { restore(odd) }
            worker.run()
            assertEquals("$odd", Checking(Step.START), flow.now)
        }
        // Without the codes the digits are still there.
        val flow = flow().apply { restore(saved.take(3)) }
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
    }

    /** ADR 0071, unit 2b: the live camera reads what pictures did, and the answer is checked as soon as nothing of it is missing. */
    @Test
    fun `the live camera reads the codes, and goes off with the last one`() {
        val flow = scanning()
        assertEquals(Checking(Step.SCAN, questions[0]), flow.now)
        flow.see("NO_CODE", "1")
        assertEquals(Checking(Step.SCAN, questions[0], 1, 3, aim = PictureRead.Code(Read.NEW, 1, 3)), flow.now)
        clock += Aiming.WORDS_MS
        flow.see("1")
        assertEquals("the frames are no pictures, of which each is told", Checking(Step.SCAN, questions[0], 1, 3, aim = PictureRead.Code(Read.KNOWN, 1, 3)), flow.now)
        flow.see("0")
        var step: Step? = null
        onChecked = { step = flow.now.step }
        events.clear()
        flow.see("2")
        assertEquals("the camera is off while the answer is checked", Step.READ, step)
        assertEquals(Checking(Step.RESULT, result = facts), flow.now)
        assertEquals("the memory is free before the check, which takes its time", listOf("read 2", "done 2", "check", "close 0"), events)
        flow.see("2")
        assertEquals(listOf("done 2"), events.drop(4))
    }

    @Test
    fun `codes from pictures and from the camera are one answer`() {
        val flow = reading()
        flow.read("0")
        flow.toScan()
        assertEquals("a picture is read just now", Step.READ, flow.now.step)
        worker.run()
        flow.toScan()
        assertEquals(Checking(Step.SCAN, questions[0], 1, 3), flow.now)
        flow.see("1")
        flow.read("2")
        assertEquals("no picture is taken by the camera's page", "drop 2", events.last())
        flow.endScan()
        assertEquals(Checking(Step.READ, questions[0], 2, 3), flow.now)
        flow.see("2")
        assertEquals("and no frame by the page of the pictures", "done 2", events.last())
        flow.read("2")
        worker.run()
        assertEquals(facts, flow.now.result)
    }

    /** The one way to the camera is a tap, from the page that reads; and it is not there where nothing is asked. */
    @Test
    fun `the camera is on from the page that reads alone`() {
        val flow = flow()
        flow.toScan()
        assertEquals(Checking(Step.START), flow.now)
        flow.newQuestion()
        flow.toScan()
        assertEquals(Step.ASK, flow.now.step)
        flow.toReading()
        flow.toScan()
        flow.toQuestion()
        flow.toReading()
        assertEquals("out of it there is one way", Step.SCAN, flow.now.step)
        flow.see("0", "1", "2")
        flow.toScan()
        flow.endScan(Off.NO_CAMERA)
        assertEquals(Checking(Step.RESULT, result = facts), flow.now)
    }

    @Test
    fun `a page that comes back does not turn the camera on, and has its codes`() {
        val first = scanning()
        first.see("0", "2")
        assertEquals("READ", first.saved().first())
        val back = again(first)
        worker.run()
        assertEquals(Checking(Step.READ, questions[0], 2, 3, back.now.reads), back.now)
    }

    @Test
    fun `a frame that ends the reader ends the scan, and costs the codes only where two readers ended of it`() {
        for (failure in listOf(PictureFailure.TOO_SLOW, PictureFailure.STOPPED)) for (twice in listOf("", " twice")) {
            val flow = scanning()
            flow.see("0", failure.name + twice)
            val lost = twice.isNotEmpty()
            assertEquals(Checking(Step.READ, questions[0], if (lost) 0 else 1, if (lost) 0 else 3, lost = lost, off = Off.STOPPED), flow.now)
            assertEquals("done $failure$twice", events.last { it.startsWith("done") })
            events.clear()
            flow.toScan()
            assertEquals("said until the camera is on again", null to false, flow.now.off to flow.now.lost)
            flow.see("1", "2")
            assertEquals(lost, flow.now.result == null)
            worker.run()
            next = 0
        }
    }

    /** Nothing was seen of such a frame, so nobody is told that there is no code in it (the review of 2027-01-01, 4). */
    @Test
    fun `a frame that could not be looked at ends the scan, and every other goes on with it`() {
        for (failure in PictureFailure.entries) {
            val flow = scanning()
            flow.see("0", failure.name)
            val looked = failure in listOf(PictureFailure.NO_CODE, PictureFailure.TOO_SMALL, PictureFailure.NOT_STEADY)
            assertEquals("$failure", if (looked) Step.SCAN to null else Step.READ to Off.STOPPED, flow.now.step to flow.now.off)
            assertEquals("$failure", 1, flow.now.have)
            next = 0
        }
    }

    /** When the camera's permission may go: never while a picker or a camera app may be over the page, and always once nothing is left to read. */
    @Test
    fun `the check is over for the camera before the digits, with the last code and with their time`() {
        val flow = flow()
        assertTrue(flow.isOver)
        flow.newQuestion()
        assertEquals("the digits are shown", false, flow.isOver)
        flow.toReading()
        assertEquals(false, flow.isOver)
        flow.read("0")
        assertEquals("a picture is read", false, flow.isOver)
        worker.run()
        flow.toScan()
        assertEquals(false, flow.isOver)
        var over: Boolean? = null
        onChecked = { over = flow.isOver }
        flow.see("1", "2")
        assertEquals("the answer is checked", true, over)
        assertTrue("a result", flow.isOver)
        next = 0
        val late = reading()
        clock += Asked.HOLDS_MILLIS + 1
        assertTrue("digits that hold no more, before the page says so", late.isOver && late.now.step == Step.READ)
        late.end()
        assertTrue(late.isOver)
    }

    @Test
    fun `a reader that breaks ends the scan, and leaves the codes`() {
        val flow = scanning()
        flow.see("0", "no number")
        assertEquals(Checking(Step.READ, questions[0], 1, 3, off = Off.STOPPED), flow.now)
        assertEquals("done no number", events.last { it.startsWith("done") })
    }

    @Test
    fun `reading anew with the camera on goes on with it`() {
        val flow = scanning()
        flow.see("0", Read.OF_ANOTHER_ANSWER.name)
        frames += "1"
        flow.frame(Frame(memory, frames.lastIndex, 1, 1)) { events += "done" }
        flow.restart()
        worker.run()
        assertEquals("what was under way is let go, unread", listOf("done", "close 0"), events.takeLast(2))
        assertEquals(Checking(Step.SCAN, questions[0]), flow.now)
        flow.see("0", "1", "2")
        assertEquals(facts, flow.now.result)
        assertEquals(1, next)
    }

    /** The screen stays on while the camera is: a phone that was put down must not go on with both. */
    @Test
    fun `the camera goes off where nothing new is read for three minutes, and with the digits' time`() {
        val flow = scanning()
        clock += CheckingFlow.SCANS_MS - 1
        flow.see("NO_CODE", "0")
        clock += CheckingFlow.SCANS_MS - 1
        flow.see("0", "NOT_STEADY")
        flow.look()
        assertEquals("something new came meanwhile", Step.SCAN, flow.now.step)
        clock += 1
        flow.look()
        assertEquals(Checking(Step.READ, questions[0], 1, 3, off = Off.IDLE), flow.now)
        flow.read("1")
        assertEquals("said until something else is read", null, flow.now.off)
        worker.run()
        flow.toScan()
        flow.look()
        assertEquals("anew from each beginning", Step.SCAN, flow.now.step)
        clock += Asked.HOLDS_MILLIS
        flow.look()
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), flow.now.result)
    }

    @Test
    fun `why the camera went off is told, and not where the user turned it off`() {
        val flow = scanning()
        flow.endScan(Off.NO_CAMERA)
        assertEquals(Checking(Step.READ, questions[0], off = Off.NO_CAMERA), flow.now)
        flow.endScan()
        assertEquals("it is off already", Off.NO_CAMERA, flow.now.off)
        flow.toQuestion()
        flow.toReading()
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
        flow.toScan()
        flow.see("NO_CODE")
        flow.endScan()
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
    }

    @Test
    fun `the page is left while a frame is read`() {
        val flow = scanning()
        frames += "0"
        flow.frame(Frame(memory, frames.lastIndex, 1, 1)) { events += "done" }
        flow.end()
        worker.run()
        assertEquals(Checking(Step.START), flow.now)
        assertEquals(listOf("done", "close 0"), events)
    }

    @Test
    fun `new digits are other ones`() {
        val flow = reading()
        flow.read("0")
        worker.run()
        flow.newQuestion()
        assertEquals(Checking(Step.ASK, questions[1]), flow.now)
        assertNotEquals(questions[0], questions[1])
        worker.run()
        assertTrue("close 0" in events)
        assertArrayEquals(ByteArray(0), flow.saved()[3] as ByteArray)
    }
}
