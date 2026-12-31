package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes.Read
import org.visadahyu.datapavan.verifier.Checking.Step
import org.visadahyu.datapavan.verifier.Checking.Work
import java.time.LocalDate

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

    /** A reader's process of an answer of three codes, whose pictures are their numbers, or the name of a failure. */
    private inner class Reader(private val asked: Asked) : CodesReader<String> {
        private val number = readers++
        private val held = sortedSetOf<Int>()

        override fun add(picture: String): PictureRead {
            events += "read $picture"
            PictureFailure.entries.firstOrNull { it.name == picture }?.let {
                if (it.losesCodes) held.clear()
                return PictureRead.Failed(it)
            }
            Read.entries.firstOrNull { it.name == picture }?.let {
                if (it == Read.DO_NOT_FIT) held.clear()
                return PictureRead.Code(it, held.size, if (held.isEmpty()) 0 else 3)
            }
            return code(picture.toInt())
        }

        private fun code(at: Int) = held.add(at).let { PictureRead.Code(if (it) Read.NEW else Read.KNOWN, held.size, 3) }

        override fun kept(): ByteArray = held.map { it.toByte() }.toByteArray()

        override fun keep(kept: ByteArray): PictureRead {
            events += "keep ${kept.toList()}"
            return kept.map { code(it.toInt()) }.last()
        }

        override fun result(): CheckResult {
            events += "check"
            return asked.take { said }
        }

        override fun close() {
            events += "close $number"
        }
    }

    private val questions = listOf(MadeStatements.QUESTION, Question.ask(), Question.ask())
    private var next = 0

    private fun flow() = CheckingFlow<String>(
        { Asked(questions[next++], { clock }) }, { question, since, answered -> Asked(question, { clock }, since, answered) }, { Reader(it) },
        { ResultRecord.decode(it, testAnswersCount = false) }, worker,
    )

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
    fun `what a picture came to is said, and costs the codes only where the reader ended`() {
        for (failure in PictureFailure.entries) {
            val flow = reading()
            flow.read("0", failure.name)
            worker.run()
            val have = if (failure.losesCodes) 0 else 1
            assertEquals("$failure", have to (if (failure.losesCodes) 0 else 3), flow.now.have to flow.now.count)
            assertEquals(PictureRead.Failed(failure), flow.now.reads.last())
            assertEquals(null, flow.now.work)
            // What Android keeps for the page says the same as the page.
            assertEquals("$failure", have, (flow.saved()[4] as ByteArray).size)
            next = 0
        }
        val flow = reading()
        flow.read("0", Read.DO_NOT_FIT.name)
        worker.run()
        assertEquals(0 to 0, flow.now.have to flow.now.count)
        assertEquals(0, (flow.saved()[4] as ByteArray).size)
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
        assertEquals(listOf("START", null, null, null), flow.saved().take(4))
        assertEquals(0, (flow.saved()[4] as ByteArray).size)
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
        assertEquals("closed again before they were read again", listOf<Byte>(0, 2), (back.saved()[4] as ByteArray).toList())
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
    fun `the thirty minutes and the one answer outlive the page too`() {
        val first = reading()
        first.read("0", "1")
        worker.run()
        clock += Asked.HOLDS_MILLIS + 1
        val late = again(first)
        worker.run()
        late.read("2")
        worker.run()
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), late.now.result)
        // One that had its answer has none left, whatever the page says: a state between the check and its result.
        clock = 5_000
        val answered = first.saved().also { it[3] = true }
        val again = flow().apply { restore(answered) }
        worker.run()
        again.read("2")
        worker.run()
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), again.now.result)
    }

    @Test
    fun `a page that ended while the answer was checked checks it again`() {
        val first = reading()
        first.read("0", "1")
        worker.run()
        val saved = first.saved().also { it[4] = byteArrayOf(0, 1, 2) }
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
            saved.take(2), saved.take(3), saved.take(2) + "now" + saved.drop(3), listOf("RESULT", null, null, null, null, null), listOf("RESULT", null, null, null, null, ByteArray(9)),
        )) {
            val flow = flow().apply { restore(odd) }
            worker.run()
            assertEquals("$odd", Checking(Step.START), flow.now)
        }
        // Without the codes the digits are still there.
        val flow = flow().apply { restore(saved.take(4)) }
        assertEquals(Checking(Step.READ, questions[0]), flow.now)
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
        assertArrayEquals(ByteArray(0), flow.saved()[4] as ByteArray)
    }
}
