package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.Baseline.Held
import org.visadahyu.datapavan.network.activity.Baseline.Kind
import org.visadahyu.datapavan.network.activity.Baseline.Seen
import org.visadahyu.datapavan.network.activity.Baseline.Stretch
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.LOCATION
import org.visadahyu.datapavan.network.activity.SendMarks.OFF_LIST
import org.visadahyu.datapavan.network.activity.SendMarks.Past
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL

/** The opt-in baseline's numbers (ADR 0046, decision 4; ADR 0061, decision 4 and its tests of 2026-12-23). */
class BaselineTest {
    private val app = MadeUpList.APP
    private val lists = List(Baseline.KINDS) { it + 1L }

    /** Ten numbers: [some] of them by their place, and in all as many bytes as the largest of them. */
    private fun ten(vararg some: Pair<Int, Long>): List<Long> = some.toMap().let { by -> List(SendMarks.NUMBERS) { by[it] ?: if (it == TOTAL) by.values.maxOrNull() ?: 0 else 0L } }

    private fun Seen.sent(bytes: Long, place: Int = OFF_LIST, uid: Int = app) = also { it.app(uid).background = ten(place to bytes) }

    /** A baseline from its first whole day, 0, on, brought day by day to the end of [day]: each day counts, and on it is seen what [on] says. */
    private fun learned(day: Long, counts: (Long) -> Boolean = { true }, on: Seen.() -> Unit = {}): Baseline =
        (0..day).fold(Baseline.begin(-1, lists)) { of, at -> of.with(listOf(Seen(at, if (counts(at)) 6 else 5).apply(on)), at, lists) }

    /** The same one day later, which counts and on which is seen what [on] says. */
    private fun Baseline.next(counts: Boolean = true, lists: List<Long> = this@BaselineTest.lists, on: Seen.() -> Unit = {}): Baseline =
        with(listOf(Seen(today + 1, if (counts) 6 else 5).apply(on)), today + 1, lists)

    private fun Baseline.marks(installed: Long? = null, carries: Boolean = false) = compared(Compared.App(app, installed, carries = carries)).marks

    private val firstTracker = SendMarks.first(ANALYTICS)
    private val firstInAll = SendMarks.first(TOTAL) or SendMarks.first(OFF_LIST)

    /** The made-up apps of the rules' own fixture, by each set of values: marked day by day as the second program and as [SendMarks.overDays] mark them, though it is written and read back meanwhile. */
    @Test
    fun theMadeUpAppsAreMarkedAsTheRulesMarkThem() {
        var marked = 0
        for (made in MadeUpDays.read()) {
            val phones = Compared.App(app, made.installed.takeIf { it >= 0 }?.toLong())
            val got = MadeUpDays.SETS.associateWith { IntArray(made.days.size) }
            var of = Baseline.begin(-1, lists)
            for (day in made.days.indices) {
                val seen = Seen(day.toLong(), if (made.counts[day]) 6 else 5)
                made.days[day]?.let { seen.app(app).background = it.toList() }
                of = of.with(listOf(seen), day.toLong(), lists)
                if (day % 5 == 0) of = checkNotNull(Baseline.parse(of.bytes()))
                for ((set, marks) in got) marks[day] = of.compared(phones, set).marks
            }
            for ((set, marks) in got) {
                assertEquals("app ${made.number} ${set.name}", SendMarks.overDays(made.days, made.counts, made.installed, Past.BASELINE, set).toList(), marks.toList())
                assertEquals("app ${made.number} ${set.name}", made.marks.getValue(set to Past.BASELINE), MadeUpDays.marked(marks))
                marked += marks.count { it != 0 }
            }
        }
        assertTrue("$marked days marked", marked > 0)
    }

