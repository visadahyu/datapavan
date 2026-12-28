package org.visadahyu.datapavan.network.setup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.PrivateDns
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.SendMarks
import org.visadahyu.datapavan.network.summary.NoticeDays
import org.visadahyu.datapavan.setup.SummaryChoice

/** The setup checklist's rules (W9, part 2): each item's state from the phone's facts, and what it says. */
class ChecklistTest {
    private val battery = Checklist.Battery(ignoringOptimisations = false, backgroundRestricted = false, bucket = 10, pauseIfUnusedOff = true)

    private fun facts(
        sdk: Int = 35,
        running: Boolean = true,
        profile: Boolean = false,
        retentionAsked: Boolean = true,
        dns: Checklist.Dns = Checklist.Dns.PLAIN,
        alwaysOn: Boolean? = true,
        lockdown: Boolean? = true,
        otherVpn: Boolean = false,
        tool: Boolean = false,
        restarted: Boolean = false,
        battery: Checklist.Battery = this.battery,
        localNetwork: Boolean? = null,
        notifications: Boolean = true,
        leftOut: Int = 0,
    ) = Checklist.Facts(
        sdk, running, profile, retentionAsked, SummaryChoice.ON, notifications, localNetwork, dns, alwaysOn, lockdown, otherVpn, tool, restarted,
        battery, tilesAdded = false, leftOut = leftOut,
    )

    private fun state(facts: Checklist.Facts, kind: Checklist.Kind) = Checklist.items(facts).single { it.kind == kind }.state

    /** Everything as recommended: nothing needs attention. */
    @Test
    fun all_set_needs_no_attention() {
        assertEquals(0, Checklist.attention(facts()))
        assertFalse(Checklist.items(facts()).any { it.kind == Checklist.Kind.LOCAL_NETWORK })
        assertEquals(Checklist.State.OK, state(facts(sdk = 37, localNetwork = true), Checklist.Kind.LOCAL_NETWORK))
        assertEquals(Checklist.State.ATTENTION, state(facts(sdk = 37, localNetwork = false), Checklist.Kind.LOCAL_NETWORK))
        assertEquals(Checklist.State.ATTENTION, state(facts(notifications = false), Checklist.Kind.NOTIFICATIONS))
    }

    /** What shows of the microphone and the cameras outside the app is recommended to nobody: chosen or not, there is nothing to look at. */
    @Test
    fun what_shows_of_the_sensors_is_never_recommended() {
        for (chosen in listOf(false, true)) for (profile in listOf(false, true)) for (reach in Checklist.Reach.entries) {
            assertEquals(Checklist.State.INFO, state(facts(profile = profile).copy(sensors = chosen, events = chosen, eventsReach = reach), Checklist.Kind.SUMMARY))
        }
    }

    /** Under the notice's switch: that it does not show, and why, where it is on and Android keeps it back; and the profile's own word. */
    @Test
    fun a_notice_that_cannot_show_says_so() {
        val strings = english()
        fun words(events: Boolean, reach: Checklist.Reach, profile: Boolean = false) =
            Checklist.eventsWords(facts(profile = profile).copy(events = events, eventsReach = reach))?.let(strings::getValue)
        assertEquals(null, words(events = true, Checklist.Reach.SHOWS))
        for (reach in Checklist.Reach.entries) assertEquals("off, there is nothing to say", null, words(events = false, reach))
        assertEquals("Notifications are off for Datapavan, so this notice does not show.", words(events = true, Checklist.Reach.NOT_ALLOWED))
        assertEquals("This notice is turned off in Android\\'s settings, so it does not show.", words(events = true, Checklist.Reach.CHANNEL_OFF))
        for (events in listOf(false, true)) assertEquals("With Keep nothing on this phone on, there is no such notice.", words(events, Checklist.Reach.SHOWS, profile = true))
        val question = strings.getValue(R.string.setup_events_who)
        assertTrue(question.contains("Anyone who unlocks the phone can read it") && question.contains("keeps it there for 24 hours") && question.contains("No notice does not mean that nothing was in use."))
        assertTrue("silence is in the number", strings.getValue(R.string.setup_events_what).contains("So does a use to which Android gave silence."))
        assertTrue("who is told may be who put an app there", question.contains("someone who put an app on this phone may read it too"))
        assertTrue("a recording of the call itself", strings.getValue(R.string.setup_events_what).contains("both started and ended, such as a recording of that call, never counts."))
        assertTrue("a screen reader reads the switch alone", strings.getValue(R.string.setup_events_switch).let { "notice" in it && "microphone" in it })
        val onboarding = File("src/main/java/org/visadahyu/datapavan/network/setup/SetupScreens.kt").readText().substringAfter("internal fun ProfileStep(").substringBefore("\n}\n")
        assertFalse("never asked at onboarding", "EventsQuestion" in onboarding)
    }

