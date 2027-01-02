package org.visadahyu.datapavan.network

import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.PrivateDns.Setting

/** What the network part says of Private DNS, from Android's own setting, its own network's properties and those of the network beneath (the values alone). */
class PrivateDnsTest {
    private val provider = PrivateDns.Strict("dns.example")
    private val set = Setting("dns.example")
    private val none = Setting(null)

    @Test
    fun theSettingsProviderStandsInWhereTheNetworkNamesNone() {
        // Android 16: both networks came up before Android had the provider for them, and neither names it.
        assertEquals(provider, PrivateDns.of(set, null, false, null))
        assertEquals(provider, PrivateDns.of(set, null, true, null))
        assertEquals(provider, PrivateDns.of(set, "dns.example", true, "dns.example"))
        // From one provider to another: what the own network names is what its look-ups go by until Android writes it anew.
        assertEquals(PrivateDns.Strict("old.example"), PrivateDns.of(set, "old.example", true, "old.example"))
        assertEquals(provider, PrivateDns.of(set, null, false, "old.example"))
    }

    /** Up to Android 16 an answer for the provider's name that comes after the change puts the provider back on that one network, for its look-ups too. */
    @Test
    fun theOwnNetworksProviderOutlastsTheSetting() {
        assertEquals(provider, PrivateDns.of(none, "dns.example", true, null))
    }

    @Test
    fun theNetworkBeneathSaysNothingOnceTheSettingWasRead() {
        assertEquals(PrivateDns.Plain, PrivateDns.of(none, null, false, "left.example"))
        assertEquals(PrivateDns.Network, PrivateDns.of(none, null, true, "left.example"))
    }

    /** 0.3.0's reading, where the setting is refused. */
    @Test
    fun withoutTheSettingAProviderIsReadFromEitherNetwork() {
        assertEquals(provider, PrivateDns.of(null, "dns.example", true, "dns.example"))
        assertEquals(provider, PrivateDns.of(null, null, false, "dns.example"))
        assertEquals(provider, PrivateDns.of(null, "dns.example", true, null))
        assertEquals(provider, PrivateDns.of(null, "dns.example", true, "old.example"))
        assertEquals(PrivateDns.Network, PrivateDns.of(null, null, true, null))
        assertEquals(PrivateDns.Plain, PrivateDns.of(null, null, false, null))
    }

    @Test
    fun automaticIsReadFromTheOwnNetworkAlone() {
        assertEquals(PrivateDns.Network, PrivateDns.of(none, null, true, null))
        assertEquals(PrivateDns.Plain, PrivateDns.of(none, null, false, null))
    }

    @Test
    fun theKeysAreReadAsAndroidReadsThem() {
        assertEquals(set, Setting.of("hostname", null, "dns.example"))
        // The name stays in its key while another mode is on.
        for (mode in listOf("off", "opportunistic")) assertEquals(none, Setting.of(mode, null, "dns.example"))
        for (empty in listOf(null, "")) {
            // No name is off, in Android too.
            assertEquals(none, Setting.of("hostname", null, empty))
            // Nothing set: the phone's default, and "automatic" where it has none.
            assertEquals(none, Setting.of(empty, empty, "dns.example"))
            assertEquals(none, Setting.of(empty, "off", "dns.example"))
            assertEquals(none, Setting.of(empty, "opportunistic", "dns.example"))
            assertEquals(set, Setting.of(empty, "hostname", "dns.example"))
        }
        assertEquals("what is set goes before the default", none, Setting.of("off", "hostname", "dns.example"))
        // A maker's own word says nothing here: the networks answer then.
        assertNull(Setting.of("dns.example", null, "dns.example"))
        assertNull(Setting.of(null, "HOSTNAME", "dns.example"))
    }

    @Test
    fun eachKeyIsAskedByItsName() {
        val keys = mapOf("private_dns_mode" to "hostname", "private_dns_default_mode" to "off", "private_dns_specifier" to "dns.example")
        assertEquals(set, PrivateDnsSetting.read { keys.getValue(it) })
        assertEquals(none, PrivateDnsSetting.read { (keys - "private_dns_mode")[it] })
    }

