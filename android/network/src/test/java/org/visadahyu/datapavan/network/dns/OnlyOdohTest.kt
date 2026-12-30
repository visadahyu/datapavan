package org.visadahyu.datapavan.network.dns

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.dns.OnlyOdoh.Button
import org.visadahyu.datapavan.network.dns.OnlyOdoh.Line
import org.visadahyu.datapavan.network.dns.OnlyOdoh.Notice
import org.visadahyu.datapavan.network.dns.OnlyOdoh.Says

/**
 * "Only Oblivious DoH" (ADR 0042) as the screens and the notifications say it: over every state the engine can tell, what is said
 * is what it holds; and where the service and the screens act by it, read in the sources.
 */
class OnlyOdohTest {
    private fun status(only: String, way: String = "none") = DnsStatus.parse("way $way\nstrict 1\nonly-odoh $only\nvalidated 1\nheld 0\n")

    private fun says(
        status: DnsStatus?,
        privateDnsStrict: Boolean = false,
        held: Boolean = false,
        network: Boolean = true,
        notify: Boolean = true,
        profile: Boolean = false,
        wiped: Boolean = false,
    ) = OnlyOdoh.says(status, privateDnsStrict, held, network, notify, profile, wiped)

    @Test
    fun whileNamesHaveNoAnswerTheScreenSaysSoWithTheWayBack() {
        assertEquals(Says(Line.FAILING, Button.PAUSE, Notice.FAILING), says(status("on", "failing 12")))
        assertEquals("a moment without an answer is no news", Notice.NONE, says(status("on", "failing 9")).notice)
        assertEquals(Notice.FAILING, says(status("on", "failing 10")).notice)
        assertEquals("only where the user has it on", Notice.NONE, says(status("on", "failing 60"), notify = false).notice)
        for (way in listOf("none", "odoh numa cloudflare", "odoh-tool numa cloudflare")) assertEquals(way, Says(), says(status("on", way)))
    }

    @Test
    fun aPauseIsSaidWithItsEndAndItsNoticeWhateverTheUserChoseOfTheOther() {
        assertEquals(Says(Line.PAUSED, Button.END, Notice.PAUSED), says(status("paused 3540", "doh-target cloudflare"), notify = false))
        assertEquals("nothing asked yet since the tap", Says(Line.PAUSED, Button.END, Notice.PAUSED), says(status("paused 3600", "none")))
        assertEquals("nothing else answers either", Says(Line.PAUSED_FAILING, Button.END, Notice.PAUSED), says(status("paused 3000", "failing 20")))
    }

    /**
     * Private DNS set to a provider: apps' names go past Datapavan, the provider's own does not. Android looks it up through the
     * tunnel (docs/ci-flakes.md, CI runs 49141156253 and 49556583015: no answer to it, and the phone resolved nothing), so that
     * with no answer there no app has a name; the review of 2026-12-26 found that nothing said so and nothing led back.
     */
    @Test
    fun underPrivateDnsSetToAProviderNamesWithoutAnAnswerAreSaidToo() {
        assertEquals(Says(Line.FAILING_PROVIDER, Button.PAUSE, Notice.FAILING), says(status("on", "failing 12"), privateDnsStrict = true))
        assertEquals(Says(Line.PAUSED_FAILING_PROVIDER, Button.END, Notice.PAUSED), says(status("paused 60", "failing 12"), privateDnsStrict = true))
        assertEquals(Says(Line.PAUSED, Button.END, Notice.PAUSED), says(status("paused 60", "doh-target a"), privateDnsStrict = true))
        assertEquals(Says(), says(status("on", "odoh a b"), privateDnsStrict = true))
        for (name in listOf("dns_only_odoh_failing_provider", "dns_only_odoh_paused_failing_provider")) {
            // Only while Android has no address of the provider: with one, apps' names go there whatever Datapavan can do.
            assertTrue(name, said(name).contains("while it has none, no app can look up names"))
        }
        assertTrue("itself, which Android looks up through Datapavan" in said("dns_only_odoh_private_dns"))
    }

