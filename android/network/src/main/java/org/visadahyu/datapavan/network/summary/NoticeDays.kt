package org.visadahyu.datapavan.network.summary

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * How often the opt-in notice may speak of marks: the bound that each phone holds for itself, as pure functions of days (ADR 0046,
 * decision 4; the maintainer's decision of 2026-12-27, by the research lane's F1 plan). Nobody knows how often marks come on phones in daily
 * use, so the notice takes the strictest set of amounts ([org.visadahyu.datapavan.network.activity.SendMarks.S3]), and by it:
 * - **it counts none before 30 days that count,** today not among them;
 * - **an app with marks on three of the last 28 days** is not counted any more. This rule comes first, or one app could silence the notice
 *   about all others;
 * - **the phone:** once marks of the apps still counted came on more than four of its last 28 days, it counts none.
 *
 * "The last 28 days" are those before the day that is asked about, by the calendar, and both rules end by themselves as they pass. Kept
 * are only the days that the rules can still need: of an app the last four with a mark, of the phone the last six with a counted one,
 * the day asked about among them; and how many days that count there were, no further than 30.
 */
internal data class NoticeDays(
    /** By app, the days on which it was marked, in their order, as days since 1970. */
    val marked: Map<Int, List<Long>> = emptyMap(),
    /** The days on which a mark was counted, whether the notice spoke of it or not. */
    val counted: List<Long> = emptyList(),
    /** The last day that is over and was looked at. */
    val until: Long,
    /** How many days that count there were before [until] and on it, at most [LEARNED]: for the log, which keeps fewer. */
    val learned: Int = 0,
) {
    /** Whether the notice counts no mark on [day], too many having come before it. */
    fun stopped(day: Long): Boolean = counted.count { it in day - DAYS until day } > MOST_DAYS

    /** Whether the app has had marks on too many days before [day] to be counted on it. */
    fun leaves(uid: Int, day: Long): Boolean = marked[uid].orEmpty().count { it in day - DAYS until day } >= APPS_DAYS

    /**
     * The apps [uids] are marked on [day], after [learned] days that count; the days come in their order, and only the last of them again.
     * With it the apps that the notice counts.
     */
    fun with(day: Long, uids: Set<Int>, learned: Int): Pair<NoticeDays, Set<Int>> {
        val still = if (learned < LEARNED) emptySet() else uids.filterNotTo(HashSet()) { leaves(it, day) }
        val next = copy(
            marked = (marked + uids.associateWith { uid -> marked[uid].orEmpty().and(day, APPS_DAYS + 1) }).mapValues { (_, days) -> days.filter { it >= day - DAYS } }.filterValues { it.isNotEmpty() },
            counted = (if (still.isEmpty()) counted else counted.and(day, MOST_DAYS + 2)).filter { it >= day - DAYS },
        )
        return next to if (stopped(day)) emptySet() else still
    }

    /** Without the days before [first], which no bound looks at any more; null where that leaves no day. */
    fun since(first: Long): NoticeDays? =
        copy(marked = marked.mapValues { (_, days) -> days.filter { it >= first } }.filterValues { it.isNotEmpty() }, counted = counted.filter { it >= first })
            .takeIf { until >= first || it.marked.isNotEmpty() || it.counted.isNotEmpty() }

    /** Without the apps that are [gone]. */
    fun without(gone: (Int) -> Boolean): NoticeDays = copy(marked = marked.filterKeys { !gone(it) })

    /** As it is sealed: [parse] reads it. */
    fun bytes(): ByteArray {
        val b = ByteBuffer.allocate(1 + 8 + 1 + 1 + 8 * counted.size + 4 + marked.values.sumOf { 4 + 1 + 8 * it.size }).order(ByteOrder.LITTLE_ENDIAN)
        fun put(days: List<Long>) {
            b.put(days.size.toByte())
            days.forEach(b::putLong)
        }
        b.put(VERSION).putLong(until).put(learned.toByte())
        put(counted)
        b.putInt(marked.size)
        for ((uid, days) in marked.entries.sortedBy { it.key }) {
            b.putInt(uid)
            put(days)
        }
        return b.array()
    }

    companion object {
        const val VERSION: Byte = 1

        /** The notice counts no mark before so many days that count. */
        const val LEARNED = 30

        /** How far back the bounds look. */
        const val DAYS = 28

        /** From marks on so many of them on, an app is not counted. */
        const val APPS_DAYS = 3

        /** With counted marks on more of them than this, none is. */
        const val MOST_DAYS = 4

        private fun List<Long>.and(day: Long, most: Int): List<Long> = (filter { it != day } + day).sorted().takeLast(most)

        /** What [bytes] hold, or null where they are none that this reads. */
        fun parse(bytes: ByteArray): NoticeDays? = try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(b.get() == VERSION)
            val until = b.long
            val learned = b.get().toInt().also { require(it in 0..LEARNED) }
            fun days(most: Int): List<Long> = List(b.get().toInt().also { require(it in 0..most) }) { b.long }.also { require(it == it.distinct().sorted()) }
            val counted = days(MOST_DAYS + 2)
            val marked = LinkedHashMap<Int, List<Long>>()
            repeat(b.int.also { require(it in 0..b.remaining()) }) {
                val uid = b.int.also { require(it >= 0 && it !in marked) }
                marked[uid] = days(APPS_DAYS + 1).also { require(it.isNotEmpty()) }
            }
            require(!b.hasRemaining())
            NoticeDays(marked, counted, until, learned)
        } catch (e: BufferUnderflowException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
