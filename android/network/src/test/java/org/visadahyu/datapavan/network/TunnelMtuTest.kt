package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address
import kotlin.random.Random

class TunnelMtuTest {
    @Test
    fun theSmallerFirstHopWithinIpv6sLeastAndEthernets() {
        assertEquals("Wi-Fi, both versions", 1500, TunnelMtu.choose(1500, 1500))
        assertEquals("a mobile network narrower for IPv6, by its router advertisements", 1420, TunnelMtu.choose(1500, 1420))
        assertEquals("narrower for IPv4", 1400, TunnelMtu.choose(1400, 1500))
        assertEquals("no IPv6 on the network", 1460, TunnelMtu.choose(1460, null))
        assertEquals("IPv6 only", 1280, TunnelMtu.choose(null, 1280))
        assertEquals("neither answered: as before", 1500, TunnelMtu.choose(null, null))
        assertEquals("a kernel that says 0 says nothing", 1500, TunnelMtu.choose(0, null))
        assertEquals("never below IPv6's least, which a tunnel with IPv6 routes needs", 1280, TunnelMtu.choose(576, 1500))
        assertEquals("never above Ethernet's: a loopback or a jumbo-frame link", 1500, TunnelMtu.choose(65535, 9000))
        assertEquals("at the edges", 1280, TunnelMtu.choose(1280, 1281))
        assertEquals("at the edges", 1499, TunnelMtu.choose(1499, 1501))
    }

    @Test
    fun theProbesAddressesAreDrawnFromTheDocumentationRangesButNotWhereChecksSend() {
        val random = Random(2026_11_15)
        val v4 = List(5_000) { TunnelMtu.towardV4(random) }
        assertTrue(v4.all { it is Inet4Address })
        val last = v4.map { it.address[3].toInt() and 0xff }
        assertTrue("192.0.2.2 to .254", v4.all { it.address.take(3) == listOf(192.toByte(), 0, 2) })
        assertEquals("every one of .2 to .254, and no other", (2..254).toSet(), last.toSet())
        val v6 = List(2_000) { TunnelMtu.towardV6(random) }
        assertTrue(v6.all { it is Inet6Address })
        assertTrue("2001:db8::/32", v6.all { it.address.take(4) == listOf<Byte>(0x20, 0x01, 0x0d, 0xb8.toByte()) })
        assertTrue("never 2001:db8::/40, where checks send", v6.none { it.address[4] == 0.toByte() })
        assertEquals("drawn anew each time", 2_000, v6.toSet().size)
    }

    /** ADR 0044, amended on 2026-12-22: a tunnel is set up with the narrowest hop met, and never again for another. */
    @Test
    fun aTunnelIsSetUpWithTheNarrowestFirstHopMet() {
        assertEquals("nothing met narrower than Ethernet's", 1500, TunnelMtu.atSetup(1500, null))
        assertEquals("Wi-Fi at the start, a narrower mobile network met before", 1440, TunnelMtu.atSetup(1500, 1440))
        assertEquals("a network narrower than any before", 1400, TunnelMtu.atSetup(1400, 1440))
        assertEquals("the same", 1440, TunnelMtu.atSetup(1440, 1440))
        assertEquals("never below IPv6's least", 1280, TunnelMtu.atSetup(1500, 576))
        assertEquals("never above Ethernet's", 1500, TunnelMtu.atSetup(9000, 65535))
    }

    /** What is kept of it: two numbers in the network part's sealed settings ([TunnelState]), and nothing beside them. */
    @Test
    fun aRunKeepsItsNarrowestFirstHopAlone() {
        val kept = MemoryPreferences(emptyMap<String, Any>())
        TunnelState.mtuRunBegan(kept, 1500)
        assertEquals("a run on Ethernet's keeps nothing", emptyMap<String, Any?>(), kept.all)
        assertEquals(null, TunnelState.narrowest(kept))
        TunnelState.metMtu(kept, TunnelMtu.choose(null, null))
        assertEquals("nor one whose first hop did not answer", emptyMap<String, Any?>(), kept.all)
        for (met in listOf(1472, 1500, 1440, 1460)) TunnelState.metMtu(kept, met)
        assertEquals("the narrowest of a run's networks", mapOf<String, Any?>("mtu" to 1440), kept.all)
        assertEquals(1440, TunnelState.narrowest(kept))
        kept.edit().putInt("mtu", 300).apply()
        assertEquals("a number no tunnel takes is none", null, TunnelState.narrowest(kept))
    }

    /** One very narrow network must not cost speed for good: not met for two runs, it is forgotten. */
    @Test
    fun aNetworkNotMetForTwoRunsIsForgotten() {
        val kept = MemoryPreferences(emptyMap<String, Any>())
        /** Begins a run on a first hop of [measured], as the service does, and gives the tunnel's MTU for it. */
        fun begins(measured: Int): Int = TunnelMtu.atSetup(measured, TunnelState.narrowest(kept)).also { TunnelState.mtuRunBegan(kept, measured) }
        assertEquals("the first run, on Wi-Fi", 1500, begins(1500))
        TunnelState.metMtu(kept, 1440)
        TunnelState.metMtu(kept, 1280)
        assertEquals("the next has the narrowest it met", 1280, begins(1500))
        TunnelState.metMtu(kept, 1440)
        assertEquals("so has the one after, where the first was not met again", 1280, begins(1500))
        TunnelState.metMtu(kept, 1440)
        assertEquals("then it is forgotten, and the one met since is not", 1440, begins(1500))
        assertEquals("one run without it", 1440, begins(1500))
        assertEquals("two", 1500, begins(1500))
        assertEquals("and nothing is left", emptyMap<String, Any?>(), kept.all)
        assertEquals("a run that begins on the narrow network", 1400, begins(1400))
        assertEquals("is remembered as one that met it", 1400, begins(1500))
    }
}
