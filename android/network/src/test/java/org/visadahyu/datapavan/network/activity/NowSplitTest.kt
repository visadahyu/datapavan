package org.visadahyu.datapavan.network.activity

import java.io.File
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * What an app sent in the time that "Now" shows, by its state and the kinds of its destinations (ADR 0061, decision 2), in the English
 * the user reads: from what the engine keeps of each place, with what it keeps of none as one line.
 */
class NowSplitTest {
    private val dns = 0
    private val tls = 1
    private val unknown = 4
    private val proxied = 5
    private val window = Snapshot.HOUR
    private val before = listOf(AppState.NO_ACCESS, AppState.LOCKED, AppState.LATE, AppState.NO_APP, AppState.NOT_TOLD)

    /** What was sent to a place in the hour: in all, in the background and with the notification. */
    private fun place(
        name: String, sent: Long, background: Long = 0, notification: Long = 0, by: Int = tls, dnsName: String = "", proxy: LogRecord.Proxy? = null, address: String = "192.0.2.1", shownOnly: Boolean = false,
    ) = Snapshot.Destination(
        6, by, 0, 0, false, InetAddress.getByName(address), 443, 0, 0, name, dnsName, "", "", listOf(0, 0, sent, 7, 0, 0), proxy = proxy, shownOnly = shownOnly,
        away = listOf(0, 0, background, notification, 0, 0),
    )