    /** In airplane mode apps ask for names too, and none has an answer: nothing is said of the relays, nor a way offered to loosen the switch. */
    @Test
    fun withoutANetworkNothingIsSaidOfTheRelays() {
        for (strict in listOf(false, true)) {
            assertEquals(Says(), says(status("on", "failing 60"), privateDnsStrict = strict, network = false))
            assertEquals(Says(Line.PAUSED, Button.END, Notice.PAUSED), says(status("paused 60", "failing 20"), privateDnsStrict = strict, network = false))
        }
    }

    /**
     * Nor does the line of the names' way take its place: until 2026-12-26 it said there, in airplane mode, that no encrypted way
     * answers on this network and that strict is on.
     */
    @Test
    fun withoutANetworkTheLineOfTheNamesWayIsNotShown() {
        assertTrue(said("dns_now_failing").startsWith("No encrypted way answers on this network"))
        val section = code("ui/DnsSection.kt")
        section.has("OnlyOdohLine(view.says, view.pausedUntil, actions.onPause)", "if (view.network && (view.status?.failingSeconds == null || view.says.line == OnlyOdoh.Line.NONE)) Now(view, catalogue)")
        assertEquals("the one place that shows it", 1, Regex("(?<!fun )\\bNow\\(view, catalogue\\)").findAll(section).count())
        code("MainActivity.kt").has("private fun readDns() {", "network = NetworkVpnService.beneath.value, )")
    }

    /** Over every state: with the switch off, no engine, or every app held, nothing is said of it; and never a notification that would tell. */
    @Test
    fun nothingIsSaidThatTheEngineDoesNotHold() {
        val failing = setOf(Line.FAILING, Line.FAILING_PROVIDER)
        val paused = setOf(Line.PAUSED, Line.PAUSED_FAILING, Line.PAUSED_FAILING_PROVIDER)
        val ways = listOf("off", "none", "odoh a b", "odoh-tool a b", "doh-target a", "preset p", "choice", "fallback 30", "failing 0", "failing 30")
        for (way in ways) for (only in listOf("on", "off", "paused 1", "paused 3600")) for (bits in 0 until 64) {
            fun bit(n: Int) = bits shr n and 1 == 1
            val said = says(status(only, way), bit(0), bit(1), bit(5), bit(2), bit(3), bit(4))
            val what = "$way, $only, $bits: $said"
            if (only == "off" || bit(1)) assertEquals(what, Says(), said)
            if (bit(3) || bit(4)) assertEquals("the profile, or after a wipe: $what", Notice.NONE, said.notice)
            assertEquals("the pause is ended where it is said: $what", said.button == Button.END, said.line in paused)
            assertEquals("and begun where names have no answer: $what", said.button == Button.PAUSE, said.line in failing)
            // Whoever is without an answer is told, whatever else is set.
            assertEquals(what, only == "on" && way.startsWith("failing") && !bit(1) && bit(5), said.line in failing)
            assertEquals(what, only.startsWith("paused") && !bit(1), said.line in paused)
            if (only.startsWith("paused") && !bit(1)) assertEquals("a pause is always said: $what", Button.END, said.button)
            // Under Private DNS set to a provider apps' names do not come here: in words of its own.
            assertEquals(what, bit(0) && bit(5) && way.startsWith("failing") && said.line != Line.NONE, said.line in setOf(Line.FAILING_PROVIDER, Line.PAUSED_FAILING_PROVIDER))
        }
        assertEquals(Says(), says(null))
    }

    @Test
    fun theNoticeIsLookedAtAgainOnceTenSecondsHavePassed() {
        assertEquals(10_000L, OnlyOdoh.lookAgainMs(status("on", "failing 0")))
        assertEquals(1_000L, OnlyOdoh.lookAgainMs(status("on", "failing 9")))
        assertNull(OnlyOdoh.lookAgainMs(status("on", "failing 10")))
        for (only in listOf("off", "paused 60")) assertNull(only, OnlyOdoh.lookAgainMs(status(only, "failing 3")))
        assertNull(OnlyOdoh.lookAgainMs(status("on", "none")))
        assertNull(OnlyOdoh.lookAgainMs(null))
    }