    /**
     * Under the switch of the marks in the notice: that there are none without a history of the days, whether it is on or not; and once too many
     * came, that the notice counts none and the app shows them all the same. Before the switch stand the amounts and the bound, by their own numbers.
     */
    @Test
    fun the_marks_in_the_notice_say_what_they_need_and_when_they_stop() {
        val strings = english()
        fun words(marks: Boolean, history: Boolean, stopped: Boolean, profile: Boolean = false) =
            Checklist.marksWords(facts(profile = profile).copy(marks = marks, marksHistory = history, marksStopped = stopped))?.let(strings::getValue)
        for (marks in listOf(false, true)) assertTrue(words(marks, history = false, stopped = false)!!.startsWith("There are no marks without records for 30 days, or each app\\'s largest days kept."))
        assertEquals(null, words(marks = true, history = true, stopped = false))
        assertEquals("off, it stopped nothing", null, words(marks = false, history = true, stopped = true))
        assertEquals(null, words(marks = true, history = false, stopped = true, profile = true))
        val refused = facts().copy(marksRefused = true, marksHistory = false)
        assertEquals("the review's minor 8", "Datapavan could not keep on this phone what this needs, so it stays off.", Checklist.marksWords(refused)?.let(strings::getValue))
        assertEquals("on, it was not refused", R.string.setup_marks_needs, Checklist.marksWords(refused.copy(marks = true)))
        val stopped = words(marks = true, history = true, stopped = true)!!
        assertTrue(stopped, "since they came on more than ${NoticeDays.MOST_DAYS} of the last ${NoticeDays.DAYS} days" in stopped)
        assertTrue(stopped, "Marks still show in \\\"Now\\\" and in each app\\'s history." in stopped && "again by itself" in stopped)
        val said = MARKS_WORDS.map(strings::getValue)
        assertTrue(said[0], SendMarks.S3.firstTracker == 1_000_000L && SendMarks.S3.firstLeast == 1_000_000L && "a first send of 1 MB or more" in said[0])
        assertTrue(said[0], SendMarks.S3.margin == 3 && SendMarks.S3.aboveLeast == 5_000_000L && "above three times the most before and at least 5 MB above it" in said[0])
        assertTrue(said[0], "It names no app and no kind of destination." in said[0])
        for (part in listOf("no mark before ${NoticeDays.LEARNED} days that count", "on ${NoticeDays.APPS_DAYS} or more of the last ${NoticeDays.DAYS} days", "on more than ${NoticeDays.MOST_DAYS} of the last ${NoticeDays.DAYS} days", "Uses of the microphone and the cameras are not touched by this")) {
            assertTrue(part, part in said[1])
        }
        assertTrue(said[2], "keeps, for ${NoticeDays.DAYS} days, on which days an app had such a mark" in said[2])
        // The notice that cannot show says so for either of the two.
        assertEquals(R.string.setup_events_channel_off, Checklist.eventsWords(facts().copy(marks = true, eventsReach = Checklist.Reach.CHANNEL_OFF)))
        for ((name, text) in strings.mapKeys { (id, _) -> R.string::class.java.fields.first { it.getInt(null) == id }.name }.filterKeys { it.startsWith("setup_marks_") || it == "events_channel_marks" }) {
            for (word in listOf("suspicious", "unusual", "usual", "normal", "leak", "spy", "threat", "risk", "safe", "because", "warning", "alert")) assertFalse("$name: $word", Regex("\\b$word\\b").containsMatchIn(text.lowercase()))
        }
    }

    /**
     * The summary's line on the sensors, at onboarding and on the checklist: its switch is off until turned on, and before it stands who else
     * reads it, for how long Android may keep it, that it can be taken away, and where to turn first for who may be in danger by it.
     */
    @Test
    fun the_choice_of_the_sensors_line_says_who_reads_it_first() {
        val strings = english()
        val before = SENSORS_WORDS.map { strings.getValue(it).replace("\\'", "'") }
        assertTrue(before[0].contains("For five minutes after you unlock the phone") && before[0].contains("Before you last unlocked the phone, its screen was off for 8 h 5 min. In that time the microphone was in use for up to 8 h."))
        assertTrue("what is not in it, and that its lack says nothing", before[0].contains("A use that began or ended in a phone call, or close to one, is not counted, or only hours later.") && before[0].endsWith("does not mean that nothing was in use.") && before[0].contains("A use to which Android gave only silence is not counted either."))
        assertTrue(before[1].startsWith("Anyone who unlocks the phone can read it, and so can apps you let read your notifications.") && before[1].contains("keeps it there for 24 hours"))
        assertTrue(before[2].contains("may do more when they see that you were told") && before[2].contains("first talk to a service that supports people facing abuse, or to someone you trust"))
        assertTrue(before[3].contains("knows the phone's code") && before[3].contains("swipe the summary away") && before[3].contains("as long as Datapavan's VPN ran all that time and nothing was deleted"))
        val screens = File("src/main/java/org/visadahyu/datapavan/network/setup/SetupScreens.kt").readText()
        assertTrue("never chosen beforehand", "var sensors by rememberSaveable { mutableStateOf(false) }" in screens)
        val question = screens.substringAfter("internal fun SensorsQuestion(").substringBefore("\n}\n")
        assertTrue(question.indexOf("for (words in SENSORS_WORDS)") in 1 until question.indexOf("Choice("))
        for (own in listOf(R.string.setup_sensors_profile, R.string.setup_sensors_needs_summary)) assertTrue(strings.getValue(own), "summary" in strings.getValue(own))
    }

