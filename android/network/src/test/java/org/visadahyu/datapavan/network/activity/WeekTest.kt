package org.visadahyu.datapavan.network.activity

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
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

    /** A connection with no name in a tunnel may have gone to any tracker: that is one sentence, and no list of eight kinds. */
    @Test
    fun aConnectionWithNoNameNamesNoKind() {
        val days = Days().send(today - 1, 500, ANALYTICS)
        for (place in SendMarks.FIRST_KIND until OFF_LIST) days.maybe(today - 1, 90, place)
        val says = WeekRows.says(week(days).apps.single()).map { it.words }
        assertEquals(1, says.count { it == R.string.week_may_any })
        assertEquals(0, says.count { it == R.string.week_may })
    }

    /** That no app sent anything is said only of hours that were seen, and never over browsers or tools that did. */
    @Test
    fun noAppIsSaidOnlyWhereItIsSo() {
        fun over(days: Days, tools: Set<Int> = emptySet(), browsers: Set<Int> = emptySet()) = WeekRows.over(week(days, tools = tools, browsers = browsers))
        val sent = { Days().send(today - 1, 10) }
        assertEquals(R.string.week_unused_none, over(Days()))
        assertEquals(R.string.week_unused_order, over(sent()))
        assertEquals(R.string.week_unused_apart, over(sent(), browsers = setOf(app)))
        assertEquals(R.string.week_unused_apart, over(sent(), tools = setOf(app)))
        assertEquals("a log that was just set to 30 days", R.string.week_unused_unknown, over(Days(hours = { 0 }).send(today - 1, 10, state = State.NONE)))
    }

    /** What a notification means is said where an app, or a browser, sent while one could show, and not over every list. */
    @Test
    fun theNotificationIsExplainedWhereItMatters() {
        val shown = Days().send(today - 1, 10, state = State.NOTIFICATION)
        assertEquals(listOf(false, true, true), listOf(week(Days().send(today - 1, 10)), week(shown), week(shown, browsers = setOf(app))).map(WeekRows::notified))
    }

    /** Each kind has its own words, in the order of the ten numbers. */
    @Test
    fun theKindsHaveTheirWords() {
        val words = listOf(
            SendMarks.ANALYTICS to R.string.week_kind_analytics, ADVERTISEMENT to R.string.week_kind_advertising, PROFILING to R.string.week_kind_profiling,
            SendMarks.IDENTIFICATION to R.string.week_kind_identification, SendMarks.LOCATION to R.string.week_kind_location, SendMarks.CRASH_REPORTING to R.string.week_kind_crash,
            SendMarks.NO_STATED_KIND to R.string.week_kind_open, SendMarks.SAME_COMPANY to R.string.week_kind_same_company, OFF_LIST to R.string.week_kind_off,
        )
        assertEquals((SendMarks.FIRST_KIND until SendMarks.NUMBERS).toList(), words.map { it.first })
        for ((place, of) in words) assertEquals("$place", of, WeekRows.kind(place))
    }

    /** Seven days have an hour more or less where the clocks change in them. */
    @Test
    fun theHoursOfSevenDays() {
        fun hours(before: String, zone: String = "Europe/Berlin") = Week.hoursOf(LocalDate.parse(before).toEpochDay(), ZoneId.of(zone))
        assertEquals(168, hours("2026-12-30"))
        assertEquals(169, hours("2026-10-28"))
        assertEquals(167, hours("2026-03-31"))
        assertEquals(168, hours("2026-10-28", "Europe/Istanbul"))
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
        assertEquals(setOf(Week.New(app, today - 5, null, today - 4), Week.New(other, today - 5, R.string.week_no_state_only, today - 1)), week.installed.toSet())
        assertEquals("what an earlier app with its number sent is not its own", 3_000L, week.apps.single().background?.bytes)
        assertEquals("one that sent only in use is among the others", 1, week.more)
        assertEquals("installed long ago", emptyList<Week.New>(), week(days, installed = { today - 8 }).installed)
        assertEquals("a tool, whose traffic is others'", listOf(Week.New(app, today - 5, R.string.past_tool, today - 4)), week(days, { today - 5 }, tools = setOf(app)).installed.filter { it.uid == app })
    }

    /** An app's SDK Runtime has a number of its own, ten thousand above, and is no app of its own: it makes its app new, and is not one more. */
    @Test
    fun anSdkRuntimeIsItsApps() {
        val days = Days().send(today - 2, 10).send(today - 1, 10, state = State.NONE, uid = app + 10_000).send(today - 1, 10, state = State.NONE, uid = other + 10_000)
        val week = week(days, installed = { if (it == other) today - 3 else 0 })
        assertEquals(listOf(Week.New(other, today - 3, R.string.week_no_state_only, today - 1)), week.installed)
        assertEquals(0, week.more)
        assertEquals(1, week(days).more)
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
        assertEquals("the last one is all that Android tells", today, week(Days().send(today - 1, 10), updated = today).apps.single().updated)
        assertNull("an update before the week", week(Days().send(today - 1, 10), updated = today - 9).apps.single().updated)
    }

    /** No order by what was sent: the alphabet's, whatever the sizes. */
    @Test
    fun theOrderIsTheAlphabets() {
        val names = mapOf(1 to "zebra", 2 to "Apple", 3 to "éclair", 4 to "Dog")
        assertEquals(listOf(2, 4, 3, 1), WeekRows.sorted(names.keys, { it }, names::getValue))
    }

    /** The page: what was seen stands first, the standing sentence under everything and behind no condition; and only with 30 days kept. */
    @Test
    fun whatThePageSaysAlways() {
        val page = screen.substringAfter("private fun LazyListScope.week(").substringBefore("\n}\n")
        val parts = listOf("Seen(view, names)", "New(week, names, actions)", "R.string.week_unused)", "apps(week.apps", "R.string.week_browsers)", "R.string.week_not_spy").map(page::indexOf)
        assertEquals("in this order", parts.sorted(), parts)
        assertTrue(parts.all { it > 0 })
        assertTrue("\n            Text(stringResource(R.string.week_not_spy)" in page && "    item {\n        // Always" in page)
        val seen = screen.substringAfter("private fun Seen(").substringBefore("\n}\n")
        assertEquals("the hours before all else", seen.indexOf("R.string.week_seen_hours"), Regex("R\\.string\\.week_(?!seen\\))").find(seen)?.range?.first)
        assertTrue("\n        Text(stringResource(R.string.week_seen_hours" in seen)
        val new = screen.substringAfter("private fun New(").substringBefore("\n}\n")
        assertTrue("whoever put it there may notice: before the way to it", new.indexOf("R.string.week_new_noticed") in 1 until new.indexOf("week.installed, { it.uid }"))
        val reader = File("src/main/java/org/visadahyu/datapavan/network/activity/PastReader.kt").readText().substringAfter("suspend fun week(").substringBefore("\n    }\n")
        assertTrue("log.retentionDays < ConnectionLog.KEPT_TO_COMPARE -> return@withContext WeekView.Not(R.string.week_needs_30, log = true)" in reader)
        assertTrue("Profile.on(context) -> return@withContext" in reader)
        assertTrue("the user's list, and the tool that Datapavan puts outside itself", "LeftOut.of(context).apps) + tool)" in reader)
    }

    /** Nothing of the microphone or the cameras anywhere on it (ADR 0061, decision 3a), nor a tracker's name, nor an order but the alphabet's. */
    @Test
    fun whatThePageNeverSays() {
        val rows = File("src/main/java/org/visadahyu/datapavan/network/activity/Week.kt").readText()
        val words = Regex("R\\.(?:string|plurals)\\.([a-z0-9_]+)").findAll(screen + rows).map { it.groupValues[1] }.toSet()
        assertEquals(emptyList<String>(), words.filter { Regex("sensor|microphone|camera|recor").containsMatchIn(it) })
        val said = File("src/main/res/values/strings_untranslated.xml").readText().lines().filter { "name=\"week_" in it }
        assertTrue(said.size > 40)
        assertEquals(emptyList<String>(), said.filter { Regex("(?i)microphone|camera|record").containsMatchIn(it) })
        assertEquals("every list is sorted by its names", 3, Regex("WeekRows\\.sorted\\(").findAll(screen).count())
        assertFalse(Regex("sortedBy|sortedWith|maxBy").containsMatchIn(screen))
    }

    /** From an app's page to the microphone's and back; and the list where it was, until the page is closed. */
    @Test
    fun theWayThroughThePages() {
        val now = File("src/main/java/org/visadahyu/datapavan/network/ui/NowScreen.kt").readText()
        val order = listOf("if (history != null) {", "} else if (view.sensors.asked != null) {", "} else if (view.week != null) {", "NowList(view").map(now::indexOf)
        assertEquals(order.sorted(), order)
        assertTrue(order.all { it > 0 })
        assertTrue("LaunchedEffect(view.week == null)" in now && now.indexOf("val weekList = rememberLazyListState()") < order.first())
        assertFalse("kept above the page, not in it", "rememberLazyListState" in screen)
    }

    private val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/WeekScreen.kt").readText()
}
