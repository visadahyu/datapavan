package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.proxy.ThroughProxy
import org.visadahyu.datapavan.safety.Stores

/**
 * No chained or tunnelled app goes out directly (W9, part 1, the audit's critical 1): under the profile before the tool
 * is found, and after a wipe while the tunnel runs, when the stores are gone and a package is installed.
 */
class FrozenTest {
    private val routes = mapOf("org.example.mail" to 2)

    /** A tool not found yet holds the chosen apps on the tool's way; the others go their own way. */
    @Test
    fun before_the_tool_is_found_the_chosen_apps_are_held() {
        assertEquals("tool", Frozen.routeOf(listOf("org.example.chat"), routes, emptySet(), true, false, setOf("org.example.chat"), tool = null))
        assertEquals("tool", Frozen.routeOf(listOf("org.example.any"), routes, emptySet(), true, true, emptySet(), tool = null))
        assertEquals("direct", Frozen.routeOf(listOf("org.example.other"), routes, emptySet(), true, false, setOf("org.example.chat"), tool = null))
        assertEquals("tunnel 2", Frozen.routeOf(listOf("org.example.mail"), routes, emptySet(), true, true, emptySet(), tool = null))
        // The tool itself, once found, goes its own way.
        assertEquals("direct", Frozen.routeOf(listOf("org.example.tool"), routes, emptySet(), true, true, emptySet(), tool = "org.example.tool"))
        assertEquals("direct", Frozen.routeOf(listOf("org.example.chat"), routes, setOf("org.example.chat"), true, false, setOf("org.example.chat"), tool = null))
    }

    /** While an app's internet is cut the engine asks about every UID it was not told of (ADR 0067): Android's own parts among them, which no package holds. */
    @Test
    fun androids_own_parts_with_no_package_keep_their_way_while_an_app_is_cut() {
        assertEquals("direct", Frozen.routeWithNoPackage(1_021, routed = false))
        assertEquals("another user's", "direct", Frozen.routeWithNoPackage(1_001_021, routed = false))
        assertEquals("nothing can be said of it where apps are routed", "", Frozen.routeWithNoPackage(1_021, routed = true))
        assertEquals("an app since removed", "", Frozen.routeWithNoPackage(10_123, routed = false))
    }

    /**
     * A wipe while the tunnel runs: the frozen copy keeps the chain and the routes as they were, so a chained app
     * installed again after the wipe, with a new UID, is asked of the frozen copy and goes the tool's way, never
     * directly; the disk's copy, now empty, would have sent it directly.
     */
    @Test
    fun after_a_wipe_a_package_installed_again_is_never_direct() {
        val before = MemoryPreferences(mapOf("on" to true, "all_apps" to false, "apps" to setOf("org.example.chat")))
        val frozen = MemoryPreferences(before.all)
        val wiped = MemoryPreferences(emptyMap<String, Any>())
        fun route(prefs: android.content.SharedPreferences, tunnels: Map<String, Int>) = Frozen.routeOf(
            listOf("org.example.chat"), tunnels, emptySet(),
            prefs.getBoolean("on", false), prefs.getBoolean("all_apps", true), prefs.getStringSet("apps", emptySet()).orEmpty(), tool = "org.example.tool",
        )
        assertEquals("direct", route(wiped, emptyMap()))
        assertEquals("tool", route(frozen, routes))
        assertEquals("tunnel 2", Frozen.routeOf(listOf("org.example.mail"), routes, emptySet(), false, true, emptySet(), null))
    }

    /** The frozen copy reads as it was taken, and a write changes the copy alone. */
    @Test
    fun memory_preferences_hold_a_copy() {
        val prefs = MemoryPreferences(mapOf("tool" to "org.example.tool", "port" to 1080, "udp" to true, "apps" to setOf("a")))
        assertEquals("org.example.tool", prefs.getString("tool", null))
        assertEquals(1080, prefs.getInt("port", 0))
        assertTrue(prefs.getBoolean("udp", false))
        prefs.edit().remove("tool").putInt("port", 9050).apply()
        assertFalse(prefs.contains("tool"))
        assertEquals(9050, prefs.getInt("port", 0))
        prefs.edit().clear().commit()
        assertTrue(prefs.all.isEmpty())
    }

