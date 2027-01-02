package org.visadahyu.datapavan.network.ask

import java.io.File
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.TrackerMarks
import org.visadahyu.datapavan.network.activity.TrackerMarks.Mark
import org.visadahyu.datapavan.network.activity.TrackerMarks.Match
import org.visadahyu.datapavan.network.log.LogRecord

/** The letter to an app's maker (ADR 0068): whom it names, and what never gets into it. */
class MakerLetterTest {
    private val text = File("../../data/letters/maker.txt").readText()

    private val tls = NowRows.NamedBy.TLS
    private fun code(by: NowRows.NamedBy) = (0..20).first { NowRows.namedBy(it) == by }

    private fun entry(name: String, port: Int = 443, address: String = "192.0.2.1", dnsName: String = "", by: NowRows.NamedBy = tls) = History.Entry(
        start = 1_000, end = 2_000, protocol = 6, name = name, dnsName = dnsName, address = address, port = port, namedBy = code(by), sent = 10, received = 20, state = 1, continues = false,
    )

    private fun place(name: String, bytes: List<Long>, dnsName: String = "", by: NowRows.NamedBy = tls) = Snapshot.Destination(
        protocol = 6, namedBy = code(by), ech = 0, dns = 0, cameIn = false, address = InetAddress.getByName("192.0.2.2"), port = 443, asn = 0, network = 0,
        name = name, dnsName = dnsName, resolver = "", organisation = "", bytes = bytes,
    )

    /** What was refused, cut off, or never answered did not reach anybody: behind a filter that would be every tracker there is. */
    @Test
    fun onlyWhatAnsweredCounts() {
        val entries = listOf(
            entry("t.example"), entry("t.example", port = 80),
            entry("blocked.example").copy(blocked = true), entry("cut.example").copy(cut = true),
            entry("refused.example").copy(sent = 0, received = 0), entry("silent.example").copy(received = 0),
        )
        val now = listOf(place("now.example", listOf(0, 0, 0, 0, 5, 7)), place("asked.example", listOf(5, 0, 5, 0, 5, 0)), place("idle.example", List(6) { 0L }))
        val seen = MakerLetter.contacted(entries, now)
        assertEquals(setOf(listOf("t.example\t443"), listOf("t.example\t80"), listOf("now.example\t443")), seen.places)
        assertFalse(seen.untold)
    }

    /** A DNS answer's name for an address can be from another app's lookup: the maker is told nothing by it, neither from the log nor from memory. */
    @Test
    fun whatAnotherAppsLookupGaveIsNotTold() {
        val entries = listOf(entry("own.example", dnsName = "analytics.example"), entry("analytics.example", by = NowRows.NamedBy.DNS))
        val now = listOf(place("own.example", List(6) { 1L }, dnsName = "analytics.example"), place("analytics.example", List(6) { 1L }, by = NowRows.NamedBy.DNS))
        val hosts = MakerLetter.contacted(entries, now).places.flatten()
        assertEquals(setOf("own.example\t443", "192.0.2.1\t443", "192.0.2.2\t443"), hosts.toSet())
    }

    /** Of a proxy whose destinations were left out, the trackers that the app itself gave and no other; and that some of it is not known is said. */
    @Test
    fun aProxysTrackersCountWhereTheAppGaveThem() {
        val proxied = entry("cover.example").copy(proxy = LogRecord.Proxy(kind = 1, leftOut = true, trackers = listOf(3, 4), sureTrackers = listOf(4)))
        val older = entry("cover.example").copy(proxy = LogRecord.Proxy(kind = 1, leftOut = true, trackers = listOf(5), sureTrackers = null))
        val unkept = entry("", address = "0.0.0.0").copy(unlogged = true)
        val seen = MakerLetter.contacted(listOf(proxied, older), emptyList())
        assertEquals(MakerLetter.Contacted(emptySet(), setOf(4), untold = true), seen)
        assertEquals(MakerLetter.Contacted(emptySet(), emptySet(), untold = true), MakerLetter.contacted(listOf(unkept), emptyList()))
        assertEquals("a refused one says nothing", MakerLetter.Contacted(emptySet(), emptySet(), untold = false), MakerLetter.contacted(listOf(proxied.copy(blocked = true)), emptyList()))
    }

