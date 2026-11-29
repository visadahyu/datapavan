package org.visadahyu.datapavan.safety

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The responder's own screen for a connection or a disconnection that the trigger app [caller] asked for (W9, part 1,
 * decision 5), as both editions' activities compose it: Basic's as it is, Advanced's behind its lock. The trigger app
 * started the responder for a result, which was forwarded here, so [Activity.setResult] answers it. The user's tap
 * connects, pinning the app by its package and signer; nothing connects by itself. The activity finishes at once, with
 * no screen, where the caller cannot be told ([callerOf]).
 */
@Composable
fun PanicConnectScreen(activity: Activity, caller: String, codeSet: Boolean) {
    val disconnecting = activity.intent.getStringExtra(PanicKit.EXTRA_MODE) == PanicKit.MODE_DISCONNECT
    val manager = activity.packageManager
    val name = remember(caller) { PanicConnect.label(manager, caller) ?: caller }
    val sha = remember(caller) { PanicKit.signer(manager, caller) }
    fun answer(ok: Boolean) {
        activity.setResult(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED)
        activity.finish()
    }
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().padding(24.dp)) {
            if (disconnecting) {
                // Only the connected app's own request reaches here (PanicDecision); the user still confirms.
                PanicDisconnectDialog(
                    name, Profile.advanced(activity),
                    onYes = {
                        if (PanicPin.read(activity)?.packageName == caller) PanicConnect.disconnect(activity, notify = false)
                        answer(true)
                    },
                    onNo = { answer(false) },
                )
            } else {
                PanicConnectContent(
                    name = name,
                    packageName = caller,
                    fingerprint = sha?.let(PanicConnect::fingerprintStart) ?: "?",
                    profileOn = Profile.on(activity),
                    advanced = Profile.advanced(activity),
                    codeSet = codeSet,
                    onYes = {
                        // Refused here too if another app was connected meanwhile: a connection is never replaced.
                        val other = PanicPin.read(activity)?.takeIf { it.packageName != caller }
                        answer(other == null && sha != null && PanicConnect.connect(activity, caller))
                    },
                    onNo = { answer(false) },
                )
            }
        }
    }
}

/**
 * The trigger app that asked, as Android names it, or null where it cannot be told: then the activity answers no and
 * finishes. Its intent must carry the flag [PanicActivity][PanicKit] forwarded it with, from this app's own responder.
 */
fun callerOf(activity: Activity): String? = activity.callingActivity?.packageName?.takeIf { it != activity.packageName }
