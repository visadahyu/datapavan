package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.DayCount
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.DayRecord.State
import org.visadahyu.datapavan.network.log.LogRecord

/** What an app's day adds up to, by which its days are compared (ADR 0061, decision 4, with the build's audit of 2026-12-27). */
class DayCounterTest {
    private val dns = 0
    private val tls = 1
    private val unknown = 4
    private val app = MadeUpList.APP

    /** The places of an app's numbers. */
    private val total = 0
    private val analytics = 1
    private val advertising = 2
    private val leftOpen = 7
    private val sameCompany = 8
    private val offList = 9

    private fun counted(vararg parts: List<LogRecord>, group: String? = null, installedAt: Long? = null): Map<Int?, DayRecord.App> =
        DayCounter(MadeUpList.trackers, { uid -> group.takeIf { uid == app } }, { installedAt }).also { counter -> parts.forEach(counter::take) }.apps()

    private fun Map<Int?, DayRecord.App>.numbers(state: State, uid: Int? = app) =
        getValue(uid).let { of -> (0 until DayRecord.NUMBERS).associateWith { of.at(state, it) }.filterValues { it != 0L } }

    /** Each state has its own ten numbers; the total has every byte once, and a tracker of two kinds counts under each. */
    @Test
    fun aDayIsTenNumbersForEachState() {
        val day = counted(
            listOf(
                MadeUpList.segment("a.counts.example", tls, 100), MadeUpList.segment("a.two.example", tls, 20), MadeUpList.segment("own.app.example", tls, 3),
                MadeUpList.segment("", unknown, 4), MadeUpList.segment("a.nokind.example", tls, 5), MadeUpList.segment("a.adverts.example", tls, 6, AppState.NOTIFICATION),
                MadeUpList.segment("a.adverts.example", tls, 7, AppState.IN_USE), MadeUpList.segment("a.adverts.example", tls, 8, AppState.NO_ACCESS),
                MadeUpList.segment("a.adverts.example", tls, 9, AppState.LATE), MadeUpList.segment("a.counts.example", tls, 50, uid = 10_124),
                LogRecord.Lookups(app, 0, 1, 9, 900, 900, AppState.BACKGROUND),
            ),
        )
        assertEquals(mapOf(total to 132L, analytics to 120L, 3 to 20L, leftOpen to 5L, offList to 7L), day.numbers(State.BACKGROUND))
        assertEquals(mapOf(total to 6L, advertising to 6L), day.numbers(State.NOTIFICATION))
        assertEquals(mapOf(total to 7L, advertising to 7L), day.numbers(State.IN_USE))
        assertEquals("no state, whatever the reason", mapOf(total to 17L, advertising to 17L), day.numbers(State.NONE))
        assertEquals(mapOf(total to 50L, analytics to 50L), day.numbers(State.BACKGROUND, 10_124))
        assertEquals(setOf<Int?>(app, 10_124), day.keys)
    }

    /**
     * The two sequences of the audit's C1. By every name on the row each makes the app one that sent 2 MB to analytics trackers; by
     * what is sure of it, both days are the same as any other of the app's: not on the list, or no name.
     */
    @Test
    fun anotherAppsLookupMakesNoAppASenderToTrackers() {
        val byChance = MadeUpList.segment("own.app.example", tls, 2_000_000, dnsName = "a.counts.example")
        val onPurpose = MadeUpList.segment("a.counts.example.evil.example", dns, 2_000_000)
        for (segment in listOf(byChance, onPurpose)) {
            val old = listOf(segment.name, segment.dnsName).filter { it.isNotEmpty() }.map { "$it\t443" }
            assertTrue("the old rule", MadeUpList.trackers.matching(old).values.flatten().any { it.name == "Counts" })
        }
        assertEquals(mapOf(total to 2_000_000L, offList to 2_000_000L), counted(listOf(byChance)).numbers(State.BACKGROUND))
        assertEquals("nor to other places, which it may not be", mapOf(total to 2_000_000L), counted(listOf(onPurpose)).numbers(State.BACKGROUND))
    }

    private fun Map<Int?, DayRecord.App>.maybe() = getValue(app).maybe.withIndex().filter { it.value != 0L }.associate { it.index to it.value }

