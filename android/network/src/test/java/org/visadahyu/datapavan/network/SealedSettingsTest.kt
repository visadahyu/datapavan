package org.visadahyu.datapavan.network

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.TunnelStoreTest
import org.visadahyu.datapavan.network.tunnel.Wrap
import org.visadahyu.datapavan.network.tunnel.associated
import org.visadahyu.datapavan.safety.Stores

/**
 * The network part's small settings sealed under key A (W9, part 3b): sealing and opening, reads from memory, the
 * migration from the plain files, a key lost for good, a store that cannot be opened now, and the wipe, behind the
 * configurations' tests' wrap (an IV, a tag over the associated data and the bytes, the bytes masked), counted.
 */
class SealedSettingsTest {
    private val dir: File = Files.createTempDirectory("sealed").toFile()
    private val file = File(dir, Stores.SEALED_SETTINGS.name)
    private val marker = File(dir, Stores.SETTINGS_LOST.name)

    @After
    fun clean() {
        Frozen.thaw()
        dir.deleteRecursively()
    }

    /** The configurations' tests' wrap, which can also fail to open now, as a busy Keystore does, and counts its opens. */
    private class Gate(val inner: TunnelStoreTest.FakeWrap = TunnelStoreTest.FakeWrap()) : Wrap by inner {
        var unavailable = false
        var opens = 0

        override fun unwrap(slot: Int, part: Wrap.Part, wrapped: ByteArray): Opened {
            opens++
            return if (unavailable) Opened.Unavailable else inner.unwrap(slot, part, wrapped)
        }
    }

    /** An earlier build's plain files, by a section's name. */
    private class Plain(val files: MutableMap<String, Map<String, *>> = mutableMapOf()) : SealedSettings.Legacy {
        val deleted = mutableListOf<String>()

        override fun read(name: String): Map<String, *>? = files[name]

        override fun delete(name: String) {
            if (files.remove(name) != null) deleted += name
        }
    }

    private var now = 0L
    private val wrap = Gate()
    private var changes = 0

    /** A store of a new process over the same folder; [later] runs a write at once unless the test keeps it. */
    private fun store(
        plain: Plain = Plain(),
        later: (Long, () -> Unit) -> Unit = { _, task -> task() },
    ) = SealedSettings(file, marker, wrap, plain, later = later, clock = { now }).also { it.changed = { changes++ } }

    private fun SealedSettings.chain() = section(Stores.CHAIN)

    @Test
    fun every_section_is_sealed_and_opens_again_in_a_new_process() {
        val first = store()
        first.chain().edit().putBoolean("on", true).putStringSet("apps", mutableSetOf("org.example.chat", "org.example.mail")).putInt("port", 10_808).commit()
        first.section(Stores.LEFT_OUT).edit().putStringSet("apps", mutableSetOf("org.example.bank")).apply()
        first.section(Stores.BLOCKING).edit().putLong("paused_until", 1_234_567_890_123L).putBoolean("on", true).apply()
        first.section(Stores.NETWORK_PROXY).edit().putStringSet("through", mutableSetOf("1 proxy.home.arpa 3128")).apply()
        first.section(Stores.DNS).edit().putString("choice", "doh https://resolver.example/dns-query 192.0.2.53").putFloat("weight", 0.5f).apply()
        first.section(Stores.LOGGED_PROXIES).edit().putStringSet("lines", mutableSetOf("app\torg.example.chat\t1000")).apply()
        // A new process opens the one file once.
        val second = store()
        assertEquals(SealedSettings.State.OPEN, second.open())
        assertTrue(second.chain().getBoolean("on", false))
        assertEquals(setOf("org.example.chat", "org.example.mail"), second.chain().getStringSet("apps", null))
        assertEquals(10_808, second.chain().getInt("port", 0))
        assertEquals(setOf("org.example.bank"), second.section(Stores.LEFT_OUT).getStringSet("apps", null))
        assertEquals(1_234_567_890_123L, second.section(Stores.BLOCKING).getLong("paused_until", 0))
        assertEquals(setOf("1 proxy.home.arpa 3128"), second.section(Stores.NETWORK_PROXY).getStringSet("through", null))
        assertEquals("doh https://resolver.example/dns-query 192.0.2.53", second.section(Stores.DNS).getString("choice", null))
        assertEquals(0.5f, second.section(Stores.DNS).getFloat("weight", 0f))
        assertEquals(setOf("app\torg.example.chat\t1000"), second.section(Stores.LOGGED_PROXIES).getStringSet("lines", null))
        // The file holds nothing readable: key A's mark, then the wrap.
        val bytes = file.readBytes()
        assertEquals('a'.code.toByte(), bytes[0])
        val text = String(bytes, Charsets.ISO_8859_1)
        for (word in listOf("org.example", "resolver.example", "proxy.home.arpa", "apps", "choice", "chain")) {
            assertFalse("the file shows $word", word in text)
        }
        assertFalse("a staged file stayed", File(dir, "${file.name}.new").exists())
        assertFalse(second.holds)
        assertEquals(0, changes)
    }

