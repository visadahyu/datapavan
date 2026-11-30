package org.visadahyu.datapavan.network

import android.content.Context
import androidx.core.content.edit
import java.io.PrintWriter
import java.security.KeyStore
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.dns.DnsSettings
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.proxy.ThroughProxy
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.safety.PanicPin
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * Debug builds only (scripts/verify-profile.sh): the network part's side of ADR 0047's profile, its wipes and the lock,
 * through the service's dump. Release builds carry a no-op (src/release).
 *
 * - `profile-seed PACKAGE` puts something in every store of the network part, with this project's own fixture's
 *   package name as the app chosen, so that turning the profile on and the wipes can be seen to take each: the chain
 *   on with a tool, its host and port and its password (key `network-chain`), the log's retention 7 with its database
 *   and key pair, a configuration (keys A and B), the apps' proxies chosen, the apps left out, blocking, a network's
 *   proxy choice, a resolver setting and "Now"'s own preferences. Nothing of it names a real app or server.
 * - `profile-state` prints the switch, the lock's state, the frozen copy, the log's retention as stored and as it
 *   holds, where the chain's tool is kept, the PanicKit pin's package, the wipe's markers and the Keystore's aliases.
 */
internal object ProfileLab {
    fun dump(context: Context, args: List<String>, writer: PrintWriter) {
        val seed = args.indexOf("profile-seed").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        if (seed != null) {
            if (!LoggedApps.debugAllowed(seed)) {
                writer.println("profile-seed refused $seed")
                return
            }
            seed(context, seed)
            writer.println("profile-seeded $seed")
        }
        if ("profile-state" in args) state(context, writer)
    }

    private fun seed(context: Context, app: String) {
        context.getSharedPreferences(Stores.CHAIN.name, Context.MODE_PRIVATE).edit(commit = true) {
            putBoolean("on", true)
            putBoolean("all_apps", false)
            putStringSet("apps", setOf(app))
            putString("tool", "org.visadahyu.datapavan.testtool")
            putString("host", "127.0.0.1")
            putInt("port", 10_808)
            putBoolean("udp", true)
        }
        ChainSettings.of(context).password()
        val log = ConnectionLog.of(context)
        log.retentionDays = 7
        val logPrefs = context.getSharedPreferences(Stores.LOG_PREFS.name, Context.MODE_PRIVATE)
        org.visadahyu.datapavan.network.log.KeystoreWrap(logPrefs, Stores.LOG_KEY.name).wrap(ByteArray(32))
        log.onConnection("SELECT 1")
        log.settle()
        TunnelStore.of(context).add("lab", "[Interface]\nPrivateKey = lab\n".toByteArray(), apps = setOf(app))
        val first = try {
            context.packageManager.getPackageInfo(app, 0).firstInstallTime
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            1L
        }
        LoggedApps.of(context).choose(listOf(LoggedApps.Entry(app, first)))
        LeftOut.of(context).apps = setOf("$app.left")
        BlockingSettings.of(context).on = true
        ThroughProxy.of(context).set(ThroughProxy.key(1, "proxy.home.arpa", 3128), true)
        DnsSettings.of(context).strict = true
        context.getSharedPreferences(Stores.NOW_SCREEN.name, Context.MODE_PRIVATE).edit(commit = true) { putBoolean("asked_local_network", true) }
    }

    private fun state(context: Context, writer: PrintWriter) {
        val lock = AppLock.of(context)
        val log = ConnectionLog.of(context)
        val chain = ChainSettings.of(context)
        writer.println("profile-value ${Profile.value(context).name.lowercase()} on ${Profile.on(context)}")
        writer.println("profile-lock code ${lock.hasCode} open ${lock.open} gate ${AppLock.gate.value.name.lowercase()} wait ${lock.waitLeft()}")
        writer.println("profile-frozen ${Frozen.on}")
        writer.println("profile-log stored ${log.storedRetentionDays} holds ${log.retentionDays}")
        // Turned off while it was found under the profile, the tool stays in memory until it is found again (review N4).
        val onDisk = context.getSharedPreferences(Stores.CHAIN.name, Context.MODE_PRIVATE).contains("tool")
        val where = when {
            Frozen.on -> "frozen"
            chain.lastTool == null -> "none"
            Profile.on(context) || !onDisk -> "memory"
            else -> "disk"
        }
        writer.println("profile-tool $where chain ${chain.on}")
        writer.println("profile-panic ${PanicPin.read(context)?.packageName ?: "-"}")
        val markers = listOf(Stores.WIPE_SWEEP, Stores.WIPE_AUDIT, Stores.WIPE_NETWORK).filter { java.io.File(context.noBackupFilesDir, it.name).exists() }
        writer.println("profile-markers ${markers.joinToString(" ") { it.name }.ifEmpty { "-" }}")
        val aliases = try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.aliases().toList().sorted()
        } catch (e: java.security.GeneralSecurityException) {
            emptyList()
        }
        writer.println("profile-keys ${aliases.joinToString(" ").ifEmpty { "-" }}")
    }
}
