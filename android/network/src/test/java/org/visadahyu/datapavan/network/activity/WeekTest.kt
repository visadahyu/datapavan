package org.visadahyu.datapavan.network.activity

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.SendMarks.ADVERTISEMENT
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.OFF_LIST
import org.visadahyu.datapavan.network.activity.SendMarks.PROFILING
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.DayRecord.State

/** The last seven days (ADR 0069): each case of the draft's audit of 2026-12-30 that the first draft got wrong, and the words' order. */
class WeekTest {
    private val today = 100L
    private val app = 10_123
    private val other = 10_124

    /** Thirty days in the making, each with [hours] and nothing sent until a test says more. */
    private inner class Days(val hours: (Long) -> Int = { 24 }) {
        private val sent = HashMap<Pair<Long, Int?>, LongArray>()
        private val maybe = HashMap<Pair<Long, Int?>, LongArray>()
        private val blocked = HashMap<Pair<Long, Int?>, Set<String>>()
        private val leftOut = HashMap<Pair<Long, Int?>, Long>()

        /** [bytes] in all, counted under each of [places]: a tracker of two kinds is in both. */
        fun send(day: Long, bytes: Long, vararg places: Int = intArrayOf(OFF_LIST), state: State = State.BACKGROUND, uid: Int? = app) = also {
            val of = sent.getOrPut(day to uid) { LongArray(DayRecord.ALL) }
            for (place in places.toSet() + TOTAL) of[state.ordinal * DayRecord.NUMBERS + place] += bytes
        }

        fun maybe(day: Long, bytes: Long, place: Int, uid: Int? = app) = also { maybe.getOrPut(day to uid) { LongArray(DayRecord.NUMBERS) }[place] += bytes }
        fun block(day: Long, sdk: String, uid: Int? = app) = also { blocked[day to uid] = setOf(sdk) }
        fun leaveOut(day: Long, bytes: Long, uid: Int? = app) = also { leftOut[day to uid] = bytes }

        fun held(): Map<Long, HeldDay> = (today - 29..today).associateWith { day ->
            val uids = (sent.keys + maybe.keys + blocked.keys + leftOut.keys).filter { it.first == day }.map { it.second }.toSet()
            HeldDay(day, DayRecord.Sums("", hours(day), emptySet(), uids.associateWith { uid ->
                val key = day to uid
                DayRecord.App((sent[key] ?: LongArray(DayRecord.ALL)).toList(), leftOut[key] ?: 0, blocked[key].orEmpty(), (maybe[key] ?: LongArray(DayRecord.NUMBERS)).toList())
            }))
        }
    }

    private fun week(
        days: Days, installed: (Int) -> Long? = { 0 }, updated: Long? = null, tools: Set<Int> = emptySet(), browsers: Set<Int> = emptySet(),
    ) = Week.of(today, days.held(), 168, { Compared.App(it, installed(it), updated, carries = it in tools) }, { it in browsers })

    /** What an app sends while its notification can show is sent while nobody uses it: a recorder, a photo backup, a messenger. */
    @Test
    fun anAppWithANotificationStandsInTheList() {
        val week = week(Days().send(today - 2, 4_000_000, state = State.NOTIFICATION).send(today - 3, 1_000_000, state = State.NOTIFICATION))
        val of = week.apps.single()
        assertNull(of.background)
        assertEquals(Week.In(5_000_000, 2, listOf(OFF_LIST to 2)), of.notification)
        assertEquals(listOf(WeekSay(R.plurals.week_notification, 2, 5_000_000), WeekSay(R.plurals.week_to, 2, kind = R.string.week_kind_off)), WeekRows.says(of))
        assertEquals(today - 2, of.last)
    }

