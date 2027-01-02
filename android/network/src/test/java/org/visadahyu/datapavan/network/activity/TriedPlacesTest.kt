package org.visadahyu.datapavan.network.activity

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.TriedPlaces.How
import org.visadahyu.datapavan.network.activity.TriedPlaces.Tried
import org.visadahyu.datapavan.network.log.LogRecord

/** What is held of the tries that no byte passed of (ADR 0073, decision 10): which, by what, for how long, how many, and what takes it away. */
class TriedPlacesTest {
    /** 2027-01-02, 14:00:20 UTC. */
    private val t = 1_798_898_420_000L
    private val minute = TriedPlaces.MINUTE_MS
    private var wall = t
    private var up = 5_000_000L
    private val waiting = ArrayList<Pair<Long, () -> Unit>>()
    private val places = TriedPlaces({ wall }, { up }) { ms, task -> waiting += up + ms to task }

    /** Time passes, and what waits for it is run. */
    private fun pass(ms: Long) {
        wall += ms
        up += ms
        val due = waiting.filter { it.first <= up }
        waiting -= due.toSet()
        due.forEach { it.second() }
    }

    private fun record(
        name: String = "a.example", outcome: Int = 2, uid: Int? = 10_001, start: Long = wall, protocol: Int = 6, namedBy: Int = 0, address: String = "192.0.2.1", down: Long = 0,
        via: Int = LogRecord.VIA_DIRECT, tunnel: Long = 0, dnsName: String = "",
    ) = LogRecord.Segment(
        flow = 1, uid = uid, start = start, end = start, up = 0, down = down, wireUp = 60, wireDown = 0, protocol = protocol, outcome = outcome, namedBy = namedBy, ech = 0, dns = 0,
        continues = false, cameIn = false, address = InetAddress.getByName(address), port = 443, asn = 0, network = 0, name = name, resolver = "", dnsName = dnsName, via = via, tunnel = tunnel,
    )

    private fun take(vararg records: LogRecord) = places.take(records.toList())
    private fun held() = places.held()!!
    private fun names() = held().tried.map { it.place }

    /** How many are there, whether anybody may ask for them or not. */
    private fun inMemory() = (TriedPlaces::class.java.getDeclaredField("tried").apply { isAccessible = true }.get(places) as Map<*, *>).size

    @Test
    fun aTryIsHeldWithItsAppItsPlaceItsWayAndItsMinute() {
        places.begin()
        take(
            record(), record("b.example", outcome = 1), record("c.example", outcome = 3, via = LogRecord.VIA_TUNNEL, tunnel = 4), record("d.example", protocol = 17),
            record("e.example", outcome = LogRecord.OUTCOME_CUT), record("f.example", outcome = LogRecord.OUTCOME_BLOCKED, protocol = 17),
        )
        val of = t / minute
        assertEquals(
            listOf(
                Tried(10_001, "a.example", How.UNANSWERED, 0, 0, of), Tried(10_001, "b.example", How.UNANSWERED, 0, 0, of), Tried(10_001, "c.example", How.UNANSWERED, 2, 4, of),
                Tried(10_001, "d.example", How.DATAGRAM, 0, 0, of), Tried(10_001, "e.example", How.LIMITED, 0, 0, of), Tried(10_001, "f.example", How.BLOCKED, 0, 0, of),
            ),
            held().tried,
        )
        assertEquals(t to emptySet<Int>(), held().since to held().more)
    }

    /** One that opened is in "Now" if anything passed, and else may be the idle end of an older one; lookups are no place; and what has no app is nobody's. */
    @Test
    fun whatOpenedAndWhatHasNoAppIsNotHeld() {
        places.begin()
        take(record(outcome = 0), record(outcome = 3, down = 1), record(uid = null), LogRecord.Lookups(10_001, wall, wall, 3, 90, 90))
        assertEquals(emptyList<Tried>(), held().tried)
    }

    /** By its name, however it was learned; by its address where it has none, and an organisation's name is none; and nothing of one that is not kept. */
    @Test
    fun aPlaceIsItsNameElseItsAddress() {
        fun place(name: String, by: Int, dns: String = "", address: String = "192.0.2.1") = TriedPlaces.placeOf(name, by, dns, InetAddress.getByName(address))
        assertEquals(List(4) { "a.example" }, listOf(place("a.example", 0), place("a.example", 1), place("a.example", 2, "b.example"), place("A.Example.", 5)))
        assertEquals("192.0.2.1" to "192.0.2.1", place("", 4) to place("Example Ltd", 3))
        assertEquals("a.example", place("Example Ltd", 3, "a.example"))
        assertEquals(listOf(null, null), listOf(place("", 4, address = "0.0.0.0"), place("", 4, address = "::")))
        places.begin()
        take(record("", namedBy = 4, address = "0.0.0.0", via = LogRecord.VIA_TOOL))
        assertEquals(Tried(10_001, null, How.UNANSWERED, 1, 0, t / minute), held().tried.single())
    }

    /** One in the user's own network is told from the others, by its address, named or not. */
    @Test
    fun aPlaceOfTheUsersOwnNetworkIsMarkedSo() {
        places.begin()
        take(record("printer.example", address = "192.168.1.9"), record("", namedBy = 4, address = "fe80::1"), record("a.example"))
        assertEquals(listOf("printer.example" to true, "fe80:0:0:0:0:0:0:1" to true, "a.example" to false), held().tried.map { it.place to it.local })
    }