    @Test
    fun reads_come_from_memory_once_the_store_is_open() {
        store().chain().edit().putBoolean("on", true).commit()
        val opened = store()
        opened.open()
        val before = wrap.opens
        repeat(1_000) { assertTrue(opened.chain().getBoolean("on", false)) }
        assertEquals("a read opened the wrap again", before, wrap.opens)
        assertEquals(1, before)
    }

    @Test
    fun a_change_is_seen_at_once_and_apply_seals_it_after() {
        val kept = mutableListOf<() -> Unit>()
        val settings = store(later = { _, task -> kept += task })
        settings.chain().edit().putBoolean("on", true).apply()
        settings.chain().edit().putStringSet("apps", mutableSetOf("org.example.chat")).apply()
        assertTrue("the change is not seen at once", settings.chain().getBoolean("on", false))
        assertFalse("apply wrote before its thread ran", file.exists())
        assertEquals("two applies queued two writes", 1, kept.size)
        kept.removeAt(0)()
        val again = store()
        assertTrue(again.chain().getBoolean("on", false))
        assertEquals(setOf("org.example.chat"), again.chain().getStringSet("apps", null))
        // A commit writes before it returns, and a write queued before it then has nothing to do.
        settings.chain().edit().putBoolean("udp_chosen", true).apply()
        assertTrue(settings.chain().edit().putBoolean("on", false).commit())
        val sealedAt = file.readBytes()
        kept.forEach { it() }
        assertArrayEquals("the queued write sealed again", sealedAt, file.readBytes())
        assertFalse(store().chain().getBoolean("on", true))
        assertTrue(store().chain().getBoolean("udp_chosen", false))
    }

    @Test
    fun an_editor_works_as_android_s_does() {
        val settings = store()
        settings.chain().edit().putString("tool", "org.example.tool").putString("host", "127.0.0.1").commit()
        // Clear first, then the editor's own edits; a key's last edit wins.
        settings.chain().edit().putString("host", "10.0.0.1").clear().remove("tool").putString("tool", "org.example.other").commit()
        assertEquals(mapOf("host" to "10.0.0.1", "tool" to "org.example.other"), settings.chain().all)
        settings.chain().edit().putString("tool", null).commit()
        assertFalse(settings.chain().contains("tool"))
        // A set handed in and changed after is not the one kept.
        val apps = mutableSetOf("org.example.a")
        settings.chain().edit().putStringSet("apps", apps).commit()
        apps += "org.example.b"
        assertEquals(setOf("org.example.a"), settings.chain().getStringSet("apps", null))
        // A value of another type reads as the default.
        assertEquals(7, settings.chain().getInt("host", 7))
    }

    @Test
    fun an_empty_store_keeps_no_file() {
        val settings = store()
        settings.section(Stores.BLOCKING).edit().putBoolean("on", true).commit()
        assertTrue(file.exists())
        settings.section(Stores.BLOCKING).edit().clear().commit()
        assertFalse("a store with nothing in it kept a file", file.exists())
    }

