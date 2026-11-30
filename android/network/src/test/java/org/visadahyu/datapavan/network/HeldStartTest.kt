package org.visadahyu.datapavan.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.setup.SetupProgress

/**
 * N5, the maintainer's decision of 2026-11-30 (ADR 0047, decision 7): a start the user did not make holds every app,
 * Advanced's own aside, while onboarding is not done and no wipe's frozen copy runs, until onboarding's start step is
 * passed.
 */
class HeldStartTest {
    /** Only the user's own start, from onboarding, the network screen's switch or the tile, is the user's. */
    @Test
    fun only_the_users_start_action_is_the_users() {
        assertTrue(HeldStart.byUser(NetworkVpnService.ACTION_START))
        // Android's always-on VPN, at a boot or once set (VpnService.SERVICE_INTERFACE).
        assertFalse(HeldStart.byUser("android.net.VpnService"))
        assertFalse(HeldStart.byUser(null))
        assertFalse(HeldStart.byUser(NetworkVpnService.ACTION_APPLY_CHAIN))
    }

    /** Every case of the start: who started it, whether onboarding is done, whether a wipe's frozen copy runs. */
    @Test
    fun only_an_unattended_start_before_onboarding_is_done_and_with_nothing_frozen_holds() {
        for (byUser in listOf(true, false)) {
            for (setupDone in listOf(true, false)) {
                for (frozen in listOf(true, false)) {
                    assertEquals(
                        "byUser=$byUser setupDone=$setupDone frozen=$frozen",
                        !byUser && !setupDone && !frozen,
                        HeldStart.holds(byUser, setupDone, frozen),
                    )
                }
            }
        }
        // The case the decision is for: Android's always-on VPN after a wipe, which took onboarding's file.
        assertTrue(HeldStart.holds(HeldStart.byUser("android.net.VpnService"), SetupProgress.decode(null).done, frozen = false))
        // The same start while the process that ran the wipe still runs its tunnel's frozen copy changes nothing.
        assertFalse(HeldStart.holds(HeldStart.byUser("android.net.VpnService"), SetupProgress.decode(null).done, frozen = true))
        // The user's own start goes the normal way, onboarding done or not.
        assertFalse(HeldStart.holds(HeldStart.byUser(NetworkVpnService.ACTION_START), SetupProgress.decode(null).done, frozen = false))
    }

    /** Onboarding is done only once its start step is passed: every step before it still holds. */
    @Test
    fun onboarding_unfinished_holds_and_its_start_step_releases() {
        val unfinished = SetupProgress.decode("seen=what,profile,retention,tool\nsummary=off\n".toByteArray())
        assertFalse(unfinished.done)
        assertTrue(HeldStart.holds(byUser = false, setupDone = unfinished.done, frozen = false))
        assertFalse(HeldStart.releases(holding = true, setupDone = unfinished.done))
        val passed = SetupProgress.decode("seen=what,profile,retention,tool,start\nsummary=off\n".toByteArray())
        assertTrue(passed.done)
        assertTrue(HeldStart.releases(holding = true, setupDone = passed.done))
        // Nothing to release where nothing is held.
        assertFalse(HeldStart.releases(holding = false, setupDone = passed.done))
        // Onboarding set up again ("Set up again", every step unseen) while a normal tunnel runs holds nothing: the
        // hold is decided at a start alone.
        assertFalse(HeldStart.releases(holding = false, setupDone = false))
    }

    /** The held chain names every installed app but Advanced's own, each UID once, whatever the order it came in. */
    @Test
    fun the_held_chain_names_every_app_but_advanceds_own() {
        val own = 10_155
        assertArrayEquals(intArrayOf(0, 1000, 2000, 10_160, 10_170), HeldStart.heldUids(listOf(10_170, 2000, own, 1000, 0, 10_160, 2000), own))
        assertArrayEquals(intArrayOf(), HeldStart.heldUids(listOf(own), own))
    }
}
