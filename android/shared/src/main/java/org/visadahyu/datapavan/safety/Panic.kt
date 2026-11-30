package org.visadahyu.datapavan.safety

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.File
import org.visadahyu.datapavan.audit.appSigning

/**
 * PanicKit's protocol, as Guardian Project's library implements it (`info.guardianproject.panic`, read at aa55a38,
 * 2019-07-05; ADR 0047, "How it is built"), built here rather than taken as a dependency: three actions, each an
 * activity started for a result so that the receiver can read the sender with `getCallingActivity()`. A trigger app
 * (Ripple) declares a CONNECT activity and no TRIGGER one; a responder declares TRIGGER, CONNECT and DISCONNECT.
 */
object PanicKit {
    const val ACTION_TRIGGER = "info.guardianproject.panic.action.TRIGGER"
    const val ACTION_CONNECT = "info.guardianproject.panic.action.CONNECT"
    const val ACTION_DISCONNECT = "info.guardianproject.panic.action.DISCONNECT"

    /** The responder's own screen for a connection or a disconnection, in Basic; Advanced's is behind its lock. */
    const val BASIC_CONNECT = "org.visadahyu.datapavan.panic.PanicConnectActivity"
    const val ADVANCED_CONNECT = "org.visadahyu.datapavan.network.PanicConnectActivity"

    /** What the responder's own screen is asked: to connect the calling app, or to disconnect it. */
    const val EXTRA_MODE = "org.visadahyu.datapavan.panic.MODE"
    const val MODE_CONNECT = "connect"
    const val MODE_DISCONNECT = "disconnect"

    /**
     * The trigger apps installed, as the library's `PanicResponder.resolveTriggerApps` finds them: apps with a CONNECT
     * activity and no TRIGGER activity, by package. Both editions hold QUERY_ALL_PACKAGES (the audit's), so every app
     * is visible.
     */
    // Every app: both editions hold QUERY_ALL_PACKAGES, the audit's (ADR 0014).
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    fun triggerApps(manager: PackageManager): List<String> {
        @Suppress("DEPRECATION")
        val connects = manager.queryIntentActivities(Intent(ACTION_CONNECT), 0).map { it.activityInfo.packageName }
        @Suppress("DEPRECATION")
        val triggers = manager.queryIntentActivities(Intent(ACTION_TRIGGER), 0).map { it.activityInfo.packageName }.toSet()
        return connects.filter { it !in triggers }.distinct().sorted()
    }

    /** The SHA-256 of the certificate that signs [packageName] now, as apksigner prints it, or null. */
    fun signer(manager: PackageManager, packageName: String): String? = try {
        appSigning(manager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES))
            ?.let { signing -> signing.history.lastOrNull() ?: signing.current.firstOrNull() }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Whether [packageName] is signed now by the certificate whose SHA-256 is [sha256], or by one it rotated from:
     * `hasSigningCertificate` reads the package's lineage.
     */
    fun signedBy(manager: PackageManager, packageName: String, sha256: String): Boolean = try {
        manager.hasSigningCertificate(packageName, hex(sha256), PackageManager.CERT_INPUT_SHA256)
    } catch (e: IllegalArgumentException) {
        false
    }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** The answer to a trigger from the connected app while the profile is off (ADR 0040, decision 3): the user's. */
enum class PanicAnswer(internal val word: String) {
    /** Advanced: lock. Basic: close the app. The default, which destroys nothing. */
    DEFAULT("default"),

    /** Delete everything (the full wipe). */
    WIPE("wipe"),
}

/** The connected trigger app, pinned by its package and its signer's SHA-256 when the user connected it. */
data class PanicPin(val packageName: String, val sha256: String, val answer: PanicAnswer = PanicAnswer.DEFAULT) {
    fun encode(): ByteArray = "package $packageName\nsha256 $sha256\nanswer ${answer.word}\n".toByteArray(Charsets.UTF_8)