    /** ADR 0061's sequences to a tracker: each is marked once, on the day that reaches 10 KB, and 9.9 KB every day never. */
    @Test
    fun aFirstSendToATrackerIsMarkedOnTheDayThatReachesTheAmount() {
        fun marked(vararg days: Long): List<Int> {
            var of = learned(9)
            return days.toList().mapIndexedNotNull { at, bytes ->
                of = of.next { sent(50_000_000) ; app(app).background = app(app).background.toMutableList().also { it[ANALYTICS] = bytes } }
                at.takeIf { of.marks() and firstTracker != 0 }
            }
        }
        assertEquals(listOf(1), marked(9_000, 900_000, 900_000))
        assertEquals(listOf(1), marked(2_000, 38_000, 0))
        assertEquals(listOf(1), marked(6_000, 11_000, 900_000))
        assertEquals(listOf(8), marked(*LongArray(8) { 1_000 }, 900_000))
        assertEquals(emptyList<Int>(), marked(*LongArray(20) { 9_900 }))
    }

    /** Seven days that count besides today; a day that does not is no learning, and its bytes still count towards the most. */
    @Test
    fun sevenDaysThatCountAreNeeded() {
        assertEquals(0 to 6, learned(6).with(listOf(Seen(6, 6).sent(200_000)), 6, lists).let { it.marks() to it.learned })
        assertEquals(firstInAll to 7, learned(6).next { sent(200_000) }.let { it.marks() to it.learned })
        assertEquals("one of them does not count", 0 to 6, learned(6, counts = { it != 3L }).next { sent(200_000) }.let { it.marks() to it.learned })
        assertEquals("today does not yet", 0, learned(6).next(counts = false) { sent(200_000) }.marks())
        val before = learned(8, counts = { it != 3L }) { if (day == 3L) sent(1) }
        assertEquals("sent on a day that does not count", 0, before.next { sent(200_000) }.marks())
        assertEquals("the phone's tool carries others' traffic", 0, learned(9).next { sent(200_000) }.marks(carries = true))
    }

    /** The day on which it was turned on is not whole: it counts for nothing, and what was seen of it is in the most. */
    @Test
    fun theDayItBeganOnDoesNotCount() {
        val begun = Baseline.begin(10, lists).with(listOf(Seen(10, 6).sent(5)), 10, lists)
        assertEquals(11L to 0, begun.first to begun.learned)
        assertEquals("no other day", false, begun.compared(Compared.App(app, null)).others)
        val next = begun.next()
        assertEquals(Triple(11L, 0, 5L), Triple(next.first, next.learned, next.compared(Compared.App(app, null)).beside[TOTAL].most))
        assertEquals(1, next.next().learned)
        assertFalse("its first day has none before it", next.compared(Compared.App(app, null)).others)
        assertTrue(next.next().compared(Compared.App(app, null)).others)
    }

    /** A stop in the middle of a day does not make two days of it: what comes in parts, written between, adds up to the day. */
    @Test
    fun aDayCutInTwoIsOneDay() {
        var of = learned(9).next { sent(60_000) }
        assertEquals(0, of.marks())
        of = checkNotNull(Baseline.parse(of.bytes())).with(listOf(Seen(10).sent(50_000)), 10, lists)
        assertEquals(firstInAll to true, of.marks() to of.counts)
        assertEquals(110_000L, of.next().compared(Compared.App(app, null)).beside[TOTAL].most)
        assertEquals("one day more", 11, of.next().learned)
    }

    /** The end of a stretch drops the older one alone: one very large day is forgotten after 30 to 60 days that count, and the first day given is the most's own. */
    @Test
    fun theEndOfAStretchDropsTheOlderAlone() {
        fun most(large: Long, at: Long) = learned(at) { if (day == large) sent(500_000_000) else sent(7) }.next().let { listOf(it.compared(Compared.App(app, null)).beside[TOTAL].most, it.first) }
        assertEquals(listOf(500_000_000L, 0L), most(large = 0, at = 29))
        assertEquals("the stretch before", listOf(500_000_000L, 0L), most(large = 0, at = 58))
        assertEquals("sixty days", listOf(7L, 30L), most(large = 0, at = 59))
        assertEquals("its last day", listOf(500_000_000L, 0L), most(large = 29, at = 58))
        assertEquals(listOf(7L, 30L), most(large = 29, at = 59))
        assertEquals("the newer one's first", listOf(500_000_000L, 30L), most(large = 30, at = 88))
        assertEquals(listOf(7L, 60L), most(large = 30, at = 89))
        // Days that do not count make a stretch longer and end none.
        val long = learned(40, counts = { it % 2 == 0L })
        assertEquals(listOf(null, 21), listOf(long.next().before, long.next().learned))
        assertEquals("never more than two", 50, learned(200).learned)
    }

