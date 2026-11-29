package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