    /**
     * A tracker that only a DNS answer names may have been reached, or a place off the list: the bytes are in the total alone, and beside it
     * by what they may have gone to (the build's review, major 1). In the two states by which a day is judged; in the others they are in the
     * total alone.
     */
    @Test
    fun whatOnlyADnsAnswerNamedATrackerIsKeptByItself() {
        fun day(state: Int, group: String? = null) = counted(listOf(MadeUpList.segment("a.counts.example", dns, 100, state)), group = group)
        for ((state, told) in mapOf(AppState.BACKGROUND to State.BACKGROUND, AppState.LATE to State.NONE)) {
            assertEquals(mapOf(total to 100L), day(state).numbers(told))
            assertEquals(mapOf(analytics to 100L, offList to 100L), day(state).maybe())
        }
        assertEquals(mapOf(sameCompany to 100L, offList to 100L), day(AppState.BACKGROUND, group = "counting").maybe())
        for ((state, told) in mapOf(AppState.NOTIFICATION to State.NOTIFICATION, AppState.IN_USE to State.IN_USE)) {
            assertEquals(mapOf(total to 100L) to emptyMap<Int, Long>(), day(state).let { it.numbers(told) to it.maybe() })
        }
        val both = MadeUpList.segment("a.counts.example", dns, 100, address = "198.51.100.7")
        assertEquals("its address is on the list", mapOf(total to 100L, 5 to 100L) to mapOf(analytics to 100L), counted(listOf(both)).let { it.numbers(State.BACKGROUND) to it.maybe() })
        assertEquals("a name that is none of a tracker's", mapOf(total to 100L, offList to 100L) to emptyMap<Int, Long>(), counted(listOf(MadeUpList.segment("own.app.example", dns, 100))).let { it.numbers(State.BACKGROUND) to it.maybe() })
    }

    /** In a tunnel no hello is read, so what has no name there may have gone anywhere; outside one it has none because the connection gave none. */
    @Test
    fun whatHasNoNameInATunnelMayHaveGoneAnywhere() {
        fun day(via: Int, address: String = "192.0.2.1", state: Int = AppState.BACKGROUND) = counted(listOf(MadeUpList.segment("", unknown, 100, state, via = via, tunnel = 5, address = address)))
        assertEquals(mapOf(total to 100L) to (1..9).associateWith { 100L }, day(LogRecord.VIA_TUNNEL).let { it.numbers(State.BACKGROUND) to it.maybe() })
        assertEquals(mapOf(total to 100L) to emptyMap<Int, Long>(), day(LogRecord.VIA_TUNNEL, state = AppState.IN_USE).let { it.numbers(State.IN_USE) to it.maybe() })
        assertEquals("its address is on the list", mapOf(total to 100L, 5 to 100L) to emptyMap<Int, Long>(), day(LogRecord.VIA_TUNNEL, "198.51.100.7").let { it.numbers(State.BACKGROUND) to it.maybe() })
        val named = counted(listOf(MadeUpList.segment("own.app.example", dns, 100, via = LogRecord.VIA_TUNNEL, tunnel = 5)))
        assertEquals("a name that is none of a tracker's", mapOf(total to 100L, offList to 100L) to emptyMap<Int, Long>(), named.let { it.numbers(State.BACKGROUND) to it.maybe() })
        assertEquals(mapOf(total to 100L, offList to 100L) to emptyMap<Int, Long>(), day(LogRecord.VIA_DIRECT).let { it.numbers(State.BACKGROUND) to it.maybe() })
    }

    /** The app's own company is one number, and only for a tracker of it; the group is that of the app that sent. */
    @Test
    fun trackersOfTheAppsOwnCompanyAreOneNumber() {
        val records = listOf(MadeUpList.segment("a.counts.example", tls, 10), MadeUpList.segment("a.counts.example", tls, 10, uid = 10_124), MadeUpList.segment("a.counts.example", tls, 10, uid = 20_123))
        val day = counted(records, group = "counting")
        assertEquals(mapOf(total to 10L, sameCompany to 10L), day.numbers(State.BACKGROUND))
        assertEquals(mapOf(total to 10L, analytics to 10L), day.numbers(State.BACKGROUND, 10_124))
        assertEquals("an SDK Runtime's number is of the app whose code it runs", mapOf(total to 10L, sameCompany to 10L), day.numbers(State.NONE, 20_123))
    }