    /** An app is held for seven days of the calendar from its installation, and for seven that count since it came back into the VPN, of which nothing is kept after. */
    @Test
    fun anAppInstalledOrTakenBackIsHeld() {
        val of = learned(19).next { sent(200_000) }
        assertEquals(listOf(0, 0, firstInAll, firstInAll), listOf(20L, 14L, 13L, null).map { of.marks(installed = it) })
        assertEquals(listOf(3, 7), listOf(17L, 13L).map { of.compared(Compared.App(app, it)).own })
        fun back(days: Int, counts: (Long) -> Boolean = { true }) = learned(19 + days.toLong(), counts) { if (day == 20L) app(app).returned = true }.next { sent(200_000) }
        assertEquals("the day itself", 0, learned(19).next { sent(200_000); app(app).returned = true }.marks())
        assertEquals(listOf(0 to 6, firstInAll to 7), listOf(6, 7).map { back(it).let { of -> of.marks() to of.compared(Compared.App(app, null)).own } })
        assertEquals("a day that does not count", 0, back(7, counts = { it != 22L }).marks())
        assertEquals("nothing of it is kept then", emptyMap<Int, Held>(), back(7).held)
        assertEquals("another app", firstInAll, learned(20) { if (day == 20L) app(10_124).returned = true }.next { sent(200_000) }.marks())
    }

    /** The kinds are held after a day on which destinations were left out, from the amount that could hide a first send, or a tracker was blocked: for seven days that count after it. */
    @Test
    fun destinationsLeftOutAndTrackersBlockedHoldTheKinds() {
        fun after(days: Int, on: Seen.App.() -> Unit) = learned(9L + days) {
            sent(50_000_000)
            if (day == 10L) app(app).on()
        }.next { sent(50_000_000); app(app).background = app(app).background.toMutableList().also { it[ANALYTICS] = 12_000 } }
        for (on in listOf<Seen.App.() -> Unit>({ leftOut = 10_000 }, { blocked = true })) {
            assertEquals("the day after", 0, after(1, on).marks())
            assertEquals("six", 0, after(7, on).marks())
            assertEquals("seven", firstTracker, after(8, on).marks())
            assertTrue(after(1, on).compared(Compared.App(app, null)).leftOut)
            assertEquals("nothing of it is kept then", emptyMap<Int, Held>(), after(8, on).held)
        }
        assertEquals("a byte less", firstTracker, after(1) { leftOut = 9_999 }.marks())
        val today = learned(9).next { sent(200_000, ANALYTICS); app(app).blocked = true }
        assertEquals("on the day itself, the total alone is compared", SendMarks.first(TOTAL), today.marks())
        assertEquals(listOf(0L, null), today.compared(Compared.App(app, null)).since!!.take(2))
    }

    /** What had no state told can have been sent in the background: it joins the most as its day ends, in one day with the rest, and is no part of what today is judged by. */
    @Test
    fun whatHadNoStateSilencesAMarkAndMakesNone() {
        fun Seen.noState(bytes: Long) = also { it.app(app).maybe = ten(OFF_LIST to bytes) }
        assertEquals(0, learned(9).next { noState(200_000) }.marks())
        fun after(on: Seen.() -> Unit) = (10L..12).fold(learned(9)) { of, at -> of.with(listOf(Seen(at, 6).apply(on)), at, lists) }
        assertEquals(firstInAll, after { if (day == 12L) sent(200_000) }.marks())
        assertEquals(0, after { if (day == 12L) sent(200_000) else if (day == 10L) noState(1) }.marks())
        val both = after { if (day == 10L) sent(4).noState(30) else if (day == 11L) sent(20) else sent(1).noState(5) }.compared(Compared.App(app, null)).beside[TOTAL]
        assertEquals("one day's together, never two days'", listOf(1L, 5L, 34L), listOf(both.sent, both.besides, both.most))
        // It stands in the file until the day ends, and adds up there.
        val cut = listOf(30L, 4L).fold(learned(9)) { of, bytes -> checkNotNull(Baseline.parse(of.with(listOf(Seen(10).noState(bytes)), 10, lists).bytes())) }
        assertEquals(mapOf(app to ten(OFF_LIST to 34L)) to emptyMap<Int, List<Long>>(), cut.maybe to cut.next().maybe)
        assertEquals(34L, cut.next().compared(Compared.App(app, null)).beside[TOTAL].most)
        assertEquals(emptySet<Int>(), cut.without { it == app }.apps)
    }

