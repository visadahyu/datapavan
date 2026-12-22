package org.visadahyu.datapavan.network

import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.blocking.ScanResults
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.dns.DnsSettings
import org.visadahyu.datapavan.network.proxy.ThroughProxy
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.safety.Stores

/**
 * What a wipe's frozen copy needs to outlive the network part's process (ADR 0047, decision 7, amended on 2026-12-22): in one
 * size whatever it holds, whole, and never with a WireGuard configuration in it.
 */
class CarriedTest {
    @After
    fun thaw() = Frozen.thaw()

    private val key = ThroughProxy.key(1, "192.0.2.1", 3128)

    /** The stores as a user has them, then frozen as a wipe freezes them, with what [Frozen.freeze] opens beside them. */
    private fun frozen(apps: Set<String> = setOf("org.example.chat"), scans: Map<String, ScanResults.Scan>? = mapOf("org.example.chat" to ScanResults.Scan(7, false, setOf(3, 12)))) {
        val disk = listOf(Stores.CHAIN, Stores.LEFT_OUT, Stores.NETWORK_PROXY, Stores.BLOCKING, Stores.DNS).associateWith { MemoryPreferences(emptyMap<String, Any>()) }
        disk.getValue(Stores.CHAIN).edit().putBoolean("on", true).putBoolean("all_apps", false).putStringSet("apps", apps.toMutableSet()).commit()
        disk.getValue(Stores.LEFT_OUT).edit().putStringSet("apps", mutableSetOf("org.example.bank")).commit()
        ThroughProxy.over(disk.getValue(Stores.NETWORK_PROXY)).set(key, true)
        BlockingSettings.over(disk.getValue(Stores.BLOCKING)).on = true
        DnsSettings.over(disk.getValue(Stores.DNS)).strict = true
        Frozen.restore(
            mapOf(
                "tool" to mapOf("package" to "org.example.tool", "host" to "127.0.0.1", "port" to 1080, "udp" to false),
                "login" to mapOf("password" to "a-password", "user" to "a-user"),
                "configurations" to mapOf("order" to "2,1", "local" to "1", "next" to 3, "profile" to true),
                "routes" to mapOf("org.example.mail" to 2),
            ) + (scans?.let { mapOf("scans" to it.mapValues { (_, s) -> "${s.lastUpdate};${s.unreadable};${s.embedded.joinToString(",")}" }) } ?: emptyMap()),
        )
        Frozen.hold { disk.getValue(it) }
    }

    /** Every reader of the frozen copy, as the next process has them; the disk is empty after the wipe. */
    private fun readsAsItWas(apps: Set<String> = setOf("org.example.chat")) {
        val wiped = MemoryPreferences(emptyMap<String, Any>())
        val chain = ChainSettings.over(wiped) { true }
        assertTrue(chain.on)
        assertFalse(chain.allApps)
        assertEquals(apps, chain.apps)
        assertEquals(ChainSettings.Remembered("org.example.tool", "127.0.0.1", 1080, false), chain.lastTool)
        assertEquals("a-password", chain.password())
        assertEquals("a-user", chain.name())
        assertEquals(setOf("org.example.bank"), LeftOut.over(wiped).apps)
        assertTrue(ThroughProxy.over(wiped).on(key))
        assertTrue(BlockingSettings.over(wiped).on)
        assertTrue("a name may never go to the network's resolver, as the user had it", DnsSettings.over(wiped).strict)
        assertEquals(TunnelStore.State(order = listOf(2, 1), local = setOf(1), next = 3, routes = mapOf("org.example.mail" to 2), profile = true), Frozen.routes)
        assertTrue(Frozen.on)
        assertTrue("the screens show the one neutral line again", Frozen.shown.value)
    }

    @Test
    fun theCopyComesBackAsItWas() {
        frozen()
        readsAsItWas()
        val bytes = Carried.packed(2, Frozen.copy())
        Frozen.thaw()
        assertFalse(Frozen.on)
        val kept = checkNotNull(Carried.unpack(bytes))
        assertEquals("the count of returns in a row goes with it", 2, kept.returns)
        Frozen.restore(checkNotNull(kept.copy))
        readsAsItWas()
        assertEquals(mapOf("org.example.chat" to ScanResults.Scan(7, false, setOf(3, 12))), Frozen.scans)
        assertEquals("a second time the same", Carried.packed(2, Frozen.copy()).toList(), bytes.toList())
    }

