package org.visadahyu.datapavan.network.tiles

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NowActivity

/**
 * A long press on either tile (ADR 0046 (d); ADR 0047's tile row; W9, part 2): SystemUI starts this app's activity for
 * `ACTION_QS_TILE_PREFERENCES`, which is exported for it. It has no screen and accepts nothing from its intent (neither
 * the tile's component nor its state): it opens "Now", after the phone's unlock where the phone is locked, and "Now"
 * stays behind Advanced's own lock as it always is.
 */
class TilePreferencesActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        if (savedInstanceState != null) {
            finish()
            return
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() = openNow()

                    override fun onDismissCancelled() = finish()

                    override fun onDismissError() = finish()
                },
            )
        } else {
            openNow()
        }
    }

    private fun openNow() {
        startActivity(NowActivity.intent(this))
        finish()
    }
}
