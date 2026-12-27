package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.OFF_LIST
import org.visadahyu.datapavan.network.activity.SendMarks.Past
import org.visadahyu.datapavan.network.activity.SendMarks.S1
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.DayRecord.State
import org.visadahyu.datapavan.network.log.EngineRecords
import org.visadahyu.datapavan.network.log.LogRecord

/** Which days of an app are compared, and from when on (ADR 0061, decision 4, with the build's audit of 2026-12-27: M1 to M3, M5, M8, m6 and m7). */
class ComparedTest {
    private val app = MadeUpList.APP
    private val today = 100L

    /** The day before today by [ago], for reading's sake. */
    private fun ago(days: Int) = today - days

    /**
     * A phone's days in the making: each one of the last 30 with [hours] and nothing sent, until a test says more of it. What is
     * sent to a kind is in the total too.
     */
    private class Days(private val today: Long, kept: Int = 30, var hours: (Long) -> Int = { 24 }) {
        private val sent = HashMap<Long, HashMap<Int?, LongArray>>()
        private val leftOut = HashMap<Pair<Long, Int?>, Long>()
        private val blocked = HashMap<Pair<Long, Int?>, Set<String>>()
        private val returned = HashMap<Long, Set<Int>>()
        private val days = today - kept + 1..today

        fun send(day: Long, bytes: Long, place: Int = OFF_LIST, state: State = State.BACKGROUND, uid: Int? = MadeUpList.APP) = also {
            val of = sent.getOrPut(day) { HashMap() }.getOrPut(uid) { LongArray(DayRecord.ALL) }
            of[state.ordinal * DayRecord.NUMBERS + TOTAL] += bytes
            if (place != TOTAL) of[state.ordinal * DayRecord.NUMBERS + place] += bytes
        }

        fun leftOut(day: Long, bytes: Long) = also {
            leftOut[day to MadeUpList.APP] = bytes
            send(day, bytes, TOTAL)
        }

        fun block(day: Long, sdk: String, uid: Int = MadeUpList.APP) = also {
            blocked[day to uid] = blocked[day to uid].orEmpty() + sdk
            send(day, 0, uid = uid)
        }

        fun cameBack(day: Long, uid: Int = MadeUpList.APP) = also { returned[day] = returned[day].orEmpty() + uid }

        fun held(): Map<Long, HeldDay> = days.associateWith { day ->
            val apps = sent[day].orEmpty().mapValues { (uid, of) -> DayRecord.App(of.toList(), leftOut[day to uid] ?: 0, blocked[day to uid].orEmpty()) }
            HeldDay(day, DayRecord.Sums("", hours(day), returned[day].orEmpty(), apps))
        }
    }

    private fun Days.compared(
        day: Long = today, installed: Long? = 0, updated: Long? = null, carries: Boolean = false, blockedNow: Set<String> = emptySet(),
    ) = Compared.of(day, today, held(), Compared.App(app, installed, updated, carries, blockedNow = { it in blockedNow }))

    private fun Days.marks(day: Long = today, installed: Long? = 0, blockedNow: Set<String> = emptySet()) = compared(day, installed, blockedNow = blockedNow).marks

    private val firstTracker = SendMarks.first(ANALYTICS)
    private val firstInAll = SendMarks.first(TOTAL) or SendMarks.first(OFF_LIST)

