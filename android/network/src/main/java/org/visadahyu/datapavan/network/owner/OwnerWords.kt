package org.visadahyu.datapavan.network.owner

import android.content.Context
import android.text.format.DateUtils
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.owner.OwnerStages.Line

/** The words of [OwnerStages.lines], for the notification, "Now" and the checklist: facts, by ADR 0025's list. */
internal object OwnerWords {
    /** The lines that quote Android's own label of the switch that blocks connections without a VPN. */
    val QUOTING = setOf(Line.THEN_LOCKED, Line.STOPPED_LOCKED)

    fun of(line: Line): Int = when (line) {
        Line.CURE -> R.string.owners_cure
        Line.WHY -> R.string.owners_why
        Line.WHY_MAYBE -> R.string.owners_why_maybe
        Line.BY -> R.string.owners_by
        Line.TODAY -> R.string.owners_today
        Line.SOON -> R.string.owners_soon
        Line.UNSEEN -> R.string.owners_unseen
        Line.UNNAMED -> R.string.owners_unnamed
        Line.MORE -> R.string.owners_more
        Line.THEN -> R.string.owners_then
        Line.THEN_TOOL -> R.string.owners_then_tool
        Line.THEN_TUNNEL -> R.string.owners_then_tunnel
        Line.THEN_NOWHERE -> R.string.owners_then_nowhere
        Line.THEN_LOCKED -> R.string.owners_then_locked
        Line.THEN_NO_UDP -> R.string.owners_then_no_udp
        Line.THEN_BLOCKING -> R.string.owners_then_blocking
        Line.THEN_CUT -> R.string.owners_then_cut
        Line.STOPPED -> R.string.owners_stopped
        Line.STOPPED_TOOL -> R.string.owners_stopped_tool
        Line.STOPPED_TUNNEL -> R.string.owners_stopped_tunnel
        Line.STOPPED_NOWHERE -> R.string.owners_stopped_nowhere
        Line.STOPPED_LOCKED -> R.string.owners_stopped_locked
        Line.STOPPED_NO_UDP -> R.string.owners_stopped_no_udp
        Line.STOPPED_BLOCKING -> R.string.owners_stopped_blocking
        Line.STOPPED_CUT -> R.string.owners_stopped_cut
    }

    /** The notification's text ([OwnerStages.notice]). */
    fun notice(context: Context, view: Owners.View): String =
        lines(context, view.copy(lines = OwnerStages.notice(view.lines))).joinToString("\n\n")

    /**
     * Each line as text, the day of the stop in the phone's own words, and [lockdown] Android's own label of the switch that
     * blocks connections without a VPN, which the notification never names.
     */
    fun lines(context: Context, view: Owners.View, lockdown: String = ""): List<String> = view.lines.map { line ->
        when (line) {
            Line.BY -> {
                val at = System.currentTimeMillis() + (view.leftMs ?: 0)
                context.getString(of(line), DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE))
            }
            in QUOTING -> context.getString(of(line), lockdown)
            else -> context.getString(of(line))
        }
    }
}
