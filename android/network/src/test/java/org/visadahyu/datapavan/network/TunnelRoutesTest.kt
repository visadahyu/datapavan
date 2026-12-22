package org.visadahyu.datapavan.network

import java.math.BigInteger
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
            assertFalse("an update is being installed: halves, however long they were whole", TunnelRoutes.whole(sdk, had = true, sinceInstall = told * 100, up = told * 100, coming = true))
        }
        assertTrue(TunnelRoutes.whole(37, had = true, sinceInstall = 0, up = 0, coming = true))
        assertTrue("halves have an end", TunnelRoutes.MOST_MS in told + 1..60 * 60_000L)
        // Android told of an install 23 s after it at the latest seen, in the minutes after a boot (docs/ci-flakes.md).
        assertTrue(told >= 10 * 23_000)
    }
}
