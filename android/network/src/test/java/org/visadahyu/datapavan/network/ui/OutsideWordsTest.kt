package org.visadahyu.datapavan.network.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.Stretches.Moved
import org.visadahyu.datapavan.network.outside.LeftOutLine
import org.visadahyu.datapavan.network.outside.Ways

/** Which words "Now" has for what went outside the tunnel (BH4). */
class OutsideWordsTest {
    private fun line(least: Ways, most: Ways?, to: Long? = 9) = LeftOutLine(10_001, listOf("app"), 1, to, least, most)

    @Test
    fun anAppLeftOutHasTheWordsOfWhatIsProven() {
        val some = Ways(1_000, 1_000)
        assertEquals(OutsideWords.App.WAITS, OutsideWords.app(line(Ways(), null, null), high = false))
        assertEquals(OutsideWords.App.NONE, OutsideWords.app(line(Ways(), Ways()), high = true))
        assertEquals(OutsideWords.App.COUNTED, OutsideWords.app(line(some, some), high = false))
        assertEquals(OutsideWords.App.ABOUT, OutsideWords.app(line(some, some), high = true))
        assertEquals(OutsideWords.App.BETWEEN, OutsideWords.app(line(Ways(1_000, 0), some), high = true))
        assertEquals("one text for two cases", OutsideWords.App.entries.size, OutsideWords.App.entries.map { it.text }.toSet().size)
    }

    @Test
    fun aStretchSaysNeverThatNothingMoved() {
        assertNull("not known yet", OutsideWords.stretch(null))
        assertEquals(R.string.now_stretch_moved_unknown, OutsideWords.stretch(Moved(null)))
        assertEquals(R.string.now_stretch_moved_unknown, OutsideWords.stretch(Moved(Ways())))
        assertEquals(R.string.now_stretch_moved, OutsideWords.stretch(Moved(Ways(1, 1))))
        assertEquals("never \"at least 0 B\"", R.string.now_stretch_received, OutsideWords.stretch(Moved(Ways(1, 0))))
        assertEquals(R.string.now_stretch_sent, OutsideWords.stretch(Moved(Ways(0, 1))))
    }

    @Test
    fun anOldKernelsCountOfSentBytesIsAbout() {
        assertTrue("the lab's A40", OutsideWords.countsHigh(30, "4.4.177-25902526"))
        assertTrue("a phone of Android 8 with Android 10", OutsideWords.countsHigh(29, "4.9.112-perf+"))
        assertTrue("and Android 11 with a kernel of 4.9", OutsideWords.countsHigh(30, "4.9.190"))
        assertTrue("any kernel before 4", OutsideWords.countsHigh(31, "3.18.140"))
        assertFalse(OutsideWords.countsHigh(31, "4.9.227"))
        assertTrue(OutsideWords.countsHigh(31, "4.4.302"))
        assertFalse(OutsideWords.countsHigh(29, "4.14.117"))
        assertFalse(OutsideWords.countsHigh(30, "5.4.61"))
        assertFalse(OutsideWords.countsHigh(30, null))
    }

    @Test
    fun theLimitSaysAndroidsPartOnlyWhereItIsAndroids() {
        assertTrue(R.string.cannot_see_around_old in OutsideWords.limits(30))
        assertTrue(R.string.cannot_see_around in OutsideWords.limits(31))
        assertFalse(R.string.cannot_see_around_old in OutsideWords.limits(31))
    }
}
