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
import org.visadahyu.datapavan.network.outside.countsHigh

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
        assertEquals(OutsideWords.App.BETWEEN, OutsideWords.app(line(Ways(1_000, 0), some), high = false))
        assertEquals("two bounds of what is counted too high are both about", OutsideWords.App.BETWEEN_ABOUT, OutsideWords.app(line(Ways(1_000, 0), some), high = true))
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

    /** As Android writes a size: 1,000 to the unit from 900 of the one before on, three digits of it or two decimals. */
    private fun written(bytes: Long): Double {
        var (size, unit) = bytes.toDouble() to 1.0
        while (size > 900) {
            size /= 1_000
            unit *= 1_000
        }
        return "%.${if (size < 100 && unit > 1) 2 else 0}f".format(java.util.Locale.ROOT, size).toDouble() * unit
    }

    @Test
    fun atLeastIsNeverWrittenAsMore() {
        for (bytes in listOf(0L, 7, 899, 900, 901, 949, 956, 999, 1_000, 1_006, 1_239, 12_349, 99_996, 149_600, 899_999, 956_000, 999_999, 1_499_999, 987_654_321, 5_555_555_555_555)) {
            val said = written(OutsideWords.atLeast(bytes))
            assertTrue("$bytes is written as $said", said <= bytes * (1 + 1e-9) && said >= bytes * 0.98)
        }
        assertTrue("Android's writing alone says more", written(149_600) > 149_600 && written(999) > 999)
    }

    /** "Now" opened for one app: its line, also where the user left out another app of its number, which Android leaves out with it. */
    @Test
    fun aScreenOfOneAppHasTheLineOfItsNumber() {
        val line = line(Ways(), null)
        assertTrue(OutsideWords.shown(line, emptyList(), null))
        assertTrue("before its names are read", OutsideWords.shown(line, emptyList(), "app"))
        assertTrue(OutsideWords.shown(line, listOf("app", "its twin"), "its twin"))
        assertFalse(OutsideWords.shown(line, listOf("app", "its twin"), "another"))
    }

    /** Beside apps left out, which used the network all the same, "Now" says of no window that no app did; the screen has both sentences from here alone. */
    @Test
    fun besideAppsLeftOutNothingIsSaidOfEveryApp() {
        assertEquals(R.string.now_empty, OutsideWords.empty(outside = false))
        assertEquals(R.string.now_empty_carried, OutsideWords.empty(outside = true))
        val screen = java.io.File("src/main/java/org/visadahyu/datapavan/network/ui/NowScreen.kt").readText()
        assertFalse("R.string.now_empty" in screen)
        // The line of the time while the screen was off goes by the rule of the notification and the tile (NowRowsTest, SummaryTest).
        assertTrue("val outside = outsideLines(view).isNotEmpty() || (snapshot != null && NowRows.outside(snapshot, window, view.outsideUntil))" in screen)
        assertTrue("OutsideWords.empty(outside)" in screen && "NowRows.offLine(it, Owners.asks, view.outsideUntil)" in screen)
    }

    @Test
    fun anOldKernelsCountOfSentBytesIsAbout() {
        assertTrue("the lab's A40", countsHigh(30, "4.4.177-25902526"))
        assertTrue("a phone of Android 8 with Android 10", countsHigh(29, "4.9.112-perf+"))
        assertTrue("and Android 11 with a kernel of 4.9", countsHigh(30, "4.9.190"))
        assertTrue("any kernel before 4", countsHigh(31, "3.18.140"))
        assertFalse(countsHigh(31, "4.9.227"))
        assertTrue(countsHigh(31, "4.4.302"))
        assertFalse(countsHigh(29, "4.14.117"))
        assertFalse(countsHigh(30, "5.4.61"))
        assertFalse(countsHigh(30, null))
    }

    @Test
    fun theLimitSaysAndroidsPartOnlyWhereItIsAndroids() {
        assertTrue(R.string.cannot_see_around_old in OutsideWords.limits(30))
        assertTrue(R.string.cannot_see_around in OutsideWords.limits(31))
        assertFalse(R.string.cannot_see_around_old in OutsideWords.limits(31))
    }
}