    companion object {
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** The pin as written, or null for none or a file that does not read as one. */
        fun decode(bytes: ByteArray?): PanicPin? {
            val fields = bytes?.toString(Charsets.UTF_8)?.lines().orEmpty()
                .mapNotNull { line -> line.split(' ', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1].trim() } }.toMap()
            val name = fields["package"]?.takeIf { PACKAGE.matches(it) } ?: return null
            val sha = fields["sha256"]?.takeIf { SHA256.matches(it) } ?: return null
            val answer = PanicAnswer.entries.firstOrNull { it.word == fields["answer"] } ?: PanicAnswer.DEFAULT
            return PanicPin(name, sha, answer)
        }

        /** The pin's file, written as the profile's is ([LockedFile]). */
        fun file(context: Context) = LockedFile(
            File(context.noBackupFilesDir, Stores.PANIC.name),
            File(context.noBackupFilesDir, Stores.PANIC_LOCK.name),
            Profile.atomicIo,
        )

        fun read(context: Context): PanicPin? = decode(file(context).read())

        fun write(context: Context, pin: PanicPin?) = if (pin == null) file(context).delete() else file(context).write(pin.encode())
    }
}

/**
 * What the responder does with one intent (W9, part 1, decision 5, and its audit's major 3), as a pure function the JVM
 * tests hold. Nothing of the intent is read but its action, its sender as Android names it, and whether it carries
 * `FLAG_ACTIVITY_FORWARD_RESULT`: PanicKit's `sendTrigger` starts every enabled responder for a result, so another app
 * with a TRIGGER activity could pass Ripple's launch on to Datapavan with that flag, and Datapavan would then read
 * Ripple as its sender. A forwarded intent is never the connected app's.
 */
object PanicDecision {
    enum class Response {
        /** ADR 0047's full wipe. */
        WIPE,

        /** Advanced: lock, and clear nothing (decision 7 as amended on 2026-11-24). */
        LOCK,

        /** Basic: close the app's screens. */
        CLOSE,

        /** Nothing at all. */
        NOTHING,

        /** Ask the user, on the responder's own screen, whether to connect the sender. */
        ASK_CONNECT,

        /** The sender is connected already: say yes, change nothing. */
        CONNECTED,

        /** Refused: another app is connected, or the sender cannot be told. */
        REFUSED,

        /** Ask the user, behind Advanced's lock, whether to disconnect the connected app. */
        ASK_DISCONNECT,
    }

    /**
     * Whether [caller] is the app [pin] connected: its package, and signed now by the pinned certificate or one it
     * rotated from, by [signedBy] (`PanicKit.signedBy` on the phone); the certificate is asked only of the pinned
     * package (W9, part 1, review C9).
     */
    fun pinned(caller: String?, pin: PanicPin?, signedBy: (packageName: String, sha256: String) -> Boolean): Boolean =
        caller != null && pin != null && caller == pin.packageName && signedBy(caller, pin.sha256)

    /**
     * [caller] is the package `getCallingActivity()` names, or null; [callerPinned] whether it is the pinned package and
     * signed by the pinned certificate (or one it rotated from, [pinned]); [forwarded] whether the intent carries
     * `FLAG_ACTIVITY_FORWARD_RESULT`.
     */
    fun decide(
        action: String?,
        caller: String?,
        callerPinned: Boolean,
        forwarded: Boolean,
        pin: PanicPin?,
        profileOn: Boolean,
        advanced: Boolean,
    ): Response {
        val connected = !forwarded && caller != null && pin != null && caller == pin.packageName && callerPinned
        return when (action) {
            PanicKit.ACTION_TRIGGER -> when {
                connected && (profileOn || pin?.answer == PanicAnswer.WIPE) -> Response.WIPE
                connected -> if (advanced) Response.LOCK else Response.CLOSE
                // Any other caller, or none: Advanced locks, which destroys nothing; Basic has no lock, and closing its
                // screens would let any app close it (ADR 0047, decision 3).
                else -> if (advanced) Response.LOCK else Response.NOTHING
            }
            PanicKit.ACTION_CONNECT -> when {
                forwarded || caller == null -> Response.REFUSED
                connected -> Response.CONNECTED
                // A connection is never replaced from outside: the user disconnects first, in Settings.
                pin != null -> Response.REFUSED
                else -> Response.ASK_CONNECT
            }
            PanicKit.ACTION_DISCONNECT -> if (connected) Response.ASK_DISCONNECT else Response.NOTHING
            else -> Response.NOTHING
        }
    }
}