    /** The made-up apps of the rules' own fixture, every day of each as a day that is over and as today: marked as [SendMarks.overDays] marks them. */
    @Test
    fun theMadeUpAppsAreMarkedAsTheRulesMarkThem() {
        var marked = 0
        for (made in MadeUpDays.read()) {
            val days = made.days.indices.associate { at ->
                val sent = made.days[at]?.let { mapOf<Int?, DayRecord.App>(app to DayRecord.App(it.toList() + List(DayRecord.ALL - DayRecord.NUMBERS) { 0L })) }
                at.toLong() to HeldDay(at.toLong(), DayRecord.Sums("", if (made.counts[at]) 6 else 5, emptySet(), sent.orEmpty()))
            }
            val phones = Compared.App(app, made.installed.takeIf { it >= 0 }?.toLong())
            val expected = SendMarks.overDays(made.days, made.counts, made.installed, Past.LOG, S1).toList()
            for (last in listOf(null, made.days.size - 1L)) {
                val got = days.keys.map { day -> Compared.of(day, last ?: day, days.filterKeys { it <= (last ?: day) }, phones).marks }
                assertEquals("app ${made.number}", expected, got)
            }
            marked += expected.count { it != 0 }
        }
        assertTrue("$marked days marked", marked > 0)
    }

    /** Seven days that count besides today: with six nothing is marked, whatever else the log keeps, and the bytes of the others still count. */
    @Test
    fun sevenDaysThatCountAreNeeded() {
        fun phone(counting: Int) = Days(today, hours = { if (it >= today - counting) 6 else 5 }).send(today, 200_000)
        assertEquals(0 to 6, phone(6).compared().let { it.marks to it.counted })
        assertEquals(firstInAll to 7, phone(7).compared().let { it.marks to it.counted })
        assertEquals("sent on a day that does not count", 0, phone(7).send(ago(20), 1).marks())
        // Today too: an hour short of six, nothing is marked on it yet.
        val early = Days(today, hours = { if (it == today) 5 else 24 }).send(today, 200_000)
        assertEquals(0 to false, early.compared().let { it.marks to it.counts })
    }

    /** M2: the number of days is the app's own, since its installation or since it last came back into the VPN. */
    @Test
    fun theDaysAreThoseOnWhichTheAppCouldBeSeen() {
        fun phone() = Days(today).send(today, 200_000)
        for ((since, own, marks) in listOf(Triple(6, 6, 0), Triple(7, 7, firstInAll), Triple(8, 8, firstInAll))) {
            assertEquals(own to marks, phone().compared(installed = ago(since)).let { it.own to it.marks })
            assertEquals(own to marks, phone().cameBack(ago(since)).compared().let { it.own to it.marks })
        }
        // The last return counts, and the phone's own number stays what it is.
        assertEquals(listOf(3, 29), phone().cameBack(ago(20)).cameBack(ago(3)).compared().let { listOf(it.own, it.counted) })
        assertEquals("back today", 0 to 0, phone().cameBack(today).compared().let { it.own to it.marks })
        assertEquals("a day after this one says nothing of it", 28, phone().cameBack(today).compared(ago(1)).own)
        assertEquals("another app's return", 29, phone().cameBack(ago(3), uid = 10_124).compared().own)
    }

    /** m7: what was kept under the number before the app was installed is another app's: neither a most, nor the app's day. */
    @Test
    fun daysBeforeTheInstallationAreAnotherApps() {
        val days = Days(today).send(ago(20), 5_000_000).send(today, 200_000)
        assertEquals(0L to firstInAll, days.compared(installed = ago(10)).let { it.beside[TOTAL].background to it.marks })
        assertEquals(5_000_000L to 0, days.compared(installed = ago(20)).let { it.beside[TOTAL].background to it.marks })
        assertEquals("the day itself", 0L to false, days.compared(ago(20), installed = ago(10)).let { it.beside[TOTAL].sent to it.others })
    }

    /** M3: on other days what has no state counts towards the most, so that it can silence a mark; today it makes none. */
    @Test
    fun whatHasNoStateSilencesAMarkAndMakesNone() {
        assertEquals(firstInAll, Days(today).send(today, 200_000).marks())
        val before = Days(today).send(today, 200_000).send(ago(5), 1, state = State.NONE).compared()
        assertEquals(listOf(0L, 0L, 1L, 1L), before.beside[TOTAL].let { listOf(before.marks.toLong(), it.background, it.noState, it.most) })
        val now = Days(today).send(today, 200_000, state = State.NONE).compared()
        assertEquals(0 to 0L, now.marks to now.beside[TOTAL].sent)
        // In one day the two together, never the most of the one and of the other from two days.
        val apart = Days(today).send(ago(5), 30, state = State.NONE).send(ago(5), 4).send(ago(6), 20).compared().beside[TOTAL]
        assertEquals(listOf(20L, 30L, 34L), listOf(apart.background, apart.noState, apart.most))
    }

