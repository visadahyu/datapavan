package org.visadahyu.datapavan.network.activity

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.LogRecord

/** What stands in a sentence on a connection kept open, before its language. */
internal sealed interface KeptValue {
    /** A length of time, in milliseconds. */
    data class Length(val ms: Long) : KeptValue

    /** A moment by the wall clock: a time of day, with its [day] where the time alone would name a later one. */
    data class Time(val wall: Long, val day: Boolean = false) : KeptValue

    data class Size(val bytes: Long) : KeptValue

    /** An app by its UID, as its row calls it. */
    data class App(val uid: Int) : KeptValue

    /** A destination's name or address. */
    data class Place(val name: String) : KeptValue

    /** A WireGuard configuration by the network part's number. */
    data class Tunnel(val number: Long) : KeptValue
}

/** A sentence: its words, with what stands in them; or [many], whose words go by [count], which stands in them. */
internal data class KeptSay(@StringRes val words: Int, val with: List<KeptValue> = emptyList(), @PluralsRes val many: Int? = null, val count: Int = 0) {
    constructor(@StringRes words: Int, vararg with: KeptValue) : this(words, with.toList())
}

/**
 * What "Now" says of an app that kept a connection open while it was not in use (DESIGN §13.3, BH7;
 * docs/spikes/2026-12-bh7-own-connection.md), from the engine's [Snapshot]: pure functions, so that the JVM tests hold every word.
 * It is a fact and no judgement (ADR 0025): that the app did, for how long and until when, with what rhythm and how many bytes.
 * Never what for, never "is open", since the engine can hold open what Android cut off, and never how many times the server began,
 * which on a messenger is close to the number of messages that came in (the maintainer, 2026-12-23).
 */
internal object KeptRows {
    /** From when a window of "Now" reaches back at [snapshot], as the engine counts it: whole minutes, or since the screen came on. */
    private fun begins(snapshot: Snapshot, window: Int): Long = when (window) {
        Snapshot.TEN_MINUTES -> (snapshot.taken / MINUTE - 9) * MINUTE
        Snapshot.HOUR -> (snapshot.taken / MINUTE - 59) * MINUTE
        else -> if (snapshot.screenOnSince == 0L) Long.MAX_VALUE else snapshot.screenOnSince
    }

    /** What is said in [window]: only what lasted into it. */
    fun shown(kept: Snapshot.Kept?, snapshot: Snapshot, window: Int): Snapshot.Kept? = kept?.takeIf { it.until >= begins(snapshot, window) }

    /** Whether the app's row says anything of a connection kept open in [window]. */
    fun any(app: Snapshot.App, snapshot: Snapshot, window: Int): Boolean =
        (app.destinations.map { it.kept } + app.keptAlone.map { it.kept }).any { shown(it, snapshot, window) != null }

    /**
     * Whether what ended while the screen was off says itself what such a connection can be: no row of [apps], those shown above it in [window],
     * says so already.
     */
    fun meansBelow(apps: List<Snapshot.App>, snapshot: Snapshot, window: Int): Boolean = apps.none { any(it, snapshot, window) }

    /** The sentences on one connection, or on several one after another, at the moment [taken]. */
    fun lines(kept: Snapshot.Kept, taken: Long): List<KeptSay> = listOfNotNull(
        // Where its notification could show, or it ran a foreground service that may show none, the user may have used the app all the
        // same: listening, calling, following a route. A player's notification shows though its app may show none.
        KeptSay(
            if (kept.notification || kept.service) R.string.kept_open_off_screen else R.string.kept_open,
            KeptValue.Length(kept.seconds * 1_000L), KeptValue.Time(kept.until, day = taken - kept.until >= DAY),
        ),
        KeptSay(0, many = R.plurals.kept_connections, count = kept.connections).takeIf { kept.connections > 1 },
        when {
            kept.rhythm == 0 -> KeptSay(R.string.kept_uneven)
            !kept.serversBeat -> KeptSay(R.string.kept_rhythm, about(kept.rhythm))
            kept.appSent -> KeptSay(R.string.kept_rhythm_server, about(kept.rhythm))
            else -> KeptSay(R.string.kept_rhythm_server_alone, about(kept.rhythm))
        },
        KeptSay(R.string.kept_bytes, KeptValue.Size(kept.sent), KeptValue.Size(kept.received)),
        // The notification's sentence says that a service ran already.
        when {
            kept.notification -> KeptSay(R.string.kept_notification)
            kept.service -> KeptSay(R.string.kept_service)
            else -> null
        },
    )

