package org.visadahyu.datapavan.network.activity

import androidx.annotation.StringRes
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.ConnectionLog

/** What an app's history says of its days compared (ADR 0061, decision 4), for the day it shows. */
internal sealed interface PastView {
    /** Nothing is compared, and [why]. */
    data class Not(@StringRes val why: Int) : PastView

    /** The day beside the ones before it, by a log that keeps its records for [retentionDays], or today's by the baseline ([Compared.since]), which marks days whatever the log keeps. */
    data class Read(val compared: Compared, val retentionDays: Int) : PastView

    companion object {
        /** While the other days are being read. */
        val READING = Not(R.string.past_reading)

        /**
         * Why there are no days to read, or null where there are. Under ADR 0047's profile ([profile]) nothing is kept, whatever the
         * user chose before; and a log of one day has no other.
         */
        fun hindrance(profile: Boolean, retentionDays: Int, list: Boolean): PastView? = when {
            profile -> R.string.past_keep_nothing
            retentionDays == 0 -> R.string.past_no_log
            retentionDays == 1 -> R.string.past_needs_30
            // Without the list no day's sums are read or made, and its kinds would all be "not on the list".
            !list -> R.string.split_no_list
            else -> null
        }?.let(::Not)
    }
}

/**
 * One line of the comparison: its words, by themselves or for a [number] of days, and what stands in them after that, in this order:
 * the [sizes] and a [date], as a day since 1970.
 */
internal data class PastSay(
    val words: Int,
    val number: Int? = null,
    val sizes: List<Long> = emptyList(),
    val date: Long? = null,
    val heading: Boolean = false,
)

/** What "Now" says of the apps marked today or yesterday, as pure functions that the JVM tests hold: no number of marks, and no order by them. */
internal object MarkRows {
    /** An app marked that has no row in the time shown: its name, and the day of its history that opens, today's or the one before. */
    data class Quiet(val uid: Int, val name: String, val index: Int)

    /**
     * On an app's row, after all that is said of the time shown, whose split would else be read as today's: what is marked today, called so and in its
     * history's own words, and beside it that Datapavan blocked connections of the app on the days it speaks of, since a pause of that can be the
     * cause; and that it was marked yesterday, whose words stand there.
     */
    fun row(marked: Compared.Marked): List<PastSay> =
        marked.today?.let { of -> listOf(PastSay(R.string.past_marked)) + of.marked.flatMap { PastRows.place(of, it, compares = true) } + listOfNotNull(PastRows.blocked(of)) }.orEmpty() +
            listOfNotNull(marked.yesterday?.let { PastSay(R.string.now_marked_yesterday) })

    /**
     * Those of [marked] with no row among [rows], by [name] in the order of the alphabet: without them an app that sent in the night and
     * was quiet since would have its mark where nobody looks.
     */
    fun quiet(marked: Collection<Compared.Marked>, rows: Set<Int?>, name: (Int) -> String): List<Quiet> = marked
        .filter { it.uid !in rows }
        .map { Quiet(it.uid, name(it.uid), if (it.today != null) 0 else 1) }
        .sortedWith(compareBy<Quiet, String>(java.text.Collator.getInstance()) { it.name }.thenBy { it.uid })
}

/** The comparison's lines, as pure functions that the JVM tests hold: amounts, each with its state and its days; and why nothing is marked. */
internal object PastRows {
    /** The words of what was sent to each place of the ten, by [SendMarks]' order: today, and on an earlier day. */
    private val TODAY = listOf(
        R.string.past_today, R.string.past_today_analytics, R.string.past_today_advertising, R.string.past_today_profiling, R.string.past_today_identification,
        R.string.past_today_location, R.string.past_today_crash, R.string.past_today_no_kind, R.string.past_today_same_company, R.string.past_today_off,
    )
    private val THAT_DAY = listOf(
        R.string.past_that_day, R.string.past_that_day_analytics, R.string.past_that_day_advertising, R.string.past_that_day_profiling,
        R.string.past_that_day_identification, R.string.past_that_day_location, R.string.past_that_day_crash, R.string.past_that_day_no_kind,
        R.string.past_that_day_same_company, R.string.past_that_day_off,
    )

    /** What stands under the title, in sight: the amounts, why nothing is marked, and what the words mean that stand there. */
    fun says(view: PastView): List<PastSay> = when (view) {
        is PastView.Not -> listOf(PastSay(view.why))
        is PastView.Read -> says(view.compared, marksDays(view))
    }