    /**
     * A log from before the update to record version 9 and an app that goes through a proxy of its own, its destinations left out: the
     * engine's record of then holds the trackers' ids, and never said which of them the app itself gave. The app sends as it always
     * did, and from the update on its record says so. That is no first send to them.
     */
    @Test
    fun aPastThatCannotSayWhetherAKindWasReachedMakesNoFirstSend() {
        val now = EngineRecords.records[14].second
        // The same record as version 8 wrote it: the highest bit of its last tracker's id was not there yet.
        val then = now.copyOf().also { it[0] = 8; it[it.size - 2] = 0 }
        // The fixture's two trackers, 49 and 312, are the made-up list's analytics and advertising ones.
        val list = MadeUpList.trackers
        val trackers = Kinds.Trackers(list.matching, { id -> list.byId(mapOf(49 to 2, 312 to 1)[id] ?: 0) }, list.kindsOf, list.groupOf, "")
        fun day(at: Long, record: ByteArray, up: Long): HeldDay {
            val sent = (LogRecord.parse(record) as LogRecord.Segment).copy(uid = app, state = AppState.BACKGROUND, up = up)
            return HeldDay(at, DayRecord.Sums("", 24, emptySet(), DayCounter(trackers, { null }, { null }).also { it.take(listOf(sent)) }.apps()))
        }
        fun marks(before: ByteArray?, up: Long = 240_000) = (today - 29..today).associateWith { at ->
            when {
                at == today -> day(at, now, 240_000)
                before != null && at >= ago(20) -> day(at, before, up)
                else -> HeldDay(at, DayRecord.Sums("", 24, emptySet(), emptyMap()))
            }
        }.let { Compared.of(today, today, it, Compared.App(app, 0)).marks and firstTracker }
        assertEquals("no other day", firstTracker, marks(before = null))
        assertEquals("the days before the update may have gone there", 0, marks(then))
        assertEquals("no day of them can have reached the amount", firstTracker, marks(then, up = 9_999))
    }

    /** What may have gone to a kind is told by itself, beside what is known to have: in one day the two together are the most. */
    @Test
    fun whatMayHaveGoneToAKindIsToldByItself() {
        fun day(at: Long, sent: Long, maybe: Long) = at to HeldDay(at, DayRecord.Sums("", 24, emptySet(), mapOf(app to DayRecord.App(
            List(DayRecord.ALL) { if (it == ANALYTICS || it == TOTAL) sent else 0L }, maybe = List(DayRecord.NUMBERS) { if (it == ANALYTICS) maybe else 0L },
        ))))
        val days = (1L..29).associate { day(today - it, if (it == 5L) 4 else 0, if (it == 5L) 30 else 0) } + day(ago(6), 20, 0) + day(today, 9_999_999, 7)
        val of = Compared.of(today, today, days, Compared.App(app, 0))
        assertEquals(listOf(20L, 30L, 34L), of.beside[ANALYTICS].let { listOf(it.background, it.maybe, it.most) })
        assertEquals("the day itself says only what is known", 9_999_999L, of.beside[ANALYTICS].sent)
        assertEquals("the total has every byte", 0L, of.beside[TOTAL].maybe)
    }

