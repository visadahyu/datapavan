package org.visadahyu.datapavan.network.tiles

import org.visadahyu.datapavan.network.summary.Summary

/**
 * The two Quick Settings tiles' rules (ADR 0046 (c); ADR 0053 decision 6 (c); W9, part 2), as pure functions the JVM
 * tests hold: what each shows and what a tap does. Quick Settings can be pulled down on a locked phone, and from
 * Android 12 SystemUI keeps a tile's last state on its disk, so a count shows only while the phone is unlocked and the
 * screen on, never under ADR 0047's profile nor before its question is answered, and is dropped at screen-off.
 */
object TileModel {
    /** A tile's state as Android draws it: `Tile.STATE_UNAVAILABLE`, `STATE_INACTIVE` or `STATE_ACTIVE`. */
    const val UNAVAILABLE = 0
    const val INACTIVE = 1
    const val ACTIVE = 2

    /** What the subtitle says. */
    sealed interface Subtitle {
        data object On : Subtitle

        data object Off : Subtitle

        /** Off since a restart without always-on: it stays off until the user turns it on (ADR 0034). */
        data object OffUntilTurnedOn : Subtitle

        /** On, with the summary's counts. */
        data class Counts(val line: Summary.Line) : Subtitle

        /** Blocking is paused for [minutes] more, counted down. */
        data class Paused(val minutes: Int) : Subtitle

        /** Blocking is on and not paused. */
        data object Blocking : Subtitle

        /** Blocking is off: nothing to pause. */
        data object BlockingOff : Subtitle
    }

    data class View(val state: Int, val subtitle: Subtitle)

    data class Facts(
        val running: Boolean,
        /** `TileService.isLocked()` when the panel opened, or the screen off. */
        val locked: Boolean,
        /** ADR 0047's profile as it holds (unasked is on in Advanced). */
        val profile: Boolean,
        /** Whether onboarding's question was answered: until then both tiles behave as under the profile. */
        val answered: Boolean,
        val offSinceRestart: Boolean,
        /** The summary's line, when the engine runs and the apps' states are known; null otherwise. */
        val line: Summary.Line?,
        val blockingOn: Boolean,
        /** When the pause ends, in milliseconds since 1970; null while not paused. */
        val pausedUntil: Long?,
        val now: Long,
    )

    /** Whether a count may show: unlocked, out of the profile, after the question. */
    fun countsShown(facts: Facts): Boolean = !facts.locked && !facts.profile && facts.answered

    /** "Datapavan": its state, with the counts only where [countsShown]. */
    fun network(facts: Facts): View = when {
        facts.running && countsShown(facts) && facts.line != null -> View(ACTIVE, Subtitle.Counts(facts.line))
        facts.running -> View(ACTIVE, Subtitle.On)
        facts.offSinceRestart -> View(INACTIVE, Subtitle.OffUntilTurnedOn)
        else -> View(INACTIVE, Subtitle.Off)
    }

    /**
     * "Pause blocking": unavailable while blocking is off, its minutes counted down while paused; it names no app (ADR
     * 0053, decision 6). The pause is kept with blocking's settings, so it holds for a tunnel that starts meanwhile.
     */
    fun pause(facts: Facts): View {
        val paused = facts.pausedUntil?.takeIf { it > facts.now }
        return when {
            !facts.blockingOn -> View(UNAVAILABLE, Subtitle.BlockingOff)
            paused != null -> View(ACTIVE, Subtitle.Paused(minutesLeft(paused, facts.now)))
            else -> View(INACTIVE, Subtitle.Blocking)
        }
    }

    /** The minutes left, rounded up, so that a pause of ten minutes reads 10 at once and 1 in its last minute. */
    fun minutesLeft(until: Long, now: Long): Int = (((until - now).coerceAtLeast(0) + 59_999) / 60_000).toInt()

    /**
     * What a tap on "Datapavan" does. It is decided before the phone's unlock from what can be read without changing
     * Android's VPN slot, and again after it ([networkTap] each time); only then, and only for [NetworkTap.START], is
     * `VpnService.prepare` called ([mayPrepare]), whose answer makes it a start or the consent screen ([started]).
     */
    enum class NetworkTap {
        /** Before the question is answered: onboarding. */
        ONBOARDING,

        /** Start the tunnel: no other VPN up and the slot not taken; after the unlock, consent held. */
        START,

        /** After the unlock, Android's consent is missing: Advanced's consent screen (the network screen, which asks). */
        CONSENT,

        /**
         * Another VPN is up, or Android took the slot from the network part's last run ([slotTaken]): the network screen
         * says what starting would do, and starts only on the user's own tap.
         */
        OTHER_VPN,

        /** Stop the tunnel. */
        STOP,

        /** Under lockdown: the network screen says that stopping leaves the phone with no traffic, and stops there. */
        LOCKDOWN,
    }

    /**
     * The tap, from what can be read without touching the slot (W9 part 2's review T2): [slotTaken] stands for a tool
     * that was prepared but has no VPN network yet, which [otherVpn] cannot see.
     */
    fun networkTap(running: Boolean, answered: Boolean, otherVpn: Boolean, slotTaken: Boolean, lockdown: Boolean): NetworkTap = when {
        !answered -> NetworkTap.ONBOARDING
        running && lockdown -> NetworkTap.LOCKDOWN
        running -> NetworkTap.STOP
        otherVpn || slotTaken -> NetworkTap.OTHER_VPN
        else -> NetworkTap.START
    }

    /**
     * Whether the tile may call `VpnService.prepare` now (review T2 and T5): only once the phone is unlocked, and only for
     * a start decided again then. For an app that holds consent, `prepare` makes it the prepared VPN at once, which
     * tears down any other app's VPN, prepared or set up; so it is never called before the unlock, nor to find out
     * what a tap would do.
     */
    fun mayPrepare(unlocked: Boolean, tap: NetworkTap): Boolean = unlocked && tap == NetworkTap.START

    /** A start after the unlock, by `VpnService.prepare`'s answer: the start where consent is held, else its screen. */
    fun started(consent: Boolean): NetworkTap = if (consent) NetworkTap.START else NetworkTap.CONSENT

    /**
     * Whether the network screen acts on the tile's ask in an intent with these [flags] (review T4): never where Android
     * gives the task's first intent again because the user reopened the screen from Recents
     * (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`), which would start or stop the tunnel with no tap.
     */
    fun asksFromTile(flags: Int): Boolean = flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

    /** What a tap on "Pause blocking" does, once the phone is unlocked. */
    enum class PauseTap { ONBOARDING, NOTHING, PAUSE, RESUME }

    fun pauseTap(answered: Boolean, blockingOn: Boolean, paused: Boolean): PauseTap = when {
        !answered -> PauseTap.ONBOARDING
        !blockingOn -> PauseTap.NOTHING
        paused -> PauseTap.RESUME
        else -> PauseTap.PAUSE
    }
}
