package org.visadahyu.datapavan.audit

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * The main file of an installed app, hashed as Android has it now (ADR 0062, decision 5). The project publishes one APK for
 * each edition, so a genuine copy has no other part. Android lets a further part, a split, be added to an installed app
 * under the same signing key, whose code then runs in the app while its main file stays as it was: the parts are read
 * with the hash, before and after, so that one added meanwhile is seen. Who signed it is read in the same breath: the audit's
 * own reading is of when the app was opened, and the other edition may have come, gone or been replaced since.
 */
internal object InstalledFile {
    data class Read(val sha256: String, val hasParts: Boolean, val version: String?, val signing: AppSigning? = null)

    /** What must not change while the file is hashed. */
    data class Facts(val path: String, val parts: List<String>, val updated: Long, val version: String?, val signing: AppSigning? = null)

    /** Null where Android does not let the file be read, or the app changed at each of three attempts. */
    fun read(context: Context, packageName: String): Read? = read({ facts(context, packageName) }, ::sha256)

    fun read(facts: () -> Facts?, hash: (String) -> String?): Read? {
        repeat(ATTEMPTS) {
            val before = facts() ?: return null
            val sha256 = hash(before.path)
            // A file that is gone because the app was just updated: looked at again.
            if (sha256 != null && facts() == before) return Read(sha256, before.parts.isNotEmpty(), before.version, before.signing)
        }
        return null
    }

    private fun facts(context: Context, packageName: String): Facts? {
        val info = packageInfo(context, packageName) ?: return null
        val app = info.applicationInfo ?: return null
        val parts = app.splitSourceDirs.orEmpty().toList() + app.splitPublicSourceDirs.orEmpty()
        return Facts(app.sourceDir ?: return null, parts.distinct(), info.lastUpdateTime, info.versionName, appSigning(info))
    }

    fun packageInfo(context: Context, packageName: String): PackageInfo? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            context.packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun sha256(path: String): String? = try {
        File(path).inputStream().use(::sha256)
    } catch (_: IOException) {
        null
    }

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(1 shl 16)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            digest.update(chunk, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private const val ATTEMPTS = 3
}
