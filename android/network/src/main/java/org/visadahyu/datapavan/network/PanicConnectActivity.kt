package org.visadahyu.datapavan.network

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.safety.PanicConnectScreen
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.callerOf

/**
 * Advanced's screen for a PanicKit connection or disconnection that a trigger app asked for (W9, part 1, decision 5,
 * and its audit's major 3), in the network process and behind Advanced's own lock: not exported, started only by the
 * responder (`org.visadahyu.datapavan.panic.PanicActivity`), which forwards the trigger app's request for a result here.
 * Locked, the user unlocks first; nothing connects without the user's tap.
 */
class PanicConnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        ScreenProtection.attach(this, screenshotsForTests = false)
        val caller = callerOf(this)
        if (caller == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // Connecting gives another app the power to delete everything: with a code set, the code is asked for first,
        // even over an open guarded screen (W9, part 3, part 1's loose end 4 (b)). Only at the first start, not again
        // after a rotation.
        if (savedInstanceState == null && AppLock.of(this).hasCode) AppLock.lock(this)
        LockGate.guard(this) {
            val codeSet = AppLock.of(this).hasCode
            setContent {
                NetworkTheme {
                    ProtectedContent { Guarded { PanicConnectScreen(this, caller, codeSet) } }
                }
            }
        }
    }
}