    /** What an app sent while in use or with its notification is told, and is in no mark. */
    @Test
    fun theOtherStatesAreToldAndNotCompared() {
        val days = Days(today).send(today, 200_000).send(ago(3), 700, state = State.IN_USE).send(ago(4), 900, ANALYTICS, State.NOTIFICATION).compared()
        assertEquals(firstInAll, days.marks)
        assertEquals(listOf(700L, 900L), days.beside[TOTAL].let { listOf(it.inUse, it.notification) })
        assertEquals(listOf(0L, 900L), days.beside[ANALYTICS].let { listOf(it.inUse, it.notification) })
        assertEquals(0, Days(today).send(today, 9_000_000, ANALYTICS, State.NOTIFICATION).marks())
    }

    /** M8: what went through the user's tool or a tunnel holds the kinds for seven days, from the amount that could hide a first send. */
    @Test
    fun destinationsLeftOutHoldTheKindsFromTheFirstSendsAmount() {
        fun phone() = Days(today).send(ago(29), 50_000_000).send(today, 12_000, ANALYTICS)
        assertEquals(firstTracker, phone().marks())
        assertEquals("a byte less", firstTracker, phone().leftOut(ago(1), 9_999).marks())
        val held = phone().leftOut(ago(1), 10_000).compared()
        assertEquals(listOf(0, 29, 0, true, false), listOf(held.marks, held.own, held.ownKinds, held.leftOut, held.unblocked))
        assertEquals("seven days after it", firstTracker, phone().leftOut(ago(8), 10_000).marks())
        assertEquals("six", 0, phone().leftOut(ago(7), 10_000).marks())
        assertEquals("on the day itself", 0, phone().leftOut(today, 10_000).marks())
        // The total holds what was left out, and goes on being compared.
        val total = Days(today).leftOut(today, 200_000).compared()
        assertEquals(SendMarks.first(TOTAL), total.marks)
    }

    /**
     * M1: tracker blocking on for 29 days and then off. The app sends to the tracker what it tried to send all along, and the cause is
     * the user's own switch: its kinds are held for seven days that count after the last day that something was blocked on.
     */
    @Test
    fun aTrackerThatIsNotBlockedAnyMoreHoldsTheKinds() {
        val sdk = "org.example:counts"
        fun phone(last: Int, first: Int = 29) = Days(today).send(ago(29), 50_000_000).also { days -> for (day in last..first) days.block(ago(day), sdk) }.send(today, 12_000, ANALYTICS)
        val off = phone(1).compared()
        assertEquals(listOf(0, 0, true, false), listOf(off.marks, off.ownKinds, off.unblocked, off.leftOut))
        assertEquals(0, phone(7).marks())
        assertEquals("one of two let through", 0, phone(1).block(ago(2), "org.example:ads").marks(blockedNow = setOf(sdk)))
        // The total is compared all along, and the page says beside it that something was blocked.
        val total = phone(1).send(today, 200_000_000).compared()
        assertEquals(SendMarks.above(TOTAL) to true, total.marks to total.blocked)
        assertFalse(Days(today).send(today, 1).compared().blocked)
    }

