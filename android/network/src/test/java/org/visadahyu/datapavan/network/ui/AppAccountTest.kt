package org.visadahyu.datapavan.network.ui

import java.io.File
import java.net.InetAddress
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.TriedPlaces
import org.visadahyu.datapavan.network.activity.TriedPlaces.How
import org.visadahyu.datapavan.network.activity.TriedPlaces.Tried
import org.visadahyu.datapavan.network.blocking.BlockingFacts
import org.visadahyu.datapavan.network.blocking.BlockingTable
import org.visadahyu.datapavan.network.blocking.Tallies.Tally
import org.visadahyu.datapavan.network.blocking.TrackerCode
import org.visadahyu.datapavan.network.internet.InternetChoice
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.tunnel.TunnelStates.Kind

/** What "This app does not work" says that Datapavan saw (ADR 0073), in the English the user reads: each sentence in each state, and never more than was seen. */
class AppAccountTest {
    /** 2027-01-02, 14:12:30 UTC; the window begins at 14:03. */
    private val at = 1_798_899_150_000L
    private val minute = TriedPlaces.MINUTE_MS
    private val app = 10_001
    private val other = 10_002
    private val home = AppWay.Tunnel("home", 4)

    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }
    private fun name(id: Int, of: Class<*>) = of.fields.find { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }?.name

    private fun english(words: Words): String {
        val name = name(words.id, R.string::class.java)
        val text = if (words.count == null) {
            Regex("<string name=\"$name\">(.*?)</string>").find(texts)!!.groupValues[1]
        } else {
            val all = Regex("<plurals name=\"${name(words.id, R.plurals::class.java)}\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).find(texts)!!.groupValues[1]
            Regex("quantity=\"${if (words.count == 1) "one" else "other"}\">(.*?)</item>").find(all)!!.groupValues[1].replace("%1\$d", "${words.count}")
        }
        val with = words.times.map { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalTime().toString().take(5) } + listOfNotNull(words.tunnel)
        return with.foldIndexed(text.replace("\\'", "'").replace("\\\"", "\"")) { i, said, value -> said.replace("%${i + 1}\$s", value) }.also { assertFalse(it, "%" in it) }
    }

    /** What stands under the account of every app, and under every one that is no WireGuard configuration's and that no data came back for. */
    private val late = "A try that nobody answers shows here only after up to two minutes."
    private val throughTunnel = "Through a WireGuard configuration, a try that nobody answers may not show here."
    private val cannotTell = "The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."
    private val beside = "What Datapavan refused can be the cause. So can the network, the app's server, a tool or the app itself. Datapavan cannot tell which."
    private val tenMinutes = "Datapavan saw this in the ten minutes before 14:12."
    private val works = "That does not mean that it works now."
    private val back = "At some time in these minutes, data came back for this app. $works"
    private val noneBack = "No data came back for this app."

    private fun addresses(n: Int) = if (n == 1) "This app tried 1 address on the internet." else "This app tried $n addresses on the internet."
    private fun none(n: Int) = "${addresses(n)} No data came back from ${if (n == 1) "there" else "any of them"}."
    private fun each(n: Int) = "${addresses(n)} At some time in these minutes, data came back from ${if (n == 1) "there" else "each of them"}. $works"
    private fun some(n: Int, silent: Int) = "${addresses(n)} From $silent of them no data came back."
    private fun nothing(since: String = "14:03") = "Datapavan looked back to $since and saw no data arrive for this app in that time. Open the app, try again, then look again."

    private fun to(
        name: String, up: Long = 100, down: Long = 0, protocol: Int = 6, namedBy: Int = 1, dnsName: String = "", address: String = "192.0.2.1", via: Int = 0, tunnel: Long = 0, earlier: Long = 0,
    ) = Snapshot.Destination(
        protocol, namedBy, ech = 0, dns = 0, cameIn = false, InetAddress.getByName(address), port = 443, asn = 0, network = 0, name = name, dnsName = dnsName, resolver = "", organisation = "",
        bytes = listOf(up, down, up + earlier, down + earlier, up + earlier, down + earlier), via = via, tunnel = tunnel,
    )

    /** An app with its destinations, and [hidden], bytes up and down whose destination is not kept; in the states that they passed in. */
    private fun app(uid: Int?, vararg to: Snapshot.Destination, hidden: Pair<Long, Long> = 0L to 0L, tool: Boolean = false, tunnel: Long = 0, isTool: Boolean = false): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        fun add(window: Int, column: Int, up: Long, down: Long) {
            bytes[(window * Snapshot.COLUMNS + column) * 2] += up
            bytes[(window * Snapshot.COLUMNS + column) * 2 + 1] += down
        }
        for (one in to) for (window in 0..2) add(window, AppState.IN_USE, one.bytes[window * 2], one.bytes[window * 2 + 1])
        for (window in 0..2) {
            add(window, AppState.NOT_YET, hidden.first, 0)
            add(window, AppState.BACKGROUND, 0, hidden.second)
        }
        return Snapshot.App(uid, AppState.IN_USE, isTool, throughTool = tool, bytes = bytes, destinations = to.toList(), throughTunnel = tunnel)
    }

    private fun snapshot(vararg apps: Snapshot.App) = Snapshot(at, Snapshot.STATES, at, Snapshot.SCREEN_ON, 0, 0, 0, apps.toList())
    private fun tried(place: String?, how: How = How.UNANSWERED, ago: Long = 2, uid: Int = app, via: Int = 0, tunnel: Long = 0, local: Boolean = false) =
        Tried(uid, place, how, via, tunnel, at / minute - ago, local)

    private fun look(
        snapshot: Snapshot, vararg tried: Tried, way: AppWay = AppWay.Direct, since: Long = at - 3_600_000, back: Map<Int, Long> = emptyMap(), more: Set<Int> = emptySet(), lost: Boolean = false,
        asks: Boolean = true, together: Boolean = false, limits: Boolean = false, blocks: (String) -> Boolean = { false }, namesRefused: Boolean = false, carriers: Set<Int> = emptySet(),
        phone: PhoneNow = PhoneNow(), silentSaid: Boolean = true, uid: Int = app,
    ) = AppAccount.of(
        AppAccount.Asked(uid, way, snapshot, TriedPlaces.Held(since, back, tried.toList(), more, lost), asks, together, limits, blocks, namesRefused, carriers, phone), silentSaid = silentSaid,
    )

    private fun lines(account: Account, below: Boolean = false) = accountLines(account, below).map { it to it.words.joinToString(" ", transform = ::english) }
    private fun said(account: Account, below: Boolean = false) = lines(account, below).filter { it.first.tag == "saw-app" }.map { it.second }

    // --- The account, state by state (decision 4) ---

    @Test
    fun placesAreCountedAndNeverConnections() {
        // One server tried by two addresses and by two protocols, its name learned in three ways, is one place.
        val one = arrayOf(to("a.example"), to("a.example", namedBy = 2, protocol = 17, down = 9), to("A.example.", namedBy = 0, address = "2001:db8::1"))
        assertEquals(listOf(each(1), tenMinutes, cannotTell), said(look(snapshot(app(app, *one)), tried("a.example"))))
        assertEquals(
            listOf(each(3), tenMinutes, cannotTell),
            said(look(snapshot(app(app, to("a.example", down = 1), to("", namedBy = 4, down = 1), to("Example Ltd", namedBy = 3, address = "192.0.2.2", down = 1))))),
        )
    }

    @Test
    fun placesThatNothingCameBackFromAreTheSilentAndThoseThatNeverOpened() {
        val some = snapshot(app(app, to("a.example", down = 1), to("b.example", down = 2), to("c.example")))
        assertEquals(listOf(some(5, 3), tenMinutes, late, cannotTell), said(look(some, tried("d.example"), tried("192.0.2.9"), tried("c.example"))))
        assertEquals(some(3, 1), said(look(some)).first())
        assertEquals(listOf(none(2), tenMinutes, late, cannotTell), said(look(snapshot(app(app, to("c.example"))), tried("d.example"))))
        assertEquals(none(1), said(look(snapshot(), tried("d.example"))).first())
        assertEquals("another app's are its own", each(1), said(look(snapshot(app(app, to("a.example", down = 1)), app(other, to("o.example")), app(null, to("n.example"))), tried("p.example", uid = other))).first())
    }

    /** Whatever ordinary apps are found to show, one of two values stands, and off the page says no number that would give it away. */
    @Test
    fun fromHowManyNoDataCameBackIsSaidBehindOneConstant() {
        val some = snapshot(app(app, to("a.example", down = 1), to("c.example")))
        val all = snapshot(app(app, to("a.example", down = 1)))
        for (snapshot in listOf(some, all)) assertEquals(listOf(back, tenMinutes, cannotTell), said(look(snapshot, silentSaid = false)))
        assertEquals("None is said in any case.", none(1), said(look(snapshot(app(app, to("c.example"))), silentSaid = false)).first())
        assertFalse("off until ordinary apps were looked at (ADR 0073, decision 4)", AppAccount.SILENT_SAID)
    }

    /** What came back before the window is none of it; nor is a place with nothing in it. */
    @Test
    fun onlyTheLastTenMinutesCount() {
        val old = snapshot(app(app, to("b.example", up = 0, earlier = 50)))
        assertEquals(listOf(nothing(), late, cannotTell), said(look(old)))
        assertEquals("nor an app that is not in \"Now\"", said(look(old)), said(look(snapshot())))
        val unanswered = to("b.example").copy(bytes = listOf(0L, 0L, 50L, 0L, 50L, 0L))
        assertEquals("nor one that said nothing half an hour ago", listOf(nothing(), late, cannotTell), said(look(snapshot(app(app, unanswered)))))
    }

    /** An app that ends a connection which answered sends some bytes and waits for none: it tried nothing. A try that failed since then is one. */
    @Test
    fun aConnectionThatAnsweredBeforeAndWasClosedIsNoTry() {
        val closed = to("a.example", up = 31, earlier = 50)
        assertEquals("the page says that none came", listOf(nothing(), late, cannotTell), said(look(snapshot(app(app, closed)))))
        assertEquals("nor does it raise the number", none(1), said(look(snapshot(app(app, closed, to("c.example"))))).first())
        assertEquals("by its name, whichever address answered", nothing(), said(look(snapshot(app(app, to("a.example"), to("a.example", up = 0, earlier = 50, address = "192.0.2.2"))))).first())
        assertEquals("tried again, and failed", none(1), said(look(snapshot(app(app, closed)), tried("a.example"))).first())
        assertEquals("answered again", each(1), said(look(snapshot(app(app, to("a.example", down = 1, earlier = 50))))).first())
        assertEquals("another place's answer is its own", none(1), said(look(snapshot(app(app, to("a.example"), to("b.example", up = 0, earlier = 50))))).first())
    }

    /** A connection that never opened has the DNS answer's name alone, where the one that did open named itself otherwise. */
    @Test
    fun aTryIsKnownByTheNameThatTheAnswerGaveItsAddress() {
        val named = snapshot(app(app, to("www.example", dnsName = "Cdn.example", down = 1)))
        assertEquals(each(1), said(look(named, tried("cdn.example"))).first())
        val both = snapshot(app(app, to("www.example", dnsName = "cdn.example", down = 1), to("cdn.example", namedBy = 0)))
        assertEquals("one that stands by itself is itself", some(2, 1), said(look(both, tried("cdn.example"))).first())
        val apart = snapshot(app(app, to("www.example", dnsName = "cdn.example", down = 1), to("cdn.example", namedBy = 0, protocol = 17)))
        assertEquals("also where only datagrams went there", some(2, 1), said(look(apart, tried("cdn.example"))).first())
    }

    /** A printer's address is none of the internet's: the words say so, whether it answered or not. */
    @Test
    fun anAddressOfTheUsersOwnNetworkIsNotCalledOneOfTheInternet() {
        val printer = to("", namedBy = 4, address = "192.168.1.9")
        assertEquals("This app tried 1 address. No data came back from there.", said(look(snapshot(app(app, printer)))).first())
        assertEquals("This app tried 2 addresses. No data came back from any of them.", said(look(snapshot(app(app, to("a.example"))), tried("192.168.1.9", local = true))).first())
        assertEquals("This app tried 2 addresses. From 1 of them no data came back.", said(look(snapshot(app(app, to("", namedBy = 4, address = "fd00::1", down = 1), to("a.example"))))).first())
        assertTrue(said(look(snapshot(app(app, to("", namedBy = 4, address = "10.0.0.1", down = 1))))).first().startsWith("This app tried 1 address. At some time"))
        assertEquals("one that is not counted changes nothing", none(1), said(look(snapshot(app(app, to("a.example"))), tried("192.168.1.9", How.LIMITED, local = true))).first())
    }

    /** A datagram without an answer is never counted against a place. */
    @Test
    fun datagramsThatNothingCameBackForStandApart() {
        val udp = to("v.example", protocol = 17, namedBy = 2)
        val alone = listOf("This app sent data in a way that does not always get an answer (UDP). Nothing came back.", tenMinutes, late, cannotTell)
        val also = "It also sent data in a way that does not always get an answer (UDP). That is not counted here."
        assertEquals(alone, said(look(snapshot(app(app, udp)))))
        assertEquals("one that never left", alone, said(look(snapshot(), tried("v.example", How.DATAGRAM))))
        assertEquals("nor one whose place is not kept", alone, said(look(snapshot(), tried(null, How.DATAGRAM))))
        assertEquals(listOf(none(1), also, tenMinutes, late, cannotTell), said(look(snapshot(app(app, to("a.example"), udp)))))
        assertEquals("where data came back it is not worth a line", listOf(each(1), tenMinutes, cannotTell), said(look(snapshot(app(app, to("a.example", down = 1), udp)))))
        assertEquals("with a connection beside them it is silent", listOf(none(1), tenMinutes, late, cannotTell), said(look(snapshot(app(app, udp)), tried("v.example"))))
        assertEquals("one that opened too", listOf(none(1), tenMinutes, late, cannotTell), said(look(snapshot(app(app, udp, to("v.example"))))))
        assertEquals("answered, it is a place like any", listOf(each(1), tenMinutes, cannotTell), said(look(snapshot(app(app, udp, to("v.example", protocol = 17, down = 1))))))
    }

    // --- Where there can be no number (decisions 4 and 9) ---

    @Test
    fun whereDestinationsAreNotKeptNoNumberIsSaid() {
        assertEquals(listOf(back, tenMinutes, cannotTell), said(look(snapshot(app(app, hidden = 100L to 1L, tool = true)), way = AppWay.Tool)))
        assertEquals(listOf(back, tenMinutes, throughTunnel, cannotTell), said(look(snapshot(app(app, hidden = 100L to 1L, tunnel = 4)), way = home)))
        assertEquals(listOf(noneBack, tenMinutes, late, cannotTell), said(look(snapshot(app(app, hidden = 100L to 0L, tool = true)), way = AppWay.Tool)))
        assertEquals("a try alone", noneBack, said(look(snapshot(), tried(null, via = 1), way = AppWay.Tool)).first())
        // Some of it kept, as where the user sent the app another way meanwhile, or the switch was on for a time.
        assertEquals(back, said(look(snapshot(app(app, to("a.example", down = 1), hidden = 100L to 0L, tool = true)), way = AppWay.Tool)).first())
        assertEquals(back, said(look(snapshot(app(app, to("a.example"), hidden = 0L to 9L, tool = true)), way = AppWay.Tool)).first())
        // An app's own proxy, left out, has a place at no address.
        assertEquals(back, said(look(snapshot(app(app, to("a.example", down = 1), to("", namedBy = 4, address = "0.0.0.0", down = 2))))).first())
        // And one whose tries are more than are held.
        assertEquals(back, said(look(snapshot(app(app, to("a.example", down = 1))), more = setOf(app))).first())
        assertEquals("another app's are its own", each(1), said(look(snapshot(app(app, to("a.example", down = 1))), more = setOf(other))).first())
    }

    /** The phone's clock was set, and the tries of before went with it: what is counted is less than it was. Where nothing is, nothing is made of it. */
    @Test
    fun triesThatWereLostTakeTheNumberWithThem() {
        assertEquals(listOf(noneBack, tenMinutes, late, cannotTell), said(look(snapshot(app(app, to("a.example"))), lost = true)))
        assertEquals(listOf(nothing(), late, cannotTell), said(look(snapshot(), lost = true)))
    }

    /** Through WireGuard a connection counts as open before its first packet left: the page never concludes from silence there. */
    @Test
    fun throughWireGuardATryMayNotShow() {
        assertEquals(
            "also where data came back", listOf(each(1), tenMinutes, throughTunnel, cannotTell), said(look(snapshot(app(app, to("a.example", down = 1, via = 2, tunnel = 4))), way = home)),
        )
        assertEquals("before any data", listOf(nothing(), throughTunnel, cannotTell), said(look(snapshot(), way = home)))
        assertTrue("sent directly since", throughTunnel in said(look(snapshot(app(app, to("a.example", via = 2, tunnel = 4))))))
        assertFalse("through the tool it does", throughTunnel in said(look(snapshot(app(app, to("a.example", via = 1))), way = AppWay.Tool)))
    }

    @Test
    fun anAndroidThatIsNoLongerAskedIsSaidInPlaceOfAnAccount() {
        val unasked = "Until the phone restarts, Datapavan does not ask Android which app a connection belongs to. So it cannot say what it saw of this app."
        val snapshot = snapshot(app(app, to("a.example", down = 1)), app(other, to("a.example", down = 1)))
        assertEquals(listOf(unasked, cannotTell), said(look(snapshot, asks = false, together = true)))
        assertEquals("what Datapavan refused stands above it all the same", listOf(unasked, beside), said(look(snapshot, asks = false, namesRefused = true)))
    }

    @Test
    fun appsThatShareANumberAreSaidToCountTogether() {
        val together = "Android counts this app together with others of the same maker. What stands here is of all of them."
        assertEquals(listOf(none(1), tenMinutes, late, together, cannotTell), said(look(snapshot(app(app, to("a.example"))), together = true)))
    }

    /** The code that Android's SDK Runtime runs for an app has a number of its own, and is the app's: what it sent, tried and was refused, as the count of the limit has it. */
    @Test
    fun whatRunsInTheSdkRuntimeIsTheApps() {
        val runtime = app + 10_000
        val seen = snapshot(app(app, to("a.example", down = 1)), app(runtime, to("b.example")))
        for (uid in listOf(app, runtime)) assertEquals(some(3, 2), said(look(seen, tried("c.example", uid = runtime), uid = uid)).first())
        assertEquals("with its destinations not kept", noneBack, said(look(snapshot(app(app, to("a.example")), app(runtime, hidden = 9L to 0L)))).first())
        assertEquals(back, said(look(snapshot(app(app, to("a.example")), app(runtime, hidden = 0L to 9L)))).first())
        assertEquals(noneBack, said(look(snapshot(app(app, to("a.example"))), more = setOf(runtime))).first())
        assertEquals(listOf(Refused.TRACKERS), look(snapshot(), tried(null, How.BLOCKED, uid = runtime)).refused)
        assertEquals("since it came back into the VPN with its app", "Datapavan saw this from 14:10 to 14:12.", said(look(seen, back = mapOf(app to at - 2 * minute), uid = runtime))[1])
    }

    // --- Since when (decision 4) ---

    @Test
    fun thePageSaysSinceWhenWhereItIsLessThanTenMinutes() {
        val seen = snapshot(app(app, to("a.example")))
        val start = (at / minute - 9) * minute
        val short = "Datapavan began to watch less than a minute ago."
        assertEquals(tenMinutes, said(look(seen, since = start))[1])
        assertEquals("Datapavan saw this from 14:03 to 14:12.", said(look(seen, since = start + 1))[1])
        assertEquals("Datapavan saw this from 14:08 to 14:12.", said(look(seen, since = at - 4 * minute))[1])
        assertEquals("an app taken back into the VPN", "Datapavan saw this from 14:10 to 14:12.", said(look(seen, since = at - 4 * minute, back = mapOf(app to at - 2 * minute)))[1])
        assertEquals("another one", "Datapavan saw this from 14:08 to 14:12.", said(look(seen, since = at - 4 * minute, back = mapOf(other to at - 2 * minute)))[1])
        assertEquals("Datapavan saw this from 14:11 to 14:12.", said(look(seen, since = at - minute))[1])
        for (since in listOf(at - minute + 1, at, at + 5)) assertEquals(short, said(look(seen, since = since))[1])
        assertEquals(listOf(nothing("14:08"), late, cannotTell), said(look(snapshot(), since = at - 4 * minute)))
        assertEquals(listOf(nothing("14:12"), short, late, cannotTell), said(look(snapshot(), since = at - 10_000)))
        assertEquals("with datagrams alone it is said too", "Datapavan saw this from 14:08 to 14:12.", said(look(snapshot(), tried(null, How.DATAGRAM), since = at - 4 * minute))[1])
    }

    // --- What Datapavan refused (decision 3) ---

    private val nothingBeside = "Datapavan looked back to 14:03 and saw no data arrive for this app in that time. What Datapavan refused can be the only reason. Open the app, try again, then look again."
    private fun above(account: Account) = lines(account).filter { it.first.tag == "saw-refused" }.map { (line, words) -> line.undo to words }
    private val limit = Cause.INTERNET to "Datapavan itself kept this app from the internet, because you limited it."
    private val trackers = Cause.TRACKERS to "Datapavan itself refused connections of this app to trackers. Some apps stop when a tracker does not answer."
    private val names = null to "Datapavan itself gave this app no address for some trackers."

    @Test
    fun whatDatapavanRefusedStandsAboveAndIsNotCounted() {
        val account = look(snapshot(app(app, to("a.example", down = 1))), tried("t.example", How.BLOCKED), tried("l.example", How.LIMITED))
        assertEquals(listOf(limit, trackers), above(account))
        assertEquals(listOf(each(1), tenMinutes, beside), said(account))
        val alone = look(snapshot(), tried(null, How.BLOCKED))
        assertEquals(listOf(trackers), above(alone))
        assertEquals(listOf(nothingBeside, late, beside), said(alone))
        assertEquals("another app's are its own", emptyList<Refused>(), look(snapshot(), tried("t.example", How.BLOCKED, uid = other)).refused)
        assertEquals(emptyList<Refused>(), look(snapshot(), tried("t.example")).refused)
    }

    /** Most of what blocking refuses is a lookup, which leaves a count and no record: it is said without a time, and its undo stands with the other settings. */
    @Test
    fun namesOfTrackersThatGotNoAddressAreSaid() {
        val account = look(snapshot(), namesRefused = true)
        assertEquals(listOf(names), above(account))
        assertEquals(listOf(nothingBeside, late, beside), said(account))
        assertEquals("a connection that was refused says as much", listOf(trackers), above(look(snapshot(), tried(null, How.BLOCKED), namesRefused = true)))
        assertEquals(listOf(limit, names), above(look(snapshot(), limits = true, namesRefused = true)))
    }

    /** A lookup that the limit refused leaves no record, and a connection one in ten minutes: what the engine counted stands for both. */
    @Test
    fun aLimitThatRefusedIsSaidByItsCountToo() {
        val account = look(snapshot(), limits = true)
        assertEquals(listOf(limit), above(account))
    }

    /** With "No internet" and something refused the cause is known: no other is named, and nobody is sent to try again what cannot succeed. */
    @Test
    fun whereTheAppHasNoInternetByChoiceNothingElseIsBlamed() {
        for (below in listOf(false, true)) {
            assertEquals(emptyList<String>(), said(look(snapshot(), limits = true), below))
            assertEquals("what came before the choice is said", listOf(each(1), tenMinutes), said(look(snapshot(app(app, to("a.example", down = 1))), limits = true), below))
            assertEquals(listOf("This app sent data in a way that does not always get an answer (UDP). Nothing came back.", tenMinutes, late), said(look(snapshot(), tried(null, How.DATAGRAM), limits = true), below))
            assertEquals("on an Android 10 too", 1, said(look(snapshot(), asks = false, limits = true), below).size)
        }
        assertEquals("a limit that holds only at times leaves the others", beside, said(look(snapshot(), tried(null, How.LIMITED))).last())
    }

    /** One that the app tried again after the user let it through is a try like any other; and so is not one refused after. */
    @Test
    fun aPlaceThatFailedAfterItWasLetThroughIsCounted() {
        fun first(vararg tried: Tried) = said(look(snapshot(), *tried)).first()
        fun refused(ago: Long, by: How = How.LIMITED, via: Int = 0) = tried("a.example", by, ago, via = via)
        assertEquals(none(1), first(refused(5), tried("a.example", ago = 2)))
        assertEquals(nothingBeside, first(refused(2), tried("a.example", ago = 5)))
        assertEquals("in one minute nobody can say", nothingBeside, first(refused(2), tried("a.example", ago = 2)))
        // Of several, the last of each: by the limit and by blocking, and by two ways.
        assertEquals(nothingBeside, first(refused(2), refused(5, How.BLOCKED), tried("a.example", ago = 3)))
        assertEquals(nothingBeside, first(refused(5), refused(2, How.BLOCKED), tried("a.example", ago = 3)))
        assertEquals(none(1), first(refused(3), tried("a.example", ago = 2), tried("a.example", ago = 5, via = 1)))
        assertEquals(none(1), first(refused(3), tried("a.example", ago = 5), tried("a.example", ago = 2, via = 1)))
    }

    /** A tracker that is refused at its first bytes has sent them, and its record comes a minute later. */
    @Test
    fun aPlaceThatBlockingRefusesIsNeverSilent() {
        val seen = snapshot(app(app, to("a.example", down = 1), to("t.example")))
        for (account in listOf(look(seen, blocks = { it == "t.example" }), look(seen, tried("t.example", How.BLOCKED)))) {
            assertEquals(listOf(trackers), above(account))
            assertEquals(each(1), said(account).first())
        }
        assertEquals("one that never opened was not refused", emptyList<Refused>(), look(snapshot(), tried("t.example"), blocks = { true }).refused)
        assertEquals("nor one that answered", emptyList<Refused>(), look(snapshot(app(app, to("t.example", down = 1))), blocks = { true }).refused)
        assertEquals("by one of its two connections", emptyList<Refused>(), look(snapshot(app(app, to("t.example", down = 1), to("t.example", namedBy = 0))), blocks = { true }).refused)
    }

    /** What the engine counted of blocking, by the rows that are not allowed: connections for a name, lookups for the app. */
    @Test
    fun whatBlockingRefusedIsReadFromItsCounts() {
        val table = checkNotNull(BlockingTable.parse(File("../../data/blocking/hosts.tsv").readText()))
        val facts = BlockingFacts(table, intArrayOf(), TrackerCode.parse(File("../../data/exodus/trackers.tsv").readText()), setOf(app), emptyList(), emptyMap(), emptyMap())
        val (one, two) = table.rows.map { it.host }.let { hosts -> hosts.first() to hosts.last() }
        val packages = listOf("com.example.game")
        val counted = listOf(Tally(app, one, 0, 2, 0), Tally(app, two, 5, 0, 0), Tally(other, two, 0, 1, 0))
        fun refused(view: BlockingView, uid: Int = app) = refusesNow(view, uid, packages).let { refuses -> listOf(one, "x.$one", two, "a.example").map(refuses) } to namesRefused(view, uid, packages)
        val none = listOf(false, false, false, false) to false
        val view = BlockingView(on = true, facts, counted)
        assertEquals("a lookup alone has no connection that could look silent", listOf(true, true, false, false) to true, refused(view))
        assertEquals("its code in the SDK Runtime is counted with it", refused(view), refused(view, app + 10_000))
        assertEquals("another app's are its own", listOf(false, false, true, false) to false, refused(view, other))
        assertEquals(none, refused(view.copy(on = false)))
        assertEquals("the app is allowed for now", none, refused(view.copy(appsAllowed = mapOf("com.example.game" to 1L))))
        assertEquals("blocking is paused", none, refused(view.copy(pausedUntil = 1L)))
        assertEquals("the one row is allowed", listOf(false, false, false, false) to true, refused(view.copy(entriesAllowed = setOf("com.example.game" to one))))
        assertEquals("the other is", listOf(true, true, false, false) to false, refused(view.copy(entriesAllowed = setOf("com.example.game" to two))))
        assertEquals("another app's allowance is its own", refused(view), refused(view.copy(entriesAllowed = setOf("com.example.other" to one, "com.example.other" to two))))
        assertEquals("without a table no name has a row", listOf(false, false, false, false) to true, refused(view.copy(facts = null)))
    }

    // --- The other apps (decision 5) ---

    private val othersBack = "At some time in these minutes, data came back for other apps that go to the internet the same way as this one. It may have stopped since."
    private val othersNone = "In these minutes, other apps that go to the internet the same way as this one tried too, and no data came back for them."
    private fun others(vararg apps: Snapshot.App, way: AppWay = AppWay.Direct, tried: Array<Tried> = emptyArray(), carriers: Set<Int> = emptySet()) =
        said(look(snapshot(*apps), *tried, way = way, carriers = carriers)).dropLast(1).last().takeIf { "other apps" in it }

    @Test
    fun theOtherAppsAreThoseThatGoTheSameWay() {
        val direct = app(other, to("o.example", down = 1))
        val tool = app(other, to("o.example", down = 1, via = 1))
        val tunnel = app(other, to("o.example", down = 1, via = 2, tunnel = 4))
        val beneath = app(other, to("o.example", down = 1, via = 3))
        fun said(way: AppWay) = listOf(direct, tool, tunnel, beneath).map { others(it, way = way) }
        assertEquals("the network's own proxy is no way of the user's", listOf(othersBack, null, null, othersBack), said(AppWay.Direct))
        assertEquals(listOf(null, othersBack, null, null), said(AppWay.Tool))
        assertEquals(listOf(null, null, othersBack, null), said(home))
        assertEquals("another configuration", listOf(null, null, null, null), said(AppWay.Tunnel("work", 5)))
        assertEquals("one that cannot be read", listOf(null, null, null, null), said(AppWay.Tunnel(null)))
    }

    @Test
    fun theOtherAppsAreSaidOnlyWhereSomeOfThemTried() {
        assertEquals(null, others())
        assertEquals(null, others(app(app, to("a.example", down = 1))))
        assertEquals(othersNone, others(app(other, to("o.example"))))
        assertEquals(othersNone, others(tried = arrayOf(tried("o.example", uid = other))))
        assertEquals("by another way", null, others(tried = arrayOf(tried("o.example", uid = other, via = 1))))
        assertEquals("one that Datapavan refused, and a datagram, are none", null, others(app(other, to("o.example", protocol = 17)), tried = arrayOf(tried("o.example", How.BLOCKED, uid = other), tried("u", How.DATAGRAM, uid = other))))
        assertEquals("one is enough", othersBack, others(app(other, to("o.example")), app(10_003, to("p.example", down = 1))))
        assertEquals("in the same minutes", null, others(app(other, to("o.example", up = 0, earlier = 9))))
        // Its own code under another number, Android's own parts, the chain's tool, and what has no app, are no other apps.
        for (none in listOf(app(20_001, to("o.example", down = 1)), app(1_000, to("o.example", down = 1)), app(other, to("o.example", down = 1), isTool = true), app(null, to("o.example", down = 1)))) {
            assertEquals(null, others(none))
        }
        assertEquals("its own tries", null, others(tried = arrayOf(tried("o.example", uid = 20_001))))
        // Nor is any tool that could carry other apps, whether the chain has it or not.
        assertEquals(null, others(app(other, to("o.example", down = 1)), tried = arrayOf(tried("o.example", uid = other)), carriers = setOf(other)))
        assertEquals(othersBack, others(app(other, to("o.example", down = 1)), carriers = setOf(10_003)))
    }

    /** A television answers though the internet is gone: for an app that goes directly, nothing of the user's own network tells of the way. */
    @Test
    fun whatAnswersInTheUsersOwnNetworkTellsNothingOfTheWay() {
        val television = to("", namedBy = 4, address = "192.168.1.7", down = 1)
        assertEquals(null, others(app(other, television)))
        assertEquals("nor its silence", null, others(app(other, television.copy(bytes = listOf(9L, 0L, 9L, 0L, 9L, 0L))), tried = arrayOf(tried("192.168.1.8", uid = other, local = true))))
        assertEquals(othersNone, others(app(other, television, to("o.example"))))
        assertEquals("through a configuration such an address is on its far side", othersBack, others(app(other, television.copy(via = 2, tunnel = 4)), way = home))
        assertEquals(othersNone, others(tried = arrayOf(tried("10.0.0.1", uid = other, via = 1, local = true)), way = AppWay.Tool))
    }

    @Test
    fun theOtherAppsCountWithTheirDestinationsNotKept() {
        val hidden = app(other, hidden = 9L to 1L, tool = true)
        assertEquals(listOf(othersBack, null, null), listOf(AppWay.Tool, AppWay.Direct, home).map { others(hidden, way = it) })
        assertEquals(listOf(null, null, othersNone), listOf(AppWay.Tool, AppWay.Direct, home).map { others(app(other, hidden = 9L to 0L, tunnel = 4), way = it) })
        assertEquals("by both ways, nobody can say which", null, others(app(other, hidden = 9L to 1L, tool = true, tunnel = 4), way = AppWay.Tool))
        assertEquals("what it has by another way is that way's", null, others(app(other, to("o.example", down = 5), tool = true), way = AppWay.Tool))
        assertEquals("nothing said of its destinations", null, others(app(other, hidden = 9L to 1L), way = AppWay.Direct))
    }

    // --- The whole phone (decision 2) ---

    private fun phone(now: PhoneNow, way: AppWay = AppWay.Direct) = AppAccount.phone(now, way, at).map { fact -> phoneWords(fact).joinToString(" ", transform = ::english) }

    @Test
    fun whatHoldsForTheWholePhoneIsSaidFirst() {
        val noNetwork = "This phone is on no network now, so no app gets an answer. Turn on Wi-Fi or mobile data, then look again."
        assertEquals(emptyList<String>(), phone(PhoneNow()))
        assertEquals(listOf(noNetwork), phone(PhoneNow(network = false, signIn = true, unconfirmed = 99, namesOut = 99)))
        assertEquals(
            listOf("Android says that this network wants you to sign in first. Until you do, apps may get no answer. You can sign in from Android's own message, or from the phone's Wi-Fi settings."),
            phone(PhoneNow(signIn = true, unconfirmed = 99)),
        )
        val held = phone(PhoneNow(ownHeld = true))
        assertTrue("$held", held.single().startsWith("This phone needs a restart Android cut Datapavan off from the network"))
        val account = look(snapshot(), phone = PhoneNow(network = false))
        assertEquals("above all that is said of the app", listOf(noNetwork, nothing(), late, cannotTell), lines(account).map { it.second })
    }

    /** Android asks on every new network, and that takes some seconds: a moment without its word is no news. */
    @Test
    fun androidsWordIsGivenTenSeconds() {
        val noInternet = "Android found no internet on this network. That is Android's word: it asks only a few servers, and a network can stop just those. Try another network if you can."
        assertEquals(listOf(emptyList(), listOf(noInternet), listOf(noInternet)), listOf(9L, 10L, 600L).map { phone(PhoneNow(unconfirmed = it)) })
        val provider = "Android could not confirm that this network has internet. A Private DNS provider is set in Android. If that provider does not answer here, no app finds its servers. You can change this in the phone's network settings."
        assertEquals("the provider may be all that does not answer", listOf(provider), phone(PhoneNow(unconfirmed = 10, provider = true)))
        assertEquals(emptyList<String>(), phone(PhoneNow(provider = true)) + phone(PhoneNow(unconfirmed = 9, provider = true)))
    }

    @Test
    fun namesWithoutAnAnswerAreSaidOfTheAppsThatAreWithoutThem() {
        val names = "Since 14:09, names have had no answer, for every app that goes directly. Without an answer, apps cannot find their servers. Below you can change how names are looked up."
        assertEquals(listOf(names), phone(PhoneNow(namesOut = 180)))
        assertEquals("a moment without one is no news", listOf(0, 1), listOf(9L, 10L).map { phone(PhoneNow(namesOut = it)).size })
        assertEquals("the tool and a configuration look names up themselves", listOf(0, 0), listOf(AppWay.Tool, home).map { phone(PhoneNow(namesOut = 180), it).size })
        for (way in listOf(AppWay.Direct, AppWay.Tool, home)) {
            assertEquals(listOf(names.replace("every app that goes directly", "every app")), phone(PhoneNow(namesOut = 180, provider = true), way))
        }
    }

    @Test
    fun aConfigurationThatDoesNotAnswerOrCannotBeUsedIsSaidOfItsApps() {
        val begins = "This app goes through WireGuard: home. "
        val silent = listOf(Kind.NOT_ANSWERING, Kind.NAME_UNANSWERED)
        val useless = listOf(Kind.MISSING, Kind.LOCKED, Kind.UNAVAILABLE, Kind.LOST)
        fun of(now: PhoneNow) = Kind.entries.filter { kind -> phone(now.copy(tunnel = kind), home).any { it.startsWith(begins) } }
        assertEquals((silent + useless).toSet(), of(PhoneNow()).toSet())
        assertEquals("no server answers a phone that has no network, or whose packets Android holds", listOf(useless.toSet(), useless.toSet()), listOf(PhoneNow(network = false), PhoneNow(ownHeld = true)).map { of(it).toSet() })
        for (kind in Kind.entries) assertEquals("an app that goes another way", emptyList<String>(), phone(PhoneNow(tunnel = kind)))
        assertEquals("${begins}The server does not answer. Its apps wait, and nothing of theirs goes out directly.", phone(PhoneNow(tunnel = Kind.NOT_ANSWERING), home).single())
        val nameless = phone(PhoneNow(tunnel = Kind.LOST), AppWay.Tunnel(null, 4)).single()
        assertTrue(nameless, nameless.startsWith("This app goes through a WireGuard configuration. ") && "$" !in nameless)
    }

    // --- What it cannot tell (decision 6) ---

    /** Always the last, and with the user's settings where any stand below it; not where Android holds Datapavan's own packets back, and the cause is known. */
    @Test
    fun whatItCannotTellNamesTheSettingsBelowIt() {
        val seen = snapshot(app(app, to("a.example")))
        assertEquals(cannotTell, said(look(seen)).last())
        assertEquals("The network, the app's server, a tool, the app itself or one of your settings below can be the cause. Datapavan cannot tell which.", said(look(seen), below = true).last())
        assertEquals(beside, said(look(seen, namesRefused = true)).last())
        assertEquals(
            "What Datapavan refused can be the cause, and so can one of your settings below. So can the network, the app's server, a tool or the app itself. Datapavan cannot tell which.",
            said(look(seen, namesRefused = true), below = true).last(),
        )
        val held = look(seen, phone = PhoneNow(ownHeld = true))
        assertEquals(listOf(none(1), tenMinutes, late), said(held, below = true))
        assertEquals("nor of an Android that is no longer asked", 1, said(look(seen, phone = PhoneNow(ownHeld = true), asks = false)).size)
    }

    /** What a screen reader says by itself once it is another: all above the app's first sentence, that sentence and the time. */
    @Test
    fun aNewLookIsSpoken() {
        val account = look(snapshot(app(app, to("a.example")), app(other, to("o.example"))), tried("t", How.BLOCKED), phone = PhoneNow(unconfirmed = 99), since = at - 2 * minute)
        assertEquals(listOf("saw-phone" to true, "saw-refused" to true, "saw-app" to true, "saw-app" to true, "saw-app" to false, "saw-app" to false, "saw-app" to false), lines(account).map { it.first.tag to it.first.spoken })
        for (since in listOf(at - 3_600_000, at)) assertTrue(lines(look(snapshot(app(app, to("a.example"))), since = since))[1].first.spoken)
    }

    // --- What is never said (decision 8) ---

    @Test
    fun noSentenceNamesACulpritOrAPlace() {
        val words = Regex("<(string|plurals) name=\"(saw_[a-z_]+|not_working_(vpn_off|no_setting|other_network|through_tool|leave_out))\">(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(texts).map { it.groupValues[2] to it.groupValues[4] }.toMap()
        assertTrue("${words.size}", words.size >= 43)
        for ((name, text) in words) {
            assertFalse("$name: $text", Regex("(?i)block|filter|censor|other side|per cent|percent|%%|%1\\\$s%|Keep nothing|attack|spy").containsMatchIn(text))
            if (!name.startsWith("saw_refused") && "beside" !in name) assertFalse("$name: $text", Regex("(?i)refuse").containsMatchIn(text))
        }
    }

    @Test
    fun everySentenceHasWordsOfItsOwn() {
        val all = listOf(
            Said.Unasked, Said.From(2, 1), Said.From(2, 1, local = true), Said.NoneOf(1), Said.NoneOf(2), Said.NoneOf(2, local = true), Said.EachOf(1), Said.EachOf(2), Said.EachOf(2, local = true),
            Said.Back, Said.NoneBack, Said.Nothing(at, true), Said.Nothing(at, false), Said.Datagrams(true), Said.Datagrams(false), Said.TenMinutes(at), Said.Between(at, at), Said.Short, Said.Late,
            Said.LateTunnel, Said.Together, Said.OthersBack, Said.OthersNone, Said.CannotTell(true, true), Said.CannotTell(true, false), Said.CannotTell(false, true), Said.CannotTell(false, false),
        ).map(::saidWords)
        assertEquals(all.size, all.map { words -> words.joinToString(" ", transform = ::english) }.toSet().size)
        assertEquals(listOf("saw_refused_internet", "saw_refused_trackers", "saw_refused_names"), Refused.entries.map { name(refusedWords(it), R.string::class.java) })
    }

    // --- What helps (decision 7) ---

    /** The condition on turning the VPN off: it would take every app's way and every choice of the user's with it, of all apps at once. */
    @Test
    fun theVpnIsTurnedOffOnlyWhereThatUndoesNoChoice() {
        assertFalse(offUncovers(chained = false, tunnelled = false, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = true, tunnelled = false, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = true, limited = false, onlyOdoh = false))
        assertTrue("configurations that cannot be read now", offUncovers(chained = false, tunnelled = null, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = false, limited = true, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = false, limited = false, onlyOdoh = true))
        assertTrue("nothing was read", HelpFacts().uncovers)
    }

    private val asMany = InternetChoice()
    private fun help(
        found: List<Cause> = emptyList(), way: AppWay = AppWay.Direct, choice: InternetChoice = asMany, facts: HelpFacts = HelpFacts(lockdown = false, uncovers = false),
    ) = helps(found, way, choice, facts)
    private val covers = HelpFacts(tool = true, lockdown = false, uncovers = true)

    @Test
    fun whatHelpsIsOnlyWhatFits() {
        assertEquals(listOf(Help.NETWORK, Help.VPN_OFF), help())
        assertEquals(listOf(Help.NETWORK, Help.TOOL, Help.LEAVE_OUT), help(facts = covers))
        assertEquals("a setting is changed first", listOf(Help.NETWORK, Help.TOOL), help(listOf(Cause.TRACKERS), facts = covers))
        assertEquals(listOf(Help.NETWORK), help(listOf(Cause.TRACKERS)))
        assertEquals(listOf(Help.NETWORK), help(listOf(Cause.WAY), AppWay.Tool, facts = covers))
        assertEquals("only an app that goes directly", listOf(Help.NETWORK), help(way = AppWay.Tool, facts = covers))
        assertEquals("without a network nothing tells anything", emptyList<Help>(), help(facts = covers.copy(network = false)) + help(facts = HelpFacts(network = false, lockdown = false, uncovers = false)))
        assertEquals("the tool itself", listOf(Help.NETWORK), help(facts = covers.copy(isTool = true)))
        assertEquals("no tool is set up", listOf(Help.NETWORK, Help.LEAVE_OUT), help(facts = covers.copy(tool = false)))
    }

    /** A limit that keeps the app off a network, or off all, would answer the trial itself; one that holds only out of use does not. A limited app cannot be left out, in its hour either. */
    @Test
    fun aLimitAnswersTheTrialItself() {
        fun standing(choice: InternetChoice) = help(listOf(Cause.INTERNET), choice = choice, facts = covers)
        for (choice in listOf(InternetChoice.NONE, InternetChoice(offWifi = true), InternetChoice(offMobile = true), InternetChoice(offWifi = true, offMobile = true), InternetChoice(InternetChoice.Use.IN_USE, offWifi = true))) {
            assertEquals("$choice", emptyList<Help>(), standing(choice))
            assertEquals("in its hour", listOf(Help.NETWORK, Help.TOOL), help(choice = choice, facts = covers))
        }
        assertEquals(listOf(Help.NETWORK, Help.TOOL), standing(InternetChoice(InternetChoice.Use.IN_USE)))
    }

    /** Until the phone starts again, no network and no tool changes anything; without the VPN, and for one app outside it, the phone works. */
    @Test
    fun whereAndroidHoldsDatapavanBackNoNetworkHelps() {
        assertEquals(listOf(Help.VPN_OFF), help(facts = HelpFacts(lockdown = false, uncovers = false, ownHeld = true)))
        assertEquals(listOf(Help.LEAVE_OUT), help(facts = covers.copy(ownHeld = true)))
    }

    /** Under "Block connections without VPN" an app outside has no internet at all, and no app has any with the VPN off: the trial would tell a falsehood. */
    @Test
    fun whereAndroidBlocksWhatHasNoVpnNeitherIsAdvised() {
        for (lockdown in listOf(true, null)) for (uncovers in listOf(true, false)) {
            assertEquals("$lockdown $uncovers, nor where Android did not say", listOf(Help.NETWORK), help(facts = HelpFacts(lockdown = lockdown, uncovers = uncovers)))
        }
    }

    @Test
    fun theWordsOfWhatHelpsAreTheirOwn() {
        assertEquals(
            listOf("not_working_other_network", "not_working_through_tool", "not_working_leave_out", null), Help.entries.map { help -> helpWords(help)?.let { name(it, R.string::class.java) } },
        )
        val off = english(Words(R.string.not_working_vpn_off))
        assertTrue("with what the network then sees of every app", "turn Datapavan's VPN off for a moment" in off && "the network can see the names that your apps look up" in off)
        assertTrue(off.startsWith(english(Words(R.string.not_working_no_setting))))
        assertFalse("VPN off" in english(Words(R.string.not_working_no_setting)))
        assertTrue("\"${english(Words(R.string.left_out_title))}\"" in english(Words(R.string.not_working_leave_out)))
    }
}
