package org.visadahyu.datapavan.network.sensors

/** How a session stands to the phone's own call (ADR 0060, decision 1). */
enum class InCall {
    /** Outside it. */
    NO,

    /** During it: the audio mode is one that only the phone's call stack sets. */
    YES,

    /**
     * It may have been: the phone's mode went to one any app can set and no normal mode came since, as in a carrier's call
     * on the Galaxy A56, or as when an app holds its own mode over the call's end; or the log began under such a mode.
     */
    MAYBE,
}

/**
 * The phone's own call, and its two ends (ADR 0060, decision 1, amended 2026-12-21 and 2026-12-22): the one place of the
 * rule, as a function of what Android said, so that the JVM tests drive it. A call begins when the audio mode is one that
 * only the phone's call stack sets ([PHONE_MODES]), which no app could obtain (BH2's spike, Android 10 to 16 and the A40);
 * a mode any app can set, `MODE_IN_COMMUNICATION` first among them, never begins one. It ends twice:
 * - **the careful end,** for what is written: the next [NORMAL] mode ([now] is [InCall.NO] again). Until then a mode any
 *   app can set says only [InCall.MAYBE];
 * - **the early end,** for the minutes and the notice ([overBy]): the first sign that it is over, looked for only once the
 *   mode is no longer the phone's, since while it is no app can have set it. The signs are the mode going from the phone's
 *   to any app's later than [FIRST_MS] after the call began, or the end of a recording like the call's own, with none like
 *   it begun within [AGAIN_MS]. A false sign costs a notice too many; it never writes a time.
 *
 * Where neither has come, "Now" counts its hour from when the mode stopped being the phone's ([left]).
 *
 * From Android 12 a listener tells every change of the mode ([toldEveryMode]). Before it, the mode is known only when it is
 * read, and Android tells instead, with no permission, whether any call rings or runs ([state]). There:
 * - a reading of a mode not the phone's ends the call, both ends, unless Android says that a call goes on;
 * - Android's word that no call is up ends it. Its word that one is never begins one: it counts the calls of any app that
 *   manages its own, a normal permission, with the phone's [code: Telecom's `PhoneStateBroadcaster`, android10- and
 *   android11-release], so an app that records could claim one;
 * - that word comes a moment before the mode is set back [code: `CallsManager`'s listeners, the same releases], so a call
 *   mode read within [MODE_LAG_MS] after it is the ended call's, and begins none.
 */
internal class PhoneCall(private val toldEveryMode: Boolean) {
    /** Whether the phone's own call is up, by the careful end. */
    var now = InCall.NO
        private set

    /** When the call began, as long as a change of its mode may still be how the phone shows it; null once it is not. */
    private var began: Long? = null

    /** The early end, once a sign gave it. */
    private var over: Long? = null

    /** When the mode went from the phone's to one any app can set, as long as that holds; null while it is the phone's, and with no call. */
    var left: Long? = null
        private set

    /** The recordings like a call's own that began within this call, each with when, and whether Android gave it sound. */
    private val own = HashMap<String, Own>()

    private class Own(var began: Long, var heard: Boolean)

    /** When one of [own] that had sound ended, with none like it begun near since. */
    private var ownEnded: Long? = null

    /** What Android last said of the phone's calls: true for one that rings or runs, null for nothing said. */
    private var anyCall: Boolean? = null

    /** When Android said that none is up, as long as the mode may lag behind it. */
    private var noneSince: Long? = null

    /** The log begins, the audio mode being [mode] at [elapsed]. */
    fun begin(mode: Int, elapsed: Long) {
        now = when (mode) {
            in PHONE_MODES -> InCall.YES
            NORMAL, RINGTONE -> InCall.NO
            else -> InCall.MAYBE
        }
        // No call of the phone's was seen to begin under an app's mode: nothing of it is taken for a call's minutes.
        if (now == InCall.MAYBE) over = elapsed
        left = over
    }

