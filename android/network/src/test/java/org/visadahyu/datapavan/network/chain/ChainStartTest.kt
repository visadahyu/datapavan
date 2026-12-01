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

    /**
     * E4: while the chain is held for a remembered tool not confirmed yet, the tool's own UID is handed with the held
     * proxy, so that its own connections go directly and are not held until a search confirms it; with no tool
     * remembered, or one not installed, none.
     */
    @Test
    fun aHeldChainHandsTheRememberedToolsUid() {
        val uids = mapOf("org.example.tool" to 10_200)
        assertEquals(10_200, ChainStart.heldTool("org.example.tool", uids::get))
        assertEquals(ChainStart.NO_TOOL, ChainStart.heldTool(null, uids::get))
        assertEquals(ChainStart.NO_TOOL, ChainStart.heldTool("org.example.gone", uids::get))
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

    /**
     * K J-3: under ADR 0047's profile the chain's tool is not known until a search finds it, and a search never finds one
     * left out: "left out" is then decided from the table's installed tools, and their rows are locked the same way.
     */
    @Test
    fun withNoToolKnownAnInstalledToolLeftOutHoldsTheChain() {
        val installed = listOf("org.example.tool", "org.example.other")
        assertEquals("org.example.tool", ChainStart.toolLeftOut(true, null, installed, setOf("org.example.tool", "org.example.app")))
        assertNull(ChainStart.toolLeftOut(true, null, installed, setOf("org.example.app")))
        assertNull("the chain off", ChainStart.toolLeftOut(false, null, installed, setOf("org.example.tool")))
        assertEquals("the chain's tool where known", "org.example.other", ChainStart.toolLeftOut(true, "org.example.other", installed, setOf("org.example.other")))
        assertNull("another tool left out holds no known chain", ChainStart.toolLeftOut(true, "org.example.other", installed, setOf("org.example.tool")))
        assertFalse(ChainStart.mayLeaveOut("org.example.tool", chainOn = true, chainTool = null, installedTools = installed))
        assertTrue(ChainStart.mayLeaveOut("org.example.app", chainOn = true, chainTool = null, installedTools = installed))
        assertTrue(ChainStart.mayLeaveOut("org.example.tool", chainOn = false, chainTool = null, installedTools = installed))
    }

    @Test
    fun theChainsToolStaysIn() {
        assertFalse(ChainStart.mayLeaveOut("org.example.tool", chainOn = true, chainTool = "org.example.tool"))
        assertTrue(ChainStart.mayLeaveOut("org.example.other", chainOn = true, chainTool = "org.example.tool"))
        assertTrue(ChainStart.mayLeaveOut("org.example.tool", chainOn = false, chainTool = "org.example.tool"))
    }
}
