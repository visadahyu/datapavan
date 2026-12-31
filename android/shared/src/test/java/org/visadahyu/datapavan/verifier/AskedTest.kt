package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AskedTest {
    private var clock = 5_000L
    private val question = Question.ask(1)
    private val answer = byteArrayOf(1, 2, 3)
    private val facts = CheckResult.Facts(
        AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa", bootHash = null, osVersion = null, osPatchLevel = null,
        vendorPatchLevel = null, bootPatchLevel = null, model = null, withdrawnKeysOf = null, test = false,
    )
    private val asked = Asked(question) { clock }

    @Test
    fun aQuestionTakesOneAnswer() {
        val seen = mutableListOf<Pair<Question, ByteArray>>()
        val check = { to: Question, bytes: ByteArray -> facts.also { seen += to to bytes } }
        assertSame(facts, asked.check(answer, check))
        // The same answer twice, and any other after the first.
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), asked.check(answer, check))
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), asked.check(byteArrayOf(4), check))
        assertEquals(listOf(question to answer), seen)
    }

    @Test
    fun anAnswerThatWasNotTakenLeavesTheQuestionOpen() {
        val refused = CheckResult.NotMade(WhyNot.ANOTHER_QUESTION)
        assertSame(refused, asked.check(byteArrayOf(9)) { _, _ -> refused })
        assertSame(facts, asked.check(answer) { _, _ -> facts })
    }

    @Test
    fun aQuestionHoldsForThirtyMinutes() {
        clock += 30 * 60 * 1000L
        assertSame(facts, Asked(question) { clock }.check(answer) { _, _ -> facts })
        val refused = CheckResult.NotMade(WhyNot.UNREADABLE)
        assertSame(refused, asked.check(answer) { _, _ -> refused })
        clock += 1
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), asked.check(answer) { _, _ -> facts })
    }
}
