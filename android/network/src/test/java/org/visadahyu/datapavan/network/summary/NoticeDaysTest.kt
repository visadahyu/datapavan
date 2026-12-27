package org.visadahyu.datapavan.network.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bound that each phone holds for the marks in the opt-in notice (the maintainer, 2026-12-27; the research lane's F1 plan, "The yes, by the design and not by the sample"). */
class NoticeDaysTest {
    private val app = 10_123

    /** A phone long past its 30 days, brought through [marked]: by day, the apps with a mark. With it, on which days the notice counted which. */
    private fun through(marked: Map<Long, Set<Int>>, last: Long = marked.keys.max(), learned: Int = NoticeDays.LEARNED, from: NoticeDays = NoticeDays(until = -1)): Pair<NoticeDays, Map<Long, Set<Int>>> {
        var of = from
        val counted = LinkedHashMap<Long, Set<Int>>()
        for (day in (marked.keys.minOrNull() ?: last)..last) {
            val (next, told) = of.with(day, marked[day].orEmpty(), learned)
            of = next
            if (told.isNotEmpty()) counted[day] = told
        }
        return of to counted
    }

    private fun days(vararg days: Long, uid: Int = app) = days.associateWith { setOf(uid) }

    /** An app counts on three days, and on the fourth of the 28 no more; when the first of the three is 28 days ago it still does not, and a day later it does again. */
    @Test
    fun anAppMarkedOnThreeDaysIsLeftOut() {
        assertEquals(setOf(1L, 2L, 3L), through(days(1, 2, 3, 4)).second.keys)
        assertEquals("the first is 28 days ago", setOf(1L, 2L, 3L), through(days(1, 2, 3, 29)).second.keys)
        assertEquals("29 days", setOf(1L, 2L, 3L, 30L), through(days(1, 2, 3, 30)).second.keys)
        // Days on which it is not counted are marks all the same: one marked every day stays out for as long as it goes on.
        assertEquals(setOf(1L, 2L, 3L), through((1L..100).associateWith { setOf(app) }).second.keys)
        assertEquals("three quiet weeks are not enough", setOf(1L, 2L, 3L), through((1L..40).associateWith { setOf(app) } + days(61)).second.keys)
        assertTrue("once two alone are left", 67L in through((1L..40).associateWith { setOf(app) } + days(67)).second)
        assertFalse(66L in through((1L..40).associateWith { setOf(app) } + days(66)).second)
    }

    /** The phone's own bound: with counted marks on four of the last 28 days a fifth is told, and after it none, until enough days have passed. */
    @Test
    fun aPhoneWithMarksOnMoreThanFourDaysStops() {
        // Each day another app, so that no app's own rule is met.
        fun each(vararg days: Long) = days.associateWith { setOf(it.toInt() + 10_000) }
        val five = through(each(1, 2, 3, 4, 5, 6))
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L), five.second.keys)
        assertEquals(listOf(false, true), listOf(through(each(1, 2, 3, 4)).first.stopped(5), through(each(1, 2, 3, 4, 5)).first.stopped(6)))
        assertEquals("the fifth day, looked at again", false, through(each(1, 2, 3, 4, 5)).first.stopped(5))
        assertEquals("the first is 28 days ago", false, 29L in through(each(1, 2, 3, 4, 5, 29)).second)
        assertEquals("29 days", true, 30L in through(each(1, 2, 3, 4, 5, 30)).second)
        // A mark that came while it was stopped counts for how long it stays so.
        assertEquals(false to true, through(each(1, 2, 3, 4, 5, 6, 30)).second.let { (30L in it) } to through(each(1, 2, 3, 4, 5, 6, 31)).second.let { 31L in it })
    }

    /** The app's rule comes first: one that is marked every day is left out after three, and the others go on being told. */
    @Test
    fun aNoisyAppDoesNotSilenceTheOthers() {
        val marked = (1L..60).associateWith { day -> setOfNotNull(app, 10_200.takeIf { day == 20L }, 10_201.takeIf { day == 40L }) }
        val (phone, counted) = through(marked)
        assertEquals(mapOf(1L to setOf(app), 2L to setOf(app), 3L to setOf(app), 20L to setOf(10_200), 40L to setOf(10_201)), counted)
        assertFalse(phone.stopped(61))
    }

    /** No mark is counted before 30 days that count, nor adds to the phone's; an app's marks of before are marks. */
    @Test
    fun nothingIsCountedBeforeThirtyDaysThatCount() {
        assertEquals(emptyMap<Long, Set<Int>>(), through(days(1), learned = 29).second)
        assertEquals(setOf(1L), through(days(1), learned = 30).second.keys)
        val (before, _) = through((1L..10).associateWith { setOf(it.toInt() + 10_000, app) }, learned = 29)
        assertEquals(emptyList<Long>(), before.counted)
        assertEquals("the noisy one alone", mapOf(11L to setOf(10_300)), through(mapOf(11L to setOf(app, 10_300)), from = before).second)
    }

    /** The day under way is looked at again and again, and each time says the same; what it adds to is the days before it alone. */
    @Test
    fun theSameDayAgainSaysTheSame() {
        for (marks in listOf(days(1, 2, 3), days(1, 2, 3, 4), days(1, 2, 3, 4, 5, 6))) {
            val last = marks.keys.max()
            val (phone, counted) = through(marks)
            val again = phone.with(last, setOf(app), NoticeDays.LEARNED)
            assertEquals("$last", phone to counted[last].orEmpty(), again)
        }
        val each = through((1L..6).associateWith { setOf(it.toInt() + 10_000) }).first
        assertEquals(each to emptySet<Int>(), each.with(6, setOf(10_006), NoticeDays.LEARNED))
    }

    /** Marked at random, for a year: as the rules counted by all the days say it, which is how the research lane's program counts (`f1-sim.py`, `own_bound`). */
    @Test
    fun itIsTheRuleByAllTheDays() {
        val random = java.util.Random(27)
        repeat(30) { phone ->
            val rates = List(6) { random.nextInt(40) / 100.0 }
            val marks = List(rates.size) { at -> (0L until 365).filter { random.nextDouble() < rates[at] }.toSet() }
            val counted = (0L until 365).map { day -> marks.indices.filter { at -> day in marks[at] && marks[at].count { it in day - 28 until day } < 3 }.toSet() }
            val told = (0 until 365).associate { day -> day.toLong() to if ((maxOf(0, day - 28) until day).count { counted[it].isNotEmpty() } <= 4) counted[day] else emptySet() }.filterValues { it.isNotEmpty() }
            assertEquals("phone $phone", told, through((0L until 365).associateWith { day -> marks.indices.filter { day in marks[it] }.toSet() }).second)
        }
    }

    /** What is kept: of an app the last four days with a mark, of the phone the last six with a counted one, none older than the 28 days, and nothing of an app with none. */
    @Test
    fun noMoreIsKeptThanTheRulesNeed() {
        val phone = through((1L..100).associateWith { setOf(app) } + mapOf(80L to setOf(app, 10_200), 60L to setOf(app, 10_201))).first
        assertEquals(mapOf(app to listOf(97L, 98L, 99L, 100L), 10_200 to listOf(80L)), phone.marked)
        assertEquals(listOf(80L), phone.counted)
        val each = through((1L..20).associateWith { setOf(it.toInt() + 10_000) }).first
        assertEquals((15L..20).toList(), each.counted)
        assertEquals("a quiet month", NoticeDays(until = -1), through(days(1, 2, 3), last = 40).first)
        assertEquals(setOf(10_200), phone.without { it == app }.marked.keys)
        assertEquals(setOf("marked", "counted", "until", "learned"), NoticeDays::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") || it == "Companion" || it[0].isUpperCase() }.toSet())
    }

    /** Without the days before one: nothing is left once none of them is of it or after it, the last day looked at among them. */
    @Test
    fun oldDaysGoByThemselves() {
        val of = NoticeDays(mapOf(app to listOf(70L, 80), 10_200 to listOf(70L)), listOf(70L, 80), until = 81, learned = 30)
        assertEquals(of, of.since(70))
        assertEquals(NoticeDays(mapOf(app to listOf(80L)), listOf(80L), 81, 30), of.since(71))
        assertEquals("how many days were learned stays while it looks on", NoticeDays(until = 81, learned = 30), of.since(81))
        assertNull(of.since(82))
        assertEquals("the day after the last that was looked at", listOf(82L), of.copy(marked = mapOf(app to listOf(82L))).since(82)?.marked?.get(app))
    }

    /** Read as it was written, and nothing else is read. */
    @Test
    fun itIsReadAsItWasWritten() {
        val of = NoticeDays(mapOf(app to listOf(20_440L, 20_449), 10_200 to listOf(20_430L)), listOf(20_430L, 20_440), 20_448, 30)
        assertEquals(of, NoticeDays.parse(of.bytes()))
        assertEquals(1 + 8 + 1 + (1 + 2 * 8) + 4 + (4 + 1 + 2 * 8) + (4 + 1 + 8), of.bytes().size)
        val bytes = of.bytes()
        for (size in 0 until bytes.size) assertNull("$size", NoticeDays.parse(bytes.copyOf(size)))
        assertNull(NoticeDays.parse(bytes + 0))
        fun with(at: Int, code: Int) = NoticeDays.parse(bytes.copyOf().also { it[at] = code.toByte() })
        assertNull("another version", with(0, 2))
        assertNull("more days learned than are asked for", with(9, 31))
        assertNull("more days than are kept", with(10, 7))
        assertNull("not in their order", with(11, 0xff))
        assertNull("an app with no day", NoticeDays.parse(NoticeDays(mapOf(app to emptyList()), emptyList(), 1).bytes()))
        assertNull("five days of an app", NoticeDays.parse(NoticeDays(mapOf(app to listOf(1L, 2, 3, 4, 5)), emptyList(), 1).bytes()))
    }
}
