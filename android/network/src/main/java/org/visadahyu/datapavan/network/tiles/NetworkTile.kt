package org.visadahyu.datapavan.network.tiles

import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.TileService
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import org.visadahyu.datapavan.network.MainActivity
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.setup.SetupActivity
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.safety.Profile

/**
 * The Quick Settings tile "Datapavan" (ADR 0046 (c); ADR 0034's exported components; W9, part 2): it turns the network
 * part on and off, and its subtitle states its state. It accepts nothing from any intent: Android binds it (guarded by
 * `BIND_QUICK_SETTINGS_TILE`) and calls it. Every tap goes through the phone's unlock first (`unlockAndRun`), so that a
 * phone left on a table can be neither stopped nor made to take another VPN's slot from its shade. Turning it on never
 * takes the slot behind a tool's back: with another VPN up, or the slot taken from the network part's last run (a tool
 * still connecting has no VPN network yet), the tap opens the network screen, which says what starting would do and
 * starts only on the user's own tap (the audit's critical 1; review T2). Under Android's lockdown its Off does not stop
 * the tunnel, which would leave the phone with no traffic until the tunnel starts again (AOSP's `Vpn` does not start an
 * always-on VPN its own app stopped): it opens the network screen, which says so and stops there.
 */
class NetworkTile : TileService() {
    private var listening = false
    private val scope = kotlinx.coroutines.MainScope()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * While the panel shows the tile, the tunnel's start or stop and the screen's turning off or on draw it again: a
     * count goes at screen-off even where SystemUI keeps the tile bound with the panel left open (seen on Android 11).
     */
    private var watching: kotlinx.coroutines.Job? = null

    override fun onTileAdded() {
        TunnelState.tile(this, Tiles.NETWORK, added = true)
    }

    override fun onTileRemoved() {
        TunnelState.tile(this, Tiles.NETWORK, added = false)
    }

    override fun onStartListening() {
        listening = true
        show()
        watching?.cancel()
        watching = scope.launch {
            merge(NetworkVpnService.running.drop(1).map { }, NetworkProcess.screen.drop(1).map { }).collect { show() }
        }
    }

    /** The counts go as the panel closes, so that SystemUI's cached state never holds one (the audit's major 5). */
    override fun onStopListening() {
        watching?.cancel()
        watching = null
        listening = false
        show()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * A tap: what opens a screen is handed to SystemUI at once, which asks for the phone's unlock before it shows it
     * (`startActivityAndCollapse`); what starts or stops the tunnel runs only after the unlock (`unlockAndRun`), decided
     * again then, and only there is `VpnService.prepare` called, for a start ([TileModel.mayPrepare]; review T2): before
     * the unlock nothing is asked of Android that could take another VPN's slot.
     */
    override fun onClick() {
        // In a process the tile's binding just started, the sealed settings may not be read yet, and an unread store
        // reads as the slot taken, which would open the screen in place of a start (the review's E5): the tap is decided
        // once a try to open them ended, open or not, on the main thread again.
        val sealed = org.visadahyu.datapavan.network.SealedSettings.of(this)
        if (sealed.state == org.visadahyu.datapavan.network.SealedSettings.State.UNREAD) {
            sealed.afterOpen { main.post { if (sealed.state != org.visadahyu.datapavan.network.SealedSettings.State.UNREAD) onClick() } }
            return
        }
        val tap = tap()
        Tiles.lab(this, "tile network click $tap locked $isLocked secure $isSecure")
        when (tap) {
            TileModel.NetworkTap.START, TileModel.NetworkTap.STOP -> unlockAndRun {
                // Decided again after the unlock: a change meanwhile (another VPN came up) does nothing, and a new tap
                // says why.
                val again = tap()
                if (again != tap) return@unlockAndRun
                if (again == TileModel.NetworkTap.STOP) return@unlockAndRun run(again)
                if (!TileModel.mayPrepare(unlocked = !isLocked, again)) return@unlockAndRun
                val started = TileModel.started(consent = VpnService.prepare(this) == null)
                Tiles.lab(this, "tile network unlocked $started")
                run(started)
            }
            else -> run(tap)
        }
    }

    private fun show() {
        NetworkProcess.ensure(this)
        Tiles.draw(this, Tiles.NETWORK, R.string.tile_network_label, TileModel.network(Tiles.facts(this, listening)))
    }

    /**
     * What a tap does now, from what can be read without touching Android's VPN slot: `VpnService.prepare` is not
     * called here, since for an app that holds consent it makes that app the prepared VPN at once and tears any other
     * VPN down, one that is still connecting and has no VPN network yet included (AOSP's `Vpn.prepare`,
     * `prepareInternal`; seen on the Android 15 emulator against the lab's observer, W9 part 2).
     */
    private fun tap(): TileModel.NetworkTap {
        NetworkProcess.ensure(this)
        val running = NetworkVpnService.running.value
        return TileModel.networkTap(
            running = running,
            answered = Steps.answered(Profile.value(this)),
            otherVpn = !running && TunnelState.otherVpnUp(this),
            slotTaken = !running && TunnelState.slotTaken(this),
            // Read again from the running tunnel: the user may have turned lockdown on since it started (review T1).
            lockdown = running && TunnelState.lockdownNow(this),
        )
    }

    private fun run(action: TileModel.NetworkTap) {
        when (action) {
            TileModel.NetworkTap.ONBOARDING -> Tiles.open(this, Intent(this, SetupActivity::class.java))
            TileModel.NetworkTap.CONSENT, TileModel.NetworkTap.OTHER_VPN ->
                Tiles.open(this, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_START, true))
            TileModel.NetworkTap.LOCKDOWN -> Tiles.open(this, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_STOP, true))
            TileModel.NetworkTap.START -> try {
                startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_START))
            } catch (e: IllegalStateException) {
                // Android refused a start from the background: the network screen starts it.
                Tiles.open(this, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_START, true))
            }
            TileModel.NetworkTap.STOP -> try {
                startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_STOP))
            } catch (e: IllegalStateException) {
                Tiles.open(this, Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_STOP, true))
            }
        }
        show()
    }
}