    /**
     * The review's major 2: ten minutes' pause of blocking, or an hour's allowance of the app, in which the tracker blocked before and after it
     * got what the app has for it. The cause is the user's own tap, so a first send to any kind marks nothing while a day beside it has
     * something blocked; the total and a day above a most go on.
     */
    @Test
    fun aPauseOfBlockingMarksNoFirstSend() {
        val sdk = "org.example:counts"
        fun phone(blocked: IntRange) = Days(today).send(ago(29), 50_000_000).also { days -> for (day in blocked) days.block(ago(day), sdk) }
        fun Days.now(vararg places: Int, bytes: Long = 200_000) = also { for (place in places) send(today, bytes, place) }.marks(blockedNow = setOf(sdk))
        assertEquals("before it and after it", 0, phone(0..29).now(ANALYTICS))
        assertEquals("the app was quiet since", 0, phone(1..29).now(ANALYTICS))
        assertEquals("long ago", 0, phone(20..29).now(ANALYTICS))
        assertEquals("on the day alone", 0, phone(0..0).now(ANALYTICS))
        assertEquals("nothing was ever blocked", firstTracker, phone(IntRange.EMPTY).now(ANALYTICS))
        assertEquals("the app's own company", 0, phone(0..29).now(SendMarks.SAME_COMPANY))
        // Every kind: what a pause lets through can bring others with it.
        val quiet = Days(today).send(ago(29), 50_000_000, ANALYTICS).also { days -> for (day in 0..29) days.block(ago(day), sdk) }
        assertEquals(0, quiet.now(OFF_LIST))
        for (blocked in listOf(0..29, 1..29)) assertEquals("a day above a most, by a tracker still blocked", SendMarks.above(ANALYTICS), phone(blocked).send(ago(3), 20_000, ANALYTICS).now(ANALYTICS, bytes = 1_100_000))
        assertEquals("a first send in all", SendMarks.first(TOTAL), Days(today).block(ago(3), sdk).now(ANALYTICS))
        // Yesterday's pause, as its history says it today; and what the notice would count.
        val yesterday = Days(today).send(ago(29), 50_000_000).also { days -> for (day in 0..29) days.block(ago(day), sdk) }.send(ago(1), 2_000_000, ANALYTICS)
        assertEquals(0, yesterday.marks(ago(1), blockedNow = setOf(sdk)))
        assertEquals(emptySet<Int>(), Compared.markedOn(ago(1), today, yesterday.held(), SendMarks.S3) { Compared.App(it, 0) { sdk -> sdk == "org.example:counts" } })
    }

    /** Of a day that is over it is not known whether the tracker was let through that day: something blocked on it, in any app, says that blocking was on. */
    @Test
    fun aDayThatIsOverIsHeldWhereNothingWasBlockedOnIt() {
        val sdk = "org.example:counts"
        // Above a most: a first send marks nothing beside a day with anything blocked.
        fun phone() = Days(today).send(ago(29), 50_000_000).send(ago(29), 20_000, ANALYTICS).block(ago(5), sdk).send(ago(2), 1_100_000, ANALYTICS)
        val above = SendMarks.above(ANALYTICS)
        assertEquals("on again since", 0, phone().marks(ago(2), blockedNow = setOf(sdk)))
        assertEquals(above, phone().block(ago(2), "org.example:other", uid = 10_124).marks(ago(2), blockedNow = setOf(sdk)))
        assertEquals("off now", 0, phone().block(ago(2), "org.example:other", uid = 10_124).marks(ago(2)))
    }

    /** M5: a day that is over stands beside the days before it, never beside those after; and the update of an app only from its day on. */
    @Test
    fun aDayThatIsOverIsJudgedByTheDaysBeforeIt() {
        val days = Days(today).send(ago(3), 200_000).send(today, 9_000_000)
        assertEquals(listOf(firstInAll, true, 26), days.compared(ago(3)).let { listOf(it.marks, it.over, it.own) })
        assertEquals("the first day kept", listOf(0, false), days.compared(ago(29)).let { listOf(it.marks, it.others) })
        val updated = { day: Long -> days.compared(day, updated = ago(3)).updated }
        assertEquals(listOf(null, ago(3), ago(3)), listOf(ago(4), ago(3), today).map(updated))
        assertEquals("eight days", null, days.compared(updated = ago(8)).updated)
        assertEquals(ago(7), days.compared(updated = ago(7)).updated)
    }

    /** No mark for the user's tool nor for Android's own proxy, which carry other apps' traffic; its numbers are told. */
    @Test
    fun whatCarriesOthersTrafficIsNeverMarked() {
        val tool = Days(today).send(today, 9_000_000).compared(carries = true)
        assertEquals(listOf(0, 9_000_000L, false), listOf(tool.marks, tool.beside[TOTAL].sent, tool.markable))
    }