    /** One that sent only while in use, or with no state told, is not in the list, and that there is one is said. */
    @Test
    fun whoIsNotInTheListIsCounted() {
        val week = week(Days().send(today - 1, 9, state = State.IN_USE).send(today - 1, 7, state = State.NONE, uid = other).send(today - 1, 5, state = State.NONE, uid = null))
        assertEquals(emptyList<Week.Sent>(), week.apps)
        assertEquals(2, week.more)
        assertEquals("of an app, and of none", 7L to 5L, week.noState to week.unnamed)
    }

    /** Not today, nor the eighth day; and what each state's bytes add up to is what the app's page has for the same days. */
    @Test
    fun theSevenDaysThatAreOverAndNoOther() {
        val days = Days()
        for (ago in 0L..9L) days.send(today - ago, 1L shl ago.toInt(), ANALYTICS)
        val of = week(days).apps.single()
        val held = days.held()
        assertEquals((1L..7L).sumOf { 1L shl it.toInt() }, of.background?.bytes)
        assertEquals((1L..7L).sumOf { Compared.of(today - it, today, held, Compared.App(app, 0)).beside[TOTAL].sent }, of.background?.bytes)
        assertEquals(7, of.background?.days)
        assertEquals(today - 7, week(days).first)
    }

    /** Hours are added up as they are, and a day of six is not a whole one. */
    @Test
    fun theHoursThatWereSeen() {
        assertEquals(7 * 6, week(Days(hours = { 6 })).hours)
        assertEquals("three days off", 4 * 24, week(Days(hours = { if (it >= today - 3) 0 else 24 })).hours)
        assertEquals("never more than there are", 168, week(Days(hours = { 25 })).hours)
    }

    /** A tracker of two kinds counts under each: the days of each are told, and the bytes once. */
    @Test
    fun aTrackerOfTwoKindsIsNotAddedTwice() {
        val of = week(Days().send(today - 1, 300_000, ANALYTICS, ADVERTISEMENT)).apps.single()
        assertEquals(Week.In(300_000, 1, listOf(ANALYTICS to 1, ADVERTISEMENT to 1)), of.background)
        assertEquals("one size in all it says", 1, WeekRows.says(of).count { it.size != null })
    }

    /** What only may have gone to a kind is told as that, and not where the app is known to have sent to it. */
    @Test
    fun whatMayHaveGoneToAKindIsSaidSo() {
        val of = week(Days().send(today - 1, 10, ANALYTICS).maybe(today - 1, 10, ANALYTICS).maybe(today - 2, 10, PROFILING).maybe(today - 2, 10, OFF_LIST)).apps.single()
        assertEquals(listOf(PROFILING), of.may)
        assertTrue(WeekSay(R.string.week_may, kind = R.string.week_kind_profiling) in WeekRows.says(of))
    }

    /** Browsers and tools send what websites and other apps ask for: neither stands among the apps. */
    @Test
    fun browsersAndToolsStandApart() {
        val days = Days().send(today - 1, 10, ANALYTICS).send(today - 1, 10, uid = other).send(today - 1, 10, uid = 10_125)
        val week = week(days, tools = setOf(app), browsers = setOf(other))
        assertEquals(listOf(10_125), week.apps.map { it.uid })
        assertEquals(listOf(other), week.browsers.map { it.uid })
        assertEquals(setOf(app), week.tools)
        assertEquals(0, week.more)
    }

    /** What a spying app put on the phone this week looks like: one server on no list, little sent. It is told as new, whatever it reached. */
    @Test
    fun anAppInstalledInTheseDaysIsNew() {
        val days = Days().send(today - 4, 3_000).send(today - 6, 77_000).send(today - 1, 5, state = State.NONE, uid = other).send(today - 1, 5, state = State.IN_USE, uid = 10_125)
        val week = week(days, installed = { today - 5 })
        assertEquals(setOf(Week.New(app, today - 5, listed = true, last = today - 4), Week.New(other, today - 5, listed = false, last = today - 1)), week.installed.toSet())
        assertEquals("what an earlier app with its number sent is not its own", 3_000L, week.apps.single().background?.bytes)
        assertEquals("one that sent only in use is among the others", 1, week.more)
        assertEquals("installed long ago", emptyList<Week.New>(), week(days, installed = { today - 8 }).installed)
    }

