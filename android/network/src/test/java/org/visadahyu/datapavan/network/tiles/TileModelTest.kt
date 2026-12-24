package org.visadahyu.datapavan.network.tiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.summary.Summary

/** The two tiles' rules (W9, part 2): state and subtitle, locked and unlocked, with and without the profile; the taps. */
class TileModelTest {
    private val line = Summary.Line.TenMinutes(NowRows.Senders(apps = 3, bytes = 2_100_000))

    private fun facts(
        running: Boolean = true,
        locked: Boolean = false,
        profile: Boolean = false,
        answered: Boolean = true,
        restarted: Boolean = false,
        blockingOn: Boolean = true,
        pausedUntil: Long? = null,
    ) = TileModel.Facts(running, locked, profile, answered, restarted, line, blockingOn, pausedUntil, now = 1_000_000)

    @Test
    fun counts_only_while_unlocked_and_without_the_profile() {
        assertEquals(TileModel.View(TileModel.ACTIVE, TileModel.Subtitle.Counts(line)), TileModel.network(facts()))
        // Locked (or the screen off, or the panel closed): the state alone.
        assertEquals(TileModel.View(TileModel.ACTIVE, TileModel.Subtitle.On), TileModel.network(facts(locked = true)))
        // Under the profile, and before the question is answered (which reads as the profile): never a count.
        assertEquals(TileModel.Subtitle.On, TileModel.network(facts(profile = true)).subtitle)
        assertEquals(TileModel.Subtitle.On, TileModel.network(facts(answered = false)).subtitle)
        assertEquals(TileModel.Subtitle.On, TileModel.network(facts(profile = true, locked = true)).subtitle)
        assertFalse(TileModel.countsShown(facts(locked = true)))
        assertFalse(TileModel.countsShown(facts(profile = true)))
        assertFalse(TileModel.countsShown(facts(answered = false)))
        assertTrue(TileModel.countsShown(facts()))
    }

    @Test
    fun off_and_off_until_turned_on() {
        assertEquals(TileModel.View(TileModel.INACTIVE, TileModel.Subtitle.Off), TileModel.network(facts(running = false)))
        assertEquals(TileModel.View(TileModel.INACTIVE, TileModel.Subtitle.OffUntilTurnedOn), TileModel.network(facts(running = false, restarted = true)))
        assertEquals(TileModel.Subtitle.OffUntilTurnedOn, TileModel.network(facts(running = false, restarted = true, locked = true)).subtitle)
        // A restart in another boot without always-on leaves it off until turned on; with always-on, Android starts it.
        assertTrue(TunnelState.offSinceRestart(ranIn = 4, now = 5, alwaysOn = false))
        assertFalse(TunnelState.offSinceRestart(ranIn = 4, now = 5, alwaysOn = true))
        assertFalse(TunnelState.offSinceRestart(ranIn = 5, now = 5, alwaysOn = false))
        assertFalse(TunnelState.offSinceRestart(ranIn = -1, now = 5, alwaysOn = false))
    }

    /**
     * W9, the threat model's fixes (m2; its audit's J10): the slot taken is kept in the sealed settings, and reads as taken
     * while they cannot be opened, so that the tile opens the screen rather than take a slot another VPN may hold.
     */
    @Test
    fun the_slot_reads_as_taken_while_the_sealed_settings_cannot_be_opened() {
        assertTrue(TunnelState.slotTaken(open = false, stored = false))
        assertTrue(TunnelState.slotTaken(open = true, stored = true))
        assertFalse(TunnelState.slotTaken(open = true, stored = false))
    }

    @Test
    fun the_pause_tile_counts_its_minutes_down() {
        assertEquals(TileModel.View(TileModel.UNAVAILABLE, TileModel.Subtitle.BlockingOff), TileModel.pause(facts(blockingOn = false)))
        assertEquals(TileModel.View(TileModel.INACTIVE, TileModel.Subtitle.Blocking), TileModel.pause(facts()))
        assertEquals(TileModel.View(TileModel.ACTIVE, TileModel.Subtitle.Paused(10)), TileModel.pause(facts(pausedUntil = 1_000_000 + 10 * 60_000)))
        assertEquals(TileModel.Subtitle.Paused(1), TileModel.pause(facts(pausedUntil = 1_000_000 + 1_000)).subtitle)
        assertEquals(TileModel.Subtitle.Blocking, TileModel.pause(facts(pausedUntil = 1_000_000)).subtitle)
        assertEquals(5, TileModel.minutesLeft(1_000_000 + 4 * 60_000 + 1, 1_000_000))
        // The same whether locked or under the profile: it names no app and counts nothing.
        assertEquals(TileModel.pause(facts(pausedUntil = 2_000_000)), TileModel.pause(facts(pausedUntil = 2_000_000, locked = true, profile = true)))
    }