    /**
     * The review's minor 1: an app that is outside the VPN now has no number of days and no mark today, since nothing says how long it has been
     * out; a day on which it sent anything was one inside, and is judged as such.
     */
    @Test
    fun anAppOutsideTheVpnHasNoDaysOfItsOwn() {
        fun of(days: Days, day: Long, out: Boolean = true) = Compared.of(day, today, days.held(), Compared.App(app, 0, out = out))
        val days = Days(today).send(ago(29), 5_000).send(ago(1), 9_000_000).send(today, 9_000_000)
        assertEquals(listOf(true, 0, 0, 0, false, 9_000_000L), of(days, today).let { listOf(it.out, it.marks, it.own, it.ownKinds, it.markable, it.beside[TOTAL].sent) })
        assertEquals(listOf(false, 28), of(days, ago(1)).let { listOf(it.out, it.own) })
        assertTrue(of(days, ago(1)).marks != 0)
        assertEquals("a day with nothing of it", listOf(true, 0), of(days, ago(2)).let { listOf(it.out, it.own) })
        assertEquals(listOf(false, 27), of(days, ago(2), out = false).let { listOf(it.out, it.own) })
        assertTrue(of(days, today, out = false).own == 29)
        val held = Days(today).send(ago(29), 5_000).leftOut(ago(10), 50_000).block(ago(12), "org.example:counts")
        assertEquals("nor the kinds", listOf(0, 9), listOf(true, false).map { of(held, today, it).ownKinds })
    }

    /** The review's minor 2: what had no state on the day itself, and what no name says for certain, is told beside what was sent in the background. */
    @Test
    fun whatMayHaveBeenOnTheDayIsTold() {
        fun day(at: Long, vararg sent: Pair<Int, Long>, maybe: Long = 0) = HeldDay(at, DayRecord.Sums("", 24, emptySet(), mapOf(app to DayRecord.App(
            List(DayRecord.ALL) { sent.toMap()[it] ?: 0L }, maybe = List(DayRecord.NUMBERS) { if (it == ANALYTICS) maybe else 0L },
        ))))
        val none = State.NONE.ordinal * DayRecord.NUMBERS
        val of = Compared.of(today, today, mapOf(today to day(today, TOTAL to 3_000L, none + TOTAL to 50L, none + ANALYTICS to 20L, State.IN_USE.ordinal * DayRecord.NUMBERS to 7L, maybe = 4), ago(1) to day(ago(1))), Compared.App(app, 0))
        assertEquals(listOf(3_000L, 50L, 24L, 0L), listOf(of.beside[TOTAL].sent, of.beside[TOTAL].besides, of.beside[ANALYTICS].besides, of.beside[OFF_LIST].besides))
    }

    /** What had no app's name on the other days could be this app's, in whatever state it is counted. */
    @Test
    fun whatHadNoAppsNameIsTold() {
        assertTrue(Days(today).send(ago(3), 1, uid = null, state = State.NONE).compared().unnamed)
        assertFalse("today's", Days(today).send(today, 1, uid = null, state = State.NONE).compared().unnamed)
        assertFalse("before the app was installed", Days(today).send(ago(9), 1, uid = null, state = State.NONE).compared(installed = ago(8)).unnamed)
    }

    /** A log that began today has no other day kept, and nothing is said beside today. */
    @Test
    fun daysBeforeTheLogBeganAreNotKept() {
        val days = Days(today, hours = { if (it == today) 3 else 0 }).send(today, 5).compared()
        assertEquals(listOf(false, 0, 0), listOf(days.others, days.counted, days.own))
        assertTrue(Days(today, hours = { if (it >= today - 1) 3 else 0 }).compared().others)
    }