    /** The audio mode is [mode] at [elapsed], read or told. */
    fun mode(mode: Int, elapsed: Long) {
        overBy(elapsed)
        if (began?.let { elapsed - it > FIRST_MS } == true) began = null
        if (noneSince?.let { elapsed - it > MODE_LAG_MS } == true) noneSince = null
        when {
            mode in PHONE_MODES -> if (noneSince == null) {
                if (now == InCall.NO) began = elapsed
                now = InCall.YES
                over = null
                left = null
                ownEnded = null
            }
            mode == NORMAL || (!toldEveryMode && anyCall != true) -> end()
            now == InCall.YES -> {
                now = InCall.MAYBE
                left = elapsed
                if (began == null) over = elapsed
            }
        }
    }

    /** Android said at [elapsed] whether any call rings or runs ([any]), Android 10 and 11 only. */
    fun state(any: Boolean, elapsed: Long) {
        anyCall = any
        if (any) return
        noneSince = elapsed
        end()
    }

    /**
     * An hour after the call, that a mode any app can set still holds over: that the call is over, or was the phone's own no longer,
     * goes on to hold, and when that was is not known any more. Nothing here goes by a time so long ago.
     */
    fun forget() {
        if (now != InCall.MAYBE) return
        began = null
        left = 0
        if (over != null) {
            over = 0
            ownEnded = null
        }
        own.values.forEach { it.began = 0 }
    }

    private fun end() {
        now = InCall.NO
        began = null
        over = null
        left = null
        own.clear()
        ownEnded = null
    }

    /** A recording began at [elapsed], or first had sound ([heard]): one like a call's own is kept while a call is up. */
    fun recording(key: String, source: Int, elapsed: Long, heard: Boolean) {
        if (now == InCall.NO || source != VOICE_COMMUNICATION) return
        val known = own[key]
        if (known != null) {
            known.heard = known.heard || heard
            return
        }
        own[key] = Own(elapsed, heard)
        // One like it, begun at once: the call goes on, as when its route changes.
        if (ownEnded?.let { elapsed - it <= AGAIN_MS } == true) ownEnded = null
    }

    /** A recording ended at [elapsed]. */
    fun recordingEnded(key: String, elapsed: Long) {
        val ended = own.remove(key) ?: return
        if (ended.heard && own.values.none { elapsed - it.began <= AGAIN_MS }) ownEnded = elapsed
    }

    /** When the call was over by its early end, if a sign of it had come by [elapsed]; null while it goes on, or none is up. */
    fun overBy(elapsed: Long): Long? {
        val ended = ownEnded
        if (now == InCall.MAYBE && over == null && ended != null && elapsed - ended > AGAIN_MS) over = ended + AGAIN_MS
        return over
    }

    companion object {
        /** `AudioManager.MODE_NORMAL` and `MODE_RINGTONE`. */
        const val NORMAL = 0
        const val RINGTONE = 1

        /**
         * `AudioManager.MODE_IN_CALL`, `MODE_CALL_SCREENING` (API 30) and `MODE_CALL_REDIRECT` (API 33): an app that
         * asked for the first two got `MODE_NORMAL` on Android 10 to 16 and the A40 (BH2's spike).
         */
        val PHONE_MODES = setOf(2, 4, 5)

        /** `MediaRecorder.AudioSource.VOICE_COMMUNICATION`: what the A56's in-call screen recorded in both its calls. */
        const val VOICE_COMMUNICATION = 7

        /**
         * How long after a call began its mode may go to any app's as the phone's way to show it: three times the longest
         * measured, 0.98 and 1.05 s in the A56's two carrier calls (BH2's spike, run r20261221151443).
         */
        const val FIRST_MS = 3_000L

        /**
         * How near the end of the call's own recording another like it begins when the call goes on. Longer than the 1.81
         * and 1.66 s from that recording's end to the normal mode in the A56's two calls, so that the mode ends an ordinary
         * call first, and than the 0.12 s between two recordings of one WhatsApp call there; a change to a headset is not
         * measured.
         */
        const val AGAIN_MS = 3_000L

        /** How long after the phone's call ended its mode may still be read, before Android 12. */
        const val MODE_LAG_MS = 2_000L
    }
}