    @Test
    fun the_plain_files_are_read_once_sealed_and_then_deleted() {
        val plain = Plain(
            mutableMapOf(
                Stores.CHAIN.name to mapOf("on" to true, "all_apps" to false, "apps" to setOf("org.example.chat"), "port" to 10_808),
                Stores.LEFT_OUT.name to mapOf("apps" to setOf("org.example.bank")),
                Stores.DNS.name to emptyMap<String, Any>(),
            ),
        )
        val settings = store(plain)
        assertEquals(SealedSettings.State.OPEN, settings.open())
        assertTrue(settings.chain().getBoolean("on", false))
        assertEquals(setOf("org.example.bank"), settings.section(Stores.LEFT_OUT).getStringSet("apps", null))
        assertEquals("every plain file went, the empty one too", setOf(Stores.CHAIN.name, Stores.LEFT_OUT.name, Stores.DNS.name), plain.deleted.toSet())
        assertTrue(file.exists())
        // The next process reads them from the sealed file, with no plain file left.
        val next = store()
        assertFalse(next.chain().getBoolean("all_apps", true))
        assertEquals(10_808, next.chain().getInt("port", 0))
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("org.example"))
    }

    @Test
    fun a_migration_whose_seal_fails_keeps_the_plain_file_until_one_succeeds() {
        val plain = Plain(mutableMapOf(Stores.LEFT_OUT.name to mapOf("apps" to setOf("org.example.bank"))))
        wrap.inner.failing = true
        val settings = store(plain, later = { _, _ -> })
        settings.open()
        assertEquals("read in memory meanwhile", setOf("org.example.bank"), settings.section(Stores.LEFT_OUT).getStringSet("apps", null))
        assertTrue("the plain file went before it was sealed", Stores.LEFT_OUT.name in plain.files)
        assertFalse(file.exists())
        wrap.inner.failing = false
        settings.section(Stores.BLOCKING).edit().putBoolean("on", true).commit()
        assertFalse("the plain file stayed once sealed", Stores.LEFT_OUT.name in plain.files)
        assertEquals(setOf("org.example.bank"), store().section(Stores.LEFT_OUT).getStringSet("apps", null))
    }

    @Test
    fun a_plain_file_beside_a_sealed_one_replaces_its_section() {
        store().chain().edit().putBoolean("on", false).putString("tool", "org.example.tool").commit()
        val plain = Plain(mutableMapOf(Stores.CHAIN.name to mapOf("on" to true, "apps" to setOf("org.example.chat"))))
        val settings = store(plain)
        assertEquals(mapOf("on" to true, "apps" to setOf("org.example.chat")), settings.chain().all)
        assertTrue(plain.files.isEmpty())
        assertEquals(mapOf("on" to true, "apps" to setOf("org.example.chat")), store().chain().all)
    }

    @Test
    fun a_key_lost_for_good_lets_the_settings_go_and_holds_until_the_user_has_read_so() {
        store().chain().edit().putBoolean("on", true).putStringSet("apps", mutableSetOf("org.example.chat")).commit()
        // Key A made anew, as after a reset of the phone's Keystore: the file's tag no longer matches.
        wrap.inner.key = 0x21
        val settings = store()
        assertTrue("the store does not hold the apps", settings.holds)
        assertEquals(SealedSettings.State.OPEN, settings.state)
        assertTrue(settings.lost)
        assertFalse("the chain read on", settings.chain().getBoolean("on", false))
        assertTrue(settings.chain().all.isEmpty())
        assertFalse("the file that cannot open stayed", file.exists())
        assertTrue("the loss was not marked", marker.isFile)
        assertEquals("the loss told no one", 1, changes)
        // A restart before the user read it holds again; nothing was there to open.
        val restarted = store()
        assertTrue(restarted.holds)
        assertTrue(restarted.lost)
        // A setting made meanwhile is sealed under the new key, and the hold stays.
        restarted.section(Stores.BLOCKING).edit().putBoolean("on", true).commit()
        assertTrue(restarted.holds)
        restarted.seen()
        assertFalse(restarted.holds)
        assertFalse(marker.exists())
        assertEquals(3, changes)
        val after = store()
        assertFalse(after.holds)
        assertTrue(after.section(Stores.BLOCKING).getBoolean("on", false))
    }

    @Test
    fun a_key_gone_or_a_damaged_file_is_lost_too() {
        store().section(Stores.DNS).edit().putBoolean("strict", true).commit()
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertTrue(store().lost)
        marker.delete()
        store().section(Stores.DNS).edit().putBoolean("strict", true).commit()
        wrap.inner.key = null
        assertTrue(store().lost)
        marker.delete()
        // Not key A's mark: not a file of this store.
        file.writeBytes(byteArrayOf('b'.code.toByte(), 1, 2, 3, 4, 5, 6))
        assertTrue(store().lost)
    }

    @Test
    fun a_store_that_cannot_be_opened_now_holds_keeps_changes_and_opens_later() {
        store().chain().edit().putBoolean("on", true).putStringSet("apps", mutableSetOf("org.example.chat")).commit()
        val sealedAt = file.readBytes()
        wrap.unavailable = true
        val settings = store()
        assertEquals(SealedSettings.State.CLOSED, settings.open())
        assertTrue(settings.holds)
        assertFalse(settings.lost)
        assertFalse(marker.exists())
        // It reads as empty, and a change made meanwhile is kept, never written over the file it cannot open.
        assertFalse(settings.chain().getBoolean("on", false))
        assertFalse(settings.section(Stores.BLOCKING).edit().putBoolean("on", true).commit())
        assertTrue(settings.section(Stores.BLOCKING).getBoolean("on", false))
        assertArrayEquals(sealedAt, file.readBytes())
        // No read tries again before the pause, however many.
        val tries = wrap.opens
        repeat(100) { settings.chain().getBoolean("on", false) }
        assertEquals(tries, wrap.opens)
        wrap.unavailable = false
        now += SealedSettings.RETRY_MS
        assertTrue("the file's values once it opened", settings.chain().getBoolean("on", false))
        assertTrue("the change made meanwhile", settings.section(Stores.BLOCKING).getBoolean("on", false))
        assertFalse(settings.holds)
        assertEquals("the opening told no one", 2, changes)
        val next = store()
        assertEquals(setOf("org.example.chat"), next.chain().getStringSet("apps", null))
        assertTrue(next.section(Stores.BLOCKING).getBoolean("on", false))
    }

    @Test
    fun the_wipe_takes_every_section_the_file_the_plain_files_and_the_marker() {
        val plain = Plain(mutableMapOf(Stores.NETWORK_PROXY.name to mapOf("through" to setOf("1 proxy.home.arpa 3128"))))
        val settings = store(plain)
        settings.chain().edit().putBoolean("on", true).commit()
        marker.createNewFile()
        plain.files[Stores.BLOCKING.name] = mapOf("on" to true)
        settings.wipe()
        assertFalse(file.exists())
        assertFalse(marker.exists())
        assertTrue(plain.files.isEmpty())
        assertFalse(settings.holds)
        for (section in SealedSettings.SECTIONS) assertTrue(section.name, settings.section(section).all.isEmpty())
        assertTrue(store().chain().all.isEmpty())
    }

    @Test
    fun a_wipe_while_the_tunnel_runs_leaves_the_frozen_copy() {
        val settings = store()
        settings.chain().edit().putBoolean("on", true).putBoolean("all_apps", false).putStringSet("apps", mutableSetOf("org.example.chat")).commit()
        settings.section(Stores.LEFT_OUT).edit().putStringSet("apps", mutableSetOf("org.example.bank")).commit()
        Frozen.hold(settings::section)
        settings.wipe()
        assertFalse(file.exists())
        val chain = ChainSettings.over(settings.chain()) { false }
        assertTrue("the running tunnel's chain went with the disk", chain.on)
        assertEquals(setOf("org.example.chat"), chain.apps)
        assertEquals(setOf("org.example.bank"), LeftOut.over(settings.section(Stores.LEFT_OUT)).apps)
        Frozen.thaw()
        assertFalse(ChainSettings.over(settings.chain()) { false }.on)
    }

    @Test
    fun the_wrap_is_bound_to_the_settings_alone() {
        assertNotEquals(associated(0, Wrap.Part.SETTINGS).toList(), associated(0, Wrap.Part.STATE).toList())
        store().chain().edit().putBoolean("on", true).commit()
        val sealed = file.readBytes().copyOfRange(1, file.length().toInt())
        assertTrue(wrap.inner.unwrap(0, Wrap.Part.SETTINGS, sealed) is Opened.Plain)
        assertEquals("the settings open as the configurations' state", Opened.Lost, wrap.inner.unwrap(0, Wrap.Part.STATE, sealed))
        // What was sealed is zeroed after: the wrap was handed bytes that are all zero now.
        assertTrue(wrap.inner.given.last().all { it == 0.toByte() })
    }

    @Test
    fun the_encoding_reads_back_and_refuses_what_it_did_not_make() {
        val sections = mapOf(
            "chain" to mapOf("on" to true, "port" to 1, "when" to 2L, "share" to 0.25f, "tool" to "ü\tx\n", "apps" to setOf("a", "b")),
            "left_out" to mapOf("apps" to emptySet<String>()),
        )
        val bytes = SealedSettings.encode(sections)
        assertEquals(sections, SealedSettings.decode(bytes))
        assertNull(SealedSettings.decode(ByteArray(0)))
        assertNull(SealedSettings.decode(bytes.copyOf(bytes.size - 1)))
        assertNull(SealedSettings.decode(bytes + 0))
        assertNull(SealedSettings.decode(byteArrayOf(2) + bytes.copyOfRange(1, bytes.size)))
        // A length past the end fails rather than allocates.
        assertNull(SealedSettings.decode(byteArrayOf(1, 0x7f, -1, -1, -1)))
        assertEquals(mapOf("a" to 1, "b" to setOf("x")), SealedSettings.typed(mapOf("a" to 1, "b" to setOf("x"), "c" to null, "d" to listOf(1))))
    }
}
