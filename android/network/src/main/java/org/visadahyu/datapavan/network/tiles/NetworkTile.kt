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
 * takes the slot behind a tool's back: with another VPN up, the tap opens the network screen, which says what starting
 * would do and starts only on the user's own tap (the audit's critical 1). Under Android's lockdown its Off does not stop
 * the tunnel, which would leave the phone with no traffic until the tunnel starts again (AOSP's `Vpn` does not start an
 * always-on VPN its own app stopped): it opens the network screen, which says so and stops there.
 */
class NetworkTile : TileService() {
    private var listening = false
    private val scope = kotlinx.coroutines.MainScope()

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
     * (`startActivityAndCollapse`, which needs the tap's own window token, gone once the panel closes for the unlock);
     * what starts or stops the tunnel runs only after the unlock (`unlockAndRun`), decided again then.
     */
    override fun onClick() {
        val action = action()
        Tiles.lab(this, "tile network click $action locked $isLocked secure $isSecure")
        when (action) {
            // Decided again after the unlock: a change meanwhile (another VPN came up) does nothing, and a new tap says why.
            TileModel.NetworkTap.START, TileModel.NetworkTap.STOP -> unlockAndRun { action().takeIf { it == action }?.let(::run) }
            else -> run(action)
        }
    }

    private fun show() {
        NetworkProcess.ensure(this)
        Tiles.draw(this, Tiles.NETWORK, R.string.tile_network_label, TileModel.network(Tiles.facts(this, listening)))
    }

    /**
     * What a tap does now. `VpnService.prepare` is never called while another VPN is up: for an app that holds consent it
     * makes that app the prepared VPN at once, which tears the other VPN down (AOSP's `Vpn.prepare`, `prepareInternal`;
     * seen on the Android 15 emulator against the lab's observer, W9 part 2), so asking is itself taking the slot.
     */
    private fun action(): TileModel.NetworkTap {
        NetworkProcess.ensure(this)
        val running = NetworkVpnService.running.value
        val answered = Steps.answered(Profile.value(this))
        val otherVpn = !running && TunnelState.otherVpnUp(this)
        return TileModel.networkTap(
            running = running,
            answered = answered,
            consent = running || otherVpn || !answered || VpnService.prepare(this) == null,
            otherVpn = otherVpn,
            lockdown = running && TunnelState.lockdown.value == true,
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
