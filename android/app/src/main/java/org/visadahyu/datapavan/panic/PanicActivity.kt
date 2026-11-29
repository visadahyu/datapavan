package org.visadahyu.datapavan.panic

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import org.visadahyu.datapavan.audit.AuditProcess
import org.visadahyu.datapavan.safety.PanicDecision
import org.visadahyu.datapavan.safety.PanicKit
import org.visadahyu.datapavan.safety.PanicPin
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.Wipe

/**
 * The PanicKit responder (ADR 0040, decision 3; ADR 0047, decision 7; W9, part 1, decision 5), in both editions' main
 * process: exported with no permission, since any app may send a trigger, with no screen. It reads no extra and no
 * data: only the intent's action, the sender Android names (`getCallingActivity()`, which PanicKit's triggers set by
 * starting it for a result) and whether the intent was passed on with `FLAG_ACTIVITY_FORWARD_RESULT`, which no
 * trigger of the connected app's own carries ([PanicDecision]). It finishes at once and hands the work on: a wipe to
 * the processes' receivers, a lock to the network part's, a connection or a disconnection to the responder's own
 * screen, which is not exported and, in Advanced, behind its lock.
 */
class PanicActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuditProcess.ensure(this)
        val caller = callingActivity?.packageName
        val forwarded = intent.flags and Intent.FLAG_ACTIVITY_FORWARD_RESULT != 0
        val pin = PanicPin.read(this)
        val pinned = caller != null && pin != null && caller == pin.packageName && PanicKit.signedBy(packageManager, caller, pin.sha256)
        val advanced = Profile.advanced(this)
        val response = PanicDecision.decide(intent.action, caller, pinned, forwarded, pin, Profile.on(this), advanced)
        // Debug builds only, for scripts/verify-profile.sh: what the responder read and answered, the forwarded flag
        // among it (checked on a device that it survives). Release builds log nothing of it.
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.util.Log.i(LAB_TAG, "${intent.action?.substringAfterLast('.')} caller=${caller ?: "-"} pinned=$pinned forwarded=$forwarded answer=$response")
        }
        when (response) {
            PanicDecision.Response.WIPE -> {
                setResult(RESULT_OK)
                Wipe.start(this, Wipe.Kind.FULL)
            }
            PanicDecision.Response.LOCK -> {
                setResult(RESULT_OK)
                Profile.tell(this, Profile.NETWORK_RECEIVER, Profile.ACTION_LOCK)
            }
            PanicDecision.Response.CLOSE -> {
                setResult(RESULT_OK)
                ScreenProtection.finishTasks(this)
            }
            PanicDecision.Response.CONNECTED -> setResult(RESULT_OK)
            PanicDecision.Response.ASK_CONNECT, PanicDecision.Response.ASK_DISCONNECT -> {
                val mode = if (intent.action == PanicKit.ACTION_CONNECT) PanicKit.MODE_CONNECT else PanicKit.MODE_DISCONNECT
                // The answer the screen gives goes to the trigger app, which started this one for it.
                startActivity(
                    Intent().setClassName(this, if (advanced) PanicKit.ADVANCED_CONNECT else PanicKit.BASIC_CONNECT)
                        .putExtra(PanicKit.EXTRA_MODE, mode)
                        .addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT),
                )
            }
            PanicDecision.Response.REFUSED, PanicDecision.Response.NOTHING -> setResult(RESULT_CANCELED)
        }
        finish()
    }

    private companion object {
        const val LAB_TAG = "DatapavanPanic"
    }
}
