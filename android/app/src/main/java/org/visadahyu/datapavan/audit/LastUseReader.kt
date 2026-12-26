package org.visadahyu.datapavan.audit

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.telecom.InCallService
import android.telecom.TelecomManager
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.record.RecordAnswer
import org.visadahyu.datapavan.record.RecordedOp
import org.visadahyu.datapavan.safety.Profile

/** Reads for one app's page what [LastUse] tells, once for each time the page shows it, and keeps nothing. */
internal class LastUseReader(private val context: Context) {
    private val packages = context.packageManager

    /** The section's sentences; null where this phone does not give the record at all, though the permission is held. */
    fun read(app: AppFacts, shares: List<String>): List<LastUse.Line>? {
        val about = about(app, shares)
        val record = AndroidRecord.of(context)
        val answers = LastUse.asks(about).associateWith { op: RecordedOp -> record.of(app.packageName, app.uid, op) }
        if (answers.values.any { it == RecordAnswer.Refused || it == RecordAnswer.Unknown }) return null
        return LastUse.lines(about, answers)
    }

    private fun about(app: AppFacts, shares: List<String>) = LastUse.About(
        sdk = Build.VERSION.SDK_INT, advanced = BuildConfig.ADVANCED, profile = Profile.on(context), now = System.currentTimeMillis(),
        calls = LastUse.callApp(
            came = app.isSystem,
            dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == app.packageName,
            inCallService = inCallService(app.packageName),
            inCallExperience = packages.checkPermission(IN_CALL_EXPERIENCE, app.packageName) == PackageManager.PERMISSION_GRANTED,
        ),
        system = app.uid % PER_USER == Process.SYSTEM_UID,
        assistant = app.packageName in setOf(named("assistant"), named("voice_interaction_service")),
        keyboard = named(Settings.Secure.DEFAULT_INPUT_METHOD) == app.packageName,
        shares = shares,
    )

    /** Whether [name] declares a service that Android's calls bind to, enabled or not. */
    @SuppressLint("QueryPermissionsNeeded")
    private fun inCallService(name: String): Boolean =
        packages.queryIntentServices(Intent(InCallService.SERVICE_INTERFACE).setPackage(name), PackageManager.MATCH_DISABLED_COMPONENTS).isNotEmpty()

    /** The package of a secure setting that names a component. */
    private fun named(setting: String): String? = try {
        Settings.Secure.getString(context.contentResolver, setting)?.substringBefore('/')?.takeIf { it.isNotBlank() }
    } catch (_: SecurityException) {
        null
    }

    private companion object {
        /** What lets a part of the phone show itself in calls with no `InCallService` of its own (AOSP's manifest). */
        const val IN_CALL_EXPERIENCE = "android.permission.CONTROL_INCALL_EXPERIENCE"

        /** `UserHandle.PER_USER_RANGE`. */
        const val PER_USER = 100_000
    }
}
