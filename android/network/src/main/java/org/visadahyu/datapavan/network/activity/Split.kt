package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * What an app sent, split by its state and by the kinds of its destinations (ADR 0061, decision 2), from the log's records for a
 * day of its history ([of]) and from the engine's memory for a window of "Now" ([now]): every byte is in one [Part], and in it
 * under each kind of its destination, or as having gone where no destination is kept. A blocked connection counts what it did send.
 */
internal data class Split(val parts: List<Part>) {
    /** What was sent in one state. */
    data class Part(
        /** [AppState.BACKGROUND], [AppState.NOTIFICATION], [AppState.IN_USE] or [AppState.NONE]; null for all, where no state is told. */
        val state: Int?,
        val sent: Long,
        val received: Long,
        /** Sent and received with no state, by why, an [AppState] code; in the history alone, since a row of "Now" says it already. */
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
        /**
         * In "Now": sent to no place that the engine still holds, since it keeps such bytes in the app's sum alone, with neither
         * where nor which way they went; and whether any of the app's went through the user's tool or a tunnel so ([routed]).
         */
        val unlisted: Long = 0,
        val routed: Boolean = false,
    )

    /** Where a record's bytes went, as far as the log says. */
    sealed interface Went {
        data class To(val asked: Kinds.Asked) : Went

        /**
         * Through a proxy of the app's own, the destination left out: the trackers that the app itself gave, by their ids
         * ([LogRecord.Proxy.sureTrackers]). The engine keeps others of it too, by a DNS answer's name for the proxy's address, which
         * another app's lookup can have given, by the proxy's own address or by its cover: none of them says where this went.
         * [untold] are the ids of a record that does not say which of them the app gave: it may have gone to any of them, or to none.
         */
        data class Proxied(val trackers: List<Int>, val untold: List<Int> = emptyList()) : Went {
            constructor(proxy: LogRecord.Proxy) : this(proxy.sureTrackers.orEmpty(), if (proxy.sureTrackers == null) proxy.trackers else emptyList())
        }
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
            History.LeftOut.PROXY -> entry.proxy?.let { Went.Proxied(it) } ?: Went.Proxied(emptyList())
            History.LeftOut.THROUGH_TOOL -> Went.ThroughTool
            History.LeftOut.TUNNEL -> Went.ThroughTunnel(entry.tunnel)
            History.LeftOut.DIRECT, History.LeftOut.TOOL_SERVERS, History.LeftOut.NO_ROUTE -> Went.NotKept
        }

        /**
         * Where the bytes to [place] of "Now" went, by the same rule. What the engine shows there of an app's own proxy while its
         * destinations are left out, or once they were, is the proxy, and the log keeps no destination of it either.
         */
        fun went(place: Snapshot.Destination): Went {
            val proxy = place.proxy ?: return Went.To(Kinds.asked(place.namedBy, place.name, place.address.hostAddress.orEmpty(), place.port))
            // One that says where it went, but for a plain request, which goes to its own server unless Android's setting names that.
            val asks = proxy.declared && (proxy.kind != LogRecord.PROXY_FORWARD || proxy.setting)
            if (proxy.leftOut || place.shownOnly || asks && proxy.askedPort < 0) return Went.Proxied(proxy)
            return Went.To(Kinds.asked(place.namedBy, place.name, place.address.hostAddress.orEmpty(), place.port, proxy))
        }

        /** What the list is asked of [place] by [now]. */
        fun hostsOf(place: Snapshot.Destination): List<String> = (went(place) as? Went.To)?.asked?.hosts.orEmpty()

        /**
         * Whether an app's states say when the user was not using it: not those of flows Android named no app for, nor those of
         * an SDK Runtime's number, which reads as in the background while its app is on the screen; nor those of a copy of an app under
         * another [user], as a maker's dual app, whose use Android tells this one nothing of, so that it reads so always.
         */
        fun hasStates(uid: Int?, user: Int = OWN_USER): Boolean = uid != null && ProxyChoice.appOf(uid) == uid && uid / ProxyChoice.PER_USER_RANGE == user

