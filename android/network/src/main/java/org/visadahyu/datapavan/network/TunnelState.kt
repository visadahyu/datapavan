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
import org.visadahyu.datapavan.safety.capabilitiesOrNull

/**
 * What the network part knows of Android's VPN settings for it (W9, part 2): always-on and "Block connections without
 * VPN" as the running tunnel reads them (`VpnService.isAlwaysOn`, `isLockdownEnabled`, Android 10 and later, which
 * Android answers only to the VPN's own app while its tunnel is established, read in AOSP's `VpnManagerService`), at
 * its start and again at each decision that needs them ([read]), the boot it last ran in, for "Off until you turn it on"
 * after a restart without always-on (ADR 0034), whether the tiles are in Quick Settings, the narrowest first hop's MTU of
 * the tunnel's latest two runs ([narrowestMtu]), and for its return by itself ([Return]) how many came in a row
 * ([returns]) and whether the user had seen it off ([seenOff]). They hold no app and no destination, and since W9's threat
 * model's fixes (m2; its audit's J10) they are the seventh section of the settings sealed under key A ([SealedSettings],
 * [Stores.NETWORK_STATE]): that another VPN or the user took Advanced's slot, always-on, lockdown and the tiles are not in
 * a plain file. While those settings cannot be opened, the slot reads as taken ([slotTaken]), so that the tile opens the
 * screen rather than take a slot another VPN may hold.
 */
internal object TunnelState {
    private val alwaysOnFlow = MutableStateFlow<Boolean?>(null)
    private val lockdownFlow = MutableStateFlow<Boolean?>(null)

    /** Always-on as the running tunnel last read it; null while never read in this process. */
    val alwaysOn: StateFlow<Boolean?> get() = alwaysOnFlow.asStateFlow()
    val lockdown: StateFlow<Boolean?> get() = lockdownFlow.asStateFlow()

    private fun prefs(context: Context) = SealedSettings.of(context).section(Stores.NETWORK_STATE)

    /**
     * Whether the tunnel that runs came through a wipe, or back after one by itself: nothing of its run is written then, since a
     * file made after the wipe would say so (ADR 0047, decision 7, amended on 2026-12-22). [heldReturn] is the service's word for
     * a return that holds every app.
     */
    private val leavesNoTrace: Boolean get() = Frozen.on || heldReturn

    @Volatile
    var heldReturn = false

    /**
     * Makes [change] of the section once the sealed settings are open ([SealedSettings.afterOpen], the review's E5): a
     * write asked before they opened, as a tile's in a process its binding just started, on the main thread, is made on
     * the store's writer's thread after it opened them, in order with the others, not lost.
     */
    private fun write(context: Context, change: (android.content.SharedPreferences) -> Unit) {
        val sealed = SealedSettings.of(context)
        sealed.afterOpen { change(sealed.section(Stores.NETWORK_STATE)) }
    }

    /** The phone's boot count (`Settings.Global.BOOT_COUNT`, a public setting), or -1 where it gives none. */
    fun boot(context: Context): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /**
     * The running tunnel's reading, kept with the boot it runs in. The tunnel holds Android's VPN slot now, so whatever
     * took it from an earlier run has lost it ([slotTaken] cleared).
     */
    fun ran(context: Context, alwaysOn: Boolean, lockdown: Boolean) {
        alwaysOnFlow.value = alwaysOn
        lockdownFlow.value = lockdown
        if (leavesNoTrace) return
        val boot = boot(context)
        write(context) { prefs ->
            prefs.edit {
                putBoolean(ALWAYS_ON, alwaysOn)
                putBoolean(LOCKDOWN, lockdown)
                putInt(BOOT, boot)
                remove(SLOT_TAKEN)
                remove(SEEN_OFF)
            }
        }
    }

    /**
     * The tunnel stopped by the user ([byUser]: the screen's stop or the tile's) or by Android ([revoked]), not by a
     * restart: the next boot shows plain "Off". The readings stay, for the checklist's "when it last ran". The user's own
     * stop frees the slot: nothing took it from the network part.
     */
    fun stopped(context: Context, byUser: Boolean = false) = write(context) { prefs ->
        if (prefs.contains(BOOT) || (byUser && prefs.contains(SLOT_TAKEN))) {
            prefs.edit {
                remove(BOOT)
                remove(SEEN_OFF)
                if (byUser) remove(SLOT_TAKEN)
            }
        }
    }