    /** Today's hours add up over the writings to the six that it needs, and no further; a day of which some records could not be counted has none. */
    @Test
    fun todaysHoursAddUp() {
        fun Baseline.more(hours: Int, missed: Boolean = false) = checkNotNull(Baseline.parse(with(listOf(Seen(today, hours, missed)), today, lists).bytes()))
        val of = learned(9).next(counts = false)
        assertEquals(listOf(5, 6, 6), listOf(of, of.more(1), of.more(1).more(9)).map { it.hours })
        assertEquals(listOf(false, true), listOf(of, of.more(1)).map { it.counts })
        assertEquals(0 to false, of.more(1).more(3, missed = true).let { it.hours to it.counts })
        assertEquals("the next day begins with none", 1 to 11, of.more(1).with(listOf(Seen(11, 1)), 11, lists).let { it.hours to it.learned })
    }

    /** The review's minor 1: an app that is outside the VPN now is not marked, and has neither a number of days nor a day since which. */
    @Test
    fun anAppOutsideTheVpnIsNotCompared() {
        val of = learned(9).next { sent(200_000) }
        assertEquals(firstInAll, of.marks())
        val out = of.compared(Compared.App(app, null, out = true))
        assertEquals(listOf(0, 0, true, false), listOf(out.marks, out.own, out.out, out.markable))
        assertEquals(setOf<Long?>(null), out.since!!.toSet())
    }

    /** Another list drops the numbers of the kinds that it changes, for every app and both stretches, and learns them anew from the next day on; the others stay. */
    @Test
    fun anotherListBeginsTheKindsItChangesAnew() {
        val changed = lists.toMutableList().also { it[LOCATION - 1] = 99; it[OFF_LIST - 1] = 98 }
        val sending: Seen.() -> Unit = {
            app(app).background = ten(ANALYTICS to 20_000, LOCATION to 20_000, OFF_LIST to 300_000)
            sent(400_000, LOCATION, uid = 10_124)
        }
        val before = learned(35, on = sending)
        val after = before.next(lists = changed, on = sending)
        assertEquals("on the first list there is no mark", 0, before.next(on = sending).marks())
        val today = after.compared(Compared.App(app, null))
        assertEquals("nor by the other", 0, today.marks)
        assertEquals(listOf(300_000L, 20_000L, 0L, 0L), listOf(TOTAL, ANALYTICS, LOCATION, OFF_LIST).map { today.beside[it].most })
        assertEquals(listOf<Long?>(0, 0, null, null), listOf(TOTAL, ANALYTICS, LOCATION, OFF_LIST).map { today.since!![it] })
        assertEquals("every app's", 0L, after.compared(Compared.App(10_124, null)).beside[LOCATION].most)
        assertEquals("the day of the change", 36L, today.relisted)
        // Seven whole days after it, by numbers that are of those days alone.
        fun quiet(days: Int) = (1..days).fold(after) { of, _ -> of.next(lists = changed) }.next(lists = changed, on = sending)
        assertEquals(0 to 36L, quiet(6).let { it.marks() and SendMarks.first(LOCATION) to it.compared(Compared.App(app, null)).relisted })
        val told = quiet(7).compared(Compared.App(app, null))
        assertEquals(listOf(SendMarks.first(LOCATION), 0L, 37L), listOf(told.marks and SendMarks.first(LOCATION), told.beside[LOCATION].most, told.since!![LOCATION]))
        assertNull(quiet(7).compared(Compared.App(app, null)).relisted)
        assertEquals("no list was read", before.with(emptyList(), 35, null), before)
    }

