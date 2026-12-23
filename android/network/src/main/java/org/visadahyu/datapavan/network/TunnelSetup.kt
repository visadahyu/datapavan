package org.visadahyu.datapavan.network

/**
 * What of a tunnel's setup can change while it runs. It decides whether the tunnel is set up again at all
 * ([changesNothing]), and whether the running engine may take it then ([canSwap], ADR 0044, unit 12b): the tunnel's
 * [addresses], to which the apps' connections and the engine's listeners are bound, the apps the network part handed
 * Android's `Builder`, in the order it handed them, and whether its routes are whole ([TunnelRoutes]), which neither the engine
 * nor Android's choice below asks.
 *
 * Android keeps the VPN network, and updates it in place, only when `allowBypass` and the allowed and
 * disallowed apps are as before, the apps compared as ordered lists (AOSP's
 * `Vpn.updateLinkPropertiesInPlaceIfPossible`, read in review, not measured on a device); the network part never calls
 * `allowBypass`, nor `setHttpProxy` (the engine carries apps through the network's own proxy itself since the proxy
 * record's unit S2, ADR 0052 decision 11, so a proxy is no part of the setup), so only the lists can differ. Otherwise
 * Android connects a new network, with a new netId,
 * before the old one goes, and netd marks the packets that arrive on the tunnel with the network's netId,
 * which the connections the network part's engine accepted keep (`tcp_fwmark_accept`): once the old network goes they
 * route nowhere, and a new engine, whose connections reset at once, is the better end for them.
 */
internal data class TunnelSetup(
    val addresses: TunnelAddresses.Set,
    /** The apps only allowed in the tunnel, in the order the network part added them; debug builds' test only. */
    val allowedApps: List<String>,
    /** The apps left out of the tunnel, in the order the network part added them. */
    val disallowedApps: List<String>,
    /** Whether the routes are one default route each, not halves of it. */
    val wholeRoutes: Boolean = true,
) {
    companion object {
        /**
         * Whether the running engine may take the tunnel set up again as [after], from the one set up as
         * [before]: only when Android keeps the VPN network, its ordered lists of apps unchanged, and the
         * addresses are the same. Otherwise, and with no setup before, a new engine starts.
         */
        fun canSwap(before: TunnelSetup?, after: TunnelSetup): Boolean = before?.copy(wholeRoutes = after.wholeRoutes) == after

        /**
         * Whether a tunnel that stands as [before] would be the same set up again as [wanted], so that it is left as it is:
         * each setup again is a moment in which Android lets the apps inside go out directly. [before] holds the apps the
         * `Builder` took, so where it refused one the setup is made, in case it takes it now. An app installed anew, with
         * the list as it was, would gain nothing by a setup: Android reads the listed apps' UIDs only where the list
         * itself changed (AOSP's `Vpn.updateLinkPropertiesInPlaceIfPossible`). Halves of the routes made whole are nothing
         * either, but where the setup is [forRoutes]: they wait for a quiet moment of their own, or for a setup that is made anyway.
         */
        fun changesNothing(before: TunnelSetup?, wanted: TunnelSetup, forRoutes: Boolean = false): Boolean =
            if (forRoutes) before == wanted else canSwap(before, wanted)

        /**
         * Hands [packages] to [add] in sorted order, and gives the ones it took, in that order. The same
         * set so gives Android the same list at each setup, whatever order the set comes in, as from
         * `SharedPreferences.getStringSet`'s `HashSet`, which was what changed the list when the apps had
         * not. AOSP's `Builder` takes a package no longer installed too, and keeps its name in the list
         * (its `verifyApp` ignores a missing one); [add] says false where a `Builder` refused one, as an
         * Android maker's might, with `NameNotFoundException`, so that the list kept is the one Android
         * has either way.
         */
        fun added(packages: Iterable<String>, add: (String) -> Boolean): List<String> {
            val taken = mutableListOf<String>()
            for (app in packages.toSortedSet()) {
                if (add(app)) taken += app
            }
            return taken
        }
    }
}
