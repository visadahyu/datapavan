package org.visadahyu.datapavan.network

/**
 * Whether Android holds Advanced itself under the filter for the apps inside its VPN, after an install or update that
 * [TunnelRoutes] did not keep from it, and what the user is told (ADR 0034, amended by the maintainer on 2026-12-23). Every
 * connection of the network part then goes out and none is answered, for every app, until the phone restarts; from the outside
 * that looks like any network without an answer, and nothing else says it.
 *
 * It is asked of the phone alone, by datagrams that leave no phone ([Engine.nativeOwnFilter]).
 *
 * **When:** [AT_MS] after a tunnel's start, and only in the boot and within the day of an install or update of Advanced ([asks]),
 * which alone brings the fault and which a restart ends; or where the notice of a run before still stands. The first time finds what the tunnel of before the update brought, the
 * others what Android told late. Where no network is there, once one comes.
 *
 * **What one wrong word would cost:** a restart for nothing. So the notice needs a yes twice, [AGAIN_MS] apart, and what cannot be
 * told is not said.
 */
internal object OwnFilter {
    enum class Said(val word: String) {
        CLEAR("clear"),
        HELD("held"),

        /** No network, no address on it, or an answer that names no reason. */
        UNKNOWN("unknown");

        companion object {
            /** What the library's [answer] means ([Engine.nativeOwnFilter]). */
            fun of(answer: Int): Said = when (answer) {
                1 -> HELD
                0 -> CLEAR
                else -> UNKNOWN
            }
        }
    }

    /**
     * How long after a tunnel's start it is asked: Android tells of an install within seconds, 23 at the latest seen, and
     * [TunnelRoutes.TOLD_MS] is what it is given.
     */
    val AT_MS = listOf(10_000L, 60_000L, TunnelRoutes.TOLD_MS + 60_000L)

    /** How soon a yes is asked for again, and how long after a network came. */
    const val AGAIN_MS = 2_000L

    private const val DAY_MS = 24 * 60 * 60_000L

    /**
     * Whether a tunnel that starts now on the Android [sdk] asks: [sinceInstall] by the phone's clock, [sinceBoot] sleep counted. A
     * clock set back since the install says nothing of when it was, and asking costs nothing. And where the notice [stands], from a
     * process that died, however long ago the install was: nothing else would take it away once the fault is gone.
     */
    fun asks(sdk: Int, sinceInstall: Long, sinceBoot: Long, stands: Boolean): Boolean =
        sdk < TunnelRoutes.KEPT_OUT_SINCE && (stands || sinceInstall <= minOf(sinceBoot, DAY_MS))

    /**
     * What becomes of the notice: shown, taken away, or null for left as it is. [again] is whether the one before said the same;
     * [silent] is a wipe that the tunnel came through, after which nothing is said. ADR 0047's profile does not silence it, as it
     * does not ADR 0066's: it names nothing that the user chose.
     */
    fun notice(said: Said, again: Boolean, silent: Boolean): Boolean? = when (said) {
        Said.UNKNOWN -> null
        Said.CLEAR -> false
        Said.HELD -> if (silent) false else if (again) true else null
    }
}
