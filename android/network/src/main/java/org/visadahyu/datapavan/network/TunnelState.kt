package org.visadahyu.datapavan.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.safety.Stores

/**
 * What the network part knows of Android's VPN settings for it (W9, part 2): always-on and "Block connections without
 * VPN" as the running tunnel reads them (`VpnService.isAlwaysOn`, `isLockdownEnabled`, Android 10 and later, which
 * Android answers only to the VPN's own app while its tunnel is established, read in AOSP's `VpnManagerService`), the
 * boot it last ran in, for "Off until you turn it on" after a restart without always-on (ADR 0034), and whether the
 * tiles are in Quick Settings. The `network_state` preferences hold no app and no destination.
 */
internal object TunnelState {
    private val alwaysOnFlow = MutableStateFlow<Boolean?>(null)
    private val lockdownFlow = MutableStateFlow<Boolean?>(null)

    /** Always-on as the running tunnel last read it; null while never read in this process. */
    val alwaysOn: StateFlow<Boolean?> get() = alwaysOnFlow.asStateFlow()
    val lockdown: StateFlow<Boolean?> get() = lockdownFlow.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences(Stores.NETWORK_STATE.name, Context.MODE_PRIVATE)

    /** The phone's boot count (`Settings.Global.BOOT_COUNT`, a public setting), or -1 where it gives none. */
    fun boot(context: Context): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** The running tunnel's reading, kept with the boot it runs in. */
    fun ran(context: Context, alwaysOn: Boolean, lockdown: Boolean) {
        alwaysOnFlow.value = alwaysOn
        lockdownFlow.value = lockdown
        prefs(context).edit {
            putBoolean(ALWAYS_ON, alwaysOn)
            putBoolean(LOCKDOWN, lockdown)
            putInt(BOOT, boot(context))
        }
    }

    /**
     * The tunnel stopped by the user or another VPN taking the slot, not by a restart: the next boot shows plain "Off".
     * The readings stay, for the checklist's "when it last ran".
     */
    fun stopped(context: Context) {
        val prefs = prefs(context)
        if (prefs.contains(BOOT)) prefs.edit { remove(BOOT) }
    }

    /** What was last read of always-on and lockdown, by the running tunnel or, before, the one that ran last. */
    fun known(context: Context): Pair<Boolean?, Boolean?> {
        val live = alwaysOnFlow.value
        if (live != null) return live to lockdownFlow.value
        val prefs = prefs(context)
        if (!prefs.contains(ALWAYS_ON)) return null to null
        return prefs.getBoolean(ALWAYS_ON, false) to prefs.getBoolean(LOCKDOWN, false)
    }

    /**
     * Whether the tunnel is off because the phone restarted since it last ran without always-on: Android starts an
     * always-on VPN at each boot's first unlock, and no other (AOSP `VpnManagerService.onUserUnlocked`), so it stays off
     * until the user turns it on.
     */
    fun offSinceRestart(context: Context, running: Boolean): Boolean {
        if (running) return false
        val prefs = prefs(context)
        if (!prefs.contains(BOOT)) return false
        return offSinceRestart(prefs.getInt(BOOT, -1), boot(context), prefs.getBoolean(ALWAYS_ON, false))
    }

    /** The rule of [offSinceRestart], for the JVM tests: another boot than the one it ran in, and always-on was off. */
    fun offSinceRestart(ranIn: Int, now: Int, alwaysOn: Boolean): Boolean = ranIn >= 0 && now >= 0 && ranIn != now && !alwaysOn

    /** A tile was added to Quick Settings or removed (`TileService.onTileAdded`, `onTileRemoved`). */
    fun tile(context: Context, name: String, added: Boolean) = prefs(context).edit { putBoolean(TILE + name, added) }

    fun tileAdded(context: Context, name: String): Boolean = prefs(context).getBoolean(TILE + name, false)

    /**
     * Whether a VPN that is not the network part's own is up now (the audit's critical 1): the active network's
     * transports, and every network this app sees. Starting the network part would take that VPN's slot, and its apps
     * would then go out directly; so the screens say so and start only on a second, explicit tap.
     */
    fun otherVpnUp(context: Context): Boolean {
        if (NetworkVpnService.running.value) return false
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        fun vpn(network: android.net.Network?) = network != null &&
            connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        @Suppress("DEPRECATION")
        return vpn(connectivity.activeNetwork) || connectivity.allNetworks.any(::vpn)
    }

    /** Debug builds and the tests: the readings forgotten in this process, as at its start. */
    fun forget() {
        alwaysOnFlow.value = null
        lockdownFlow.value = null
    }

    private const val ALWAYS_ON = "always_on"
    private const val LOCKDOWN = "lockdown"
    private const val BOOT = "boot"
    private const val TILE = "tile_"
}
