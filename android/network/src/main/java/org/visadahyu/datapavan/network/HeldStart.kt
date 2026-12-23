package org.visadahyu.datapavan.network

/**
 * What a start of the tunnel without the user does before onboarding has run to its end (N5, the maintainer's decision
 * of 2026-11-30, «بله، بساز», ADR 0047 decision 7), as pure functions the JVM tests hold: it holds every app, Advanced's
 * own aside, until onboarding's start step is passed. Every wipe's share in the network part takes that step back
 * (`Setup.wiped`, in the shared module), the forgotten code's without the profile included, before the chain, the
 * configurations and the apps left out go, and a whole wipe's sweep then deletes onboarding's file; a fresh install has
 * no always-on VPN unless the user set one, so such a start is, in practice, Android's always-on VPN starting Advanced
 * again after a wipe, at a boot, or Android making the service again once the network process ended and no frozen copy came
 * back ([Return], [Carried]; the maintainer, 2026-12-22). Holding then keeps every formerly chained app from
 * going out directly from the user's own address, at the cost of no connectivity until the user chooses again, and it
 * needs no marker of the wipe: the start step unpassed, or the file absent, is the only sign, and a new user has it too.
 * "Set up again" keeps the step passed (`SetupProgress.again`). While [Frozen] holds a wipe's copy (the process
 * that ran the wipe still runs its tunnel, or the one after it has the copy back), nothing changes: the frozen routes keep
 * working, and the next start decides.
 */
internal object HeldStart {
    /**
     * Whether a start by [action] is the user's own: onboarding's start step, the network screen's switch and the tile
     * after the phone's unlock all send [NetworkVpnService.ACTION_START]; Android's always-on VPN, at a boot or after
     * the user set it, starts the service with `android.net.VpnService` (VpnService.SERVICE_INTERFACE), and any other
     * action that reaches a start is no user's either.
     */
    fun byUser(action: String?): Boolean = action == NetworkVpnService.ACTION_START

    /**
     * Whether a start holds every app: one the user did not make ([byUser] false), while onboarding is not done
     * ([setupDone], its file absent or unfinished), and no wipe's frozen copy runs ([frozen], [Frozen.on]).
     */
    fun holds(byUser: Boolean, setupDone: Boolean, frozen: Boolean): Boolean = !byUser && !setupDone && !frozen

    /**
     * Whether a hold ends now: once onboarding's start step is passed ([setupDone]), by "Start" or "Not now", the normal
     * routes apply. A wipe while the hold runs does not end it: the frozen copy of empty stores would send every app out.
     */
    fun releases(holding: Boolean, setupDone: Boolean): Boolean = holding && setupDone

    /**
     * The UIDs the held chain names: every installed app's ([installed]) but Advanced's own ([own]), whose network part
     * reaches the networks beneath through protected sockets and whose own unprotected flows go their usual way. An app
     * installed during the hold is not among them: the engine asks the service where it goes, and the answer is the
     * held chain's ([NetworkVpnService.routeOfApp]).
     */
    fun heldUids(installed: Iterable<Int>, own: Int): IntArray = installed.filter { it != own }.distinct().sorted().toIntArray()
}
