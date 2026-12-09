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
}
