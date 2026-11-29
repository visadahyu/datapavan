package org.visadahyu.datapavan.panic

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.visadahyu.datapavan.audit.AuditProcess
import org.visadahyu.datapavan.safety.PanicConnectScreen
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.callerOf
import org.visadahyu.datapavan.ui.AppPreferences
import org.visadahyu.datapavan.ui.DatapavanTheme

/**
 * Basic's screen for a PanicKit connection or disconnection that a trigger app asked for (W9, part 1, decision 5): not
 * exported, started only by this app's responder ([PanicActivity]), which forwards the trigger app's request for a
 * result here. Advanced has its own, in the network part, behind its lock.
 */
class PanicConnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuditProcess.ensure(this)
        ScreenProtection.attach(this, screenshotsForTests = false)
        // Advanced's connection goes through its network part's own screen, behind its lock, never this one.
        val caller = callerOf(this)?.takeIf { !Profile.advanced(this) }
        if (caller == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val theme = AppPreferences(this).theme
        setContent {
            DatapavanTheme(theme) {
                ProtectedContent { PanicConnectScreen(this, caller, codeSet = false) }
            }
        }
    }
}
