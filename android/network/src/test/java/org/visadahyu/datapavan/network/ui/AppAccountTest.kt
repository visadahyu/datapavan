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
        val with = words.times.map { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalTime().toString().take(5) } + listOfNotNull(words.tunnel?.let { it.name ?: "(closed)" })
        return with.foldIndexed(text.replace("\\'", "'").replace("\\\"", "\"")) { i, said, value -> said.replace("%${i + 1}\$s", value) }.also { assertFalse(it, "%" in it) }
    }

    /** What stands under the account of every app, and under every one that is no WireGuard configuration's. */
    private val late = "A try that nobody answers shows here only after up to two minutes."
    private val cannotTell = "The network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."
    private val beside = "Apart from what Datapavan refused, the network, the app's server, a tool or the app itself can be the cause. Datapavan cannot tell which."
    private val tenMinutes = "Datapavan saw this in the ten minutes before 14:12."
    private val works = "That does not mean that the app works."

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
    private fun tried(place: String?, how: How = How.UNANSWERED, ago: Long = 2, uid: Int = app, via: Int = 0, tunnel: Long = 0) = Tried(uid, place, how, via, tunnel, at / minute - ago)

    private fun look(
        snapshot: Snapshot, vararg tried: Tried, way: AppWay = AppWay.Direct, since: Long = at - 3_600_000, back: Map<Int, Long> = emptyMap(), more: Set<Int> = emptySet(), asks: Boolean = true,
        together: Boolean = false, limits: Boolean = false, blocks: (String) -> Boolean = { false }, silentSaid: Boolean = true,
    ) = AppAccount.of(AppAccount.Asked(app, way, snapshot, TriedPlaces.Held(since, back, tried.toList(), more), asks, together, limits, blocks), silentSaid = silentSaid)

    private fun said(account: Account) = account.said.map { one -> saidWords(one).joinToString(" ", transform = ::english) }

    // --- The account, state by state (decision 4) ---

    @Test
    fun placesAreCountedAndNeverConnections() {
        // One server tried by two addresses and by two protocols, its name learned in three ways, is one place.
        val one = arrayOf(to("a.example"), to("a.example", namedBy = 2, protocol = 17, down = 9), to("A.example.", namedBy = 0, address = "2001:db8::1"))
        assertEquals(
            listOf("This app tried 1 place, and data came back from there. $works", tenMinutes, late, cannotTell),
            said(look(snapshot(app(app, *one)), tried("a.example"))),
        )
        assertEquals(
            listOf("This app tried 3 places, and data came back from each. $works", tenMinutes, late, cannotTell),
            said(look(snapshot(app(app, to("a.example", down = 1), to("", namedBy = 4, down = 1), to("Example Ltd", namedBy = 3, address = "192.0.2.2", down = 1))))),
        )
    }

    @Test
    fun placesThatNothingCameBackFromAreTheSilentAndThoseThatNeverOpened() {
        val some = snapshot(app(app, to("a.example", down = 1), to("b.example", down = 2), to("c.example")))
        assertEquals(
            listOf("This app tried 5 places. From 3 of them no data came back.", tenMinutes, late, cannotTell),
            said(look(some, tried("d.example"), tried("192.0.2.9"), tried("c.example"))),
        )
        assertEquals("This app tried 3 places. From 1 of them no data came back.", said(look(some)).first())
        assertEquals(
            listOf("This app tried 2 places. No data came back from any of them.", tenMinutes, late, cannotTell),
            said(look(snapshot(app(app, to("c.example"))), tried("d.example"))),
        )
        assertEquals("This app tried 1 place. No data came back from there.", said(look(snapshot(), tried("d.example"))).first())
    }

    /** Whatever ordinary apps are found to show, one of two values stands, and off the page says no number that would give it away. */
    @Test
    fun fromHowManyNoDataCameBackIsSaidBehindOneConstant() {
        val some = snapshot(app(app, to("a.example", down = 1), to("c.example")))
        val all = snapshot(app(app, to("a.example", down = 1)))
        for (snapshot in listOf(some, all)) {
            assertEquals(listOf("Data came back for this app. $works", tenMinutes, late, cannotTell), said(look(snapshot, silentSaid = false)))
        }
        assertEquals("None is said in any case.", "This app tried 1 place. No data came back from there.", said(look(snapshot(app(app, to("c.example"))), silentSaid = false)).first())
        assertFalse("off until ordinary apps were looked at (ADR 0073, decision 4)", AppAccount.SILENT_SAID)
    }

    /** What came back before the window is none of it; nor is a place with nothing in it. */
    @Test
    fun onlyTheLastTenMinutesCount() {
        assertEquals("This app tried 1 place. No data came back from there.", said(look(snapshot(app(app, to("a.example", earlier = 50), to("b.example", up = 0, earlier = 50))))).first())
        assertEquals(
            listOf("Since 14:03, Datapavan has seen no data pass for this app. Open the app, try again, then look again.", late, cannotTell),
            said(look(snapshot(app(app, to("b.example", up = 0, earlier = 50))))),
        )
        assertEquals("nor an app that is not in \"Now\"", said(look(snapshot(app(app, to("b.example", up = 0, earlier = 50))))), said(look(snapshot())))
    }

    /** A connection that never opened has the DNS answer's name alone, where the one that did open named itself otherwise. */
    @Test
    fun aTryIsKnownByTheNameThatTheAnswerGaveItsAddress() {
        val named = snapshot(app(app, to("www.example", dnsName = "Cdn.example", down = 1)))
        assertEquals("This app tried 1 place, and data came back from there. $works", said(look(named, tried("cdn.example"))).first())
        val both = snapshot(app(app, to("www.example", dnsName = "cdn.example", down = 1), to("cdn.example", namedBy = 0)))
        assertEquals("one that stands by itself is itself", "This app tried 2 places. From 1 of them no data came back.", said(look(both, tried("cdn.example"))).first())
        val apart = snapshot(app(app, to("www.example", dnsName = "cdn.example", down = 1), to("cdn.example", namedBy = 0, protocol = 17)))
        assertEquals("also where only datagrams went there", "This app tried 2 places. From 1 of them no data came back.", said(look(apart, tried("cdn.example"))).first())
    }

    /** A datagram without an answer is never counted against a place. */
    @Test
    fun datagramsThatNothingCameBackForStandApart() {
        val udp = to("v.example", protocol = 17, namedBy = 2)
        val alone = listOf("This app only sent data in a way that does not always get an answer (UDP). Nothing came back.", tenMinutes, late, cannotTell)
        assertEquals(alone, said(look(snapshot(app(app, udp)))))
        assertEquals("one that never left", alone, said(look(snapshot(), tried("v.example", How.DATAGRAM))))
        assertEquals("nor one whose place is not kept", alone, said(look(snapshot(), tried(null, How.DATAGRAM))))
        assertEquals(
            listOf(
                "This app tried 1 place, and data came back from there. $works",
                "It also sent data in a way that does not always get an answer (UDP). Where nothing came back from there, that is not counted here.", tenMinutes, late, cannotTell,
            ),
            said(look(snapshot(app(app, to("a.example", down = 1), udp)))),
        )
        assertEquals("with a connection beside them it is silent", "This app tried 1 place. No data came back from there.", said(look(snapshot(app(app, udp)), tried("v.example"))).first())
        assertEquals(
            "answered, it is a place like any", listOf("This app tried 1 place, and data came back from there. $works", tenMinutes, late, cannotTell),
            said(look(snapshot(app(app, udp, to("v.example", protocol = 17, down = 1))))),
        )
        assertEquals(4, said(look(snapshot(app(app, udp)), tried("v.example"))).size)
    }

    // --- Where there can be no number (decisions 4 and 9) ---

    @Test
    fun whereDestinationsAreNotKeptNoNumberIsSaid() {
        val why = "Datapavan does not hold every place that this app tried, so it gives no number."
        for ((way, app, last) in listOf(
            Triple(AppWay.Tool, app(app, hidden = 100L to 1L, tool = true), late),
            Triple(home, app(app, hidden = 100L to 1L, tunnel = 4), "Through a WireGuard configuration, a try that nobody answers may not show here."),
        )) {
            assertEquals(listOf("Data came back for this app. $works", why, tenMinutes, last, cannotTell), said(look(snapshot(app), way = way)))
        }
        assertEquals(
            listOf("No data came back for this app.", why, tenMinutes, late, cannotTell),
            said(look(snapshot(app(app, hidden = 100L to 0L, tool = true)), way = AppWay.Tool)),
        )
        assertEquals("a try alone", "No data came back for this app.", said(look(snapshot(), tried(null, via = 1), way = AppWay.Tool)).first())
        // Some of it kept, as where the user sent the app another way meanwhile, or the switch was on for a time.
        assertEquals(listOf("Data came back for this app. $works", why), said(look(snapshot(app(app, to("a.example", down = 1), hidden = 100L to 0L, tool = true)), way = AppWay.Tool)).take(2))
        assertEquals(listOf("Data came back for this app. $works", why), said(look(snapshot(app(app, to("a.example"), hidden = 0L to 9L, tool = true)), way = AppWay.Tool)).take(2))
        // An app's own proxy, left out, has a place at no address.
        assertEquals(why, said(look(snapshot(app(app, to("a.example", down = 1), to("", namedBy = 4, address = "0.0.0.0", down = 2)))))[1])
        // And one whose tries are more than are held.
        assertEquals(listOf("Data came back for this app. $works", why), said(look(snapshot(app(app, to("a.example", down = 1))), more = setOf(app))).take(2))
        assertEquals("another app's are its own", "This app tried 1 place, and data came back from there. $works", said(look(snapshot(app(app, to("a.example", down = 1))), more = setOf(other))).first())
    }

    /** Through WireGuard a connection counts as open before its first packet left: the page never concludes from silence there. */
    @Test
    fun throughWireGuardATryMayNotShow() {
        val tunnel = "Through a WireGuard configuration, a try that nobody answers may not show here."
        assertEquals(
            listOf("This app tried 1 place, and data came back from there. $works", tenMinutes, tunnel, cannotTell),
            said(look(snapshot(app(app, to("a.example", down = 1, via = 2, tunnel = 4))), way = home)),
        )
        assertEquals("before any data", tunnel, said(look(snapshot(), way = home))[1])
        assertTrue("sent directly since", tunnel in said(look(snapshot(app(app, to("a.example", via = 2, tunnel = 4))))))
        assertFalse("through the tool it does", tunnel in said(look(snapshot(app(app, to("a.example", via = 1))), way = AppWay.Tool)))
    }

    @Test
    fun anAndroidThatIsNoLongerAskedIsSaidInPlaceOfAnAccount() {
        val unasked = "Until the phone restarts, Datapavan does not ask Android which app a connection belongs to. So it cannot say what it saw of this app."
        val snapshot = snapshot(app(app, to("a.example", down = 1)), app(other, to("a.example", down = 1)))
        assertEquals(listOf(unasked, cannotTell), said(look(snapshot, asks = false, together = true)))
    }

    @Test
    fun appsThatShareANumberAreSaidToCountTogether() {
        val together = "This is of all the apps that share one number in Android with this app."
        assertEquals(listOf(tenMinutes, late, together, cannotTell), said(look(snapshot(app(app, to("a.example"))), together = true)).drop(1))
    }

    // --- Since when (decision 4) ---

    @Test
    fun thePageSaysSinceWhenWhereItIsLessThanTenMinutes() {
        val seen = snapshot(app(app, to("a.example")))
        val start = (at / minute - 9) * minute
        assertEquals(tenMinutes, said(look(seen, since = start))[1])
        assertEquals("Datapavan saw this from 14:03 to 14:12.", said(look(seen, since = start + 1))[1])
        assertEquals("Datapavan saw this from 14:08 to 14:12.", said(look(seen, since = at - 4 * minute))[1])
        assertEquals("an app taken back into the VPN", "Datapavan saw this from 14:10 to 14:12.", said(look(seen, since = at - 4 * minute, back = mapOf(app to at - 2 * minute)))[1])
        assertEquals("another one", "Datapavan saw this from 14:08 to 14:12.", said(look(seen, since = at - 4 * minute, back = mapOf(other to at - 2 * minute)))[1])
        assertEquals("Datapavan saw this from 14:11 to 14:12.", said(look(seen, since = at - minute))[1])
        for (since in listOf(at - minute + 1, at, at + 5)) assertEquals("Datapavan began to watch less than a minute ago.", said(look(seen, since = since))[1])
        assertEquals(
            listOf("Since 14:08, Datapavan has seen no data pass for this app. Open the app, try again, then look again.", late, cannotTell), said(look(snapshot(), since = at - 4 * minute)),
        )
        assertEquals(
            listOf("Since 14:12, Datapavan has seen no data pass for this app. Open the app, try again, then look again.", "Datapavan began to watch less than a minute ago.", late, cannotTell),
            said(look(snapshot(), since = at - 10_000)),
        )
        assertEquals("with datagrams alone it is said too", "Datapavan saw this from 14:08 to 14:12.", said(look(snapshot(), tried(null, How.DATAGRAM), since = at - 4 * minute))[1])
    }

    // --- What Datapavan refused (decision 3) ---

    @Test
    fun whatDatapavanRefusedStandsAboveAndIsNotCounted() {
        val apart = "What Datapavan refused is not counted here."
        val account = look(snapshot(app(app, to("a.example", down = 1))), tried("t.example", How.BLOCKED), tried("l.example", How.LIMITED))
        assertEquals(listOf(Cause.INTERNET, Cause.TRACKERS), account.refused)
        assertEquals(listOf("This app tried 1 place, and data came back from there. $works", apart, tenMinutes, late, beside), said(account))
        val alone = look(snapshot(), tried(null, How.BLOCKED))
        assertEquals(listOf(Cause.TRACKERS), alone.refused)
        assertEquals(listOf("Apart from that, Datapavan has seen no data pass for this app since 14:03. Open the app, try again, then look again.", late, beside), said(alone))
        assertEquals("another app's are its own", emptyList<Cause>(), look(snapshot(), tried("t.example", How.BLOCKED, uid = other)).refused)
        assertEquals(emptyList<Cause>(), look(snapshot(), tried("t.example")).refused)
    }

    /** A lookup that the limit refused leaves no record, and a connection one in ten minutes: what the engine counted stands for both. */
    @Test
    fun aLimitThatRefusedIsSaidByItsCountToo() {
        val account = look(snapshot(), limits = true)
        assertEquals(listOf(Cause.INTERNET), account.refused)
        assertTrue(said(account).first().startsWith("Apart from that, "))
    }

    /** One that the app tried again after the user let it through is a try like any other; and so is not one refused after. */
    @Test
    fun aPlaceThatFailedAfterItWasLetThroughIsCounted() {
        fun first(refused: Long, failed: Long) = said(look(snapshot(), tried("a.example", How.LIMITED, ago = refused), tried("a.example", ago = failed))).first()
        assertEquals("This app tried 1 place. No data came back from there.", first(refused = 5, failed = 2))
        assertTrue(first(refused = 2, failed = 5).startsWith("Apart from that, "))
        assertTrue("in one minute nobody can say", first(refused = 2, failed = 2).startsWith("Apart from that, "))
    }

    /** A tracker that is refused at its first bytes has sent them, and its record comes a minute later. */
    @Test
    fun aPlaceThatBlockingRefusesIsNeverSilent() {
        val seen = snapshot(app(app, to("a.example", down = 1), to("t.example")))
        for (account in listOf(look(seen, blocks = { it == "t.example" }), look(seen, tried("t.example", How.BLOCKED)))) {
            assertEquals(listOf(Cause.TRACKERS), account.refused)
            assertEquals("This app tried 1 place, and data came back from there. $works", said(account).first())
        }
        assertEquals("one that never opened was not refused", emptyList<Cause>(), look(snapshot(), tried("t.example"), blocks = { true }).refused)
        assertEquals("nor one that answered", emptyList<Cause>(), look(snapshot(app(app, to("t.example", down = 1))), blocks = { true }).refused)
    }

    // --- The other apps (decision 5) ---

    private val othersBack = "In the same time, data came back for other apps that go the same way."
    private val othersNone = "In the same time, other apps that go the same way tried too, and no data came back for them."
    private fun others(vararg apps: Snapshot.App, way: AppWay = AppWay.Direct, tried: Array<Tried> = emptyArray()) = said(look(snapshot(*apps), *tried, way = way)).dropLast(1).last().takeIf { "other apps" in it }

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
        // Its own code under another number, Android's own parts, the tool, and what has no app, are no other apps.
        for (none in listOf(app(20_001, to("o.example", down = 1)), app(1_000, to("o.example", down = 1)), app(other, to("o.example", down = 1), isTool = true), app(null, to("o.example", down = 1)))) {
            assertEquals(null, others(none))
        }
        assertEquals("its own tries", null, others(tried = arrayOf(tried("o.example", uid = 20_001))))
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
        assertEquals(emptyList<String>(), phone(PhoneNow()))
        assertEquals(emptyList<String>(), phone(PhoneNow(portal = false, validated = true)))
        assertEquals(listOf("This phone is on no network now, so no app gets an answer. Turn on Wi-Fi or mobile data, then look again."), phone(PhoneNow(network = false, portal = true, validated = false, namesOut = 99)))
        assertEquals(
            listOf("Android found no internet on this network. That is Android's word: it asks one server, and a network can stop just that. Try another network if you can."),
            phone(PhoneNow(portal = false, validated = false)),
        )
        assertEquals(
            listOf("Android says that this network wants you to sign in first. Until you do, apps may get no answer. You can sign in from Android's own message, or from the phone's Wi-Fi settings."),
            phone(PhoneNow(portal = true, validated = false)),
        )
        val held = phone(PhoneNow(ownHeld = true, validated = false))
        assertTrue(held.first(), held.size == 2 && held.first().startsWith("This phone needs a restart Android cut Datapavan off from the network"))
    }

    @Test
    fun namesWithoutAnAnswerAreSaidOfTheAppsThatAreWithoutThem() {
        val names = "Since 14:09, names have had no answer, for every app that goes directly. Without them, apps cannot find their servers. You allow only your own way for names. You can change that below."
        assertEquals(listOf(names), phone(PhoneNow(namesOut = 180)))
        assertEquals("a moment without one is no news", listOf(0, 1), listOf(9L, 10L).map { phone(PhoneNow(namesOut = it)).size })
        assertEquals("the tool and a configuration look names up themselves", listOf(0, 0), listOf(AppWay.Tool, home).map { phone(PhoneNow(namesOut = 180), it).size })
        for (way in listOf(AppWay.Direct, AppWay.Tool, home)) {
            assertEquals(listOf(names.replace("every app that goes directly", "every app")), phone(PhoneNow(namesOut = 180, provider = true), way))
        }
    }

    @Test
    fun aConfigurationThatDoesNotAnswerOrCannotBeUsedIsSaidOfItsApps() {
        for (kind in Kind.entries) {
            val said = phone(PhoneNow(tunnel = kind), home)
            if (kind in listOf(Kind.OFF, Kind.CONNECTED, Kind.IDLE)) assertEquals("$kind", emptyList<String>(), said) else assertTrue("$kind $said", said.single().startsWith("This app goes through the WireGuard configuration home: "))
            assertEquals(emptyList<String>(), phone(PhoneNow(tunnel = kind)))
        }
        assertEquals("This app goes through the WireGuard configuration home: The server does not answer. Its apps wait, and nothing of theirs goes out directly.", phone(PhoneNow(tunnel = Kind.NOT_ANSWERING), home).single())
    }

    // --- What is never said (decision 8) ---

    @Test
    fun noSentenceNamesACulpritOrAPlace() {
        val words = Regex("<(string|plurals) name=\"(saw_[a-z_]+|not_working_(no_setting|other_network|through_tool|leave_out))\">(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(texts).map { it.groupValues[2] to it.groupValues[4] }.toMap()
        assertTrue("${words.size}", words.size >= 36)
        for ((name, text) in words) {
            assertFalse("$name: $text", Regex("(?i)block|filter|censor|other side|per cent|percent|%%|%1\\\$s%|Keep nothing|attack|spy").containsMatchIn(text))
            if (!name.startsWith("saw_refused") && "beside" !in name) assertFalse("$name: $text", Regex("(?i)refuse").containsMatchIn(text))
        }
    }

    @Test
    fun everySentenceHasWordsOfItsOwn() {
        val all = listOf(
            Said.Unasked, Said.From(2, 1), Said.NoneOf(1), Said.EachOf(1), Said.Back, Said.NoneBack, Said.NotKept, Said.Nothing(at, true), Said.Nothing(at, false), Said.Datagrams(true), Said.Datagrams(false),
            Said.RefusedApart, Said.TenMinutes(at), Said.Between(at, at), Said.Short, Said.Late, Said.LateTunnel, Said.Together, Said.OthersBack, Said.OthersNone, Said.CannotTell(true), Said.CannotTell(false),
        ).map(::saidWords)
        assertEquals(all.size, all.map { it.first().id }.toSet().size)
        assertEquals(listOf("saw_refused_internet", "saw_refused_trackers"), listOf(Cause.INTERNET, Cause.TRACKERS).map { name(refusedWords(it), R.string::class.java) })
    }

    // --- What helps (decision 7) ---

    /** The condition on turning the VPN off: it would show the network what was hidden from it, of every app at once. */
    @Test
    fun theVpnIsTurnedOffOnlyWhereThatUncoversNobody() {
        assertFalse(offUncovers(chained = false, tunnelled = false, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = true, tunnelled = false, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = true, limited = false, onlyOdoh = false))
        assertTrue("configurations that cannot be read now", offUncovers(chained = false, tunnelled = null, limited = false, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = false, limited = true, onlyOdoh = false))
        assertTrue(offUncovers(chained = false, tunnelled = false, limited = false, onlyOdoh = true))
        assertTrue("nothing was read", HelpFacts().uncovers)
    }

    private fun help(found: List<Cause> = emptyList(), way: AppWay = AppWay.Direct, limited: Boolean = false, facts: HelpFacts = HelpFacts(lockdown = false, uncovers = false)) = helps(found, way, limited, facts)

    @Test
    fun whatHelpsIsOnlyWhatFits() {
        val covers = HelpFacts(tool = true, lockdown = false, uncovers = true)
        assertEquals(listOf(Help.NETWORK, Help.VPN_OFF), help())
        assertEquals(listOf(Help.NETWORK, Help.TOOL, Help.LEAVE_OUT), help(facts = covers))
        assertEquals("a setting is changed first", listOf(Help.NETWORK, Help.TOOL), help(listOf(Cause.TRACKERS), facts = covers))
        assertEquals(listOf(Help.NETWORK), help(listOf(Cause.WAY), AppWay.Tool, facts = covers))
        assertEquals("only an app that goes directly", listOf(Help.NETWORK), help(way = AppWay.Tool, facts = covers))
        assertEquals("Datapavan lets nothing of it out", emptyList<Help>(), help(listOf(Cause.INTERNET), limited = true, facts = covers))
        assertEquals("without a network nothing tells anything", emptyList<Help>(), help(facts = covers.copy(network = false)) + help(facts = HelpFacts(network = false, lockdown = false, uncovers = false)))
        assertEquals("the tool itself", listOf(Help.NETWORK), help(facts = covers.copy(isTool = true)))
        assertEquals("a limited app in its hour cannot be left out", listOf(Help.NETWORK, Help.TOOL), help(limited = true, facts = covers))
    }

    /** Under "Block connections without VPN" an app outside has no internet at all, and no app has any with the VPN off. */
    @Test
    fun whereAndroidBlocksWhatHasNoVpnNeitherIsAdvised() {
        val covers = HelpFacts(lockdown = true, uncovers = true)
        assertEquals(listOf(Help.NETWORK), help(facts = covers))
        assertEquals("nor where Android did not say", listOf(Help.NETWORK), help(facts = covers.copy(lockdown = null)))
        assertEquals(listOf(Help.NETWORK), help(facts = covers.copy(uncovers = false)))
        assertEquals("as before, where Android did not say", listOf(Help.NETWORK, Help.VPN_OFF), help(facts = covers.copy(lockdown = null, uncovers = false)))
    }

    @Test
    fun theWordsOfWhatHelpsAreTheirOwn() {
        assertEquals(
            listOf("not_working_other_network", "not_working_through_tool", "not_working_leave_out", null), Help.entries.map { help -> helpWords(help)?.let { name(it, R.string::class.java) } },
        )
        assertTrue("turning the VPN off is the old sentence's", "turn Datapavan's VPN off for a moment" in english(Words(R.string.not_working_nothing)))
        assertFalse("VPN off" in english(Words(R.string.not_working_no_setting)))
        assertTrue("\"${english(Words(R.string.left_out_title))}\"" in english(Words(R.string.not_working_leave_out)))
    }
}
