package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class AskedTest {
    private var clock = 5_000L
    private val question = Question.ask()
    private val facts = CheckResult.Facts(
        AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa", bootHash = null, osVersion = null, osPatchLevel = null,
        vendorPatchLevel = null, bootPatchLevel = null, model = null, withdrawnKeysOf = null, test = false,
    )
    private val asked = Asked(question) { clock }

    @Test
    fun aQuestionTakesOneAnswer() {
        val seen = mutableListOf<Question>()
        assertSame(facts, asked.take { facts.also { _ -> seen += it } })
        // The same answer twice, and any other after the first.
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), asked.take { facts.also { _ -> seen += it } })
        assertEquals(listOf(question), seen)
    }

    @Test
    fun anAnswerThatWasNotTakenLeavesTheQuestionOpen() {
        val refused = CheckResult.NotMade(WhyNot.ANOTHER_QUESTION)
        assertSame(refused, asked.take { refused })
        assertSame(facts, asked.take { facts })
    }

    /** What a hostile answer can do to the process that reads it: no result, a reason of its own, and the question still open. */
    @Test
    fun aReaderThatStopsIsNoResult() {
        assertEquals(CheckResult.NotMade(WhyNot.READER_STOPPED), asked.take { throw IOException("the reader's process ended") })
        assertEquals(CheckResult.NotMade(WhyNot.READER_STOPPED), asked.take { throw IllegalStateException() })
        assertSame(facts, asked.take { facts })
    }

    @Test
    fun aQuestionHoldsForThirtyMinutes() {
        clock += 30 * 60 * 1000L
        assertSame(facts, Asked(question) { clock }.take { facts })
        val refused = CheckResult.NotMade(WhyNot.UNREADABLE)
        assertSame(refused, asked.take { refused })
        clock += 1
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), asked.take { facts })
    }

    /** A page that is drawn anew asks the same question: it gains no time by it, and no second answer. */
    @Test
    fun aQuestionThatIsAskedAgainIsTheSame() {
        val since = asked.since
        fun again() = Asked(question, { clock }, since, asked.isAnswered)
        clock += Asked.HOLDS_MILLIS
        assertSame(facts, again().take { facts })
        clock += 1
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), again().take { facts })
        // The phone was started anew since: its clock begins again, and says nothing of the time that went by.
        clock = since - 1
        assertEquals(CheckResult.NotMade(WhyNot.TOO_LATE), again().take { facts })
        clock = since
        assertSame(facts, asked.take { facts })
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), again().take { facts })
    }
}
