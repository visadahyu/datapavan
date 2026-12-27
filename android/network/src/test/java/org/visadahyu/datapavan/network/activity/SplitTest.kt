package org.visadahyu.datapavan.network.activity

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord

/** What an app sent on a day of its history, by its state and the kinds of its destinations (ADR 0061, decision 2), in the English the user reads. */
class SplitTest {
    private val dns = 0
    private val tls = 1
    private val quic = 2
    private val unknown = 4

    private fun split(records: List<LogRecord>, uid: Int? = MadeUpList.APP, tool: Boolean = false, group: String? = null) =
        Split.of(History.day(1, records, uid, null).entries, uid, tool, group, MadeUpList.trackers)

    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }

    private fun english(say: SplitSay): String {
        val name = R.string::class.java.fields.first { it.type == Int::class.javaPrimitiveType && it.getInt(null) == say.words }.name
        val words = Regex("<string name=\"$name\">(.*?)</string>").find(texts)!!.groupValues[1].replace("\\'", "'")
        val with = say.sizes.map { "$it B" } + listOfNotNull(say.tunnel?.let { "tunnel $it" }, say.why?.let(AppState::name))
        return with.foldIndexed(words) { i, text, value -> text.replace("%${i + 1}\$s", value) }.also { assertFalse(it, "%" in it) }
    }

    private fun said(split: Split?) = SplitRows.says(split).map(::english)

    /** Each state apart, what went while the app was not used first; in each, how much in all and then each kind. */
    @Test
    fun eachStateIsSplitByItsOwnKinds() {
        val day = split(
            listOf(
                MadeUpList.segment("a.counts.example", tls, 1_400),
                MadeUpList.segment("b.counts.example", quic, 100),
                MadeUpList.segment("own.app.example", tls, 400, down = 50),
                MadeUpList.segment("", unknown, 30),
                MadeUpList.segment("a.adverts.example", tls, 5_000, AppState.IN_USE),
                MadeUpList.segment("a.crashes.example", tls, 60, AppState.NOTIFICATION),
                // Another app's, and what this one only received.
                MadeUpList.segment("a.where.example", tls, 9_000, uid = 10_124),
                MadeUpList.segment("a.where.example", tls, 0, AppState.NOTIFICATION, down = 3),
                LogRecord.Lookups(MadeUpList.APP, 1_000, 2_000, 3, 700, 800, AppState.BACKGROUND),
            ),
        )
        assertEquals(
            listOf(
                "Sent 1930 B and received 71 B while you were not using it.",
                "Of what it sent in the background:",
                "1500 B to analytics trackers",
                "400 B to other destinations, not on the tracker list",
                "30 B to addresses with no name seen",
                "Sent 60 B and received 10 B while its notification could show.",
                "Of what it sent while its notification could show:",
                "60 B to crash reporting trackers",
                "Sent 5000 B and received 7 B while you were using it.",
                "Of what it sent while you were using it:",
                "5000 B to advertising trackers",
                "Kinds of destination come from the tracker list of εxodus and the name Datapavan saw. A tracker reached under another name, or through the app's own servers, " +
                    "counts with the destinations that are not on the list.",
            ),
            said(day),
        )
        assertEquals(listOf(true, true, true), SplitRows.says(day).filter { it.heading }.map { it.sizes.isEmpty() })
    }

    /** What was sent with no state told is in the history too, with why, and is never said to be in the background (the audit's M3). */
    @Test
    fun whatHasNoStateIsSaidWithWhy() {
        val day = split(
            listOf(
                MadeUpList.segment("a.counts.example", tls, 40, AppState.NO_ACCESS),
                MadeUpList.segment("own.app.example", tls, 2, AppState.LATE),
            ),
        )
        assertEquals(listOf(AppState.NONE), day.parts.map { it.state })
        val lines = SplitRows.says(day)
        assertEquals(listOf(AppState.NO_ACCESS, AppState.LATE), lines.mapNotNull { it.why })
        assertEquals("Of what it sent while Datapavan could not tell whether you were using it:", english(lines[2]))
        assertEquals(listOf("40 B to analytics trackers", "2 B to other destinations, not on the tracker list"), lines.subList(3, 5).map(::english))
    }

    /**
     * Where the log keeps no destination, the way it went is said and no kind; a flow through a proxy of the app's own counts by
     * the trackers that the app itself gave, and one that only another app's lookup may have given (C1) says nothing of where it went.
     */
    @Test
    fun whatHasNoDestinationSaysTheWayItWent() {
        val kept = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, leftOut = true, trackers = listOf(2), sureTrackers = listOf(2))
        val records = listOf(
            MadeUpList.leftOut(10),
            MadeUpList.leftOut(20, LogRecord.VIA_TUNNEL, 3),
            MadeUpList.leftOut(21, LogRecord.VIA_TUNNEL, 4),
            MadeUpList.leftOut(30, LogRecord.VIA_DIRECT),
            MadeUpList.leftOut(40, LogRecord.VIA_DIRECT, proxy = kept),
            MadeUpList.leftOut(50, LogRecord.VIA_DIRECT, proxy = kept.copy(trackers = emptyList(), sureTrackers = emptyList())),
            MadeUpList.leftOut(60, LogRecord.VIA_DIRECT, proxy = kept.copy(sureTrackers = emptyList())),
        )
        val lines = said(split(records))
        assertEquals(
            listOf(
                "40 B to advertising trackers",
                "10 B through your tool; where it went is not kept",
                "20 B through tunnel 3; where it went is not kept",
                "21 B through tunnel 4; where it went is not kept",
                "140 B to destinations that are not kept",
            ),
            lines.subList(2, lines.size - 1),
        )
        // The user's tool itself: its own servers.
        val tool = said(split(listOf(MadeUpList.leftOut(10, LogRecord.VIA_DIRECT)), tool = true))
        assertEquals("10 B to destinations that are not kept", tool[2])
    }

    /** Every byte sent is in one place of its state: what has a destination, without the kinds that count twice, and what has none. */
    @Test
    fun nothingSentIsLeftOutOfTheSplit() {
        val records = listOf(
            MadeUpList.segment("a.counts.example", tls, 1), MadeUpList.segment("own.app.example", dns, 2), MadeUpList.segment("", unknown, 4), MadeUpList.leftOut(8),
            MadeUpList.leftOut(16, LogRecord.VIA_TUNNEL, 3), MadeUpList.leftOut(32, LogRecord.VIA_UNKNOWN), MadeUpList.leftOut(64, LogRecord.VIA_NETWORK_PROXY),
        )
        val part = split(records).parts.single()
        assertEquals(127L, part.sent)
        assertEquals(127L, part.kinds.values.sum() + part.throughTool + part.throughTunnel.values.sum() + part.notKept)
        assertFalse(part.several)
    }

    /** A connection allowed for an hour and blocked again counts what it did send, and one refused at once nothing (the audit's m1). */
    @Test
    fun aBlockedConnectionCountsWhatItDidSend() {
        val part = split(
            listOf(
                MadeUpList.segment("a.counts.example", tls, 700, outcome = LogRecord.OUTCOME_BLOCKED, blockedSdk = "org.example:counts"),
                MadeUpList.segment("a.adverts.example", tls, 0, outcome = LogRecord.OUTCOME_BLOCKED, blockedSdk = "org.example:adverts"),
            ),
        ).parts.single()
        assertEquals(mapOf(Kind.ANALYTICS to 700L), part.kinds)
    }

    /** C1: a DNS answer's name counts under its kind, and how much rests on such names alone is said below; the connections' own names do not. */
    @Test
    fun whatRestsOnADnsAnswerIsSaidBelow() {
        val lines = said(
            split(
                listOf(
                    MadeUpList.segment("a.counts.example", dns, 5),
                    MadeUpList.segment("unlisted.example", dns, 6),
                    MadeUpList.segment("own.app.example", tls, 7, dnsName = "a.counts.example"),
                ),
            ),
        )
        assertEquals(
            listOf(
                "5 B to analytics trackers",
                "13 B to other destinations, not on the tracker list",
                "For 11 B of this, the name came only from a DNS answer. That name can come from another app's lookup, so the kind may not be right.",
            ),
            lines.subList(2, 5),
        )
        assertFalse("none by a DNS answer", said(split(listOf(MadeUpList.segment("a.counts.example", tls)))).any { "DNS" in it })
    }

    /** C2: a login or a share button is not told as analytics, advertising and identification at once. */
    @Test
    fun oneBroadNameIsOneLine() {
        val part = split(listOf(MadeUpList.segment("www.broad.example", tls, 12_000))).parts.single()
        assertEquals(mapOf(Kind.LEFT_OPEN to 12_000L), part.kinds)
        assertEquals("12000 B to trackers whose kind the list leaves open", said(Split(listOf(part)))[2])
    }

    /** That the lines can add up to more is said once, and only where a destination counts twice. */
    @Test
    fun aTrackerOfSeveralKindsCountsUnderEachAndThatIsSaid() {
        val sentence = "A tracker of several kinds counts under each, so the amounts can add up to more than was sent."
        val two = listOf(MadeUpList.segment("a.two.example", tls, 9), MadeUpList.segment("a.two.example", tls, 8, AppState.IN_USE))
        val lines = said(split(two))
        assertEquals(1, lines.count { it == sentence })
        assertTrue(lines.containsAll(listOf("9 B to analytics trackers", "9 B to profiling trackers", "8 B to analytics trackers")))
        assertFalse(said(split(listOf(MadeUpList.segment("a.counts.example", tls), MadeUpList.segment("a.adverts.example", tls)))).contains(sentence))
    }

    /** The app's own company, by its group; the page of an app whose company is not known says the tracker's kind. */
    @Test
    fun theAppsOwnCompanyIsToldByItsGroup() {
        val records = listOf(MadeUpList.segment("a.counts.example", tls, 9))
        assertEquals("9 B to trackers of the app's own company", said(split(records, group = "counting"))[2])
        assertEquals("9 B to analytics trackers", said(split(records))[2])
    }

    /** Flows with no app's name, and an SDK Runtime's number, whose states say nothing of use, are split together (the audit's m6). */
    @Test
    fun whatHasNoStateOfItsOwnIsSplitTogether() {
        for (uid in listOf(null, 20_123)) {
            val day = split(listOf(MadeUpList.segment("a.counts.example", tls, 3, uid = uid), MadeUpList.segment("a.counts.example", tls, 4, AppState.IN_USE, uid)), uid)
            assertEquals(listOf<Int?>(null), day.parts.map { it.state })
            assertEquals(listOf("Sent 7 B, received 14 B", "Of what was sent:", "7 B to analytics trackers"), said(day).take(3))
        }
        assertTrue(Split.hasStates(MadeUpList.APP) && Split.hasStates(1_000) && !Split.hasStates(20_123) && !Split.hasStates(1_020_123) && !Split.hasStates(null))
        assertFalse("a copy of an app under another user, whose use Android does not tell (the review's minor 11)", Split.hasStates(1_010_123))
        assertTrue("where that user is the VPN's own", Split.hasStates(1_010_123, user = 10) && !Split.hasStates(MadeUpList.APP, user = 10))
    }

    /** With no list read, no kind is told, and never that a place is not on it; a day on which the app sent nothing has no split. */
    @Test
    fun withNoListOrNothingSentNoKindIsTold() {
        assertEquals(listOf("The tracker list could not be read."), said(null))
        assertEquals(emptyList<String>(), said(split(emptyList())))
        assertEquals(emptyList<String>(), said(split(listOf(MadeUpList.segment("a.counts.example", tls, 0)))))
    }

    /** ADR 0025's words, and what this split never says of a kind: what was in it, or that the app gave or shared anything. */
    @Test
    fun noWordJudgesOrClaimsMore() {
        val said = Regex("<string name=\"((?:cannot_see_)?split_?[a-z_]*)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(texts).toList()
        assertTrue("${said.size} strings", said.size >= 22)
        val never = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "leaks", "spy", "spying", "secret", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe",
            "content", "your data", "gave", "shared", "clean", "harmless",
        )
        for (string in said) for (word in never) assertFalse("${string.groupValues[1]}: $word", Regex("\\b$word\\b").containsMatchIn(string.groupValues[2].lowercase()))
    }
}
