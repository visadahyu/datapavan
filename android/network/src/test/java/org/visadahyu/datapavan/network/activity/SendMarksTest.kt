package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.activity.SendMarks.Past
import org.visadahyu.datapavan.network.activity.SendMarks.S1
import org.visadahyu.datapavan.network.activity.SendMarks.Values
import org.visadahyu.datapavan.network.log.DayRecord

/**
 * The rules of the marks (ADR 0061, decision 4) at each of their edges, on fixed cases, and against the marks that a second program,
 * in Python, made of made-up apps' days ([MadeUpDays]). The research lane's test of the same file, with its two stricter sets.
 */
class SendMarksTest {
    private fun day(place: Int, bytes: Long) = LongArray(SendMarks.NUMBERS).also { it[place] = bytes }

    private fun judged(place: Int, today: Long, most: Long, values: Values) = SendMarks.judge(day(place, today), day(place, most), 0, values)

    /** One byte on each side of every amount, for every number and set. */
    @Test
    fun eachAmountMarksFromItsOwnByte() {
        for (v in MadeUpDays.SETS) for (place in 0 until SendMarks.NUMBERS) {
            val at = "${v.name}, number $place: "
            val least = v.first(place)
            val large = 100_000_000L
            assertEquals(at + "a first send a byte short", 0, judged(place, least - 1, 0, v))
            assertEquals(at + "a first send of the least amount", SendMarks.first(place), judged(place, least, 0, v))
            assertEquals(at + "nothing sent", 0, judged(place, 0, 0, v))
            assertEquals(at + "exactly the margin", 0, judged(place, v.margin * large, large, v))
            assertEquals(at + "a byte more than the margin", SendMarks.above(place), judged(place, v.margin * large + 1, large, v))
            assertEquals(at + "a byte short of the amount above", 0, judged(place, least + v.aboveLeast - 1, least, v))
            assertEquals(at + "the amount above, where the margin allows it", if (v.aboveLeast >= (v.margin - 1) * least + 1) SendMarks.above(place) else 0, judged(place, least + v.aboveLeast, least, v))
            assertEquals(at + "the largest numbers do not run over", 0, judged(place, Long.MAX_VALUE, Long.MAX_VALUE / 2 + 1, v))
            assertEquals(at + "a day that reaches the amount after a smaller one", if (v.repair && SendMarks.tracker(place)) SendMarks.first(place) else 0, judged(place, least, 1, v))
            assertEquals(at + "held back", 0, SendMarks.judge(day(place, large), LongArray(SendMarks.NUMBERS), SendMarks.ALL_HELD, v))
            assertEquals(at + "held back alone", 0, SendMarks.judge(day(place, large), LongArray(SendMarks.NUMBERS), 1 shl place, v))
            val kinds = SendMarks.judge(day(place, large), LongArray(SendMarks.NUMBERS), SendMarks.KINDS_HELD, v)
            assertEquals(at + "the kinds held back leave the total", if (place == SendMarks.TOTAL) SendMarks.first(place) else 0, kinds)
        }
    }

    /** The amounts, the days and the hours that the page and the ADR name. */
    @Test
    fun theNumbersAreTheAdrs() {
        assertEquals(listOf(10_000L, 100_000L, 100_000L, 100_000L), listOf(SendMarks.ANALYTICS, SendMarks.TOTAL, SendMarks.SAME_COMPANY, SendMarks.OFF_LIST).map { S1.first(it) })
        assertEquals(2 to 1_000_000L, S1.margin to S1.aboveLeast)
        assertEquals(listOf(7, 7, 30, 6), listOf(SendMarks.DAYS_TO_COMPARE, SendMarks.DAYS_HELD, SendMarks.LOG_DAYS, SendMarks.HOURS_TO_COUNT))
    }

    /** The places are those of the log's days, by which the page tells the kinds apart. */
    @Test
    fun thePlacesAreTheLogs() {
        assertEquals(DayRecord.NUMBERS, SendMarks.NUMBERS)
        assertEquals(DayCounter.TOTAL to DayCounter.OFF_LIST, SendMarks.TOTAL to SendMarks.OFF_LIST)
        val places = mapOf(
            Kind.ANALYTICS to SendMarks.ANALYTICS, Kind.ADVERTISEMENT to SendMarks.ADVERTISEMENT, Kind.PROFILING to SendMarks.PROFILING,
            Kind.IDENTIFICATION to SendMarks.IDENTIFICATION, Kind.LOCATION to SendMarks.LOCATION, Kind.CRASH_REPORTING to SendMarks.CRASH_REPORTING,
            Kind.LEFT_OPEN to SendMarks.NO_STATED_KIND, Kind.SAME_COMPANY to SendMarks.SAME_COMPANY, Kind.OTHER to SendMarks.OFF_LIST, Kind.NO_NAME to SendMarks.OFF_LIST,
        )
        assertEquals(places, Kind.entries.associateWith { DayCounter.numberOf(it) })
        val trackers = Kind.entries.filter { SendMarks.tracker(DayCounter.numberOf(it)) }
        assertEquals("the least amount of a tracker is for the seven kinds of one", Kind.entries - Kind.SAME_COMPANY - Kind.OTHER - Kind.NO_NAME, trackers)
    }

