package org.visadahyu.datapavan.audit

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.visadahyu.datapavan.safety.Profile

/**
 * When Datapavan Advanced's network part last asked Android for its counts, which it does in a process of its own (BH4). Each question
 * of any app restarts the 15 seconds after which Android counts anew (ADR 0025), so the guided check waits from that one too: with
 * a VPN on, nothing else would tell that a count was old ([Freshness.NOT_CHECKED_VPN]).
 */
internal object NetworkPartCounts {
    /** In `elapsedRealtime`; null in Datapavan Basic, where the network part's process does not run, or where it never asked. */
    // The app's own receiver, which an app always sees.
    @SuppressLint("QueryPermissionsNeeded")
    suspend fun lastAsked(context: Context): Long? {
        val running = context.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty()
            .any { it.processName == context.packageName + ":network" }
        val ask = Intent(Profile.ACTION_COUNTED).setClassName(context, Profile.NETWORK_RECEIVER).setPackage(context.packageName)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND) // The user waits for the check: not behind the phone's other broadcasts.
        if (!running || context.packageManager.queryBroadcastReceivers(ask, 0).isEmpty()) return null
        return withTimeoutOrNull(ANSWER_MS) {
            suspendCancellableCoroutine { waiting ->
                val answer = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (waiting.isActive) waiting.resume(resultData?.toLongOrNull())
                    }
                }
                context.sendOrderedBroadcast(ask, null, answer, null, Activity.RESULT_OK, null, null)
            }
        }
    }

    private const val ANSWER_MS = 1_000L
}