    /**
     * What the user's switch left out is in the total, in no kind, and counted by itself; a flow through a proxy of the app's own is
     * not, whose kinds are those of the trackers the engine kept, or not on the list (the audit's M8).
     */
    @Test
    fun whatWasLeftOutHasNoKindAndAProxyOfTheAppsOwnHasOne() {
        val proxy = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, leftOut = true, trackers = listOf(1), sureTrackers = listOf(1))
        val day = counted(
            listOf(
                MadeUpList.leftOut(1), MadeUpList.leftOut(2, LogRecord.VIA_TUNNEL, 5), MadeUpList.leftOut(4, LogRecord.VIA_DIRECT),
                MadeUpList.leftOut(100, LogRecord.VIA_DIRECT, proxy = proxy), MadeUpList.leftOut(200, LogRecord.VIA_DIRECT, proxy = proxy.copy(trackers = emptyList(), sureTrackers = emptyList())),
                MadeUpList.leftOut(400, LogRecord.VIA_DIRECT, proxy = proxy.copy(trackers = listOf(1, 2), sureTrackers = listOf(1, 2))),
            ),
        )
        assertEquals(mapOf(total to 707L, analytics to 100L, leftOpen to 400L, offList to 200L), day.numbers(State.BACKGROUND))
        assertEquals(7L, day.getValue(app).leftOut)
    }

    /**
     * C1 where the destination is left out: another app looks up a tracker's name and gets the address of this app's own proxy, or of
     * what it asks it for, and the engine keeps that tracker's id too. By all the ids the day is one of 2 MB to analytics trackers;
     * by those the app itself gave, it is not.
     */
    @Test
    fun aTrackerThatTheAppDidNotGiveMakesNoAppASenderToTrackers() {
        val kept = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, leftOut = true, trackers = listOf(1))
        assertEquals("the old ids", setOf(Kinds.Kind.ANALYTICS), Kinds.ofKept(kept.trackers, null, MadeUpList.trackers))
        val day = counted(listOf(MadeUpList.leftOut(2_000_000, LogRecord.VIA_DIRECT, proxy = kept)))
        assertEquals(mapOf(total to 2_000_000L, offList to 2_000_000L), day.numbers(State.BACKGROUND))
        val both = kept.copy(trackers = listOf(1, 2), sureTrackers = listOf(2))
        assertEquals(mapOf(total to 9L, advertising to 9L), counted(listOf(MadeUpList.leftOut(9, LogRecord.VIA_DIRECT, proxy = both))).numbers(State.BACKGROUND))
        assertEquals("it holds no kind out of the comparison", 0L, day.getValue(app).leftOut)
    }

    /** A sign-in makes no app a sender to analytics trackers, as the list would have it: what it sent counts with the trackers whose kind is left open, as what goes to Google does. */
    @Test
    fun aSignInMakesNoAppASenderToAnalytics() {
        fun day(name: String, state: Int = AppState.BACKGROUND) = counted(listOf(MadeUpList.segment(name, tls, 100, state)))
        for (name in listOf("login.microsoftonline.com", "accounts.google.com")) {
            assertEquals(name, mapOf(total to 100L, leftOpen to 100L) to emptyMap<Int, Long>(), day(name).let { it.numbers(State.BACKGROUND) to it.maybe() })
            assertEquals("$name, with its notification", mapOf(total to 100L, leftOpen to 100L), day(name, AppState.NOTIFICATION).numbers(State.NOTIFICATION))
        }
        assertEquals("an advertising address", mapOf(total to 100L, advertising to 100L), day("ads.google.com").numbers(State.BACKGROUND))
    }

    /**
     * A record from before the engine told them apart (version 9) counts as not on the list too, and beside it every kind that it leaves
     * open: of one tracker its own; of several each one's, and none that all of them state; of as many as a record holds, any.
     */
    @Test
    fun whatARecordOfBeforeLeavesOpenIsKeptByItself() {
        fun day(vararg trackers: Int, state: Int = AppState.BACKGROUND, group: String? = null, sure: List<Int>? = null) = counted(
            listOf(MadeUpList.leftOut(100, LogRecord.VIA_DIRECT, state = state, proxy = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, leftOut = true, trackers = trackers.toList(), sureTrackers = sure))),
            group = group,
        )
        assertEquals(mapOf(total to 100L, offList to 100L), day(1).numbers(State.BACKGROUND))
        assertEquals(mapOf(analytics to 100L), day(1).maybe())
        assertEquals("of the app's own company", mapOf(sameCompany to 100L), day(1, group = "counting").maybe())
        assertEquals("each of several, or a kind that they do not share", mapOf(analytics to 100L, advertising to 100L, leftOpen to 100L), day(1, 2).maybe())
        assertEquals("others were left out of it", (1..8).associateWith { 100L }, day(1, 2, 3, 4, 5, 6, 7, 8).maybe())
        assertEquals("no state is told", mapOf(analytics to 100L), day(1, state = AppState.LATE).maybe())
        for (state in listOf(AppState.NOTIFICATION, AppState.IN_USE)) assertEquals("$state", emptyMap<Int, Long>(), day(1, state = state).maybe())
        assertEquals("a record that says it", emptyMap<Int, Long>(), day(1, 2, sure = listOf(2)).maybe())
        assertEquals(emptyMap<Int, Long>(), day().maybe())
        assertEquals("it holds no kind out of the comparison", 0L, day(1).getValue(app).leftOut)
    }

    /** What tracker blocking refused is told by its SDK, an app that sent nothing for it included; what it did send counts (the audit's M1 and m1). */
    @Test
    fun whatWasBlockedIsToldByItsSdk() {
        fun blocked(sdk: String, up: Long = 0, uid: Int = app) =
            MadeUpList.segment("a.counts.example", tls, up, uid = uid, outcome = LogRecord.OUTCOME_BLOCKED, blockedSdk = sdk)
        val day = counted(listOf(blocked("org.example:counts"), blocked("org.example:counts", up = 30), blocked("org.example:ads"), blocked("org.example:ads", uid = 10_124)))
        assertEquals(setOf("org.example:counts", "org.example:ads"), day.getValue(app).blocked)
        assertEquals(mapOf(total to 30L, analytics to 30L), day.numbers(State.BACKGROUND))
        assertEquals(setOf("org.example:ads") to emptyMap<Int, Long>(), day.getValue(10_124).blocked to day.numbers(State.BACKGROUND, 10_124))
    }

    /** Records older than the app's installation are another app's, which held the number; one that starts with it is the app's (the audit's m7). */
    @Test
    fun recordsOlderThanTheAppAreAnothers() {
        val records = listOf(MadeUpList.segment("a.counts.example", tls, 10, start = 999), MadeUpList.segment("own.app.example", tls, 5, start = 1_000))
        assertEquals(mapOf(total to 5L, offList to 5L), counted(records, installedAt = 1_000).numbers(State.BACKGROUND))
        assertEquals(15L, counted(records, installedAt = null).numbers(State.BACKGROUND)[total])
        assertEquals("flows with no app's name have no installation", 10L, counted(listOf(MadeUpList.segment("a.counts.example", tls, 10, uid = null, start = 999)), installedAt = 1_000).numbers(State.NONE, null)[total])
    }

    /** Flows with no app's name, and an SDK Runtime's number, are never said to be in the background (the audit's m6). */
    @Test
    fun whatHasNoStateOfItsOwnIsNeverInTheBackground() {
        for (uid in listOf(null, 20_123)) for (state in listOf(AppState.BACKGROUND, AppState.IN_USE, AppState.NOTIFICATION, AppState.NO_APP)) {
            val day = counted(listOf(MadeUpList.segment("a.counts.example", tls, 10, state, uid)))
            assertEquals(mapOf(total to 10L, analytics to 10L), day.numbers(State.NONE, uid))
            for (other in State.entries - State.NONE) assertEquals(emptyMap<Int, Long>(), day.numbers(other, uid))
        }
    }

    /**
     * The day is read a part at a time and adds up to the same; each host is asked about once while the parts are near, any number of
     * hosts in a day are answered for, and what is known of an app is asked once, an answer of nothing too.
     */
    @Test
    fun aDayInPartsAddsUpToTheSame() {
        val records = List(9_000) { MadeUpList.segment(if (it % 3 == 0) "h$it.counts.example" else "h${it % 100}.app.example", tls, 1) }
        var (asked, uids) = 0 to 0
        val counting = Kinds.Trackers({ hosts -> MadeUpList.trackers.matching(hosts).also { asked += hosts.size } }, MadeUpList.trackers.byId, MadeUpList.trackers.kindsOf, MadeUpList.trackers.groupOf, "")
        for (size in listOf(9_000, 2_000, 7)) {
            asked = 0
            uids = 0
            val counter = DayCounter(counting, { null.also { uids++ } }, { null.also { uids++ } })
            records.chunked(size).forEach(counter::take)
            assertEquals("$size", mapOf(total to 9_000L, analytics to 3_000L, offList to 6_000L), counter.apps().numbers(State.BACKGROUND))
            assertTrue("$asked hosts asked in parts of $size", asked in 3_000..3_600)
            assertEquals(2, uids)
        }
    }

    /** A day of any number of hosts leaves few of them in memory: one that comes again after thousands of others is asked about again. */
    @Test
    fun fewHostsAreKeptWhileADayIsCounted() {
        var asked = 0
        val counting = MadeUpList.trackers.let { list -> Kinds.Trackers({ hosts -> list.matching(hosts).also { asked += hosts.size } }, list.byId, list.kindsOf, list.groupOf, "") }
        val counter = DayCounter(counting, { null }, { null })
        val records = List(5_000) { MadeUpList.segment("h$it.counts.example", tls, 1) }
        (records + records.first()).chunked(1_000).forEach(counter::take)
        assertEquals(5_001, asked)
        assertEquals(mapOf(total to 5_001L, analytics to 5_001L), counter.apps().numbers(State.BACKGROUND))
    }

    /** What the counter gives is what a day's row holds. */
    @Test
    fun theSumsAreWrittenAndReadBack() {
        val apps = counted(listOf(MadeUpList.segment("a.counts.example", tls, 10), MadeUpList.segment("a.counts.example", tls, 0, outcome = LogRecord.OUTCOME_BLOCKED, blockedSdk = "a:b"), MadeUpList.leftOut(3, uid = null)))
        val sums = DayRecord.Sums(MadeUpList.trackers.lists, 6, emptySet(), apps)
        assertEquals(sums, DayRecord.parse(sums.bytes()))
    }

    /** A count that goes on from another adds up as one that read all; what the first gave stays as it was given. */
    @Test
    fun aCountGoesOnFromAnother() {
        fun counter() = DayCounter(MadeUpList.trackers, { null }, { 0L })
        val early = listOf(MadeUpList.segment("a.counts.example", tls, 100), MadeUpList.segment("a.two.example", tls, 20, uid = 10_124))
        val late = listOf(MadeUpList.segment("a.counts.example", tls, 7), MadeUpList.segment("a.adverts.example", tls, 1, uid = 10_125))
        val first = counter().also { it.take(early) }
        val given = first.apps()
        val next = counter()
        assertTrue(next.goOn(first.counted()))
        next.take(late)
        assertEquals(counter().also { it.take(early + late) }.apps(), next.apps())
        assertEquals(counter().also { it.take(early) }.apps(), given)
        assertEquals("with nothing new", next.apps(), counter().also { assertTrue(it.goOn(next.counted())) }.apps())
    }

    /** An app installed since, one that went, or one of another company now: what was counted by the one before does not hold, and all is counted anew. */
    @Test
    fun aCountDoesNotGoOnUnderAnotherAppOfTheSameUid() {
        val counted = DayCounter(MadeUpList.trackers, { "a" }, { 0L }).also { it.take(listOf(MadeUpList.segment("a.counts.example", tls, 100))) }.counted()
        assertTrue(DayCounter(MadeUpList.trackers, { "a" }, { 0L }).goOn(counted))
        assertFalse("installed since", DayCounter(MadeUpList.trackers, { "a" }, { 5L }).goOn(counted))
        assertFalse("gone", DayCounter(MadeUpList.trackers, { "a" }, { null }).goOn(counted))
        assertFalse("another company", DayCounter(MadeUpList.trackers, { "b" }, { 0L }).goOn(counted))
        assertFalse("another kind of count", DayCounter(MadeUpList.trackers, { "a" }, { 0L }).goOn(object : DayCount.Counted {}))
    }
}
