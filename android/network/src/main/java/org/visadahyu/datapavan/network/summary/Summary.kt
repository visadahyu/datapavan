package org.visadahyu.datapavan.network.summary

import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.sensors.ScreenOffLine

/**
 * What ADR 0046 (a)'s summary says, from the engine's memory alone (W9, part 2), as a pure function the JVM tests hold:
 * how many apps the user was not using sent more than the floor ([NowRows.SENT_FLOOR], as "Now"'s), and how much, in the
 * last ten minutes; or, for a few minutes after the screen came on, while it was off. Where none did, but more than the
 * floor was sent under no app's name, it says so, and it says of no app what was not counted ([NowRows.Senders.says]).
 * Nothing where the states of the apps are not known (check 6). Counts and sizes only: never an app's name, never a
 * destination. The user's tool is not counted, since its bytes hold the chained apps'. The tile shows the same counts while
 * the phone is unlocked (decision 2 (c)).
 */
object Summary {
    /** How long after the screen came on the line of the window while it was off shows, before the ten minutes return. */
    const val WHILE_OFF_SHOWN_MS = 5 * 60 * 1000L

    sealed interface Line {
        /** What the apps the user was not using sent in the line's time, and what was sent under no app's name. */
        val sent: NowRows.Senders

        /** The last ten minutes. */
        data class TenMinutes(override val sent: NowRows.Senders) : Line

        /** While the screen was off, for [minutes]. */
        data class WhileOff(val minutes: Long, override val sent: NowRows.Senders) : Line
    }

    /**
     * The line [now], Android being asked whose a flow is where [asks], an app that the user left out having been outside the VPN until
     * [outsideUntil] ([NowRows.outside]); null where the apps' states are not known.
     */
    fun line(snapshot: Snapshot, now: Long, asks: Boolean, outsideUntil: Long = 0): Line? =
        whileOff(snapshot, now, asks, outsideUntil) ?: NowRows.senders(snapshot, Snapshot.TEN_MINUTES, asks, outsideUntil)?.let(Line::TenMinutes)

    /** A part of what the notification says. */
    internal sealed interface Part {
        data class Traffic(val line: Line) : Part
        data class Sensors(val say: Say) : Part
    }

    /**
     * What the notification says, in its order; nothing where it goes. **The sensors' sentence first,** where there is one, since folded the
     * notification shows but the first; it stands alone where the traffic's is not known, as without usage access, which it does not need.
     */
    internal fun parts(traffic: Line?, sensors: ScreenOffLine?): List<Part> =
        sensors?.let(SensorLine::of)?.let { listOf(Part.Sensors(it), Part.Sensors(SensorLine.calls)) }.orEmpty() + listOfNotNull(traffic?.let(Part::Traffic))

    /** The window while the screen was off, once it came on again and for [WHILE_OFF_SHOWN_MS] after. */
    private fun whileOff(snapshot: Snapshot, now: Long, asks: Boolean, outsideUntil: Long): Line.WhileOff? {
        if (snapshot.offFrom == 0L || snapshot.offUntil == 0L || snapshot.offUntil < snapshot.offFrom) return null
        if (now - snapshot.offUntil !in 0 until WHILE_OFF_SHOWN_MS) return null
        val sent = NowRows.offLine(snapshot, asks, outsideUntil) ?: return null
        return Line.WhileOff((snapshot.offUntil - snapshot.offFrom) / 60_000L, sent)
    }
}