    /** The app's own bound: that amount has no mark in all, and a byte more has. */
    @Test
    fun theBoundIsTheLargestAmountWithNoMark() {
        for (v in MadeUpDays.SETS) for (most in longArrayOf(0, 1, 99_999, 999_999, 1_000_000, 1_000_001, 21_500_000, 5_000_000_000)) {
            val bound = SendMarks.bound(most, v)
            assertEquals("${v.name}, $most", 0, judged(SendMarks.TOTAL, bound, most, v))
            assertTrue("${v.name}, $most", judged(SendMarks.TOTAL, bound + 1, most, v) != 0)
        }
    }

    /** The total says what the last number would say again; a kind's own mark stays. */
    @Test
    fun theTotalAboveItsMostLeavesOutTheLastNumbers() {
        val today = day(SendMarks.TOTAL, 9_000_000).also { it[SendMarks.OFF_LIST] = 6_000_000 }.also { it[SendMarks.LOCATION] = 3_000_000 }
        val most = day(SendMarks.TOTAL, 300_000).also { it[SendMarks.OFF_LIST] = 200_000 }.also { it[SendMarks.LOCATION] = 100_000 }
        assertEquals(SendMarks.above(SendMarks.TOTAL) or SendMarks.above(SendMarks.LOCATION), SendMarks.judge(today, most, 0, S1))
        today[SendMarks.TOTAL] = 0
        assertEquals(SendMarks.above(SendMarks.OFF_LIST) or SendMarks.above(SendMarks.LOCATION), SendMarks.judge(today, most, 0, S1))
    }

    /** What an app does from day 40 on to one kind of tracker, beside 50 MB a day elsewhere; the days marked. */
    @Test
    fun aTrackerIsMarkedOnTheDayThatReachesTheAmount() {
        val kb = 1_000L
        for ((marked, sent) in listOf(
            listOf(41) to listOf(9 * kb, 900 * kb),
            listOf(41) to listOf(2 * kb, 38 * kb, 0L),
            listOf(41) to listOf(6 * kb, 11 * kb, 900 * kb),
            listOf(48) to List(8) { kb } + (900 * kb),
            listOf(40) to listOf(11 * kb, 900 * kb),
            emptyList<Int>() to listOf(9_900L),
        )) {
            val days = Array<LongArray?>(84) { at ->
                SendMarks.totalAlone(50_000_000).also {
                    it[SendMarks.OFF_LIST] = 50_000_000
                    if (at >= 40) it[SendMarks.ANALYTICS] = sent[minOf(at - 40, sent.size - 1)]
                }
            }
            for (past in Past.values()) assertEquals("$sent, $past", marked, MadeUpDays.marked(SendMarks.overDays(days, BooleanArray(84) { true }, -1, past, S1)))
        }
    }

    /** One very large day: the log forgets it after 29 days, the baseline when the stretch after its own ends. */
    @Test
    fun aHugeDayIsForgotten() {
        fun marked(day: Int, past: Past): List<Int> {
            val days = Array<LongArray?>(91) { SendMarks.totalAlone(if (it == 35) 1_000_000_000 else if (it == day) 50_000_000 else 100_000) }
            return MadeUpDays.marked(SendMarks.overDays(days, BooleanArray(91) { true }, -1, past, S1))
        }
        assertEquals(listOf(listOf(35), listOf(35, 65)), listOf(64, 65).map { marked(it, Past.LOG) })
        assertEquals(listOf(listOf(35), listOf(35, 90)), listOf(89, 90).map { marked(it, Past.BASELINE) })
    }

    /** Judged by one amount and remembered by another: a larger past takes a mark away. */
    @Test
    fun aDayCanBeRememberedByMoreThanItIsJudgedBy() {
        val little = Array<LongArray?>(10) { SendMarks.totalAlone(if (it == 9) 2_500_000 else 1_000_000) }
        val much = Array<LongArray?>(10) { SendMarks.totalAlone(if (it == 9) 2_500_000 else 1_400_000) }
        val counts = BooleanArray(10) { true }
        assertEquals(listOf(9), MadeUpDays.marked(SendMarks.overDays(little, little, counts, -1, Past.LOG, S1)))
        assertEquals(emptyList<Int>(), MadeUpDays.marked(SendMarks.overDays(little, much, counts, -1, Past.LOG, S1)))
    }

    /** Every made-up app: the days marked are the file's, by each set and past, and a stricter set marks nothing that the looser one does not. */
    @Test
    fun theMadeUpAppsAreMarkedAsTheSecondProgramMarksThem() {
        val apps = MadeUpDays.read()
        assertEquals("apps in the file", 24, apps.size)
        var marks = 0
        for (app in apps) for ((set, by) in app.marks) {
            val (values, past) = set
            val got = SendMarks.overDays(app.days, app.counts, app.installed, past, values)
            assertEquals("app ${app.number}, ${values.name}, $past", by, MadeUpDays.marked(got))
            marks += by.size
            val looser = MadeUpDays.SETS.getOrNull(MadeUpDays.SETS.indexOf(values) - 1) ?: continue
            val all = SendMarks.overDays(app.days, app.counts, app.installed, past, looser)
            assertTrue("app ${app.number}: ${values.name} marks what ${looser.name} does not", by.all { all[it] != 0 })
        }
        assertEquals("marks in the file", 65, marks)
    }
}
