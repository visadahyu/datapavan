package org.visadahyu.datapavan.network

import android.content.Context
import android.content.SharedPreferences
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.safety.Stores

/**
 * The network part's one holder in memory of the chain and the routes (W9, part 1, the audit's critical 1): every
 * caller of [ChainSettings.of], [LeftOut.of] and the service's routes reads it first.
 *
 * - **Under ADR 0047's profile** the tool, its host and port are never on the disk: [tool] holds where the tool was
 *   found in this process, found again at each start.
 * - **After a wipe while the tunnel runs** the chain, the apps left out, the configurations' routes, the choices to send
 *   apps through a network's own proxy ([throughProxy]) and blocking's settings ([blocking]) are kept here as they were
 *   ([freeze]) until the tunnel stops ([thaw]), so that no app sent through the user's tool, a WireGuard configuration
 *   or the user's own network proxy goes out directly once their stores are gone (VPN.md: "Advanced must not become the
 *   leak"), not even for an app installed after the wipe, and blocking does not stop at the next settle (W9, part 1,
 *   review N1). The choice of a resolver ([dns]) is kept with them since 2026-12-22: the engine had it, but an engine
 *   started after the wipe, as for a tunnel set up again, took the default, and a name could go to the network's resolver
 *   where the user had said never. **If the process dies, the copy comes back** ([restore]) from where [Carried] keeps it, and
 *   the tunnel goes on as it was; without one every app is held ([Return]). The next start finds the stores empty, and onboarding's start step taken back by the wipe's share
 *   (`Setup.wiped`): a start the user did not make, as Android's always-on VPN after a boot, then holds every app but
 *   Advanced's own until onboarding's start step is passed ([HeldStart]; N5, the maintainer's decision of 2026-11-30, ADR 0047 decision 7), and the user's own
 *   start runs with nothing chained, as without Datapavan, until the user chooses again.
 */
internal object Frozen {
    /** Where the tool was found in this process, under the profile. */
    @Volatile
    var tool: ChainSettings.Remembered? = null

    @Volatile
    var chain: SharedPreferences? = null
        private set

    @Volatile
    var leftOut: SharedPreferences? = null
        private set

    @Volatile
    var routes: TunnelStore.State? = null
        private set

    /** The choices "Send apps through this proxy" (ThroughProxy), as they were at the wipe. */
    @Volatile
    var throughProxy: SharedPreferences? = null
        private set

    /** Blocking's settings (BlockingSettings), as they were at the wipe. */
    @Volatile
    var blocking: SharedPreferences? = null
        private set

    /** The setting for the names of apps that go directly (DnsSettings), as it was at the wipe. */
    @Volatile
    var dns: SharedPreferences? = null
        private set

    /**
     * The audit's scan of each app's code as blocking read it at the wipe (W9, part 3, the audit's minor 1): the grades
     * handed to the engine stay until the tunnel stops, as blocking's settings do.
     */
    @Volatile
    var scans: Map<String, org.visadahyu.datapavan.network.blocking.ScanResults.Scan>? = null
        private set

    /** Where the tool was last found, in the frozen copy: the tool the running tunnel goes through. */
    @Volatile
    var frozenTool: ChainSettings.Remembered? = null

    /** The chain's password, opened before its key went. */
    @Volatile
    var password: String? = null
        private set

    /** The user name kept beside it (W9, the threat model's fixes, M11), opened likewise. */
    @Volatile
    var user: String? = null
        private set

    val on: Boolean get() = chain != null

    /**
     * [on], for the screens to follow (W9, the threat model's fixes, M2): while a wipe's frozen copy runs, every network
     * screen shows only one neutral line, to turn the VPN off to see its settings, which says nothing of a wipe (K J-2),
     * and the switch that stops it.
     */
    val shown = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Copies the chain, the apps left out and the routes as the stores hold them now, before a wipe deletes them, while
     * the tunnel runs. A second freeze keeps the first's.
     */
    fun freeze(context: Context) {
        if (on) return
        val settings = ChainSettings.of(context)
        password = if (settings.on) settings.password() else null
        user = if (settings.on) settings.name() else null
        frozenTool = settings.lastTool
        routes = try {
            TunnelStore.of(context).state()
        } catch (e: Exception) {
            if (e !is java.io.IOException && e !is java.security.GeneralSecurityException) throw e
            null
        }
        // Their sections of the sealed settings (W9, part 3b), as they are in memory: what the file holds once opened.
        val sealed = SealedSettings.of(context)
        scans = if (org.visadahyu.datapavan.safety.Profile.on(context)) {
            org.visadahyu.datapavan.network.blocking.ScanMemory.copy()
        } else {
            org.visadahyu.datapavan.network.blocking.BlockingFacts.fileScans(context)
        }
        hold(sealed::section)
        // At once: the process may die at any moment from here on.
        Carried.again(context)
    }