    /** An app that sent these bytes in the hour by column of its state, those of none by why. */
    private fun app(sent: Map<Int, Long>, vararg places: Snapshot.Destination, uid: Int? = MadeUpList.APP, tool: Boolean = false, throughTool: Boolean = false, tunnel: Long = 0, hidden: Boolean = false): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        for ((state, up) in sent) {
            if (state in before) {
                bytes[(window * Snapshot.COLUMNS + Snapshot.reasonColumn(state)) * 2] = up
                bytes[(window * Snapshot.COLUMNS + AppState.NONE) * 2] += up
            } else {
                bytes[(window * Snapshot.COLUMNS + state) * 2] = up
            }
        }
        return Snapshot.App(uid, AppState.BACKGROUND, tool, throughTool, bytes, places.toList(), serversHidden = hidden, throughTunnel = tunnel)
    }

    /** As the view makes it: the list is asked of the hosts that [Split.hostsOf] names and no other. */
    private fun split(app: Snapshot.App, known: Int = Snapshot.STATES, group: String? = null, window: Int = this.window) =
        Split.now(app, known, window, group, MadeUpList.trackers.matching(app.destinations.flatMap { Split.hostsOf(it) }.distinct()), MadeUpList.trackers)

    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }

    private fun said(split: Split?) = SplitRows.now(split).map { say ->
        val name = R.string::class.java.fields.first { it.type == Int::class.javaPrimitiveType && it.getInt(null) == say.words }.name
        val words = Regex("<string name=\"$name\">(.*?)</string>").find(texts)!!.groupValues[1].replace("\\'", "'")
        say.sizes.map { "$it B" }.foldIndexed(words) { i, text, value -> text.replace("%${i + 1}\$s", value) }.also { assertTrue(it, "%" !in it) }
    }

    /** The two states in which the app was not used, each by its own bytes to each place; what it sent in use is the history's to split. */
    @Test
    fun theTwoStatesOutOfUseAreSplitByWhatEachPlaceGot() {
        val app = app(
            mapOf(AppState.BACKGROUND to 1_930, AppState.NOTIFICATION to 60, AppState.IN_USE to 5_000, AppState.NOT_YET to 9),
            place("a.counts.example", 1_509, background = 1_400, notification = 0), place("b.counts.example", 100, background = 100),
            place("own.app.example", 4_400, background = 400), place("", 30, background = 30, by = unknown), place("a.adverts.example", 1_000),
            place("a.crashes.example", 60, notification = 60),
        )
        assertEquals(
            listOf(
                "Of what it sent in the background:",
                "1500 B to analytics trackers",
                "400 B to other destinations, not on the tracker list",
                "30 B to addresses with no name seen",
                "Of what it sent while its notification could show:",
                "60 B to crash reporting trackers",
            ),
            said(split(app)),
        )
        assertEquals(listOf(1_930L, 60L), split(app).parts.map { it.sent })
        assertEquals("another window has its own", emptyList<String>(), said(split(app, window = Snapshot.TEN_MINUTES)))
    }

    /** Each window by its own bytes, the three of them in the snapshot's order. */
    @Test
    fun eachWindowIsSplitByItsOwnBytes() {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        for ((at, up) in listOf(3L, 30L, 300L).withIndex()) bytes[(at * Snapshot.COLUMNS + AppState.BACKGROUND) * 2] = up
        val place = place("a.counts.example", 0).copy(bytes = listOf(3, 0, 30, 0, 300, 0), away = listOf(2, 0, 20, 0, 200, 0))
        val app = Snapshot.App(MadeUpList.APP, AppState.BACKGROUND, false, false, bytes, listOf(place))
        for ((window, wanted) in listOf(Snapshot.TEN_MINUTES to (2L to 1L), Snapshot.HOUR to (20L to 10L), Snapshot.SINCE_SCREEN_ON to (200L to 100L))) {
            val part = split(app, window = window).parts.single()
            assertEquals(mapOf(Kind.ANALYTICS to wanted.first) to wanted.second, part.kinds to part.unlisted)
        }
    }

    /**
     * What no place holds is one line (the audit's M4): places that newer ones pushed out, and, where the row says that some of it went
     * through the tool or a tunnel, that too, since the engine keeps no amount for either. A tool's own servers that "Now" shows no
     * longer went neither way.
     */
    @Test
    fun whatNoPlaceHoldsIsOneLine() {
        val sent = mapOf(AppState.BACKGROUND to 100L)
        val place = place("a.counts.example", 40, background = 40)
        val gone = "60 B to earlier places, no longer listed here"
        val rest = "60 B with no place to show: it went through your tool or a WireGuard tunnel, or to earlier places, no longer listed here."
        for ((app, line) in listOf(
            app(sent, place) to gone, app(sent, place, throughTool = true) to rest, app(sent, place, tunnel = 3) to rest, app(sent, place, tool = true, hidden = true) to gone,
        )) assertEquals(listOf("Of what it sent in the background:", "40 B to analytics trackers", line), said(split(app)))
        assertEquals("all of it", listOf("Of what it sent in the background:", "100 B" + rest.removePrefix("60 B")), said(split(app(sent, throughTool = true))))
        assertEquals("nothing is left over", 2, said(split(app(mapOf(AppState.BACKGROUND to 40L), place, throughTool = true))).size)
        assertEquals("never less than nothing", 0L, split(app(mapOf(AppState.BACKGROUND to 30L), place)).parts.single().unlisted)
    }

    /**
     * Where the readings know no state, a place's bytes are of none whole, and are split so (M3); while some of them wait for a reading
     * that gives states, nothing is said; and once a part has a state, that part alone is split.
     */
    @Test
    fun withNoStateAPlacesWholeBytesAreSplit() {
        val place = place("a.counts.example", 50)
        val whole = listOf("Of what it sent while Datapavan could not tell whether you were using it:", "50 B to analytics trackers")
        val none = mapOf(AppState.NO_ACCESS to 50L)
        for (known in 0..Snapshot.LOCKED) assertEquals("$known", whole, said(split(app(none, place), known)))
        val waiting = mapOf(AppState.NO_ACCESS to 40L, AppState.NOT_YET to 10L)
        for (known in listOf(Snapshot.NO_ACCESS, Snapshot.LOCKED)) assertEquals(whole, said(split(app(waiting, place), known)))
        for (known in listOf(Snapshot.STATES, Snapshot.NOTHING_YET)) assertEquals(emptyList<String>(), said(split(app(waiting, place), known)))
        for (state in listOf(AppState.IN_USE, AppState.BACKGROUND, AppState.NOTIFICATION)) {
            val mixed = app(mapOf(AppState.NO_ACCESS to 40L, state to 10L), place.copy(away = List(6) { 0 }), throughTool = false)
            val parts = split(mixed, Snapshot.NO_ACCESS).parts
            assertEquals(if (state == AppState.IN_USE) emptyList() else listOf<Int?>(state), parts.map { it.state })
            assertTrue("no byte of the 40 is under it", parts.all { it.sent == 10L && it.unlisted == 10L })
        }
        assertEquals("nothing sent", emptyList<String>(), said(split(app(emptyMap(), place("own.app.example", 0)))))
    }

    /** What Android named no app for has no state and waits for none: all of it, as in its history. An SDK Runtime's number has no split (m6). */
    @Test
    fun whatHasNoStatesOfItsOwn() {
        val place = place("a.counts.example", 50, background = 50)
        val unnamed = app(mapOf(AppState.NO_APP to 40L, AppState.NOT_YET to 20L), place, uid = null)
        assertEquals(listOf("Of what was sent:", "50 B to analytics trackers", "10 B to earlier places, no longer listed here"), said(split(unnamed)))
        assertEquals(emptyList<String>(), said(split(app(mapOf(AppState.BACKGROUND to 50L), place, uid = 20_123))))
        assertEquals(emptyList<String>(), said(split(app(mapOf(AppState.NO_ACCESS to 50L), place, uid = 20_123), Snapshot.NO_ACCESS)))
    }

    /** C1 and C2 here too: the connection's own name decides, a DNS answer's is told as such, and one broad name is one line. */
    @Test
    fun theNamesGiveKindsAsInTheHistory() {
        fun lines(place: Snapshot.Destination, group: String? = null) = said(split(app(mapOf(AppState.BACKGROUND to 5L), place), group = group)).drop(1)
        assertEquals(listOf("5 B to other destinations, not on the tracker list"), lines(place("own.app.example", 5, 5, dnsName = "a.counts.example")))
        assertEquals(
            listOf("5 B to analytics trackers", "For 5 B of this, the name came only from a DNS answer. That name can come from another app's lookup, so the kind may not be right."),
            lines(place("a.counts.example", 5, 5, by = dns)),
        )
        assertEquals(listOf("5 B to trackers whose kind the list leaves open"), lines(place("www.broad.example", 5, 5)))
        assertEquals(listOf("5 B to trackers of the app's own company"), lines(place("a.counts.example", 5, 5), group = "counting"))
        assertEquals("the address, with no name", listOf("5 B to location trackers"), lines(place("", 5, 5, by = unknown, address = "198.51.100.7")))
        assertEquals(
            listOf("5 B to analytics trackers", "5 B to profiling trackers", "A tracker of several kinds counts under each, so the amounts can add up to more than was sent."),
            lines(place("a.two.example", 5, 5)),
        )
    }

    /**
     * Through a proxy of the app's own: by what it was asked for, where that is kept; else by the trackers that the app itself gave, and
     * never by the proxy's own name, whether "Now" shows the proxy for its window, or still does after its destinations were left out.
     */
    @Test
    fun aProxyOfTheAppsOwnIsNotWhereItWent() {
        fun lines(place: Snapshot.Destination) = said(split(app(mapOf(AppState.BACKGROUND to 5L), place))).drop(1)
        val asked = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, asked = "a.counts.example", askedPort = 443, proxyName = "a.adverts.example", trackers = listOf(1, 2), sureTrackers = listOf(1))
        assertEquals(listOf("5 B to analytics trackers"), lines(place("a.counts.example", 5, 5, by = proxied, proxy = asked)))
        assertEquals("by the port asked for", listOf("5 B to advertising trackers"), lines(place("203.0.113.9", 5, 5, by = proxied, proxy = asked.copy(asked = "203.0.113.9", askedPort = 8080))))
        val left = asked.copy(asked = "", askedPort = -1)
        val notKept = "5 B to destinations that are not kept"
        for ((proxy, shownOnly) in listOf(left.copy(leftOut = true, proxyName = "") to false, left to true, left to false)) {
            fun first(of: LogRecord.Proxy) = place("a.adverts.example", 5, 5, by = dns, proxy = of, shownOnly = shownOnly)
            assertEquals("$proxy", listOf("5 B to analytics trackers"), lines(first(proxy)))
            assertEquals("$proxy", listOf(notKept), lines(first(proxy.copy(sureTrackers = emptyList()))))
        }
        // An inferred proxy is where the app connected, as far as anyone sees, while its destinations are kept.
        val inferred = LogRecord.Proxy(LogRecord.PROXY_MTPROTO, trackers = listOf(2))
        assertEquals("5 B to advertising trackers", lines(place("a.adverts.example", 5, 5, by = dns, proxy = inferred)).first())
        assertEquals(listOf(notKept), lines(place("a.adverts.example", 5, 5, by = dns, proxy = inferred, shownOnly = true)))
        assertEquals("left out, with no address", listOf(notKept), lines(place("", 5, 5, by = unknown, proxy = inferred.copy(leftOut = true), address = "0.0.0.0")))
        // A plain request's server is shown, and counts, as any destination does; and so does a tool's own that "Now" shows for its window.
        val request = LogRecord.Proxy(LogRecord.PROXY_FORWARD, trackers = listOf(1))
        assertEquals("5 B to advertising trackers", lines(place("a.adverts.example", 5, 5, by = dns, proxy = request)).first())
        assertEquals(listOf("5 B to advertising trackers"), lines(place("a.adverts.example", 5, 5, shownOnly = true)))
        assertEquals("but Android's setting is a proxy, by its own name", listOf("5 B to analytics trackers"), lines(place("a.adverts.example", 5, 5, by = dns, proxy = request.copy(setting = true, sureTrackers = listOf(1)))))
    }

    /** With no list no kind is told on any row; the view says once that it could not be read, and at its end what the split cannot see. */
    @Test
    fun withNoListNothingIsSplit() {
        assertEquals(emptyList<String>(), said(null))
        val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/NowScreen.kt").readText()
        assertEquals(1, Regex("if \\(view\\.splits == null\\) Text\\(stringResource\\(R\\.string\\.split_no_list\\)").findAll(screen).count())
        val end = screen.substringAfter("private fun CannotSee() {")
        for (line in listOf("cannot_see_split,", "cannot_see_split_places,", "cannot_see_sending,")) assertTrue(line, "R.string.$line" in end)
    }
}