    /** No name has a way while the switch is on, unanswered and not paused; the pause or an answer gives one back, whatever is then said. */
    @Test
    fun namesAreOutUntilThePauseOrAnAnswer() {
        assertTrue(OnlyOdoh.out(status("on", "failing 0")))
        assertTrue(OnlyOdoh.out(status("on", "failing 300")))
        assertFalse("answered", OnlyOdoh.out(status("on", "none")))
        for (ways in listOf("none", "failing 3")) for (only in listOf("paused 60", "off")) assertFalse("$only, $ways", OnlyOdoh.out(status(only, ways)))
        assertFalse(OnlyOdoh.out(null))
    }

    private fun askIn(
        status: DnsStatus?, privateDnsStrict: Boolean = true, network: Boolean = true, portal: Boolean = false, screenOn: Boolean = true,
        profile: Boolean = false, wiped: Boolean = false, sinceAskedMs: Long = Long.MAX_VALUE,
    ) = OnlyOdoh.askInMs(status, privateDnsStrict, network, portal, screenOn, profile, wiped, sinceAskedMs)

    /**
     * When the engine asks a relay itself, over every state: only while no name has a way under a provider, with a network that is
     * no captive portal, the screen on, and neither the profile nor a wipe.
     */
    @Test
    fun aRelayIsAskedOnlyWhileNamesAreOutUnderAProviderWithTheScreenOn() {
        val ways = listOf("off", "none", "odoh a b", "odoh-tool a b", "doh-target a", "fallback 90", "failing 0", "failing 90")
        for (way in ways) for (only in listOf("on", "off", "paused 1", "paused 3600")) for (bits in 0 until 64) {
            fun bit(n: Int) = bits shr n and 1 == 1
            val wait = askIn(status(only, way), bit(0), bit(1), bit(2), bit(3), bit(4), bit(5))
            val asks = only == "on" && way.startsWith("failing") && bit(0) && bit(1) && !bit(2) && bit(3) && !bit(4) && !bit(5)
            assertEquals("$way, $only, $bits", if (!asks) null else if (way == "failing 0") 60_000L else 0L, wait)
        }
        assertNull(askIn(null))
    }

    /** Not as names go out, when a lookup has just asked, and not within a minute of the last time, whichever is later. */
    @Test
    fun aRelayIsAskedAMinuteAfterNamesWentOutAndAMinuteAfterTheLastTime() {
        assertEquals(60_000L, askIn(status("on", "failing 0")))
        assertEquals(1_000L, askIn(status("on", "failing 59")))
        assertEquals(0L, askIn(status("on", "failing 60")))
        assertEquals(60_000L, askIn(status("on", "failing 900"), sinceAskedMs = 0))
        assertEquals(1L, askIn(status("on", "failing 900"), sinceAskedMs = 59_999))
        assertEquals(0L, askIn(status("on", "failing 900"), sinceAskedMs = 60_000))
        assertEquals("names went out again since", 45_000L, askIn(status("on", "failing 15"), sinceAskedMs = 40_000))
        // A clock that jumped, and one that cannot be read: a minute at the most, and no number too large.
        assertEquals(60_000L, askIn(status("on", "failing 900"), sinceAskedMs = -3_600_000))
        assertEquals(0L, askIn(status("on", "failing ${Long.MAX_VALUE}")))
    }

    /** The service's loop over [RelayAsks]: it looks at each change, and again once the wait that it was given is over. */
    private inner class Phone {
        var at = 5_000_000L
        var outSince: Long? = at
        var only = "on"
        var strict = true
        var network = true
        var portal = false
        var screen = true
        var profile = false
        var wiped = false
        val asked = mutableListOf<Long>()
        private val began = at
        private var next: Long? = null
        private val asks = RelayAsks({ at }) { asked += (at - began) / 1_000 }

        init { look() }

        private fun look() {
            val way = outSince?.let { "failing ${(at - it) / 1_000}" } ?: "none"
            next = asks.look { askIn(status(only, way), strict, network, portal, screen, profile, wiped, it) }?.let { at + it }
        }

        fun changes(what: Phone.() -> Unit) = what().also { look() }

        fun passes(seconds: Int) {
            val until = at + seconds * 1_000L
            while (true) {
                at = next?.takeIf { it <= until } ?: break
                look()
            }
            at = until
        }
    }

