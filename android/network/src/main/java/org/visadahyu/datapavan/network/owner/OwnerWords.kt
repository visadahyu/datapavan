package org.visadahyu.datapavan.network.owner

import android.content.Context
import android.text.format.DateUtils
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.owner.OwnerStages.Line

/** The words of [OwnerStages.lines], for the notification, "Now" and the checklist: facts, by ADR 0025's list. */
internal object OwnerWords {
    fun of(line: Line): Int = when (line) {
        Line.CURE -> R.string.owners_cure
        Line.WHY -> R.string.owners_why
        Line.WHY_MAYBE -> R.string.owners_why_maybe
        Line.BY -> R.string.owners_by
        Line.TODAY -> R.string.owners_today
        Line.SOON -> R.string.owners_soon
        Line.UNSEEN -> R.string.owners_unseen
        Line.UNNAMED -> R.string.owners_unnamed
        Line.THEN -> R.string.owners_then
        Line.THEN_TOOL -> R.string.owners_then_tool
        Line.THEN_TUNNEL -> R.string.owners_then_tunnel
        Line.THEN_NOWHERE -> R.string.owners_then_nowhere
        Line.THEN_BLOCKING -> R.string.owners_then_blocking
        Line.STOPPED -> R.string.owners_stopped
        Line.STOPPED_TOOL -> R.string.owners_stopped_tool
        Line.STOPPED_TUNNEL -> R.string.owners_stopped_tunnel
        Line.STOPPED_NOWHERE -> R.string.owners_stopped_nowhere
        Line.STOPPED_BLOCKING -> R.string.owners_stopped_blocking
    }

    /** Each line as text, the day of the stop in the phone's own words. */
    fun lines(context: Context, view: Owners.View): List<String> = view.lines.map { line ->
        if (line == Line.BY) {
            val at = System.currentTimeMillis() + (view.leftMs ?: 0)
            context.getString(of(line), DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE))
        } else {
            context.getString(of(line))
        }
    }
}
