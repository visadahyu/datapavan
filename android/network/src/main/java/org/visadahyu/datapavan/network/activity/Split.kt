package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * What an app sent, split by its state and by the kinds of its destinations (ADR 0061, decision 2), from the log's records: every
 * byte the app sent is in one [Part], and in it under each kind of its destination, or as having gone where the log keeps no
 * destination. A blocked connection counts what it did send.
 */
internal data class Split(val parts: List<Part>) {
    /** What was sent in one state. */
    data class Part(
        /** [AppState.BACKGROUND], [AppState.NOTIFICATION], [AppState.IN_USE] or [AppState.NONE]; null for all, where no state is told. */
        val state: Int?,
        val sent: Long,
        val received: Long,
        /** Sent and received with no state, by why: an [AppState] code. */
        val reasons: Map<Int, Pair<Long, Long>>,
        /** Sent to each kind: a destination of several counts under each. */
        val kinds: Map<Kind, Long>,
        /** Sent through the user's tool, and through each WireGuard tunnel by its number, with the destination not kept. */
        val throughTool: Long,
        val throughTunnel: Map<Long, Long>,
        /** Sent where the destination was not kept for another reason. */
        val notKept: Long,
        /** Of what has a destination, how much went to ones named by a DNS answer alone. */
        val byDns: Long,
        /** Whether a destination counts under more than one kind. */
        val several: Boolean,
    )

    /** Where a record's bytes went, as far as the log says. */
    sealed interface Went {
        data class To(val asked: Kinds.Asked) : Went

        /**
         * Through a proxy of the app's own, the destination left out: the trackers that the app itself gave, by their ids
         * ([LogRecord.Proxy.sureTrackers]). The engine keeps others of it too, by a DNS answer's name for the proxy's address, which
         * another app's lookup can have given, by the proxy's own address or by its cover: none of them says where this went.
         */
        data class Proxied(val trackers: List<Int>) : Went
        data object ThroughTool : Went
        data class ThroughTunnel(val number: Long) : Went

        /** Left out, by the user's switch, of an app sent through the tool or a tunnel, or of the tool itself. */
        data object NotKept : Went
    }

    companion object {
        /** The states, in the order in which they are told: what went while the app was not used comes first. */
        private val STATES = listOf(AppState.BACKGROUND, AppState.NOTIFICATION, AppState.IN_USE, AppState.NONE)

        /** Where [entry]'s bytes went, its app being a circumvention tool ([tool]) or not. */
        fun went(entry: History.Entry, tool: Boolean): Went = when (History.leftOut(entry, tool)) {
            null -> Went.To(Kinds.asked(entry.namedBy, entry.name, entry.address, entry.port, entry.proxy))
            History.LeftOut.PROXY -> Went.Proxied(entry.proxy?.sureTrackers.orEmpty())
            History.LeftOut.THROUGH_TOOL -> Went.ThroughTool
            History.LeftOut.TUNNEL -> Went.ThroughTunnel(entry.tunnel)
            History.LeftOut.DIRECT, History.LeftOut.TOOL_SERVERS, History.LeftOut.NO_ROUTE -> Went.NotKept
        }

        /**
         * Whether an app's states say when the user was not using it: not those of flows Android named no app for, nor those of
         * an SDK Runtime's number, which reads as in the background while its app is on the screen.
         */
        fun hasStates(uid: Int?): Boolean = uid != null && ProxyChoice.appOf(uid) == uid

        /** The split of [entries], of the app [uid] and its company group [appGroup]. */
        fun of(entries: List<History.Entry>, uid: Int?, tool: Boolean, appGroup: String?, trackers: Kinds.Trackers): Split {
            val sending = entries.filter { it.sent > 0 }.map { it to went(it, tool) }
            val matches = trackers.matching(sending.flatMap { (_, went) -> (went as? Went.To)?.asked?.hosts.orEmpty() }.distinct())
            val byState = hasStates(uid)
            fun part(state: Int?): Part? {
                fun here(entry: History.Entry) = state == null || AppState.of(entry.state) == state
                val all = entries.filter(::here)
                val sent = all.sumOf { it.sent }
                if (sent == 0L) return null
                val kinds = java.util.EnumMap<Kind, Long>(Kind::class.java)
                val tunnels = java.util.TreeMap<Long, Long>()
                var (throughTool, notKept, byDns) = listOf(0L, 0L, 0L)
                var several = false
                fun count(to: Set<Kind>, bytes: Long) {
                    for (kind in to) kinds.merge(kind, bytes, Long::plus)
                    several = several || to.size > 1
                }
                for ((entry, went) in sending) if (here(entry)) when (went) {
                    is Went.To -> {
                        val told = Kinds.of(went.asked, matches, appGroup, trackers)
                        count(told.kinds, entry.sent)
                        if (told.byDns) byDns += entry.sent
                    }
                    is Went.Proxied -> {
                        val kept = Kinds.ofKept(went.trackers, appGroup, trackers)
                        if (kept.isEmpty()) notKept += entry.sent
                        count(kept, entry.sent)
                    }
                    Went.ThroughTool -> throughTool += entry.sent
                    is Went.ThroughTunnel -> tunnels.merge(went.number, entry.sent, Long::plus)
                    Went.NotKept -> notKept += entry.sent
                }
                val reasons = if (state != AppState.NONE) emptyMap() else all.groupBy { AppState.why(it.state) }
                    .mapValues { (_, of) -> of.sumOf { it.sent } to of.sumOf { it.received } }.toSortedMap()
                return Part(state, sent, all.sumOf { it.received }, reasons, kinds, throughTool, tunnels, notKept, byDns, several)
            }
            return Split(if (byState) STATES.mapNotNull(::part) else listOfNotNull(part(null)))
        }
    }
}
