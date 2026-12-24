package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** What a reading is known to hold (`Run.since` in lab/byte-count/check.py). */
class ProofTest {
    private val proof = Proof()

    private fun take(at: Long, wifi: Long, mobile: Long = 0, mobileFirst: Boolean = false): Long? =
        proof.take(Reading(at, at + 10, mapOf(10_001 to Ways(wifi, 0)), mapOf(10_002 to Ways(0, mobile)), mobileFirst))?.through

    @Test
    fun aReadingThatDiffersHoldsWhatCameBeforeTheOneBefore() {
        assertNull("one alone proves nothing", take(100, 5))
        assertNull("nor two that are the same", take(200, 5))
        assertEquals(200L, take(300, 6))
        assertEquals("it still holds that", 200L, take(400, 6))
        assertEquals(400L, take(500, 7))
    }

    /** Android may have counted between the two questions: then the answer to the first is still old. */
    @Test
    fun whereOnlyTheNetworkAskedSecondGrewTheNextReadingIsProven() {
        take(100, 5, 5)
        assertNull(take(200, 5, 6))
        assertEquals(100L, take(300, 5, 6))
        assertEquals("asked first, mobile data proves its own reading", 300L, take(400, 5, 7, mobileFirst = true))
        // And Wi-Fi, asked second, the next one.
        proof.forget()
        take(100, 5, 5, mobileFirst = true)
        assertNull(take(200, 6, 5, mobileFirst = true))
        assertEquals(100L, take(300, 6, 5, mobileFirst = true))
    }

    /** What was proven later stands, whichever of the two ways proved it. */
    @Test
    fun theLatestThatIsProvenStands() {
        take(100, 5, 5)
        take(200, 5, 6)
        assertEquals(200L, take(300, 6, 6))
        assertEquals("the older proof for the next reading does not take it back", 200L, take(400, 6, 6))
        assertEquals(200L, take(500, 6, 7))
        assertEquals("the newer one does", 400L, take(600, 6, 7))
    }

    @Test
    fun aCountThatFellOrWentIsNoProof() {
        take(100, 5)
        assertNull(take(200, 4))
        assertNull(proof.take(Reading(300, 310, emptyMap(), emptyMap())))
    }

    @Test
    fun forgottenItKnowsNothing() {
        take(100, 5)
        take(200, 6)
        proof.forget()
        assertNull(take(300, 7))
        assertNull(take(400, 7))
        // Nor what a reading would have proven for the next.
        take(500, 7, 1)
        proof.forget()
        assertNull(take(600, 7, 1))
        assertNull(take(700, 7, 1))
    }

    @Test
    fun theEnginesAnswerIsReadWhole() {
        val counted = Counted.parse(longArrayOf(900, -1, 5, 6, 10_001, 7, 8))
        assertEquals(Counted(900, mapOf(null to Ways(5, 6), 10_001 to Ways(7, 8))), counted)
        assertEquals(Ways(12, 14), counted.sum())
        assertEquals(Ways(), counted.of(10_002))
        assertEquals(Counted.NONE, Counted.parse(longArrayOf()))
        assertEquals("a cut answer is none", Counted.NONE, Counted.parse(longArrayOf(900, 10_001, 5)))
        assertFalse(Counted.NONE == counted)
    }
}
