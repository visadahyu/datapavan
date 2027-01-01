package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.verifier.Checked.Kept
import org.visadahyu.datapavan.verifier.Checked.Step
import org.visadahyu.datapavan.verifier.Checked.Work
import java.security.KeyStoreException
import java.util.Random
import java.time.LocalDate
import java.util.concurrent.Executor

/** Runs what it is given when [run] says so, so that a test sees the page meanwhile. */
internal class Later : Executor {
    val waiting = ArrayDeque<Runnable>()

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


    /** What the keystore's side of this phone gives, each in place of a real one: who is known, and what comes of each way. */
    private var known: Recognisers.Whether = Recognisers.Whether.No
    private var pairs: List<String>? = listOf("00001", "12345")
    private var forgets = true
    private val calls = mutableListOf<String>()
    private val answers = object : Answers {
        private fun answer(call: String, question: Question): Answered {
            calls += call
            asked += question
            return answered()
        }

        override fun forNowOnly(question: Question) = answer("for now", question)
        override fun known(pair: String): Recognisers.Whether = known.also { calls += "known $pair" }
        override fun first(question: Question, yes: Yes, shows: (Answered.Answer) -> Boolean) = answer("first ${yes.use()}", question)
        override fun later(question: Question) = answer("later", question)
        override fun pairs(): List<String>? = pairs
        override fun forget(pair: String): Boolean = forgets.also { calls += "forget $pair"; if (it) pairs = pairs?.minus(pair) }
        override fun forgetAll(): Boolean = forgets.also { calls += "forget all"; if (it) pairs = emptyList() }
    }
    private val typed = mutableListOf<String>()
    private val tied = { Answered.Answer(answer, isTied = true) }