    @Test
    fun onceAMinuteForAsLongAsNamesAreOut() {
        val phone = Phone()
        phone.passes(600)
        assertEquals((1L..10L).map { it * 60 }, phone.asked)
        // Looked at again and again, as each change of the names' notifications does: no question more, and none later.
        val busy = Phone()
        repeat(600) { busy.passes(1); busy.changes {} }
        assertEquals((1L..10L).map { it * 60 }, busy.asked)
    }

    /** The screen on for ten seconds and off for ten, again and again: none while it is off, and never two within a minute. */
    @Test
    fun theScreenGoingOnAndOffAsksNoMoreThanOnceAMinute() {
        val phone = Phone()
        repeat(60) { n ->
            phone.passes(10)
            phone.changes { screen = n % 2 == 1 }
        }
        assertEquals(listOf(60L, 120, 180, 240, 300, 360, 420, 480, 540, 600), phone.asked)
        for (at in phone.asked) assertEquals("the screen is on at $at", 0L, at / 10 % 2)
        // Off for an hour: none, and one as it comes on; not another as it does so again.
        phone.changes { screen = false }
        phone.passes(3_600)
        assertEquals(10, phone.asked.size)
        repeat(3) { phone.changes { screen = true }; phone.passes(5); phone.changes { screen = false }; phone.passes(5) }
        assertEquals(4_200L, phone.asked.last())
        assertEquals(11, phone.asked.size)
    }

    /** Another network, or an engine that takes over, on which names went out again: a minute from then, and from the last question. */
    @Test
    fun aChangeOfNetworkInTheMiddleBeginsTheMinuteAnew() {
        val phone = Phone()
        phone.passes(50)
        phone.changes { outSince = null; network = false }
        phone.passes(5)
        phone.changes { network = true }
        phone.passes(5)
        phone.changes { outSince = at }
        phone.passes(59)
        assertEquals(emptyList<Long>(), phone.asked)
        phone.passes(1)
        assertEquals(listOf(120L), phone.asked)
        // Names back by the answer and gone within a second: the next is a minute later all the same.
        phone.changes { outSince = null }
        phone.passes(1)
        phone.changes { outSince = at }
        phone.passes(120)
        assertEquals(listOf(120L, 181, 241), phone.asked)
    }

    /** What ends the state ends the asking, and nothing of it is left waiting. */
    @Test
    fun whereNamesAreNoLongerOutNothingIsAsked() {
        val ends = mapOf<String, Phone.() -> Unit>(
            "names back" to { outSince = null }, "the switch off" to { only = "off" }, "the pause" to { only = "paused 3600" },
            "the provider gone" to { strict = false }, "no network" to { network = false }, "a captive portal" to { portal = true },
            "the profile" to { profile = true }, "a wipe" to { wiped = true }, "the screen off" to { screen = false },
        )
        for ((what, end) in ends) {
            val phone = Phone()
            phone.passes(70)
            phone.changes(end)
            phone.passes(3_600)
            assertEquals(what, listOf(60L), phone.asked)
        }
        // Untold of the end, as at a wipe: seen as the wait is over.
        val phone = Phone()
        phone.passes(70)
        phone.wiped = true
        phone.passes(3_600)
        assertEquals(listOf(60L), phone.asked)
    }

    /**
     * A relay that answers the engine's question late and no name: names have a way again every few seconds, and each time none.
     * Android is told of it once a minute at the most; of what the user did at once.
     */
    @Test
    fun androidIsToldOnceAMinuteAtTheMostThatARelayAnswers() {
        assertFalse(OnlyOdoh.tells(status("on"), 0))
        assertFalse(OnlyOdoh.tells(status("on"), 59_999))
        assertTrue(OnlyOdoh.tells(status("on"), 60_000))
        assertTrue("the pause", OnlyOdoh.tells(status("paused 3600"), 0))
        assertTrue("the switch turned off", OnlyOdoh.tells(status("off"), 0))
    }