    /**
     * A wipe while the tunnel runs (W9, part 1, review N1 and N12), through the stores' own readers: the preferences
     * frozen, then the disk's wiped as the wipe wipes them. Until the tunnel stops, the chain, the apps left out, the
     * choice to send direct apps through the network's own proxy and blocking read as they were, so no direct app goes
     * out from the user's own address at the next settle and blocking does not stop; once it stops, the stores speak.
     */
    @Test
    fun a_wipe_while_the_tunnel_runs_keeps_the_proxy_choice_and_blocking() {
        val key = ThroughProxy.key(1, "192.0.2.1", 3128)
        val disk = mapOf(
            Stores.CHAIN to MemoryPreferences(mapOf("on" to true, "all_apps" to false, "apps" to setOf("org.example.chat"))),
            Stores.LEFT_OUT to MemoryPreferences(mapOf("apps" to setOf("org.example.bank"))),
            Stores.NETWORK_PROXY to MemoryPreferences(emptyMap<String, Any>()),
            Stores.BLOCKING to MemoryPreferences(emptyMap<String, Any>()),
            Stores.DNS to MemoryPreferences(emptyMap<String, Any>()),
        )
        org.visadahyu.datapavan.network.dns.DnsSettings.over(disk.getValue(Stores.DNS)).strict = true
        ThroughProxy.over(disk.getValue(Stores.NETWORK_PROXY)).set(key, true)
        BlockingSettings.over(disk.getValue(Stores.BLOCKING)).on = true
        try {
            Frozen.hold { disk.getValue(it) }
            ThroughProxy.wipeDisk(disk.getValue(Stores.NETWORK_PROXY))
            for (prefs in disk.values) prefs.edit().clear().commit()
            assertTrue(Frozen.on)
            assertTrue("the proxy choice went with the disk", ThroughProxy.over(disk.getValue(Stores.NETWORK_PROXY)).on(key))
            assertTrue("blocking went with the disk", BlockingSettings.over(disk.getValue(Stores.BLOCKING)).on)
            assertTrue("the names' setting went with the disk", org.visadahyu.datapavan.network.dns.DnsSettings.over(disk.getValue(Stores.DNS)).strict)
            val chain = ChainSettings.over(disk.getValue(Stores.CHAIN)) { false }
            assertTrue(chain.on)
            assertEquals(setOf("org.example.chat"), chain.apps)
            assertEquals(setOf("org.example.bank"), LeftOut.over(disk.getValue(Stores.LEFT_OUT)).apps)
            Frozen.thaw()
            assertFalse(ThroughProxy.over(disk.getValue(Stores.NETWORK_PROXY)).on(key))
            assertFalse(BlockingSettings.over(disk.getValue(Stores.BLOCKING)).on)
            assertFalse(ChainSettings.over(disk.getValue(Stores.CHAIN)) { false }.on)
        } finally {
            Frozen.thaw()
        }
    }

    /**
     * The switch changed while the tunnel runs (W9, part 1, review N4): turned on, the tool leaves the disk for memory
     * rather than for nowhere, and turned off again it stays there until it is found again, so the chosen apps are
     * never held with no connectivity by the switch alone.
     */
    @Test
    fun the_switch_moves_the_tool_to_memory_never_away() {
        val disk = MemoryPreferences(mapOf("on" to true, "tool" to "org.example.tool", "host" to "127.0.0.1", "port" to 1080, "udp" to true))
        val tool = ChainSettings.Remembered("org.example.tool", "127.0.0.1", 1080, true)
        var profile = false
        val settings = ChainSettings.over(disk) { profile }
        try {
            Frozen.tool = null
            assertEquals(tool, settings.lastTool)
            profile = true
            settings.forgetTool()
            assertFalse("the tool stays on the disk", disk.contains("tool") || disk.contains("host") || disk.contains("port"))
            assertEquals("the tool is gone from memory too", tool, settings.lastTool)
            profile = false
            assertEquals("turned off, the apps are held", tool, settings.lastTool)
        } finally {
            Frozen.tool = null
        }
    }
}