    /** [compares]: whether the log keeps its records long enough for any day to be marked. */
    private fun says(of: Compared, compares: Boolean): List<PastSay> = buildList {
        val marked = if (compares) of.marked else emptyList()
        if (marked.isNotEmpty()) {
            add(PastSay(if (of.over) R.string.past_marked_day else R.string.past_marked, heading = true))
            for (at in marked) addAll(place(of, at, compares))
        }
        // At any size, with no mark and said so below one: all it sent, and each kind it sent to, or may have.
        val others = (0 until SendMarks.NUMBERS).filter { at -> at !in marked && (at == SendMarks.TOTAL || of.beside[at].let { it.sent > 0 || it.besides > 0 }) }
        if (marked.isNotEmpty() && others.isNotEmpty()) add(PastSay(R.string.past_not_marked, heading = true))
        for (at in others) addAll(place(of, at, compares))
        val why = whyNot(of, compares)
        addAll(why)
        if (compares && of.markable && !of.over) add(PastSay(R.string.past_bound, sizes = listOf(SendMarks.bound(of.beside[SendMarks.TOTAL].most, SendMarks.S1))))
        // That no kind is marked for a tracker blocked once says both already.
        if (of.blocked && why.none { it.words == R.string.past_kinds_blocked }) {
            add(PastSay(R.string.past_blocked))
            if (compares && !of.carries) add(PastSay(R.string.past_blocked_first))
        }
        if (of.unnamed) add(PastSay(R.string.past_unnamed))
        of.updated?.let { add(PastSay(R.string.past_updated, date = it)) }
        add(PastSay(R.string.past_means))
        if (any { it.words in MAY }) add(PastSay(R.string.past_may_means))
        if (compares && !of.carries) add(PastSay(R.string.past_mark_means))
    }

    /**
     * How days are compared, the same on every app's page and so behind one tap (the maintainer, 2026-12-28; before, 256 of the page's 590 words
     * at its fullest): what is not in the amounts, the rule of the marks and its limits. What one page alone says, and what a mark does not
     * mean, stays in sight ([says]).
     */
    fun how(view: PastView): List<PastSay> = when (view) {
        is PastView.Not -> emptyList()
        is PastView.Read -> buildList {
            val of = view.compared
            if (of.since != null) {
                add(PastSay(R.string.past_not_compared))
                add(PastSay(R.string.past_since_unnamed))
            }
            // By the log too: a day counts with six hours, and the first one began in the middle.
            add(PastSay(R.string.past_unseen))
            if (marksDays(view) && !of.carries) add(PastSay(R.string.past_rule))
            add(PastSay(R.string.past_limits))
            if (!of.over) add(PastSay(R.string.past_lag))
        }
    }

    /** Whether any day can be marked: by the baseline, or where the log keeps its records long enough. */
    private fun marksDays(view: PastView.Read) = view.compared.since != null || view.retentionDays >= ConnectionLog.KEPT_TO_COMPARE

    /** The lines of what may have gone to a kind, which [R.string.past_may_means] explains. */
    private val MAY = setOf(R.string.past_today_may, R.string.past_that_day_may, R.string.past_may, R.string.past_before_may)

    /** That blocking refused the app something on the days compared: by the baseline, which does not know it apart, why its kinds are held. */
    fun blocked(of: Compared): PastSay? = when {
        of.blocked -> PastSay(R.string.past_blocked)
        of.since != null && of.leftOut -> PastSay(R.string.past_since_kinds_held)
        else -> null
    }