    /** Review T4: the tile's ask, given again from Recents as the task's first intent, is not acted on. */
    @Test
    fun the_tiles_ask_is_not_replayed_from_recents() {
        val tile = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        assertTrue(TileModel.asksFromTile(tile))
        assertFalse(TileModel.asksFromTile(tile or android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertFalse(TileModel.asksFromTile(0x00100000))
    }

    /** Taps: onboarding first; never a start while another VPN is up; lockdown's Off opens the screen; a pause resumes. */
    @Test
    fun taps() {
        fun tap(running: Boolean = false, answered: Boolean = true, otherVpn: Boolean = false, slotTaken: Boolean = false, lockdown: Boolean = false) =
            TileModel.networkTap(running, answered, otherVpn, slotTaken, lockdown)
        assertEquals(TileModel.NetworkTap.ONBOARDING, tap(answered = false))
        assertEquals(TileModel.NetworkTap.ONBOARDING, tap(answered = false, running = true))
        assertEquals(TileModel.NetworkTap.START, tap())
        assertEquals(TileModel.NetworkTap.OTHER_VPN, tap(otherVpn = true))
        assertEquals(TileModel.NetworkTap.STOP, tap(running = true))
        assertEquals(TileModel.NetworkTap.LOCKDOWN, tap(running = true, lockdown = true))
        assertEquals(TileModel.PauseTap.ONBOARDING, TileModel.pauseTap(answered = false, blockingOn = true, paused = false))
        assertEquals(TileModel.PauseTap.NOTHING, TileModel.pauseTap(answered = true, blockingOn = false, paused = false))
        assertEquals(TileModel.PauseTap.PAUSE, TileModel.pauseTap(answered = true, blockingOn = true, paused = false))
        assertEquals(TileModel.PauseTap.RESUME, TileModel.pauseTap(answered = true, blockingOn = true, paused = true))
    }

    /**
     * Review T2 and T5: the tap's order. What a tap does is decided without `VpnService.prepare`, which for an app that
     * holds consent takes the slot at once; another VPN up, or the slot taken from the last run (a tool still
     * connecting, with no VPN network yet), opens the screen and never prepares; `prepare` is called only once the
     * phone is unlocked and the tap, decided again then, is a start; its answer makes it a start or the consent screen.
     */
    @Test
    fun prepare_only_after_the_unlock_and_never_beside_another_vpn() {
        val taps = TileModel.NetworkTap.entries
        for (tap in taps) assertFalse("$tap before the unlock", TileModel.mayPrepare(unlocked = false, tap = tap))
        for (tap in taps - TileModel.NetworkTap.START) assertFalse("$tap after the unlock", TileModel.mayPrepare(unlocked = true, tap = tap))
        assertTrue(TileModel.mayPrepare(unlocked = true, tap = TileModel.NetworkTap.START))
        val bools = listOf(false, true)
        for (running in bools) for (answered in bools) for (otherVpn in bools) for (slotTaken in bools) for (lockdown in bools) {
            val tap = TileModel.networkTap(running, answered, otherVpn, slotTaken, lockdown)
            val prepares = TileModel.mayPrepare(unlocked = true, tap = tap)
            if (otherVpn || slotTaken || running || !answered) {
                assertFalse("running $running, answered $answered, other VPN $otherVpn, slot taken $slotTaken: $tap", prepares)
            } else {
                assertTrue(prepares)
            }
        }
        // The slot taken, no other VPN seen: the screen, as for another VPN up.
        assertEquals(TileModel.NetworkTap.OTHER_VPN, TileModel.networkTap(running = false, answered = true, otherVpn = false, slotTaken = true, lockdown = false))
        assertEquals(TileModel.NetworkTap.START, TileModel.started(consent = true))
        assertEquals(TileModel.NetworkTap.CONSENT, TileModel.started(consent = false))
    }
}
