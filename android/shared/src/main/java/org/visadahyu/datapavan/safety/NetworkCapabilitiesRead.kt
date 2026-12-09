package org.visadahyu.datapavan.safety

import android.Manifest
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.annotation.RequiresPermission

/**
 * [ConnectivityManager.getNetworkCapabilities], or null where Android refuses it with a [SecurityException].
 *
 * On Android 11 a process can be left with a ConnectivityManager that names the package "android": when Android's
 * proxy broadcast reaches the process before its Application exists, the one cached instance is made from the system
 * context, and from then on every getNetworkCapabilities call of that process fails with "Package android does not
 * belong to <uid>" until the process restarts. Android 10 does not check the package, and from Android 12 the
 * manager is made for each context. Seen on 2026-12-09 on an Android 11 emulator: Advanced's audit crashed on
 * opening, 58 ms after the process started, while a VPN went down and the proxy broadcast went out.
 *
 * Null is what the platform already answers for a network it no longer knows, so every caller reads it as "not
 * known": no VPN seen. Only the screens' and the audit's informational reads use it. The network part's service does
 * not: a process left so cannot follow the network beneath its tunnel, so the service fails at once there, and
 * Android starts it again in a fresh process, rather than running blind.
 */
// The permission is the editions' (both manifests hold it); this library's manifest declares none, so its callers check it.
@RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
fun ConnectivityManager.capabilitiesOrNull(network: Network?): NetworkCapabilities? =
    if (network == null) null else refusedAsNull { getNetworkCapabilities(network) }

/** [read]'s answer, or null when it throws a [SecurityException]; any other exception goes on. */
internal inline fun <T> refusedAsNull(read: () -> T?): T? = try {
    read()
} catch (_: SecurityException) {
    null
}
