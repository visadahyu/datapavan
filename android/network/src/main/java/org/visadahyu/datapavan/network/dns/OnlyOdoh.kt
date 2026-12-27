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

        /** The same under Private DNS set to a provider, whose own name Android looks up through Datapavan. */
        FAILING_PROVIDER,

        /** The user's pause: other encrypted ways are asked too. */
        PAUSED,

        /** The pause, and none of those answers either. */
        PAUSED_FAILING,

        /** The same under Private DNS set to a provider. */
        PAUSED_FAILING_PROVIDER,
    }

    /** The one tap under it. */
    enum class Button { NONE, PAUSE, END }

    enum class Notice { NONE, FAILING, PAUSED }

    data class Says(val line: Line = Line.NONE, val button: Button = Button.NONE, val notice: Notice = Notice.NONE)

    /** How long names have had no answer before the notification says so: a moment without one is no news. */
    const val NOTICE_AFTER_S = 10L

    /**
     * What is said by the engine's [status], null while no engine runs.
     * - Under Android's own Private DNS set to a provider ([privateDnsStrict]) apps' names go there, past Datapavan, but the
     *   provider's own name does not: Android looks that up through the tunnel, as it comes up and again later. Where it has no
     *   answer, no app has a name, so that it is told as everywhere, in words of its own, with the same way back. A WireGuard
     *   server's name may be the one without an answer too: the words then say no more than what is so.
     * - While every app is held ([held]), the screens' first line says why nothing passes, and nothing is said here.
     * - Without a network beneath ([network]), as in airplane mode, apps look names up all the same, and none has an answer: that is
     *   the network's, and nothing is said of it, least of all a button that loosens the switch.
     * - The notification of names without an answer comes where the user wants it ([notify]), after [NOTICE_AFTER_S]; that of a
     *   pause always, since nothing else outside the app would say that it goes on. Neither under ADR 0047's profile ([profile]),
     *   nor after a wipe while the tunnel runs ([wiped]), when every screen shows the one neutral line: what the user set would
     *   be read off them.
     */
    fun says(
        status: DnsStatus?, privateDnsStrict: Boolean, held: Boolean, network: Boolean, notify: Boolean, profile: Boolean, wiped: Boolean,
    ): Says {
        if (status == null || !status.onlyOdoh || held) return Says()
        val silent = profile || wiped
        val failing = status.failingSeconds.takeIf { network }
        return when {
            status.pausedSeconds != null -> Says(
                when {
                    failing == null -> Line.PAUSED
                    privateDnsStrict -> Line.PAUSED_FAILING_PROVIDER
                    else -> Line.PAUSED_FAILING
                },
                Button.END,
                if (silent) Notice.NONE else Notice.PAUSED,
            )
            failing != null -> Says(
                if (privateDnsStrict) Line.FAILING_PROVIDER else Line.FAILING,
                Button.PAUSE,
                if (!silent && notify && failing >= NOTICE_AFTER_S) Notice.FAILING else Notice.NONE,
            )
            else -> Says()
        }
    }

    /** Whether no name has a way by the engine's [status]: "Only Oblivious DoH" is on, has no answer, and is not paused. */
    fun out(status: DnsStatus?): Boolean = status != null && status.onlyOdoh && status.failingSeconds != null && status.pausedSeconds == null

    /** The least time between two questions that the engine puts to a relay of its own accord, and between two words to Android that one answers. */
    const val ASK_EVERY_MS = 60_000L

    /**
     * In how many milliseconds the engine is to ask a relay itself (`Engine.nativeAskRelay`): 0 for now, null for not at all. The one
     * place of every condition, but for whether a pair is left to ask, which is the engine's.
     *
     * Under Private DNS set to a provider ([privateDnsStrict]) hardly anyone but Android asks for a name here, and Android waits up to
     * ten minutes between its tries: where the relays answer again on the same network, apps would stay without names until then. So
     * while no name has a way ([out]) a relay is asked, once in [ASK_EVERY_MS] at the most, by a question that names nothing. Not as
     * names go out, when a lookup has just asked, but that long after. Only with a network beneath ([network]) that is no captive portal
     * ([portal]), and with the screen on ([screenOn]): nobody waits for a name otherwise. Not under ADR 0047's profile ([profile]), nor
     * after a wipe ([wiped]).
     *
     * [sinceAskedMs] is how long ago it last asked, by a clock that nobody sets.
     */
    fun askInMs(
        status: DnsStatus?, privateDnsStrict: Boolean, network: Boolean, portal: Boolean, screenOn: Boolean, profile: Boolean, wiped: Boolean,
        sinceAskedMs: Long,
    ): Long? {
        val outS = status?.failingSeconds ?: return null
        if (!out(status) || !privateDnsStrict || !network || portal || !screenOn || profile || wiped) return null
        val outMs = outS.coerceAtMost(ASK_EVERY_MS / 1_000) * 1_000
        return (ASK_EVERY_MS - minOf(outMs, sinceAskedMs)).coerceAtMost(ASK_EVERY_MS)
    }

    /**
     * Whether Android is told at once that names have a way again, having been told of it [sinceToldMs] ago: always where the user
     * gave it to them, by the pause or by turning the switch off; where a relay answered, once in [ASK_EVERY_MS] at the most. Each word
     * has Android's own wait begin at a second again, and a relay that answers the engine's question late, and no name, would have
     * it look every few seconds. Told less than a minute ago, Android looks by itself within about half a minute.
     */
    fun tells(status: DnsStatus, sinceToldMs: Long): Boolean = !status.onlyOdoh || status.pausedSeconds != null || sinceToldMs >= ASK_EVERY_MS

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

/**
 * Keeps the minute between the questions that the engine puts to a relay of its own accord ([OnlyOdoh.askInMs]): one for the service,
 * so that it goes on over each new engine. [now] is a clock that nobody sets and that runs on in a sleep; [ask] has the engine ask.
 */
internal class RelayAsks(private val now: () -> Long, private val ask: () -> Unit) {
    private var askedAt = now() - OnlyOdoh.ASK_EVERY_MS

    /** Asks if it is time: [askIn] is [OnlyOdoh.askInMs] of how long ago it last asked. In how many milliseconds to look again; null for not at all. */
    fun look(askIn: (sinceAskedMs: Long) -> Long?): Long? {
        val wait = askIn(now() - askedAt) ?: return null
        if (wait > 0) return wait
        askedAt = now()
        ask()
        return OnlyOdoh.ASK_EVERY_MS
    }
}