    /** Android 12 and later throw this for a key that no app may read. */
    @Test
    fun aRefusalIsNoSettingAndNoCrash() {
        assertNull(PrivateDnsSetting.read { throw SecurityException("Settings key: <$it> is not readable.") })
        assertNull(PrivateDnsSetting.read { if (it == "private_dns_specifier") throw IllegalStateException() else "hostname" })
    }

    @Test
    fun theSettingDoesNotPrintTheProvider() {
        assertFalse("example" in set.toString())
        assertFalse("example" in "$set $none ${PrivateDnsWatch.Reading(set)}")
    }

    /** The two threads of a watch, each run by hand, with a setting to read. */
    private class Phone(var setting: Setting?) {
        val reads = ArrayDeque<Runnable>()
        val posts = ArrayDeque<Runnable>()
        var asked = 0
        val heard = mutableListOf<Setting?>()
        val watch: PrivateDnsWatch = PrivateDnsWatch({ asked++; setting }, Executor(reads::add), Executor(posts::add)) { hear() }

        private fun hear() {
            heard += watch.last!!.setting
        }

        fun read() = reads.removeFirst().run()

        fun post() = posts.removeFirst().run()
    }

    @Test
    fun theFirstReadingIsToldWhateverItSays() {
        for (setting in listOf(set, none, null)) {
            val phone = Phone(setting)
            phone.watch.look()
            assertEquals("read on the caller's thread", 0, phone.asked)
            assertNull(phone.watch.last)
            phone.read()
            assertNull("told on the reader's thread", phone.watch.last)
            phone.post()
            assertNotNull(phone.watch.last)
            assertEquals(listOf(setting), phone.heard)
        }
    }

    @Test
    fun nothingIsPostedWhereNothingChanged() {
        for (setting in listOf(set, none, null)) {
            val phone = Phone(setting)
            repeat(3) { phone.watch.look() }
            repeat(3) { phone.read() }
            assertEquals(1, phone.posts.size)
            phone.post()
            phone.watch.look()
            phone.read()
            assertTrue(phone.posts.isEmpty())
            phone.setting = Setting("other.example")
            phone.watch.look()
            phone.read()
            phone.post()
            assertEquals(listOf(setting, Setting("other.example")), phone.heard)
        }
    }

    @Test
    fun nothingIsSaidAfterTheEnd() {
        val phone = Phone(set)
        phone.watch.look()
        phone.read()
        phone.watch.end()
        phone.post()
        phone.watch.look()
        assertTrue(phone.reads.isEmpty())
        assertTrue(phone.heard.isEmpty())
        assertNull(phone.watch.last)

        val told = Phone(set)
        told.watch.look()
        told.read()
        told.post()
        told.watch.end()
        assertNull("the provider's name goes with the run", told.watch.last)
    }

