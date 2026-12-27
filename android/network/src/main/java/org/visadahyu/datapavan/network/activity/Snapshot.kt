package org.visadahyu.datapavan.network.activity

import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.visadahyu.datapavan.network.log.AppState

/**
 * What the live view "Now" draws (ADR 0046, decision 2 (d)), as the engine hands it over
 * ([org.visadahyu.datapavan.network.Engine.nativeActivity]; core/net/src/snapshot.rs, version 11): each app
 * that sent or received in a window, with its bytes by state, those in no state by why, the window while
 * the screen was off, the destinations it reached with each one's route and proxy, and the WireGuard tunnel it went
 * through with its destinations not kept (W7); and what is said of the connections that apps kept open while they were not in
 * use (DESIGN §13.3, BH7); and what was sent to each destination while its app was not used, and the apps that kept sending (ADR 0061). From the engine's memory only; nothing of it is kept. Both sides ship in one build, so earlier versions
 * are refused.
 */
data class Snapshot(
    /** When it was taken, in milliseconds since 1970 (UTC). */
    val taken: Long,
    /** What the latest reading of the states knew: one of [NOTHING_YET], [STATES], [NO_ACCESS], [LOCKED]. */
    val known: Int,
    /** The end of what was told of the states. */
    val toldUntil: Long,
    /** The screen as last told: [SCREEN_OFF], [SCREEN_ON] or [SCREEN_UNKNOWN]. */
    val screen: Int,
    /** When the screen last came on, the start of the window [SINCE_SCREEN_ON]; 0 when not known. */
    val screenOnSince: Long,
    /**
     * The window [WHILE_OFF]: when the screen went off, 0 for no window (it has not gone off since the network part
     * started, or the live memory was cleared since), and when it came on again, 0 while it is still off.
     */
    val offFrom: Long,
    val offUntil: Long,
    val apps: List<App>,
    /** What apps kept open to places that no other window reaches any more, ended in the window [WHILE_OFF]. */
    val keptOff: List<KeptOff> = emptyList(),
) {
    /**
     * What is said of an app that kept a connection open while it was not in use, by the engine's rule
     * (core/net/src/engine/standing.rs). How many of the exchanges the server began is not told: on a messenger that is close to
     * the number of messages that came in (the maintainer, 2026-12-23).
     */
    data class Kept(
        /** From when to when, the last exchange, in milliseconds since 1970. */
        val begun: Long,
        val until: Long,
        /** The seconds in which a connection was open in that time, and how many connections. */
        val seconds: Int,
        val connections: Int,
        /** The seconds between two beats; 0 where there was no rhythm, and the server began some of the exchanges. */
        val rhythm: Int,
        /** Whether the beats are the server's, not the app's. */
        val serversBeat: Boolean,
        /** The bytes of these connections in that time. */
        val sent: Long,
        val received: Long,
        /** Whether the app's notification could show at any time of it. */
        val notification: Boolean,
        /** Whether the app sent anything in it. */
        val appSent: Boolean,
        /** Whether the app ran a foreground service in it, and may not show notifications. */
        val service: Boolean,
    )

    /** A route as the log codes it (LogRecord.Segment.via), for a tunnel with its number, and what is said of the longest connection on it. */
    data class KeptRoute(val via: Int, val tunnel: Long, val kept: Kept)

    /** What the app [uid] kept open to [to], a name or an address, empty where it was left out. */
    data class KeptOff(val uid: Int, val to: String, val route: KeptRoute)

    /**
     * What is said of an app that kept sending, mostly in small packets, by the engine's rule (core/net/src/engine/sending.rs; ADR 0061,
     * decision 3): how it sent, never what. No time of day is in it.
     */
    data class Sending(
        /** How long, in seconds, from the first packet to the last. */
        val seconds: Int,
        /** The packets with a payload that it sent in that time, and their bytes. */
        val packets: Long,
        val bytes: Long,
        /** For how many of the seconds the app was in the background, and for how many its notification could show. */
        val background: Int,
        val notification: Int,
        /** How many such times reach the window, this one among them. */
        val times: Int,
    )

    /** An app, by UID; null for flows Android named no app for. */
    data class App(
        val uid: Int?,
        /** Its state in the last second told, an [AppState] code; [AppState.NOT_YET] while not told. */
        val now: Int,
        /**
         * Whether it is the chain's tool, the user's circumvention tool, which carries the chained apps' traffic. Another
         * tool whose own connections follow R10 is not marked here: the screens know it from the tools' set (unit D).
         */
        val isTool: Boolean,
        /** Whether it went through the tool with its destinations not kept ("Log where these apps connect" off). */
        val throughTool: Boolean,
        /**
         * Its bytes up and down: by window ([TEN_MINUTES], [HOUR], [SINCE_SCREEN_ON], [WHILE_OFF]), then by
         * column ([AppState.NONE], [AppState.IN_USE], [AppState.NOTIFICATION], [AppState.BACKGROUND],
         * [AppState.NOT_YET], then the bytes in no state by why, [reasonColumn]), then up and down: 80
         * numbers.
         */
        val bytes: LongArray,
        val destinations: List<Destination>,
        /**
         * Whether it is a circumvention tool with bytes that have no place in the view's windows (the proxy record's
         * unit D, R10): its own connections' places that "Now" showed only for their window, dropped once it ended,
         * while "Log where apps connect ..." was off and the user had not chosen to log where it connects for itself. The
         * engine says so, the view does not guess it; any tool, chained or not, the same bit as before.
         */
        val serversHidden: Boolean = false,
        /**
         * The WireGuard tunnel it went through with its destinations not kept, by the network part's number; 0 for
         * none.
         */
        val throughTunnel: Long = 0,
        /** What it kept open with the destination not kept, the longest connection of each route. */
        val keptAlone: List<KeptRoute> = emptyList(),
        /** In [TEN_MINUTES], [HOUR] and [SINCE_SCREEN_ON]: the longest time in which it kept sending; null for none (version 10). */
        val sending: List<Sending?> = listOf(null, null, null),
        /**
         * The same of those times alone in some of which it was in the background or its notification could show: one of an hour in use
         * hides none of a minute out of sight.
         */
        val sendingAway: List<Sending?> = listOf(null, null, null),
    ) {
        fun up(window: Int, column: Int): Long = bytes[(window * COLUMNS + column) * 2]
        fun down(window: Int, column: Int): Long = bytes[(window * COLUMNS + column) * 2 + 1]

        override fun equals(other: Any?) = other is App && uid == other.uid && now == other.now &&
            isTool == other.isTool && throughTool == other.throughTool && bytes.contentEquals(other.bytes) &&
            destinations == other.destinations && serversHidden == other.serversHidden &&
            throughTunnel == other.throughTunnel && keptAlone == other.keptAlone && sending == other.sending && sendingAway == other.sendingAway

        override fun hashCode() =
            listOf(
                uid, now, isTool, throughTool, bytes.contentHashCode(), destinations, serversHidden, throughTunnel, keptAlone, sending, sendingAway,
            ).hashCode()
    }

    /** A destination as W3 names it, with its bytes up and down in each window. */
    data class Destination(
        val protocol: Int,
        /** Where the name came from, as the log codes it (LogRecord.Segment.namedBy). */
        val namedBy: Int,
        val ech: Int,
        val dns: Int,
        val cameIn: Boolean,
        val address: InetAddress,
        val port: Int,
        val asn: Long,
        val network: Int,
        val name: String,
        /** The name a DNS answer gave the address, where it differs from [name]; empty otherwise. */
        val dnsName: String,
        val resolver: String,
        /** The organisation behind the address's network, where the organisation table names it. */
        val organisation: String,
        /** Up and down in the windows [TEN_MINUTES], [HOUR] and [SINCE_SCREEN_ON]: 6 numbers. */
        val bytes: List<Long>,
        /** Its route, as the log codes it (LogRecord.Segment.via), and for a tunnel its number. */
        val via: Int = org.visadahyu.datapavan.network.log.LogRecord.VIA_DIRECT,
        val tunnel: Long = 0,
        /** The proxy it went through, read from the connection or inferred (version 4; ADR 0052); null for none. */
        val proxy: org.visadahyu.datapavan.network.log.LogRecord.Proxy? = null,
        /**
         * Whether it is an app's own proxy's first hop that "Now" shows only for its window, its app's first hops not
         * being logged (version 5; ADR 0052, R2), or a circumvention tool's own connection that "Now" shows only so, with
         * no proxy (unit D, R10): the engine decides it, so the screen repeats no rule.
         */
        val shownOnly: Boolean = false,
        /** What is said of a connection to it that the app kept open; null for nothing. */
        val kept: Kept? = null,
        /**
         * Of what was sent to it, what was sent while the app was in the background and while its notification could show, in the
         * same windows: 6 numbers (version 9; ADR 0061). The rest of [bytes] was sent in use, in no state, or is not told yet.
         */
        val away: List<Long> = List(6) { 0L },
    ) {
        /** What was sent to it while the app was in the background, in [window]. */
        fun sentInBackground(window: Int): Long = away[window * 2]

        /** What was sent to it while the app's notification could show, in [window]. */
        fun sentWithNotification(window: Int): Long = away[window * 2 + 1]
    }

    companion object {
        /**
         * Version 11 (BH6): the proxy block is as the log's version 9 writes it, which says which trackers the app itself gave.
         * Version 10 (BH6, ADR 0061, decision 3): after what an app kept open, the times in which it kept sending.
         * Version 9 (BH6, ADR 0061): after each destination's bytes, what was sent to it while its app was not used, by window.
         * Version 8 (DESIGN §13.3, BH7): after each destination, after each app and at the end, what is said of the
         * connections kept open. In version 7 (the proxy record's unit S2) a flow's route may be the network's own proxy
         * (LogRecord.VIA_NETWORK_PROXY), with the shape of version 6 (unit B), whose proxy block's flags are as the log's
         * version 7 writes them.
         */
        const val VERSION: Byte = 11

        const val NOTHING_YET = 0
        const val STATES = 1
        const val NO_ACCESS = 2
        const val LOCKED = 3

        const val SCREEN_OFF = 0
        const val SCREEN_ON = 1
        const val SCREEN_UNKNOWN = 2

        const val TEN_MINUTES = 0
        const val HOUR = 1
        const val SINCE_SCREEN_ON = 2

        /** From the screen going off to its coming on again; it holds no destinations. */
        const val WHILE_OFF = 3
        const val WINDOWS = 4
        const val COLUMNS = 10

        /** Why bytes have no state, in the order of their columns after [AppState.NOT_YET]. */
        val REASONS = listOf(AppState.NO_ACCESS, AppState.LOCKED, AppState.LATE, AppState.NO_APP, AppState.NOT_TOLD)

        /** The column of the bytes in no state for [why], one of [REASONS]. */
        fun reasonColumn(why: Int): Int = AppState.NOT_YET + 1 + REASONS.indexOf(why).also { require(it >= 0) }

        /** The snapshot, or null for bytes that are not exactly one of this version, as when no engine runs. */
        fun parse(bytes: ByteArray): Snapshot? = try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (b.get() != VERSION) {
                null
            } else {
                val taken = b.long
                val known = b.get().toInt() and 0xff
                val toldUntil = b.long
                val screen = b.get().toInt() and 0xff
                val since = b.long
                val offFrom = b.long
                val offUntil = b.long
                val apps = List(count(b.int, b.remaining())) { app(b) }
                val keptOff = List(count(b.short.toInt() and 0xffff, b.remaining())) { keptOff(b) }
                // One row per UID: a UID twice would be two rows with one key (review c1 of W5's third part,
                // screens, nit 10).
                require(apps.map { it.uid }.toSet().size == apps.size)
                // A window that came to an end has a start, and does not end before it.
                val off = offUntil == 0L || (offFrom != 0L && offUntil >= offFrom)
                Snapshot(taken, known, toldUntil, screen, since, offFrom, offUntil, apps, keptOff).takeIf {
                    !b.hasRemaining() && known <= LOCKED && screen <= SCREEN_UNKNOWN && off
                }
            }
        } catch (e: java.nio.BufferUnderflowException) {
            null
        } catch (e: java.net.UnknownHostException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

        /** A count read, refused where it says more than the bytes left could hold. */
        private fun count(count: Int, remaining: Int): Int {
            require(count in 0..remaining)
            return count
        }

        private fun app(b: ByteBuffer): App {
            val uid = b.int.takeIf { it != -1 }
            val now = b.get().toInt() and 0xff
            require(now == AppState.NOT_YET || AppState.isCode(now))
            val flags = b.get().toInt()
            val bytes = LongArray(WINDOWS * COLUMNS * 2) { b.long }
            // The bytes in no state by why add up to the column of no state, in each window and way.
            for (window in 0 until WINDOWS) {
                for (way in 0..1) {
                    val reasons = REASONS.sumOf { bytes[(window * COLUMNS + reasonColumn(it)) * 2 + way] }
                    require(reasons == bytes[(window * COLUMNS + AppState.NONE) * 2 + way])
                }
            }
            val destinations = List(count(b.short.toInt() and 0xffff, b.remaining())) { destination(b) }
            val throughTunnel = b.int.toLong() and 0xffffffffL
            val keptAlone = List(count(b.get().toInt() and 0xff, b.remaining())) { route(b).let { (via, tunnel) -> KeptRoute(via, tunnel, kept(b)) } }
            // Window by window: the longest of all, then the longest of those not in use throughout.
            val sending = List(3) { sending(b, false) to sending(b, true) }
            return App(
                uid, now, flags and 1 != 0, flags and 2 != 0, bytes, destinations, serversHidden = flags and 4 != 0,
                throughTunnel = throughTunnel, keptAlone = keptAlone, sending = sending.map { it.first }, sendingAway = sending.map { it.second },
            )
        }

        /** A route's code and its tunnel's number: a code the engine never writes, or a number beside no tunnel, is refused. */
        private fun route(b: ByteBuffer): Pair<Int, Long> {
            val via = b.get().toInt() and 0xff
            val tunnel = b.int.toLong() and 0xffffffffL
            require(via <= org.visadahyu.datapavan.network.log.LogRecord.VIA_NETWORK_PROXY)
            require((via == org.visadahyu.datapavan.network.log.LogRecord.VIA_TUNNEL) == (tunnel != 0L))
            return via to tunnel
        }

        private fun keptOff(b: ByteBuffer): KeptOff {
            val uid = b.int
            val (via, tunnel) = route(b)
            val to = text(b)
            return KeptOff(uid, to, KeptRoute(via, tunnel, kept(b)))
        }

        private fun kept(b: ByteBuffer): Kept {
            val flags = b.get().toInt() and 0xff
            val begun = b.long
            val until = b.long
            val (seconds, connections, rhythm) = List(3) { b.int }
            // A flag above the fifth, a rhythm said and not given or the other way round, whose it is without one, or a time
            // that does not end after it begins, is none the engine writes.
            require(flags < 32 && (flags and 1 != 0) == (rhythm > 0) && flags and 3 != 2 && begun < until && seconds > 0 && connections > 0)
            return Kept(
                begun, until, seconds, connections, rhythm, serversBeat = flags and 2 != 0, sent = b.long, received = b.long,
                notification = flags and 4 != 0, appSent = flags and 8 != 0, service = flags and 16 != 0,
            )
        }

        /** What is said of a time in which an app kept sending, or null for none; [away] for one in some of which the app was not used. */
        private fun sending(b: ByteBuffer, away: Boolean): Sending? {
            val said = b.get().toInt()
            require(said in 0..1)
            if (said == 0) return null
            val seconds = b.int
            val packets = b.int.toLong() and 0xffffffffL
            val bytes = b.int.toLong() and 0xffffffffL
            val (background, notification, times) = List(3) { b.int }
            // A time with a packet in it, parts of it that are no more than it, and itself among those counted.
            require(seconds > 0 && packets > 0 && background in 0..seconds && notification in 0..seconds - background && times > 0)
            require(!away || background + notification > 0)
            return Sending(seconds, packets, bytes, background, notification, times)
        }

        private fun destination(b: ByteBuffer): Destination {
            val protocol = b.get().toInt() and 0xff
            val namedBy = b.get().toInt() and 0xff
            val ech = b.get().toInt() and 0xff
            val dns = b.get().toInt() and 0xff
            val flags = b.get().toInt() and 0xff
            // Bit 0, came in; bit 1 (version 5), shown here only. No other.
            require(flags and 0xfc == 0)
            val address = InetAddress.getByAddress(ByteArray(b.get().toInt() and 0xff).also { b.get(it) })
            val port = b.short.toInt() and 0xffff
            val asn = b.int.toLong() and 0xffffffffL
            val network = b.get().toInt() and 0xff
            val name = text(b)
            val dnsName = text(b)
            val resolver = text(b)
            val organisation = text(b)
            val bytes = List(6) { b.long }
            val away = List(6) { b.long }
            // Parts of what was sent, never more than it. Told one after the other, so that no sum passes its type.
            for (window in 0..2) {
                val sent = bytes[window * 2]
                require(away[window * 2] in 0..sent && away[window * 2 + 1] in 0..sent - away[window * 2])
            }
            val (via, tunnel) = route(b)
            // The proxy block is the log's, as the engine writes both (`log::push_proxy`).
            val proxy = org.visadahyu.datapavan.network.log.LogRecord.Proxy.read(b, org.visadahyu.datapavan.network.log.LogRecord.VERSION)
            // "Unsure" marks records only: "Now" shows a flow as it is.
            require(proxy?.unsure != true)
            // Shown here only is an app's own proxy's first hop, kept whole: never left out, and of a plain request only
            // one to Android's setting (R7), which the engine never marks otherwise. Or (unit D, R10) a circumvention
            // tool's own connection, with no proxy, at its own address: never one of zeros, which stands for none.
            val shownOnly = flags and 2 != 0
            require(
                !shownOnly || if (proxy == null) {
                    !address.isAnyLocalAddress
                } else {
                    !proxy.leftOut && (proxy.kind != org.visadahyu.datapavan.network.log.LogRecord.PROXY_FORWARD || proxy.setting)
                },
            )
            val said = b.get().toInt()
            require(said in 0..1)
            return Destination(
                protocol, namedBy, ech, dns, flags and 1 != 0, address, port, asn, network,
                name, dnsName, resolver, organisation, bytes, via, tunnel, proxy, shownOnly, if (said == 1) kept(b) else null, away,
            )
        }

        private fun text(b: ByteBuffer): String {
            val bytes = ByteArray(b.get().toInt() and 0xff).also { b.get(it) }
            return String(bytes, Charsets.UTF_8)
        }
    }
}
