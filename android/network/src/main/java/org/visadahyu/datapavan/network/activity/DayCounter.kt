package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.DayCount
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * What each app sent on one day, in the numbers by which its days are compared (ADR 0061, decision 4), from the day's records as
 * the log reads them, a part at a time. Kinds are those that are sure ([Kinds.Told.sure]).
 *
 * - **What only a DNS answer names as a tracker** is in the total and in no kind, since another app's lookup can have given the name; and
 *   not off the list either, since it may be that tracker. What it may have gone to is kept by itself ([DayRecord.App.maybe]), and so is
 *   what had no name at all in a WireGuard tunnel, where no hello is read. So a day on which the names come from elsewhere, as when the
 *   user turns the tunnel on or off for an app, is no first send and no day above the most; an app's lookups can silence a kind for
 *   another app, and never bring a mark on it (the build's review of 2026-12-27, major 1).
 * - What went through the user's tool or a tunnel with its destination left out is in the totals and in no kind, and is counted by
 *   itself ([DayRecord.App.leftOut]). A flow through a proxy of the app's own counts by the trackers the engine kept of it, and with
 *   none as not on the list: the app chooses its proxies, and must not be able to take its kinds out of every comparison by one.
 *   Where a record does not say which of them the app itself gave, it counts so too, and what may have gone to each kind is kept
 *   by itself ([DayRecord.App.maybe]).
 * - Records older than the app's installation are another app's, which held its UID before.
 * - A number whose states say nothing of use has all it sent under no state ([Split.hasStates]).
 */
internal class DayCounter(
    private val trackers: Kinds.Trackers,
    /** The company group of the app with a UID, null where it is not known. */
    private val groupOf: (Int) -> String?,
    /** When the app that holds a UID now was installed, null where none does. */
    private val installedAt: (Int) -> Long?,
) : DayCount {
    private class Counting {
        val sent = LongArray(DayRecord.ALL)
        val maybe = LongArray(DayRecord.NUMBERS)
        var leftOut = 0L
        val blocked = HashSet<String>()
    }

    /** The numbers, and by which company and which installation of each app they were counted. */
    private class Numbers : DayCount.Counted {
        val apps = HashMap<Int?, Counting>()
        val groups = HashMap<Int, String?>()
        val installed = HashMap<Int, Long?>()
    }

    private var numbers = Numbers()

    /** What the list said of the hosts of the last parts: at most [HOSTS] of them, and none once the day is counted. */
    private var matches = HashMap<String, List<TrackerMarks.Match>>()

    /** What is known of a UID, null too, asked once. */
    private fun <V> HashMap<Int, V>.once(uid: Int, ask: (Int) -> V): V {
        if (uid !in this) put(uid, ask(uid))
        return getValue(uid)
    }

    override fun take(records: List<LogRecord>) {
        val own = records.filterIsInstance<LogRecord.Segment>().filter { it.up > 0 || it.blocked }.filter { segment ->
            val since = segment.uid?.let { numbers.installed.once(ProxyChoice.appOf(it), installedAt) }
            since == null || segment.start >= since
        }
        val going = own.map { it to Split.went(History.entry(it), tool = false) }
        val hosts = going.flatMapTo(LinkedHashSet()) { (_, went) -> (went as? Split.Went.To)?.asked?.hosts.orEmpty() }
        if (matches.size + hosts.size > HOSTS) matches = HashMap()
        matches.putAll(trackers.matching(hosts.filter { it !in matches }))
        for ((segment, went) in going) count(segment, went)
    }

    private fun count(segment: LogRecord.Segment, went: Split.Went) {
        val uid = segment.uid
        val app = numbers.apps.getOrPut(uid) { Counting() }
        if (segment.blocked) app.blocked += segment.blockedSdk
        if (segment.up <= 0) return
        val group = uid?.let { numbers.groups.once(ProxyChoice.appOf(it), groupOf) }
        // What it may have gone to besides, which the names do not say for certain.
        var maybe = emptySet<Kind>()
        val kinds = when (went) {
            is Split.Went.To -> {
                val told = Kinds.of(went.asked, matches, group, trackers)
                val sure = told.sure.filter { it.tracker }.toSet()
                val besides = if (!went.asked.named && sure.isEmpty() && segment.via == LogRecord.VIA_TUNNEL) Kinds.ANY_TRACKER else told.kinds.filter { it.tracker }.toSet() - sure
                // With no tracker that is sure, it may as well have been off the list.
                maybe = if (besides.isEmpty() || sure.isNotEmpty()) besides else besides + Kind.OTHER
                if (besides.isEmpty()) told.sure else sure
            }
            is Split.Went.Proxied -> {
                maybe = Kinds.possible(went.untold, group, trackers)
                Kinds.ofKept(went.trackers, group, trackers).ifEmpty { setOf(Kind.NO_NAME) }
            }
            // The last only of an app that the user sends through the tool or a tunnel, or of the tool.
            Split.Went.ThroughTool, is Split.Went.ThroughTunnel, Split.Went.NotKept -> {
                app.leftOut += segment.up
                emptySet<Kind>()
            }
        }
        val state = if (Split.hasStates(uid)) stateOf(segment.state) else DayRecord.State.NONE
        for (number in kinds.mapTo(sortedSetOf(TOTAL)) { numberOf(it) }) app.sent[state.ordinal * DayRecord.NUMBERS + number] += segment.up
        // In the other two states it is no most that a day is judged by.
        if (state == DayRecord.State.BACKGROUND || state == DayRecord.State.NONE) for (kind in maybe) app.maybe[numberOf(kind)] += segment.up
    }

    /** A copy: the count may go on ([goOn]) while a screen still holds these. */
    override fun apps(): Map<Int?, DayRecord.App> = numbers.apps.mapValues { (_, app) -> DayRecord.App(app.sent.toList(), app.leftOut, app.blocked.toSet(), app.maybe.toList()) }

    override fun counted(): DayCount.Counted = numbers

    /** Not where an app was installed, removed or signed otherwise since: what an earlier holder of its UID sent is not its own. */
    override fun goOn(counted: DayCount.Counted): Boolean {
        if (counted !is Numbers || counted.groups.any { (uid, group) -> groupOf(uid) != group } || counted.installed.any { (uid, at) -> installedAt(uid) != at }) return false
        numbers = counted
        return true
    }

    companion object {
        /** The place of what was sent in all, among an app's numbers for a state. */
        const val TOTAL = 0

        /** The place of what was not on the list or had no name seen, which are compared as one. */
        const val OFF_LIST = DayRecord.NUMBERS - 1

        private const val HOSTS = 4_096

        /** The place of a kind among an app's numbers for a state. */
        fun numberOf(kind: Kind): Int = when (kind) {
            Kind.OTHER, Kind.NO_NAME -> OFF_LIST
            else -> kind.ordinal + 1
        }

        private fun stateOf(code: Int): DayRecord.State = when (AppState.of(code)) {
            AppState.BACKGROUND -> DayRecord.State.BACKGROUND
            AppState.NOTIFICATION -> DayRecord.State.NOTIFICATION
            AppState.IN_USE -> DayRecord.State.IN_USE
            else -> DayRecord.State.NONE
        }
    }
}
