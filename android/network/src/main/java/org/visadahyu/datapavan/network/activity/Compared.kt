package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.DayRecord.State

/** One of the log's days as it is held while days are compared: what [DayRecord.Sums] says of it, in less memory. */
internal class HeldDay(val day: Long, sums: DayRecord.Sums) {
    /** One app's day: its numbers that are not 0, each known by its place. */
    class App(of: DayRecord.App) {
        private val there: Long = (of.sent + of.maybe).withIndex().sumOf { (at, bytes) -> if (bytes == 0L) 0L else 1L shl at }
        private val numbers: LongArray = (of.sent + of.maybe).filter { it != 0L }.toLongArray()
        val leftOut: Long = of.leftOut
        val blocked: Set<String> = of.blocked.mapTo(HashSet()) { it.intern() }

        fun at(state: State, number: Int): Long = at(state.ordinal * DayRecord.NUMBERS + number)

        /** What it may have sent to a kind besides ([DayRecord.App.maybe]). */
        fun maybe(number: Int): Long = at(DayRecord.ALL + number)

        private fun at(place: Int): Long {
            val bit = 1L shl place
            return if (there and bit == 0L) 0 else numbers[(there and (bit - 1)).countOneBits()]
        }
    }

    /** Whether the network part ran, and could tell the apps' states, for long enough that the day counts. */
    val counts: Boolean = sums.hours >= SendMarks.HOURS_TO_COUNT

    /** For how many whole hours it did. */
    val hours: Int = sums.hours

    /** The apps that came back into the VPN on it. */
    val returned: Set<Int> = sums.returned
    val apps: Map<Int?, App> = sums.apps.mapValues { (_, app) -> App(app) }

    /** Whether anything of the day is kept: a day before the log began has nothing, and nothing is said of it. */
    val kept: Boolean = apps.isNotEmpty() || returned.isNotEmpty() || sums.hours > 0

    /** Whether tracker blocking refused anything that day, in any app: then it was on. */
    val blocking: Boolean = apps.values.any { it.blocked.isNotEmpty() }
}

/**
 * What an app sent in the background on one day beside the days kept before it (ADR 0061, decision 4), as a pure function of the
 * days' sums. The marks are [SendMarks]' own; what is here is which days they are asked of, and from when on an app's days can be
 * compared at all:
 * - The number of days is **the app's own:** those that count since it was installed and since it last came back into the VPN; and
 *   for the kinds of destination, after the last day on which its destinations were left out, or a tracker blocked that is not
 *   any more. Fewer than seven, and nothing of it is marked.
 * - What was sent with no state told can have been sent in the background: on the other days it counts towards the most, so that it
 *   can silence a mark, and on the day itself it makes none. So with what may have gone to a kind and no name says for certain
 *   ([DayRecord.App.maybe]).
 * - **No first send to a kind is marked where tracker blocking refused the app anything** on the day or on one that it stands beside: ten
 *   minutes' pause of it, or an hour's allowance of the app, is the user's own tap, and lets through what was held back all along (the
 *   build's review of 2026-12-27, major 2). The total, and a day above the most, go on.
 * - An app that is outside the VPN now has no mark today, nor a number of days: since when it is outside is not known.
 */