    /**
     * Signing in with Google, a map or Microsoft's sign-in is no advertising: the list's signatures for these match far more than the product they name. Asked of the
     * list itself, so that a new one with another such signature, or without these, is looked at.
     */
    @Test
    fun aSignatureThatIsTooBroadNamesNothing() {
        val rows = File("../../data/exodus/trackers.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.filter { it.size >= 6 && it[5].isNotEmpty() }
        fun matches(host: String) = rows.flatMap { row -> row[5].split('|').filter { '/' !in it && Regex(it).containsMatchIn(host) }.map { Match(row[0].toInt(), row[1], row[3], it) } }
        val everyday = listOf(
            "accounts.google.com", "maps.google.com", "www.google.com", "www.googleapis.com", "fcm.googleapis.com", "maps.googleapis.com", "www.gstatic.com", "www.youtube.com",
            "login.microsoftonline.com", "s3.amazonaws.com", "www.amazon.com", "api.twitter.com", "yandex.ru", "api.vk.com", "api.line.me", "kakao.com", "naver.com", "baidu.com", "qq.com", "api.stripe.com", "www.paypal.com",
        )
        for (host in everyday) assertEquals(host, emptyList<Match>(), MakerLetter.certain(matches(host)))
        assertEquals("nor is it a mark's service", emptyList<String>(), MakerLetter.services(listOf(listOf(Mark.Broad(TrackerMarks.Everyday("Google", "google.com"), "Google Ads")))))
        assertEquals("one with a signature of its own stays", listOf("AppsFlyer"), MakerLetter.certain(matches("t.appsflyer.com")).map { it.name })
        assertTrue("Google's advertising, by its own addresses", MakerLetter.certain(matches("googleads.g.doubleclick.net")).isNotEmpty())
        assertEquals(setOf(12), MakerLetter.certain(setOf(12, 63, 71)))
    }

    /** Each service once, in the alphabet's order, and none of the app's own company. */
    @Test
    fun theServicesAreNamedOnceAndTheMakersOwnNot() {
        val marks = listOf(
            listOf(Mark.Tracker("Zeta Ads"), Mark.Tracker("adjust")),
            listOf(Mark.Company("Meta Platforms, Inc.")),
            listOf(Mark.SameCompany("Maker Ltd.")),
            emptyList(),
            listOf(Mark.Tracker("Zeta Ads")),
        )
        assertEquals(listOf("adjust", "Meta Platforms, Inc.", "Zeta Ads"), MakerLetter.services(marks))
    }

    /** The letter that ships, filled in: the names stand in it, nothing is left to fill, and it names neither Datapavan nor an address, a time or an identifier. */
    @Test
    fun theLetterHoldsTheAppAndTheServicesAndNothingOfDatapavans() {
        val letter = checkNotNull(MakerLetter.of(text, "Notes", "com.example.notes", listOf("Adjust", "AppsFlyer")))
        // Without the app's name: a subject shows in lists and in notifications.
        assertEquals("Request under Article 15 of the GDPR", letter.subject)
        assertTrue(letter.body.startsWith("Hello,"))
        assertTrue("I use your app Notes (com.example.notes)." in letter.body)
        assertTrue("\n- Adjust\n- AppsFlyer\n" in letter.body)
        val all = letter.subject + letter.body
        assertFalse(Regex("[{}]|(?i)datapavan|advertising id|@|https?:").containsMatchIn(all))
        // Asked for, and not offered.
        assertTrue("Please do not ask me for an identity card" in all)
    }

    /** A complete request (ADR 0068, decision 4): the confirmation, the copy, and each point of Article 15(1) and (2). */
    @Test
    fun theLetterAsksForAllThatTheArticleGives() {
        for (words in listOf("whether you process personal data about me", "send me a copy", "which data about me your app sent", "for what purpose", "Who else received data about me, by name", "how long you keep", "Where you have the data from", "Article 15(1) and (2)", "profiling", "transfers to other countries")) {
            assertTrue(words, words in text)
        }
    }

    /** An app gives itself its name: it cannot write a line of its own into the letter, turn it around, or have something filled in. */
    @Test
    fun anAppsNameStaysOneName() {
        val letter = checkNotNull(MakerLetter.of(text, "No\u202Ete\ns {services}\u200F\u0007", "com.example", listOf("A\nB")))
        assertTrue(letter.body, "I use your app Note s {services} (com.example)." in letter.body)
        assertTrue("\n- A B\n" in letter.body)
        assertEquals("one list alone", 1, Regex("- A B").findAll(letter.body).count())
        assertTrue("with no name, its package", "your app com.example (com.example)" in MakerLetter.of(text, " \n", "com.example", listOf("A"))?.body.orEmpty())
    }

    @Test
    fun withNothingToNameOrNoTextThereIsNoLetter() {
        assertNull(MakerLetter.of(text, "Notes", "com.example", emptyList()))
        assertNull(MakerLetter.of(null, "Notes", "com.example", listOf("Adjust")))
        assertNull("a text of another version", MakerLetter.of("Subject {app}\n\nBody {package}", "Notes", "com.example", listOf("Adjust")))
        assertNull(MakerLetter.of("{app} {package} {services}", "Notes", "com.example", listOf("Adjust")))
        assertNotNull(MakerLetter.of(text.replace("\n", "\r\n"), "Notes", "com.example", listOf("Adjust")))
    }

    /** Not under "Keep nothing on this phone", not for Android's own parts, a removed app or Datapavan; nor for what carries others' traffic. */
    @Test
    fun whoseMakerCanBeAsked() {
        fun offered(uid: Int?, vararg packages: String, carrier: Boolean = false, profile: Boolean = false) =
            MakerLetter.offered(uid, packages.toList(), "org.visadahyu.self", carrier, profile)
        assertTrue(offered(10_123, "com.example"))
        assertTrue("a second user's", offered(1_010_123, "com.example"))
        assertFalse(offered(10_123, "com.example", profile = true))
        assertFalse("a browser or a tool", offered(10_123, "com.example", carrier = true))
        assertFalse(offered(1_000, "android"))
        assertFalse(offered(1_001_000, "android"))
        assertFalse("the SDK Runtime", offered(20_123, "com.android.sdksandbox"))
        assertFalse(offered(null, "com.example"))
        assertFalse(offered(10_123))
        assertFalse(offered(10_123, "org.visadahyu.self"))
    }
}