    /** What is new is what the app's own page marks on that day, by one rule. */
    @Test
    fun aDayIsNewWhereTheAppsPageMarksIt() {
        val days = Days()
        for (ago in 1L..20L) days.send(today - ago, if (ago == 3L) 50_000_000 else 10_000)
        val week = week(days)
        assertEquals(listOf(Week.Mark(app, today - 3)), week.marked)
        assertTrue(Compared.of(today - 3, today, days.held(), Compared.App(app, 0)).marks != 0)
        assertEquals("a tool's days are never marked", emptyList<Week.Mark>(), week(days, tools = setOf(app)).marked)
    }

    /** A pause of tracker blocking lets through what was held back all along: no news of the app. */
    @Test
    fun aPauseOfBlockingMakesNothingNew() {
        fun days(blocked: Boolean) = Days().apply {
            for (ago in 1L..20L) {
                send(today - ago, 200_000)
                if (blocked && ago > 2) block(today - ago, "a:b")
            }
            send(today - 2, 90_000, ANALYTICS)
        }
        assertEquals(listOf(Week.Mark(app, today - 2)), week(days(blocked = false)).marked)
        assertEquals(emptyList<Week.Mark>(), week(days(blocked = true)).marked)
        assertTrue(WeekSay(R.string.week_blocked) in WeekRows.says(week(days(blocked = true)).apps.single()))
    }

    @Test
    fun whatWasNotKeptAndWhenItWasUpdated() {
        val week = week(Days().send(today - 1, 10, TOTAL).leaveOut(today - 1, 10), updated = today - 2)
        assertEquals(setOf(app), week.notKept)
        assertEquals(listOf(R.plurals.week_background, R.string.week_left_out, R.string.past_updated), WeekRows.says(week.apps.single()).map { it.words })
        assertNull("an update before the week", week(Days().send(today - 1, 10), updated = today - 9).apps.single().updated)
    }

    /** No order by what was sent: the alphabet's, whatever the sizes. */
    @Test
    fun theOrderIsTheAlphabets() {
        val names = mapOf(1 to "zebra", 2 to "Apple", 3 to "éclair", 4 to "Dog")
        assertEquals(listOf(2, 4, 3, 1), WeekRows.sorted(names.keys, { it }, names::getValue))
    }

    /** The page: what was seen stands first, the standing sentence under everything and behind no condition; nothing of the microphone; and only with 30 days kept. */
    @Test
    fun whatThePageSaysAlways() {
        val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/WeekScreen.kt").readText()
        val page = screen.substringAfter("LazyListScope.week(").substringBefore("\n}\n")
        val parts = listOf("Seen(view, names)", "New(week, names, actions)", "R.string.week_unused)", "Apps(week.apps", "R.string.week_browsers)", "R.string.week_not_spy").map(page::indexOf)
        assertEquals("in this order", parts.sorted(), parts)
        assertTrue(parts.all { it > 0 })
        assertTrue("\n            Text(stringResource(R.string.week_not_spy)" in page && "    item {\n        // Always" in page)
        assertFalse(Regex("(?i)sensor|micro(phone)?\\b.*R\\.string|camera.*R\\.string").containsMatchIn(page))
        val reader = File("src/main/java/org/visadahyu/datapavan/network/activity/PastReader.kt").readText().substringAfter("suspend fun week(").substringBefore("\n    }\n")
        assertTrue("log.retentionDays < ConnectionLog.KEPT_TO_COMPARE -> return@withContext WeekView.Not(R.string.week_needs_30, log = true)" in reader)
        assertTrue("Profile.on(context) -> return@withContext" in reader)
    }
}