    /**
     * Android took the VPN slot from the running tunnel (`VpnService.onRevoke`): another app prepared its own VPN, or the
     * user ended the network part's in Android's settings, which the app cannot tell apart. A tool that was prepared but
     * has not yet set up its VPN (one that is still connecting, a VPN built into Android) has no VPN network that
     * [otherVpnUp] could see, and a `VpnService.prepare` by an app that holds consent would take its slot at once; so
     * until the user's own start or stop, the tile does not start the network part but opens its screen, which says so
     * and starts only on a second tap (W9 part 2's review T2).
     */
    fun revoked(context: Context) = write(context) { prefs ->
        prefs.edit {
            remove(BOOT)
            remove(SEEN_OFF)
            putBoolean(SLOT_TAKEN, true)
        }
    }

    /**
     * The user opened the network screen, which says that the tunnel is off, and it ran in this boot with nothing told of its
     * end: a "Force stop" in Android's settings ends it so, and an update weeks later must not start it ([meantToRun]). Kept
     * until it runs again, as Android's time of Advanced's last install, so that a screen opened just after an update, before
     * the update's own return, is told from one opened before it.
     */
    fun seenOff(context: Context) {
        if (NetworkVpnService.running.value) return
        val installed = installed(context)
        write(context) { prefs -> if (prefs.contains(BOOT) && !prefs.contains(SEEN_OFF)) prefs.edit { putLong(SEEN_OFF, installed) } }
    }

    /** When Android last installed or updated Advanced. */
    private fun installed(context: Context): Long = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

    /**
     * Whether the tunnel was meant to run when [after] ended it (ADR 0034, amended on 2026-12-22): no other VPN took its place
     * ([revoked]), and:
     * - **after a death,** nothing more: Android makes [Return.Keeper] again only for a tunnel that nobody ended, which a process
     *   that died as its tunnel came up had no time to write down;
     * - **long after,** where only [Carried]'s job tells it, the user has not seen it off since ([seenOff]);
     * - **after an update,** it ran in this boot ([ran]), the user did not end it since ([stopped]), nor saw it off before.
     */
    fun meantToRun(context: Context, after: Return.After): Boolean {
        val prefs = prefs(context)
        val seen = if (prefs.contains(SEEN_OFF)) prefs.getLong(SEEN_OFF, 0) else null
        return meantToRun(after, prefs.getInt(BOOT, -1), boot(context), prefs.getBoolean(SLOT_TAKEN, false), seen) { installed(context) }
    }

    /** The rule of [meantToRun], for the JVM tests. */
    fun meantToRun(after: Return.After, ranIn: Int, now: Int, slotTaken: Boolean, seen: Long?, installed: () -> Long): Boolean =
        !slotTaken && when (after) {
            Return.After.DEATH -> true
            Return.After.UNTOLD -> seen == null
            Return.After.UPDATE -> ranIn >= 0 && ranIn == now && !offBefore(seen, installed())
        }

    /** Whether the user saw the tunnel off ([seenOff], null for never) before the update that Android [installed]. */
    fun offBefore(seen: Long?, installed: Long): Boolean = seen != null && seen != installed

    /** How many times in a row the tunnel was started again by itself ([Return]); a number alone. */
    fun returns(context: Context): Int = prefs(context).getInt(RETURNS, 0)

    /** The count of [returns], written to the disk before it returns, since the process may die again at once. */
    fun returned(context: Context, inARow: Int) = SealedSettings.of(context).section(Stores.NETWORK_STATE).edit(commit = true) {
        if (inARow > 0) putInt(RETURNS, inARow) else remove(RETURNS)
    }

    /** A row of [returns] ended: the user or Android started the tunnel, or it ran for [Return.SOUND_MS]. */
    fun ranSound(context: Context) = write(context) { prefs -> if (prefs.contains(RETURNS)) prefs.edit { remove(RETURNS) } }

