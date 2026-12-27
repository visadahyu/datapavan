package org.visadahyu.datapavan.network.summary

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.sensors.ScreenOffLine

/** ADR 0046 (a)'s summary (W9, part 2): counts and sizes from the engine's memory, the tool not counted. */
class SummaryTest {
    private fun app(uid: Int, background: Long, inUse: Long = 0, offBackground: Long = 0, tool: Boolean = false): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        bytes[(Snapshot.TEN_MINUTES * Snapshot.COLUMNS + AppState.BACKGROUND) * 2] = background
        bytes[(Snapshot.TEN_MINUTES * Snapshot.COLUMNS + AppState.IN_USE) * 2] = inUse
        bytes[(Snapshot.WHILE_OFF * Snapshot.COLUMNS + AppState.BACKGROUND) * 2] = offBackground
        return Snapshot.App(uid, AppState.BACKGROUND, isTool = tool, throughTool = false, bytes = bytes, destinations = emptyList())
    }

    /** What flows Android named no app for sent: in no state, as the engine hands it. */
    private fun unnamed(ten: Long, off: Long): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        for ((window, sent) in listOf(Snapshot.TEN_MINUTES to ten, Snapshot.WHILE_OFF to off)) {
            for (column in listOf(AppState.NONE, Snapshot.reasonColumn(AppState.NO_APP))) bytes[(window * Snapshot.COLUMNS + column) * 2] = sent
        }
        return Snapshot.App(null, AppState.NO_APP, isTool = false, throughTool = false, bytes = bytes, destinations = emptyList())
    }

    private fun tenMinutes(apps: Int, bytes: Long, unnamed: Long = 0) = Summary.Line.TenMinutes(NowRows.Senders(apps, bytes, unnamed))

    private fun snapshot(apps: List<Snapshot.App>, offFrom: Long = 0, offUntil: Long = 0) =
        Snapshot(taken = NOW, known = Snapshot.STATES, toldUntil = NOW, screen = Snapshot.SCREEN_ON, screenOnSince = offUntil, offFrom = offFrom, offUntil = offUntil, apps = apps)

    @Test
    fun ten_minutes_counts_apps_not_in_use_and_never_the_tool() {
        val apps = listOf(app(1, background = 1_000), app(2, background = 500, inUse = 9_000), app(3, background = 0, inUse = 5_000), app(4, background = 7_000, tool = true))
        assertEquals(tenMinutes(apps = 2, bytes = 1_500), Summary.line(snapshot(apps), NOW, asks = true))
        assertEquals(tenMinutes(apps = 0, bytes = 0), Summary.line(snapshot(listOf(app(3, background = 0, inUse = 5))), NOW, asks = true))
    }

    @Test
    fun the_window_while_off_shows_for_a_few_minutes_after_the_screen_came_on() {
        val offFrom = NOW - 130 * 60_000L
        val offUntil = NOW - 60_000L
        val apps = listOf(app(1, background = 10, offBackground = 6_300_000), app(2, background = 0, offBackground = 0), app(4, background = 0, offBackground = 9, tool = true))
        assertEquals(Summary.Line.WhileOff(minutes = 129, NowRows.Senders(apps = 1, bytes = 6_300_000)), Summary.line(snapshot(apps, offFrom, offUntil), NOW, asks = true))
        // Past the few minutes, the ten minutes return.
        assertEquals(tenMinutes(1, 10), Summary.line(snapshot(apps, offFrom, offUntil), offUntil + Summary.WHILE_OFF_SHOWN_MS, asks = true))
        // Still off (no end), or no window: the ten minutes.
        assertEquals(tenMinutes(1, 10), Summary.line(snapshot(apps, offFrom, 0), NOW, asks = true))
    }

    /** The sensors' line stands first, whole with what it leaves out, beside the traffic's sentence or alone; one with nothing to say is none. */
    @Test
    fun the_sensors_line_stands_beside_the_traffics_or_alone() {
        val traffic = tenMinutes(apps = 2, bytes = 1_500)
        val night = ScreenOffLine(at = 1, minutes = 485, microphone = 480, silent = 60)
        val sensors = listOf(Summary.Part.Sensors(SensorLine.of(night)!!), Summary.Part.Sensors(SensorLine.calls))
        assertEquals(sensors + Summary.Part.Traffic(traffic), Summary.parts(traffic, night))
        assertEquals("without usage access", sensors, Summary.parts(null, night))
        for (none in listOf(null, ScreenOffLine(at = 1, minutes = 485), ScreenOffLine(at = 1, minutes = 485, silent = 60))) {
            assertEquals("never that there was none", listOf(Summary.Part.Traffic(traffic)), Summary.parts(traffic, none))
            assertEquals("nothing to say: the notification goes", emptyList<Summary.Part>(), Summary.parts(null, none))
        }
    }

    /** What was sent under no app's name comes with each line, of its own time, and changes what the line says only where no app sent. */
    @Test
    fun traffic_with_no_name_is_said_where_no_app_sent() {
        val offFrom = NOW - 130 * 60_000L
        val offUntil = NOW - 60_000L
        val quiet = listOf(app(3, background = 0, inUse = 5_000), unnamed(ten = 40, off = 900))
        val ten = Summary.line(snapshot(quiet), NOW, asks = true)
        assertEquals(tenMinutes(0, 0, unnamed = 40), ten)
        assertEquals(NowRows.Says.UNNAMED, ten?.sent?.says)
        assertEquals(NowRows.Says.UNASKED, Summary.line(snapshot(quiet), NOW, asks = false)?.sent?.says)
        val off = Summary.line(snapshot(quiet, offFrom, offUntil), NOW, asks = true)
        assertEquals(Summary.Line.WhileOff(minutes = 129, NowRows.Senders(0, 0, unnamed = 900)), off)
        assertEquals(NowRows.Says.UNNAMED, off?.sent?.says)
        assertEquals(NowRows.Says.UNASKED, Summary.line(snapshot(quiet, offFrom, offUntil), NOW, asks = false)?.sent?.says)
        assertEquals(NowRows.Says.APPS, Summary.line(snapshot(quiet + app(1, background = 7)), NOW, asks = true)?.sent?.says)
        assertEquals(NowRows.Says.NONE, Summary.line(snapshot(listOf(unnamed(ten = 0, off = 900))), NOW, asks = true)?.sent?.says)
    }

    /**
     * Beside an app that the user left out of the VPN neither line says that no app sent, only that none was seen to; nor where it was
     * taken back within the line's time.
     */
    @Test
    fun beside_an_app_left_out_nothing_is_said_of_every_app() {
        val offFrom = NOW - 130 * 60_000L
        val offUntil = NOW - 60_000L
        val quiet = listOf(app(3, background = 0, inUse = 5_000))
        for (shown in listOf(snapshot(quiet), snapshot(quiet, offFrom, offUntil))) {
            assertEquals(NowRows.Says.NONE, Summary.line(shown, NOW, asks = true)?.sent?.says)
            assertEquals(NowRows.Says.NONE, Summary.line(shown, NOW, asks = true, outsideUntil = offFrom)?.sent?.says)
            for (until in listOf(NowRows.OUTSIDE, NOW - 9 * 60_000L)) {
                assertEquals(NowRows.Says.NOT_SEEN, Summary.line(shown, NOW, asks = true, outsideUntil = until)?.sent?.says)
            }
        }
    }

    /** Nothing is said without the apps' states; where those of the time the screen was off are not known, the ten minutes are said. */
    @Test
    fun nothing_is_said_without_the_states() {
        val offFrom = NOW - 130 * 60_000L
        val offUntil = NOW - 60_000L
        val apps = listOf(app(1, background = 10, offBackground = 20), unnamed(ten = 40, off = 900))
        for (known in listOf(Snapshot.NOTHING_YET, Snapshot.NO_ACCESS, Snapshot.LOCKED)) {
            assertNull(Summary.line(snapshot(apps).copy(known = known), NOW, asks = true))
            assertNull(Summary.line(snapshot(apps, offFrom, offUntil).copy(known = known), NOW, asks = true))
        }
        val untold = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        untold[(Snapshot.WHILE_OFF * Snapshot.COLUMNS + Snapshot.reasonColumn(AppState.NO_ACCESS)) * 2] = 5
        val before = Snapshot.App(2, AppState.BACKGROUND, isTool = false, throughTool = false, bytes = untold, destinations = emptyList())
        assertEquals(tenMinutes(1, 10, unnamed = 40), Summary.line(snapshot(apps + before, offFrom, offUntil), NOW, asks = true))
    }

    /**
     * The notification, the tile and "Now" each say it by the one rule ([NowRows.Senders.says]) and with words of their own
     * for it, read in the sources, since the three draw on a phone alone; each asks whether Android is still asked.
     */
    @Test
    fun the_three_places_agree() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText().replace(Regex("\\s+"), " ")
        fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
            val at = indexOf(part, from)
            assertTrue("\"$part\" is not there, or not in its place", at >= 0)
            at + part.length
        }
        source("summary/SummaryNotice.kt").has(
            "val unnamed = Formatter.formatShortFileSize(context, line.sent.unnamed)",
            "is Summary.Line.TenMinutes -> when (line.sent.says)", "Says.UNNAMED -> context.getString(R.string.summary_ten_minutes_unnamed, unnamed)",
            "Says.UNASKED -> context.getString(R.string.summary_ten_minutes_unasked, unnamed)",
            "Says.NOT_SEEN -> context.getString(R.string.summary_ten_minutes_not_seen)",
            "Says.NONE -> context.getString(R.string.summary_ten_minutes_none)",
            "when (line.sent.says)", "Says.UNNAMED -> context.getString(R.string.while_off_unnamed, span, unnamed)",
            "Says.UNASKED -> context.getString(R.string.while_off_unasked, span, unnamed)",
            "Says.NOT_SEEN -> context.getString(R.string.while_off_not_seen, span)",
            "Says.NONE -> context.getString(R.string.summary_while_off_none, span)",
            "return if (line.sent.also > 0) context.getString(R.string.sent_and_unnamed, said, unnamed) else said",
        )
        source("summary/SummaryNotice.kt").has(
            "Summary.line(snapshot, System.currentTimeMillis(), Owners.asks, NetworkVpnService.outsideUntil)", "Summary.parts(line, sensors)", "if (parts.isEmpty()) {", "cancel(context)", "posted = false", "return",
            "is Summary.Part.Traffic -> words(context, it.line)",
        )
        source("tiles/Tiles.kt").has("Summary.line(it, now, Owners.asks, NetworkVpnService.outsideUntil)")
        // By the list that Android took, as each tunnel is set up and as it ends: an app in it that is not installed is not outside.
        source("NetworkVpnService.kt").has("ending = null leftOutside = null noteOutside()")
        source("NetworkVpnService.kt").has(
            "leftOutside = leftOutsideOf(allowed, disallowed)", "val starts = setup == null", "setup = wanted.copy(", "noteOutside(starts)",
            "val leavesOut = leftOutside?.leftOut?.isNotEmpty() == true", "NowRows.outsideUntil(if (starts) now else outsideUntil, leavesOut, now)",
        )
        source("NowActivity.kt").has("outsideUntil = NetworkVpnService.outsideUntil,")
        source("tiles/Tiles.kt").has(
            "val off = line is Summary.Line.WhileOff", "when (line.sent.says)",
            "Says.UNNAMED, NowRows.Says.UNASKED -> context.getString( if (off) R.string.tile_counts_while_off_unnamed else R.string.tile_counts_unnamed, " +
                "Formatter.formatShortFileSize(context, line.sent.unnamed), )",
            "Says.NOT_SEEN -> context.getString(if (off) R.string.tile_counts_while_off_saw_none else R.string.tile_counts_saw_none)",
            "Says.NONE -> context.getString(if (off) R.string.tile_counts_while_off_none else R.string.tile_counts_none)",
            "return if (also > 0) context.getString(R.string.tile_counts_and_unnamed, said, Formatter.formatShortFileSize(context, also)) else said",
        )
        source("ui/NowScreen.kt").has(
            "snapshot?.let { NowRows.offLine(it, Owners.asks, view.outsideUntil) }", "when (off.says)",
            "Says.UNNAMED -> stringResource(R.string.while_off_unnamed, length, size(context, off.unnamed))",
            "Says.UNASKED -> stringResource(R.string.while_off_unasked, length, size(context, off.unnamed))",
            "Says.NOT_SEEN -> stringResource(R.string.while_off_not_seen, length)",
            "Says.NONE -> stringResource(R.string.now_off_none, length)",
            "if (off.also > 0) stringResource(R.string.sent_and_unnamed, said, size(context, off.also)) else said",
        )
    }

    /**
     * What shows of the sensors outside the app asks for its own yes where it is posted, and not only in [org.visadahyu.datapavan.network.setup.Steps]:
     * the lab's stage has both yeses, so it would pass without. And the notice comes only where there is more to look at, and Android shows it.
     */
    @Test
    fun what_shows_of_the_sensors_asks_for_its_yes_where_it_is_posted() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText().replace(Regex("\\s+"), " ")
        fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
            val at = indexOf(part, from)
            assertTrue("\"$part\" is not there, or not in its place", at >= 0)
            at + part.length
        }
        val summary = source("summary/SummaryNotice.kt")
        summary.has("val sensors = SensorWatch.current?.line()?.takeIf { Steps.sensorsShown(progress, profile, allowed) }", "Summary.parts(line, sensors)")
        assertEquals("asked of the log in that one place", 1, Regex("SensorWatch\\.current").findAll(summary).count())
        val notice = source("summary/EventsNotice.kt")
        notice.has("if (owed || more && Steps.eventsShown(Setup.read(context), Profile.value(context))) post()", "if (number == 0 || !wanted(context) || reach(context) != Reach.SHOWS) return", "QuietNotice.post(")
        // The marks are found a while after the unlock: on a phone that is locked again by then nothing is posted.
        notice.has("NetworkProcess.screen.value.on && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true", "if (!grown) looked() else if (open) post() else owed = true")
        notice.has("fun looked() { if (number(context) == 0) cancel(context) }")
        notice.has("uses = SensorWatch.current?.new()?.takeIf { Steps.eventsShown(progress, profile) }", "marks = NoticeMarks.of(context).new.takeIf { Steps.marksShown(progress, profile) }")
        assertEquals("each input is asked for in that one place", listOf(1, 1), listOf("SensorWatch\\.current", "\\.new\\.takeIf").map { Regex(it).findAll(notice).count() })
        notice.has("private fun wanted(context: Context) = Steps.noticeShown(Setup.read(context), Profile.value(context))")
        assertEquals("posted in one place", 1, Regex("QuietNotice\\.post\\(").findAll(notice).count())
        source("NetworkVpnService.kt").has("outside = { more ->", "summary.again()", "events.unlocked(more)")
        source("summary/QuietNotice.kt").has(
            "NotificationManager.IMPORTANCE_LOW", "setShowBadge(false)", "setSound(null, null)", "enableVibration(false)", "lockscreenVisibility = Notification.VISIBILITY_SECRET",
            ".setVisibility(Notification.VISIBILITY_SECRET)", ".setLocalOnly(true)", ".setOnlyAlertOnce(true)", ".setNumber(0)",
        )
    }

    /**
     * The words are facts, by ADR 0025's list, and say no more than what was counted: how much was sent with no app's name,
     * right after the time it is said of, and why, which on an Android 10 that is no longer asked is not Android's doing; and
     * that no app was seen to send in the background, with what is not counted there. None says that no app sent.
     */
    @Test
    fun the_words_say_what_was_counted() {
        val strings = Regex("<string name=\"([a-z_]+)\">(.*?)</string>")
            .findAll(listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() })
            .associate { it.groupValues[1] to it.groupValues[2] }
        val times = mapOf("summary_ten_minutes" to "In the last 10 minutes, %1\$s", "while_off" to "While the screen was off (%1\$s), %2\$s")
        for ((name, start) in times) {
            assertEquals("$start was sent for which Android named no app. Short connections often have no name.", strings["${name}_unnamed"])
            val unasked = strings.getValue("${name}_unasked")
            assertTrue(unasked, unasked.startsWith("$start was sent with no app name. Until the phone restarts, Datapavan does not ask Android"))
            val notSeen = strings.getValue("${name}_not_seen")
            assertTrue(notSeen, "Datapavan saw no app send data in the background." in notSeen)
            assertTrue(notSeen, notSeen.endsWith("Apps whose notification could show are not counted."))
        }
        assertEquals("%1\$s Another %2\$s was sent with no app name.", strings["sent_and_unnamed"])
        assertEquals("%1\$s, %2\$s with no app name", strings["tile_counts_and_unnamed"])
        val names = times.keys.flatMap { listOf("${it}_unnamed", "${it}_unasked", "${it}_not_seen") }
        val tile = listOf("tile_counts_unnamed", "tile_counts_while_off_unnamed")
        for (name in tile) assertTrue(name, strings.getValue(name).startsWith("%1\$s sent with no app name"))
        val judging = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spying", "secretly", "malicious", "threat", "risk", "normal", "expected",
            "safe", "dangerous", "bad", "harmful", "only", "just", "hidden", "unknown", "nothing to",
        )
        for (name in names + tile) for (word in judging + "you were not using") {
            assertTrue("$name: $word", !Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(strings.getValue(name)))
        }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
