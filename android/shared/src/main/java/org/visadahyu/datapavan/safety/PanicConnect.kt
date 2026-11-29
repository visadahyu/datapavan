package org.visadahyu.datapavan.safety

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * The responder's side of a connection (W9, part 1, decision 5), as the library's `PanicResponder.setTriggerPackageName`
 * does it, but pinned by the signer as well as the package: the user connects a trigger app, by the confirmation the
 * trigger app asked for or from Datapavan's own settings; the pin is written; and the trigger app is sent a CONNECT of
 * its own, started for a result, so that it records Datapavan as connected (`PanicTrigger.checkForConnectIntent`).
 * Disconnecting from the settings sends it a DISCONNECT the same way.
 */
object PanicConnect {
    /** Connects [packageName], signed now as it is; false when it is not installed or its signer cannot be read. */
    fun connect(activity: Activity, packageName: String): Boolean {
        val sha = PanicKit.signer(activity.packageManager, packageName) ?: return false
        PanicPin.write(activity, PanicPin(packageName, sha))
        tell(activity, PanicKit.ACTION_CONNECT, packageName)
        return true
    }

    /** Disconnects the pinned app; [notify] sends it a DISCONNECT, where the user disconnected from the settings. */
    fun disconnect(activity: Activity, notify: Boolean) {
        val pin = PanicPin.read(activity) ?: return
        PanicPin.write(activity, null)
        if (notify) tell(activity, PanicKit.ACTION_DISCONNECT, pin.packageName)
    }

    /** The answer to the connected app's signal while the profile is off. */
    fun answer(context: Context, answer: PanicAnswer) {
        PanicPin.file(context).update { bytes -> PanicPin.decode(bytes)?.copy(answer = answer)?.encode() ?: bytes }
    }

    /** The view of the settings, read off the main thread. */
    fun view(context: Context): PanicView {
        val manager = context.packageManager
        val pin = PanicPin.read(context)
        return PanicView(
            pin = pin,
            pinnedName = pin?.let { label(manager, it.packageName) },
            triggerApps = PanicKit.triggerApps(manager).filter { it != context.packageName }.map { it to (label(manager, it) ?: it) },
            profileOn = Profile.on(context),
            advanced = Profile.advanced(context),
        )
    }

    /** The app's label as its package states it, or null. */
    fun label(manager: PackageManager, packageName: String): String? = try {
        @Suppress("DEPRECATION")
        manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The first eight bytes of a SHA-256 fingerprint, in pairs: enough to tell two signers apart by eye. */
    fun fingerprintStart(sha256: String): String = sha256.take(16).chunked(2).joinToString(":").uppercase(java.util.Locale.ROOT)

    // Every app: both editions hold QUERY_ALL_PACKAGES, the audit's (ADR 0014).
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    private fun tell(activity: Activity, action: String, packageName: String) {
        val intent = Intent(action).setPackage(packageName)
        @Suppress("DEPRECATION")
        if (activity.packageManager.queryIntentActivities(intent, 0).isEmpty()) return
        try {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, 0)
        } catch (e: ActivityNotFoundException) {
            // Uninstalled meanwhile.
        } catch (e: SecurityException) {
            // Its activity is not open to Datapavan.
        }
    }
}