    /** The retention comes back when it was never chosen without the profile (turned off later), never under it. */
    @Test
    fun the_retention_is_asked_again_only_without_the_profile() {
        assertTrue(Checklist.items(facts(retentionAsked = false)).any { it.kind == Checklist.Kind.RETENTION && it.state == Checklist.State.ATTENTION })
        assertFalse(Checklist.items(facts(profile = true, retentionAsked = false)).any { it.kind == Checklist.Kind.RETENTION })
        assertFalse(Checklist.items(facts(retentionAsked = true)).any { it.kind == Checklist.Kind.RETENTION })
    }

    /**
     * Private DNS by mode: before the tunnel only strict is known; under it `PrivateDns.of`'s reading; strict needs a look
     * only where a tool's chain needs off or automatic, and is never asked to be turned off.
     */
    @Test
    fun private_dns_by_mode() {
        assertEquals(Checklist.Dns.STRICT, Checklist.dns(running = true, underTunnel = PrivateDns.Strict("dns.example"), strictBefore = false))
        assertEquals(Checklist.Dns.PLAIN, Checklist.dns(running = true, underTunnel = PrivateDns.Plain, strictBefore = true))
        assertEquals(Checklist.Dns.AUTOMATIC, Checklist.dns(running = true, underTunnel = PrivateDns.Network, strictBefore = false))
        assertEquals(Checklist.Dns.STRICT, Checklist.dns(running = false, underTunnel = null, strictBefore = true))
        assertEquals(Checklist.Dns.NOT_STRICT_YET, Checklist.dns(running = false, underTunnel = null, strictBefore = false))
        assertEquals(Checklist.State.INFO, state(facts(dns = Checklist.Dns.STRICT), Checklist.Kind.PRIVATE_DNS))
        assertEquals(Checklist.State.ATTENTION, state(facts(dns = Checklist.Dns.STRICT, tool = true), Checklist.Kind.PRIVATE_DNS))
        assertEquals(Checklist.State.OK, state(facts(dns = Checklist.Dns.AUTOMATIC, tool = true), Checklist.Kind.PRIVATE_DNS))
        assertEquals(Checklist.State.INFO, state(facts(dns = Checklist.Dns.NOT_STRICT_YET), Checklist.Kind.PRIVATE_DNS))
    }

    /** The Private DNS item's text per mode, held to the English strings. */
    @Test
    fun private_dns_text_per_mode() {
        val strings = english()
        val strict = Checklist.dnsWords(Checklist.Dns.STRICT).map { strings.getValue(it) }
        assertTrue(strict[0].contains("past Datapavan") && strict[0].contains("only by the provider"))
        assertTrue(strict[1].contains("does not ask you to turn it off"))
        assertTrue(strict[2].contains("through your tool"))
        val plain = strings.getValue(Checklist.dnsWords(Checklist.Dns.PLAIN).single())
        assertEquals(Checklist.dnsWords(Checklist.Dns.PLAIN), Checklist.dnsWords(Checklist.Dns.AUTOMATIC))
        assertTrue(plain.contains("names every app") && plain.contains("refuses"))
        assertTrue(strings.getValue(Checklist.dnsWords(Checklist.Dns.NOT_STRICT_YET).single()).contains("Once Datapavan\\'s VPN runs"))
        for (mode in Checklist.Dns.entries) assertFalse(Checklist.dnsWords(mode).any { strings.getValue(it).contains("turn it off for") })
    }