    /** M5: the apps marked today or yesterday, each by its own days; not those with nothing of their own in the background, and never an SDK Runtime's number or flows with no name. */
    @Test
    fun theMarkedAreThoseOfTodayAndYesterday() {
        val days = Days(today).send(today, 200_000, uid = 10_001).send(ago(1), 200_000, uid = 10_002).send(ago(2), 200_000, uid = 10_003)
            .send(today, 9_000_000, uid = 10_004, state = State.IN_USE).send(today, 200_000, uid = 10_005).send(ago(1), 200_000, uid = 10_005).send(today, 9_000_000, uid = 20_006).send(today, 9_000_000, uid = null)
            .send(today, 9_000_000, uid = 10_007)
        val asked = ArrayList<Int>()
        val marked = Compared.marked(today, days.held()) { uid -> Compared.App(uid, 0, carries = uid == 10_007).also { asked += uid } }
        assertEquals(mapOf(10_001 to (true to false), 10_002 to (false to true), 10_005 to (false to true)), marked.associate { it.uid to ((it.today != null) to (it.yesterday != null)) })
        assertEquals("asked of no other, and once each", listOf(10_001, 10_002, 10_005, 10_007), asked.sorted())
        assertEquals("each as it was that day", listOf(ago(1), true), marked.first { it.uid == 10_002 }.yesterday!!.let { listOf(it.day, it.over) })
        // Nothing where neither day counts.
        assertEquals(emptyList<Compared.Marked>(), Compared.marked(today, Days(today, hours = { if (it >= today - 1) 5 else 24 }).send(today, 200_000).held()) { error("asked") })
    }

    /** The apps marked on one day by the opt-in notice's amounts: a first send from 1 MB, and a day above three times the most and 5 MB above it; none on a day that does not count. */
    @Test
    fun theNoticesMarksAreTheStrictestOfOneDay() {
        val days = Days(today).send(today, 999_999, uid = 10_001).send(today, 1_000_000, uid = 10_002).send(ago(3), 3_000_000, uid = 10_003).send(today, 9_000_001, uid = 10_003)
            .send(ago(3), 3_000_000, uid = 10_004).send(today, 9_000_000, uid = 10_004).send(ago(1), 1_000_000, uid = 10_005).send(today, 9_000_000, uid = 20_006).send(today, 9_000_000, uid = null)
        fun on(day: Long, of: Days = days) = Compared.markedOn(day, today, of.held(), SendMarks.S3) { Compared.App(it, 0) }
        assertEquals(setOf(10_002, 10_003), on(today))
        assertEquals(setOf(10_005), on(ago(1)))
        assertEquals(emptySet<Int>(), on(today, Days(today, hours = { if (it == today) 5 else 24 }).send(today, 9_000_000)))
    }

    /** What is held of a day says what its sums do, every number of every state, in less room. */
    @Test
    fun aDayIsHeldWhole() {
        val sent = List(DayRecord.ALL) { if (it % 3 == 0) it * 1_000L else 0L }
        val maybe = List(DayRecord.NUMBERS) { if (it % 2 == 1) it * 10L else 0L }
        val held = HeldDay(5, DayRecord.Sums("", 6, setOf(3), mapOf(app to DayRecord.App(sent, 7, setOf("a:b"), maybe), null to DayRecord.App(List(DayRecord.ALL) { Long.MAX_VALUE }))))
        assertEquals(sent, State.entries.flatMap { state -> List(DayRecord.NUMBERS) { held.apps.getValue(app).at(state, it) } })
        assertEquals(maybe, List(DayRecord.NUMBERS) { held.apps.getValue(app).maybe(it) })
        assertEquals(List(DayRecord.ALL) { Long.MAX_VALUE }, State.entries.flatMap { state -> List(DayRecord.NUMBERS) { held.apps.getValue(null).at(state, it) } })
        assertEquals(listOf(7L, setOf("a:b"), true, true, true), listOf(held.apps.getValue(app).leftOut, held.apps.getValue(app).blocked, held.counts, held.kept, held.blocking))
        assertFalse(HeldDay(5, DayRecord.Sums("", 0, emptySet(), emptyMap())).kept)
    }
}