internal data class Compared(
    val day: Long,
    /** Whether the day is over. */
    val over: Boolean,
    /** The ten numbers, by their places ([SendMarks]). */
    val beside: List<Beside>,
    /** What is marked, as [SendMarks.judge] says it. */
    val marks: Int,
    /** The phone's days that count before this one. */
    val counted: Int,
    /** Of them, those on which Datapavan could see this app; and those by which its kinds can be compared. */
    val own: Int,
    val ownKinds: Int,
    /** Whether the day itself counts, so far. */
    val counts: Boolean,
    /** Whether anything is kept of a day before it on which the app was installed. */
    val others: Boolean,
    /** Why the kinds are not compared: destinations of these days were not kept; trackers were blocked that are not any more. */
    val leftOut: Boolean,
    val unblocked: Boolean,
    /** Whether tracker blocking refused the app anything on the day or before it. */
    val blocked: Boolean,
    /** Whether anything was sent on the days before it for which Android named no app. */
    val unnamed: Boolean,
    /** Whether the app carries what others send: its days are never marked. */
    val carries: Boolean,
    /** The day of the app's last update, where that is at most seven days before this one. */
    val updated: Long?,
    /**
     * Null by the log. By the baseline ([Baseline.compared]), for each of the ten numbers, the day since which its most is held, and null for one
     * that cannot be compared; and the day on which another list of trackers began a kind anew that is not compared yet.
     */
    val since: List<Long?>? = null,
    val relisted: Long? = null,
    /** Whether the app is outside the VPN now, and nothing of the day says that it was not then. */
    val out: Boolean = false,
) {
    /** One number: what was sent on the day in the background, and the most on a day before it, by the app's state. */
    data class Beside(
        val sent: Long,
        val background: Long,
        val notification: Long = 0,
        val inUse: Long = 0,
        val noState: Long = 0,
        /** The most that may have gone there in a day besides, by no name that says it for certain. */
        val maybe: Long = 0,
        /** The most in a day over the background, no state and what may have gone there together: what a mark is judged by. */
        val most: Long,
        /** What may have been sent there in the background on the day besides: with no state told, or by no name that says it for certain. */
        val besides: Long = 0,
    )

    /** The places that are marked, in their order. */
    val marked: List<Int> get() = (0 until SendMarks.NUMBERS).filter { marks and (SendMarks.first(it) or SendMarks.above(it)) != 0 }

    /** Whether what the app sent in all can be marked on the day. */
    val markable: Boolean get() = counts && !carries && own >= SendMarks.DAYS_TO_COMPARE

    /** What the phone knows of an app beside its days. */
    class App(
        val uid: Int,
        /** The local days on which it was installed and last updated; null where no app holds the UID now, or it never was. */
        val installed: Long?,
        val updated: Long? = null,
        /** Whether it is a circumvention tool or Android's own proxy, whose bytes are other apps' too. */
        val carries: Boolean = false,
        /** Whether it is outside the VPN now. */
        val out: Boolean = false,
        /** Whether an SDK, by its Maven coordinates, is blocked in the app now. */
        val blockedNow: (String) -> Boolean = { false },
    )

    /** An app marked today or yesterday, each as it was then; null for the day on which it is not. */
    data class Marked(val uid: Int, val today: Compared?, val yesterday: Compared?)

    companion object {
        /** The first sends to a kind, as [SendMarks.judge] says them: all but the one in all. */
        private val FIRST_TO_A_KIND: Int = (SendMarks.FIRST_KIND until SendMarks.NUMBERS).sumOf { SendMarks.first(it) }

        /** The phone's days that count before [day], by the [days] kept. */
        fun counted(day: Long, days: Map<Long, HeldDay>): Int = days.values.count { it.counts && it.day in day - (SendMarks.LOG_DAYS - 1) until day }

        /** The apps marked today or yesterday, by the [days] kept; [app] is asked only of those that sent anything in the background then. */
        fun marked(today: Long, days: Map<Long, HeldDay>, app: (Int) -> App): List<Marked> {
            val asked = listOf(today, today - 1).mapNotNull(days::get).filter { it.counts }
            val uids = asked.flatMap { day -> day.apps.filter { (uid, sent) -> Split.hasStates(uid) && sent.at(State.BACKGROUND, SendMarks.TOTAL) > 0 }.keys }.filterNotNull().distinct()
            return uids.mapNotNull { uid ->
                val phones = app(uid)
                fun on(day: Long): Compared? = of(day, today, days, phones).takeIf { it.marks != 0 }
                Marked(uid, on(today), on(today - 1)).takeIf { it.today != null || it.yesterday != null }
            }
        }

        /** The apps marked on one [day] by [values], as [marked] asks of them. */
        fun markedOn(day: Long, today: Long, days: Map<Long, HeldDay>, values: SendMarks.Values, app: (Int) -> App): Set<Int> = days[day]?.takeIf { it.counts }?.apps.orEmpty()
            .filter { (uid, sent) -> Split.hasStates(uid) && sent.at(State.BACKGROUND, SendMarks.TOTAL) > 0 }.keys.filterNotNull()
            .filterTo(HashSet()) { uid -> of(day, today, days, app(uid), values).marks != 0 }

        /** The app's [day] beside the ones before it, among the [days] kept, marked by [values]; [today] is the last of them. */
        fun of(day: Long, today: Long, days: Map<Long, HeldDay>, app: App, values: SendMarks.Values = SendMarks.S1): Compared {
            val judged = days[day]
            // Records older than the installation are another app's, which held the number (the build's audit, m7).
            val from = maxOf(day - (SendMarks.LOG_DAYS - 1), app.installed ?: Long.MIN_VALUE)
            val then = judged?.apps?.get(app.uid)?.takeIf { day >= from }
            val before = days.values.filter { it.day in from until day && it.kept }
            val upTo = before + listOfNotNull(judged)
            fun countedSince(first: Long) = before.count { it.counts && it.day >= first }
            fun last(such: (HeldDay) -> Boolean): Long = upTo.filter(such).maxOfOrNull { it.day } ?: Long.MIN_VALUE

            val since = last { app.uid in it.returned }
            // Less than a first send to a tracker can hide none (M8).
            val gone = last { (it.apps[app.uid]?.leftOut ?: 0) >= SendMarks.FIRST_TRACKER }
            // Of a day that is over it is not known what was blocked then, but that something was says that blocking was on (M1).
            val blocking = day == today || judged?.blocking == true
            val freed = last { of -> of.apps[app.uid]?.blocked.orEmpty().any { !(blocking && app.blockedNow(it)) } }
            val out = app.out && (day == today || then == null)
            val seen = if (out) 0 else countedSince(since)
            fun countedAfter(hold: Long): Int = if (hold == Long.MIN_VALUE || out) seen else countedSince(maxOf(since, hold + 1))
            val afterGone = countedAfter(gone)
            val afterFreed = countedAfter(freed)
            val ownKinds = minOf(afterGone, afterFreed)

            val others = before.mapNotNull { it.apps[app.uid] }
            fun most(of: (HeldDay.App) -> Long): Long = others.maxOfOrNull(of) ?: 0
            val beside = List(SendMarks.NUMBERS) { at ->
                Beside(
                    sent = then?.at(State.BACKGROUND, at) ?: 0,
                    besides = then?.let { it.at(State.NONE, at) + it.maybe(at) } ?: 0,
                    background = most { it.at(State.BACKGROUND, at) },
                    notification = most { it.at(State.NOTIFICATION, at) },
                    inUse = most { it.at(State.IN_USE, at) },
                    noState = most { it.at(State.NONE, at) },
                    maybe = most { it.maybe(at) },
                    most = most { it.at(State.BACKGROUND, at) + it.at(State.NONE, at) + it.maybe(at) },
                )
            }
            val held = when {
                judged?.counts != true || app.carries || seen < SendMarks.DAYS_TO_COMPARE -> SendMarks.ALL_HELD
                ownKinds < SendMarks.DAYS_TO_COMPARE -> SendMarks.KINDS_HELD
                else -> 0
            }
            val marks = SendMarks.judge(LongArray(SendMarks.NUMBERS) { beside[it].sent }, LongArray(SendMarks.NUMBERS) { beside[it].most }, held, values)
            val blocked = upTo.any { it.apps[app.uid]?.blocked.orEmpty().isNotEmpty() }
            return Compared(
                day = day,
                over = day < today,
                beside = beside,
                marks = if (blocked) marks and FIRST_TO_A_KIND.inv() else marks,
                counted = counted(day, days),
                own = seen,
                ownKinds = ownKinds,
                counts = judged?.counts == true,
                others = before.isNotEmpty(),
                leftOut = afterGone < SendMarks.DAYS_TO_COMPARE,
                unblocked = afterFreed < SendMarks.DAYS_TO_COMPARE,
                blocked = blocked,
                unnamed = before.any { of -> of.apps[null]?.let { app -> State.entries.any { app.at(it, SendMarks.TOTAL) > 0 } } == true },
                carries = app.carries,
                out = out,
                updated = app.updated?.takeIf { day - it in 0..SendMarks.DAYS_HELD },
            )
        }
    }
}
