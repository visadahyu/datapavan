package org.visadahyu.datapavan.network.summary

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState

/** ADR 0046 (a)'s summary (W9, part 2): counts and sizes from the engine's memory, the tool not counted. */
class SummaryTest {
    private fun app(uid: Int, background: Long, inUse: Long = 0, offBackground: Long = 0, tool: Boolean = false): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        bytes[(Snapshot.TEN_MINUTES * Snapshot.COLUMNS + AppState.BACKGROUND) * 2] = background
        bytes[(Snapshot.TEN_MINUTES * Snapshot.COLUMNS + AppState.IN_USE) * 2] = inUse
        bytes[(Snapshot.WHILE_OFF * Snapshot.COLUMNS + AppState.BACKGROUND) * 2] = offBackground
        return Snapshot.App(uid, AppState.BACKGROUND, isTool = tool, throughTool = false, bytes = bytes, destinations = emptyList())
    }

    private fun snapshot(apps: List<Snapshot.App>, offFrom: Long = 0, offUntil: Long = 0) =
        Snapshot(taken = NOW, known = Snapshot.STATES, toldUntil = NOW, screen = Snapshot.SCREEN_ON, screenOnSince = offUntil, offFrom = offFrom, offUntil = offUntil, apps = apps)

    @Test
    fun ten_minutes_counts_apps_not_in_use_and_never_the_tool() {
        val apps = listOf(app(1, background = 1_000), app(2, background = 500, inUse = 9_000), app(3, background = 0, inUse = 5_000), app(4, background = 7_000, tool = true))
        assertEquals(Summary.Line.TenMinutes(apps = 2, bytes = 1_500), Summary.line(snapshot(apps), NOW))
        assertEquals(Summary.Line.TenMinutes(apps = 0, bytes = 0), Summary.line(snapshot(listOf(app(3, background = 0, inUse = 5))), NOW))
    }

    @Test
    fun the_window_while_off_shows_for_a_few_minutes_after_the_screen_came_on() {
        val offFrom = NOW - 130 * 60_000L
        val offUntil = NOW - 60_000L
        val apps = listOf(app(1, background = 10, offBackground = 6_300_000), app(2, background = 0, offBackground = 0), app(4, background = 0, offBackground = 9, tool = true))
        assertEquals(Summary.Line.WhileOff(minutes = 129, apps = 1, bytes = 6_300_000), Summary.line(snapshot(apps, offFrom, offUntil), NOW))
        // Past the few minutes, the ten minutes return.
        assertEquals(Summary.Line.TenMinutes(1, 10), Summary.line(snapshot(apps, offFrom, offUntil), offUntil + Summary.WHILE_OFF_SHOWN_MS))
        // Still off (no end), or no window: the ten minutes.
        assertEquals(Summary.Line.TenMinutes(1, 10), Summary.line(snapshot(apps, offFrom, 0), NOW))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
