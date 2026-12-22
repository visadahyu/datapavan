package org.visadahyu.datapavan.network

/**
 * The tunnel's routes: always all of IPv4 and IPv6, but below Android 17 in halves for a tunnel set up just after Advanced was
 * installed or updated, and as one default route each from a quiet moment later on (ADR 0034, amended on 2026-12-22).
 *
 * **Why.** Android lets the apps inside a VPN receive nothing but what comes from its tunnel, and leaves the VPN's own app out of
 * that filter as the VPN comes up. Where it is told of that app's own install ("package added") only once its VPN is up, it puts
 * the app under the filter too: every connection and lookup of the network part then goes out and none is answered, for every
 * app, until the phone restarts or another VPN was up in between, whatever the app does (docs/ci-flakes.md, "Known failures of
 * Android"; AOSP's `PermissionMonitor.onPackageAdded`, Android 10 to 16; Mullvad's report of it after updates on 16, for
 * several VPN apps, is Google's issue 441315112, and Android 17 keeps the VPN's own app out). A return after an update is that
 * soon: back 1 s after it on Android 12, in run 51076539201, no connection was answered any more.
 *
 * Android sets that filter only for a VPN with a default route (`ConnectivityService.requiresVpnIsolation`,
 * `getVpnIsolationInterface` from 14 on: on 10 one of either version, from 11 on both). Two halves send the same addresses into
 * the tunnel, let no app past it that a default route would not, and leave no filter to be put under, however late Android tells.
 *
 * **What it costs.** Until the routes are [WHOLE], an app inside can be sent packets by the network beneath as well, as with no
 * VPN; and the setup that makes them whole is one more moment in which apps go out directly, as each setup is, with the list
 * of apps and the addresses kept: 2 to 38 ms in run 51076539201.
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
     * Whether a tunnel is set up with whole routes on the Android [sdk]: one that has them keeps them ([had]); else once
     * [TOLD_MS] passed since the install, [sinceInstall] by the phone's clock, or since the tunnel came up, [up] by the time since
     * boot, which began after the install, since an update ends the app. A clock set back since the install, [sinceInstall] below
     * 0, says nothing.
     */
    fun whole(sdk: Int, had: Boolean, sinceInstall: Long, up: Long): Boolean =
        sdk >= KEPT_OUT_SINCE || had || sinceInstall >= TOLD_MS || up >= TOLD_MS
}