    /** A rhythm, which is "about" so long: in seconds under three minutes, else in whole minutes, the nearest. */
    private fun about(seconds: Int): KeptValue.Length = KeptValue.Length((if (seconds < SECONDS) seconds else (seconds + 30) / 60 * 60) * 1_000L)

    /** What is said of the app's connections whose destination is not kept, by route, each under what it is the longest of. */
    fun alone(app: Snapshot.App, snapshot: Snapshot, window: Int): List<KeptSay> = app.keptAlone.flatMap { route ->
        val kept = shown(route.kept, snapshot, window) ?: return@flatMap emptyList()
        val of = if (route.via == LogRecord.VIA_TUNNEL) KeptSay(R.string.kept_longest_tunnel, KeptValue.Tunnel(route.tunnel)) else KeptSay(R.string.kept_longest_tool)
        listOf(of) + lines(kept, snapshot.taken)
    }

    /** What the app is to other apps' push messages, by its [packages]: beside a connection that it kept open, and nowhere else. */
    fun push(packages: List<String>, apps: Map<String, PushApp>): KeptSay? = packages.firstNotNullOfOrNull { apps[it] }?.let { push ->
        KeptSay(
            when (push) {
                PushApp.GOOGLE -> R.string.kept_push_google
                PushApp.GOOGLE_NAME -> R.string.kept_push_google_name
                PushApp.HUAWEI -> R.string.kept_push_huawei
                PushApp.UNIFIED_PUSH -> R.string.kept_push_unified
            },
        )
    }

    /**
     * The first [most] of the destinations [places], which come by their bytes, so that one with something said of it is among them:
     * a rhythm of small messages is often fewer bytes than any other. The order stays the bytes'.
     */
    fun first(places: List<Snapshot.Destination>, most: Int, snapshot: Snapshot, window: Int): List<Snapshot.Destination> {
        val (kept, others) = places.partition { shown(it.kept, snapshot, window) != null }
        val first = (kept.take(most) + others.take((most - kept.size).coerceAtLeast(0))).toSet()
        return places.filter { it in first }
    }

    /** One entry of what ended while the screen was off: whose, where to or by which way, and its sentences. */
    data class Ended(val uid: Int, val to: KeptSay, val lines: List<KeptSay>)

    /**
     * What ended while the screen was off and no other window shows any more, the longest first; of the apps [of] alone, if given.
     * None before the screen came on again.
     */
    fun ended(snapshot: Snapshot, of: ((Int) -> Boolean)?): List<Ended> {
        if (snapshot.offUntil == 0L) return emptyList()
        return snapshot.keptOff.filter { of == null || of(it.uid) }.sortedWith(compareByDescending<Snapshot.KeptOff> { it.route.kept.seconds }.thenBy { it.uid }.thenBy { it.to })
            .map { one ->
                val to = when {
                    one.to.isNotEmpty() -> KeptSay(R.string.kept_off_to, KeptValue.App(one.uid), KeptValue.Place(one.to))
                    one.route.via == LogRecord.VIA_TUNNEL -> KeptSay(R.string.kept_off_tunnel, KeptValue.App(one.uid), KeptValue.Tunnel(one.route.tunnel))
                    else -> KeptSay(R.string.kept_off_tool, KeptValue.App(one.uid))
                }
                Ended(one.uid, to, lines(one.route.kept, snapshot.taken))
            }
    }

    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE

    /** A rhythm of fewer seconds is said in seconds. */
    private const val SECONDS = 180
}
