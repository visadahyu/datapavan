package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.verifier.Checked.Step
import java.security.KeyStoreException
import java.util.Random
import java.util.concurrent.Executor

/** Runs what it is given when [run] says so, so that a test sees the page meanwhile. */
internal class Later : Executor {
    private val waiting = ArrayDeque<Runnable>()

    override fun execute(work: Runnable) {
        waiting += work
    }

    fun run() {
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
    }
}

/** The page of the phone that is checked: every state it can be in, and what outlives it. */
class CheckedFlowTest {
    private val question = MadeStatements.QUESTION
    private val answer = ByteArray(1_500).also(Random(1)::nextBytes)
    private val worker = Later()
    private val asked = mutableListOf<Question>()
    private val dropped = mutableListOf<String>()
    private var answered: () -> Answered = { Answered.Answer(answer) }
    private var read: QuestionReading.Read = QuestionReading.Read.Whole(question)

    private fun flow(saved: String? = null, held: Boolean = false) = CheckedFlow<String>({ read }, { asked += it; answered() }, worker, { held }, saved)
    private fun picture(name: String = "photo", open: () -> String? = { name }) = Picture({ dropped += name }, open)
    private val CheckedFlow<*>.step get() = state.value.step

    @Test
    fun `from the yes over the digits to the codes and the end`() {
        val flow = flow()
        assertEquals(Checked(Step.BEFORE), flow.state.value)
        // Nothing is asked of the hardware before the yes.
        flow.answer(question)
        flow.picture(picture())
        worker.run()
        assertEquals(Step.BEFORE to emptyList<Question>(), flow.step to asked)
        assertEquals(listOf("photo"), dropped)
        flow.goOn()
        assertEquals(Checked(Step.DIGITS), flow.state.value)
        flow.answer(question)
        assertEquals(Checked(Step.MAKING), flow.state.value)
        worker.run()
        assertEquals(Step.CODES to listOf(question), flow.step to asked)
        assertEquals(3, flow.state.value.codes?.count)
        flow.done()
        assertEquals(Checked(Step.AFTER), flow.state.value)
        // Each step is left by its own way alone.
        flow.goOn()
        flow.again()
        flow.done()
        flow.answer(question)
        worker.run()
        assertEquals(Checked(Step.AFTER) to 1, flow.state.value to asked.size)
    }

    @Test
    fun `the digits come from a picture too, and one that gives none says why`() {
        val flow = flow().apply { goOn() }
        for (why in PictureFailure.entries) {
            read = QuestionReading.Read.Failed(why)
            flow.picture(picture())
            assertEquals(Checked(Step.DIGITS, reading = true), flow.state.value)
            // One at a time: a second one is let go.
            flow.picture(picture("second"))
            worker.run()
            assertEquals(Checked(Step.DIGITS, said = why), flow.state.value)
        }
        assertEquals(PictureFailure.entries.map { "second" }, dropped)
        flow.picture(picture { null })
        worker.run()
        assertEquals(PictureFailure.NOT_A_PICTURE, flow.state.value.said)
        flow.picture(picture { throw SecurityException("gone") })
        worker.run()
        assertEquals(Checked(Step.DIGITS, said = PictureFailure.NOT_A_PICTURE), flow.state.value)
        read = QuestionReading.Read.Whole(question)
        flow.picture(picture())
        worker.run()
        assertEquals(Step.CODES to listOf(question), flow.step to asked)
    }

    @Test
    fun `each reason for no answer has a way on, to the same digits`() {
        val flow = flow().apply { goOn() }
        flow.answer(question)
        for (why in IntegrityFailure.entries) {
            answered = { Answered.NotMade(why) }
            worker.run()
            assertEquals(Checked(Step.NO_ANSWER, why = why), flow.state.value)
            flow.again()
            assertEquals(Step.MAKING, flow.step)
        }
        // A keystore that throws, and an answer that fits into no codes, are failures like any other.
        answered = { throw KeyStoreException("keystore") }
        worker.run()
        assertEquals(Checked(Step.NO_ANSWER, why = IntegrityFailure.FAILED), flow.state.value)
        flow.again()
        answered = { Answered.Answer(ByteArray(0)) }
        worker.run()
        assertEquals(Checked(Step.NO_ANSWER, why = IntegrityFailure.FAILED), flow.state.value)
        flow.again()
        answered = { Answered.Answer(answer) }
        worker.run()
        assertEquals(Step.CODES, flow.step)
        assertEquals(setOf(question), asked.toSet())
    }

    /** Whatever the hardware or a picture brings once the page was left finds no page to stand on. */
    @Test
    fun `leaving the page ends the answer`() {
        val flow = flow().apply { goOn() }
        flow.answer(question)
        worker.run()
        assertEquals(Step.CODES, flow.step)
        flow.end()
        assertEquals(Checked(Step.BEFORE), flow.state.value)
        // Left while the answer was made: it may come, and is not shown.
        answered = {
            flow.end()
            Answered.Answer(answer)
        }
        flow.goOn()
        flow.answer(question)
        worker.run()
        assertEquals(Checked(Step.BEFORE), flow.state.value)
        // Left before the hardware was asked: it is not asked any more.
        val before = asked.size
        flow.goOn()
        flow.answer(question)
        flow.end()
        worker.run()
        assertEquals(before, asked.size)
        // Left while a picture waited: it is let go unread.
        flow.goOn()
        flow.picture(picture("unread") { throw AssertionError("read") })
        flow.end()
        worker.run()
        assertEquals(listOf("unread"), dropped)
        assertEquals(Checked(Step.BEFORE), flow.state.value)
    }

