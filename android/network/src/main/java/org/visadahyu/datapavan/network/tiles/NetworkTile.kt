package org.visadahyu.datapavan.network.tiles

import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.TileService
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

    override fun onTileAdded() {
        TunnelState.tile(this, Tiles.NETWORK, added = true)
    }

    override fun onTileRemoved() {
        TunnelState.tile(this, Tiles.NETWORK, added = false)
    }

    override fun onStartListening() {
        listening = true
        show()
    }

    /** The counts go as the panel closes, so that SystemUI's saved state never holds one (the audit's major 5). */
    override fun onStopListening() {
        listening = false
        show()
    }

    override fun onClick() {
        unlockAndRun { tap() }
    }

    private fun show() {
        NetworkProcess.ensure(this)
        Tiles.draw(this, Tiles.NETWORK, R.string.tile_network_label, TileModel.network(Tiles.facts(this, listening)))
    }

    private fun tap() {
        NetworkProcess.ensure(this)
        val running = NetworkVpnService.running.value
        val action = TileModel.networkTap(
            running = running,
            answered = Steps.answered(Profile.value(this)),
            consent = VpnService.prepare(this) == null,
            otherVpn = TunnelState.otherVpnUp(this),
            lockdown = running && TunnelState.lockdown.value == true,
        )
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