    /**
     * Always-on is recommended where Advanced is the phone's one VPN: shown as needing a look when off or without
     * lockdown, as something to know while another VPN is up or before the tunnel ever ran, and as needing a look after a
     * restart that left the tunnel off.
     */
    @Test
    fun always_on_by_what_runs() {
        assertEquals(Checklist.State.OK, state(facts(), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.ATTENTION, state(facts(lockdown = false), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.ATTENTION, state(facts(alwaysOn = false, lockdown = false), Checklist.Kind.ALWAYS_ON))
        // Another VPN up (a tool in VPN mode): always-on for Advanced would keep it from starting; not recommended now.
        assertEquals(Checklist.State.INFO, state(facts(running = false, otherVpn = true, alwaysOn = false), Checklist.Kind.ALWAYS_ON))
        assertEquals(R.string.setup_always_on_other_vpn, Checklist.alwaysOnWords(facts(running = false, otherVpn = true, alwaysOn = false)))
        // A tool in proxy mode leaves Advanced the one VPN: recommended.
        assertEquals(Checklist.State.ATTENTION, state(facts(tool = true, alwaysOn = false, lockdown = false), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.INFO, state(facts(running = false, alwaysOn = null, lockdown = null), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.ATTENTION, state(facts(running = false, restarted = true), Checklist.Kind.ALWAYS_ON))
        assertEquals(R.string.setup_always_on_restarted, Checklist.alwaysOnWords(facts(running = false, restarted = true)))
        assertEquals(R.string.setup_always_on_no_block, Checklist.alwaysOnWords(facts(lockdown = false)))
    }

    /**
     * Review K2: apps left out of the VPN lose the internet under "Block connections without VPN", so with any left out,
     * always-on without the block needs no look either, and the item says what the block does to them; without any, the
     * block stays the one state that needs no look.
     */
    @Test
    fun the_block_cuts_the_apps_left_out_off() {
        assertEquals(Checklist.State.OK, state(facts(lockdown = false, leftOut = 2), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.OK, state(facts(lockdown = true, leftOut = 2), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.ATTENTION, state(facts(lockdown = false, leftOut = 0), Checklist.Kind.ALWAYS_ON))
        assertEquals(Checklist.State.ATTENTION, state(facts(alwaysOn = false, lockdown = false, leftOut = 2), Checklist.Kind.ALWAYS_ON))
        val strings = File("src/main/res/values/strings.xml").readText()
        val leftOut = Regex("""<plurals name="setup_always_on_left_out">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL).find(strings)!!.groupValues[1]
        assertTrue(leftOut.contains("cannot reach the internet"))
        // The block is advised only where no app is left out, and its price said there (the maintainer, 2026-12-22): in
        // English until ADR 0030's next round.
        val all = strings + File("src/main/res/values/strings_untranslated.xml").takeIf { it.isFile }?.readText().orEmpty()
        fun text(name: String) = Regex("""<string name="$name">(.*?)</string>""").find(all)!!.groupValues[1]
        val price = text("setup_block_price")
        assertTrue(price.contains("leave out of the VPN later cannot reach the internet"))
        assertTrue(price.contains("no internet for a moment"))
        assertTrue("it does not stop every lookup, and not for a moment alone", price.contains("Some lookups of names can still go out while the VPN is off or is set up again."))
        assertTrue("never that nothing goes out", !text("setup_block_how_quoted").contains("No app then goes out"))
        assertTrue("with an app left out the block is not advised", !text("setup_always_on_how_alone_quoted").contains("%3\$s"))
    }

    /** The battery item: a restriction, the restricted bucket or "Pause app activity if unused" left on need a look. */
    @Test
    fun battery_states() {
        assertEquals(Checklist.State.OK, Checklist.battery(battery))
        // Optimised is said, not asked for: the network part keeps network access without the exemption (ADR 0034).
        assertEquals(Checklist.State.OK, Checklist.battery(battery.copy(ignoringOptimisations = false)))
        assertEquals(Checklist.State.ATTENTION, Checklist.battery(battery.copy(backgroundRestricted = true)))
        assertEquals(Checklist.State.ATTENTION, Checklist.battery(battery.copy(bucket = Checklist.RESTRICTED_BUCKET)))
        assertEquals(Checklist.State.OK, Checklist.battery(battery.copy(bucket = 40)))
        assertEquals(Checklist.State.ATTENTION, Checklist.battery(battery.copy(pauseIfUnusedOff = false)))
        // Android 10 has no such switch.
        assertEquals(Checklist.State.OK, Checklist.battery(battery.copy(pauseIfUnusedOff = null)))
    }

    /** The network part's English strings, by their R ids. */
    private fun english(): Map<Int, String> {
        val text = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }
        val byName = Regex("""<string name="([a-z0-9_]+)">(.*?)</string>""").findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
        return R.string::class.java.fields.mapNotNull { field -> byName[field.name]?.let { field.getInt(null) to it } }.toMap()
    }
}
