package org.visadahyu.datapavan.network.summary

import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState

/**
 * What ADR 0046 (a)'s summary says, from the engine's memory alone (W9, part 2), as a pure function the JVM tests hold:
 * how many apps the user was not using sent more than the floor, and how much, in the last ten minutes; or, for a few
 * minutes after the screen came on, while it was off. Counts and sizes only: never an app's name, never a destination.
 * The user's tool is not counted, since its bytes hold the chained apps'. The tile shows the same counts while the phone
 * is unlocked (decision 2 (c)).
 */
object Summary {
    /**
     * The floor of what counts as sending: the lab run of ADR 0046 decision 4 sets it with "Now"'s (a messenger's
     * keep-alive is not news), 0 until then. The A40's paired battery measurement belongs to the same lab run.
     */
    const val FLOOR = NowRows.SENT_FLOOR

    /** How long after the screen came on the line of the window while it was off shows, before the ten minutes return. */
    const val WHILE_OFF_SHOWN_MS = 5 * 60 * 1000L

    sealed interface Line {
        /** In the last ten minutes, [apps] apps the user was not using sent [bytes]; [apps] may be 0. */
        data class TenMinutes(val apps: Int, val bytes: Long) : Line

        /** While the screen was off for [minutes], [apps] apps the user was not using sent [bytes]. */
        data class WhileOff(val minutes: Long, val apps: Int, val bytes: Long) : Line
    }

    fun line(snapshot: Snapshot, now: Long): Line {
        val off = whileOff(snapshot, now)
        if (off != null) return off
        val senders = snapshot.apps.filter { !it.isTool && sent(it, Snapshot.TEN_MINUTES) > FLOOR }
        return Line.TenMinutes(senders.size, senders.sumOf { sent(it, Snapshot.TEN_MINUTES) })
    }

    /** The window while the screen was off, once it came on again and for [WHILE_OFF_SHOWN_MS] after. */
    private fun whileOff(snapshot: Snapshot, now: Long): Line.WhileOff? {
        if (snapshot.offFrom == 0L || snapshot.offUntil == 0L || snapshot.offUntil < snapshot.offFrom) return null
        if (now - snapshot.offUntil !in 0 until WHILE_OFF_SHOWN_MS) return null
        val (apps, bytes) = NowRows.offLine(snapshot) ?: return null
        return Line.WhileOff((snapshot.offUntil - snapshot.offFrom) / 60_000L, apps, bytes)
    }

    private fun sent(app: Snapshot.App, window: Int): Long = app.up(window, AppState.BACKGROUND)
}