    private fun flow(saved: String? = null, held: Boolean = false) = CheckedFlow<String>({ read }, { answers }, worker, { typed += it }, { held }, saved)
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
        // Whether the phone that asks can recognise this one is looked at first, and nothing is answered before that.
        assertEquals(Checked(Step.DIGITS, work = Work.LOOKING), flow.state.value)
        worker.waiting.removeFirst().run()
        assertEquals(Checked(Step.MAKING) to listOf("known 12345"), flow.state.value to calls.toList())
        worker.run()
        assertEquals(Step.CODES to listOf(question), flow.step to asked)
        assertEquals("as it comes, for now only", listOf("known 12345", "for now") to Kept.NOTHING, calls to flow.state.value.kept)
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
            assertEquals(Checked(Step.DIGITS, work = Work.READING), flow.state.value)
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
        // They go into the field, where they can be looked at and where the choice stands: a photo answers nothing by itself.
        assertEquals(Checked(Step.DIGITS, found = true) to listOf(question.digits), flow.state.value to typed.toList())
        assertEquals(emptyList<Question>(), asked)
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
        save("looking")
        worker.waiting.removeFirst().run()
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
            mapOf("before" to "BEFORE", "digits" to "DIGITS", "looking" to "DIGITS", "making" to "ENDED", "no answer" to "NO_ANSWER KEYS_REFUSED", "codes" to "ENDED", "after" to "AFTER NOTHING"), seen.toMap(),
        )
        val back = seen.mapValues { flow(it.value).state.value }
        assertEquals(
            mapOf(
                "before" to Checked(Step.BEFORE), "digits" to Checked(Step.DIGITS), "looking" to Checked(Step.DIGITS), "making" to Checked(Step.DIGITS, ended = true),
                "no answer" to Checked(Step.NO_ANSWER, why = IntegrityFailure.KEYS_REFUSED), "codes" to Checked(Step.DIGITS, ended = true), "after" to Checked(Step.AFTER),
            ),
            back,
        )
        // Another try has no digits any more, and asks for them.
        val again = flow("NO_ANSWER KEYS_REFUSED")
        again.again()
        assertEquals(Checked(Step.DIGITS), again.state.value)
        for (odd in listOf(null, "", "CODES", "MAKING", "AFTER", "AFTER something", "KNOWN", "CHOICE", "LIST", "something else")) assertEquals("$odd", Checked(Step.BEFORE), flow(odd).state.value)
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

    private fun atDigits() = flow().apply { goOn() }

    /** ADR 0071, decision 5: nothing but the page that says what it is makes a lasting key, and a tap on it is for one answer. */
    @Test
    fun `a phone is let recognise this one by the yes of its page alone`() {
        answered = tied
        val flow = atDigits()
        flow.recognise(Yes.given())
        flow.forNow()
        flow.asKnown()
        flow.choose()
        assertEquals("from the digits there is one way to it", Checked(Step.DIGITS), flow.state.value)
        flow.choose(question)
        worker.run()
        assertEquals(Checked(Step.CHOICE) to listOf("known 12345"), flow.state.value to calls.toList())
        assertEquals("opened, it answers nothing", emptyList<Question>(), asked)
        flow.recognise(Yes.given())
        worker.run()
        assertEquals(listOf("known 12345", "first true") to Kept.NEW_KEY, calls to flow.state.value.kept)
        flow.done()
        assertEquals(Checked(Step.AFTER, kept = Kept.NEW_KEY), flow.state.value)
        assertEquals("that this phone keeps a key is said after Android ended the page too", Checked(Step.AFTER, kept = Kept.NEW_KEY), flow(flow.saved()).state.value)
        // The same page answers for now only.
        calls.clear()
        answered = { Answered.Answer(answer) }
        val other = atDigits().apply { choose(question) }
        worker.run()
        other.forNow()
        worker.run()
        assertEquals(listOf("known 12345", "for now") to Kept.NOTHING, calls to other.state.value.kept)
    }

    /** Under "Keep nothing on this phone" the keystore's side answers for now only, whatever was asked for: then no page says that a key was kept. */
    @Test
    fun `what is kept is what the answer says and not what was asked for`() {
        answered = { Answered.Answer(answer) }
        val flow = atDigits().apply { choose(question) }
        worker.run()
        flow.recognise(Yes.given())
        worker.run()
        assertEquals(Step.CODES to Kept.NOTHING, flow.step to flow.state.value.kept)
    }

    @Test
    fun `a yes is not used again for another try`() {
        answered = { Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE) }
        val flow = atDigits().apply { choose(question) }
        worker.run()
        flow.recognise(Yes.given())
        worker.run()
        assertEquals(Step.NO_ANSWER, flow.step)
        flow.again()
        worker.run()
        assertEquals("the page with the yes, and nothing made", Checked(Step.CHOICE) to 1, flow.state.value to asked.size)
    }

    /** Else the page would say no more that the old key goes, and the yes there deletes it all the same (the review of 3b, 4). */
    @Test
    fun `another try says again that the key that there was goes`() {
        known = Recognisers.Known(null)
        answered = { Answered.NotMade(IntegrityFailure.KEYS_UNAVAILABLE) }
        val flow = atDigits().apply { answer(question) }
        worker.run()
        flow.asNew()
        flow.choose()
        repeat(2) {
            assertEquals(Checked(Step.CHOICE, kept = Kept.AS_BEFORE), flow.state.value)
            flow.recognise(Yes.given())
            worker.run()
            assertEquals(Checked(Step.NO_ANSWER, why = IntegrityFailure.KEYS_UNAVAILABLE), flow.state.value)
            flow.again()
        }
        // A phone that none could recognise is told nothing of a key that goes, also after one where there was.
        flow.back()
        known = Recognisers.Whether.No
        flow.choose(question)
        worker.run()
        flow.recognise(Yes.given())
        worker.run()
        flow.again()
        assertEquals(Checked(Step.CHOICE), flow.state.value)
    }

    /**
     * Else this phone would answer as a new one, by either way, and the other would say that it is not recognised, with a serious warning: nobody chose that (the review of 3b, 3).
     */
    @Test
    fun `a keystore that does not say who can recognise this phone stops both ways`() {
        for ((way, goesOn) in listOf<Pair<CheckedFlow<String>.() -> Unit, Step>>(Pair({ answer(question) }, Step.CODES), Pair({ choose(question) }, Step.CHOICE))) {
            for (fails in listOf(false, true)) {
                calls.clear()
                asked.clear()
                known = Recognisers.Whether.NotTold
                val flow = (if (fails) CheckedFlow<String>({ read }, { throw KeyStoreException("keystore") }, worker, {}, { false }) else flow()).apply { goOn(); way() }
                worker.run()
                assertEquals(Checked(Step.NO_ANSWER, untold = true), flow.state.value)
                flow.again()
                assertEquals("it is asked again, before anything else", Checked(Step.DIGITS, work = Work.LOOKING), flow.state.value)
                worker.run()
                assertEquals(Checked(Step.NO_ANSWER, untold = true) to emptyList<Question>(), flow.state.value to asked.toList())
                assertEquals("nothing of it is saved but that the digits are asked for", Checked(Step.DIGITS), flow(flow.saved()).state.value)
                if (fails) continue
                // It says so now: the same way goes on, and a phone that is known is named first.
                known = Recognisers.Known(null)
                flow.again()
                worker.run()
                assertEquals(Checked(Step.KNOWN, known = known as Recognisers.Known), flow.state.value)
                flow.back()
                known = Recognisers.Whether.NotTold
                flow.way()
                worker.run()
                known = Recognisers.Whether.No
                flow.again()
                worker.run()
                assertEquals(goesOn, flow.step)
            }
        }
    }

    /**
     * Whoever taps "Let it recognise this phone" and goes back before the codes are there has changed nothing: no new key, and the one that there was. Over the keystore's own side, left
     * as each key is made, and as the answer is there and not shown yet (the review of 3b, 5).
     */
    @Test
    fun `leaving before the answer is shown takes the yes back`() {
        val phone = MadeCertificates.factoryPhone(MadeCertificates.root())
        fun recognisers(keys: MadeKeystore) = Recognisers(keys, AnswerEdition.BASIC, 36, { false }, { IntegrityFailure.FAILED })
        for (isKnown in listOf(false, true)) for (leavesAt in 1..4) {
            val keys = MadeKeystore(phone)
            if (isKnown) recognisers(keys).first(question, Yes.given())
            val before = keys.aliases()
            assertEquals(if (isKnown) 1 else 0, before.size)
            keys.made.clear()
            lateinit var flow: CheckedFlow<String>
            var seen: List<String>? = null
            flow = CheckedFlow({ read }, { recognisers(keys) }, worker, {}, {
                // As the codes are drawn, which is the last moment before they stand there.
                seen = keys.aliases()
                if (leavesAt == 3) flow.end()
                false
            })
            keys.meanwhile = { if (keys.made.size == leavesAt) flow.end() }
            flow.goOn()
            if (isKnown) {
                flow.answer(question)
                worker.run()
                flow.asNew()
                flow.choose()
            } else {
                flow.choose(question)
                worker.run()
            }
            flow.recognise(Yes.given())
            worker.run()
            if (leavesAt < 4) {
                assertEquals("$isKnown $leavesAt", Checked(Step.BEFORE), flow.state.value)
                assertEquals("$isKnown $leavesAt: nothing changed", before, keys.aliases())
            } else {
                assertEquals(Checked.Kept.NEW_KEY, flow.state.value.kept)
                assertTrue("the key that there was is there until the answer is shown", requireNotNull(seen).containsAll(before))
                assertEquals("and then the new one alone", 1, keys.aliases().size)
                assertTrue(keys.aliases().none { it in before })
            }
            assertEquals("no other key was made", minOf(leavesAt, 2), keys.made.size)
        }
    }

    /** Said before anything is answered, by both ways from the digits; and each way on is a tap of its own. */
    @Test
    fun `a phone that can recognise this one is named before it is answered`() {
        known = Recognisers.Known(LocalDate.of(2026, 3, 12))
        answered = tied
        for (way in listOf<CheckedFlow<String>.() -> Unit>({ answer(question) }, { choose(question) })) {
            val flow = atDigits().apply(way)
            worker.run()
            assertEquals(Checked(Step.KNOWN, known = known as Recognisers.Known) to emptyList<Question>(), flow.state.value to asked)
            assertEquals("nothing of it outlives the page", "DIGITS", flow.saved())
        }
        val flow = atDigits().apply { answer(question) }
        worker.run()
        calls.clear()
        flow.asKnown()
        worker.run()
        assertEquals(listOf("later") to Kept.AS_BEFORE, calls to flow.state.value.kept)
        // As a new phone: for now only as it comes, and a new key over the page that says what it is.
        fun new(): CheckedFlow<String> {
            val flow = atDigits()
            flow.answer(question)
            worker.run()
            flow.asNew()
            calls.clear()
            return flow
        }
        answered = { Answered.Answer(answer) }
        val new = new()
        assertEquals(Checked(Step.AS_NEW) to emptyList<String>(), new.state.value to calls.toList())
        new.recognise(Yes.given())
        assertEquals("not without its page", Step.AS_NEW, new.step)
        new.forNow()
        worker.run()
        assertEquals(listOf("for now") to Kept.NOTHING, calls to new.state.value.kept)
        answered = tied
        val renewed = new().apply { choose() }
        assertEquals("the page says what goes", Checked(Step.CHOICE, kept = Kept.AS_BEFORE), renewed.state.value)
        renewed.recognise(Yes.given())
        worker.run()
        assertEquals(listOf("first true") to Kept.NEW_KEY, calls to renewed.state.value.kept)
    }

    /** Its key is there and does not work: this phone answers as a new one only where somebody says so. */
    @Test
    fun `a key that works no more is said, and nothing else is answered by itself`() {
        known = Recognisers.Known(null)
        answered = { Answered.NotAsKnown }
        val flow = atDigits().apply { answer(question) }
        worker.run()
        flow.asKnown()
        worker.run()
        assertEquals(Checked(Step.NOT_AS_KNOWN) to listOf("known 12345", "later"), flow.state.value to calls.toList())
        answered = tied
        flow.asKnown()
        worker.run()
        assertEquals("another try", Kept.AS_BEFORE, flow.state.value.kept)
    }

    @Test
    fun `the way back leads to the digits, and from the list to the first page`() {
        known = Recognisers.Known(null)
        val flow = atDigits()
        assertFalse("the digits have none within the check", flow.back())
        flow.answer(question)
        worker.run()
        assertTrue(flow.back())
        assertEquals(Checked(Step.DIGITS), flow.state.value)
        flow.answer(question)
        worker.run()
        flow.asNew()
        flow.choose()
        assertTrue(flow.back())
        assertEquals(Checked(Step.DIGITS), flow.state.value)
        assertFalse(flow().back())
    }

    @Test
    fun `the list tells who can recognise this phone, and forgets by a tap alone`() {
        val flow = flow()
        flow.forgetAll()
        flow.forget("12345")
        assertEquals("nothing but the list forgets", Checked(Step.BEFORE) to 0, flow.state.value to worker.waiting.size)
        flow.toList()
        assertEquals(Checked(Step.LIST, work = Work.KEYS), flow.state.value)
        worker.run()
        assertEquals(Checked(Step.LIST, pairs = listOf("00001", "12345")), flow.state.value)
        assertEquals("nothing of it is saved", "BEFORE", flow.saved())
        flow.forget("00001")
        worker.run()
        assertEquals(Checked(Step.LIST, pairs = listOf("12345")), flow.state.value)
        // What was not done is said, and the list is what there is.
        forgets = false
        flow.forgetAll()
        worker.run()
        assertEquals(Checked(Step.LIST, pairs = listOf("12345"), notDone = true), flow.state.value)
        forgets = true
        flow.forgetAll()
        worker.run()
        assertEquals(Checked(Step.LIST, pairs = emptyList()), flow.state.value)
        // A keystore that does not say is not one without any.
        pairs = null
        flow.toList()
        worker.run()
        assertEquals(Checked(Step.LIST), flow.state.value)
        assertEquals(listOf("forget 00001", "forget all", "forget all"), calls)
        assertTrue(flow.back())
        assertEquals(Checked(Step.BEFORE), flow.state.value)
    }
}
