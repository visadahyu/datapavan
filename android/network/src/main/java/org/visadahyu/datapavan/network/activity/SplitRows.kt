package org.visadahyu.datapavan.network.activity

import androidx.annotation.StringRes
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState

/**
 * One line of the split by kind of destination (ADR 0061, decision 2): its words, and what stands in them, in this order: the
 * sizes, a WireGuard configuration's name by its number, and why bytes have no state.
 */
internal data class SplitSay(
    @StringRes val words: Int,
    val sizes: List<Long> = emptyList(),
    val tunnel: Long? = null,
    val why: Int? = null,
    val heading: Boolean = false,
)

/** The split's lines, as pure functions that the JVM tests hold. */
internal object SplitRows {
    /**
     * For each state in which the app sent anything, how much that was, then each kind on a line of its own, as Datapavan knows
     * it and never as what it means; and last what the split cannot see. A null [split], the tracker list not having been read,
     * is said, and nothing is split.
     */
    fun says(split: Split?): List<SplitSay> {
        if (split == null) return listOf(SplitSay(R.string.split_no_list))
        if (split.parts.isEmpty()) return emptyList()
        return split.parts.flatMap { inAll(it) + kinds(it) } + several(split) + SplitSay(R.string.cannot_see_split)
    }

    /**
     * The same on an app's row in "Now", where how much was sent in each state stands above it already, and what the split cannot see
     * is said once at the view's end. Nothing without a list, which the view says once too.
     */
    fun now(split: Split?): List<SplitSay> = split?.parts.orEmpty().flatMap(::kinds) + split?.let(::several).orEmpty()

    private fun several(split: Split): List<SplitSay> = listOfNotNull(SplitSay(R.string.split_several).takeIf { split.parts.any { it.several } })

    /** How much was sent and received in a part's state, and for none why. */
    private fun inAll(part: Split.Part): List<SplitSay> {
        val words = when (part.state) {
            AppState.BACKGROUND -> R.string.now_bytes_background
            AppState.NOTIFICATION -> R.string.now_bytes_notification
            AppState.IN_USE -> R.string.now_bytes_in_use
            null -> R.string.now_destination_bytes
            else -> return part.reasons.map { (why, bytes) -> SplitSay(R.string.now_bytes_none, bytes.toList(), why = why) }
        }
        return listOf(SplitSay(words, listOf(part.sent, part.received)))
    }

    /** A part's heading and its lines: each kind, then what went where no destination is kept, then what rests on a DNS answer. */
    private fun kinds(part: Split.Part): List<SplitSay> = buildList {
        val heading = when (part.state) {
            AppState.BACKGROUND -> R.string.split_background
            AppState.NOTIFICATION -> R.string.split_notification
            AppState.IN_USE -> R.string.split_in_use
            null -> R.string.split_all
            else -> R.string.split_no_state
        }
        add(SplitSay(heading, heading = true))
        for ((kind, bytes) in part.kinds) add(SplitSay(words(kind), listOf(bytes)))
        if (part.throughTool > 0) add(SplitSay(R.string.split_tool, listOf(part.throughTool)))
        for ((tunnel, bytes) in part.throughTunnel) add(SplitSay(R.string.split_tunnel, listOf(bytes), tunnel))
        if (part.notKept > 0) add(SplitSay(R.string.split_left_out, listOf(part.notKept)))
        // One line, since "Now" has no amount for each way.
        if (part.unlisted > 0) add(SplitSay(if (part.routed) R.string.split_rest else R.string.split_gone, listOf(part.unlisted)))
        if (part.byDns > 0) add(SplitSay(R.string.split_by_dns, listOf(part.byDns)))
    }

    /** What is said of the bytes sent to a kind of destination. */
    @StringRes
    fun words(kind: Kind): Int = when (kind) {
        Kind.ANALYTICS -> R.string.split_analytics
        Kind.ADVERTISEMENT -> R.string.split_advertising
        Kind.PROFILING -> R.string.split_profiling
        Kind.IDENTIFICATION -> R.string.split_identification
        Kind.LOCATION -> R.string.split_location
        Kind.CRASH_REPORTING -> R.string.split_crash
        Kind.LEFT_OPEN -> R.string.split_no_kind
        Kind.SAME_COMPANY -> R.string.split_same_company
        Kind.OTHER -> R.string.split_other
        Kind.NO_NAME -> R.string.split_no_name
    }
}