        /** The user whose apps the VPN serves. */
        private val OWN_USER = android.os.Process.myUid() / ProxyChoice.PER_USER_RANGE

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
                val sums = Sums(matches, appGroup, trackers)
                for ((entry, went) in sending) if (here(entry)) sums.count(went, entry.sent)
                val reasons = if (state != AppState.NONE) emptyMap() else all.groupBy { AppState.why(it.state) }
                    .mapValues { (_, of) -> of.sumOf { it.sent } to of.sumOf { it.received } }.toSortedMap()
                return sums.part(state, sent, all.sumOf { it.received }, reasons)
            }
            return Split(if (byState) STATES.mapNotNull(::part) else listOfNotNull(part(null)))
        }

        /**
         * The split of what [app] sent in a [window] of "Now", of its company group [appGroup], from what the engine keeps of each
         * place: the two states in which the app was not used, since a place's bytes in use have no count of their own; the app's
         * history has them, by day. Where nothing that the app sent in the window has a state, all of it is split under none, by
         * the places' whole bytes; but not while some of it waits for a reading that gives states ([known]), or it would stand under
         * none for the moment. None of an SDK Runtime's number, whose states the engine tells as in the background while its app is
         * on the screen (the build's audit of 2026-12-27, M3 and m6).
         */
        fun now(app: Snapshot.App, known: Int, window: Int, appGroup: String?, matches: Map<String, List<TrackerMarks.Match>>, trackers: Kinds.Trackers): Split {
            if (app.uid != null && !hasStates(app.uid)) return Split(emptyList())
            fun part(state: Int?, columns: List<Int>, of: (Snapshot.Destination) -> Long): Part? {
                val sent = columns.sumOf { app.up(window, it) }
                if (sent == 0L) return null
                val sums = Sums(matches, appGroup, trackers)
                val placed = app.destinations.sumOf { place -> of(place).also { if (it > 0) sums.count(went(place), it) } }
                return sums.part(state, sent, columns.sumOf { app.down(window, it) }, unlisted = sent - placed, routed = app.throughTool || app.throughTunnel != 0L)
            }
            // What Android named no app for never gets a state, nor does anything while the readings know none.
            val settled = app.uid == null || known == Snapshot.NO_ACCESS || known == Snapshot.LOCKED || app.up(window, AppState.NOT_YET) == 0L
            if (settled && TOLD.all { app.up(window, it) == 0L }) {
                val state = AppState.NONE.takeIf { app.uid != null }
                return Split(listOfNotNull(part(state, listOf(AppState.NONE, AppState.NOT_YET)) { it.bytes[window * 2] }))
            }
            return Split(
                listOfNotNull(
                    part(AppState.BACKGROUND, listOf(AppState.BACKGROUND)) { it.sentInBackground(window) },
                    part(AppState.NOTIFICATION, listOf(AppState.NOTIFICATION)) { it.sentWithNotification(window) },
                ),
            )
        }

        /** The states in which it is known whether the app was used. */
        private val TOLD = listOf(AppState.BACKGROUND, AppState.NOTIFICATION, AppState.IN_USE)
    }

    /** What was sent in one state, added up by where it went, for an app of [appGroup] and by what the list said of the hosts ([matches]). */
    private class Sums(private val matches: Map<String, List<TrackerMarks.Match>>, private val appGroup: String?, private val trackers: Kinds.Trackers) {
        private val kinds = java.util.EnumMap<Kind, Long>(Kind::class.java)
        private val tunnels = java.util.TreeMap<Long, Long>()
        private var throughTool = 0L
        private var notKept = 0L
        private var byDns = 0L
        private var several = false

        fun count(went: Went, bytes: Long) {
            when (went) {
                is Went.To -> {
                    val told = Kinds.of(went.asked, matches, appGroup, trackers)
                    add(told.kinds, bytes)
                    if (told.byDns) byDns += bytes
                }
                is Went.Proxied -> {
                    val kept = Kinds.ofKept(went.trackers, appGroup, trackers)
                    if (kept.isEmpty()) notKept += bytes
                    add(kept, bytes)
                }
                Went.ThroughTool -> throughTool += bytes
                is Went.ThroughTunnel -> tunnels.merge(went.number, bytes, Long::plus)
                Went.NotKept -> notKept += bytes
            }
        }

        private fun add(to: Set<Kind>, bytes: Long) {
            for (kind in to) kinds.merge(kind, bytes, Long::plus)
            several = several || to.size > 1
        }

        fun part(state: Int?, sent: Long, received: Long, reasons: Map<Int, Pair<Long, Long>> = emptyMap(), unlisted: Long = 0, routed: Boolean = false) =
            Part(state, sent, received, reasons, kinds, throughTool, tunnels, notKept, byDns, several, unlisted.coerceAtLeast(0), routed)
    }
}
