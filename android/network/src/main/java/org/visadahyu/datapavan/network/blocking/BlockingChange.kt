package org.visadahyu.datapavan.network.blocking

import android.content.Context
import android.content.Intent
import org.visadahyu.datapavan.network.NetworkVpnService

/**
 * A change of tracker blocking's settings, kept and handed to the running tunnel (W8, part 3a; W9, part 2): [full] for a
 * setting that changes what is covered, which has the service read the apps again; not for the pause, which it hands
 * at once ([BlockingHandover]). The network screen and the "Pause blocking" tile both go through it, so that the tile's
 * pause reaches the engine as the screen's does (the audit's major 7).
 */
internal object BlockingChange {
    fun change(context: Context, full: Boolean, change: (BlockingSettings) -> Unit) {
        change(BlockingSettings.of(context))
        if (!NetworkVpnService.running.value) return
        try {
            context.startService(
                Intent(context, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_BLOCKING)
                    .putExtra(NetworkVpnService.EXTRA_FULL, full),
            )
        } catch (e: IllegalStateException) {
            // Android refused a start from the background: the running service hands the settings again at its next change.
        }
    }
}
