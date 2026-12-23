package org.visadahyu.datapavan.network

import java.math.BigInteger
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.QuietMoment.Due

/** The tunnel's routes just after an install, in halves (ADR 0034, amended on 2026-12-22). */
class TunnelRoutesTest {
    private fun range(route: Pair<String, Int>): Pair<BigInteger, BigInteger> {
        val address = InetAddress.getByName(route.first).address
        val first = BigInteger(1, address)
        return first to first + BigInteger.TWO.pow(address.size * 8 - route.second)
    }

    @Test
    fun halvesReachWhatWholeRoutesReachAndNoneIsADefaultRoute() {
        for (bits in listOf(32, 128)) {
            fun of(routes: List<Pair<String, Int>>) =
                routes.filter { InetAddress.getByName(it.first).address.size * 8 == bits }.map(::range).sortedBy { it.first }
            val halves = of(TunnelRoutes.HALVES)
            assertEquals("IPv${if (bits == 32) 4 else 6} from its first address", of(TunnelRoutes.WHOLE).single().first, halves.first().first)
            assertEquals("to its last", of(TunnelRoutes.WHOLE).single().second, halves.last().second)
            for ((one, next) in halves.zipWithNext()) assertEquals("with no address between two", one.second, next.first)
        }
        // A default route of either version brings the filter on Android 10, and both do from 11 on.
        assertTrue(TunnelRoutes.HALVES.none { it.second == 0 })
        assertTrue(TunnelRoutes.WHOLE.all { it.second == 0 })
        assertEquals(TunnelRoutes.WHOLE, TunnelRoutes.of(whole = true))
        assertEquals(TunnelRoutes.HALVES, TunnelRoutes.of(whole = false))
    }

    @Test
    fun routesAreWholeOnceAndroidHasToldOfTheInstall() {
        val told = TunnelRoutes.TOLD_MS
        for (sdk in 29..36) {
            fun whole(had: Boolean = false, sinceInstall: Long, up: Long = 0) = TunnelRoutes.whole(sdk, had, sinceInstall, up)
            assertFalse("a return just after an update", whole(sinceInstall = 1_000))
            assertFalse("a clock set back says nothing of when it was", whole(sinceInstall = -told * 100))
            assertTrue("any later start", whole(sinceInstall = told))
            assertTrue("the same tunnel, up for long enough", whole(sinceInstall = -1, up = told))
            assertFalse("and not before", whole(sinceInstall = -1, up = told - 1))
            assertTrue("whole routes stay so", whole(had = true, sinceInstall = 0))
        }
        assertTrue("Android 17 keeps the VPN's own app out itself", TunnelRoutes.whole(37, had = false, sinceInstall = 0, up = 0))
        for (sdk in 29..36) {
            assertFalse("an update is being installed: halves, however long they were whole", TunnelRoutes.whole(sdk, had = true, sinceInstall = told * 100, up = told * 100, coming = 1))
        }
        assertTrue(TunnelRoutes.whole(37, had = true, sinceInstall = 0, up = 0, coming = 1))
        assertTrue("halves have an end", TunnelRoutes.MOST_MS in told + 1..60 * 60_000L)
        // Android told of an install 23 s after it at the latest seen, in the minutes after a boot (docs/ci-flakes.md).
        assertTrue(told >= 10 * 23_000)
    }

    /**
     * An update at night, the screen off before and after it and the phone asleep but for Android's alarms: when the halves end, by
     * the looks that the service makes ([TunnelRoutes.nextLook], [TunnelRoutes.due]); each alarm as late as Android may bring it where
     * [late].
     */
    private fun halvesEnd(routed: Boolean, quiet: Boolean, coming: Long = 0, late: Boolean = false): Long {
        val most = TunnelRoutes.most(routed)
        var now = 0L
        var since: Long? = null
        var may: Long? = null
        repeat(100) {
            val wholeIn = TunnelRoutes.wholeIn(sinceInstall = now + 1_000, up = now, coming = (coming - now).coerceAtLeast(0))
            if (wholeIn == 0L && since == null) since = TunnelRoutes.waitsFrom(may, now, most)
            val waited = since?.let { now - it } ?: 0
            when (TunnelRoutes.due(mayBeWhole = wholeIn == 0L, waited, most)) {
                Due.NOW -> return now
                Due.QUIET, Due.SOON -> if (quiet) return now
                null -> Unit
            }
            if (wholeIn > 0) may = now + wholeIn
            val asked = TunnelRoutes.nextLook(wholeIn, waited, most)
            now += if (late) asked + asked * 3 / 4 else asked
        }
        error("the halves have no end")
    }

