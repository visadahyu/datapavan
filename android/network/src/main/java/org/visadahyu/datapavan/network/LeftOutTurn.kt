package org.visadahyu.datapavan.network

import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState

/**
 * When the running tunnel takes a changed list of the apps left out (ADR 0041, amended on 2026-12-22). A tunnel set up again
 * for another list has a moment in which Android lets every app inside go out directly, the ones sent through a tool or a
 * WireGuard configuration among them, and no call avoids it (ADR 0044's amendment of that day): so all the changes of one
 * visit to the list are taken together, at a moment that has the least to lose, and as late as the user wants.
 */
internal enum class LeftOutTurn(val word: String) {
    /** Nothing was asked yet: the user is still at the list, or the tunnel has it as it is. */
    NONE("none"),

    /** Once no app that goes through a tool or a tunnel moved anything for some seconds ([QuietMoment]). */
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
    }
}

/** The apps left out as the running tunnel has them, and when it takes the user's own list where that differs. */
internal data class LeftOutNow(val apps: Set<String>, val turn: LeftOutTurn)

/**
 * The quiet moment: [SECONDS] looks in a row, a second apart, in which nothing moved for the apps that go through a tool or a
 * tunnel. [next] is given how much each has moved in all; a total that is less than before is a minute that left its window,
 * or a memory cleared, not traffic.
 */
internal class QuietMoment(private val seconds: Int = SECONDS) {
    private var before: Map<String, Long>? = null
    private var still = 0

    /** Whether the moment is there, after one more look; the first says nothing by itself. */
    fun next(moved: Map<String, Long>): Boolean {
        val was = before
        before = moved
        if (was == null) return false
        still = if (moved.any { (of, total) -> total > (was[of] ?: 0L) }) 0 else still + 1
        return still >= seconds
    }

    companion object {
        const val SECONDS = 5
        const val EVERY_MS = 1_000L

        /**
         * What the apps that [routed] names, by UID, moved up and down as the engine counts it for "Now", in two windows, so
         * that a minute that leaves the hour's hides nothing in the one since the screen came on.
         */
        fun moved(snapshot: Snapshot, routed: (Int) -> Boolean): Map<String, Long> = buildMap {
            for (app in snapshot.apps) {
                val uid = app.uid?.takeIf(routed) ?: continue
                for (window in listOf(Snapshot.HOUR, Snapshot.SINCE_SCREEN_ON)) {
                    // The columns up to "not told yet"; the ones after it say again, by why, what [AppState.NONE]'s holds.
                    put("$uid $window", (0..AppState.NOT_YET).sumOf { app.up(window, it) + app.down(window, it) })
                }
            }
        }
    }
}
