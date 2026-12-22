package org.visadahyu.datapavan.network.sensors

/**
 * Whether the phone's own call is up (ADR 0060, decision 1, amended 2026-12-21), as a pure function of what Android
 * said, so that the JVM tests drive it. A call begins when the audio mode is one that only the phone's call stack sets
 * ([PHONE_MODES]) and lasts until it is [NORMAL] again, whatever modes come between: on the Galaxy A56 a carrier's call
 * showed `MODE_IN_CALL` for its first second and `MODE_IN_COMMUNICATION` to its end (BH2's spike). A mode any app can
 * set, `MODE_IN_COMMUNICATION` first among them, never begins one.
 *
 * From Android 12 a listener tells every change of the mode ([toldEveryMode]). Before it, the mode is known only when it
 * is read: at each session's start and end and, where Android tells the state of the phone's calls ([state]), at each
 * change of that. There:
 * - a reading of a mode not the phone's ends the call, unless Android says that a call goes on: then only [NORMAL], or
 *   Android's word that no call is up, ends it;
 * - the state never begins a call. It counts the calls of any app that manages its own (a normal permission) with the
 *   phone's [code: Telecom's `PhoneStateBroadcaster`, android10- and android11-release], so an app that records could
 *   claim one;
 * - Android tells that no call is up a moment before it sets the mode back [code: `CallsManager`'s listeners, the same
 *   releases], so a call mode read within [MODE_LAG_MS] after it is the ended call's, and begins none.
 */
internal class PhoneCall(private val toldEveryMode: Boolean) {
    var up = false
        private set

    /** What Android last said of the phone's calls: true for one that rings or runs, null for nothing said. */
    private var anyCall: Boolean? = null
    private var noCallSince = Long.MIN_VALUE / 2

    /** The audio mode is [mode] at [elapsed], read or told: whether a call is up then. */
    fun mode(mode: Int, elapsed: Long): Boolean {
        when {
            mode in PHONE_MODES -> if (anyCall != false || elapsed - noCallSince > MODE_LAG_MS) up = true
            mode == NORMAL -> up = false
            !toldEveryMode && anyCall != true -> up = false
        }
        return up
    }

    /** Android said at [elapsed] whether any call rings or runs ([any]), Android 10 and 11 only: whether one is up then. */
    fun state(any: Boolean, elapsed: Long): Boolean {
        anyCall = any
        if (!any) {
            noCallSince = elapsed
            up = false
        }
        return up
    }

    companion object {
        /** `AudioManager.MODE_NORMAL`. */
        const val NORMAL = 0

        /**
         * `AudioManager.MODE_IN_CALL`, `MODE_CALL_SCREENING` (API 30) and `MODE_CALL_REDIRECT` (API 33): an app that
         * asked for the first two got `MODE_NORMAL` on Android 10 to 16 and the A40 (BH2's spike).
         */
        val PHONE_MODES = setOf(2, 4, 5)

        /** How long after the phone's call ended its mode may still be read. */
        const val MODE_LAG_MS = 2_000L
    }
}
