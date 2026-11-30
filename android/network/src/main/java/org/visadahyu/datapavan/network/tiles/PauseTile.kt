package org.visadahyu.datapavan.network.tiles

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.blocking.BlockingChange
import org.visadahyu.datapavan.network.setup.SetupActivity
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.safety.Profile

/**
 * The Quick Settings tile "Pause blocking" (ADR 0053 decision 6 (c); W9, part 2): tracker blocking's ten-minute pause,
 * in one tap, a second tile beside "Datapavan" since one tile has one tap. Unavailable while blocking is off; it names
 * no app; its subtitle counts the pause's minutes down; a tap while paused resumes. The pause goes through the same
 * handover to the running engine as the network screen's ([BlockingChange]), after the phone's unlock
 * (`unlockAndRun`). It accepts nothing from any intent.
 */
class PauseTile : TileService() {
    private val main = Handler(Looper.getMainLooper())
    private val countdown = object : Runnable {
        override fun run() {
            show()
            main.postDelayed(this, COUNTDOWN_MS)
        }
    }

    override fun onTileAdded() {
        TunnelState.tile(this, Tiles.PAUSE, added = true)
    }

    override fun onTileRemoved() {
        TunnelState.tile(this, Tiles.PAUSE, added = false)
    }

    override fun onStartListening() {
        main.removeCallbacks(countdown)
        countdown.run()
    }

    override fun onStopListening() {
        main.removeCallbacks(countdown)
        show()
    }

    /** Onboarding opens at once, SystemUI asking for the unlock first; the pause and its end only after the unlock. */
    override fun onClick() {
        Tiles.lab(this, "tile pause click locked $isLocked secure $isSecure")
        if (!Steps.answered(Profile.value(this))) {
            Tiles.open(this, Intent(this, SetupActivity::class.java))
            return
        }
        unlockAndRun { tap() }
    }

    private fun show() {
        NetworkProcess.ensure(this)
        Tiles.draw(this, Tiles.PAUSE, R.string.tile_pause_label, TileModel.pause(Tiles.facts(this, listening = false)))
    }

    private fun tap() {
        NetworkProcess.ensure(this)
        val facts = Tiles.facts(this, listening = false)
        val paused = facts.pausedUntil?.let { it > facts.now } == true
        when (TileModel.pauseTap(Steps.answered(Profile.value(this)), facts.blockingOn, paused)) {
            TileModel.PauseTap.ONBOARDING -> Tiles.open(this, Intent(this, SetupActivity::class.java))
            TileModel.PauseTap.PAUSE -> BlockingChange.change(this, full = false) { it.pause(System.currentTimeMillis()) }
            TileModel.PauseTap.RESUME -> BlockingChange.change(this, full = false) { it.resume() }
            TileModel.PauseTap.NOTHING -> Unit
        }
        show()
    }

    private companion object {
        /** How often the minutes left are drawn again while the panel is open. */
        const val COUNTDOWN_MS = 15_000L
    }
}