    @Test
    fun `nothing outlives the page but its step`() {
        val flow = flow()
        val seen = linkedMapOf<String, String>()
        fun save(state: String) = flow.saved().also { seen[state] = it }
        save("before")
        flow.goOn()
        save("digits")
        flow.answer(question)
        save("making")
        answered = { Answered.NotMade(IntegrityFailure.KEYS_REFUSED) }
        worker.run()
        save("no answer")
        answered = { Answered.Answer(answer) }
        flow.again()
        worker.run()
        save("codes")
        flow.done()
        save("after")
        // These words and no others: no digit, no code, nothing of the answer.
        assertEquals(
            mapOf("before" to "BEFORE", "digits" to "DIGITS", "making" to "ENDED", "no answer" to "NO_ANSWER KEYS_REFUSED", "codes" to "ENDED", "after" to "AFTER"), seen.toMap(),
        )
        val back = seen.mapValues { flow(it.value).state.value }
        assertEquals(
            mapOf(
                "before" to Checked(Step.BEFORE), "digits" to Checked(Step.DIGITS), "making" to Checked(Step.DIGITS, ended = true),
                "no answer" to Checked(Step.NO_ANSWER, why = IntegrityFailure.KEYS_REFUSED), "codes" to Checked(Step.DIGITS, ended = true), "after" to Checked(Step.AFTER),
            ),
            back,
        )
        // Another try has no digits any more, and asks for them.
        val again = flow("NO_ANSWER KEYS_REFUSED")
        again.again()
        assertEquals(Checked(Step.DIGITS), again.state.value)
        for (odd in listOf(null, "", "CODES", "MAKING", "something else")) assertEquals("$odd", Checked(Step.BEFORE), flow(odd).state.value)
        assertEquals(Checked(Step.DIGITS), flow("NO_ANSWER no such reason").state.value)
    }

    @Test
    fun `the codes turn over until one is held, and a step holds`() {
        val codes = requireNotNull(ShownCodes.of(answer, held = false))
        fun places(steps: Int, step: ShownCodes.() -> ShownCodes) = generateSequence(codes, step).take(steps).map { it.at }.toList()
        assertEquals(listOf(0, 1, 2, 0, 1), places(5) { later() })
        assertEquals(listOf(0, 1, 2, 0), places(4) { next() })
        val held = codes.later().hold(true)
        assertEquals(1 to 1, held.at to held.later().at)
        assertTrue(codes.next().held)
        assertEquals("a step from one that is held", 2, held.next().at)
        val freed = held.hold(false).later()
        assertEquals(2 to false, freed.at to freed.held)
        // Each place has a picture of its own, the one that the count says.
        val drawn = requireNotNull(DrawnCodes.of(answer, DrawnCodes.Size.MEDIUM)).map { it.pixels(1).first.toList() }
        assertEquals(drawn, generateSequence(codes) { it.next() }.take(3).map { it.code.pixels(1).first.toList() }.toList())
        assertNotEquals(drawn[0], drawn[1])
    }

    @Test
    fun `larger codes are more of them, from the first on, and back`() {
        val codes = requireNotNull(ShownCodes.of(answer, held = false)).next()
        assertTrue(codes.hasLarger)
        val larger = codes.resized(DrawnCodes.Size.LARGE)
        assertEquals(Triple(4, 0, true), Triple(larger.count, larger.at, larger.held))
        assertEquals(DrawnCodes.Size.LARGE, larger.size)
        assertEquals(3 to 0, larger.next().resized(DrawnCodes.Size.MEDIUM).let { it.count to it.at })
        // The longest answers have none, and the button would do nothing.
        val longest = requireNotNull(ShownCodes.of(ByteArray(AnswerCodes.LONGEST), held = false))
        assertFalse(longest.hasLarger)
        assertEquals(DrawnCodes.Size.MEDIUM, longest.resized(DrawnCodes.Size.LARGE).size)
        assertNull(ShownCodes.of(ByteArray(0), held = false))
        assertNull(ShownCodes.of(ByteArray(AnswerCodes.LONGEST + 1), held = false))
    }

    @Test
    fun `the codes stand still from the start for whoever asked the phone for that`() {
        for (held in listOf(true, false)) {
            val flow = flow(held = held).apply { goOn() }
            flow.answer(question)
            worker.run()
            assertEquals(held, flow.state.value.codes?.held)
            flow.codes { later() }
            assertEquals(if (held) 0 else 1, flow.state.value.codes?.at)
        }
        // Without codes there is nothing to turn over.
        flow().let { it.codes { next() }; assertEquals(Checked(Step.BEFORE), it.state.value) }
    }
}
