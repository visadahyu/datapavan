package org.visadahyu.datapavan.network.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ADR 0058, decision 8: the network screen's line on lookups Android names no app for. */
class UnnamedLookupsTest {
    @Test
    fun android10SaysSoWhileATunnelOrTheToolCarriesApps() {
        assertEquals(UnnamedLookups.Line.TUNNEL_ANDROID_10, UnnamedLookups.line(29, onlyResolverAsks = false, tunnelCarries = true, toolCarries = false))
        assertEquals(UnnamedLookups.Line.BOTH_ANDROID_10, UnnamedLookups.line(29, onlyResolverAsks = false, tunnelCarries = true, toolCarries = true))
        assertEquals(UnnamedLookups.Line.TOOL_ANDROID_10, UnnamedLookups.line(29, onlyResolverAsks = false, tunnelCarries = false, toolCarries = true))
        assertNull("nothing routed", UnnamedLookups.line(29, onlyResolverAsks = true, tunnelCarries = false, toolCarries = false))
    }

    @Test
    fun aNewerPhoneSaysSoOnlyWhereTheResolverAloneAsked() {
        assertNull(UnnamedLookups.line(30, onlyResolverAsks = false, tunnelCarries = true, toolCarries = true))
        assertEquals(UnnamedLookups.Line.TUNNEL_THIS_PHONE, UnnamedLookups.line(35, onlyResolverAsks = true, tunnelCarries = true, toolCarries = false))
        assertEquals(UnnamedLookups.Line.TOOL_THIS_PHONE, UnnamedLookups.line(35, onlyResolverAsks = true, tunnelCarries = false, toolCarries = true))
        assertEquals(UnnamedLookups.Line.BOTH_THIS_PHONE, UnnamedLookups.line(35, onlyResolverAsks = true, tunnelCarries = true, toolCarries = true))
    }

    /**
     * With "Only Oblivious DoH" none of those lines holds: every such lookup goes by Oblivious DoH, those of the tunnels' apps too,
     * and in its pause by the other encrypted ways as well. After ADR 0066's stop with a tool no line but the stop's holds.
     */
    @Test
    fun withOnlyObliviousDohTheLinesAreItsOwn() {
        fun lines(sdk: Int, asks: Boolean, tunnel: Boolean, tool: Boolean, only: UnnamedLookups.OnlyOdoh, stopped: Boolean = false) =
            UnnamedLookups.lines(sdk, asks, tunnel, tool, only, stopped)
        val (off, on, paused) = UnnamedLookups.OnlyOdoh.entries
        for (tool in listOf(false, true)) for (tunnel in listOf(false, true)) for (sdk in listOf(29, 35)) for (asks in listOf(false, true)) {
            val line = UnnamedLookups.line(sdk, asks, tunnel, tool)
            assertEquals(listOfNotNull(line), lines(sdk, asks, tunnel, tool, off))
            if (line == null) {
                for (only in UnnamedLookups.OnlyOdoh.entries) assertEquals(emptyList<UnnamedLookups.Line>(), lines(sdk, asks, tunnel, tool, only, stopped = true))
                continue
            }
            val first = if (sdk == 29) UnnamedLookups.Line.ONLY_ODOH_ANDROID_10 else UnnamedLookups.Line.ONLY_ODOH_THIS_PHONE
            val last = listOf(UnnamedLookups.Line.ONLY_ODOH_TUNNEL).filter { tunnel }
            assertEquals(listOf(first) + last, lines(sdk, asks, tunnel, tool, on))
            assertEquals(listOf(first, UnnamedLookups.Line.ONLY_ODOH_PAUSED) + last, lines(sdk, asks, tunnel, tool, paused))
            for (only in UnnamedLookups.OnlyOdoh.entries) {
                assertEquals(listOf(UnnamedLookups.Line.STOPPED_TOOL), lines(sdk, asks, tunnel, tool, only, stopped = true))
            }
        }
    }
}