    /** The end as a time: the same from one second's reading to the next, and another where the phone's clock was set. */
    @Test
    fun theEndOfThePauseIsATimeThatDoesNotGoToAndFro() {
        val at = OnlyOdoh.until(1_000_000, 3_600, null)
        assertEquals(4_600_000L, at)
        assertEquals(at, OnlyOdoh.until(1_001_400, 3_599, at))
        assertEquals(at, OnlyOdoh.until(1_010_900, 3_588, at))
        assertEquals("the clock was set an hour on", 8_200_000L, OnlyOdoh.until(4_600_000, 3_600, at))
        assertEquals("tapped again", 4_700_000L, OnlyOdoh.until(1_100_000, 3_600, at))
        assertNull(OnlyOdoh.until(1_000_000, null, at))
    }

    private val strings: Map<String, String> by lazy {
        val files = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter { it.isFile }
        files.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until nodes.length).map { nodes.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'").replace("\\\"", "\"") }
        }.toMap()
    }

    private fun said(name: String) = strings.getValue(name)

    /** ADR 0025's words: facts, and none that judges; and the promise no wider than what is held (the audit's M5). */
    @Test
    fun theWordsAreFactsAndPromiseNoMoreThanIsHeld() {
        val ours = strings.filterKeys {
            it.startsWith("dns_only_odoh") || it.startsWith("dns_no_answer") || it.startsWith("dns_paused") || it.startsWith("unnamed_lookups_only") ||
                it.startsWith("tunnel_state_name") || it in setOf("dns_odoh_detail_only", "dns_strict_part", "dns_own_server", "dns_notify_no_answer", "dns_names_channel")
        }
        assertEquals("a string of the switch that no test reads", 31, ours.size)
        val judging = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spying", "secretly", "malicious", "threat", "risk", "normal", "expected",
            "safe", "secure", "private", "anonymous", "dangerous", "always", "never",
        )
        for ((name, text) in ours) for (word in judging) {
            assertFalse("$name: $word", Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
        }
        // Not every name: those of apps that go directly; and the target could guess, as PRIVACY.md says.
        assertTrue(said("dns_only_odoh_does").startsWith("When an app that goes directly looks up a name, the lookup goes by Oblivious DoH or gets no answer."))
        assertTrue("could guess" in said("dns_only_odoh_does"))
        assertTrue("no tool of yours carries them" in said("dns_only_odoh_does"))
        assertTrue("again on each such network" in said("dns_only_odoh_servers"))
        assertTrue("with encryption or without it" in said("dns_own_server"))
        // The pause: how long, what it shows and to whom, and its end as a time wherever it goes on.
        assertTrue("one hour" in said("dns_only_odoh_pause") && "an hour" in said("dns_only_odoh_pause_does"))
        for (name in listOf("dns_only_odoh_pause_does", "dns_only_odoh_paused", "dns_paused_text")) {
            assertTrue(name, "both your address and the names" in said(name))
        }
        for (name in listOf("dns_only_odoh_paused", "dns_only_odoh_paused_failing", "dns_only_odoh_paused_failing_provider", "dns_paused_text")) assertTrue(name, "%1\$s" in said(name))
    }

    /** Whoever holds the phone reads the notifications: none names a setting, a tool, a configuration or a word of this switch (the audit's M10). */
    @Test
    fun theNotificationsNameNoSetting() {
        for (name in listOf("dns_no_answer_title", "dns_no_answer_text", "dns_paused_title", "dns_paused_text", "dns_names_channel", "dns_only_odoh_end")) {
            for (word in listOf("oblivious", "odoh", "strict", "only", "you chose", "tool", "wireguard", "tunnel", "setting", "vpn")) {
                assertFalse("$name: $word", word in said(name).lowercase())
            }
        }
    }

    /**
     * Under ADR 0047's profile the pause ends when the screen turns off, and there is no notification: said wherever the pause is
     * offered or goes on, since "until 15:40" alone would leave names without an answer untold (the review of 2026-12-26).
     */
    @Test
    fun underTheProfileItIsSaidThatThePauseEndsWithTheScreen() {
        val words = said("dns_only_odoh_pause_profile")
        assertTrue("the screen turns off" in words && "No notification" in words && "Keep nothing on this phone" in words)
        val section = code("ui/DnsSection.kt")
        section.has("OnlyOdoh.Button.END -> { PauseUnderProfile()")
        section.has("private fun PauseUnderProfile() {", "if (profile) Text(stringResource(R.string.dns_only_odoh_pause_profile)")
        section.has("internal fun PauseOnlyOdoh(onPause: () -> Unit) {", "R.string.dns_only_odoh_pause_does", "PauseUnderProfile() }")
    }

    /**
     * On Android 10 the tool leaves the VPN some time before the questions stop (ADR 0066, decision 5), and its server's name goes to
     * the network's resolver from then on: the screen does not say meanwhile that the switch holds for it.
     */
    @Test
    fun onceTheToolIsOutTheSwitchIsNotSaidToHoldForItsNames() {
        assertTrue("does not hold for those lookups" in said("dns_only_odoh_tool_out") && "go to the network" in said("dns_only_odoh_tool_out"))
        code("ui/DnsSection.kt").has(
            "around.stoppedTool -> add(R.string.owners_stopped_tool)", "around.toolOut -> add(R.string.dns_only_odoh_tool_out)",
            "around.servers -> add(R.string.dns_only_odoh_servers)",
        )
        code("ui/NetworkScreen.kt").has("toolOut = owners?.toolOut == true")
    }

    private val main = File("src/main/java/org/visadahyu/datapavan/network")

    /** A source file as one line, without its comments. */
    private fun code(name: String) = File(main, name).readLines()
        .filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }
        .joinToString(" ").replace("org.visadahyu.datapavan.network.", "").replace(Regex("\\s+"), " ")

    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place", at >= 0)
        at + part.length
    }

    /**
     * Where the service acts by it, which runs on a phone alone: the notifications are read anew at each change the engine tells
     * of, taken away with the tunnel, and one of the pause carries its end; the pause's end from a locked phone; the setting's
     * change settles the resolver's proxy, whose global one given by a name no longer counts.
     */
    @Test
    fun theServiceActsByIt() {
        val service = code("NetworkVpnService.kt")
        service.has("fun dnsChanged() { main.post(::showDnsNotice)")
        // Once names have a way again under a provider, Android looks up the provider's name at once, not after its own long wait.
        service.has("private fun showDnsNotice()", "if (!active) return", "namesOut(status) askRelay()", "OnlyOdoh.says(")
        service.has(
            "val back = namesWereOut && !out namesWereOut = out",
            "if (back && dns.OnlyOdoh.tells(status, SystemClock.elapsedRealtime() - toldAndroidAt)) providerAgain()",
        )
        // Nor on another network, or once this one is validated: none of them ends Android's wait for the tunnel. Never without one.
        service.has("Engine.nativeNetworkChanged(dns, another)", "if (another) providerAgain()", "override fun onLost(")
        service.has("val since = validated && toldDnsNetwork?.validated == false tellDnsNetwork(", "if (since) providerAgain()")
        service.has(
            "private fun providerAgain() { if (current == null || dnsState.value !is PrivateDns.Strict || !insideOwnTunnel()) return",
            "toldAndroidAt = SystemClock.elapsedRealtime()", "connectivity.reportNetworkConnectivity(it, true)",
        )
        val notice = service.substring(service.indexOf("private fun showDnsNotice()"))
        notice.has(
            "if (!active) return", "OnlyOdoh.says( status, dnsState.value is PrivateDns.Strict, held, beneathState.value, notify, org.visadahyu.datapavan.safety.Profile.on(this), Frozen.on, )",
            "Kind.DNS_NO_ANSWER, notice == dns.OnlyOdoh.Notice.FAILING", "Kind.DNS_PAUSED, notice == dns.OnlyOdoh.Notice.PAUSED",
            "ends = Notices.Ends( left, R.string.dns_only_odoh_end,", "setAction(ACTION_END_NAMES_PAUSE)", "OnlyOdoh.lookAgainMs(status)",
        )
        service.has("current = network applyInternet() beneathState.value = true", "current = null applyInternet() beneathState.value = false", "Engine.nativeNetworkChanged(\"\", true) told = null toldDns = null showDnsNotice()")
        service.has("ACTION_END_NAMES_PAUSE -> if (active) Engine.nativePauseOnlyOdoh(false)")
        service.has("Engine.nativeStop()", "Notices.show(this, Notices.Kind.DNS_NO_ANSWER, false)", "Notices.show(this, Notices.Kind.DNS_PAUSED, false)")
        service.has("fun handNames(context: android.content.Context): IntArray {", "DnsSettings.apply(context)", "it.active }?.recomputeResolverProxy()")
        service.has("NetworkProxy.of(globalProxy()), onlyOdoh = dns.DnsSettings.of(this).onlyOdoh || settingsHeld,")
        // The engine asks a relay itself, by a clock that nobody sets: looked at with the names' state, the screen, the provider and a portal.
        service.has("dns.RelayAsks(SystemClock::elapsedRealtime) { Engine.nativeAskRelay() }")
        service.has(
            "private fun askRelay() { main.removeCallbacksAndMessages(relayAsk) if (!active) return", "relayAsks.look { since ->",
            "OnlyOdoh.askInMs( status, dnsState.value is PrivateDns.Strict, beneathState.value, toldDnsNetwork?.portal == true, " +
                "getSystemService(android.os.PowerManager::class.java).isInteractive, " +
                "org.visadahyu.datapavan.safety.Profile.on(this), Frozen.on, since, )",
            "again?.let { main.postDelayed(::askRelay, relayAsk, it) }",
        )
        service.has("(was is PrivateDns.Strict) != (dnsState.value is PrivateDns.Strict)) main.post { if (active) applyProxies().also { askRelay() } }")
        service.has("Engine.nativeDnsNetwork(now.portal, now.validated, now.domains) if (now.portal != before.portal) askRelay()")
        service.has("Engine.nativeStop()", "main.removeCallbacksAndMessages(relayAsk)", "active = false")
        service.has("fun screenTurned() { instance?.askRelay() }")
        code("Notices.kt").has("if (end != null) setActions(end)", "notice.setActions(end).setTimeoutAfter(ends.afterMs)")
        val process = code("NetworkProcess.kt")
        process.has("endPause = { Engine.nativePauseOnlyOdoh(false) },")
        process.has("override fun onReceive(context: Context, intent: Intent) {", "screenFlow.value.copy(on = on, ons = ons) NetworkVpnService.screenTurned()")
        process.has("fun apply(context: Context)", "NetworkVpnService.noticeNames()", "fun wipeIfPending")
        // A wipe leaves a pause to its end: one cut then would be a sign of it.
        val wipe = process.substring(process.indexOf("fun wipeIfPending"), process.indexOf("LOG_WAIT_S = "))
        assertFalse("nativePauseOnlyOdoh" in wipe)
        // The screen draws the switch as the engine has it, and hands every change under the one lock.
        val screen = code("MainActivity.kt")
        screen.has("onlyOdoh = status?.onlyOdoh ?: settings.onlyOdoh,")
        screen.has("NetworkVpnService.handNames(this) runOnUiThread(::readDns)")
        assertFalse("DnsSettings.apply(" in screen)
        // One place has the engine ask, in the one process that the service runs in: two would each keep a minute of their own.
        val sources = main.walk().filter { it.extension == "kt" && it.name != "Engine.kt" }.map { it.relativeTo(main).path }
        assertEquals(listOf("NetworkVpnService.kt"), sources.filter { "nativeAskRelay" in code(it) }.toList())
        assertEquals(1, Regex("nativeAskRelay").findAll(service).count())
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val declared = manifest.substring(manifest.indexOf("NetworkVpnService\"")).substringBefore(">")
        assertTrue(declared, "android:process=\":network\"" in declared)
        code("dns/DnsSettings.kt").has("fun apply(context: Context): IntArray = synchronized(handing) { val (relays, targets, pairs, presets) = tables(context) Engine.nativeDns(")
    }
}