    /**
     * The preferences' part of [freeze], from [disk] (each store's section of the sealed settings by its registry entry):
     * the apps left out, the proxy choices, blocking, the names' setting, and the chain last, which [on] reads.
     */
    internal fun hold(disk: (Stores.Store) -> SharedPreferences) {
        leftOut = MemoryPreferences(disk(Stores.LEFT_OUT).all)
        throughProxy = MemoryPreferences(disk(Stores.NETWORK_PROXY).all)
        // Without the names of the apps that were there, and of the new ones (ADR 0070): the running tunnel takes that list anew, in memory, and the copy stays small enough to be carried.
        blocking = MemoryPreferences(disk(Stores.BLOCKING).all - setOf(org.visadahyu.datapavan.network.internet.InternetSettings.THERE, org.visadahyu.datapavan.network.internet.InternetSettings.NEWCOMERS))
        dns = MemoryPreferences(disk(Stores.DNS).all)
        chain = MemoryPreferences(disk(Stores.CHAIN).all)
        shown.value = true
    }

    /** The preferences the copy holds, by the store each is of. */
    private val kept: Map<String, SharedPreferences?>
        get() = mapOf(
            Stores.CHAIN.name to chain, Stores.LEFT_OUT.name to leftOut, Stores.NETWORK_PROXY.name to throughProxy,
            Stores.BLOCKING.name to blocking, Stores.DNS.name to dns,
        )

    /**
     * The copy as sections of plain values, for [Carried]; null while there is none. Of the WireGuard configurations it has
     * which app goes to which and their order, by number: never a configuration's text, key, server or name, so that after a
     * return their apps wait. The tool's password and user name are in it, since the chain does not work without them.
     */
    fun copy(): Map<String, Map<String, Any>>? {
        if (!on) return null
        return buildMap {
            for ((name, prefs) in kept) put(name, SealedSettings.typed(prefs?.all.orEmpty()))
            frozenTool?.let { put(TOOL, mapOf("package" to it.packageName, "host" to it.host, "port" to it.port, "udp" to it.udp)) }
            put(LOGIN, listOf("password" to password, "user" to user).mapNotNull { (key, value) -> value?.let { key to it } }.toMap())
            routes?.let {
                put(ROUTES, it.routes)
                put(CONFIGURATIONS, mapOf("order" to it.order.joinToString(","), "local" to it.local.joinToString(","), "next" to it.next, "profile" to it.profile))
            }
            scans?.let { put(SCANS, it.mapValues { (_, scan) -> "${scan.lastUpdate};${scan.unreadable};${scan.embedded.joinToString(",")}" }) }
        }
    }

    /** The copy as it was before the process died, from [sections] ([copy]'s): the tunnel's next run in this process is of it. */
    fun restore(sections: Map<String, Map<String, Any>>) {
        fun section(name: String) = MemoryPreferences(sections[name].orEmpty())
        fun numbers(text: Any?) = (text as? String).orEmpty().split(',').mapNotNull(String::toIntOrNull)
        frozenTool = sections[TOOL]?.let {
            ChainSettings.Remembered(it["package"] as? String ?: "", it["host"] as? String ?: "", it["port"] as? Int ?: 0, it["udp"] as? Boolean ?: true)
        }
        password = sections[LOGIN]?.get("password") as? String
        user = sections[LOGIN]?.get("user") as? String
        // Not there where the state could not be read at the wipe: every app is then held, as it was (applyTunnels).
        routes = sections[CONFIGURATIONS]?.let { state ->
            TunnelStore.State(
                order = numbers(state["order"]),
                local = numbers(state["local"]).toSet(),
                next = state["next"] as? Int ?: 1,
                routes = sections[ROUTES].orEmpty().mapNotNull { (app, slot) -> (slot as? Int)?.let { app to it } }.toMap(),
                profile = state["profile"] as? Boolean ?: false,
            )
        }
        scans = sections[SCANS]?.mapNotNull { (app, scan) ->
            val parts = (scan as? String).orEmpty().split(';')
            val lastUpdate = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            app to org.visadahyu.datapavan.network.blocking.ScanResults.Scan(lastUpdate, parts.getOrNull(1) == "true", numbers(parts.getOrNull(2)).toSet())
        }?.toMap()
        hold { store -> section(store.name) }
    }