    /** A clock set back by a day changes no day; by more than one, today ends as it is, counts for nothing, and no date is after the day that begins. */
    @Test
    fun theClockGoesBack() {
        val of = learned(20).with(listOf(Seen(20).sent(9)), 20, lists)
        assertEquals(of, of.with(emptyList(), 19, lists))
        val back = of.with(emptyList(), 8, lists)
        assertEquals(Triple(8L, 20, 0L) to false, Triple(back.today, back.learned, back.first) to back.counts)
        assertEquals(9L, back.compared(Compared.App(app, null)).beside[TOTAL].most)
        val far = Baseline.begin(20_000, lists).with(emptyList(), 100, lists)
        assertEquals(listOf(100L, 100L), listOf(far.today, far.first))
        assertTrue(far.kinds.all { it.first == 100L })
        // What was seen on days that the clock no longer knows joins the most, and makes no day.
        val ahead = of.with(listOf(Seen(700, 6).sent(77)), 21, lists)
        assertEquals(Triple(21L, 21, 77L), Triple(ahead.today, ahead.learned, ahead.compared(Compared.App(app, null)).beside[TOTAL].most))
    }

    /** What comes late of a day that is over joins the most of its own stretch, as it is, and counts no day again. */
    @Test
    fun whatComesLateJoinsTheMost() {
        val of = learned(30)
        assertEquals(30 to 30L, of.next().before?.counted to of.next().now.first)
        val late = of.next().with(listOf(Seen(29, 6).sent(5), Seen(31, 6).sent(6)), 31, lists)
        assertEquals(listOf(ten(OFF_LIST to 5L), null, ten(OFF_LIST to 6L)), listOf(late.before?.most?.get(app), late.now.most[app], late.sent[app]))
        assertEquals(31, late.learned)
        assertEquals(ten(OFF_LIST to 5L), learned(20).with(listOf(Seen(3).sent(5)), 20, lists).now.most[app])
    }

    /** Each day that ends is told once, with all it had and before it is among the days that it would be compared with. */
    @Test
    fun aDayThatEndsIsTold() {
        val ended = ArrayList<Baseline>()
        learned(9).with(listOf(Seen(10, 6).sent(200_000), Seen(12, 6).sent(300_000)), 13, lists, ended::add)
        assertEquals(listOf(9L, 10L, 12L), ended.map { it.today })
        assertEquals("the second beside the first", listOf(0, firstInAll, 0), ended.map { it.marks() })
        assertEquals(listOf(9, 10, 11), ended.map { it.learned })
    }

    /** An app's numbers go with the app, wherever they are. */
    @Test
    fun anAppsNumbersGoWithIt() {
        val of = learned(35) { sent(5); sent(6, uid = 10_124); app(10_125).returned = true }
        assertEquals(setOf(app, 10_124, 10_125), of.apps)
        assertEquals(setOf(10_124), of.without { it != 10_124 }.apps)
        assertEquals(6L, of.without { it != 10_124 }.compared(Compared.App(10_124, null)).beside[TOTAL].most)
    }

    /** The apps marked, each beside its most; not asked of an app that sent nothing in the background, and none while today does not count. */
    @Test
    fun theMarkedAreThoseOfToday() {
        val asked = ArrayList<Int>()
        val of = learned(9) { sent(900_000, uid = 10_124) }.next { sent(200_000); sent(900_000, uid = 10_124); app(10_125).blocked = true }
        val marked = of.marked({ uid -> Compared.App(uid, null).also { asked += uid } })
        assertEquals(setOf(app), marked.keys)
        assertEquals(listOf(app, 10_124), asked.sorted())
        assertEquals("by stricter amounts", emptySet<Int>(), of.marked({ Compared.App(it, null) }, MadeUpDays.SETS[2]).keys)
        assertEquals(emptyMap<Int, Compared>(), learned(9).next(counts = false) { sent(200_000) }.marked({ error("asked") }))
    }