    /**
     * What was sent to one [place] of the ten, and beside it the most on another day, or that Datapavan saw nothing sent there; then
     * what was sent there in the other states, wherever there was any, so that "nothing" is never read as more than it says. Of a kind it
     * is what the connections themselves said, and beside it, on either side, what may have gone there by no name that says it: where that is
     * all there was on the other days, "nothing" is not said of them (the build's review of 2026-12-27, major 1). The number of days stands
     * in it only where they are enough: else it would tell of days on which Datapavan did not see the app.
     */
    fun place(of: Compared, place: Int, compares: Boolean): List<PastSay> = buildList {
        val beside = of.beside[place]
        val total = place == SendMarks.TOTAL
        add(PastSay((if (of.over) THAT_DAY else TODAY)[place], sizes = listOf(beside.sent)))
        if (beside.besides > 0) {
            val words = if (total) (if (of.over) R.string.past_that_day_no_state else R.string.past_today_no_state) else if (of.over) R.string.past_that_day_may else R.string.past_today_may
            add(PastSay(words, sizes = listOf(beside.besides)))
        }
        if (!of.others) return@buildList
        if (of.since != null) {
            val first = of.since[place]?.takeIf { !of.carries }
            add(PastSay(sinceWords(beside.background > 0, total, first != null), sizes = listOfNotNull(beside.background.takeIf { it > 0 }), date = first))
            return@buildList
        }
        val days = (if (total) of.own else of.ownKinds).takeIf { compares && !of.carries && it >= SendMarks.DAYS_TO_COMPARE }
        if (beside.background > 0 || beside.maybe == 0L) {
            add(PastSay(besideWords(of.over, beside.background > 0, total, days != null), days, listOfNotNull(beside.background.takeIf { it > 0 })))
        }
        // Of a kind alone: the total has every byte.
        if (beside.maybe > 0) add(PastSay(if (of.over) R.string.past_before_may else R.string.past_may, sizes = listOf(beside.maybe)))
        fun other(bytes: Long, inAll: Int, there: Int) {
            if (bytes > 0) add(PastSay(if (total) inAll else there, sizes = listOf(bytes)))
        }
        other(beside.notification, R.string.past_with_notification, R.string.past_there_with_notification)
        other(beside.inUse, R.string.past_in_use, R.string.past_there_in_use)
        other(beside.noState, R.string.past_no_state, R.string.past_there_no_state)
    }

    /** The words of the days beside: before an earlier day ([over]), anything sent on them ([any]), in all or to one kind, with their number or without. */
    private fun besideWords(over: Boolean, any: Boolean, total: Boolean, numbered: Boolean): Int = when {
        any && numbered -> if (over) R.plurals.past_before_most else R.plurals.past_most
        any -> if (over) R.string.past_before_most_short else R.string.past_most_short
        total && numbered -> if (over) R.plurals.past_before_nothing else R.plurals.past_nothing
        total -> if (over) R.string.past_before_nothing_short else R.string.past_nothing_short
        numbered -> if (over) R.plurals.past_before_nothing_there else R.plurals.past_nothing_there
        else -> if (over) R.string.past_before_nothing_there_short else R.string.past_nothing_there_short
    }

    /** The same by the baseline, which knows no number of days for the most that it holds, but since when: said where it can be compared. */
    private fun sinceWords(any: Boolean, total: Boolean, dated: Boolean): Int = when {
        any -> if (dated) R.string.past_since_most else R.string.past_since_most_short
        total -> if (dated) R.string.past_since_nothing else R.string.past_since_nothing_short
        else -> if (dated) R.string.past_since_nothing_there else R.string.past_since_nothing_there_short
    }

    /** Why nothing of the day is marked, or none of its kinds: every reason that holds, so that a missing mark is not read as one that says something. */
    private fun whyNot(of: Compared, compares: Boolean): List<PastSay> = buildList {
        if (of.carries) {
            add(PastSay(R.string.past_tool))
            return@buildList
        }
        if (!compares) {
            add(PastSay(R.string.past_needs_30))
            return@buildList
        }
        if (of.out) {
            add(PastSay(R.string.past_out))
            return@buildList
        }
        val learning = of.counted < SendMarks.DAYS_TO_COMPARE
        val held = !learning && of.own < SendMarks.DAYS_TO_COMPARE
        if (learning) add(PastSay(R.plurals.past_learning, of.counted))
        val anew = of.since != null && of.relisted != null && !learning && !held
        if (learning || held || !of.counts || anew) add(PastSay(R.string.past_counts))
        if (held) add(PastSay(R.string.past_held))
        if (!of.counts) add(PastSay(if (of.over) R.string.past_day_not else R.string.past_today_not_yet))
        if (!learning && !held) {
            if (of.leftOut) add(PastSay(if (of.since == null) R.string.past_kinds_held else R.string.past_since_kinds_held))
            if (of.unblocked) add(PastSay(R.string.past_kinds_blocked))
            if (anew) add(PastSay(R.string.past_since_new_list, date = of.relisted))
        }
    }
}