    /** Ten minutes, as "Now" counts them: this minute and the nine before it. It goes by itself, though nobody looks and nothing comes. */
    @Test
    fun itGoesAfterTenMinutesWhetherAnybodyLooksOrNot() {
        places.begin()
        take(record())
        pass(5 * minute)
        take(record("b.example"))
        pass(5 * minute - 21_000)
        assertEquals(listOf("a.example", "b.example"), names())
        pass(1_000)
        assertEquals("its tenth minute is over", listOf("b.example"), names())
        pass(5 * minute)
        assertEquals("nobody looked", 0, inMemory())
        pass(5 * minute)
        assertEquals("nothing waits for nothing", 0, waiting.size)
    }

    /** The same place tried again is one, by its last try; a record that comes after a later one does not take it back. */
    @Test
    fun aPlaceTriedAgainIsOne() {
        places.begin()
        pass(3 * minute)
        take(record(start = wall), record(start = wall - 2 * minute))
        assertEquals(wall / minute, held().tried.single().minute)
        pass(minute)
        take(record())
        assertEquals("and by a later one", wall / minute, held().tried.single().minute)
    }

    /** A server that said nothing is known up to two minutes later: what comes after a clear and is of before it, is dropped. */
    @Test
    fun aRecordOfBeforeTheClearIsDropped() {
        places.begin()
        take(record())
        pass(minute)
        places.forget()
        assertEquals(wall to emptyList<Tried>(), held().since to held().tried)
        val cleared = wall
        pass(30_000)
        take(record("before.example", start = cleared - 1), record("after.example", start = cleared))
        assertEquals(listOf("after.example"), names())
        assertEquals("it is watched since the clear", cleared, held().since)
    }

    @Test
    fun itGoesWithTheTunnelAndNothingIsTakenWithoutOne() {
        take(record())
        assertNull(places.held())
        places.forget()
        assertNull("a clear begins nothing", places.held())
        places.begin()
        take(record())
        places.returned(listOf(10_001))
        places.end()
        assertNull(places.held())
        assertEquals("not at the next start, but now", 0, inMemory())
        // The engine's last batch, late.
        take(record())
        pass(minute)
        places.begin()
        assertEquals(TriedPlaces.Held(wall, emptyMap(), emptyList(), emptySet()), held())
    }

    /**
     * Set back or ahead: its minutes were the old clock's, and so the tries go, and it is said for as long as they would have counted. It was watched all the while. Less than
     * a second is no setting.
     */
    @Test
    fun aClockThatWasSetTakesTheTriesAndNotTheTime() {
        for (step in listOf(-3_600_000L, -1_000L, 1_000L, 3_600_000L)) {
            places.begin()
            take(record(), *Array(TriedPlaces.PER_APP) { record("p$it.example", uid = 10_002) }, record("one-more.example", uid = 10_002))
            pass(minute)
            wall += step
            val old = record("old.example", start = wall - step + 1)
            if (step < 0) take(old) else places.look()
            assertEquals("$step", TriedPlaces.Held(wall - minute, emptyMap(), emptyList(), emptySet(), lost = true), held())
            take(record("before.example", start = wall - 1))
            assertEquals("a record of before it has the old clock's time", emptyList<String>(), names())
            pass(1)
            take(record("new.example"))
            assertEquals(listOf("new.example"), names())
            pass(10 * minute - 2)
            assertTrue(held().lost)
            pass(1)
            assertEquals("no try of before it would count now", false, held().lost)
        }
        places.begin()
        take(record())
        pass(minute)
        wall += 900
        assertEquals(listOf("a.example") to false, names() to held().lost)
        pass(minute)
        wall += 5_000
        places.look()
        places.forget()
        assertEquals("a clear begins anew", false, held().lost)
    }

    /** At most so many of one app, and so many in all: the oldest gives way, and it is said of whose there were more, for as long as that is in the window. */
    @Test
    fun pastABoundTheOldestGivesWayAndThatIsSaid() {
        places.begin()
        take(record("first.example", uid = 10_002))
        take(*Array(TriedPlaces.PER_APP) { record("p$it.example") })
        assertEquals(emptySet<Int>(), held().more)
        take(record("p0.example"))
        assertEquals("tried again, it takes no room", emptySet<Int>(), held().more)
        take(record("one-more.example"))
        assertEquals("the app's own alone, and not one that was tried again", setOf(10_001) to TriedPlaces.PER_APP + 1, held().more to held().tried.size)
        assertTrue("p1.example" !in names() && "p0.example" in names() && "first.example" in names())
        for (app in 0 until TriedPlaces.ALL / TriedPlaces.PER_APP) take(*Array(TriedPlaces.PER_APP) { record("q$it.example", uid = 10_100 + app) })
        assertEquals(TriedPlaces.ALL, held().tried.size)
        assertTrue("the oldest of all gave way", "first.example" !in names() && 10_002 in held().more)
        pass(10 * minute)
        assertEquals(emptySet<Int>(), held().more)
    }

    /** An app that the user took back into the VPN is watched since then. */
    @Test
    fun anAppThatCameBackIsWatchedSinceThen() {
        places.begin()
        pass(3 * minute)
        places.returned(listOf(10_001))
        val back = wall
        pass(2 * minute)
        assertEquals(t to mapOf(10_001 to back), held().since to held().back)
        pass(8 * minute)
        assertEquals("past the window it says nothing", emptyMap<Int, Long>(), held().back)
    }
}
