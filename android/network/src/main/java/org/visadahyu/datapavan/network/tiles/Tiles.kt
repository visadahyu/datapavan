package org.visadahyu.datapavan.network.tiles

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.Formatter
import android.util.Log
import org.visadahyu.datapavan.network.Engine
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.network.summary.Summary
import org.visadahyu.datapavan.safety.Profile

/**
 * What both tiles share (W9, part 2): the facts read from the phone, the drawing of a [TileModel.View] onto Android's
 * tile, and the way they ask to be drawn again. Both run in the network process, where the tunnel's state is.
 */
internal object Tiles {
    const val NETWORK = "network"
    const val PAUSE = "pause"

    /**
     * Has SystemUI ask both tiles to draw themselves again (`requestListeningState`, which needs the tiles to be active
     * ones): at the tunnel's start and stop, at screen-off and screen-on, so that a count never stays in SystemUI's
     * cached or saved state (Android 12 and later keep a custom tile's last state on their disk) after the screen went
     * off, and when the switch or blocking changes.
     */
    fun refresh(context: Context) {
        for (tile in listOf(NetworkTile::class.java, PauseTile::class.java)) {
            try {
                TileService.requestListeningState(context, ComponentName(context, tile))
            } catch (e: RuntimeException) {
                // A tile not added, or SystemUI not ready: it reads the facts when it is next shown.
            }
        }
    }

    /**
     * The facts the tiles' rules read. [listening] is false in `onStopListening`, where the counts go; the engine's
     * memory is read only where a count may show (never locked, never under the profile).
     */
    fun facts(service: TileService, listening: Boolean): TileModel.Facts {
        NetworkProcess.ensure(service)
        val running = NetworkVpnService.running.value
        val value = Profile.value(service)
        val profile = Profile.on(service)
        val locked = !listening || service.isLocked || !NetworkProcess.screen.value.on
        val answered = Steps.answered(value)
        val blocking = BlockingSettings.of(service)
        val now = System.currentTimeMillis()
        val counts = running && !locked && !profile && answered
        val line = if (counts) Snapshot.parse(Engine.nativeActivity())?.let { Summary.line(it, now) } else null
        return TileModel.Facts(
            running = running,
            locked = locked,
            profile = profile,
            answered = answered,
            offSinceRestart = TunnelState.offSinceRestart(service, running),
            line = line,
            blockingOn = blocking.on,
            pausedUntil = blocking.pausedUntil(now),
            now = now,
        )
    }

    /** Draws [view] with [label] onto the tile; in debug builds also says it in the log, for the emulator check. */
    fun draw(service: TileService, name: String, label: Int, view: TileModel.View) {
        val tile = service.qsTile ?: return
        val subtitle = subtitle(service, view.subtitle)
        tile.label = service.getString(label)
        tile.state = when (view.state) {
            TileModel.ACTIVE -> Tile.STATE_ACTIVE
            TileModel.INACTIVE -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        tile.subtitle = subtitle
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = subtitle
        tile.contentDescription = service.getString(label)
        tile.updateTile()
        if (service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.i(LAB_TAG, "tile $name state ${tile.state} subtitle $subtitle")
        }
    }

    fun subtitle(context: Context, subtitle: TileModel.Subtitle): String = when (subtitle) {
        TileModel.Subtitle.On -> context.getString(R.string.tile_on)
        TileModel.Subtitle.Off -> context.getString(R.string.tile_off)
        TileModel.Subtitle.OffUntilTurnedOn -> context.getString(R.string.tile_off_until)
        TileModel.Subtitle.Blocking -> context.getString(R.string.tile_blocking_on)
        TileModel.Subtitle.BlockingOff -> context.getString(R.string.tile_blocking_off)
        is TileModel.Subtitle.Paused -> context.resources.getQuantityString(R.plurals.tile_paused, subtitle.minutes, subtitle.minutes)
        is TileModel.Subtitle.Counts -> when (val line = subtitle.line) {
            is Summary.Line.TenMinutes -> if (line.apps == 0) {
                context.getString(R.string.tile_counts_none)
            } else {
                context.resources.getQuantityString(R.plurals.tile_counts, line.apps, line.apps, Formatter.formatShortFileSize(context, line.bytes))
            }
            is Summary.Line.WhileOff -> context.resources.getQuantityString(
                R.plurals.tile_counts_while_off, line.apps, line.apps, Formatter.formatShortFileSize(context, line.bytes),
            )
        }
    }

    /**
     * Opens [intent], one of this app's own screens, from a tile and closes the panel: from Android 14 only with a
     * `PendingIntent` (`startActivityAndCollapse(Intent)` throws for an app that targets 34 or later).
     */
    fun open(service: TileService, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            service.startActivityAndCollapse(
                PendingIntent.getActivity(service, intent.component?.className.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION")
            service.startActivityAndCollapse(intent)
        }
    }

    /** The debug builds' log tag the emulator check reads the tiles' state by (scripts/verify-onboarding.sh). */
    const val LAB_TAG = "DatapavanTile"
}