    @Test
    fun whatWasNotKnownAtTheWipeIsNotMadeUp() {
        Frozen.hold { MemoryPreferences(emptyMap<String, Any>()) }
        val kept = checkNotNull(Carried.unpack(Carried.packed(0, Frozen.copy()))?.copy)
        Frozen.thaw()
        Frozen.restore(kept)
        assertNull("the configurations' state could not be read: every app is held, as it was", Frozen.routes)
        assertNull(Frozen.frozenTool)
        assertNull(Frozen.password)
        assertNull(Frozen.scans)
        assertTrue("an empty copy is a copy: nothing was chained", Frozen.on)
    }

    @Test
    fun theJobIsOfOneSizeWhateverItHolds() {
        val none = Carried.packed(0, null)
        assertNull("nothing in it until a wipe", checkNotNull(Carried.unpack(none)).copy)
        frozen()
        val full = Carried.packed(3, Frozen.copy())
        assertEquals("its size would tell of a wipe", none.size, full.size)
        assertEquals(Carried.SIZE, none.size)
    }

    @Test
    fun aCopyTooLargeLeavesTheScansOutFirstAndIsThenNoCopy() {
        val many = (1..2_000).associate { "org.example.scanned.app$it" to ScanResults.Scan(it.toLong(), false, setOf(it)) }
        frozen(scans = many)
        assertNull(Carried.pack(0, Frozen.copy()))
        val kept = checkNotNull(Carried.unpack(Carried.packed(1, Frozen.copy()))?.copy)
        assertFalse(Frozen.SCANS in kept)
        Frozen.thaw()
        Frozen.restore(kept)
        readsAsItWas()
        assertNull("blocking goes on as on a phone not scanned yet", Frozen.scans)

        Frozen.thaw()
        frozen(apps = (1..3_000).map { "org.example.chained.application$it" }.toSet())
        val nothing = checkNotNull(Carried.unpack(Carried.packed(1, Frozen.copy())))
        assertNull("the rest does not fit: no copy, and every app is held, never a part of the chain", nothing.copy)
        assertEquals(1, nothing.returns)
    }

    /** Which app goes to which configuration, by number; its text, key, server and name are never read into the copy. */
    @Test
    fun noWireGuardConfigurationIsInTheCopy() {
        frozen()
        val copy = checkNotNull(Frozen.copy())
        assertEquals(
            setOf("chain", "left_out", "network_proxy", "blocking", "network-dns", "tool", "login", "routes", "configurations", "scans"), copy.keys,
        )
        assertEquals(setOf("order", "local", "next", "profile"), copy.getValue("configurations").keys)
        assertTrue("an app's configuration is a number alone", copy.getValue("routes").values.all { it is Int })
        assertEquals("the state the copy is made of holds nothing else", 5, TunnelStore.State::class.java.declaredFields.count { !java.lang.reflect.Modifier.isStatic(it.modifiers) })
    }

    @Test
    fun bytesOfAnotherBuildAreNoCopy() {
        frozen()
        val good = Carried.packed(1, Frozen.copy())
        assertNotNull(Carried.unpack(good)?.copy)
        assertNull(Carried.unpack(null))
        assertNull(Carried.unpack(ByteArray(0)))
        assertNull("another format", Carried.unpack(good.copyOf().also { it[0] = 9 }))
        assertNull("another size", Carried.unpack(good.copyOf(good.size - 1)))
        assertNull("a length past its end", Carried.unpack(good.copyOf().also { it[2] = 0x7f }))
        assertNull("a damaged section", Carried.unpack(good.copyOf().also { it[6] = 9 }))
        assertArrayEquals("the bytes read are left as they were", good, Carried.packed(1, Frozen.copy()))
    }

    /** Android's dump says how long ago a job was made: a wipe's must not stand out among the others. */
    @Test
    fun theJobIsMadeAnewAtTimesThatSayNothing() {
        val random = Random(1)
        val times = List(4_000) { Carried.nextMs(random) }
        assertTrue("always before it runs out", times.all { it in 10_000L..15 * 60_000L } && 15 * 60_000L < Carried.LATENCY_MS)
        assertEquals("five minutes in the mean, less the longest", 4.75, times.average() / 60_000, 0.25)
        // Without memory: of those that lasted three minutes, as many last three more as of all last three.
        val three = times.count { it > 180_000 }
        assertEquals(three / 4_000.0, times.count { it > 360_000 } / three.toDouble(), 0.04)
        assertTrue("a tunnel that nothing brought back is off and unsaid for twenty minutes at the most", Carried.LATENCY_MS <= 20 * 60_000L)
    }
}
