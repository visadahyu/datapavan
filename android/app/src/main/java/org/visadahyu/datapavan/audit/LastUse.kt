package org.visadahyu.datapavan.audit

import androidx.annotation.StringRes
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.record.RecordAnswer
import org.visadahyu.datapavan.record.RecordedAccess
import org.visadahyu.datapavan.record.RecordedOp

/**
 * What an app's page says of its last use of the microphone, the cameras and the clipboard, by Android's own record (ADR 0060, decision 4):
 * the words' rules, pure, so that the JVM tests hold them. **A page must not give back what the sensor log forgets of a phone call:** so a use has
 * its hour for a day only and then its day, one that runs has no beginning told, and the phone's own call apps have no time at all.
 */
object LastUse {
    /** What the section goes by, beside the record's own answers. */
    data class About(
        val sdk: Int,
        val advanced: Boolean,
        /** ADR 0047's profile, "Keep nothing on this phone". */
        val profile: Boolean,
        /** The wall clock now. */
        val now: Long,
        /** Whether the app takes part in the phone's calls, having come with the phone ([callApp]). */
        val calls: Boolean = false,
        /** Whether it runs under the system's own identity, whose use of the microphone Android 11 and later record nowhere. */
        val system: Boolean = false,
        val assistant: Boolean = false,
        val keyboard: Boolean = false,
        /** The other apps of its maker that share its identity: Android may have booked their use under this one. */
        val shares: List<String> = emptyList(),
    )

    /** A sentence; [of], whose name stands first in it; [at], a time it gives, by its [form]; [forMs], how long at the least; and other apps' [names]. */
    data class Line(
        @StringRes val words: Int,
        val of: RecordedOp? = null,
        val at: Long? = null,
        val form: Form = Form.TIME,
        val forMs: Long? = null,
        val names: List<String> = emptyList(),
        /** Android's version, where the sentence names it. */
        val android: String? = null,
    )

    enum class Form { TIME, DAY }

    /** What is asked of the record for the section, one question each; none under the profile where Android itself shows nothing. */
    fun asks(about: About): List<RecordedOp> = when {
        about.profile && about.sdk < DASHBOARD -> emptyList()
        about.profile && about.calls -> emptyList()
        about.profile -> listOf(RecordedOp.MICROPHONE, RecordedOp.CAMERA)
        about.calls -> listOf(RecordedOp.CLIPBOARD)
        else -> RecordedOp.entries
    }

    /** The section, from the record's [answers] to [asks]: "Android recorded none" is of an answer that was read, and of no other. */
    fun lines(about: About, answers: Map<RecordedOp, RecordAnswer>): List<Line> = told(about, answers.mapValues { (_, answer) -> (answer as? RecordAnswer.Read)?.accesses })

    /** As [lines]; null, where the record was not read. */
    internal fun told(about: About, read: Map<RecordedOp, List<RecordedAccess>?>): List<Line> = buildList {
        if (about.profile && about.sdk < DASHBOARD) return@buildList add(Line(R.string.last_profile_no_list, android = (about.sdk - 19).toString())).let { }
        if (about.profile) add(Line(R.string.last_profile))
        if (about.calls) add(Line(R.string.last_calls))
        val asked = asks(about)
        if (asked.any { read[it] == null }) return@buildList add(Line(R.string.last_failed)).let { }
        var none = 0
        for (op in asked) {
            val newest = read[op].orEmpty().maxByOrNull { if (it.runs) Long.MAX_VALUE else it.ended }
            when {
                op == RecordedOp.CLIPBOARD -> clipboard(about, newest)
                op == RecordedOp.MICROPHONE && about.system && about.sdk >= LENGTHS && newest == null -> add(Line(R.string.last_system))
                about.profile && (newest == null || !newest.runs && !recent(about, newest)) -> none++
                else -> sensor(about, op, newest)
            }
        }
        if (about.profile && none == asked.size && asked.isNotEmpty()) add(Line(R.string.last_profile_none))
        // Of a use that is told: beside "none" it would say nothing.
        if (about.shares.isNotEmpty() && any { it.at != null || it.words == R.string.last_now }) add(Line(R.string.last_shared, names = about.shares))
        if (any { it.words == R.string.last_background }) add(Line(R.string.last_background_note))
        if (about.assistant && RecordedOp.MICROPHONE in asked) add(Line(if (about.sdk < LENGTHS) R.string.last_assistant_10 else R.string.last_assistant))
        add(Line(R.string.last_kept))
    }

    private fun MutableList<Line>.sensor(about: About, op: RecordedOp, last: RecordedAccess?) {
        val length = last?.lengthMs
        when {
            last == null -> add(Line(R.string.last_none, op))
            last.runs -> add(Line(R.string.last_now, op))
            ahead(about, last.ended) -> add(Line(R.string.last_ahead, op))
            // Advanced has its own log beside it, which forgets when a call was: and on Android 10 and 11 Android itself shows none of this.
            // And one that began longer ago than a day, as a recorder whose sound came back after a call the day before, would date that call by its beginning.
            !recent(about, last) || about.now - last.began > DAY_MS || about.advanced && about.sdk < DASHBOARD -> add(Line(R.string.last_day, op, last.ended, Form.DAY))
            about.sdk < LENGTHS -> add(Line(if (length == null) R.string.last_ended_unknown else R.string.last_ended, op, last.ended, forMs = length))
            length == null -> add(Line(R.string.last_began_unknown, op, last.began))
            about.sdk >= DASHBOARD && length < 1_000 -> add(Line(R.string.last_began_short, op, last.began))
            else -> add(Line(R.string.last_began, op, last.began, forMs = length))
        }
        if (last?.background == true) add(Line(R.string.last_background, op))
    }

    private fun MutableList<Line>.clipboard(about: About, last: RecordedAccess?) {
        when {
            last == null -> add(Line(R.string.last_clipboard_none))
            ahead(about, last.ended) -> add(Line(R.string.last_ahead, RecordedOp.CLIPBOARD))
            else -> add(Line(if (about.sdk < LENGTHS) R.string.last_clipboard_10 else R.string.last_clipboard, at = last.ended, form = if (recent(about, last)) Form.TIME else Form.DAY))
        }
        if (about.keyboard && about.sdk >= LENGTHS && last != null) add(Line(R.string.last_clipboard_keyboard))
    }

    /** Within the past 24 hours by its end: the window of Android's own privacy screens. */
    private fun recent(about: About, last: RecordedAccess) = !ahead(about, last.ended) && about.now - last.ended <= DAY_MS

    private fun ahead(about: About, at: Long) = at > about.now + AHEAD_MS

    /**
     * Whether [app]'s last use of the microphone is the phone's last call: the default phone app, one with an `InCallService` or one that Android lets
     * take part in calls' screens; and of these only one that [came] with the phone, or a recorder could declare itself one and hide.
     */
    fun callApp(came: Boolean, dialer: Boolean, inCallService: Boolean, inCallExperience: Boolean) = came && (dialer || inCallService || inCallExperience)

    /** Android 12, whose dashboard shows the past 24 hours; and Android 11, whose record has an access's beginning. */
    private const val DASHBOARD = 31
    private const val LENGTHS = 30
    private const val DAY_MS = 24 * 3_600_000L

    /** What the reading and the clock may be apart. */
    private const val AHEAD_MS = 1_000L
}