    /**
     * Whether Android took the slot from the network part's last run, and the user has not started or stopped it since; and
     * while the sealed settings cannot be opened, taken (m2), as [slotTaken]'s rule says for the JVM tests.
     */
    fun slotTaken(context: Context): Boolean {
        val sealed = SealedSettings.of(context)
        val stored = prefs(context).getBoolean(SLOT_TAKEN, false)
        return slotTaken(sealed.state == SealedSettings.State.OPEN, stored)
    }

    /** The rule of [slotTaken]: what is stored where the sealed settings are open, else taken. */
    fun slotTaken(open: Boolean, stored: Boolean): Boolean = !open || stored

    /**
     * Always-on and lockdown read again now from the running tunnel, and kept ([ran]) where they changed; what was last
     * read otherwise ([known]). Each decision that needs them reads them here (W9 part 2's review T1 and O5): the
     * tile's Off, the screen's stop and the checklist, since the user may turn either on in Android's settings while the
     * tunnel runs, and Android does not start it again for that.
     */
    fun read(context: Context): Pair<Boolean?, Boolean?> {
        NetworkVpnService.vpnSettings()?.let { (alwaysOn, lockdown) ->
            if (alwaysOn != alwaysOnFlow.value || lockdown != lockdownFlow.value) ran(context, alwaysOn, lockdown)
        }
        return known(context)
    }

    /** Whether Android blocks connections without a VPN now, as the running tunnel reads it again ([read]). */
    fun lockdownNow(context: Context): Boolean = NetworkVpnService.running.value && read(context).second == true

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

    /**
     * The narrowest first hop's MTU met below [TunnelMtu.MOST] in the tunnel's latest two runs, which the next tunnel is
     * set up with (ADR 0044, amended on 2026-12-22); null for none, and while the sealed settings are not open: the
     * start's own measure then decides. Two numbers are kept, this run's ([metMtu]) and the one's before, with no network
     * and no time beside them, so a network not met for two runs is forgotten. A wipe (ADR 0047) takes them with the
     * section; ADR 0047's switch does not, as they say nothing of what apps did.
     */
    fun narrowestMtu(context: Context): Int? = narrowest(prefs(context))

    internal fun narrowest(prefs: android.content.SharedPreferences): Int? =
        listOf(MTU, MTU_BEFORE).map { prefs.getInt(it, 0) }.filter { it in TunnelMtu.LEAST until TunnelMtu.MOST }.minOrNull()

    /** A run of the tunnel began on a first hop of [measured]: the run before it becomes the one before, whose own goes. */
    fun mtuRunBegan(context: Context, measured: Int) {
        if (!leavesNoTrace) write(context) { prefs -> mtuRunBegan(prefs, measured) }
    }

    internal fun mtuRunBegan(prefs: android.content.SharedPreferences, measured: Int) = prefs.edit {
        val before = prefs.getInt(MTU, 0)
        if (before != 0) putInt(MTU_BEFORE, before) else remove(MTU_BEFORE)
        if (measured < TunnelMtu.MOST) putInt(MTU, measured) else remove(MTU)
    }

    /** A first hop of [measured] was met in this run ([TunnelMtu.choose]): kept where it is the run's narrowest. */
    fun metMtu(context: Context, measured: Int) {
        // Nothing is written for a network as wide as the widest: most measures end here.
        if (measured < TunnelMtu.MOST && !leavesNoTrace) write(context) { prefs -> metMtu(prefs, measured) }
    }

    internal fun metMtu(prefs: android.content.SharedPreferences, measured: Int) {
        if (measured < prefs.getInt(MTU, TunnelMtu.MOST)) prefs.edit { putInt(MTU, measured) }
    }

    /** A tile was added to Quick Settings or removed (`TileService.onTileAdded`, `onTileRemoved`). */
    fun tile(context: Context, name: String, added: Boolean) = write(context) { prefs -> prefs.edit { putBoolean(TILE + name, added) } }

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
            connectivity.capabilitiesOrNull(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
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
    private const val SLOT_TAKEN = "slot_taken"
    private const val RETURNS = "returns"
    private const val SEEN_OFF = "seen_off"
    private const val MTU = "mtu"
    private const val MTU_BEFORE = "mtu_before"
    private const val TILE = "tile_"
}