    /**
     * Where the packages [packages] of one UID go, as the service tells the engine for an app it did not name (an app
     * installed since): `tunnel N`, `tool` or `direct`, by the rules the routes are handed by, as a pure function the
     * JVM tests hold. Packages that share a UID share a route, the first by name deciding. A tool not found yet (the
     * profile's, at a start) leaves the chosen apps on the tool's way, held, never direct.
     */
    fun routeOf(
        packages: List<String>,
        routes: Map<String, Int>,
        left: Set<String>,
        chainOn: Boolean,
        allApps: Boolean,
        chosen: Set<String>,
        tool: String?,
    ): String {
        packages.firstOrNull { it !in left && it in routes }?.let { return "tunnel ${routes.getValue(it)}" }
        val chained = chainOn && (tool == null || tool !in packages) && (allApps || packages.any { it !in left && it in chosen })
        return if (chained) "tool" else "direct"
    }

    /**
     * Where a flow goes of a UID that no package has: of a part of Android itself, as its time or its location service, directly while no app is
     * [routed], since the engine asks then only because an app's internet is cut, which this one's is not (ADR 0067); where one is routed, nothing
     * can be said of it, and it is refused (the maintainer, 2026-11-20), as that of an app since removed always is.
     */
    fun routeWithNoPackage(uid: Int, routed: Boolean): String =
        if (!routed && uid % org.visadahyu.datapavan.network.proxy.ProxyChoice.PER_USER_RANGE < FIRST_APPLICATION_UID) "direct" else ""

    /** `android.os.Process.FIRST_APPLICATION_UID`. */
    private const val FIRST_APPLICATION_UID = 10_000

    /** The tunnel stopped: the stores speak again. */
    fun thaw() {
        chain = null
        shown.value = false
        user = null
        leftOut = null
        throughProxy = null
        blocking = null
        dns = null
        routes = null
        password = null
        frozenTool = null
        scans = null
    }

    private const val TOOL = "tool"
    private const val LOGIN = "login"
    private const val ROUTES = "routes"
    private const val CONFIGURATIONS = "configurations"

    /** The audit's scans, the one section [Carried] leaves out where all of it does not fit. */
    const val SCANS = "scans"
}

/**
 * Preferences held in memory alone, for [Frozen]: they read as the copy was taken, and a write changes the copy, never
 * a file.
 */
internal class MemoryPreferences(initial: Map<String, *>) : SharedPreferences {
    private val values = java.util.concurrent.ConcurrentHashMap<String, Any>().apply { initial.forEach { (k, v) -> if (v != null) put(k, v) } }

    override fun getAll(): MutableMap<String, *> = HashMap(values)

    override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue

    override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue

    override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val puts = HashMap<String, Any>()
        private val removes = HashSet<String>()
        private var clearing = false

        private fun put(key: String, value: Any?): SharedPreferences.Editor {
            if (value == null) removes += key else puts[key] = value
            return this
        }

        override fun putString(key: String, value: String?) = put(key, value)

        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values?.toSet())

        override fun putInt(key: String, value: Int) = put(key, value)

        override fun putLong(key: String, value: Long) = put(key, value)

        override fun putFloat(key: String, value: Float) = put(key, value)

        override fun putBoolean(key: String, value: Boolean) = put(key, value)

        override fun remove(key: String) = put(key, null)

        override fun clear(): SharedPreferences.Editor {
            clearing = true
            return this
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearing) values.clear()
            removes.forEach { values.remove(it) }
            values.putAll(puts)
        }
    }

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
}