    @Test
    fun theHalvesEndByThemselvesWhateverTheScreenDoes() {
        val told = TunnelRoutes.TOLD_MS
        for (routed in listOf(false, true)) {
            assertTrue("at a quiet moment, minutes after the update (routed $routed)", halvesEnd(routed, quiet = true) in told - 1_000..told)
        }
        val hour = halvesEnd(routed = true, quiet = false)
        assertTrue("within the hour where none is quiet, the phone's sleep counted: $hour", hour in TunnelRoutes.MOST_MS - 1_000..TunnelRoutes.MOST_MS + 60_000)
        assertEquals("an update that is being installed keeps them, for its own hour", TunnelRoutes.MOST_MS, halvesEnd(routed = false, quiet = true, coming = TunnelRoutes.MOST_MS))
        assertTrue("a setup that did not bring it is asked again, not at once", TunnelRoutes.nextLook(0, waited = TunnelRoutes.MOST_MS * 2, most = 1) >= 60_000)
    }

    /** What runs is spared, for a while: all the time the network beneath can reach the apps that listen. */
    @Test
    fun whereNoAppGoesThroughAToolWhatRunsPutsItOffForTenMinutes() {
        val told = TunnelRoutes.TOLD_MS
        val end = halvesEnd(routed = false, quiet = false)
        assertTrue("a call or a download that does not end: $end", end in told + 10 * 60_000L - 1_000..told + 11 * 60_000L)
        assertTrue("an app past its tool costs more than a connection: it waits longer", TunnelRoutes.most(routed = false) < TunnelRoutes.most(routed = true))
        assertNull("never before Android has told of the install", TunnelRoutes.due(mayBeWhole = false, waited = 0, most = 1))
        // The update's own time does not count: one given up after forty minutes is no reason to cut a call at once.
        val givenUp = halvesEnd(routed = false, quiet = false, coming = 40 * 60_000L)
        assertTrue("$givenUp", givenUp in 50 * 60_000L..51 * 60_000L)
        assertEquals("the lab's own time", 20_000L, TunnelRoutes.most(routed = false, spare = 20_000))
    }

    /** Android brought the alarm for the five minutes some three minutes late on a phone that was awake (run 51343215397, Android 14). */
    @Test
    fun alarmsThatComeLateMakeTheHalvesNoLonger() {
        val told = TunnelRoutes.TOLD_MS
        val end = halvesEnd(routed = false, quiet = false, late = true)
        assertTrue("the ten minutes count from the fifth, and the last alarm is the last minute's: $end", end in told + 10 * 60_000L - 1_000..told + 12 * 60_000L)
        val hour = halvesEnd(routed = true, quiet = false, late = true)
        assertTrue("$hour", hour in TunnelRoutes.MOST_MS - 1_000..TunnelRoutes.MOST_MS + 2 * 60_000L)
        // One that comes after the time is over still leaves some for a quiet moment.
        val most = TunnelRoutes.most(routed = false)
        val waited = 5_000_000 - TunnelRoutes.waitsFrom(may = 1_000, now = 5_000_000, most)
        assertEquals(TunnelRoutes.LEFT_MS, most - waited)
        assertEquals("it waits for the whole moment first", Due.QUIET, TunnelRoutes.due(mayBeWhole = true, waited, most))
        assertEquals("something else brought the look", 7L, TunnelRoutes.waitsFrom(may = null, now = 7, most))
        assertEquals("an update given up before its hour", 7L, TunnelRoutes.waitsFrom(may = 3_600_000, now = 7, most))
        assertEquals("the lab's own time is not cut", 50_000L, TunnelRoutes.waitsFrom(may = 1, now = 50_000, most = 20_000))
    }
}
