package org.visadahyu.datapavan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.visadahyu.datapavan.audit.AuditProcess
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.Wipe

/**
 * The audit's side of ADR 0047's switch and wipes (W9, part 1, decisions 1 to 4), in the main process of both
 * editions: not exported, so that only this app's own explicit intents reach it ([Profile.tell]), which start the
 * process where it does not run. The work runs off the main thread, the broadcast held open meanwhile.
 */
class ProfileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val pending = goAsync()
        Thread {
            try {
                val app = context.applicationContext
                AuditProcess.ensure(app)
                when (action) {
                    Profile.ACTION_APPLY -> AuditProcess.apply(app)
                    Wipe.ACTION -> {
                        ScreenProtection.finishTasks(app)
                        AuditProcess.wipeIfPending(app)
                    }
                }
            } finally {
                pending.finish()
            }
        }.apply { name = "audit-profile" }.start()
    }
}
