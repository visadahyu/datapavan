package org.visadahyu.datapavan.network

/**
 * Whether Android holds Advanced itself under the filter for the apps inside its VPN, after an install or update that
 * [TunnelRoutes] did not keep from it, and what the user is told (ADR 0034, amended by the maintainer on 2026-12-23). Every
 * connection of the network part then goes out and none is answered, for every app, until the phone restarts; from the outside
 * that looks like any network without an answer, and nothing else says it.
 *
 * It is asked of the phone alone, by datagrams that leave no phone ([Engine.nativeOwnFilter]).
 *
 * **When:** [AT_MS] after a tunnel's start, and only in the boot of an install or update of Advanced ([asks]), which alone brings
 * the fault and which a restart ends; or where the notice of a run before still stands. The first time finds what the tunnel of
 * before the update brought, the others what Android told late. Where no network is there, once one comes.
 *
 * **What one wrong word would cost:** a restart for nothing. So the notice needs a yes twice, [AGAIN_MS] apart, and what cannot be
 * told is not said. It is said once in a run of the tunnel ([told]).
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

    /**
     * Whether a tunnel that starts now on the Android [sdk] asks: [sinceInstall] by the phone's clock, [sinceBoot] sleep counted. For
     * as long as the phone was not restarted since, be it weeks: the user may have turned the VPN off for the fault, and the notice
     * went with it. A clock set back since the install says nothing of when it was, and asking costs nothing. And where the notice
     * [stands], from a process that died, whatever the clock says: nothing else would take it away once the fault is gone.
     */
    fun asks(sdk: Int, sinceInstall: Long, sinceBoot: Long, stands: Boolean): Boolean =
        sdk < TunnelRoutes.KEPT_OUT_SINCE && (stands || sinceInstall <= sinceBoot)

    /**
     * What becomes of the notice: shown, taken away, or null for left as it is. [again] is whether the one before said the same;
     * [told] is whether it was shown in this run already, since one that the user swiped away does not come back; [silent] is a wipe
     * that the tunnel came through, after which nothing is said. ADR 0047's profile does not silence it, as it does not ADR 0066's:
     * it names nothing that the user chose.
     */
    fun notice(said: Said, again: Boolean, told: Boolean, silent: Boolean): Boolean? = when (said) {
        Said.UNKNOWN -> null
        Said.CLEAR -> false
        Said.HELD -> if (silent) false else if (again && !told) true else null
    }

    /**
     * Whether a page says that Android holds Datapavan's own packets back (ADR 0073), where it was said [before] a look that [said] this: as the notice, once a second look in
     * a row says so ([again]), and no longer once one is clear. One that cannot tell changes nothing. Unlike the notice it does not go once it was told.
     */
    fun stands(said: Said, again: Boolean, before: Boolean): Boolean = when (said) {
        Said.CLEAR -> false
        Said.HELD -> before || again
        Said.UNKNOWN -> before
    }

    /**
     * Whether the user has been told in this run of the tunnel, [before] a look and after what it made of the notice, [shown]. Not
     * where Android shows none of Advanced's notifications, which is what [reaches] says: a user who allows them meanwhile is told at
     * the next look.
     */
    fun told(before: Boolean, shown: Boolean?, reaches: Boolean): Boolean = if (shown == null) before else shown && reaches
}
