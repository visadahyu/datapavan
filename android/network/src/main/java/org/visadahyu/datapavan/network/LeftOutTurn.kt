package org.visadahyu.datapavan.network

import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState

/**
 * When the running tunnel takes a changed list of the apps left out (ADR 0041, amended on 2026-12-22). A tunnel set up again
 * for another list has a moment in which Android lets every app inside go out directly, the ones sent through a tool or a
 * WireGuard configuration among them, and no call avoids it (ADR 0044's amendment of that day); and it ends every connection of
 * every app inside, since Android gives another list another VPN network. So all the changes of one visit to the list are taken
 * together, at a moment that has the least to lose, and as late as the user wants.
 */
internal enum class LeftOutTurn(val word: String) {
    /** Nothing was asked yet: the user is still at the list, or the tunnel has it as it is. */
    NONE("none"),

    /** Once nothing moved for some seconds for the apps that a setup is to spare ([QuietMoment]). */
    QUIET("quiet"),

    /** At once, as the user asked. */
    NOW("now"),

    /** With the tunnel's next start, or the next setup that something else asks for. */
    NEXT_START("next");

    companion object {
        /**
         * Whether a setup takes the user's list where it [differs] from the tunnel's: one that is made for a network or for the list,
         * one moment for both; not one [forRoutes] alone ([TunnelRoutes]), of which "at the next start" was told nothing.
         */
        fun takes(differs: Boolean, forRoutes: Boolean): Boolean = differs && !forRoutes

        fun of(word: String?): LeftOutTurn = entries.firstOrNull { it.word == word } ?: NOW

        /**
         * For how long at the most a changed list waits for a quiet moment ([QUIET]); null for as long as it takes. A list that
         * [takesBack] an app may not wait for good: until then that app goes out past Datapavan, and one app that never rests, by
         * chance or on purpose, could hold it off for hours. Ten minutes where no app goes through a tool or a tunnel ([spare]); an
         * hour where one does ([routed]), since at a busy moment the setup lets that one out past its tool (the maintainer,
         * 2026-12-23). One that only leaves apps out harms nobody by waiting.
         */
        fun most(takesBack: Boolean, routed: Boolean, spare: Long = QuietMoment.SPARE_MS): Long? = when {
            !takesBack -> null
            routed -> BACK_ROUTED_MS
            else -> spare
        }

        private const val BACK_ROUTED_MS = 60 * 60_000L
    }
}

/**
 * The apps left out as the running tunnel has them, and when it takes the user's own list where that differs: [by] when at the
 * latest, in milliseconds since 1970, null where nothing bounds the wait.
 */
internal data class LeftOutNow(val apps: Set<String>, val turn: LeftOutTurn, val by: Long? = null)

/**
 * The quiet moment that a setup of the tunnel waits for, from [since] on, by the time since boot: [SECONDS] looks in a row, a second
 * apart, in which nothing moved for the apps that it is to spare ([spares]). [next] is given how much each has moved in all; a total
 * that is less than before is a minute that left its window, or a memory cleared, not traffic.
 */
internal class QuietMoment(val since: Long = 0, private val seconds: Int = SECONDS) {
    private var before: Map<String, Long>? = null
    private var still = 0
    private var broken = false

    /** Whether nothing moved between the last two looks. */
    val isStill: Boolean get() = still > 0

    /** Whether the moment is there, after one more look; the first says nothing by itself. */
    fun next(moved: Map<String, Long>): Boolean {
        val was = before
        before = moved
        if (was == null) return false
        broken = moved.any { (of, total) -> total > (was[of] ?: 0L) }
        still = if (broken) 0 else still + 1
        return still >= seconds
    }

    /**
     * In how many ms to look again after [waited]: a second; but once a minute, from [SPARE_MS] on, where nothing bounds the wait and
     * something moved at this look, so that no phone looks each second for hours. The look after the minute is a first one again.
     */
    fun again(waited: Long, bounded: Boolean): Long {
        if (bounded || waited < SPARE_MS || !broken) return EVERY_MS
        before = null
        broken = false
        return RARELY_MS
    }

    /** Whether the setup waits for the whole moment, takes the first still second, or is made whatever moves. */
    enum class Due { QUIET, SOON, NOW }

    companion object {
        const val SECONDS = 5
        const val EVERY_MS = 1_000L
        const val RARELY_MS = 60_000L

        /** For how long every app is spared, from the wait's start on; after it the ones that go through a tool or a tunnel alone. */
        const val SPARE_MS = 10 * 60_000L

        /** For how long before its end a bounded wait takes the first still second. */
        const val SOON_MS = 30_000L

        /** What is due after [waited] of a wait that lasts for [most] at the most; null for one without a bound. */
        fun due(waited: Long, most: Long?): Due = when {
            most == null || waited < most - SOON_MS -> Due.QUIET
            waited < most -> Due.SOON
            else -> Due.NOW
        }

        /**
         * The apps that a setup is to spare, by UID, null for the flows that Android named no app for: those that go [through] a tool
         * or a tunnel, which it would let out past it; and every other, whose calls, downloads and uploads it would break off, as
         * long as [everyApp] is spared or none goes through another. But not one [leaving] the tunnel by that setup, unless it goes
         * through another too: what such an app has open ends by the change itself, and one that is tried again and again, because it
         * does not work beside a VPN, would put it off.
         */
        fun spares(through: ((Int) -> Boolean)?, everyApp: Boolean, leaving: Set<Int> = emptySet()): (Int?) -> Boolean = { uid ->
            (uid != null && through != null && through(uid)) || ((everyApp || through == null) && (uid == null || uid !in leaving))
        }

        /**
         * What the apps to [spare], by UID, null for the flows that Android named no app for, moved up and down as the engine counts
         * it for "Now", in two windows, so that a minute that leaves the hour's hides nothing in the one since the screen came on.
         */
        fun moved(snapshot: Snapshot, spare: (Int?) -> Boolean): Map<String, Long> = buildMap {
            for (app in snapshot.apps) {
                val uid = app.uid
                if (!spare(uid)) continue
                for (window in listOf(Snapshot.HOUR, Snapshot.SINCE_SCREEN_ON)) {
                    // The columns up to "not told yet"; the ones after it say again, by why, what [AppState.NONE]'s holds.
                    put("$uid $window", (0..AppState.NOT_YET).sumOf { app.up(window, it) + app.down(window, it) })
                }
            }
        }
    }
}