    private val whole = Baseline(
        Stretch(20_000, 12, mapOf(app to ten(ANALYTICS to 240_000), 10_124 to ten(OFF_LIST to Long.MAX_VALUE))),
        Stretch(19_960, 30, mapOf(app to List(SendMarks.NUMBERS) { it + 1L })),
        20_014, 6, mapOf(app to ten(LOCATION to 7)), List(Baseline.KINDS) { Kind(-it.toLong(), 20_000L + it, minOf(it, 7)) },
        mapOf(app to Held(0, Baseline.TODAY), 10_125 to Held(7, 0)), mapOf(app to ten(ANALYTICS to 9), 10_126 to ten(OFF_LIST to 3)),
    )
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** Written and read by one fixture, made by a separate program (`baseline.hex`), so that what one version of the app sealed is read by the next, or not at all. */
    @Test
    fun theFixtureIsWrittenAndReadBack() {
        val fixture = checkNotNull(javaClass.getResource("baseline.hex")) { "baseline.hex is missing" }.readText().lines().filterNot { it.startsWith("#") || it.isBlank() }
        val all = listOf(whole, Baseline.begin(20_449, lists))
        assertEquals(fixture, all.map { hex(it.bytes()) })
        val bytes = fixture.map { line -> line.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
        assertEquals(all, bytes.map(Baseline::parse))
        for (of in bytes) {
            for (size in 0 until of.size) assertNull("$size", Baseline.parse(of.copyOf(size)))
            assertNull("a byte over", Baseline.parse(of + 0))
            assertNull("another version", Baseline.parse(of.copyOf().also { it[0] = 1 }))
        }
        val first = bytes[0]
        fun with(at: Int, code: Int) = Baseline.parse(first.copyOf().also { it[at] = code.toByte() })
        assertNull("more hours than a day needs", with(9, 7))
        assertNull("neither yes nor no", with(19, 2))
        assertNull("more days than a stretch has", with(18, 31))
        assertNull("more than a comparison needs", with(1 + 8 + 1 + 9 + 1 + 9 + 16, 8))
        val apps = 1 + 8 + 1 + 9 + 1 + 9 + 9 * 17
        assertNull("more apps than bytes", with(apps + 3, 0x7f))
        assertNull("a UID below nought", with(apps + 7, 0x80))
        assertNull("held for longer than it can be", with(apps + 8, 8))
        assertNull("a number there is no place for", with(apps + 15, 0x01))
        assertNull("a number below nought", with(apps + 25, 0x80))
    }

    /**
     * What the file holds, whole (ADR 0061, decision 4): at most ten numbers an app for each stretch, ten for today and ten for what may have been today, and one more for a hold
     * while it lasts; how many of today's hours count, no further than six; the dates of the stretches, of today and of a kind's learning, all of them days; and no time, destination or name.
     */
    @Test
    fun theFileHasAPlaceForNothingElse() {
        fun fields(of: Class<*>) = of.declaredFields.map { it.name }.filterNot { it.startsWith("$") || it == "Companion" || it[0].isUpperCase() }.toSet()
        assertEquals(setOf("now", "before", "today", "hours", "sent", "kinds", "held", "maybe"), fields(Baseline::class.java))
        assertEquals(setOf("first", "counted", "most"), fields(Stretch::class.java))
        assertEquals(setOf("list", "first", "learned"), fields(Kind::class.java))
        assertEquals(setOf("all", "kinds"), fields(Held::class.java))
        val phone = Baseline.begin(0, lists).bytes().size
        val full = List(SendMarks.NUMBERS) { 1L }
        val most = Baseline(Stretch(0, 1, mapOf(app to full)), Stretch(0, 30, mapOf(app to full)), 0, 6, mapOf(app to full), lists.map { Kind(it, 0, 0) }, mapOf(app to Held(7, 8)), mapOf(app to full))
        assertEquals("the older stretch's date and count, and of the app its UID, its hold and forty numbers", phone + 9 + 4 + 2 + 8 + 40 * 8, most.bytes().size)
        for (wrong in listOf<List<Long>>(listOf(-1), listOf(0, -5))) assertTrue(runCatching { most.copy(sent = mapOf(app to wrong)).bytes() }.isFailure)
        assertTrue(runCatching { most.copy(sent = mapOf(-1 to full)).bytes() }.isFailure)
    }
}
