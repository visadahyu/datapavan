package org.visadahyu.datapavan.network.ask

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.TrackerMarks.Mark
import org.visadahyu.datapavan.network.log.LogRecord

/** The letter to an app's maker (ADR 0068): whom it names, and what never gets into it. */
class MakerLetterTest {
    private val text = File("../../data/letters/maker.txt").readText()

    private fun entry(name: String, port: Int = 443, address: String = "192.0.2.1", dnsName: String = "") = History.Entry(
        start = 1_000, end = 2_000, protocol = 6, name = name, dnsName = dnsName, address = address, port = port, namedBy = 1, sent = 10, received = 20, state = 1, continues = false,
    )

    /** What was refused did not reach anybody, and what the log keeps no destination of names nobody. */
    @Test
    fun onlyWhatTheAppReachedCounts() {
        val entries = listOf(
            entry("t.example", dnsName = "cdn.example"),
            entry("blocked.example").copy(blocked = true),
            entry("cut.example").copy(cut = true),
            entry("", address = "0.0.0.0").copy(unlogged = true),
            entry("hidden.example").copy(proxy = LogRecord.Proxy(kind = 1, leftOut = true)),
            entry("t.example", port = 80),
        )
        assertEquals(
            setOf("t.example\t443", "cdn.example\t443", "192.0.2.1\t443", "t.example\t80", "192.0.2.1\t80"),
            MakerLetter.hosts(entries),
        )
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
        assertEquals("Request under Article 15 of the GDPR: Notes", letter.subject)
        assertTrue(letter.body.startsWith("Hello,"))
        assertTrue("I use your app Notes (com.example.notes)." in letter.body)
        assertTrue("\n- Adjust\n- AppsFlyer\n" in letter.body)
        val all = letter.subject + letter.body
        assertFalse(Regex("[{}]|(?i)datapavan|advertising id|@|https?:").containsMatchIn(all))
        // Asked for, and not offered.
        assertTrue("Please do not ask me for an identity card." in all)
    }

    /** An app gives itself its name: it cannot write a line of its own into the letter, turn it around, or have something filled in. */
    @Test
    fun anAppsNameStaysOneName() {
        val letter = checkNotNull(MakerLetter.of(text, "No\u202Ete\ns {services}\u200F\u0007", "com.example", listOf("A\nB")))
        assertEquals("Request under Article 15 of the GDPR: Note s {services}", letter.subject)
        assertTrue("\n- A B\n" in letter.body)
        assertEquals("one list alone", 1, Regex("- A B").findAll(letter.body).count())
        assertEquals("with no name, its package", "Request under Article 15 of the GDPR: com.example", MakerLetter.of(text, " \n", "com.example", listOf("A"))?.subject)
    }

    @Test
    fun withNothingToNameOrNoTextThereIsNoLetter() {
        assertNull(MakerLetter.of(text, "Notes", "com.example", emptyList()))
        assertNull(MakerLetter.of(null, "Notes", "com.example", listOf("Adjust")))
        assertNull("a text of another version", MakerLetter.of("Subject {app}\n\nBody {package}", "Notes", "com.example", listOf("Adjust")))
        assertNull(MakerLetter.of("{app} {package} {services}", "Notes", "com.example", listOf("Adjust")))
        assertNotNull(MakerLetter.of(text.replace("\n", "\r\n"), "Notes", "com.example", listOf("Adjust")))
    }

    /** Not under "Keep nothing on this phone", not for Android's own parts, a removed app or Datapavan. */
    @Test
    fun whoseMakerCanBeAsked() {
        fun offered(uid: Int?, vararg packages: String, profile: Boolean = false) = MakerLetter.offered(uid, packages.toList(), "org.visadahyu.self", profile)
        assertTrue(offered(10_123, "com.example"))
        assertTrue("a second user's", offered(1_010_123, "com.example"))
        assertFalse(offered(10_123, "com.example", profile = true))
        assertFalse(offered(1_000, "android"))
        assertFalse(offered(1_001_000, "android"))
        assertFalse(offered(null, "com.example"))
        assertFalse(offered(10_123))
        assertFalse(offered(10_123, "org.visadahyu.self"))
    }
}
