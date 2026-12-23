package org.visadahyu.datapavan.network

/**
 * The tunnel's routes: always all of IPv4 and IPv6, as one default route each; but below Android 17 in halves of each around an
 * install or update of Advanced itself (ADR 0034, amended on 2026-12-22).
 *
 * **Why.** Android lets the apps inside a VPN receive nothing but what comes from its tunnel, and leaves the VPN's own app out of
 * that filter as the VPN comes up. Told of that app's own install ("package added") while its VPN is up, it puts the app under the
 * filter too: every connection of the network part then goes out and none is answered, for every app, until the phone restarts or
 * another VPN was up in between, whatever the app does (docs/ci-flakes.md, "Known failures of Android"; AOSP's
 * `PermissionMonitor.onPackageAdded`, Android 10 to 16; Mullvad's report for several VPN apps, Google's issue 441315112; Android 17
 * keeps the VPN's own app out). On 13 to 16 an install that is told while the routes are in halves ends an older fault as well: the
 * entry is written anew, for any interface. There are two ways into it:
 * - **the tunnel of before the update:** Android ends the process, and may tell of the install before it knows that the tunnel went
 *   with it: 1 ms before on Android 12 and 165 ms on 10, in run 51109419413. Nothing that comes after the update can avoid that, so the
 *   routes are halved while the update is being installed ([UpdateComing]);
 * - **the tunnel of after it,** where Android tells of the install late, as in the minutes after a boot ([TOLD_MS]).
 *
 * Android sets that filter only for a VPN with a default route (`ConnectivityService.requiresVpnIsolation`,
 * `getVpnIsolationInterface` from 14 on: on 10 one of either version, from 11 on both). Two halves send the same addresses into
 * the tunnel, let no app past it that a default route would not, and leave no filter to be put under.
 *
 * **What it costs.** While the routes are in halves, an app inside can be sent packets by the network beneath as well, as with no
 * VPN, and one that listens answers them past the tunnel (ADR 0034 says who can send what). Each change of them is one more setup of
 * the tunnel, with the list of apps and the addresses kept: a moment in which apps go out directly, 2 to 38 ms in run 51076539201,
 * and one that can cut the apps' TCP connections though the engine keeps them all (`NetworkVpnService.setUpAgain` says how). So it
 * waits for a moment in which nothing moves ([due]).
 */
internal object TunnelRoutes {
    /** An address and its prefix's length, as `VpnService.Builder.addRoute` takes them. */
    val WHOLE: List<Pair<String, Int>> = listOf("0.0.0.0" to 0, "::" to 0)
    val HALVES: List<Pair<String, Int>> = listOf("0.0.0.0" to 1, "128.0.0.0" to 1, "::" to 1, "8000::" to 1)

    fun of(whole: Boolean): List<Pair<String, Int>> = if (whole) WHOLE else HALVES

    /**
     * The first Android that keeps a VPN's own app out of the filter however late it is told (`getFilteredUidRanges`, in 17's
     * first release, not in 16's second quarterly one). An older one may have it by an update of its network module, which no app is told.
     */
    const val KEPT_OUT_SINCE = 37

    /**
     * How long after an install Android is taken to have told of it at the latest: it came 6 to 23 s after it in the minutes
     * after a boot (docs/ci-flakes.md), and within the second on a phone that runs a while.
     */
    const val TOLD_MS = 5 * 60_000L

    /**
     * How long after an install or update the routes stay in halves at the most where an app goes through a tool or a tunnel, by the
     * time since boot, sleep counted, where no quiet moment came ([most]); and how long in a day an update that is being installed
     * counts ([UpdateComing.left]).
     */
    const val MOST_MS = 60 * 60_000L

    /** How soon the end of the halves is asked for again where a setup at their [most] did not bring it. */
    private const val AGAIN_MS = 60_000L

    /**
     * For how long at the most the setup waits for a quiet moment once the routes may be whole. Where no app goes through a tool or a
     * tunnel ([routed]), for as long as every app is spared ([spare]): what it breaks off then may be a call, or an upload that cannot
     * go on, and none goes out past its tool; while all along the network beneath can reach every app that listens. Where one does,
     * to the end of the hour after the install.
     */
    fun most(routed: Boolean, spare: Long = QuietMoment.SPARE_MS): Long = if (routed) MOST_MS - TOLD_MS else spare

    /** How much of the wait a look that Android brought late leaves at the least: for a quiet moment, and the first still second after it. */
    const val LEFT_MS = QuietMoment.SOON_MS + 10_000L

    /**
     * From when the wait counts, at the first look, [now], that finds the routes may be whole: from when they might be ([may], as the
     * looks for it were set; null or later than now where something else brought this one), since on a phone that sleeps Android may
     * bring the alarm some minutes late, and the halves cost as much meanwhile. But never less than [LEFT_MS] before its end.
     */
    fun waitsFrom(may: Long?, now: Long, most: Long): Long = maxOf(may ?: now, now - (most - LEFT_MS).coerceAtLeast(0)).coerceAtMost(now)

    /** What is due about routes in halves that [mayBeWhole], and could be for [waited] ms already; null while they may not. */
    fun due(mayBeWhole: Boolean, waited: Long, most: Long): QuietMoment.Due? = if (mayBeWhole) QuietMoment.due(waited, most) else null

    /**
     * In how many ms Android's alarm is to look again: as the routes may be whole ([wholeIn]); then so soon that it comes before their
     * [most] though Android brings it late, by three quarters of the time it was asked for ahead (`AlarmManagerService.maxTriggerTime`,
     * read in Android 10 and 16), each look being one for a quiet moment as well; and after that again and again.
     */
    fun nextLook(wholeIn: Long, waited: Long, most: Long): Long = if (wholeIn > 0) wholeIn else ((most - waited) * 4 / 7).coerceAtLeast(AGAIN_MS)

    /**
     * In how many ms a tunnel in halves may have whole routes, 0 for now: once an update that is [coming] no longer counts, and
     * once [told] passed, [TOLD_MS] but for the lab, as [whole] says.
     */
    fun wholeIn(sinceInstall: Long, up: Long, coming: Long, told: Long = TOLD_MS): Long =
        maxOf(coming, minOf(told - sinceInstall.coerceAtLeast(0), told - up), 0)

    /**
     * Whether a tunnel is set up with whole routes on the Android [sdk]: not while an update is [coming], for as many ms yet; one
     * that has them keeps them ([had]); else once
     * [TOLD_MS] passed since the install, [sinceInstall] by the phone's clock, or since the tunnel came up, [up] by the time since
     * boot, which began after the install, since an update ends the app. A clock set back since the install, [sinceInstall] below
     * 0, says nothing.
     */
    fun whole(sdk: Int, had: Boolean, sinceInstall: Long, up: Long, coming: Long = 0, told: Long = TOLD_MS): Boolean =
        sdk >= KEPT_OUT_SINCE || (coming <= 0 && had) || wholeIn(sinceInstall, up, coming, told) == 0L
}
