package org.visadahyu.datapavan.network

import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock

/**
 * Android 17's local-network rule, kept through the network part's VPN (W9, the threat model's fixes, M1; ADR 0034,
 * point 5; the audit's J4 and J5). Every app's flow to the local network leaves the phone from the engine's protected
 * sockets, under Advanced's own grant: so the engine asks here, per UID, whether the app holds `ACCESS_LOCAL_NETWORK`
 * itself, and refuses the flow otherwise.
 *
 * - **Where it holds** ([ruleOn]): from Android 17, and only where the permission resolves, since a flag gates its
 *   definition, its grant to older apps and its enforcement alike (`access_local_network_permission_enabled`).
 * - **Whose grant** ([decide]): Android checks the permission bit of the UID, which an app targeting below 37 that holds
 *   `INTERNET` gets as a split grant, and the user may revoke: so the grant is read as Android's
 *   `PackageManager.checkPermission` gives it for each package of the UID (Advanced sees every package,
 *   `QUERY_ALL_PACKAGES`), never inferred from the app's target. An SDK Runtime UID is always refused, as Android refuses
 *   it, and never mapped to its app. A UID with no package, or no answer, is refused.
 * - **How long** ([allowed]): no public API tells another app's grant changed, so an answer is kept [TTL_MS] at most,
 *   and all are forgotten when an app is installed, replaced or removed ([forget]).
 */
internal class LocalGrants(
    private val packages: PackageManager,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val sdk: Int = Build.VERSION.SDK_INT,
) {
    private val kept = HashMap<Int, Pair<Boolean, Long>>()

    /** Whether the rule holds on this phone: Android 17 or later, with the permission defined. */
    fun ruleOn(): Boolean = sdk >= ANDROID_17 && try {
        packages.getPermissionInfo(PERMISSION, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Whether the app [uid] holds the grant itself; null where it cannot be told, which the engine refuses. */
    fun allowed(uid: Int): Boolean? {
        val now = clock()
        synchronized(kept) {
            kept[uid]?.let { (answer, at) -> if (now - at < TTL_MS) return answer }
        }
        // Public from Android 15; the rule holds only from 17.
        val sandbox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && Process.isSdkSandboxUid(uid)
        val answer = decide(packages.getPackagesForUid(uid)?.toList(), sandbox) {
            packages.checkPermission(PERMISSION, it) == PackageManager.PERMISSION_GRANTED
        } ?: return null
        synchronized(kept) { kept[uid] = answer to now }
        return answer
    }

    /** An app was installed, replaced or removed: every answer kept goes. */
    fun forget() = synchronized(kept) { kept.clear() }

    companion object {
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        const val TTL_MS = 5_000L
        private const val ANDROID_17 = 37

        /**
         * The rule of [allowed] as a pure function: refused for an SDK Runtime UID ([sandbox]); unknown for a UID with no
         * package; allowed where any of its [uidPackages] holds the grant ([granted]).
         */
        fun decide(uidPackages: List<String>?, sandbox: Boolean, granted: (String) -> Boolean): Boolean? = when {
            sandbox -> false
            uidPackages.isNullOrEmpty() -> null
            else -> uidPackages.any(granted)
        }
    }
}
