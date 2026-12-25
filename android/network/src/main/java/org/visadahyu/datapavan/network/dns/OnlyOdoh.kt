package org.visadahyu.datapavan.network.dns

/**
 * What the screens and the notification say of "Only Oblivious DoH" (ADR 0042, "Only Oblivious DoH"), from the engine's state
 * alone, never from the setting, which may be ahead of it: one pure function over every state, for the JVM tests, so that no
 * screen says more than the engine holds.
 */
internal object OnlyOdoh {
    /** The first line of the names' section, and the same above the apps in "Now". */
    enum class Line {
        NONE,

        /** Names have no answer, and nothing else is asked. */
        FAILING,

        /** The user's pause: other encrypted ways are asked too. */
        PAUSED,

        /** The pause, and none of those answers either. */
        PAUSED_FAILING,
    }

    /** The one tap under it. */
    enum class Button { NONE, PAUSE, END }

    enum class Notice { NONE, FAILING, PAUSED }

    data class Says(val line: Line = Line.NONE, val button: Button = Button.NONE, val notice: Notice = Notice.NONE)

    /** How long names have had no answer before the notification says so: a moment without one is no news. */
    const val NOTICE_AFTER_S = 10L

    /**
     * What is said by the engine's [status], null while no engine runs.
     * - Under Android's own Private DNS set to a provider ([privateDnsStrict]) apps' names go there, past Datapavan: names that
     *   have no answer are then a WireGuard server's alone, whose own row says so, and the section keeps to Private DNS's note. A
     *   pause is still said: that server's name may go by it.
     * - While every app is held ([held]), the screens' first line says why nothing passes, and nothing is said here.
     * - The notification of names without an answer comes where the user wants it ([notify]), after [NOTICE_AFTER_S]; that of a
     *   pause always, since nothing else outside the app would say that it goes on. Neither under ADR 0047's profile ([profile]),
     *   nor after a wipe while the tunnel runs ([wiped]), when every screen shows the one neutral line: what the user set would
     *   be read off them.
     */
    fun says(status: DnsStatus?, privateDnsStrict: Boolean, held: Boolean, notify: Boolean, profile: Boolean, wiped: Boolean): Says {
        if (status == null || !status.onlyOdoh || held) return Says()
        val silent = profile || wiped
        val failing = status.failingSeconds
        return when {
            status.pausedSeconds != null -> Says(
                if (failing != null && !privateDnsStrict) Line.PAUSED_FAILING else Line.PAUSED,
                Button.END,
                if (silent) Notice.NONE else Notice.PAUSED,
            )
            failing != null -> Says(
                if (privateDnsStrict) Line.NONE else Line.FAILING,
                if (privateDnsStrict) Button.NONE else Button.PAUSE,
                if (!silent && notify && !privateDnsStrict && failing >= NOTICE_AFTER_S) Notice.FAILING else Notice.NONE,
            )
            else -> Says()
        }
    }

    /** In how many milliseconds the notification of names without an answer is to be looked at again; null where not at all. */
    fun lookAgainMs(status: DnsStatus?): Long? = status?.failingSeconds
        ?.takeIf { status.onlyOdoh && status.pausedSeconds == null && it < NOTICE_AFTER_S }
        ?.let { (NOTICE_AFTER_S - it) * 1_000 }

    /**
     * When the pause ends, on the wall clock at [now]: from the seconds that the engine says are [left]. As [before] where that is
     * the same moment within two seconds, so that a time shown in minutes does not go to and fro between two readings; another
     * where the user set the phone's clock.
     */
    fun until(now: Long, left: Long?, before: Long?): Long? {
        val at = now + (left ?: return null) * 1_000
        return before?.takeIf { kotlin.math.abs(it - at) <= 2_000 } ?: at
    }
}