    /** Read in the service's source: what it hears by, where it reads, and that all of it goes with the run. */
    @Test
    fun theServiceFollowsTheSettingAndBothNetworks() {
        val service = source("NetworkVpnService.kt")
        val beneath = service.substringAfter("private val network = object").substringBefore("private val ownNetwork = object")
        assertTrue(Regex("""if \(network != current\) return\s+beneathProperties = properties\s+dnsSetting\?\.look\(\)\s+readPrivateDns\(\)""").containsMatchIn(beneath))
        val own = service.substringAfter("private val ownNetwork = object").substringBefore("private val main = ")
        assertTrue(Regex("""ownProperties = properties\s+dnsSetting\?\.look\(\)\s+readPrivateDns\(\)""").containsMatchIn(own))
        assertEquals("one place writes it, one clears it", 2, Regex("""dnsState\.value = """).findAll(service).count())
        val reading = service.substringAfter("private fun readPrivateDns()").substringBefore("private val ownNetwork")
        assertTrue("nothing is said before the setting was read", "val setting = dnsSetting?.last ?: return" in reading)
        assertTrue("all three", "PrivateDns.of(setting.setting, own, beneathProperties)" in reading)
        assertTrue("a lost network's go", Regex("""beneathState\.value = false\s+beneathProperties = null""").containsMatchIn(beneath))
        assertTrue(
            "all go with the run",
            Regex(
                """dnsSettingEnd\?\.invoke\(\)\s+dnsSettingEnd = null\s+dnsSetting\?\.end\(\)\s+dnsSetting = null\s+""" +
                    """ownProperties = null\s+beneathProperties = null\s+dnsState\.value = null""",
            ).containsMatchIn(service),
        )
        val follow = service.substringAfter("private fun followPrivateDns(handler: Handler) {").substringBefore("\n    }\n")
        assertTrue("kept, to be read and to be ended", "dnsSetting = watch\n" in follow && "dnsSettingEnd = PrivateDnsSetting.follow(" in follow)
        assertTrue(
            "the properties' own values, each in its place",
            "of(setting, own?.privateDnsServerName, own?.isPrivateDnsActive == true, beneath?.privateDnsServerName)" in source("PrivateDns.kt"),
        )
        assertTrue("read on its own thread", "PrivateDnsWatch({ PrivateDnsSetting.read(this) }, dnsSettingReads, { handler.post(it) }, ::readPrivateDns)" in follow)
        assertTrue("heard of before it is read, so that no change falls between", Regex("""PrivateDnsSetting\.follow\(this, handler, watch::look\)\s+watch\.look\(\)""").containsMatchIn(follow))
        assertTrue("with the networks' callbacks", Regex("""registerDefaultNetworkCallback\(ownNetwork, handler\)\s+followPrivateDns\(handler\)""").containsMatchIn(service))
    }

    /** Read in the source: Android's observer hears each of the three keys, on the handler it is given, and is taken back. */
    @Test
    fun everyKeyIsHeard() {
        val follow = source("PrivateDnsSetting.kt").substringAfter("fun follow(").substringBefore("\n    }\n}")
        assertTrue("object : ContentObserver(handler)" in follow)
        assertTrue("override fun onChange(selfChange: Boolean) = changed()" in follow)
        assertTrue("for (key in listOf(MODE, DEFAULT_MODE, SPECIFIER)) resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)" in follow)
        assertTrue("return { resolver.unregisterContentObserver(observer) }" in follow)
    }

    /** The two readers beside the service's own, each off the main thread: the checklist before the tunnel, and the engine's look-up of a WireGuard server's name. */
    @Test
    fun theOtherReadersGoByTheSameRule() {
        assertTrue("the active network as the one beneath", "PrivateDns.of(PrivateDnsSetting.read(context), null, active) is PrivateDns.Strict" in source("setup/PhoneFacts.kt"))
        val resolve = source("NetworkVpnService.kt").substringAfter("fun resolveEndpoint(name: String): String? {").substringBefore("\n    }\n")
        assertTrue("PrivateDns.of(PrivateDnsSetting.read(this), connectivity.getLinkProperties(network)) != PrivateDns.Plain" in resolve)
        // Android's own two words for it, and not this code's "PrivateDnsServerName".
        val read = Regex("""\b(privateDnsServerName|isPrivateDnsActive)\b""")
        val readers = File(SOURCES).walk().filter { it.extension == "kt" && it.name != "PrivateDns.kt" && read.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals("only the dump looks at a network's properties past the rule", listOf("NetworkVpnService.kt"), readers)
    }

    /** The name is the user's choice: neither the reading nor its refusal is logged, and the dump's line says only what was read. */
    @Test
    fun noNewPlaceNamesTheProvider() {
        assertFalse("Log." in source("PrivateDnsSetting.kt"))
        assertFalse("Log." in source("PrivateDns.kt"))
        val line = source("NetworkVpnService.kt").substringAfter("writer.println(\"private-dns \$dns\")").substringBefore("// Always-on and lockdown")
        assertTrue(Regex("""^\s+//[^\n]*\n\s+//[^\n]*\n\s+if \(debuggable\) \{""").containsMatchIn(line))
        assertEquals("the setting's words", 1, Regex("""writer\.println""").findAll(line).count())
        assertTrue("\"private-dns-from setting \$setting networks \${named" in line)
    }

    private fun source(path: String) = File("$SOURCES/$path").readText()

    private companion object {
        const val SOURCES = "src/main/java/org/visadahyu/datapavan/network"
    }
}
