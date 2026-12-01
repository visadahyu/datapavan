package org.visadahyu.datapavan.network.chain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.chain.ChainStart.Handed

/** C1 (W9, the threat model's fixes; its audit's J2 and J3): the start's rule, the searches trusted, the tool kept in. */
class ChainStartTest {
    @Test
    fun theRememberedToolWaitsForASearchThatConfirmsIt() {
        assertEquals(Handed.HELD, ChainStart.handed(on = true, remembered = true, confirmed = false, toolLeftOut = false))
        assertEquals(Handed.TOOL, ChainStart.handed(on = true, remembered = true, confirmed = true, toolLeftOut = false))
    }

    @Test
    fun aToolLeftOutHoldsTheChainEvenConfirmed() {
        assertEquals(Handed.HELD, ChainStart.handed(on = true, remembered = true, confirmed = true, toolLeftOut = true))
    }

    @Test
    fun noToolRememberedHoldsAndNoChainIsOff() {
        assertEquals(Handed.HELD, ChainStart.handed(on = true, remembered = false, confirmed = true, toolLeftOut = false))
        assertEquals(Handed.OFF, ChainStart.handed(on = false, remembered = true, confirmed = true, toolLeftOut = false))
    }

    private fun found(owner: Boolean?) = FoundTool(
        tool = KnownTool("org.example.tool", "Tool", proxyMode = true, listeners = emptyList(), auth = "optional", udp = true, names = true),
        uid = 10_200,
        host = "127.0.0.1",
        port = 10_808,
        needsPassword = true,
        ownerConfirmed = owner,
    )

    @Test
    fun withTheVpnUpOnlyAConfirmedOwnerIsUsed() {
        assertTrue(ChainStart.usable(found(true), vpnUp = true) != null)
        assertNull("an owner Android could not name is not found", ChainStart.usable(found(null), vpnUp = true))
        assertNull(ChainStart.usable(found(false), vpnUp = true))
        assertTrue("without the VPN, remembered unconfirmed", ChainStart.usable(found(null), vpnUp = false) != null)
    }

    @Test
    fun theChainsToolStaysIn() {
        assertFalse(ChainStart.mayLeaveOut("org.example.tool", chainOn = true, chainTool = "org.example.tool"))
        assertTrue(ChainStart.mayLeaveOut("org.example.other", chainOn = true, chainTool = "org.example.tool"))
        assertTrue(ChainStart.mayLeaveOut("org.example.tool", chainOn = false, chainTool = "org.example.tool"))
    }
}
