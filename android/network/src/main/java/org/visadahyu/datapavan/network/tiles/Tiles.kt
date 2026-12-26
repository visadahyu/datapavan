package org.visadahyu.datapavan.network.tiles

import android.app.PendingIntent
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
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.network.summary.Summary
import org.visadahyu.datapavan.safety.Profile

/**
 * What both tiles share (W9, part 2): the facts read from the phone, and the drawing of a [TileModel.View] onto
 * Android's tile. Both run in the network process, where the tunnel's state is.
 *
 * They are not active tiles: SystemUI binds them each time the panel shows them, and they draw from the facts then
 * (`onStartListening`) and once more without a count as it closes (`onStopListening`), which the screen's turning off
 * closes too. An active tile is drawn only when its app asks (`requestListeningState`), and Advanced has no boot
 * receiver to ask after a restart (ADR 0034), so SystemUI would show the state saved before it, "On" for a tunnel that
 * is off; and Android 12 and later save only an active tile's last state to their disk (AOSP's
 * `CustomTileStatePersister`, read for W9), so a tile that is not active leaves no count there.
 */
internal object Tiles {
    const val NETWORK = "network"
    const val PAUSE = "pause"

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
        val line = if (counts) Snapshot.parse(Engine.nativeActivity())?.let { Summary.line(it, now, Owners.asks, NetworkVpnService.outsideUntil) } else null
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
        val said = said(service, view.subtitle)
        tile.label = service.getString(label)
        tile.state = when (view.state) {
            TileModel.ACTIVE -> Tile.STATE_ACTIVE
            TileModel.INACTIVE -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        tile.subtitle = subtitle
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = said
        tile.contentDescription = service.getString(label)
        tile.updateTile()
        if (service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.i(LAB_TAG, "tile $name state ${tile.state} subtitle $subtitle")
        }
    }

    /** Debug builds: a tile's tap, for the emulator check. */
    fun lab(service: TileService, line: String) {
        if (service.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) Log.i(LAB_TAG, line)
    }

    /**
     * What a screen reader hears after the switch's own On or Off, which SystemUI says first: only what the subtitle
     * adds to it, so that it never says "Off, Off" (the TalkBack walk of 2026-11-30); null where it adds nothing.
     */
    fun said(context: Context, subtitle: TileModel.Subtitle): String? = when (subtitle) {
        TileModel.Subtitle.On, TileModel.Subtitle.Off -> null
        is TileModel.Subtitle.Counts -> counts(context, subtitle.line)
        else -> subtitle(context, subtitle)
    }

    /** The summary's counts in a tile's few words. */
    private fun counts(context: Context, line: Summary.Line): String {
        val off = line is Summary.Line.WhileOff
        val apps = line.sent.apps
        val said = when (line.sent.says) {
            NowRows.Says.APPS -> context.resources.getQuantityString(
                if (off) R.plurals.tile_counts_while_off else R.plurals.tile_counts,
                apps, apps, Formatter.formatShortFileSize(context, line.sent.bytes),
            )
            NowRows.Says.UNNAMED, NowRows.Says.UNASKED -> context.getString(
                if (off) R.string.tile_counts_while_off_unnamed else R.string.tile_counts_unnamed,
                Formatter.formatShortFileSize(context, line.sent.unnamed),
            )
            NowRows.Says.NOT_SEEN -> context.getString(if (off) R.string.tile_counts_while_off_saw_none else R.string.tile_counts_saw_none)
            NowRows.Says.NONE -> context.getString(if (off) R.string.tile_counts_while_off_none else R.string.tile_counts_none)
        }
        val also = line.sent.also
        return if (also > 0) context.getString(R.string.tile_counts_and_unnamed, said, Formatter.formatShortFileSize(context, also)) else said
    }

    fun subtitle(context: Context, subtitle: TileModel.Subtitle): String = when (subtitle) {
        TileModel.Subtitle.On -> context.getString(R.string.tile_on)
        TileModel.Subtitle.Off -> context.getString(R.string.tile_off)
        TileModel.Subtitle.OffUntilTurnedOn -> context.getString(R.string.tile_off_until)
        TileModel.Subtitle.Blocking -> context.getString(R.string.tile_blocking_on)
        TileModel.Subtitle.BlockingOff -> context.getString(R.string.tile_blocking_off)
        is TileModel.Subtitle.Paused -> context.resources.getQuantityString(R.plurals.tile_paused, subtitle.minutes, subtitle.minutes)
        is TileModel.Subtitle.Counts -> context.getString(R.string.tile_on_with, counts(context, subtitle.line))
    }

    /**
     * Opens [intent], one of this app's own screens, from a tile and closes the panel: from Android 14 only with a
     * `PendingIntent` (`startActivityAndCollapse(Intent)` throws for an app that targets 34 or later).
     */
    // Below 14 the PendingIntent form does not exist: the Intent form is the only one there.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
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
