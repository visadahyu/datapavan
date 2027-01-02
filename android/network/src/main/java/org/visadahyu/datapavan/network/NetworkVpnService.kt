package org.visadahyu.datapavan.network

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.RouteInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.FileDescriptor
import java.io.IOException
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.network.activity.DayMarks
import org.visadahyu.datapavan.network.activity.ProxyFacts
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.HeldTogether
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * The network part's VPN (docs/VPN.md). Every app's traffic enters the tunnel, and the packet engine in Rust
 * ([Engine]) passes it on to where it was going over sockets this service protects, after asking
 * Android whose each flow is. The network part is inside its own tunnel, as the engine needs (ADR 0012).
 *
 * Android starts this service in two ways: from the network screen with [ACTION_START] or [ACTION_STOP],
 * and with [VpnService.SERVICE_INTERFACE] when the user made the network part the always-on VPN. Both start the
 * tunnel. Android binds to the service while the tunnel is up, which keeps it running (ADR 0034). The second, before
 * onboarding has run to its end, as after a wipe, holds every app until onboarding's start step is passed ([holding];
 * N5, the maintainer's decision of 2026-11-30, ADR 0047 decision 7). After its process died, and after an update, the tunnel
 * starts again by itself where it was meant to run ([Return]).
 */
class NetworkVpnService : VpnService() {
    private var active = false

    /**
     * Whether this run holds every app (N5, the maintainer's decision of 2026-11-30, ADR 0047 decision 7; [HeldStart]):
     * decided at the start, true for a start the user did not make (Android's always-on VPN, at a boot or once the
     * network process ended) while onboarding is not done and no wipe's frozen copy runs, and false again only when
     * onboarding's start step is passed ([releaseHold]) or the tunnel stops. While it holds, the chain is the held one
     * (no UID, 127.0.0.1:1) over every installed app but Advanced's own, no configuration's route is handed, so that a
     * tunnelled app falls to it too, an app installed meanwhile is answered the held chain's way ([routeOfApp]), and no
     * app is left out of the tunnel, so that every app but Advanced's own is held, none sent directly. Written on the
     * main thread, read by the engine's thread in [routeOfApp].
     */
    @Volatile
    private var holding = false

    /**
     * Whether this run holds every app for the network part's sealed settings (W9, part 3b; [SealedSettings.holds]):
     * they cannot be opened now, so that a chained app's setting would read as off, or they were lost for good and the
     * user has not read so on the network screen, so that nothing tells which apps went through the tool or a network's
     * proxy. It holds as N5's [holding] does, and ends when the store opens or the user has read of the loss
     * ([followSettings]). Main thread, read by the engine's thread in [routeOfApp].
     */
    @Volatile
    private var settingsHeld = false

    /** Whether every app is held, for N5 or for the sealed settings. */
    private val held: Boolean get() = holding || settingsHeld

    /** The token of the sealed settings' tries to open again while they hold the apps, and how many ran. Main thread. */
    private val settingsRetry = Any()
    private var settingsTries = 0

    /**
     * Whether a release of the sealed settings' hold waits for the names' setting to be handed off the main thread
     * ([followSettings]), so that a second change of the store does not begin another. Main thread; [close] ends it.
     */
    private var settingsReleasing = false

    /** ADR 0046 (a)'s summary notification, while the tunnel runs (W9, part 2). */
    private val summary by lazy { org.visadahyu.datapavan.network.summary.SummaryNotice(this) }

    /** The tunnel's addresses (ADR 0041): the common ones at a start, unless a network beneath uses them ([addressesNow]). */
    @Volatile
    private var addresses = TunnelAddresses.COMMON

    /** Debug builds: a set to take whatever the networks beneath, for scripts/verify-network.sh, which cannot make its network clash. */
    @Volatile
    private var forced: TunnelAddresses.Set? = null

    /**
     * What the tunnel was last established with that decides whether the running engine may take it when
     * it is set up again ([setUpAgain]); [close] forgets it. Main thread only.
     */
    private var setup: TunnelSetup? = null
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val debuggable by lazy { applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }

    /**
     * The network beneath that [network] follows; read by [resolveEndpoint] on the engine's resolver thread, and by
     * [protectOn] on its others.
     */
    @Volatile
    private var current: Network? = null

    /**
     * The network and DNS server last given to the engine. An engine started on a tunnel set up again
     * goes on with what the one before knew ([setUpAgain]); [close] forgets them, and the next callback of
     * a run tells its engine.
     */
    private var told: Network? = null
    private var toldDns: String? = null

    /** Debug builds: the only apps the end-to-end test sends through the tunnel, for every setup of a run. */
    private var onlyApps: List<String>? = null

    /**
     * How this run's tunnel was set up again: handed to the running engine, or to a new one; and how often it was asked
     * for and not made, since nothing would have changed. The dump says each.
     */
    private var setupsKept = 0
    private var setupsAnew = 0
    private var setupsSkipped = 0

    /**
     * When the engine's counters began, by [SystemClock.elapsedRealtime]: at the network part's start of its engine,
     * and kept when a new engine takes the tunnel, to which the old one hands its counters. A test that
     * reads a counter twice tells by it an engine started afresh between, whose counters began again at
     * 0, from one that counted nothing (ADR 0044, unit 9b, fix round 2).
     */
    private var countersSince = 0L

    /**
     * Reads the apps' states for the engine while the tunnel runs (ADR 0046, decision 1); null while it does
     * not. Set on the main thread, read from the engine's ([statesWanted]).
     */
    @Volatile
    private var tracker: org.visadahyu.datapavan.network.activity.StateTracker? = null

    /** The opt-in notice of the sensors' uses (ADR 0046, decision 4), likewise. */
    private val events by lazy { org.visadahyu.datapavan.network.summary.EventsNotice(this) }

    /** The sensor log's observer (ADR 0060, decision 1), beside [tracker], whose readings it follows. Main thread only. */
    private var sensors: org.visadahyu.datapavan.network.sensors.SensorWatch? = null

    /** What the log asks for before each batch while the tunnel runs: the sensor log's rows and the days' marks. Main thread only. */
    private var besideLog: HeldTogether? = null

    /**
     * The tunnel's MTU (ADR 0044, amended on 2026-12-22): the first hop's of the network beneath at the start, or the
     * narrowest met in the latest two runs where that is less ([TunnelMtu.atSetup]). No network changes it while the
     * tunnel runs. Set on the main thread.
     */
    @Volatile
    private var mtu = TunnelMtu.MOST

    /** What the kernel last said of the first hop's MTU of IPv4 and of IPv6, for the dump. */
    @Volatile
    private var firstHops: Pair<Int?, Int?> = null to null

    /**
     * Where the first hop is measured: off the main thread, where StrictMode counts a UDP socket's
     * connect as network access, and one at a time.
     */
    private val measuring: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "network-mtu").apply { isDaemon = true }
    }

    /**
     * Every start asked for: one that waits for its measure goes ahead only while it is the last, and no
     * stop came since. Main thread only.
     */
    private var starts = 0

    /**
     * Carries the encrypted resolver's exchanges for the engine (W8, part 1, ADR 0042): DoH, ODoH and DoT over
     * Android's own TLS from sockets protected from the tunnel and bound to the network beneath, or through the
     * user's tool; the network's resolver through Android's own on the network beneath.
     */
    private val exchanger = org.visadahyu.datapavan.network.dns.Exchanger(
        object : org.visadahyu.datapavan.network.dns.Exchanger.Host {
            override fun protect(socket: java.net.Socket): Boolean = this@NetworkVpnService.protect(socket)

            override fun protect(socket: java.net.DatagramSocket): Boolean = this@NetworkVpnService.protect(socket)

            override fun ownerOf(local: InetSocketAddress, remote: InetSocketAddress): Int? = try {
                org.visadahyu.datapavan.network.owner.Owners.uid(connectivity, android.system.OsConstants.IPPROTO_TCP, local, remote)
                    .takeIf { it >= 0 }
            } catch (e: SecurityException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            }

            override val network: Network? get() = current

            override val generation: Int get() = networkGeneration

            override val extraRoots: List<java.security.cert.X509Certificate> get() = labRoots()

            override val resolverProxy: org.visadahyu.datapavan.network.dns.ResolverProxy?
                get() = this@NetworkVpnService.resolverProxy

            // The steps that failed without the proxy are tried again at once (the global proxy's review, m1).
            override fun proxyWayOpened() = Engine.nativeDnsWaysChanged()

            // The same after a start on a slow phone: names would else wait 15 s for the next fetch of a key.
            override fun rootsCameLate() = Engine.nativeDnsWaysChanged()
        },
    )

    /**
     * The proxy the resolver follows on purpose as its second way (ADR 0042, "Android's proxy";
     * [org.visadahyu.datapavan.network.dns.NetworkProxy]): the network beneath's own, else Android's global one, for the
     * network of its generation; null for none. Set under [resolverProxyLock] by [recomputeResolverProxy].
     */
    @Volatile
    private var resolverProxy: org.visadahyu.datapavan.network.dns.ResolverProxy? = null

    /** Why the resolver follows the proxy it does, for the debug dump's `dns-proxy` line. */
    @Volatile
    private var resolverProxyWhy = org.visadahyu.datapavan.network.dns.NetworkProxy.Why.NONE

    private val resolverProxyLock = Any()

    /**
     * The network beneath's own proxy as last handed to the engine (the proxy record's unit S2), under
     * [resolverProxyLock]: [settleResolverProxy] hands it whenever it changes, [startEngine] again at each start (audit
     * m7), and a new network its own at once, or the switch's hold while its name is looked up; a lost one hands none,
     * or the switch's hold where the switch was on (S2's review, m2).
     */
    private val beneathHand = org.visadahyu.datapavan.network.dns.BeneathHand { next ->
        Engine.nativeBeneathProxy(
            next?.network ?: 0,
            org.visadahyu.datapavan.network.dns.NetworkProxy.engineAddresses(next?.proxies.orEmpty()),
            next?.exclusions.orEmpty(),
            next?.ipv4 == true,
            next?.ipv6 == true,
            next?.always == true,
        )
    }

    /** Why the engine has the proxy it has, or none, for the debug dump's `beneath-proxy` line. */
    @Volatile
    private var beneathWhy = org.visadahyu.datapavan.network.dns.NetworkProxy.Why.NONE

    /**
     * The addresses the network's own proxy setting resolved to, on [current], which the tunnel's addresses avoid as they
     * avoid its gateways (S2's plan, section 2; audit m7).
     */
    @Volatile
    private var beneathFound: List<InetAddress> = emptyList()

    /** Raised by each recompute, so that a lookup of the proxy's name that ends after a newer one is dropped. */
    private var resolverProxyAsked = 0

    /** Looks a proxy's name up, one at a time, off the main thread and through the network it belongs to. */
    private val resolverProxyLookups = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "network-dns-proxy").apply { isDaemon = true }
    }

    /** Runs [task] on [resolverProxyLookups]; nothing once the service is destroyed and the executor shut down. */
    private fun lookUp(task: () -> Unit) {
        try {
            resolverProxyLookups.execute(task)
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // The service is gone: nothing to look up for.
        }
    }

    /** The data pack's public suffixes, read once, for the network's search domains. */
    private val suffixes by lazy { org.visadahyu.datapavan.network.dns.DnsSettings.suffixes(this) }

    /**
     * Hands tracker blocking to the engine on a thread of its own (W8, part 3a; ADR 0053): the table at each start and
     * when the data pack changes, the setting whole at each start and whenever what it depends on changes.
     */
    private val blocking = org.visadahyu.datapavan.network.blocking.BlockingHandover(this)

    /** Changes with the network beneath, so that each has its own clients and TLS sessions. */
    @Volatile
    private var networkGeneration = 0

    /** What Android says of the network beneath, for the encrypted resolver, as last told to the engine. */
    private data class DnsNetwork(val portal: Boolean, val validated: Boolean, val domains: String)

    /** Whether the network beneath is behind a captive portal, whether Android validated it, its search domains. */
    @Volatile
    private var toldDnsNetwork: DnsNetwork? = null

    /** Since when Android says of this network what it says of its internet, by the time since the phone started. */
    @Volatile
    private var toldValidatedSince = 0L

    /**
     * Debug builds: validation as scripts/verify-dns.sh sets it, in place of Android's, since the DNS lab's network
     * resolver knows only the lab's names and Android's own check of the network can never pass there.
     */
    @Volatile
    private var validatedForTests: Boolean? = null

    /**
     * Debug builds: a captive portal as scripts/verify-dns.sh sets it, in place of what Android says, since no emulator
     * here sits behind a real one.
     */
    @Volatile
    private var portalForTests: Boolean? = null

    /** Follows the network beneath the tunnel: Wi-Fi, mobile data, or none. */
    private val network = object : ConnectivityManager.NetworkCallback() {

        override fun onAvailable(network: Network) {
            if (network != current) {
                // The network first, then its generation, then the exchanger: an exchange that reads the new generation
                // binds its sockets to the new network, and what one that read the old generation opens is never kept
                // (the DoT crash's audit, finding 1).
                current = network
                // First of all: an app kept off this kind of network sends nothing on it (ADR 0067, decision 4).
                applyInternet()
                beneathState.value = true
                networkGeneration++
                // The new network's proxy before the first client of its generation is built (the resolver's audit, M5).
                // The engine's goes with the network before, before any lookup for this one (S2): the recompute hands this
                // network's, or the switch's hold while its name is looked up, or none, never none first where the
                // switch is on (S2's review, m2).
                recomputeResolverProxy()
                exchanger.networkChanged()
                exchanger.warm()
                // The search domains of the network before go with it, before this one's arrive (review S-C1).
                toldValidatedSince = SystemClock.elapsedRealtime()
                tellDnsNetwork(null, null, "")
                // A tool not found yet may answer on this network (review N4).
                main.post { chainHeld() }
                if (ownFilterWaits) main.postDelayed(::askOwnFilter, ownFilterLook, OwnFilter.AGAIN_MS)
            }
            setUnderlyingNetworks(arrayOf(network))
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (network != current) return
            // The kind was not known yet as the network came.
            if (transportOf(network) != internetKind) applyInternet()
            // The encrypted ways' failures count on every network: Android's own check may be what a network blocks,
            // and a network can make Android say it is behind a captive portal. Behind one, a reset holds a way only as
            // long as a refusal; once Android validates the network after a portal, or first, the holds made before go
            // (W8, part 1, point 6; the measurement and the review of 2026-12-11).
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val since = validated && toldDnsNetwork?.validated == false
            tellDnsNetwork(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL), validated, null)
            // As once the user signed in to a captive portal.
            if (since) providerAgain()
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            // A network that now uses the tunnel's addresses itself would lose its router and resolver
            // to the tunnel: the tunnel is set up again with the other set (ADR 0041).
            if (addressesNow() !== addresses) main.post { setUpAgain() }
            if (network != current) return
            beneathProperties = properties
            dnsSetting?.look()
            readPrivateDns()
            meetFirstHop(network)
            // The network's search domains, but for public suffixes (W8's fix round, review S-C1): a name under one
            // goes to the network's resolver only when the encrypted way says it does not exist.
            tellDnsNetwork(null, null, org.visadahyu.datapavan.network.dns.SearchDomains.accepted(properties.domains.orEmpty(), suffixes))
            // A link-local DNS server needs its interface's scope, which the engine does not take.
            val dns = properties.dnsServers.firstOrNull { !it.isLinkLocalAddress }?.hostAddress ?: ""
            // Android reports a network's properties several times after a switch; only a new network
            // closes the engine's UDP flows, and nothing the engine already knows is sent again.
            // A network's own proxy setting may have changed with its properties (ADR 0052).
            main.post { if (active) applyProxies() }
            recomputeResolverProxy()
            if (network == told && dns == toldDns) return
            main.post { chainHeld() }
            val another = network != told
            Engine.nativeNetworkChanged(dns, another)
            told = network
            toldDns = dns
            if (another) providerAgain()
        }

        override fun onLost(network: Network) {
            if (network != current) return
            // In the same order as onAvailable's.
            current = null
            applyInternet()
            beneathState.value = false
            beneathProperties = null
            networkGeneration++
            // The switch's hold where the switch was on, so that no app goes directly before the next network's own
            // settle (S2's review, m2); else none.
            synchronized(resolverProxyLock) { beneathHand.none() }
            recomputeResolverProxy()
            exchanger.networkChanged()
            // The lost network's prefixes go with it (audit-B 1).
            main.post { if (active) applyProxies() }
            setUnderlyingNetworks(null)
            Engine.nativeNetworkChanged("", true)
            told = null
            toldDns = null
            // What was said of the names on the network before goes with it.
            showDnsNotice()
        }
    }

    /**
     * The last properties of the network part's own network and of the one beneath it, as Android's callbacks gave them. A lost network's go
     * with it, since it no longer hears of a change of the setting; what was said stays until either network's next properties.
     */
    @Volatile
    private var ownProperties: LinkProperties? = null

    @Volatile
    private var beneathProperties: LinkProperties? = null

    /** Android's own setting of Private DNS, followed while the tunnel runs, and what ends its observer. Main thread only. */
    private var dnsSetting: PrivateDnsWatch? = null
    private var dnsSettingEnd: (() -> Unit)? = null

    /** Reads that setting, off the main thread and one at a time; nothing else waits for it, nor it for anything else. */
    private val dnsSettingReads = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "network-dns-setting").apply { isDaemon = true }
    }

    private fun followPrivateDns(handler: Handler) {
        val watch = PrivateDnsWatch({ PrivateDnsSetting.read(this) }, dnsSettingReads, { handler.post(it) }, ::readPrivateDns)
        dnsSetting = watch
        dnsSettingEnd = PrivateDnsSetting.follow(this, handler, watch::look)
        watch.look()
    }

    /**
     * Private DNS as Android's setting and both networks say it ([PrivateDns.of]), once the setting was read, or refused, and the network
     * part's own network is known: until then nothing is said, rather than "off" for the moment that the reading takes. Main thread only.
     */
    private fun readPrivateDns() {
        val setting = dnsSetting?.last ?: return
        val own = ownProperties ?: return
        val was = dnsState.value
        dnsState.value = PrivateDns.of(setting.setting, own, beneathProperties)
        if ((was is PrivateDns.Strict) != (dnsState.value is PrivateDns.Strict)) main.post { if (active) applyProxies().also { askRelay() } }
    }

    /**
     * Follows Private DNS on the network part's own default network, which is its VPN while the tunnel is up:
     * what Android does with the lookups of every app in the tunnel.
     */
    private val ownNetwork = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            // The tunnel is this process's default network: Android names connections' owners to the VPN's own app from
            // now on (it needs the VPN connected), so the start's search for the tool runs now (C1, the audit's J3).
            main.post { if (active && !toolConfirmed) refreshChain() }
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            ownProperties = properties
            dnsSetting?.look()
            readPrivateDns()
            // The tunnel is this process's default network now: Android's own setting, for "Now", and the global proxy
            // for the resolver, which reads none before.
            main.post { publishProxyContext() }
            recomputeResolverProxy()
        }
    }

    private val main = Handler(Looper.getMainLooper())

    /** Every network beneath the tunnel, VPNs aside, with what it uses of the address space. */
    @Suppress("DEPRECATION") // allNetworks: the choice must see every network, not only the one followed.
    private fun networksBeneath(): List<TunnelAddresses.Network> = connectivity.allNetworks.mapNotNull { network ->
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return@mapNotNull null
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
        val properties = connectivity.getLinkProperties(network) ?: return@mapNotNull null
        TunnelAddresses.Network(
            addresses = properties.linkAddresses.map { it.address to it.prefixLength },
            others = properties.dnsServers + properties.routes.mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress } +
                if (network == current) beneathFound else emptyList(),
        )
    }

    /**
     * The addresses the tunnel has now, or should have, for the networks beneath: chosen anew at a start, and kept while
     * it runs unless a network uses them (ADR 0041, amended on 2026-12-22).
     */
    private fun addressesNow(): TunnelAddresses.Set = forced
        ?: if (active) TunnelAddresses.goOn(addresses, networksBeneath()) else TunnelAddresses.choose(networksBeneath())

    /** Whether the tunnel is meant to run: from a start until [stop]. Main thread only. */
    private var meant = false

    /** Whether this start is the tunnel's return by itself ([Return]), and the token of what waits for it to have run a while. */
    private var returning = false
    private val soundCheck = Any()

    /** Whether the last [establish] gave no tunnel because the VPN slot is not Advanced's, rather than by a failure. */
    private var slotGone = false

    /** The last start Android gave this service, for [stop]: -1 for none, which ends it whatever came. */
    private var lastStart = -1

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        // Android gives none to a service that is not sticky; and no start is read into its absence.
        if (intent == null) return START_NOT_STICKY.also { if (!meant) stopSelf(startId) }
        when (intent.action) {
            // The user's own stop: the next boot shows plain "Off", not "Off until you turn it on" (W9, part 2).
            ACTION_STOP -> {
                TunnelState.stopped(this, byUser = true)
                stop(Stretches.Why.USER)
                Notices.show(this, Notices.Kind.STOPPED, false)
            }
            // The tunnels' routes before the chain, from the store as it stands: an app the screen moved from the tool
            // to a configuration has its tunnel's route in the engine before it leaves the chain's list, so that it
            // never goes directly in between (fix round, security review M2).
            ACTION_APPLY_CHAIN -> if (active) applyRoutes().also { ownersTurn() }
            // What flows without a name do may change with the tunnels' routes too (ADR 0066, decision 5).
            ACTION_APPLY_TUNNELS -> if (active) applyTunnels().also { ownersTurn() }
            // A tap of the undo or the pause reads nothing again; a setting that changes what is covered reads all.
            // A choice of an app's internet, or its hour (ADR 0067): the choices, then the UIDs known, which decide who is asked about.
            ACTION_APPLY_INTERNET -> if (active) {
                applyRoutes()
                // An app taken back in for its choice waits for no quiet moment: until the tunnel has it, nothing stops it.
                if (intent.getBooleanExtra(EXTRA_TAKES_BACK, false)) changeLeftOut(LeftOutTurn.NOW) else ownersTurn()
            }
            ACTION_APPLY_BLOCKING -> if (active) {
                val full = intent.getBooleanExtra(EXTRA_FULL, true)
                // A rule that needs a flow's app may have come or gone.
                ownersRules()
                blocking.apply(full = full)
            }
            // The user's choice for one app changed (the proxy record's unit C): the store as it stands, by UID now.
            // And the choice "Send apps through this proxy" (S2): the engine's proxy is settled again.
            ACTION_APPLY_PROXIES -> if (active) {
                applyProxies()
                recomputeResolverProxy()
            }
            // From the notification of the pause of "Only Oblivious DoH", also on a locked phone: it only tightens.
            ACTION_END_NAMES_PAUSE -> if (active) Engine.nativePauseOnlyOdoh(false)
            // The apps left out are part of the tunnel's own setup: it is set up again for them, when the user's word or a
            // quiet moment says so (ADR 0041, amended on 2026-12-22).
            ACTION_APPLY_LEFT_OUT -> if (active) changeLeftOut(LeftOutTurn.of(intent.getStringExtra(EXTRA_TURN)))
            ACTION_RETURN -> startReturned(intent)
            else -> {
                // The user's own start, or Android's always-on VPN's: a row of returns ends with it, and one under way.
                if (!active) {
                    returning = false
                    Return.release(this)
                    TunnelState.ranSound(this)
                }
                meant = true
                startMeasured(intent)
            }
        }
        // Android makes no service again that it bound as a VPN's: another beside it is, after their process died ([Return]).
        return START_NOT_STICKY
    }

    /** The tunnel's start by itself, once [Return.decide] said so. */
    private fun startReturned(intent: Intent?) {
        // The tunnel is up already, by a start that came first.
        if (active) return Return.release(this)
        meant = true
        returning = true
        startMeasured(intent)
    }

    /**
     * Android binds a VPN's service itself; [Return.start] binds it where Android lets it start none from the background, and
     * the tunnel's return begins with it.
     */
    override fun onBind(intent: Intent?): android.os.IBinder? {
        if (intent?.action != ACTION_RETURN) return super.onBind(intent)
        main.post { startReturned(intent) }
        return null
    }

    /**
     * The apps left out as the routes and the running tunnel have them: the user's list as it was last taken
     * ([takeLeftOut]), which the store may be ahead of. Written on the main thread, read by the engine's in [routeOfApp].
     */
    @Volatile
    private var leftOutTaken: Set<String> = emptySet()

    /** When the running tunnel takes the user's list, and the token of the looks for a quiet moment. Main thread only. */
    private var leftOutTurn = LeftOutTurn.NONE
    private var quiet: QuietMoment? = null
    private val quietLook = Any()

    /** When the user left the list that waits for a quiet moment, by the phone's clock, for the screen's word of its end. */
    private var leftOutAsked = 0L

    /**
     * Takes the user's list of apps left out as it stands: for the routes, handed before the tunnel is set up with it, so
     * that an app taken back has its tunnel's or the chain's route in the engine before its packets come into the tunnel
     * again, never going directly, and an app left out leaves them, as it leaves the network part (fix round, security
     * review M1). An app newly left out leaves the chain's own list with it, not before, so that until then it goes as it
     * went.
     */
    private fun takeLeftOut() {
        val now = LeftOut.of(this).apps
        val out = now - leftOutTaken
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        if (out.any { it in chain.apps }) chain.apps = chain.apps - out
        org.visadahyu.datapavan.network.activity.TriedPlaces.current.returned((leftOutTaken - now).mapNotNull(::uidOfApp))
        leftOutTaken = now
        DayMarks.current.took(now, ::uidOfApp)
        leftOutTurn = LeftOutTurn.NONE
        quiet = null
        publishLeftOut()
    }

    private fun publishLeftOut() {
        val most = if (leftOutTurn == LeftOutTurn.QUIET) mostForTheList(routed = goesThroughAnother() != null) else null
        leftOutState.value = LeftOutNow(leftOutTaken, leftOutTurn, by = most?.let { leftOutAsked + it })
    }

    /**
     * The user left the list of apps left out, or said when its changes are made ([LeftOutTurn]): one setup for all of
     * them. Main thread only.
     */
    private fun changeLeftOut(asked: LeftOutTurn) {
        quiet = null
        val differs = LeftOut.of(this).apps != leftOutTaken
        val now = asked == LeftOutTurn.NOW
        leftOutTurn = if (differs && !now) asked else LeftOutTurn.NONE
        if (now) {
            setUpAgain()
            ownersTurn()
        }
        if (leftOutTurn == LeftOutTurn.QUIET) {
            leftOutAsked = System.currentTimeMillis()
            QuietMoment(since = SystemClock.elapsedRealtime()).let {
                quiet = it
                lookForQuiet(it)
            }
        }
        publishLeftOut()
        // A quiet moment that was looked for for the routes alone ended above.
        wholeRoutesLater()
    }

    /**
     * The user changed the list while a quiet moment was looked for, or back to what the tunnel has: asked anew at the list's end. The
     * routes' own look waits until then too ([atTheList]): one setup for both.
     */
    private fun leftOutChangedAgain() {
        val differs = LeftOut.of(this).apps != leftOutTaken
        if (leftOutTurn == LeftOutTurn.NEXT_START && differs) return
        if (leftOutTurn == LeftOutTurn.QUIET || !ownersWait()) quiet = null
        leftOutTurn = LeftOutTurn.NONE
        publishLeftOut()
        wholeRoutesLater()
    }

    /** Whether the user changed the list and has not left it yet, nor said when it is taken. */
    private fun atTheList(): Boolean = leftOutTurn == LeftOutTurn.NONE && LeftOut.of(this).apps != leftOutTaken

    /** For how long at the most the user's list waits for a quiet moment, by what it changes ([LeftOutTurn.most]). */
    private fun mostForTheList(routed: Boolean): Long? =
        LeftOutTurn.most(takesBack = (leftOutTaken - LeftOut.of(this).apps).isNotEmpty(), routed = routed, spare = spareMs)

    /**
     * Routes in halves are made whole at a quiet moment ([TunnelRoutes.due]): asked as they may be, by the process itself on a phone that
     * is awake and by an alarm of Android's on one that sleeps ([LookAtHalves]), at each screen-off, as an announced update is given up,
     * and by later alarms. Main thread only.
     */
    private fun wholeRoutesLater() {
        if (!active || setup?.wholeRoutes != false) return
        when (routesDue(routed = goesThroughAnother() != null)) {
            null -> Unit
            // The user's list, where it waits for a quiet moment too, goes with it: one moment for both.
            QuietMoment.Due.NOW -> {
                val listWaits = leftOutTurn == LeftOutTurn.QUIET
                quiet = null
                setUpAgain(forRoutes = !listWaits)
                ownersTurn()
            }
            // One that is looked for already, for the user's list too, takes the routes with it.
            else -> if (quiet == null && !atTheList()) QuietMoment(since = wholeSince ?: SystemClock.elapsedRealtime()).let {
                quiet = it
                lookForQuiet(it, forRoutes = true)
            }
        }
        lookAtHalves()
    }

    /** Since when routes in halves may be whole, by the time since boot; null while they may not, or are. Main thread only. */
    private var wholeSince: Long? = null

    /** When they may be, as the looks for it were set ([lookAtHalves]), by the time since boot. Main thread only. */
    private var wholeMay: Long? = null

    /** What is due about the routes ([TunnelRoutes.due]); null where they are whole, or may not be yet. */
    private fun routesDue(routed: Boolean): QuietMoment.Due? {
        val may = setup?.wholeRoutes == false && mayBeWhole()
        val now = SystemClock.elapsedRealtime()
        val most = TunnelRoutes.most(routed, spareMs)
        wholeSince = if (may) wholeSince ?: TunnelRoutes.waitsFrom(wholeMay, now, most) else null
        return TunnelRoutes.due(may, now - (wholeSince ?: now), most)
    }

    /**
     * Looks whether an app that a setup is to spare ([QuietMoment.spares]) moved anything, for as long as [quiet] is [moment], and sets
     * the tunnel up again once none did, for the list of apps left out or [forRoutes]; and as the wait of either ends
     * ([QuietMoment.due]), which Android's alarm may say some minutes late.
     */
    private fun lookForQuiet(moment: QuietMoment, forRoutes: Boolean = false, inMs: Long = QuietMoment.EVERY_MS) {
        main.postDelayed({
            if (quiet !== moment) return@postDelayed
            // Another setup made the routes whole meanwhile.
            if (forRoutes && setup?.wholeRoutes != false && !ownersWait()) {
                quiet = null
                return@postDelayed
            }
            measuring.execute {
                // The engine's counts cost about a millisecond, off the main thread as "Now" reads them.
                val snapshot = org.visadahyu.datapavan.network.activity.Snapshot.parse(Engine.nativeActivity())
                main.post {
                    if (quiet !== moment) return@post
                    val through = goesThroughAnother()
                    val waited = SystemClock.elapsedRealtime() - moment.since
                    val most = if (forRoutes) null else mostForTheList(routed = through != null)
                    val due = maxOf(QuietMoment.due(waited, most), routesDue(routed = through != null) ?: QuietMoment.Due.QUIET)
                    val leaving = if (forRoutes) emptySet() else (LeftOut.of(this).apps - leftOutTaken).mapNotNull(::uidOfApp).toSet()
                    val spares = QuietMoment.spares(through, everyApp = waited < spareMs, leaving)
                    // No answer of the engine is no quiet moment.
                    val isQuiet = snapshot != null && moment.next(QuietMoment.moved(snapshot, spares))
                    val now = isQuiet || due == QuietMoment.Due.NOW || (due == QuietMoment.Due.SOON && moment.isStill)
                    if (!now) {
                        publishLeftOut()
                        return@post lookForQuiet(moment, forRoutes, moment.again(waited, bounded = forRoutes || most != null))
                    }
                    quiet = null
                    setUpAgain(forRoutes = forRoutes)
                    ownersTurn()
                }
            }
        }, quietLook, inMs)
    }

    /** Which apps go through a tool or a WireGuard configuration now, by UID; null where none does. */
    private fun goesThroughAnother(): ((Int) -> Boolean)? {
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        if (chain.on && chain.allApps) {
            val direct = setOf(chain.lastTool?.packageName?.let(::uidOfApp), android.os.Process.myUid())
            return { it !in direct }
        }
        val through = routesSet.map { it.first }.toSet() + if (chain.on) chain.apps.mapNotNull(::uidOfApp) else emptyList()
        return if (through.isEmpty()) null else { uid -> uid in through }
    }

    private fun uidOfApp(app: String): Int? = try {
        @Suppress("DEPRECATION")
        packageManager.getApplicationInfo(app, 0).uid
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Starts the tunnel with the first hop's MTU of the network beneath, measured off the main thread
     * first. Before the tunnel is up no network beneath is followed yet, and the network part's sockets take the
     * default network.
     */
    private fun startMeasured(intent: Intent?) {
        if (active) return
        val ticket = ++starts
        measuring.execute {
            val chosen = measure(null)
            main.post {
                if (ticket == starts && !active) {
                    mtu = TunnelMtu.atSetup(chosen, TunnelState.narrowestMtu(this))
                    start(intent)
                    if (active) TunnelState.mtuRunBegan(this, chosen)
                }
            }
        }
    }

    /**
     * Measures [network]'s first hop, off the main thread, and has the run's narrowest kept for the next start
     * ([TunnelState.metMtu]). The tunnel is never set up again for it (ADR 0044, amended on 2026-12-22): each setup again
     * is a moment in which Android lets the apps inside go out directly, and a phone may change networks many times a
     * day. Until the next start a datagram larger than the hop is fragmented by the engine's kernel, not refused by the
     * app's own, which only an app that forbids fragments can tell; TCP ends at the engine and is not concerned.
     */
    private fun meetFirstHop(network: Network, told: Int? = null) {
        measuring.execute {
            val measured = told ?: measure(network)
            main.post { if (active && network == current) TunnelState.metMtu(this, measured) }
        }
    }

    /**
     * What the kernel says of the first hop on [network], or the default network when null, and the
     * tunnel's MTU it gives. Each measure connects toward addresses drawn anew, so that no path MTU the
     * kernel keeps for one of them can steer the tunnel's.
     */
    private fun measure(network: Network?): Int {
        val v4 = firstHop(network, TunnelMtu.towardV4(Random.Default))
        val v6 = firstHop(network, TunnelMtu.towardV6(Random.Default))
        firstHops = v4 to v6
        return TunnelMtu.choose(v4, v6)
    }

    /**
     * The first hop's MTU toward [toward] on [network], as the kernel keeps it for the route (`IP_MTU`):
     * a UDP socket bound to the network, or protected where that is refused or no network is known yet,
     * and connected there, which sends nothing. Null when the kernel says nothing, as without a route
     * of that IP version.
     */
    private fun firstHop(network: Network?, toward: InetAddress): Int? {
        val family = if (toward is Inet4Address) OsConstants.AF_INET else OsConstants.AF_INET6
        val socket = try {
            Os.socket(family, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_UDP)
        } catch (e: ErrnoException) {
            return null
        }
        return try {
            ParcelFileDescriptor.dup(socket).use { duplicate ->
                val bound = network != null && try {
                    network.bindSocket(socket)
                    true
                } catch (e: IOException) {
                    false
                }
                if (!bound) protect(duplicate.fd)
                Os.connect(socket, toward, TunnelMtu.PORT)
                Engine.nativeRouteMtu(duplicate.fd).takeIf { it > 0 }
            }
        } catch (e: ErrnoException) {
            null
        } catch (e: IOException) {
            null
        } finally {
            try {
                Os.close(socket)
            } catch (e: ErrnoException) {
                Log.w(TAG, "The MTU probe's socket did not close", e)
            }
        }
    }

    /**
     * Hands the engine the choices of internet per app, whole (ADR 0067): each by the UID Android has for the app now, the strictest of those
     * that share it, with what is left of an hour's allowance, and the network beneath, by which "Not on mobile data" is judged: so at each
     * change of network too, before the engine is told of it otherwise. Before the chain and the routes at every occasion, so that no way is given to an
     * app before it is cut. Reads only the sealed settings; while they cannot be opened every app is held (`settingsHeld`). Main thread only.
     */
    private fun applyInternet() {
        val settings = org.visadahyu.datapavan.network.internet.InternetSettings.of(this)
        val now = System.currentTimeMillis()
        val owners = org.visadahyu.datapavan.network.owner.Owners
        val beneath = beneathForFacts()
        val kind = beneath?.let(::transportOf) ?: 0
        internetKind = kind
        // From shortly before Android 10's stop on, what has no name goes through: past it no flow has one (decision 2 (g)).
        val near = owners.near
        // The new apps first, whose choice is among those handed (ADR 0070).
        readNewApps(settings)
        val phone = org.visadahyu.datapavan.network.internet.InternetHandover.Phone(!near, owners.losing, kind, beneath?.networkHandle ?: 0, settings.unnamedLet, new = newApps != null)
        val choices = settings.choices()
        // Read once: an app installed again between two readings would stand in [internetUids] by a UID that the engine was not handed.
        val uids = choices.keys.associateWith(::uidOfApp)
        // Before the engine has them, which asks by them.
        inUseShown = org.visadahyu.datapavan.network.internet.InternetByUid.shown(choices, uids::get, ::packagesOf)
        Engine.nativeInternet(org.visadahyu.datapavan.network.internet.InternetByUid.text(choices, settings.allowed(now), now, phone, uids::get, ::packagesOf))
        // After: until the engine has an app's choice by its UID now, no way is said for it ([routeOfApp]).
        internetUids = uids.values.filterNotNullTo(HashSet())
        owners.letThrough = near || settings.unnamedLet || !settings.limits
        // The access given back, or the choice changed: else the next question shows it ([inUseLeft]).
        if (inUseBlind && (choices.isEmpty() || org.visadahyu.datapavan.audit.hasUsageAccess(this))) accessMissing(false)
        if (newTried.isNotEmpty() || newNoticed > 0) noticeNewApps(settings)
    }

    /** What was last read of the apps while those installed from now on are limited (ADR 0070, decision 4); null while they are not. Written on the main thread, read by the engine's. */
    @Volatile
    private var newApps: org.visadahyu.datapavan.network.internet.NewApps.Reading? = null

    /** Whether an app came, went or changed since [newApps]. Main thread only, as the next two. */
    private var appsChanged = true

    /** Whether the apps were read in this run: what came before the first reading came while the VPN was off. */
    private var appsRead = false

    /** The new apps, by UID, that tried to reach the internet in this run. */
    private val newTried = HashSet<Int>()

    /**
     * Reads the apps where one came, went or changed while a setting for new ones stands, gives each new one its choice, and keeps the list of those that are there (ADR 0070, decisions 3 and 4):
     * before the choices are read and handed, on the main thread alone, so that no two look at once.
     */
    private fun readNewApps(settings: org.visadahyu.datapavan.network.internet.InternetSettings) {
        if (settingsHeld || settings.forNew == org.visadahyu.datapavan.network.internet.InternetChoice.Use.ALWAYS) {
            newApps = null
            return
        }
        if (newApps != null && !appsChanged) return
        appsChanged = false
        val installed = org.visadahyu.datapavan.network.internet.NewAppsPhone.read(packageManager)
        val all = org.visadahyu.datapavan.network.internet.NewApps.find(settings.there(), installed)
        // Asked about the few that are new alone, since a tool is known by its key.
        val never = if (all.new.isEmpty()) emptySet() else org.visadahyu.datapavan.network.internet.NewAppsPhone.never(this, all.new)
        val found = all.copy(new = all.new.filter { it.name !in never })
        // Of the first reading alone: an app opened in the moment between its installation and this is new all the same.
        val opened = if (appsRead) emptySet() else org.visadahyu.datapavan.network.internet.NewAppsPhone.opened(this, found.new, System.currentTimeMillis())
        appsRead = true
        settings.welcome(found, opened)
        val limited = settings.newcomers().filterValues { it == org.visadahyu.datapavan.network.internet.NewApps.Why.LIMITED }.keys
        // Who tried is known from then on, though Android should name no package of it: asked about once, it is not refused for good.
        newApps = org.visadahyu.datapavan.network.internet.NewApps.Reading(installed.mapTo(HashSet()) { it.uid } + newTried, limited.mapNotNullTo(HashSet(), ::uidOfApp) - newTried)
    }

    /**
     * The app [uid] tried to reach the internet: a new one for the first time in this run, or one that came since the apps were read ([came]), which are then read again at once and not only as Android's
     * word of it is handled, so that the refusal it met ends with its own choice. Main thread only.
     */
    private fun newAppTried(uid: Int, came: Boolean) {
        if (!active || !newTried.add(uid)) return
        if (came) {
            newCame++
            appsChanged = true
            applyRoutes()
        } else {
            noticeNewApps(org.visadahyu.datapavan.network.internet.InternetSettings.of(this))
        }
    }

    /** How many apps the engine asked about before Android's word of them was handled, for the debug builds' dump. */
    private var newCame = 0

    /** How many new apps the notice last spoke of. */
    private var newNoticed = 0

    /**
     * Says, under "No internet" alone (ADR 0070, decision 6), how many new apps tried and were refused, until the user has looked at them ([org.visadahyu.datapavan.network.internet.NewApps.notice]); naming none, and nothing where
     * nothing may be shown outside the app (ADR 0047).
     */
    private fun noticeNewApps(settings: org.visadahyu.datapavan.network.internet.InternetSettings) {
        val silent = settings.forNew != org.visadahyu.datapavan.network.internet.InternetChoice.Use.NEVER || Frozen.on || org.visadahyu.datapavan.safety.Profile.on(this)
        val tried = if (silent) 0 else settings.newcomers().filterValues { it == org.visadahyu.datapavan.network.internet.NewApps.Why.LIMITED }.keys.count { uidOfApp(it) in newTried }
        val words = { resources.getQuantityString(R.plurals.new_apps_notice_text, tried, tried) }
        when (org.visadahyu.datapavan.network.internet.NewApps.notice(newNoticed, tried)) {
            org.visadahyu.datapavan.network.internet.NewApps.Notice.SHOW -> Notices.show(this, Notices.Kind.NEW_APPS, true, words = words())
            org.visadahyu.datapavan.network.internet.NewApps.Notice.LOWER -> if (Notices.shown(this, Notices.Kind.NEW_APPS)) Notices.show(this, Notices.Kind.NEW_APPS, true, words = words())
            org.visadahyu.datapavan.network.internet.NewApps.Notice.TAKE_AWAY -> Notices.show(this, Notices.Kind.NEW_APPS, false)
            org.visadahyu.datapavan.network.internet.NewApps.Notice.LEAVE -> Unit
        }
        newNoticed = tried
    }

    /** The UIDs of the apps with a choice that the engine was last handed ([routeOfApp]). Written on the main thread, read by the engine's. */
    @Volatile
    private var internetUids = emptySet<Int>()

    /** Whether the notice stands that a choice waits for usage access. */
    @Volatile
    private var inUseBlind = false

    /** Shows it, or takes it away. */
    private fun accessMissing(on: Boolean) {
        inUseBlind = on
        Notices.show(this, Notices.Kind.ACCESS, on)
    }

    /** Who is in use at the moment the engine asks (ADR 0067, decision 3): one reader for the whole phone. */
    private val inUse by lazy { org.visadahyu.datapavan.network.internet.InUse(org.visadahyu.datapavan.network.internet.InUsePhone(this)) }

    /** The UIDs that may go on while they show a notification too, by the choices last handed. Written on the main thread, read by the engine's in [inUseLeft]. */
    @Volatile
    private var inUseShown = emptySet<Int>()

    /**
     * Called by the engine, on a thread of its own and never two at a time for one app, for the app [uid] whose choice is "Internet only while you use it" (ADR 0067,
     * decision 3): how many milliseconds it may go on from now, 0 when it is not in use. It can wait up to three seconds for Android's record ([InUse]), and
     * waits on no other thread but a reading's. Without usage access the answer is 0.
     */
    @Suppress("unused")
    fun inUseLeft(uid: Int): Long {
        val left = inUse.left(uid, uid in inUseShown)
        // Said once, and not again until the access was there meanwhile: a refusal for want of it is no "not in use" (decision 3 (d)).
        val blind = left == 0L && !org.visadahyu.datapavan.audit.hasUsageAccess(this)
        if (blind != inUseBlind) accessMissing(blind)
        return left
    }

    /** The kind of network the engine last judged the choices by. */
    @Volatile
    private var internetKind = 0

    /** The packages that share [uid] now. */
    private fun packagesOf(uid: Int): List<String> = packageManager.getPackagesForUid(uid)?.toList().orEmpty()

    /**
     * Hands the engine every app's route again from what the network part keeps, the tunnels' before the chain's: each
     * by its UID as Android has it now. Main thread only.
     */
    private fun applyRoutes() {
        // Before every way: an app that is cut has none (ADR 0067).
        applyInternet()
        applyTunnels()
        applyChain()
        applyProxies()
        // Who tracker blocking covers follows the apps installed, their UIDs and the user's tool (W8, part 3a).
        blocking.apply(full = true)
        // So do the tools' UIDs, by their signing keys (the proxy record's unit B).
        refreshTools()
    }

    /**
     * Debug builds: packages of this project's own fixtures added to a messenger's clients through the dump (W8, part
     * 2a; `messenger-client FAMILY PACKAGE`), by family code; never a real app's package. Main thread only.
     */
    private val debugClients = mutableMapOf<String, Int>()

    /**
     * Whether the circumvention tools' UIDs were read once in this run ([refreshTools]): until then no app the user chose
     * is handed (the proxy record's unit C), so that a tool whose key is known is never covered in the seconds after a
     * start. Main thread.
     */
    private var toolsRead = false

    /** The UIDs of the apps whose own proxies the user chose, as [applyProxies] last handed them: debug builds' dump. */
    private var loggedHanded = IntArray(0)

    /**
     * The tools whose own connections the user chose to log, and the tools, as [applyProxies] last handed them, and how
     * many readings of the tools [refreshTools] published in this run: debug builds' dump, for the chain shard's wait
     * (audit-D m14). Main thread.
     */
    private var toolsLoggedHanded = IntArray(0)
    private var toolsHanded = IntArray(0)
    private var toolsReadings = 0

    /** The chain's tool the last reading of the tools counted, by package, or null: debug builds' dump. Main thread. */
    private var toolsReadChosen: String? = null

    /** How many times [applyProxies] handed the engine the proxies in this service's life: debug builds' dump. */
    @Volatile
    private var proxiesHanded = 0

    /**
     * Debug builds: how many hand-overs each package's change ran ([followPackages]), by package, for the check that an
     * update keeps the choice, which waits for the hand-over that follows it (review C-rest 6). Written on the main
     * thread, read by the dump's.
     */
    private val debugPackagesHanded = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Android's setting's proxies by name ("host port", lowercase) and the addresses this run's lookups found for them
     * under strict Private DNS, the newest first ([applyProxies]): handed with the names from each first hand on, and
     * forgotten when the names change or the run ends (review C-engine, major 1 (a)). Main thread.
     */
    private var settingAddresses: Pair<Set<String>, List<String>>? = null

    /**
     * Counts the runs, so that a reading of the tools a run asked for counts for that run alone (review C-rest 18).
     * Main thread.
     */
    private var runs = 0

    /**
     * Hands the engine the messengers' apps, by the UIDs Android gives their packages now (`data/messengers`, through
     * the engine's own table), and the proxies Android's setting names: the global one and each network's (W8, part 2a,
     * ADR 0052). The engine reads each new flow of those apps for their proxies, and tells Android's setting from an
     * app's own. With them (the proxy record's unit C), the apps whose own proxies the user chose to log, by the UIDs
     * their packages hold now ([org.visadahyu.datapavan.network.proxy.LoggedApps.handed]), the choices found stale
     * forgotten; the circumvention tools by UID, the chain's tool among them from the chain's settings at once (review
     * C-rest 8); and Android's PAC handler's UID, read here each time, since [publishProxyContext] reads nothing before
     * the tunnel is this process's default network (audit-C 15). The engine never counts a tool or the handler among
     * the chosen, nor covers a flow it reads as through Android's setting or a local proxy. The tools are those whose own
     * connections follow R10, the chain's tool among them (`chain.Tools.carriers`; unit D, audit-D M3), with the tools
     * whose own connections the user chose to log, by the same hand-over and the same wait. Under strict Private DNS,
     * where it tells the setting by the addresses handed alone, the addresses of an earlier lookup go with the names,
     * and no app the user chose is handed while the setting's names have none yet (review C-engine, major 1 (a)). Main
     * thread only.
     */
    private fun applyProxies() {
        val clients = Engine.nativeMessengerClients().lineSequence().mapNotNull { line ->
            val parts = line.split(' ')
            val family = MESSENGER_FAMILIES.indexOf(parts.firstOrNull())
            if (parts.size == 2 && family >= 0) parts[1] to family else null
        } + debugClients.toList().asSequence()
        val messengers = clients.mapNotNull { (name, family) ->
            try {
                @Suppress("DEPRECATION")
                family to packageManager.getApplicationInfo(name, 0).uid
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }.distinct().toList()
        // The global proxy (null network) and each network's own, as Android's settings give them.
        val proxies = buildList<Pair<Network?, android.net.ProxyInfo>> {
            connectivity.defaultProxy?.let { add(null to it) }
            @Suppress("DEPRECATION")
            for (network in connectivity.allNetworks) connectivity.getLinkProperties(network)?.httpProxy?.let { add(network to it) }
        }
        // A PAC file is no proxy's address: Android reports it as its handler on `localhost`, whose connections for other
        // apps come into the tunnel under the handler's own UID (measurements 7.2); nor is a proxy on the loopback, which
        // never enters the tunnel. Only a direct proxy's host and port are Android's setting here.
        val direct = proxies.filter { (_, info) ->
            org.visadahyu.datapavan.network.proxy.AndroidProxy.engineLines(listOf(org.visadahyu.datapavan.network.dns.NetworkProxy.of(info))).isNotEmpty()
        }
        val android = org.visadahyu.datapavan.network.proxy.AndroidProxy.engineLines(
            proxies.map { (_, info) -> org.visadahyu.datapavan.network.dns.NetworkProxy.of(info) },
        )
        // With Private DNS strict, Android's resolver asks its provider over TLS: the network part sees no app's
        // lookups, and a messenger's hello no answer tied is no evidence of its proxy (ADR 0052, fix round's S-M3). Nor
        // does it see the names Android's resolver gives the setting's hosts, so it looks them up itself, through the
        // same encrypted way (the proxy record's unit B, M5); outside strict it never does, so no proxy's name goes out
        // in plain DNS.
        val strict = dnsState.value is PrivateDns.Strict
        val beneathNetwork = beneathForFacts()
        val (onLink, transport) = onLinkOf(beneathNetwork)
        val pacHandler = org.visadahyu.datapavan.network.proxy.PacHandler.uid(packageManager)
        // The tools whose own connections follow R10 (unit D, audit-D M3), the chain's tool at once: those the engine
        // counts as tools, and that no app's choice covers.
        val tools = org.visadahyu.datapavan.network.proxy.ProxyContext.state.value.carriers.keys + listOfNotNull(chainToolUid())
        // The setting's proxies by name, and the addresses this run last found for them, kept until the names change: a
        // first hand without them would leave, under strict DNS, a chosen app's flow to the setting read as its own.
        val named = direct.filter { (_, info) -> org.visadahyu.datapavan.network.dns.Exchanger.numeric(info.host.removePrefix("[").removeSuffix("]")) == null }
        val names = named.map { (_, info) -> "${info.host.lowercase()} ${info.port}" }.toSet()
        val known = settingAddresses?.takeIf { it.first == names }?.second
        if (known == null) settingAddresses = null
        val waiting = strict && names.isNotEmpty() && known == null
        val choice = org.visadahyu.datapavan.network.proxy.LoggedApps.of(this)
        // The tools the user chose to log (unit D, D7) wait as the apps do: for the tools read in this run, and under
        // strict Private DNS for the setting's addresses, which a tool's own proxy may be (audit-D m8).
        val handed = org.visadahyu.datapavan.network.proxy.LoggedApps.handed(
            choice.entries(), org.visadahyu.datapavan.network.proxy.LoggedApps.packages(packageManager), tools, pacHandler,
            ready = toolsRead && !waiting, before = choice.ended(),
            toolEntries = choice.entries(org.visadahyu.datapavan.network.proxy.LoggedApps.Kind.TOOL),
        )
        choice.drop(handed)
        org.visadahyu.datapavan.network.proxy.ProxyContext.publishReady(toolsRead && !waiting)
        val logged = handed.uids.toIntArray()
        val loggedTools = handed.tools.toIntArray()
        loggedHanded = logged
        toolsLoggedHanded = loggedTools
        toolsHanded = tools.sorted().toIntArray()
        proxiesHanded++
        // Android 17's local-network rule (W9, the threat model's fixes, M1; ADR 0034, point 5): where the permission
        // resolves, and while no proxy of Android's setting is in force, the network beneath's or the global one, as
        // Android 17 itself skips it then; with that network's DNS servers, whose port 53 it exempts.
        val beneath = beneathNetwork?.let { connectivity.getLinkProperties(it) }
        val localRule = localGrants.ruleOn() && connectivity.defaultProxy == null && beneath?.httpProxy == null
        val localDns = beneath?.dnsServers.orEmpty().joinToString("\n") { it.hostAddress.orEmpty().substringBefore('%') }
        val hand = { lines: List<String> ->
            Engine.nativeProxies(
                messengers.map { it.first }.toIntArray(),
                messengers.map { it.second }.toIntArray(),
                lines.distinct().joinToString("\n"),
                strict,
                onLink,
                transport,
                logged,
                tools.toIntArray(),
                pacHandler ?: -1,
                loggedTools,
                localRule,
                localDns,
            )
        }
        hand(android + known.orEmpty())
        publishProxyContext(pacHandler)
        val ticket = ++settingLookups
        if (!strict || named.isEmpty()) return
        val on = current
        lookUp {
            val resolved = named.flatMap { (network, info) ->
                try {
                    // Each network's proxy through that network; the global one through the network beneath.
                    ((network ?: on)?.getAllByName(info.host)?.toList() ?: emptyList()).map { "${it.hostAddress?.substringBefore('%')} ${info.port}" }
                } catch (e: java.net.UnknownHostException) {
                    emptyList()
                } catch (e: SecurityException) {
                    emptyList()
                }
            }
            if (resolved.isEmpty()) return@lookUp
            main.post {
                if (!active || ticket != settingLookups) return@post
                // The newest first, an earlier lookup's after: an app may still connect to an address it was given.
                val addresses = (resolved + known.orEmpty()).distinct().take(MAX_SETTING_ADDRESSES)
                settingAddresses = names to addresses
                // The apps the user chose, held back until now, are handed with them; else only the addresses are new.
                if (waiting) applyProxies() else hand(android + addresses)
            }
        }
    }

    /**
     * The UID of the chain's tool while the chain is on, from the chain's settings, as [applyChain] reads it. Main
     * thread.
     */
    private fun chainToolUid(): Int? {
        val settings = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        val name = settings.lastTool?.packageName?.takeIf { settings.on } ?: return null
        return try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(name, 0).uid
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** Counts the hand-overs of Android's setting, so that a lookup of its names that ends after a newer one is dropped. Main thread. */
    private var settingLookups = 0

    /**
     * What "Now" says of Android's own proxy settings and the PAC handler (the proxy record's unit B, B5 and B7), only
     * while the tunnel runs: then the process's default network is its own VPN, which has no proxy, so `defaultProxy`
     * is the whole phone's alone (measurements 7.1, point 1), and the network beneath's is read from its own link. That
     * holds because the VPN's link has no proxy: the network part calls no `setHttpProxy`, since the engine carries direct
     * apps through the network's own proxy itself (the proxy record's unit S2, ADR 0052 decision 11). [pacHandler] is the
     * PAC handler's UID where the caller read it already ([applyProxies]).
     */
    private fun publishProxyContext(pacHandler: Int? = org.visadahyu.datapavan.network.proxy.PacHandler.uid(packageManager)) {
        if (!active) return
        // Only once Android has made the tunnel this process's default network (review B-rest 1). The own network's
        // callback publishes again when it has.
        val global = readGlobalProxy() ?: return
        org.visadahyu.datapavan.network.proxy.ProxyContext.publish(
            org.visadahyu.datapavan.network.proxy.AndroidProxy.of(global.info, current?.let { connectivity.getLinkProperties(it) }?.httpProxy),
            pacHandler,
        )
    }

    /** Whether Android has made the tunnel this process's default network, so that [globalProxy] can be read. */
    private fun insideOwnTunnel(): Boolean {
        val own = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        return own?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    /** Android's global proxy as [readGlobalProxy] read it: [info], or null for none. */
    private class GlobalProxy(val info: android.net.ProxyInfo?)

    /**
     * Android's global proxy, the whole phone's (a device owner's, or one set by `adb` or by an app granted
     * `WRITE_SECURE_SETTINGS`), for "Now" and the resolver alike: `defaultProxy` while the tunnel is this process's
     * default network, which has no proxy of its own, so that only the whole phone's comes back (measurements 7.1, point
     * 1), told before and after the reading (the global proxy's review, note 3). Otherwise `defaultProxy` is the network
     * beneath's own and would read as the whole phone's (review B-rest 1): null, until the own network's callback reads
     * it again. Android's proxy broadcast tells each change of it.
     */
    private fun readGlobalProxy(): GlobalProxy? {
        if (!insideOwnTunnel()) return null
        val info = connectivity.defaultProxy
        return if (insideOwnTunnel()) GlobalProxy(info) else null
    }

    /** Android's global proxy for the resolver: [readGlobalProxy]'s, none while it cannot be told. */
    private fun globalProxy(): android.net.ProxyInfo? = readGlobalProxy()?.info

    /** Computes the circumvention tools' UIDs (the proxy record's unit B, B6) off the main thread, one at a time. */
    private val toolLookups = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "network-tools").apply { isDaemon = true }
    }

    /**
     * The tools' UIDs, by their signing keys, for "Now", the history and the engine, which never counts a tool among
     * the apps the user chose (the proxy record's unit C): handed again once read, and the chosen apps with them from
     * the first reading on ([toolsRead]). A late result after the tunnel stops, or of a run before, is dropped (review
     * C-rest 18).
     */
    private fun refreshTools() {
        val run = runs
        try {
            toolLookups.execute {
                val found = org.visadahyu.datapavan.network.chain.Tools.read(this)
                main.post {
                    if (!active || run != runs) return@post
                    org.visadahyu.datapavan.network.proxy.ProxyContext.publishTools(found.tools, found.carriers)
                    toolsReadings++
                    toolsReadChosen = found.chosen
                    toolsRead = true
                    applyProxies()
                    // A proxy on the phone at a tool's known port is named in "Now" once the tools are read (S2, m4).
                    if (found.ports != toolPorts) {
                        toolPorts = found.ports
                        if (beneathWhy == org.visadahyu.datapavan.network.dns.NetworkProxy.Why.LOOPBACK) recomputeResolverProxy()
                    }
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // The service is gone.
        }
    }

    /**
     * The prefixes of [network], the network beneath, and its transport's code (0 none, 1 Wi-Fi, 2 Ethernet, 3 cellular, 4
     * other), for the engine's "local" fact (the proxy record's unit B, R4) and Android 17's local set (W9, the threat
     * model's fixes, M1, E2 and K J-4): its link addresses' own prefixes, one `address length` a line, and its directly
     * connected routes (unicast, with no gateway), on every transport, one `address length route` a line. Never one of
     * length 0. The engine decides what each set takes: the record's leaves out a cellular network's routes, where a data
     * call is point to point and a modem may report its default route with no gateway (audit-B 1), and bounds the lengths;
     * Android 17's takes them as `android-17.0.0_r1` does, with no bound of length (core/net/src/local.rs).
     */
    private fun onLinkOf(network: Network?): Pair<String, Int> {
        network ?: return "" to 0
        val transport = transportOf(network)
        val properties = connectivity.getLinkProperties(network) ?: return "" to transport
        val line = { address: InetAddress, length: Int -> "${address.hostAddress?.substringBefore('%')} $length" }
        val addresses = properties.linkAddresses.filter { it.prefixLength > 0 }.map { line(it.address, it.prefixLength) }
        // A route's type is public from Android 13; below it every route with no gateway is taken, as the record took them.
        val routes = properties.routes.filter { route ->
            !route.hasGateway() && route.destination.prefixLength > 0 &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || route.type == RouteInfo.RTN_UNICAST)
        }.map { line(it.destination.address, it.destination.prefixLength) + " route" }
        return (addresses + routes).distinct().joinToString("\n") to transport
    }

    /**
     * The network beneath for the engine's local facts: the one followed ([current]), else, at a start before the network
     * callback's first answer, the active network while it is not a VPN, as it is before the tunnel is established (the
     * review's E6), so that the first hand carries the network's own prefixes; else none, which the engine reads as no
     * network told.
     */
    private fun beneathForFacts(): Network? = current ?: connectivity.activeNetwork?.takeIf { network ->
        connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true
    }

    /** The transport's code of [network]: 0 none known, 1 Wi-Fi, 2 Ethernet, 3 cellular, 4 other. */
    private fun transportOf(network: Network): Int {
        val capabilities = connectivity.getNetworkCapabilities(network)
        return when {
            capabilities == null -> 0
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 1
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 2
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 3
            else -> 4
        }
    }

    /**
     * The record's on-link prefixes of [network] as addresses and lengths, with the transport's code, for the network's
     * own proxy (S2): its link addresses' own prefixes, and on Wi-Fi and Ethernet its routes without a gateway too.
     */
    private fun prefixesOf(network: Network?): Pair<List<Pair<InetAddress, Int>>, Int> {
        network ?: return emptyList<Pair<InetAddress, Int>>() to 0
        val transport = transportOf(network)
        val properties = connectivity.getLinkProperties(network) ?: return emptyList<Pair<InetAddress, Int>>() to transport
        val prefixes = properties.linkAddresses.map { it.address to it.prefixLength } +
            if (transport == 1 || transport == 2) {
                properties.routes.filter { !it.hasGateway() && it.destination.prefixLength > 0 }
                    .map { it.destination.address to it.destination.prefixLength }
            } else {
                emptyList()
            }
        return prefixes.filter { (_, length) -> length > 0 } to transport
    }

    /**
     * Reads the resolver's proxy (ADR 0042, "Android's proxy"): the network beneath's own direct proxy where it has one,
     * else Android's global one where it is a direct one ([globalProxy]). A literal at once, a name through the network
     * beneath on [resolverProxyLookups], the global proxy's as the network's, whose answer counts only while it is the
     * latest recompute and the network's generation is unchanged. A proxy the same as the one held keeps it, with what
     * it remembers of a refusal; another one tells the exchanger, which drops the clients built for the one before. Any
     * thread: the network callbacks', the main one (Android's proxy broadcast, for the network's and the global one),
     * the dump's.
     */
    private fun recomputeResolverProxy() {
        val network = current
        val generation = networkGeneration
        val asked = synchronized(resolverProxyLock) { ++resolverProxyAsked }
        val properties = network?.let { connectivity.getLinkProperties(it) }
        if (network == null || properties == null) {
            return settleResolverProxy(asked, generation, null, emptyList(), org.visadahyu.datapavan.network.dns.NetworkProxy.Why.NONE)
        }
        val (setting, why) = org.visadahyu.datapavan.network.dns.NetworkProxy.choose(
            org.visadahyu.datapavan.network.dns.NetworkProxy.of(properties.httpProxy),
            org.visadahyu.datapavan.network.dns.NetworkProxy.of(globalProxy()),
            // While the sealed settings cannot be opened, nothing says that the switch is off.
            onlyOdoh = org.visadahyu.datapavan.network.dns.DnsSettings.of(this).onlyOdoh || settingsHeld,
        )
        // What the engine's proxy needs of the network (S2): its handle, its transport and on-link prefixes for the
        // local-network grant, and whether it has IPv6 (audit C2).
        val (prefixes, transport) = prefixesOf(network)
        val facts = org.visadahyu.datapavan.network.dns.NetworkProxy.Facts(
            network.networkHandle, transport, prefixes,
            ipv4 = org.visadahyu.datapavan.network.dns.NetworkProxy.ipv4(
                properties.linkAddresses.map { it.address },
                properties.routes.any { it.isDefaultRoute && it.destination.address is java.net.Inet4Address },
                xlat = (Build.VERSION.SDK_INT >= 30 && properties.nat64Prefix != null) || clatLink(properties.interfaceName),
            ),
            ipv6 = org.visadahyu.datapavan.network.dns.NetworkProxy.ipv6(
                properties.linkAddresses.map { it.address },
                properties.routes.any { it.isDefaultRoute && it.destination.address is java.net.Inet6Address },
            ),
        )
        if (setting == null) return settleResolverProxy(asked, generation, null, emptyList(), why, facts = facts)
        // The phone's own addresses on every network, beside every interface's read at settle time (the global proxy's
        // review, m2).
        @Suppress("DEPRECATION") // allNetworks: every network's addresses are the phone's own.
        val own = (connectivity.allNetworks.flatMap { connectivity.getLinkProperties(it)?.linkAddresses.orEmpty() } + properties.linkAddresses)
            .map { it.address }.toSet()
        val literal = org.visadahyu.datapavan.network.dns.Exchanger.numeric(org.visadahyu.datapavan.network.dns.NetworkProxy.bare(setting.host))
        if (literal != null) return settleResolverProxy(asked, generation, setting, listOf(literal), why, own, facts)
        // While the name is looked up: the switch's hold where the switch is on for this setting, and none of another
        // network's (S2's review, m2).
        val hold = org.visadahyu.datapavan.network.dns.NetworkProxy.hold(
            setting, why, facts, org.visadahyu.datapavan.network.proxy.ThroughProxy.of(this)::on,
        )
        synchronized(resolverProxyLock) {
            if (asked == resolverProxyAsked && generation == networkGeneration) beneathHand.settling(hold, facts.network)
        }
        lookUp {
            val found = try {
                network.getAllByName(setting.host).toList()
            } catch (e: java.net.UnknownHostException) {
                emptyList()
            } catch (e: SecurityException) {
                emptyList()
            }
            settleResolverProxy(asked, generation, setting, found, why, own, facts)
        }
    }

    /**
     * Keeps the proxy [recomputeResolverProxy] read, unless a newer recompute or another network came since, for the
     * resolver and the engine alike, so that they never disagree (S2's plan, section 2), by
     * [org.visadahyu.datapavan.network.dns.NetworkProxy.settle]: the engine takes the network's own proxy alone, with
     * [facts] of its network; Android 17's local-network grant is only advice in "Now" (S2's review, M2).
     */
    private fun settleResolverProxy(
        asked: Int,
        generation: Int,
        setting: org.visadahyu.datapavan.network.dns.NetworkProxy.Setting?,
        found: List<java.net.InetAddress>,
        why: org.visadahyu.datapavan.network.dns.NetworkProxy.Why,
        own: Set<java.net.InetAddress> = emptySet(),
        facts: org.visadahyu.datapavan.network.dns.NetworkProxy.Facts? = null,
    ) {
        // Read at each settle: the grant may come or go while the tunnel runs (section 6).
        val granted = localNetworkGranted()
        val through = org.visadahyu.datapavan.network.proxy.ThroughProxy.of(this)
        var key: String? = null
        val changed = synchronized(resolverProxyLock) {
            if (asked != resolverProxyAsked || generation != networkGeneration) return
            // The tunnel's own addresses as they are now, and every interface's (a hotspot's, USB tethering's, Wi-Fi
            // Direct's), beside the networks' link addresses read with the proxy.
            val tunnel = addresses.all.mapNotNull { org.visadahyu.datapavan.network.dns.Exchanger.numeric(it) }.toSet()
            val phone = if (setting == null) emptySet() else org.visadahyu.datapavan.network.dns.NetworkProxy.phoneAddresses()
            val settled = org.visadahyu.datapavan.network.dns.NetworkProxy.settle(
                setting, found, why, { it in own || it in tunnel || it in phone }, facts, granted, through::on,
            )
            val next = if (setting != null && settled.addresses.isNotEmpty()) {
                org.visadahyu.datapavan.network.dns.ResolverProxy(
                    generation,
                    setting,
                    settled.addresses,
                    global = why == org.visadahyu.datapavan.network.dns.NetworkProxy.Why.GLOBAL,
                )
            } else {
                null
            }
            resolverProxyWhy = settled.why
            beneathWhy = settled.engineWhy
            val ours = if (why == org.visadahyu.datapavan.network.dns.NetworkProxy.Why.NETWORK) found else emptyList()
            if (ours != beneathFound) {
                beneathFound = ours
                // A proxy at one of the tunnel's own addresses moves the tunnel to its other set, as a gateway there does.
                main.post { if (addressesNow() !== addresses) setUpAgain() }
            }
            // With no network beneath, the switch's hold stays until a network's own settle (S2's review, m2).
            if (facts == null) beneathHand.none() else beneathHand.settle(settled.engine)
            key = settled.key
            // For "Now"'s line (S2): a proxy on the phone itself at a port that a circumvention tool installed is known to
            // use (decision 3), which the chain carries apps through instead, from the tools this run read.
            val tool = if (settled.engineWhy == org.visadahyu.datapavan.network.dns.NetworkProxy.Why.LOOPBACK && setting != null) {
                toolPorts[setting.port]
            } else {
                null
            }
            org.visadahyu.datapavan.network.proxy.ProxyContext.publishBeneath(
                org.visadahyu.datapavan.network.proxy.ProxyContext.Beneath(
                    settled.engineWhy, settled.key, settled.always, settled.local, tool, settled.noGrant,
                ),
            )
            val held = resolverProxy
            // The same proxy, its addresses in whatever order, of the same setting, keeps what it learned of which way
            // comes first.
            val same = held != null && next != null && held.same(next)
            if (same || (held == null && next == null)) {
                false
            } else {
                resolverProxy = next
                true
            }
        }
        // The switch's choice for the setting found is kept as seen today, and a choice whose setting was not seen for
        // a while is forgotten (S2's review, m3).
        through.seen(key)
        if (changed) exchanger.proxyChanged()
    }

    /**
     * Whether Android runs 464XLAT's CLAT for the network of interface [name]: its stacked interface, `v4-` and the
     * base interface's name, as AOSP's ClatCoordinator names it, exists (S2's review, the engine's M1). For Android 10,
     * which gives no app the NAT64 prefix; later ones are read by it too.
     */
    private fun clatLink(name: String?): Boolean = name != null && try {
        java.net.NetworkInterface.getByName("v4-$name") != null
    } catch (e: java.net.SocketException) {
        false
    }

    /**
     * The circumvention tools installed by the port the tools' table knows each to listen at on the phone (W6's table;
     * the proxy record's unit S2, decision 3), as [refreshTools] last read them in this run: a port is only a hint, so
     * "Now" says no more than that. Read off the settle's lock (S2's review, m4).
     */
    @Volatile
    private var toolPorts: Map<Int, String> = emptyMap()

    /**
     * Whether Android lets the network part reach the local network (ADR 0034, decision 5): always before Android 17,
     * and for a target below 37, which holds the grant implicitly; else by `ACCESS_LOCAL_NETWORK`.
     */
    private fun localNetworkGranted(): Boolean = Build.VERSION.SDK_INT < 37 || applicationInfo.targetSdkVersion < 37 ||
        checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** The receiver of Android's proxy setting's changes, while the tunnel runs. */
    private var proxyChanges: android.content.BroadcastReceiver? = null

    /**
     * Follows Android's proxy setting while the tunnel runs (ADR 0052): the engine tells it from an app's own, and the
     * resolver reads its proxy again. Android sends the broadcast for a change of the global proxy (a device owner's, or
     * `settings put global http_proxy` by `adb` or an app granted `WRITE_SECURE_SETTINGS`) as for one of the default
     * network's own.
     */
    private fun followProxySetting() {
        if (proxyChanges != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                if (active) applyProxies()
                recomputeResolverProxy()
            }
        }
        // A protected broadcast that only the system sends.
        org.visadahyu.datapavan.safety.SystemBroadcasts.register(
            this, receiver, android.content.IntentFilter(android.net.Proxy.PROXY_CHANGE_ACTION),
        )
        proxyChanges = receiver
    }

    /**
     * Follows the apps installed, installed again, updated and removed while the tunnel runs (fix round, security
     * review M1): routes go by UID, and an app installed again (another build in place of the store's) has a new one,
     * so every route is handed to the engine again from the store and the chain's settings, which name apps by
     * package. Without this, such an app went its other way, directly perhaps, until the network part started again.
     */
    private fun followPackages() {
        if (packages != null || packagesOff) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                // Android 17's local-network grants are read again for the apps as they are now (M1).
                localGrants.forget()
                if (org.visadahyu.datapavan.network.activity.AccessChanges.gone(intent.action, intent.getBooleanExtra(Intent.EXTRA_REPLACING, false))) {
                    intent.data?.schemeSpecificPart?.let { accessChanges.forget(it) }
                }
                if (!active) return
                // An app's numbers go with the app.
                // Not at the first of an update's three broadcasts, which says that the old one goes: its app is there all the while.
                if (intent.action != Intent.ACTION_PACKAGE_REMOVED || !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) appsChanged = true
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED) org.visadahyu.datapavan.network.activity.BaselineStore.of(this@NetworkVpnService).settle()
                applyRoutes()
                // A tool installed anew has another UID.
                ownersTurn()
                if (debuggable) intent.data?.schemeSpecificPart?.let { debugPackagesHanded.merge(it, 1, Int::plus) }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        org.visadahyu.datapavan.safety.SystemBroadcasts.register(this, receiver, filter)
        packages = receiver
    }

    /**
     * Hears, while the tunnel runs, that an access changed which Android 10 lets no app read (ADR 0059, amended on 2026-12-27): an app's
     * history then says when. It wakes nothing: Android calls as a change is made.
     */
    private fun followAccess() {
        if (accessWatch != null || !org.visadahyu.datapavan.network.activity.AccessChanges.toldAt(android.os.Build.VERSION.SDK_INT)) return
        accessWatch = org.visadahyu.datapavan.audit.AccessWatch(this) { access, packageName -> accessChanges.heard(access, packageName, System.currentTimeMillis()) }
            .also { it.begin(org.visadahyu.datapavan.audit.UnreadOp.entries) }
    }

    /** What [followAccess] hears by, while the tunnel runs, and what it heard. */
    private var accessWatch: org.visadahyu.datapavan.audit.AccessWatch? = null
    private val accessChanges = org.visadahyu.datapavan.network.activity.AccessChanges.current

    /** The receiver of [followPackages], while the tunnel runs. */
    private var packages: android.content.BroadcastReceiver? = null

    /** What [followBlockingFiles] watches while the tunnel runs, and the token of the handover a change posted. */
    private var blockingFiles: List<android.os.FileObserver> = emptyList()
    private val blockingFilesChanged = Any()

    /**
     * Follows the files tracker blocking reads while the tunnel runs (W8, part 3a): the audit's scan of the apps' code
     * (`tracker-scan.tsv`), which decides the rows a code-dependent grade leaves to each app, and the data pack the user
     * imports, which holds the table. Both are written by the audit's process, to a file of their own then moved into
     * place: a change hands blocking over again once the writes settle, since a first scan saves every few apps.
     */
    private fun followBlockingFiles() {
        if (blockingFiles.isNotEmpty()) return
        val pack = java.io.File(noBackupFilesDir, PACK_DIRECTORY) // Stores: DATAPACK
        val watched = listOf(
            noBackupFilesDir to setOf(org.visadahyu.datapavan.network.blocking.ScanResults.FILE, PACK_DIRECTORY),
            pack to setOf("installed.pack", "installed.chain"),
        )
        blockingFiles = watched.filter { it.first.isDirectory }.map { (directory, names) ->
            val events = android.os.FileObserver.CLOSE_WRITE or android.os.FileObserver.MOVED_TO or
                android.os.FileObserver.DELETE or android.os.FileObserver.CREATE
            object : android.os.FileObserver(directory, events) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == null || path !in names) return
                    main.removeCallbacksAndMessages(blockingFilesChanged)
                    main.postDelayed(
                        {
                            if (!active) return@postDelayed
                            // The pack's folder made since the start, by the first import: followed from now on.
                            if (path == PACK_DIRECTORY && blockingFiles.size < watched.size) {
                                blockingFiles.forEach { it.stopWatching() }
                                blockingFiles = emptyList()
                                followBlockingFiles()
                            }
                            blocking.apply(full = true)
                        },
                        blockingFilesChanged, FILES_SETTLE_MS,
                    )
                }
            }.also { it.startWatching() }
        }
    }

    /** Debug builds: the receiver turned off through the dump (`packages-follow off`), for the check of the ask. */
    private var packagesOff = false

    /**
     * Hands the user's chain (W6) to the engine: the tool's proxy where it last answered, its password
     * where the tool takes one, the tool's UID, and the chained apps. It runs before any traffic, from
     * what the network part remembers, so that chained apps never go directly while the tool is looked for again;
     * a tool that is not there leaves them waiting, not going directly.
     */
    private fun applyChain() {
        ownersRules()
        val owners = org.visadahyu.datapavan.network.owner.Owners
        val settings = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        val remembered = settings.lastTool
        fun uidOf(packageName: String): Int? = try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(packageName, 0).uid
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        if (held) {
            // N5 (ADR 0047, decision 7): until onboarding's start step is passed, every installed app but Advanced's own
            // is held on the chain's held way, the one the profile's start uses while its tool is not found: no tool's
            // UID and a port nothing answers on, so that each flow is refused and none goes directly, whatever the
            // stores hold. Read before them: a wipe during the hold leaves a frozen copy of empty stores. Likewise while
            // the sealed settings cannot be opened, or were lost and the user has not read so (W9, part 3b).
            val held = HeldStart.heldUids(installedUids().asIterable(), android.os.Process.myUid())
            Engine.nativeChain(HELD_PROXY, HELD_PORT, null, null, NO_UID, held, udp = false, logDestinations = settings.logDestinationsInEffect)
            // A flow without a name is refused too, as ever while a chain sends any app, so that nothing is asked for it.
            owners.handed = org.visadahyu.datapavan.network.owner.OwnerStages.Unnamed.NOWHERE
            return
        }
        // C1 (W9, the threat model's fixes; its audit's J2 and J3): the remembered tool is handed only once a search in
        // this run confirmed that Android names it as its port's owner, and never while it is left out of the VPN, where
        // Android names no owner and the network screen says to take it back in ([ChainStart.handed]).
        val leftOut = remembered?.packageName?.let { it in leftOutTaken } == true
        val handed = org.visadahyu.datapavan.network.chain.ChainStart.handed(settings.on, remembered != null, toolConfirmed, leftOut)
        if (handed == org.visadahyu.datapavan.network.chain.ChainStart.Handed.HELD) {
            // Under ADR 0047's profile the tool is not kept, and is found again at each start (W9, part 1, the audit's
            // critical 1): until it is, the chosen apps are held, handed with a port nothing of the tool's answers on and
            // no credentials, so that none goes directly. A remembered tool not confirmed yet waits the same, and a search
            // is asked for; its own UID is handed meanwhile, so that its own connections go directly and are not held
            // until the search confirms it (the review's E4): the engine's check of each session's owner still refuses
            // any session to the held port.
            val held = ownersChained(if (settings.allApps) null else settings.apps.mapNotNull(::uidOf).toIntArray())
            val tool = org.visadahyu.datapavan.network.chain.ChainStart.heldTool(remembered?.packageName, ::uidOf)
            Engine.nativeChain(HELD_PROXY, HELD_PORT, null, null, tool, held, udp = false, logDestinations = settings.logDestinationsInEffect)
            if (remembered != null && !leftOut) main.post { if (active && !toolConfirmed) refreshChain() }
            return
        }
        if (handed == org.visadahyu.datapavan.network.chain.ChainStart.Handed.OFF || remembered == null) {
            Engine.nativeChain("", 0, null, null, 0, null, udp = false, logDestinations = false)
            owners.handed = org.visadahyu.datapavan.network.owner.OwnerStages.Unnamed.AS_BEFORE
            return
        }
        val known = try {
            org.visadahyu.datapavan.network.chain.Tools.table(this).find { it.packageName == remembered.packageName }
        } catch (e: java.io.IOException) {
            null
        }
        val password = settings.password().takeIf { known?.auth != "none" }
        val user = settings.user(remembered.packageName)
        val apps = ownersChained(if (settings.allApps) null else settings.apps.mapNotNull(::uidOf).toIntArray())
        Engine.nativeChain(
            remembered.host,
            remembered.port,
            user?.takeIf { password != null }?.toByteArray(),
            password?.takeIf { user != null }?.toByteArray(),
            // A tool no longer installed has no UID: no app is taken for it, and nothing goes directly.
            uidOf(remembered.packageName) ?: NO_UID,
            apps,
            udp = settings.carriesUdp(remembered),
            logDestinations = settings.logDestinationsInEffect,
        )
    }

    /**
     * The chain's apps as they are handed to the engine, with what it is to do with flows without a name once Android is no
     * longer asked, or soon is not ([org.visadahyu.datapavan.network.owner.OwnerStages.unnamed]; ADR 0066, decision 5).
     */
    private fun ownersChained(chosen: IntArray?): IntArray? {
        val owners = org.visadahyu.datapavan.network.owner.Owners
        val unnamed = owners.unnamed
        owners.handed = unnamed
        return org.visadahyu.datapavan.network.owner.OwnerStages.chained(chosen, unnamed, ::installedUids)
    }

    /**
     * What the user chose that needs a flow's app, and what the questions about the tool's port and the network part's own
     * address are told by, for [org.visadahyu.datapavan.network.owner.Owners] (ADR 0066): read as the engine is handed the
     * chain or the routes, never apart from it. Main thread only.
     */
    private fun ownersRules() {
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        val tool = chain.lastTool
        org.visadahyu.datapavan.network.owner.Owners.setting = org.visadahyu.datapavan.network.owner.Owners.Setting(
            rules = org.visadahyu.datapavan.network.owner.OwnerStages.Rules(
                tool = chain.on && (chain.allApps || chain.apps.isNotEmpty()),
                tunnel = routedByTunnel,
                blocking = org.visadahyu.datapavan.network.blocking.BlockingSettings.of(this).on,
                cut = org.visadahyu.datapavan.network.internet.InternetSettings.of(this).limits,
                // Android answers it only while the tunnel is up: before, as it last was.
                lockdown = vpnSettings()?.second ?: (TunnelState.known(this).second == true),
                udp = tool != null && chain.carriesUdp(tool),
            ),
            dns = setOf(InetAddress.getByName(addresses.dns4), InetAddress.getByName(addresses.dns6)),
            port = tool?.let { InetSocketAddress(InetAddress.getByName(it.host), it.port) },
            tool = tool?.packageName?.let { name ->
                try {
                    packageManager.getApplicationInfo(name, 0).uid
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            } ?: NO_OWNER,
            toolPackage = tool?.packageName,
        )
    }

    /** Whether any app is sent through a WireGuard configuration, as last handed to the engine. */
    private var routedByTunnel = false

    /**
     * The questions to Android came near another stage or to it, or the user is to be told
     * ([org.visadahyu.datapavan.network.owner.Owners.changed]): the tunnel and the engine are taken to where they are to be, and
     * the user is told once. Main thread only.
     */
    private fun ownersChanged() {
        if (!active) return
        val owners = org.visadahyu.datapavan.network.owner.Owners
        // What has no name goes through from now on, though an app's internet is cut: else no app would have any past the stop.
        if (owners.near && !owners.letThrough) applyInternet()
        ownersTurn()
        // The start's handover did not reach the engine: again, before the questions stop.
        if (owners.near && !owners.covered) blocking.apply(full = false)
        owners.news()?.let { Notices.show(this, Notices.Kind.OWNERS, true, words = org.visadahyu.datapavan.network.owner.OwnerWords.notice(this, it)) }
    }

    /**
     * What Android 10's stop asks of the tunnel and of the engine, done where it is not so already
     * ([org.visadahyu.datapavan.network.owner.OwnerStages.turn]; ADR 0066, decision 5): after every change of the rules, of the
     * tool or its UID, and of the stage; and once a minute from the user's being told on, since Android tells no app that
     * "Block connections without VPN" was turned on or off, under which the tool must be inside. Main thread only.
     */
    private fun ownersTurn() {
        if (!active || held) return
        ownersRules()
        val owners = org.visadahyu.datapavan.network.owner.Owners
        org.visadahyu.datapavan.network.owner.OwnerStages.turn(
            leaves = { owners.leaves },
            asked = { owners.asked },
            unnamed = { owners.unnamed },
            handed = { owners.handed },
            hand = ::ownersHand,
            setUp = ::ownersSetUp,
        )
        main.removeCallbacksAndMessages(ownersLook)
        if (owners.setting.rules.tool && (owners.near || owners.view.value?.warned == true)) {
            main.postDelayed(::ownersTurn, ownersLook, OWNERS_LOOK_MS)
        }
    }

    /**
     * Tells the engine what flows without a name do, by the chain it goes with. The tunnels' routes first, as at the screen's
     * own change ([onStartCommand]): this may run between that change and its command, and an app moved from the tool to a
     * configuration would else leave the chain's list with no route yet, and go directly in between.
     */
    private fun ownersHand() {
        applyTunnels()
        applyChain()
    }

    /** The token of [ownersTurn]'s look once a minute. */
    private val ownersLook = Any()

    /**
     * The one set-up of the tunnel that leaves the tool out for the stop, or takes it in again. The one that leaves it out waits
     * for a quiet moment ([lookForQuiet]), as a changed list of the apps left out does, while Android is still asked
     * ([org.visadahyu.datapavan.network.owner.OwnerStages.waits]); all else is made at once. A list of the user's that waits for the
     * next start waits on. Main thread only.
     */
    private fun ownersSetUp() {
        val waits = ownersWait()
        // One that is looked for already, for the user's list or for the routes, takes the tool out with it.
        if (waits && quiet == null) QuietMoment(since = SystemClock.elapsedRealtime()).let {
            quiet = it
            lookForQuiet(it, forRoutes = true)
        }
        if (!waits) setUpAgain(forRoutes = true)
    }

    /** Whether the tool's leaving the tunnel for Android 10's stop waits for a quiet moment. */
    private fun ownersWait(): Boolean {
        val owners = org.visadahyu.datapavan.network.owner.Owners
        return org.visadahyu.datapavan.network.owner.OwnerStages.waits(owners.leaves, owners.stage) && goesThroughAnother() != null
    }

    /** The app to be left out for the stop, by UID, as [wantedSetup] last took it. Main thread only. */
    private var leavesWanted = NO_OWNER

    /**
     * Whom the tunnel that runs was set up for, and whom it has left out for the stop, by its own list, [disallowed]. One the
     * user left out by their own choice is not out for the stop: the chain is held for it ([ChainStart.handed]).
     */
    private fun ownersAreSetUp(disallowed: List<String>) {
        val owners = org.visadahyu.datapavan.network.owner.Owners
        val tool = owners.setting.toolPackage
        owners.setUp(asked = leavesWanted, out = if (tool in disallowed && tool !in leftOutTaken) leavesWanted else NO_OWNER)
    }

    /**
     * The configurations set in the engine this run, each with what it was set from: its text's file as it stood
     * and its "Local network directly", so that a configuration that did not change is not opened again. Main
     * thread only; [close] forgets them, as stopping the engine forgets its tunnels.
     */
    private val tunnelsSet = mutableMapOf<Int, Pair<Long, Boolean>>()

    /** Whether a configuration waits for the phone's unlock, and the receiver that sets it then. */
    private var unlockWait: android.content.BroadcastReceiver? = null

    /**
     * How many times in a row a configuration could not be opened now (a Keystore error that is not a lost key, or a
     * file that could not be read), and the token of the next try ([TunnelStore.retryAfterMs], fix round, security
     * review m2). Main thread only.
     */
    private var reopenTries = 0
    private val reopen = Any()

    /** The routes last handed to the engine, by UID, for the debug builds' dump. Main thread only. */
    private var routesSet: List<Pair<Int, Int>> = emptyList()

    /**
     * Hands the engine the WireGuard configurations the network part keeps and each app's tunnel (W7, part 2), before
     * any traffic at a start, as the chain is, and again when the screen changes them: each configuration's text is
     * opened only to be set and zeroed at once; a configuration whose wrap cannot be opened, because its key is gone
     * or needs an unlocked phone, is not set, and its apps wait, routed to it, never going directly. The engine
     * keeps them for the engines to come while none runs; the default tunnel goes first.
     */
    private fun applyTunnels() {
        // N5 (ADR 0047, decision 7): while every app is held, no configuration is opened and no route handed, so that a
        // tunnelled app falls to the held chain too ([applyChain]); every installed app is named, and one installed
        // meanwhile is asked of the network part, which answers the held chain's way ([routeOfApp]).
        if (held) {
            // The hold first, so that no lookup Android names no app for goes another way between the two hand-overs
            // (ADR 0058, decision 1; the review of 2026-12-09, minor 8).
            handKnownApps(installedUids(), held = true)
            Engine.nativeTunnelRoutes(IntArray(0), IntArray(0), logDestinations = false)
            routesSet = emptyList()
            routesKnown = true
            return
        }
        // After a wipe while the tunnel runs, the engine keeps the configurations and routes it has until it stops
        // (Frozen; W9, part 1): the store is gone, and reading it would send their apps directly.
        if (Frozen.on) {
            // A run that began with a copy given back after the process died ([Carried]) has an engine with neither: each app is
            // routed to its configuration, which is not there, so that it waits, and never goes directly.
            if (!routesKnown) Frozen.routes?.let(::handRoutes) ?: holdEveryApp()
            return
        }
        val store = org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
        val state = try {
            store.state()
        } catch (e: Exception) {
            if (e !is IOException && e !is java.security.GeneralSecurityException) throw e
            // The engine keeps what it has, every route among it, and the store is read again shortly. At a start,
            // before any route was handed, nothing tells which apps go through a configuration: every app is held,
            // never sent directly, until the state opens (W7, part 2, fix round, the maintainer's decision on key B).
            Log.w(TAG, "The configurations' state could not be read", e)
            if (e is org.visadahyu.datapavan.network.tunnel.TunnelStore.StateLost) {
                // Lost for good, while the store held a configuration or a route: every app is held, also while
                // it runs, until the user chooses on the network screen, which one notification opens (the
                // maintainer's word of 2026-11-20). Trying again would not open it.
                holdEveryApp()
                Notices.show(this, Notices.Kind.LOST, true)
                return
            }
            if (!routesKnown) holdEveryApp()
            tryAgainLater(unavailable = true)
            return
        }
        Notices.show(this, Notices.Kind.LOST, false)
        for (gone in tunnelsSet.keys - state.order.toSet()) {
            Engine.nativeTunnelRemove(gone)
            tunnelsSet.remove(gone)
            tunnelsTaken.remove(gone)
        }
        var locked = false
        var unavailable = false
        for (slot in state.order) {
            val local = slot in state.local
            val stamp = store.stamp(slot) to local
            if (tunnelsSet[slot] == stamp) continue
            // Read before the text: one written meanwhile is not taken for this one.
            val mark = store.mark(slot)
            when (val opened = store.text(slot)) {
                is org.visadahyu.datapavan.network.tunnel.Opened.Plain -> try {
                    // Before the engine makes the tunnel, whose handshakes then all come after it.
                    val taken = org.visadahyu.datapavan.network.tunnel.PickedFiles.Taken(mark, android.os.SystemClock.elapsedRealtime())
                    val why = Engine.nativeTunnelSet(slot, opened.bytes, local)
                    if (why.isEmpty()) {
                        tunnelsSet[slot] = stamp
                        tunnelsTaken[slot] = taken
                    } else {
                        Log.w(TAG, "A configuration was refused: $why")
                    }
                } finally {
                    opened.bytes.fill(0)
                }
                org.visadahyu.datapavan.network.tunnel.Opened.Locked -> locked = true
                // Its apps wait, and it is tried again, a few times (m2).
                org.visadahyu.datapavan.network.tunnel.Opened.Unavailable -> unavailable = true
                // Its apps wait: the route stays, and the engine refuses their flows.
                org.visadahyu.datapavan.network.tunnel.Opened.Lost -> Log.w(TAG, "A configuration can no longer be opened")
            }
        }
        handRoutes(state)
        if (locked) waitForUnlock() else stopWaitingForUnlock()
        Notices.show(this, Notices.Kind.UNLOCK, locked)
        tryAgainLater(unavailable)
    }

    /** Hands the engine the order of the configurations and each app's, set or not, as [state] has them. */
    private fun handRoutes(state: org.visadahyu.datapavan.network.tunnel.TunnelStore.State) {
        // The user's default first, set or not: while it is not set, flows of no app and pings wait for it (m4).
        Engine.nativeTunnelOrder(state.order.toIntArray())
        val routes = org.visadahyu.datapavan.network.tunnel.Routes.forEngine(state.routes, leftOutTaken) { app ->
            try {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(app, 0).uid
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }
        // Debug builds: the routes part 1's check set through the dump's hook stay, now that the store's are handed
        // again on more occasions (a chain's change, an app installed); theirs win for their UIDs.
        val handed = (routes.toMap() + debugRoutes).toList()
        routedByTunnel = handed.isNotEmpty()
        ownersRules()
        Engine.nativeTunnelRoutes(
            handed.map { it.first }.toIntArray(),
            handed.map { it.second }.toIntArray(),
            logDestinations = org.visadahyu.datapavan.network.chain.ChainSettings.of(this).logDestinationsInEffect,
        )
        routesSet = handed
        routesKnown = true
        // Every installed app's UID, while any app is routed: one installed since is asked of the network part at its
        // first flow (routeOfApp), never sent on a default way before the network part says where (the maintainer,
        // 2026-11-20).
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        // While an app's internet is cut too: one installed again has a new UID, which no choice names yet (ADR 0067, decision 2 (b)).
        val limited = org.visadahyu.datapavan.network.internet.InternetSettings.of(this).choices().keys
        // And while new apps are limited: those last read, without the new ones that have not tried yet, so that whoever came since is asked about too (ADR 0070, decision 4).
        val new = newApps
        val known = if (state.routes.isEmpty() && !chain.on && limited.isEmpty() && new == null) null else {
            org.visadahyu.datapavan.network.internet.InternetByUid.known(new?.known() ?: installedUids(), limited, internetUids, ::uidOfApp)
        }
        handKnownApps(known, held = false)
    }

    /** How many apps' UIDs were last handed to the engine as known, or `none`, for the debug builds' dump. Main thread. */
    private var knownHanded = "none"

    /**
     * Hands the engine every installed app's UID, [uids], or none, and whether every app is held, which holds the lookups
     * Android names no app for too (ADR 0058, decision 1; [Engine.nativeKnownApps]), and notes it.
     */
    private fun handKnownApps(uids: IntArray?, held: Boolean) {
        Engine.nativeKnownApps(uids, held)
        knownHanded = (uids?.size?.toString() ?: "none") + if (held) " held" else ""
    }

    /** Every installed app's UID. */
    // Every app: Datapavan Advanced holds QUERY_ALL_PACKAGES, the audit's (ADR 0014), which this library's own manifest
    // does not name.
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    private fun installedUids(): IntArray {
        @Suppress("DEPRECATION")
        return packageManager.getInstalledApplications(0).map { it.uid }.distinct().toIntArray()
    }

    /**
     * Called by the engine, on a thread of its own, for a flow of the app [uid], which the network part did not name
     * when it last handed its routes over (an app installed since, as one installed again with a new UID): where the
     * store sends its packages, `tunnel N`, `tool` or `direct`, by the rules the routes are handed by; empty where the
     * network part cannot say, as while the state cannot be opened, and the engine then refuses the flow. The engine
     * waits for it at most three seconds (`ASK_BOUND`), so nothing here may wait on the main thread. An app's part in Android's SDK
     * Runtime goes the app's way.
     */
    @Suppress("unused")
    fun routeOfApp(uid: Int): String {
        // N5 (ADR 0047, decision 7): while every app is held, an app installed meanwhile is held on the chain's way too.
        if (held) return "tool"
        val app = org.visadahyu.datapavan.network.proxy.ProxyChoice.appOf(uid)
        val packages = packageManager.getPackagesForUid(app)?.sorted().orEmpty()
        when (newApps?.who(app)) {
            org.visadahyu.datapavan.network.internet.NewApps.Who.FIRST_TRY -> main.post { newAppTried(app, came = false) }
            // Refused until the apps are read again, which this brings about (ADR 0070, decision 4). A part of Android itself, which no package has, goes on to the rule for those.
            org.visadahyu.datapavan.network.internet.NewApps.Who.CAME_SINCE -> {
                main.post { newAppTried(app, came = true) }
                return ""
            }
            else -> Unit
        }
        // An app whose internet is cut, installed again since: refused, as where nothing can be said, until the choices are handed by its new UID,
        // which its install brings about (ADR 0067, decision 2 (b)). Once they are, the engine refuses it by them, its SDK Runtime with it, and only
        // while they do.
        if (app !in internetUids && org.visadahyu.datapavan.network.internet.InternetSettings.of(this).choices().keys.any { it in packages }) return ""
        // After a wipe while the tunnel runs, the routes as they were (Frozen; W9, part 1).
        val state = if (Frozen.on) Frozen.routes ?: return "" else try {
            org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this).state()
        } catch (e: IOException) {
            return ""
        } catch (e: java.security.GeneralSecurityException) {
            return ""
        }
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        if (packages.isEmpty()) return Frozen.routeWithNoPackage(app, routed = state.routes.isNotEmpty() || chain.on)
        return Frozen.routeOf(packages, state.routes, leftOutTaken, chain.on, chain.allApps, chain.apps, chain.lastTool?.packageName)
    }

    /** Whether this run handed the engine the routes from the store at least once. Main thread only. */
    private var routesKnown = false

    /**
     * Holds every installed app, routed to a tunnel no configuration has, so that its flows are refused and none goes
     * directly, with flows of no app and pings: while the store's state cannot be opened at a start, nothing tells
     * which apps go through a configuration. The store's routes replace these once it opens.
     */
    // Every app: Datapavan Advanced holds QUERY_ALL_PACKAGES, the audit's (ADR 0014), which this library's own manifest
    // does not name.
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    private fun holdEveryApp() {
        @Suppress("DEPRECATION")
        val uids = packageManager.getInstalledApplications(0).map { it.uid }.distinct()
        // An app installed meanwhile is asked of the network part, which cannot say: it is held too. The hold first, so
        // that no lookup Android names no app for goes another way before the routes (ADR 0058, decision 1).
        handKnownApps(uids.toIntArray(), held = true)
        Engine.nativeTunnelOrder(intArrayOf(HOLD_TUNNEL))
        Engine.nativeTunnelRoutes(uids.toIntArray(), IntArray(uids.size) { HOLD_TUNNEL }, logDestinations = false)
        routesSet = uids.map { it to HOLD_TUNNEL }
        Log.w(TAG, "Every app is held until the configurations' state opens")
    }

    /**
     * The log switch's effective value handed again, as ADR 0047's profile turned on or off (W9, part 3, the audit's
     * critical 1): the chain from its settings, as each change of an app's package hands it, and the tunnels' routes as
     * last handed from the store, with only the switch's value new; never the chain turned off, which would send the
     * chained apps out directly, and the routes that hold every app left as they are. Main thread only.
     */
    private fun rehandLogSwitch() {
        applyChain()
        if (!routesKnown) return
        val handed = routesSet
        Engine.nativeTunnelRoutes(
            handed.map { it.first }.toIntArray(),
            handed.map { it.second }.toIntArray(),
            logDestinations = org.visadahyu.datapavan.network.chain.ChainSettings.of(this).logDestinationsInEffect,
        )
    }

    /**
     * Onboarding's start step was passed, by "Start" or "Not now" ([handSetupDone]): a hold ends (N5, the maintainer's
     * decision of 2026-11-30, ADR 0047 decision 7), and every app's route is handed from the stores as at a normal start,
     * the tunnels' before the chain's; then, where the user left apps out, the tunnel is set up again without them, as
     * a change of the apps left out does, the routes first. Nothing where no hold runs, also while a wipe's frozen copy
     * runs a tunnel started normally. Main thread only.
     */
    private fun releaseHold() {
        if (!active || !HeldStart.releases(holding, org.visadahyu.datapavan.setup.Setup.done(this))) return
        holding = false
        heldState.value = false
        if (TunnelState.heldReturn) {
            TunnelState.heldReturn = false
            TunnelState.ran(this, isAlwaysOn, isLockdownEnabled)
        }
        takeLeftOut()
        applyRoutes()
        if (leftOutTaken.isNotEmpty()) setUpAgain()
        ownersTurn()
    }

    /**
     * The sealed settings opened at last, or their loss was read on the network screen (W9, part 3b; [handSettings]): the
     * hold for them ends once the engine holds the six stores as at a normal start ([SettingsHold.release]): the names'
     * setting, handed on the process's worker since it reads the data pack, and the network's proxy choice first, which
     * the run's start handed from the empty sections (W9 parts 3 and 3b's review, S2); then, unless N5's hold goes on,
     * every app's route, the tunnels', the chain's, the proxies' and blocking's, and the tunnel set up again where the
     * user left apps out, as [releaseHold] does. The settings held again (lost) hand the held routes at once. Nothing
     * while the tunnel is off, or where the hold did not change. Main thread only.
     */
    private fun followSettings() {
        if (!active || Frozen.on) return
        val now = SealedSettings.of(this).holds
        if (now == settingsHeld) return
        if (now) {
            settingsHeld = true
            retrySettingsLater()
            if (holding) return
            takeLeftOut()
            applyRoutes()
            if (leftOutTaken.isNotEmpty()) setUpAgain()
            return
        }
        main.removeCallbacksAndMessages(settingsRetry)
        settingsTries = 0
        if (settingsReleasing) return
        settingsReleasing = true
        val run = runs
        SettingsHold.release(
            handNames = { after ->
                org.visadahyu.datapavan.network.NetworkProcess.later {
                    try {
                        org.visadahyu.datapavan.network.dns.DnsSettings.apply(this)
                    } finally {
                        // The run that asked, still running, and the settings still open: else the next change decides.
                        main.post {
                            if (runs != run) return@post
                            settingsReleasing = false
                            if (!active || SealedSettings.of(this).holds) return@post
                            settingsHeld = false
                            after()
                        }
                    }
                }
            },
            handProxy = ::recomputeResolverProxy,
            n5Holding = { holding },
            handRoutes = {
                takeLeftOut()
                applyRoutes()
                if (leftOutTaken.isNotEmpty()) setUpAgain()
                ownersTurn()
            },
        )
    }

    /**
     * While the sealed settings cannot be opened now, the store is asked to open them after a pause that grows
     * ([org.visadahyu.datapavan.network.tunnel.TunnelStore.retryAfterMs]), then once a minute: the apps stay held
     * meanwhile, never sent directly. Nothing where they were lost: only the user's reading ends that hold. Main thread.
     */
    private fun retrySettingsLater() {
        main.removeCallbacksAndMessages(settingsRetry)
        if (SealedSettings.of(this).state != SealedSettings.State.CLOSED) return
        val wait = org.visadahyu.datapavan.network.tunnel.TunnelStore.retryAfterMs(settingsTries++) ?: SETTINGS_RETRY_MS
        main.postDelayed({
            if (!active) return@postDelayed
            val store = SealedSettings.of(this)
            // Off the main thread: the open uses the Keystore. The store tells the service once it opened.
            org.visadahyu.datapavan.network.NetworkProcess.later {
                if (store.open() == SealedSettings.State.CLOSED) mainThread.post { if (active && settingsHeld) retrySettingsLater() }
            }
        }, settingsRetry, wait)
    }

    /**
     * A configuration that could not be opened now is tried again after a pause that grows, a few times
     * ([org.visadahyu.datapavan.network.tunnel.TunnelStore.retryAfterMs]); then not until the next change, start or
     * unlock. Its apps wait meanwhile, never going directly.
     */
    private fun tryAgainLater(unavailable: Boolean) {
        main.removeCallbacksAndMessages(reopen)
        if (!unavailable) {
            reopenTries = 0
            return
        }
        val wait = org.visadahyu.datapavan.network.tunnel.TunnelStore.retryAfterMs(reopenTries++) ?: return
        main.postDelayed({ if (active) applyTunnels() }, reopen, wait)
    }

    /** A configuration whose key needs an unlocked phone waits for the unlock, and is set then. */
    private fun waitForUnlock() {
        if (unlockWait != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                unlocksSeen++
                if (active) afterUnlock(0)
            }
        }
        // Exported: the unlock is told by the keyguard in SystemUI's process, whose broadcast a receiver that is not
        // exported never gets, as the emulator showed (part 2's code waited forever); USER_PRESENT is a protected
        // broadcast, which no app can send.
        org.visadahyu.datapavan.safety.SystemBroadcasts.register(
            this, receiver, android.content.IntentFilter(Intent.ACTION_USER_PRESENT), exported = true,
        )
        unlockWait = receiver
    }

    private fun stopWaitingForUnlock() {
        unlockWait?.let { unregisterReceiver(it) }
        unlockWait = null
        main.removeCallbacksAndMessages(unlocking)
    }

    /**
     * The phone was unlocked: the configurations that waited for it are set. Android may tell the unlock a moment
     * before the Keystore lets a key that needs it be used, so a configuration still closed is tried again a few
     * times, after 1, 2, 4 and 8 s.
     */
    private fun afterUnlock(attempt: Int) {
        applyTunnels()
        if (unlockWait == null) return
        val wait = UNLOCK_RETRIES_MS.getOrNull(attempt) ?: return
        main.postDelayed({ if (active) afterUnlock(attempt + 1) }, unlocking, wait)
    }

    /** The token of [afterUnlock]'s tries, and how many unlocks this run saw, for the dump. Main thread only. */
    private val unlocking = Any()
    private var unlocksSeen = 0

    /**
     * Looks for the tool again off the main thread, and applies the chain again where its proxy moved. While the chosen
     * apps are held for a tool not found (under the profile at a start, or a tool that starts after an always-on tunnel),
     * it looks again after [CHAIN_RETRIES_MS] and at each change of the network beneath ([chainHeld]), so that the apps
     * are not left with no connectivity until the network screen opens (W9, part 1, review N4).
     */
    private fun refreshChain() {
        if (!org.visadahyu.datapavan.network.chain.ChainSettings.of(this).on) return
        if (!chainSearching.compareAndSet(false, true)) {
            // One runs: it searches once more when it ends, for what changed meanwhile (the VPN connected, C1).
            chainAgain.set(true)
            return
        }
        Thread {
            try {
                // The service searches only while its VPN runs: only a tool whose port's owner Android named is used (C1,
                // the audit's J3), and nothing is written to a port held by another app, or by none Android can name.
                val search = org.visadahyu.datapavan.network.chain.Tools.search(this, "service", requireOwner = true)
                val found = org.visadahyu.datapavan.network.chain.ChainStart.usable(
                    (search as? org.visadahyu.datapavan.network.chain.ToolSearch.Answering)?.found,
                    vpnUp = true,
                )
                val settings = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
                if (found != null) {
                    val before = settings.lastTool
                    settings.remember(found)
                    // On the main thread, behind any change the screen sent, the tunnels' routes first (M2). The first
                    // confirmation of this run hands the tool the start held back.
                    main.post {
                        if (!active) return@post
                        val first = !toolConfirmed
                        toolConfirmed = true
                        if (settings.lastTool != before) applyRoutes() else if (first) applyChain()
                        // Another tool than the one left out for the stop would have its own connections sent back to it.
                        ownersTurn()
                    }
                }
                main.post { if (active) searchChainLater(held = settings.on && (settings.lastTool == null || !toolConfirmed)) }
            } finally {
                chainSearching.set(false)
                if (chainAgain.getAndSet(false)) main.post { if (active) refreshChain() }
            }
        }.apply { name = "network-chain" }.start()
    }

    /**
     * Whether a search in this run confirmed that Android names the remembered tool as its port's owner (C1): until then
     * the chain is held ([applyChain]). Main thread; false at each start.
     */
    private var toolConfirmed = false

    /** When the engine's last refusal of the tool's port woke a search ([toolRefused]), on the boot clock. Main thread. */
    private var refusedSearchAt = 0L

    /**
     * Called by the engine, from its thread, when it closed a connection to the tool's proxy before its first byte because
     * Android did not name the tool as the port's owner (C1): another app took the port ([stranger]), or the tool left the
     * VPN. The chained apps wait, each session refused; a search, at most one each [REFUSED_SEARCH_MS], finds the tool
     * where it listens now. Another app's is noted for the chain section's line ([portStranger], the review's E9). Returns
     * at once. Kept in release builds by network/proguard-rules.pro, which the release gate checks against lib.rs.
     */
    @Suppress("unused")
    fun toolRefused(stranger: Boolean) {
        main.post {
            if (!active) return@post
            if (stranger) strangerState.value = true
            org.visadahyu.datapavan.network.owner.Owners.portRefused()
            val now = android.os.SystemClock.elapsedRealtime()
            if (refusedSearchAt != 0L && now - refusedSearchAt < REFUSED_SEARCH_MS) return@post
            refusedSearchAt = now
            refreshChain()
        }
    }

    /** Main thread: the next search while the chosen apps are held, with back-off; none once the tool answers. */
    private fun searchChainLater(held: Boolean) {
        main.removeCallbacksAndMessages(chainSearch)
        if (!held) {
            chainTries = 0
            return
        }
        val wait = CHAIN_RETRIES_MS.getOrElse(chainTries) { CHAIN_RETRIES_MS.last() }
        chainTries++
        main.postDelayed({ if (active) refreshChain() }, chainSearch, wait)
    }

    /** Main thread: the network beneath changed; while the chosen apps are held, the tool is looked for at once. */
    private fun chainHeld() {
        if (!active || chainTries == 0) return
        chainTries = 0
        main.removeCallbacksAndMessages(chainSearch)
        refreshChain()
    }

    /** The token of the chain's searches while held, how many ran since the tool last answered, and whether one runs. */
    private val chainSearch = Any()
    private var chainTries = 0
    private val chainSearching = java.util.concurrent.atomic.AtomicBoolean(false)
    private val chainAgain = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun start(intent: Intent?) {
        if (active) return
        val begun = org.visadahyu.datapavan.network.outside.Outside.starting(this, LeftOut.of(this).apps.isNotEmpty())
        // Before the first question to Android, which the engine's first flow asks (ADR 0066); and before this run clears
        // that Android's VPN slot was taken from the last one.
        val taken = SealedSettings.of(this).state == SealedSettings.State.OPEN && TunnelState.slotTaken(this)
        // Android's always-on VPN, set when this last ran too, had no other VPN before it since Android's start.
        val alwaysOn = !HeldStart.byUser(intent?.action) && TunnelState.known(this).first == true
        // N5, the maintainer's decision of 2026-11-30 (ADR 0047, decision 7): a start the user did not make before
        // onboarding is done, as Android's always-on VPN after a wipe, holds every app, decided before anything is handed
        // to the engine or the tunnel is established, so that no formerly chained app's first packet goes out directly.
        holding = HeldStart.holds(HeldStart.byUser(intent?.action), org.visadahyu.datapavan.setup.Setup.done(this), Frozen.on)
        // Before the count of the questions begins, which writes: a return after a wipe leaves no file (CI run 51223469132).
        TunnelState.heldReturn = holding && returning
        org.visadahyu.datapavan.network.owner.Owners.changed = { main.post(::ownersChanged) }
        org.visadahyu.datapavan.network.owner.Owners.begin(this, taken, alwaysOn)
        // C1: no tool is handed at a start before a search of this run confirmed its port's owner.
        toolConfirmed = false
        refusedSearchAt = 0L
        onlyApps =intent?.getStringExtra(EXTRA_ONLY_APPS)?.takeIf { debuggable }?.split(',')?.filter { it.isNotBlank() }
        // The sealed settings likewise (W9, part 3b), opened at the process's start: while they cannot be opened, or were
        // lost and the user has not read so, every app is held, never read as unchained. A wipe's frozen copy runs on
        // what the stores held before it, and holds nothing for them.
        settingsHeld = !Frozen.on && SealedSettings.of(this).holds
        settingsTries = 0
        if (settingsHeld) retrySettingsLater()
        takeLeftOut()
        // The chain before the engine, so that a chained app's first packet goes through the tool (W6,
        // ADR 0044, unit 12b), and before the tunnel too: from establish() on the apps' packets wait in
        // it until the engine reads them, and setting the chain reads the network part's settings and the tool table
        // and may use the Keystore. It needs no tunnel: with no engine running, the network part's native side keeps
        // the chain, nativeChain says false, which applyChain does not read, and the first engine starts
        // with it. The screen shows the chain's settings and whether the tunnel runs, neither of which
        // this changes. A start that fails, at establish() or after, stops, which forgets the chain.
        // The apps' internet before all of them (ADR 0067, decision 2 (f)): a cut app's first packet is refused.
        applyInternet()
        applyChain()
        // The WireGuard configurations and their apps' routes likewise (W7, part 2): a tunnelled app's first packet
        // goes through its tunnel, or waits for it, and never directly. A photo of a QR code a crash left goes too.
        org.visadahyu.datapavan.network.tunnel.qr.Capture.deleteLeftovers(this, keep = MainActivity.pendingCapture)
        applyTunnels()
        // The messengers' apps and Android's proxy setting likewise (W8, part 2a): a messenger's first flow is read
        // for its proxy.
        applyProxies()
        // Tracker blocking's table and setting (W8, part 3a), off the main thread, since they read the data pack, the
        // apps and the audit's scan: the engine's first flows may come before them, and are then not blocked; the
        // library keeps the setting for the engine that starts.
        blocking.apply(full = true, fresh = true)
        followInstalls()
        val established = establish(wantedSetup())
        // null: the user's consent is missing or was withdrawn.
        if (established == null || !startEngine(established)) {
            if (Return.tellsFailure(returning, HeldStart.byUser(intent?.action))) Return.failed(this, slotGone = established == null && slotGone)
            stop()
            return
        }
        countersSince = SystemClock.elapsedRealtime()
        upSince = countersSince
        active = true
        org.visadahyu.datapavan.network.activity.TriedPlaces.current.begin()
        state.value = true
        org.visadahyu.datapavan.network.outside.Outside
            .started(this, begun, leftOutside, Stretches.began(System.currentTimeMillis(), SystemClock.elapsedRealtime()))
        // Once the tunnel is up Android has bound the service as a VPN's, so that the return's own binding goes. The notice shown
        // before a return goes with [keepProcess]; the row ends after a longer while.
        if (returning) Return.release(this) else Notices.show(this, Notices.Kind.STOPPED, false)
        main.postDelayed({
            TunnelState.ranSound(this)
            Carried.ranSound()
        }, soundCheck, Return.SOUND_MS)
        lookAtHalves()
        askOwnFilterLater()
        Carried.begin(this, goesOn = returning)
        carryAgain()
        keepProcess()
        heldState.value = holding
        // Android's always-on VPN and lockdown, which it answers to the VPN's own app while its tunnel is established
        // (W9, part 2): for the checklist, the tile's Off under lockdown and "Off until you turn it on".
        TunnelState.ran(this, isAlwaysOn, isLockdownEnabled)
        live = this
        // Whether Android blocks connections without a VPN is known for sure from now on, which decides whether the tool may
        // be left out (ADR 0066, decision 5).
        ownersTurn()
        summary.start()
        org.visadahyu.datapavan.network.widget.Widget.start(this)
        events.start()
        val watch = org.visadahyu.datapavan.network.sensors.SensorWatch(
            SensorSpike.phone(org.visadahyu.datapavan.network.sensors.AndroidPhone(this)), pieces = SensorSpike.pieces(),
            // Only once the log has worked it out: the summary's own reading at the screen's coming on may be before that.
            outside = { more ->
                summary.again()
                events.unlocked(more)
            },
        )
        DayMarks.current.begin()
        val states = org.visadahyu.datapavan.network.activity.StateTracker(this, watch, DayMarks.current) {
            // Each reading, some seconds apart while anything goes on: a clock that was set is seen soon.
            org.visadahyu.datapavan.network.activity.TriedPlaces.current.look()
            Engine.nativeStates(it)
        }
        tracker = states
        // The sensors first, so that they follow the tracker's first reading, which goes back to the phone's start.
        sensors = watch.also { it.start(states) }
        besideLog = HeldTogether(listOf(watch.rows, DayMarks.current)).also { ConnectionLog.of(this).beside = it }
        states.start()
        // Read again now that the tunnel is the process's default network: Android's own setting for "Now".
        publishProxyContext()
        refreshTools()
        followPackages()
        followAccess()
        followProxySetting()
        followBlockingFiles()
        refreshChain()
        ConnectionLog.of(this).expire()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val handler = Handler(Looper.getMainLooper())
        // The network part is inside its own tunnel, so its default network is its own VPN. From Android 12 the
        // best-matching callback follows the network beneath; before, requestNetwork does, with
        // CHANGE_NETWORK_STATE, and brings up no other network when the current one matches (ADR 0034).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            connectivity.registerBestMatchingNetworkCallback(request, network, handler)
        } else {
            connectivity.requestNetwork(request, network, handler)
        }
        connectivity.registerDefaultNetworkCallback(ownNetwork, handler)
        followPrivateDns(handler)
    }

    /**
     * Has Android make the process again if it dies ([Return.keep]), asked again where it is refused, while the tunnel runs. Only
     * then does the notice go that a return left: until then nothing would say that the tunnel is off, should it die now.
     */
    private fun keepProcess() {
        if (!Return.keep(this)) {
            main.postDelayed(::keepProcess, soundCheck, Return.UP_MS)
        } else if (returning) {
            main.postDelayed({ Notices.show(this, Notices.Kind.STOPPED, false) }, soundCheck, Return.back())
        }
    }

    /** Has the job of [Carried] made anew at a time drawn at random, again and again, while the tunnel runs. */
    private fun carryAgain() {
        main.postDelayed({
            NetworkProcess.later { Carried.again(this) }
            carryAgain()
        }, carrying, Carried.nextMs())
    }

    private val carrying = Any()

    /**
     * Sets the tunnel up again for what changed, its addresses or the apps left out, and only for that: **each time there
     * is a moment in which Android lets the apps inside go out directly**, a chained app's connections, datagrams and
     * lookups included, and no call or order of calls closes it (ADR 0044, amended on 2026-12-22; 57 to 309 ms for another
     * list of apps, up to 94 ms with the list kept, on the emulators of Android 10 to 16). It is made as short as it can be:
     * the new tunnel is established while the old engine still runs on the old one. For another list of apps,
     * `Vpn.establish` registers a new VPN network, whose rules wait for the network stack's answer, while the old one's go
     * at once (AOSP, `startNewNetworkAgent`); with the list kept, it keeps the VPN network and updates it in place
     * (`updateLinkPropertiesInPlaceIfPossible`), and takes the old interface down before the new one has its routes.
     *
     * Then the old engine stops, closing the old tunnel, and one starts on the new tunnel. When the apps left out change,
     * the connections the engine accepted keep the old VPN network's mark, so they would route nowhere once it goes; reset
     * at once by the new engine, the apps open new ones. When the addresses differ, for an address clash (ADR 0041) or the
     * debug `addresses-force`, the apps' connections are bound to the old addresses and cannot go on, nor the engine's
     * listeners and rewriting. The old engine hands the new one, before its first packet, its chain as the network part
     * last set it, the network's resolver, its stand-ins, names and counters (`Engine::hand_over`, re-review of unit 12,
     * major 1), so that a chained app's packets go its way from the new tunnel's first on; its flows begin anew. Where
     * neither differs, as for the routes alone ([TunnelRoutes]) and the debug `setup-again` ([TunnelSetup.canSwap]), the running
     * engine takes the new tunnel and keeps everything, its connections, mappings, ping sockets, chain and counters among them, and
     * closes the old tunnel a second after it has read what was still queued there ([swapTunnel], ADR 0044, unit 12b).
     *
     * **What that way still cuts:** the TCP connections in which an app sends just then. Its segment leaves on the network beneath,
     * with the tunnel's address as its source, and a reset from there ends the connection. The emulators' router answers every such
     * segment (30 of 30 on Android 12 in run 51343215397); how often a real network does is not measured.
     *
     * Until 2026-12-23 it cut all of them at times, the idle ones too, by our own doing: the engine closed the old tunnel at once,
     * the kernel then took its IPv4 address away, and netd destroyed the TCP sockets on that address, since it did not have the new
     * interface in the VPN's network yet (`Loop::take_tunnel` in the engine). IPv6's address goes as Android itself takes the old
     * interface down, so that a connection over IPv6 can still end so, by a race inside Android. From android-16.0.0_r4 on nothing is
     * destroyed by either way, since the network keeps its addresses (ADR 0044, "What netd does").
     *
     * An app's UDP sockets live on, less what they send in that moment.
     *
     * Either way nothing is set on the engine again after, so that no chain read from older settings
     * replaces a newer one. Android leaves the network callbacks as they are, so they are not registered
     * again.
     *
     * Where nothing of the setup would change, none is made ([TunnelSetup.changesNothing]); [evenUnchanged] is the
     * debug builds' `setup-again`, and [forRoutes] says that it is asked for the routes alone ([wholeRoutesLater]).
     */
    private fun setUpAgain(evenUnchanged: Boolean = false, forRoutes: Boolean = false) {
        if (!active) return
        // A setup takes the user's list as it stands, one moment for both, but where it is made for the routes alone.
        val another = LeftOutTurn.takes(LeftOut.of(this).apps != leftOutTaken, forRoutes)
        if (another) {
            takeLeftOut()
            applyRoutes()
        }
        val before = setup
        val wanted = wantedSetup()
        if (!evenUnchanged && TunnelSetup.changesNothing(before, wanted, forRoutes)) {
            setupsSkipped++
            Log.i(TAG, "Not set up again: the tunnel has these addresses and these apps already")
            // The tool may be out by the user's own choice already.
            ownersAreSetUp(wanted.disallowedApps)
            return
        }
        // Made for another reason, a setup takes the narrowest MTU met since the last one too.
        mtu = TunnelMtu.atSetup(mtu, TunnelState.narrowestMtu(this))
        gaps.begin(
            when {
                before?.addresses != wanted.addresses -> Stretches.Why.ADDRESSES
                another -> Stretches.Why.LIST
                else -> Stretches.Why.SET_UP
            },
        )
        // Another list of apps left out, a hold's end among its reasons: what each moves outside is counted from here on.
        val lists = before?.disallowedApps != wanted.disallowedApps
        val begun = org.visadahyu.datapavan.network.outside.Outside.changing(this, another = lists)
        try {
            setUpAs(before, wanted)
        } finally {
            gaps.made()
        }
        if (lists && active) org.visadahyu.datapavan.network.outside.Outside.changed(this, begun, leftOutside)
    }

    /** [setUpAgain]'s own work: the tunnel established as [wanted], in place of the one set up as [before]. */
    private fun setUpAs(before: TunnelSetup?, wanted: TunnelSetup) {
        var kept = false
        try {
            kept = setUpInPlace(before, wanted)
        } finally {
            // An engine that took the new tunnel hands the apps their downloads again by itself, once the routes are there.
            if (!kept) Engine.nativeLetGo()
        }
    }

    /** [setUpAs]'s own work; whether the running engine took the new tunnel. */
    private fun setUpInPlace(before: TunnelSetup?, wanted: TunnelSetup): Boolean {
        val established = establish(wanted)
        if (established == null) {
            stop()
            return false
        }
        // The same VPN network and addresses: the running engine takes the new tunnel and keeps its flows.
        // Otherwise, or when a swap failed, nativeStart stops the engine that runs, which closes the old
        // tunnel and hands over what it carries, before it starts anew.
        val after = setup
        val sameNetwork = after != null && TunnelSetup.canSwap(before, after)
        val kept = sameNetwork && swapTunnel(established)
        if (!kept && !startEngine(established)) {
            stop()
            return false
        }
        lookAtHalves()
        if (kept) setupsKept++ else setupsAnew++
        // Which way a setup went is what a stalled connection after it first asks (ADR 0044, unit 12b).
        Log.i(
            TAG,
            when {
                kept -> "Set up again: the running engine took the new tunnel"
                sameNetwork -> "Set up again: the engine refused the new tunnel, a new engine took it"
                else -> "Set up again: another VPN network or other addresses, a new engine took it"
            },
        )
        return kept
    }

    /**
     * Has the engine hand the apps nothing more of what they download before Android is asked for a tunnel in the place of this one:
     * for a moment there is none then, and what the engine's sockets send toward the apps would leave on the network beneath
     * (ADR 0044). Waits a tenth of a second at the most, for the apps' kernels to have what is on its way.
     */
    private fun holdDownloads() {
        val since = SystemClock.elapsedRealtime()
        val still = Engine.nativeHold()
        Log.i(TAG, "Downloads held after ${SystemClock.elapsedRealtime() - since} ms, ${if (still) "nothing" else "something still"} on its way")
    }

    /** Watches each setup again for "Now" ([Stretches]): how long the apps inside were without the tunnel. */
    private val gaps = GapThread(::insideTunnel, { GapWatch.Moment(SystemClock.uptimeMillis(), SystemClock.elapsedRealtime()) }, { why, since, most -> Stretches.unseen(why, byTheClock(since), most) }) { why, since, lasted ->
        Stretches.gap(why, byTheClock(since), lasted)
    }

    /** A moment of the time since the phone started, by its clock. */
    private fun byTheClock(since: Long): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime() + since

    /**
     * Whether a new socket of an app inside gets the tunnel's address now, as any of them could see it: one of the network
     * part's own goes in the tunnel as theirs do. False where it gets another address, or no way out. It is connected where
     * nothing is ([TunnelMtu.towardV4]), which sends nothing.
     */
    private fun insideTunnel(): Boolean {
        val socket = try {
            Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_UDP)
        } catch (e: ErrnoException) {
            // No socket says nothing of the tunnel.
            return true
        }
        return try {
            Os.connect(socket, TunnelMtu.towardV4(Random.Default), TunnelMtu.PORT)
            (Os.getsockname(socket) as? InetSocketAddress)?.address?.hostAddress in TUNNEL_ADDRESSES
        } catch (e: ErrnoException) {
            false
        } catch (e: IOException) {
            false
        } finally {
            try {
                Os.close(socket)
            } catch (e: ErrnoException) {
                Log.w(TAG, "The gap's socket did not close", e)
            }
        }
    }

    /**
     * Hands the running engine [tunnel], set up again on the same VPN network with the same addresses, in
     * place of the one it reads ([Engine.nativeSwapTunnel]); whether it took it. The engine's read buffer, sized from the
     * first tunnel's MTU and never below 1,500 bytes, holds the new tunnel's packets too, since the
     * tunnel's MTU never goes above 1,500 ([TunnelMtu]). The engine takes a duplicate of the descriptor,
     * so that this one stays for [startEngine] when no engine runs or it could not take it; once it has
     * taken it, this one is closed, and the engine's keeps the tunnel up.
     */
    private fun swapTunnel(tunnel: ParcelFileDescriptor): Boolean {
        val duplicate = try {
            tunnel.dup()
        } catch (e: IOException) {
            Log.w(TAG, "The new tunnel's descriptor could not be duplicated", e)
            return false
        }
        if (!Engine.nativeSwapTunnel(duplicate.detachFd())) return false
        try {
            tunnel.close()
        } catch (e: IOException) {
            Log.w(TAG, "The new tunnel's own descriptor did not close", e)
        }
        return true
    }

    /**
     * What a tunnel set up now would have: the addresses for the networks beneath, and the apps. The apps the user
     * left out go to the internet directly, and Android does not give them the VPN as their network (ADR 0041).
     * Android allows either a list of apps inside or one of apps outside, so the end-to-end test's list of its own apps
     * (debug builds only) replaces theirs. While every app is held (N5, ADR 0047 decision 7), none is left out, so that
     * none goes directly; the hold's release sets the tunnel up again with them.
     */
    private fun wantedSetup(): TunnelSetup {
        val only = onlyApps.orEmpty()
        val owners = org.visadahyu.datapavan.network.owner.Owners
        leavesWanted = if (held) NO_OWNER else owners.leaves
        return TunnelSetup(
            addresses = addressesNow(),
            allowedApps = if (only.isEmpty()) emptyList() else (only + packageName).distinct().sorted(),
            // The user's tool too, just before and while Android is no longer asked whose a flow is (ADR 0066, decision 5): its
            // connections would come back into it without a name. The next start of the phone has it in again. By the rules the
            // engine's chain was last handed by, never newer ones: it must know first ([ownersTurn]).
            disallowedApps = if (only.isNotEmpty()) {
                emptyList()
            } else {
                org.visadahyu.datapavan.network.owner.OwnerStages.leftOut(held, leftOutTaken, owners.setting.toolPackage.takeIf { leavesWanted != NO_OWNER })
                    .sorted()
            },
            wholeRoutes = mayBeWhole(),
        )
    }

    /** Whether a tunnel set up now has whole routes ([TunnelRoutes.whole]). */
    private fun mayBeWhole(): Boolean = TunnelRoutes.whole(
        sdk = Build.VERSION.SDK_INT,
        had = setup?.wholeRoutes == true || installTold,
        sinceInstall = sinceInstall(),
        up = if (active) SystemClock.elapsedRealtime() - upSince else 0,
        coming = update.left,
        told = tellingMs,
    )

    private val halvesLook = Any()

    /** Android's own alarm for the next look, which also comes while the phone sleeps: some after an update, none else. */
    private val lookAsk by lazy {
        android.app.PendingIntent.getBroadcast(this, 0, Intent(this, LookAtHalves::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * That alarm. A broadcast, not a start of the service: Android holds the phone awake until an alarm's broadcast is over
     * (`AlarmManagerService`'s `DeliveryTracker`, read in Android 10 and 16), which is made to last for as long as a quiet moment takes ([AWAKE_MS]); on a phone that
     * sleeps on, the looks would stand still, though nothing is quieter. Not exported. An alarm of a tunnel that is gone does nothing.
     */
    class LookAtHalves : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            val service = instance?.takeIf { it.active } ?: return
            val pending = goAsync()
            service.wholeRoutesLater()
            mainThread.postDelayed(pending::finish, AWAKE_MS)
        }
    }

    /**
     * After each setup, and each look: sets the next one, or takes it away ([TunnelRoutes.nextLook]). The alarm is for a phone that
     * sleeps, and Android may bring it minutes late on one that is awake too, by some three on Android 14 in run 51343215397: there the
     * main thread's own clock brings the first look on time, which stands still only in sleep.
     */
    private fun lookAtHalves() {
        main.removeCallbacksAndMessages(halvesLook)
        val alarms = getSystemService(android.app.AlarmManager::class.java) ?: return
        if (setup?.wholeRoutes != false) {
            wholeSince = null
            wholeMay = null
            alarms.cancel(lookAsk)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val most = TunnelRoutes.most(routed = goesThroughAnother() != null, spare = spareMs)
        val wholeIn = TunnelRoutes.wholeIn(sinceInstall(), if (active) now - upSince else 0, update.left, tellingMs)
        if (wholeIn > 0) {
            wholeMay = now + wholeIn
            main.postDelayed(::wholeRoutesLater, halvesLook, wholeIn)
        }
        alarms.setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, now + TunnelRoutes.nextLook(wholeIn, wholeSince?.let { now - it } ?: 0, most), lookAsk)
    }

    private fun sinceInstall(): Long = System.currentTimeMillis() - TunnelState.installed(this)

    /** [TunnelRoutes.TOLD_MS] and [QuietMoment.SPARE_MS], but for the lab, which does not wait as long. */
    private var tellingMs = TunnelRoutes.TOLD_MS
    private var spareMs = QuietMoment.SPARE_MS

    /** An update of Advanced, told by Android while the tunnel runs, has the routes halved before it ends this process ([TunnelRoutes]). */
    private val update by lazy { UpdateComing(::sessionOf, SystemClock::elapsedRealtime) }

    private fun sessionOf(id: Int): UpdateComing.Session? = try {
        packageManager.packageInstaller.getSessionInfo(id)?.let { session ->
            val own = (session.appPackageName ?: return null) == packageName
            UpdateComing.Session(own, trusted = own && UpdateComing.trusted(session.installerPackageName, installedBy()) {
                packageManager.checkPermission(android.Manifest.permission.INSTALL_PACKAGES, it) == PackageManager.PERMISSION_GRANTED
            })
        }
    } catch (e: RuntimeException) {
        null
    }

    private fun installedBy(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            packageManager.getInstallSourceInfo(packageName).installingPackageName
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    } else {
        @Suppress("DEPRECATION")
        packageManager.getInstallerPackageName(packageName)
    }

    private val installs = object : android.content.pm.PackageInstaller.SessionCallback() {
        private fun sign(id: Int, opened: Boolean) {
            if (!update.sign(id, opened) || !active || setup?.wholeRoutes != true) return
            Log.i(TAG, "An update of Advanced is being installed: the routes are halved")
            setUpAgain(forRoutes = true)
        }

        override fun onCreated(sessionId: Int) = sign(sessionId, opened = false)
        override fun onBadgingChanged(sessionId: Int) = sign(sessionId, opened = false)
        override fun onActiveChanged(sessionId: Int, active: Boolean) = sign(sessionId, opened = active)

        /** Asked of a session at its end alone, where one that had no name may have one: of another app's there are a hundred words. */
        override fun onProgressChanged(sessionId: Int, progress: Float) {
            if (progress >= INSTALLING) sign(sessionId, opened = true)
        }

        override fun onFinished(sessionId: Int, success: Boolean) {
            update.finished(sessionId)
            wholeRoutesLater()
        }
    }

    /** From before the tunnel is set up until [close], where Android does not keep the VPN's own app out itself. */
    private fun followInstalls() {
        if (Build.VERSION.SDK_INT >= TunnelRoutes.KEPT_OUT_SINCE) return
        try {
            packageManager.packageInstaller.registerSessionCallback(installs, main)
            // One that is being written already; one that nothing works on may lie there for days.
            for (session in packageManager.packageInstaller.allSessions) if (session.isActive) update.sign(session.sessionId, opened = true)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Android tells of no installs here", e)
        }
    }

    /**
     * The looks at whether Android's filter holds Advanced itself ([OwnFilter]); whether one waits for a network; whether the last
     * said that it does; whether the user was told in this run; how many were answered in it, and the last answer, for the dump. Main
     * thread only.
     */
    private val ownFilterLook = Any()
    private var ownFilterWaits = false
    private var ownFilterHeld = false

    /** Whether the page of an app says that it does ([OwnFilter.stands]). */
    @Volatile
    private var ownFilterStands = false
    private var ownFilterTold = false
    private var ownFilterAsked = 0
    private var ownFilterSaid: OwnFilter.Said? = null

    private fun askOwnFilterLater() {
        ownFilterAsked = 0
        ownFilterSaid = null
        val stands = Notices.shown(this, Notices.Kind.CUT_OFF)
        if (!OwnFilter.asks(Build.VERSION.SDK_INT, sinceInstall(), SystemClock.elapsedRealtime(), stands)) return
        for (at in OwnFilter.AT_MS) main.postDelayed(::askOwnFilter, ownFilterLook, at)
    }

    private fun askOwnFilter() {
        if (!active) return
        val network = current
        ownFilterWaits = network == null
        if (network == null) return
        measuring.execute {
            val said = ownFilterOn(network)
            main.post { if (active) ownFilterSays(said) }
        }
    }

    private fun ownFilterSays(said: OwnFilter.Said) {
        ownFilterAsked++
        ownFilterSaid = said
        val again = ownFilterHeld
        ownFilterStands = OwnFilter.stands(said, again, ownFilterStands)
        ownFilterHeld = said == OwnFilter.Said.HELD
        val shown = OwnFilter.notice(said, again, ownFilterTold, silent = TunnelState.leavesNoTrace)
        shown?.let { Notices.show(this, Notices.Kind.CUT_OFF, it) }
        ownFilterTold = OwnFilter.told(ownFilterTold, shown, reaches = Notices.reach(this))
        if (ownFilterHeld && !again) main.postDelayed(::askOwnFilter, ownFilterLook, OwnFilter.AGAIN_MS)
    }

    /** What the phone says of it on [network], by IPv4, or by IPv6 where that cannot tell, as on a network without IPv4. */
    private fun ownFilterOn(network: Network): OwnFilter.Said {
        val beneath = connectivity.getLinkProperties(network)?.interfaceName?.let(Os::if_nametoindex) ?: 0
        for (v4 in listOf(true, false)) {
            val said = try {
                val socket = Os.socket(if (v4) OsConstants.AF_INET else OsConstants.AF_INET6, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_UDP)
                try {
                    // Into the tunnel it would come back by the one interface that the filter lets in.
                    network.bindSocket(socket)
                    ParcelFileDescriptor.dup(socket).use { OwnFilter.Said.of(Engine.nativeOwnFilter(it.fd, v4, beneath)) }
                } finally {
                    Os.close(socket)
                }
            } catch (e: ErrnoException) {
                OwnFilter.Said.UNKNOWN
            } catch (e: IOException) {
                OwnFilter.Said.UNKNOWN
            }
            if (said != OwnFilter.Said.UNKNOWN) return said
        }
        return OwnFilter.Said.UNKNOWN
    }

    /** When this run's tunnel came up, by the time since boot. */
    private var upSince = 0L

    /** The lab's word that Android has told of the install (debug builds' `routes-whole`). */
    private var installTold = false

    /**
     * The tunnel [wanted], with this run's MTU, established: null when the user's consent is missing or was
     * withdrawn, or Android refused it.
     */
    private fun establish(wanted: TunnelSetup): ParcelFileDescriptor? {
        addresses = wanted.addresses
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(mtu)
            // A /32 and a /128: a wider prefix would count as local network on Android 17 (ADR 0034).
            .addAddress(addresses.tun4, 32)
            .addAddress(addresses.tun6, 128)
            // All of IPv4 and IPv6, just after an install in halves of each ([TunnelRoutes]).
            .apply { for ((address, length) in TunnelRoutes.of(wanted.wholeRoutes)) addRoute(address, length) }
            // The engine passes queries to this address on to the DNS server of the network beneath.
            .addDnsServer(addresses.dns4)
            .addDnsServer(addresses.dns6)
            // The engine reads until "would block" (spike, finding 8).
            .setBlocking(false)
            // A VPN that targets Android 10 or later is metered unless it says otherwise. The network part is
            // local, so the network keeps the meteredness of the Wi-Fi or mobile network beneath it.
            .setMetered(false)
        // A tunnel set up again keeps the network beneath that the callback named; Android takes the
        // new tunnel's underlying networks from its Builder.
        current?.let { builder.setUnderlyingNetworks(arrayOf(it)) }
        // The apps go to the Builder in sorted order, and the ones it took are kept with the setup: Android
        // compares them as ordered lists to decide whether it keeps the VPN network ([TunnelSetup]).
        val allowed = TunnelSetup.added(wanted.allowedApps) { app ->
            try {
                builder.addAllowedApplication(app)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                Log.w(TAG, "Not installed: an app named for the test", e)
                false
            }
        }
        val disallowed = TunnelSetup.added(wanted.disallowedApps) { app ->
            try {
                builder.addDisallowedApplication(app)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                Log.i(TAG, "An app left out is no longer installed", e)
                false
            }
        }
        ownersAreSetUp(disallowed)
        // With a tunnel there, an engine runs on it.
        if (setup != null) holdDownloads()
        val tunnel = try {
            // null: the VPN slot is another app's, or the user's consent is missing.
            gaps.asking()
            builder.establish().also { slotGone = it == null }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "The tunnel could not be set up", e)
            slotGone = false
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "The tunnel was not allowed", e)
            slotGone = false
            null
        }
        if (tunnel != null) {
            // Android reads the listed apps' UIDs only where the list itself is another ([TunnelSetup.changesNothing]).
            if (leftOutside == null || setup?.disallowedApps != disallowed) leftOutside = leftOutsideOf(allowed, disallowed)
            val starts = setup == null
            setup = wanted.copy(allowedApps = allowed, disallowedApps = disallowed)
            noteOutside(starts)
        }
        return tunnel
    }

    /**
     * What the running tunnel leaves outside, by the UIDs its apps had as Android took their list; null with no tunnel, and for the
     * end-to-end test's list of the apps inside, which leaves every other app out.
     */
    private var leftOutside: org.visadahyu.datapavan.network.outside.LeftOutside? = null

    /** Notes whether an app is outside from now on, as [leftOutside] has it; where the tunnel [starts], every app was until now. */
    private fun noteOutside(starts: Boolean = false) {
        val leavesOut = leftOutside?.leftOut?.isNotEmpty() == true
        val now = System.currentTimeMillis()
        outsideUntil = org.visadahyu.datapavan.network.activity.NowRows.outsideUntil(if (starts) now else outsideUntil, leavesOut, now)
    }

    /** Of the apps that Android took as left out, [disallowed], those the user chose are named; the tool that ADR 0066 leaves out is not. */
    private fun leftOutsideOf(allowed: List<String>, disallowed: List<String>): org.visadahyu.datapavan.network.outside.LeftOutside? {
        if (allowed.isNotEmpty()) return null
        val uids = disallowed.mapNotNull { app -> uidOfApp(app)?.let { app to it } }.toMap()
        return org.visadahyu.datapavan.network.outside.LeftOutside(uids.filterKeys { it in leftOutTaken }, uids.values.toSet())
    }

    /**
     * Hands the tunnel's descriptor to the engine, which owns it from then on, with the table from
     * address to organisation (ADR 0036) where this build carries it: the engine reads it in place,
     * inside the APK, without loading it.
     */
    private fun startEngine(tunnel: ParcelFileDescriptor): Boolean {
        // The encrypted resolver before the engine's first packet: no direct app's lookup goes to the network's
        // resolver while it is set (W8, part 1). The first exchange's client and roots, and the public suffixes for the
        // network's search domains, are made ready meanwhile (W8's fix round).
        org.visadahyu.datapavan.network.dns.DnsSettings.apply(this)
        // The network's own proxy as last settled, for an engine whose setting starts empty (S2, audit m7); the settle
        // after it hands a newer one.
        synchronized(resolverProxyLock) { beneathHand.start() }
        recomputeResolverProxy()
        exchanger.warm()
        suffixes.known
        val fd = tunnel.detachFd()
        var tableFd = -1
        var tableStart = 0L
        var tableLength = 0L
        try {
            assets.openFd(ORGANISATIONS).use { asset ->
                tableFd = asset.parcelFileDescriptor.dup().detachFd()
                tableStart = asset.startOffset
                tableLength = asset.length
            }
        } catch (e: IOException) {
            // This build has no table: flows that nothing else names stay unnamed.
            Log.i(TAG, "No table from address to organisation in this build")
        }
        val started = Engine.nativeStart(
            this, fd, mtu, if (debuggable) KEPT_FLOWS else 0, tableFd, tableStart, tableLength,
            spareAddresses = addresses === TunnelAddresses.SPARE,
        )
        // The trackers' table, off the main thread, for the marks a proxied flow keeps while its names are left out
        // (ADR 0052): "Now" reads it again when it opens.
        if (started) measuring.execute { NowActivity.loadTables(this) }
        return started
    }

    /** The end of the tunnel under way, for what apps move without it ([stop], [close]). */
    private var ending: org.visadahyu.datapavan.network.outside.Outside.Ending? = null

    /** Ends the tunnel, where it is up, and says [why] to "Now". */
    private fun stop(why: Stretches.Why = Stretches.Why.ITSELF) {
        if (active) {
            ending = org.visadahyu.datapavan.network.outside.Outside.ending(this)
            Stretches.ended(why, System.currentTimeMillis(), SystemClock.elapsedRealtime())
            // It ran and could not be set up again: nobody turned it off, and nothing else says so.
            if (why == Stretches.Why.ITSELF) Return.failed(this, slotGone)
        }
        // A start still waiting for its measure does not come after it.
        starts++
        meant = false
        close()
        Return.release(this)
        returning = false
        // By its number: a start that came right after the stop, as by Off and On at once, waits already, and would go with it
        // (run 51109419413, on Android 10: the tunnel stayed off for the minute it was watched).
        stopSelf(lastStart)
    }

    private fun close() {
        // A wipe's frozen chain and routes last only as long as the tunnel (W9, part 1), and N5's hold as long as its run; and
        // with them what [Carried] keeps of them for a process after this one, which nothing has Android make any more.
        Return.letGo(this)
        main.removeCallbacksAndMessages(carrying)
        Carried.end(this)
        Frozen.thaw()
        TunnelState.heldReturn = false
        holding = false
        settingsHeld = false
        settingsReleasing = false
        main.removeCallbacksAndMessages(settingsRetry)
        main.removeCallbacksAndMessages(soundCheck)
        main.removeCallbacksAndMessages(ownFilterLook)
        ownFilterWaits = false
        ownFilterHeld = false
        ownFilterStands = false
        ownFilterTold = false
        Notices.show(this, Notices.Kind.CUT_OFF, false)
        wholeSince = null
        wholeMay = null
        main.removeCallbacksAndMessages(halvesLook)
        getSystemService(android.app.AlarmManager::class.java)?.cancel(lookAsk)
        packageManager.packageInstaller.unregisterSessionCallback(installs)
        gaps.cancel()
        main.removeCallbacksAndMessages(quietLook)
        quiet = null
        leftOutTurn = LeftOutTurn.NONE
        leftOutState.value = null
        newApps = null
        appsChanged = true
        appsRead = false
        newTried.clear()
        newNoticed = 0
        Notices.show(this, Notices.Kind.NEW_APPS, false)
        heldState.value = false
        org.visadahyu.datapavan.network.proxy.ProxyContext.clear()
        // The next run reads the tools again before it hands any app or tool the user chose (the proxy record's units C
        // and D).
        toolsRead = false
        loggedHanded = IntArray(0)
        toolsLoggedHanded = IntArray(0)
        toolsHanded = IntArray(0)
        toolsReadings = 0
        toolsReadChosen = null
        settingAddresses = null
        runs++
        if (active) {
            for (callback in listOf(network, ownNetwork)) {
                try {
                    connectivity.unregisterNetworkCallback(callback)
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "A network callback was not registered", e)
                }
            }
        }
        // A last reading of the states, so that what the engine holds is placed before it stops, and the sensor log's last
        // recordings have their apps before it ends.
        tracker?.stop()
        tracker = null
        sensors?.let {
            it.stop()
            // A change of the list that waited for the next start: the next tunnel has it, and what this one had is not known then.
            DayMarks.current.took(LeftOut.of(this).apps, ::uidOfApp)
            besideLog?.let(ConnectionLog.of(this)::last)
        }
        besideLog = null
        sensors = null
        // Just before the engine stops: what it carries after this reading of its count is not known to be the tunnel's.
        if (active) {
            org.visadahyu.datapavan.network.outside.Outside
                .ended(this, ending, org.visadahyu.datapavan.network.outside.Counted.parse(Engine.nativeCounted()))
        }
        ending = null
        leftOutside = null
        noteOutside()
        Engine.nativeStop()
        org.visadahyu.datapavan.network.activity.TriedPlaces.current.end()
        // With the engine's last batch: the process may end now.
        org.visadahyu.datapavan.network.activity.BaselineStore.of(this).settle()
        // The encrypted resolver's connections go with the run, closed off the main thread: the engine is gone.
        exchanger.stop()
        // Stopping the engine forgot its tunnels: the next start sets them again.
        tunnelsSet.clear()
        tunnelsTaken.clear()
        routesSet = emptyList()
        routesKnown = false
        Notices.show(this, Notices.Kind.UNLOCK, false)
        Notices.show(this, Notices.Kind.LOST, false)
        Notices.show(this, Notices.Kind.DNS_FALLBACK, false)
        main.removeCallbacksAndMessages(dnsNoticeAgain)
        main.removeCallbacksAndMessages(relayAsk)
        Notices.show(this, Notices.Kind.DNS_NO_ANSWER, false)
        Notices.show(this, Notices.Kind.DNS_PAUSED, false)
        // What the user chose is no longer known to run, and nothing is asked: the notice of Android 10's restart goes with
        // the tunnel, and what was asked is kept as it stands (ADR 0066).
        main.removeCallbacksAndMessages(ownersLook)
        Notices.show(this, Notices.Kind.OWNERS, false)
        accessMissing(false)
        org.visadahyu.datapavan.network.owner.Owners.ended()
        routedByTunnel = false
        toldDnsNetwork = null
        stopWaitingForUnlock()
        packages?.let { unregisterReceiver(it) }
        packages = null
        accessWatch?.end()
        accessWatch = null
        accessChanges.clear()
        proxyChanges?.let { unregisterReceiver(it) }
        proxyChanges = null
        blockingFiles.forEach { it.stopWatching() }
        blockingFiles = emptyList()
        main.removeCallbacksAndMessages(blockingFilesChanged)
        main.removeCallbacksAndMessages(reopen)
        reopenTries = 0
        main.removeCallbacksAndMessages(chainSearch)
        chainTries = 0
        setup = null
        current = null
        beneathState.value = false
        told = null
        toldDns = null
        active = false
        state.value = false
        strangerState.value = false
        dnsSettingEnd?.invoke()
        dnsSettingEnd = null
        dnsSetting?.end()
        dnsSetting = null
        ownProperties = null
        beneathProperties = null
        dnsState.value = null
        namesWereOut = false
        if (live === this) live = null
        summary.stop()
        org.visadahyu.datapavan.network.widget.Widget.stop(this)
        events.stop()
    }

    /**
     * Another VPN took Android's one VPN slot, or the user turned the network part off in Settings: until the user's own
     * start or stop, the tile opens the screen rather than taking the slot back (W9 part 2's review T2).
     */
    override fun onRevoke() {
        // Android calls it on a thread of its own, and what a stop changes is the main thread's.
        main.post {
            TunnelState.revoked(this)
            stop(Stretches.Why.TAKEN)
            Notices.show(this, Notices.Kind.STOPPED, false)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Before the process takes memory (docs/network-memory.md, "Huge pages"): the roots' reading below takes some at once, and
        // where this service is the process's first component nothing asked for it yet.
        SmallPages.ask()
        // Before anything else, beside it and off this thread: what a start's first names wait for longest.
        exchanger.readAhead()
        // ADR 0047's profile, a wipe left unfinished and the lock's screen watch (W9, part 1).
        NetworkProcess.ensure(this)
        exchangerNow = exchanger
        instance = this
    }

    /**
     * Android's trim: at `TRIM_MEMORY_UI_HIDDEN` and above, what the closed screens freed goes back to the system
     * ([FreedPages]). Android sends it where no foreground service holds the process; while the tunnel runs, the screens'
     * own stop asks for the same (FreedPages.watch).
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) FreedPages.giveBack(this, "trim $level")
    }

    override fun onDestroy() {
        if (exchangerNow === exchanger) exchangerNow = null
        if (instance === this) instance = null
        // A first start still waiting for its measure does not start a tunnel on a destroyed service.
        starts++
        close()
        measuring.shutdownNow()
        resolverProxyLookups.shutdownNow()
        toolLookups.shutdownNow()
        dnsSettingReads.shutdownNow()
        blocking.shutdown()
        synchronized(labWorkers) { labWorkers.values.forEach { it.shutdown() } }
        // Debug builds: BH2's spike observes only while the tunnel's service lives (a no-op in release builds).
        if (debuggable) SensorSpike.stop()
        super.onDestroy()
    }

    /** Android 17's local-network grants by UID (M1), kept seconds, forgotten at a change of the apps. */
    private val localGrants by lazy { LocalGrants(packageManager) }

    /**
     * Called by the engine, off its event loop, at a flow to Android 17's local network while the rule holds (M1): 1 where
     * the app [uid] holds `ACCESS_LOCAL_NETWORK` itself, 0 where it does not, -1 where it cannot be told, which the engine
     * refuses as it does 0.
     */
    @Suppress("unused")
    fun localAllowed(uid: Int): Int = when (localGrants.allowed(uid)) {
        true -> 1
        false -> 0
        null -> -1
    }

    /** Called by the engine for each new flow: the app's UID, or -1 when Android does not know. */
    @Suppress("unused")
    fun ownerUid(protocol: Int, local: ByteArray, localPort: Int, remote: ByteArray, remotePort: Int): Int = try {
        org.visadahyu.datapavan.network.owner.Owners.uid(
            connectivity,
            protocol,
            InetSocketAddress(InetAddress.getByAddress(local), localPort),
            InetSocketAddress(InetAddress.getByAddress(remote), remotePort),
        )
    } catch (e: SecurityException) {
        // Not (or no longer) the active VPN.
        -1
    } catch (e: IllegalArgumentException) {
        -1
    } catch (e: java.net.UnknownHostException) {
        -1
    }

    /**
     * Called by the engine for each socket of its own, before it connects: keeps it out of the tunnel; with a [network]
     * other than 0, a socket to the network beneath's own proxy, also binds it there ([protectOn]). One call for both, so
     * that the engine's code for it is there once.
     */
    @Suppress("unused")
    fun protectSocket(fd: Int, network: Long): Boolean = if (network == 0L) protect(fd) else protectOn(fd, network)

    /**
     * For each socket to the network beneath's own proxy (`Platform::protect_on`, the proxy record's unit S2), before it
     * connects: keeps it out of the tunnel and binds it to the network beneath, only while that network's handle is
     * [network]. Otherwise false, the socket left unbound, and the engine writes nothing to whatever holds the old
     * proxy's address on another network (audit m5). [fd] is the engine's duplicate; the binding goes through one more,
     * which binds the same socket.
     */
    private fun protectOn(fd: Int, network: Long): Boolean {
        val beneath = current
        if (beneath == null || !org.visadahyu.datapavan.network.dns.NetworkProxy.bindsOn(beneath.networkHandle, network) || !protect(fd)) {
            return false
        }
        return try {
            ParcelFileDescriptor.fromFd(fd).use { beneath.bindSocket(it.fileDescriptor) }
            true
        } catch (e: IOException) {
            false
        }
    }

    /**
     * Called by the engine, on a thread of its own, for a WireGuard endpoint's name (W7, the maintainer's answer
     * 4 of 2026-11-19): asked of Android's own resolver on the network beneath the tunnel, never through the
     * tunnel, so that the user's Private DNS applies to it. Returns `encrypted` or `plain`, as Android says it
     * resolves on that network, then the addresses; null where there is no network beneath, and the engine then
     * asks the network's resolver itself, in plain DNS, and says so. Android's "automatic" mode may fall back
     * to plain DNS when the server's DNS over TLS fails (ADR 0035). Under a provider it never does, whatever the network's
     * properties say yet ([PrivateDns.of]).
     */
    @Suppress("unused")
    fun resolveEndpoint(name: String): String? {
        val network = current ?: return null
        val encrypted = PrivateDns.of(PrivateDnsSetting.read(this), connectivity.getLinkProperties(network)) != PrivateDns.Plain
        val word = if (encrypted) "encrypted" else "plain"
        return try {
            (listOf(word) + network.getAllByName(name).mapNotNull { it.hostAddress }).joinToString(" ")
        } catch (e: java.net.UnknownHostException) {
            word
        } catch (e: SecurityException) {
            null
        }
    }

    /**
     * Called by the engine, on its own thread, for each exchange of its encrypted resolver (W8, part 1): hands it to
     * the exchanger and returns at once; the reply goes back by [Engine.nativeExchanged].
     */
    @Suppress("unused")
    fun exchange(ticket: Long, carry: Int, texts: String, user: ByteArray, password: ByteArray, body: ByteArray): Boolean {
        // The URL, the host, the addresses, the pins, the proxy and the tool's UID, by line breaks, as the bridge packs them.
        val texts6 = (texts.split('\n', limit = 6) + List(6) { "" }).take(6)
        val (url, host, addresses, pins, proxy) = texts6
        val tool = texts6[5].toIntOrNull() ?: -1
        return exchanger.exchange(ticket, carry, url, host, addresses, pins, proxy, user, password, body, tool)
    }

    /**
     * Called by the engine when the way direct apps' names go changed kind (W8, part 1): the fallback's notification,
     * if the user turned it on, is shown or taken away on the main thread. Returns at once.
     */
    @Suppress("unused")
    fun dnsChanged() {
        main.post(::showDnsNotice)
    }

    /**
     * The names' notifications: the fallback's, while names go to the network's resolver and the user asked for it; and with "Only
     * Oblivious DoH" ([org.visadahyu.datapavan.network.dns.OnlyOdoh.says]) that names have no answer, once that has lasted some
     * seconds, or that the user's pause of it goes on, until when, with the way to end it from there. Main thread only.
     */
    private fun showDnsNotice() {
        main.removeCallbacksAndMessages(dnsNoticeAgain)
        if (!active) return
        val status = org.visadahyu.datapavan.network.dns.DnsStatus.parse(Engine.nativeDnsStatus())
        namesOut(status)
        askRelay()
        val notify = org.visadahyu.datapavan.network.dns.DnsSettings.of(this).notify
        Notices.show(this, Notices.Kind.DNS_FALLBACK, notify && status.fallbackSeconds != null)
        val notice = org.visadahyu.datapavan.network.dns.OnlyOdoh.says(
            status, dnsState.value is PrivateDns.Strict, held, beneathState.value,
            notify, org.visadahyu.datapavan.safety.Profile.on(this), Frozen.on,
        ).notice
        Notices.show(this, Notices.Kind.DNS_NO_ANSWER, notice == org.visadahyu.datapavan.network.dns.OnlyOdoh.Notice.FAILING)
        val left = (status.pausedSeconds ?: 0) * 1_000
        val until = org.visadahyu.datapavan.network.ui.whenText(this, System.currentTimeMillis() + left)
        Notices.show(
            this, Notices.Kind.DNS_PAUSED, notice == org.visadahyu.datapavan.network.dns.OnlyOdoh.Notice.PAUSED,
            words = getString(R.string.dns_paused_text, until),
            ends = Notices.Ends(
                left, R.string.dns_only_odoh_end, Intent(this, NetworkVpnService::class.java).setAction(ACTION_END_NAMES_PAUSE),
            ),
        )
        org.visadahyu.datapavan.network.dns.OnlyOdoh.lookAgainMs(status)?.let { main.postDelayed(::showDnsNotice, dnsNoticeAgain, it) }
    }

    /** Whether no name had a way when the names' state was last looked at ([org.visadahyu.datapavan.network.dns.OnlyOdoh.out]). */
    private var namesWereOut = false

    /** When Android was last told by [providerAgain], by [SystemClock.elapsedRealtime]. */
    private var toldAndroidAt = -org.visadahyu.datapavan.network.dns.OnlyOdoh.ASK_EVERY_MS

    /** Names had no way and have one again, by the user's pause or because a relay answered: [providerAgain]. Main thread only. */
    private fun namesOut(status: org.visadahyu.datapavan.network.dns.DnsStatus) {
        val out = org.visadahyu.datapavan.network.dns.OnlyOdoh.out(status)
        val back = namesWereOut && !out
        namesWereOut = out
        if (back && org.visadahyu.datapavan.network.dns.OnlyOdoh.tells(status, SystemClock.elapsedRealtime() - toldAndroidAt)) providerAgain()
    }

    /** The minute between two questions that the engine asks itself while names are out, and the token of the next look at it. */
    private val relayAsks = org.visadahyu.datapavan.network.dns.RelayAsks(SystemClock::elapsedRealtime) { Engine.nativeAskRelay() }
    private val relayAsk = Any()

    /**
     * While names are out under a provider the engine asks a relay itself, once a minute at the most and only with the screen on
     * ([org.visadahyu.datapavan.network.dns.OnlyOdoh.askInMs]); an answer comes back by [dnsChanged], and Android is told ([namesOut]).
     * Called at each change of what that goes by, and once its wait is over, which wakes no phone. Main thread only.
     */
    private fun askRelay() {
        main.removeCallbacksAndMessages(relayAsk)
        if (!active) return
        val status = org.visadahyu.datapavan.network.dns.DnsStatus.parse(Engine.nativeDnsStatus())
        val again = relayAsks.look { since ->
            org.visadahyu.datapavan.network.dns.OnlyOdoh.askInMs(
                status, dnsState.value is PrivateDns.Strict, beneathState.value, toldDnsNetwork?.portal == true,
                getSystemService(android.os.PowerManager::class.java).isInteractive,
                org.visadahyu.datapavan.safety.Profile.on(this), Frozen.on, since,
            )
        }
        again?.let { main.postDelayed(::askRelay, relayAsk, it) }
    }

    /**
     * Under Private DNS set to a provider Android looks up the provider's own name through the tunnel, and where that has no answer it
     * asks again after a wait that doubles up to ten minutes; until then no app has a name. No change of the network beneath ends that
     * wait for the tunnel of an app (AOSP's `NetworkMonitor`). So where names may have an answer from now on, which they had not before,
     * Android is told that the tunnel works: where it holds that it does not, it looks at once, its wait beginning at a second again
     * (`ConnectivityManager.reportNetworkConnectivity`); where it holds that it does, it does nothing. Nothing is told without a
     * network beneath, where no name has an answer.
     */
    private fun providerAgain() {
        if (current == null || dnsState.value !is PrivateDns.Strict || !insideOwnTunnel()) return
        toldAndroidAt = SystemClock.elapsedRealtime()
        connectivity.activeNetwork?.let { connectivity.reportNetworkConnectivity(it, true) }
    }

    /** The token of the next look at the names' notifications. */
    private val dnsNoticeAgain = Any()

    /**
     * Tells the engine what changed of the network beneath, each null where unchanged: whether it is behind a captive
     * portal, whether Android validated it, its search domains. A debug build's overrides come first.
     */
    private fun tellDnsNetwork(portal: Boolean?, validated: Boolean?, domains: String?) {
        val before = toldDnsNetwork ?: DnsNetwork(portal = false, validated = true, domains = "")
        val now = DnsNetwork(
            portal = portalForTests ?: portal ?: before.portal,
            validated = validatedForTests ?: validated ?: before.validated,
            domains = domains ?: before.domains,
        )
        if (now == toldDnsNetwork) return
        // First, so that no reader takes the new word with the time of the old.
        if (now.validated != before.validated) toldValidatedSince = SystemClock.elapsedRealtime()
        toldDnsNetwork = now
        Engine.nativeDnsNetwork(now.portal, now.validated, now.domains)
        if (now.portal != before.portal) askRelay()
    }

    /** Debug builds: tells the engine what Android says now of the network beneath, past the overrides still set. */
    private fun tellAndroidsDnsNetwork() {
        val capabilities = current?.let { connectivity.getNetworkCapabilities(it) }
        tellDnsNetwork(
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            null,
        )
    }

    /**
     * Debug builds: the DNS lab's test root that scripts/verify-dns.sh put in the network part's files; none in release
     * builds.
     */
    private fun labRoots(): List<java.security.cert.X509Certificate> {
        if (!debuggable) return emptyList()
        val file = java.io.File(java.io.File(filesDir, org.visadahyu.datapavan.network.dns.DnsSettings.LAB_DIR), "ca.pem") // Stores: DNS_LAB
        if (!file.isFile) return emptyList()
        return try {
            file.inputStream().use { input ->
                java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(input)
                    .filterIsInstance<java.security.cert.X509Certificate>()
            }
        } catch (e: java.security.cert.CertificateException) {
            emptyList()
        }
    }

    /**
     * Called by the engine with a batch of finished records for the connection log (ADR 0037), for the baseline where it is on (ADR 0061, decision 4), and for what apps tried in
     * vain in the last ten minutes (ADR 0073, decision 10), whatever the log keeps.
     */
    @Suppress("unused")
    fun logRecords(batch: ByteArray) {
        ConnectionLog.of(this).write(batch)
        org.visadahyu.datapavan.network.activity.BaselineStore.of(this).take(batch)
        org.visadahyu.datapavan.network.activity.TriedPlaces.current.take(batch)
    }

    /**
     * Called by the engine, from its thread, when it would have the apps' states read: a flow opened, or
     * bytes have waited for their state (ADR 0046, decision 1). The tracker reads when its rules allow,
     * on its own thread; this returns at once.
     */
    @Suppress("unused")
    fun statesWanted() {
        tracker?.wanted()
    }

    /**
     * `adb shell dumpsys activity service org.visadahyu.datapavan.advanced/org.visadahyu.datapavan.network.NetworkVpnService`:
     * the engine's counters, with when they began ([countersSince]), and Private DNS, and in debug builds
     * the flows it kept and Private DNS's provider, for the end-to-end test (scripts/verify-network.sh).
     * Release builds print no destination and no provider.
     */
    override fun dump(fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        // Debug builds: ADR 0047's profile lab (W9, part 1; src/debug/.../ProfileLab.kt), before anything else is read.
        if (debuggable && args.orEmpty().any { it in PROFILE_LAB }) {
            ProfileLab.dump(this, args.orEmpty().toList(), writer)
            return
        }
        // Debug builds: BH2's spike of the sensor log (src/debug/.../SensorSpike.kt; lab/sensor-log/run.sh). Release
        // builds carry a no-op.
        if (debuggable && args.orEmpty().any { it.startsWith(SensorSpike.PREFIX) }) {
            SensorSpike.dump(this, args.orEmpty().toList(), writer)
            return
        }
        // Debug builds: option B's prototype switch (src/debug/.../StandInsB.kt); the release twin answers nothing.
        if (debuggable && StandInsB.dump(args.orEmpty().toList(), writer)) return
        // Debug builds: ADR 0047's switch, written to its file by the checks, applied in this process while the tunnel
        // runs, as the switch's own write has the receiver apply it (W9, part 3; adb-ui.sh's profile_while_running): the
        // receiver is not exported, and a shell may not send it. Waits at most 4 s, within dumpsys's 5.
        if (debuggable && "profile-apply" in args.orEmpty()) {
            val applied = java.util.concurrent.CountDownLatch(1)
            if (org.visadahyu.datapavan.safety.Profile.on(this)) org.visadahyu.datapavan.network.lock.LockGate.profileOn(this)
            NetworkProcess.later {
                try {
                    NetworkProcess.apply(this)
                } finally {
                    applied.countDown()
                }
            }
            writer.println("profile-applied ${applied.await(4, java.util.concurrent.TimeUnit.SECONDS)}")
            return
        }
        // Debug builds: what "Now" says went outside the tunnel (BH4; lab/byte-count), and nothing else; asked as "Now" on the
        // screen asks, so that the apps left out are read again.
        if (debuggable && "outside" in args.orEmpty()) {
            org.visadahyu.datapavan.network.outside.Outside.looked(this)
            org.visadahyu.datapavan.network.outside.OutsideDump.lines(
                org.visadahyu.datapavan.network.outside.Outside.told.value, Stretches.told.value,
            ).forEach(writer::println)
            return
        }
        // Debug builds: the file as it is, before the status line below runs expiry.
        if (debuggable && args.orEmpty().contains("log-raw")) {
            val (records, keys) = ConnectionLog.of(this).stored()
            fun days(counts: Map<Long, Int>) = counts.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "-" }
            writer.println("log-raw records ${days(records)} keys ${days(keys)}")
            return
        }
        // A release build says only whether the tunnel runs (W9, the threat model's fixes, m3): nothing past Advanced's code.
        ServiceDump.releaseLines(debuggable, state.value)?.let { lines ->
            lines.forEach(writer::println)
            return
        }
        writer.println("running ${state.value}")
        val dns = when (val mode = dnsState.value) {
            null -> "-"
            PrivateDns.Plain -> "plain"
            PrivateDns.Network -> "network"
            is PrivateDns.Strict -> if (debuggable) "strict ${mode.host}" else "strict"
        }
        writer.println("private-dns $dns")
        // Debug builds: what it was read from, without the provider's name. "unread" is a phone that refuses the setting, where the
        // networks' properties answer alone; "-" is no tunnel, or no reading yet.
        if (debuggable) {
            val setting = dnsSetting?.last?.let { if (it.setting == null) "unread" else if (it.setting.provider != null) "provider" else "none" } ?: "-"
            val named = listOf("own" to ownProperties, "beneath" to beneathProperties).filter { it.second?.privateDnsServerName != null }.map { it.first }
            writer.println("private-dns-from setting $setting networks ${named.ifEmpty { listOf("-") }.joinToString(",")}")
        }
        // Always-on and lockdown as the running tunnel reads them now (W9, part 2; review T1), and the tiles as Android
        // told them.
        val (alwaysOn, lockdown) = TunnelState.read(this)
        writer.println(
            "always-on ${alwaysOn ?: "-"} lockdown ${lockdown ?: "-"} off-since-restart ${TunnelState.offSinceRestart(this, state.value)} " +
                "slot-taken ${TunnelState.slotTaken(this)}",
        )
        // Debug builds: whether this run holds every app until onboarding's start step (N5; scripts/verify-held-start.sh).
        // Release builds print nothing of it: under ADR 0047's profile it would tell that a wipe came before.
        if (debuggable) writer.println("routes-held $holding")
        // Likewise the sealed settings' hold (W9, part 3b; scripts/verify-sealed-settings.sh).
        if (debuggable) writer.println("settings-held $settingsHeld")
        writer.println(
            "tiles network ${TunnelState.tileAdded(this, org.visadahyu.datapavan.network.tiles.Tiles.NETWORK)} " +
                "pause ${TunnelState.tileAdded(this, org.visadahyu.datapavan.network.tiles.Tiles.PAUSE)}",
        )
        val shown = (getSystemService(android.app.NotificationManager::class.java)?.activeNotifications.orEmpty())
            .any { it.id == org.visadahyu.datapavan.network.summary.SummaryNotice.ID }
        val answers = org.visadahyu.datapavan.setup.Setup.read(this)
        writer.println("summary ${answers.summary.name.lowercase()} shown $shown sensors ${if (answers.sensors) "on" else "off"}")
        writer.println("marks ${if (answers.marks) "on" else "off"} new ${org.visadahyu.datapavan.network.summary.NoticeMarks.of(this).new}")
        writer.println("events ${if (answers.events) "on" else "off"} new ${sensors?.new() ?: "-"} reach ${org.visadahyu.datapavan.network.summary.EventsNotice.reach(this).name.lowercase()}")
        // The encrypted resolver's state (W8, part 1), which names its ways: debug builds alone come here, a release build
        // returned above with [ServiceDump.releaseLines].
        Engine.nativeDnsStatus().lineSequence().filter { it.isNotBlank() }.forEach { writer.println("dns-$it") }
        writer.println("dns-notify ${if (org.visadahyu.datapavan.network.dns.DnsSettings.of(this).notify) "on" else "off"}")
        writer.println("addresses ${addresses.name} ${addresses.tun4} ${addresses.dns4} ${addresses.tun6} ${addresses.dns6}")
        writer.println("mtu $mtu first-hop ${firstHops.first ?: "-"} ${firstHops.second ?: "-"}")
        writer.println("mtu-narrowest ${TunnelState.narrowestMtu(this) ?: "-"}")
        writer.println("setups kept $setupsKept anew $setupsAnew")
        writer.println("setups-skipped $setupsSkipped")
        writer.println("returned ${if (returning) "by-itself" else "no"} in-a-row ${TunnelState.returns(this)}")
        writer.println("counters ${ProxyFacts.dumpedCounters(Engine.nativeCounters(), debuggable).joinToString(" ")}")
        writer.println("counters-since $countersSince")
        writer.println("organisations ${Engine.nativeOrganisations().ifEmpty { "none" }}")
        val log = ConnectionLog.of(this)
        val counts = log.counts()
        writer.println(
            "log retention ${log.retentionDays} days ${counts.days} records ${counts.records} key-rows ${counts.keys} " +
                "key ${log.hasKey} lock ${log.lockNow().name.lowercase().replace('_', '-')} failures ${log.failures} " +
                "skipped ${log.skippedRecords}",
        )
        if (debuggable) {
            // What "Now" says of the stretches without the tunnel, and the list of apps left out (lab/handover); before what is
            // asked below changes them.
            writer.println("left-out-turn ${leftOutTurn.word} waits ${LeftOut.of(this).apps != leftOutTaken}")
            writer.println("routes ${if (setup?.wholeRoutes == false) "halves" else "whole"}")
            writer.println("quiet-moment ${if (quiet == null) "none" else "looked-for"}")
            // Whether Android's filter holds Advanced itself, as its own test last said; `own-filter-ask` has it asked now.
            writer.println("own-filter asked $ownFilterAsked said ${ownFilterSaid?.word ?: "-"} notice ${Notices.shown(this, Notices.Kind.CUT_OFF)}")
            if ("own-filter-ask" in args.orEmpty()) {
                main.post(::askOwnFilter)
                writer.println("own-filter-ask asked")
            }
            val stretches = Stretches.told.value
            writer.println("stretches ${stretches.stretches.size + stretches.dropped}")
            // Each with when it began, by the phone's clock, for the check to lay beside what an app saw; and whether a setup again
            // is still looked at, whose stretch is then not told yet.
            for (one in stretches.stretches) writer.println("stretch ${if (one.most == null) one.why.name.lowercase() else "unseen"} ${one.lasted ?: one.most ?: "-"} ${one.at ?: "-"}")
            writer.println("stretch-watched ${if (gaps.watched) "yes" else "no"}")
            // W6's DNS spike (docs/spikes/2026-11-shared-dns-cache.md): answers with a time to live of 0.
            val uncached = args.orEmpty().indexOf("dns-uncached").takeIf { it >= 0 }?.let { args?.getOrNull(it + 1) }
            when (uncached) {
                "on" -> Engine.nativeUncacheAnswers(true).also { writer.println("dns-uncached on") }
                "off" -> Engine.nativeUncacheAnswers(false).also { writer.println("dns-uncached off") }
            }
            // The tunnel set up again with the spare or the common addresses, by the same path as a network that comes to
            // clash (ADR 0041); "auto" leaves the choice to the networks again, which keep what it has unless one clashes.
            val force = args.orEmpty().indexOf("addresses-force").takeIf { it >= 0 }?.let { args?.getOrNull(it + 1) }
            if (force != null) {
                forced = when (force) {
                    "spare" -> TunnelAddresses.SPARE
                    "common" -> TunnelAddresses.COMMON
                    else -> null
                }
                main.post { setUpAgain() }
                writer.println("addresses-forced $force")
            }
            // The tunnel set up again with nothing changed, which nothing else asks for: the same addresses
            // and apps, so Android keeps its VPN network and the running engine takes the new tunnel and
            // keeps its flows (ADR 0044, unit 12b), which scripts/verify-network.sh checks on a connection
            // kept open.
            if ("setup-again" in args.orEmpty()) {
                main.post { setUpAgain(evenUnchanged = true) }
                writer.println("setup-again")
            }
            // Halves of the routes made whole now, once the lab saw Android tell of the install, by the same setup as at a
            // quiet moment some minutes after it.
            // The tunnel turned off and on again at once, as by two taps of the tile: both wait before the first is read.
            if ("off-on" in args.orEmpty()) {
                for (action in listOf(ACTION_STOP, ACTION_START)) startService(Intent(this, NetworkVpnService::class.java).setAction(action))
                writer.println("off-on asked")
            }
            // The service beside this one ended and not started again, as a maker's Android may do.
            if ("keeper-end" in args.orEmpty()) writer.println("keeper-end ${Return.endKeeper(this)}")
            // Android taken to have told of the install in as many ms from now: what follows is the network part's own.
            args.orEmpty().indexOf("routes-told").takeIf { it >= 0 }?.let { at ->
                val ms = args?.getOrNull(at + 1)?.toLongOrNull() ?: 0
                main.post {
                    tellingMs = maxOf(sinceInstall(), SystemClock.elapsedRealtime() - upSince) + ms
                    lookAtHalves()
                }
                writer.println("routes-told $ms")
            }
            // For how many ms every app is spared, in place of ten minutes, from the next wait on.
            args.orEmpty().indexOf("quiet-spare").takeIf { it >= 0 }?.let { at ->
                val ms = args?.getOrNull(at + 1)?.toLongOrNull() ?: QuietMoment.SPARE_MS
                main.post { spareMs = ms }
                writer.println("quiet-spare $ms")
            }
            if ("routes-whole" in args.orEmpty()) {
                main.post {
                    installTold = true
                    setUpAgain(forRoutes = true)
                }
                writer.println("routes-whole asked")
            }
            // The first hop measured now, as when the network beneath changes its properties, for lab/handover/run.sh, which
            // makes the emulator's own link narrower; a number after it stands for what the kernel says.
            args.orEmpty().indexOf("first-hop-measure").takeIf { it >= 0 }?.let { at ->
                val told = args?.getOrNull(at + 1)?.toIntOrNull()?.let { TunnelMtu.choose(it, null) }
                main.post { current?.let { meetFirstHop(it, told) } }
                writer.println("first-hop-measure" + (told?.let { " $it" } ?: ""))
            }
            debugDns(args.orEmpty().toList(), writer)
            debugChain(args.orEmpty().toList(), writer)
            debugTunnels(args.orEmpty().toList(), writer)
            // C1's step 1 (W9, the threat model's fixes): who Android names behind a port of the phone (OwnerProbe).
            OwnerProbe.dump(connectivity, args.orEmpty().toList(), writer)
            // An app left out of the tunnel, or taken back, past the screen's rule that keeps the chain's tool in (C1,
            // audit J2): `left-out-set PACKAGE on|off`, for the checks of a tool left out before that rule; at once, or with
            // a third word when [LeftOutTurn] says, as the screen asks for it.
            val leaving = args.orEmpty().indexOf("left-out-set").takeIf { it >= 0 }
            val leavingApp = leaving?.let { args?.getOrNull(it + 1) }
            val leavingOut = leaving?.let { args?.getOrNull(it + 2) }
            if (leavingApp != null && (leavingOut == "on" || leavingOut == "off")) {
                val store = LeftOut.of(this)
                store.apps = if (leavingOut == "on") store.apps + leavingApp else store.apps - leavingApp
                val turn = LeftOutTurn.of(args?.getOrNull(leaving + 3))
                main.post {
                    leftOutChangedAgain()
                    if (active) changeLeftOut(turn)
                }
                writer.println("left-out-set $leavingApp $leavingOut")
            }
            if ("find-tool" in args.orEmpty()) {
                // Android runs dump on the main thread, where sockets are not allowed: the search runs
                // on a thread of its own, and this debug command waits for it.
                var found: org.visadahyu.datapavan.network.chain.ToolSearch? = null
                Thread { found = org.visadahyu.datapavan.network.chain.Tools.search(this, "dump") }.apply {
                    start()
                    join(SEARCH_WAIT_MS)
                }
                writer.println(found?.let(::describe) ?: "tool searching")
            }
            Engine.nativeFlows().lineSequence().filter { it.isNotBlank() }.forEach { writer.println("flow $it") }
            val lab = LabCommands.parse(args.orEmpty().toList())
            debugLab(lab, log, writer)
            debugBlocking(args.orEmpty().toList(), writer, lab)
            debugProxies(args.orEmpty().toList(), writer)
            debugActivity(args.orEmpty().toList(), writer)
            debugLog(log, args.orEmpty().toList(), writer)
            // The JNI bridge's error path, a line per return type (the cold paths' second pass, ADR 0053; JniErrors).
            if ("jni-errors" in args.orEmpty()) JniErrors.check().forEach(writer::println)
        }
    }

    /**
     * Debug builds only, for part 3a's emulator check (W8; ADR 0053): `blocking-set on|off` turns "Block trackers" on or
     * off and `blocking-browsers on|off` "Also block in browsers", as the screen's switches do, and each waits until the
     * engine has the setting. Then, always: `blocking on|off paused-ms N table ROWS BLOCK KEEP CODE covered N` (the
     * table as the engine read it, zeros for none or one refused, and how many UIDs are covered), one `blocking-browser
     * PACKAGE` for each browser found, one `blocking-allowed PACKAGE UNTIL` for each app allowed (the end of its hour,
     * in milliseconds since 1970), one `blocking-allowed-entry PACKAGE HOST` for each row allowed in an app until blocked
     * again, and one `blocked UID HOST LOOKUPS CONNECTIONS` for each count the engine holds in memory. The hosts are the
     * table's rows, never a destination an app reached; nothing of it goes to logcat. Before them, the A40 real-apps
     * lab's blocking command [lab], if it is one ([labBlocking]), runs, and one `blocking-forced HOST` is printed for
     * each row the lab forced to `block`, then the lines of its command.
     */
    private fun debugBlocking(args: List<String>, writer: PrintWriter, lab: LabCommand?) {
        val settings = org.visadahyu.datapavan.network.blocking.BlockingSettings.of(this)
        fun after(command: String) = args.indexOf(command).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        var changed = false
        after("blocking-set")?.takeIf { it == "on" || it == "off" }?.let {
            settings.on = it == "on"
            changed = true
        }
        after("blocking-browsers")?.takeIf { it == "on" || it == "off" }?.let {
            settings.browsers = it == "on"
            changed = true
        }
        if (changed) {
            // As the screen's change does (ACTION_APPLY_BLOCKING).
            if (active) ownersRules()
            // Android runs dump on the main thread: the handover runs on its own, and this debug command waits for it.
            try {
                blocking.apply(full = true).get(BLOCKING_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                writer.println("blocking-waiting")
            } catch (e: java.util.concurrent.ExecutionException) {
                writer.println("blocking-failed")
            }
        }
        val labLines = lab?.takeIf { it.blocking }?.let { labBlocking(it, settings) }.orEmpty()
        val facts = org.visadahyu.datapavan.network.blocking.BlockingState.facts.value
            ?: org.visadahyu.datapavan.network.blocking.BlockingFacts.NONE
        val now = System.currentTimeMillis()
        val paused = settings.pausedUntil(now)?.let {
            org.visadahyu.datapavan.network.blocking.Allowances.left(it, now, org.visadahyu.datapavan.network.blocking.BlockingSettings.PAUSE_MS)
        } ?: 0L
        val counts = facts.counts.takeIf { it.size == 4 } ?: IntArray(4)
        org.visadahyu.datapavan.network.blocking.LabForce.hosts.sorted().forEach { writer.println("blocking-forced $it") }
        labLines.forEach(writer::println)
        writer.println(
            "blocking ${if (settings.on) "on" else "off"} paused-ms $paused table ${counts.joinToString(" ")} covered ${facts.covered.size}",
        )
        // Under ADR 0047's profile, whether the code-dependent grades wait for a check of the apps (W9, part 3).
        writer.println("blocking-grades ${if (facts.gradesWait) "wait" else "ready"}")
        facts.browsers.forEach { writer.println("blocking-browser $it") }
        settings.appsAllowed(now).toSortedMap().forEach { (name, until) -> writer.println("blocking-allowed $name $until") }
        settings.entriesAllowed().sortedWith(compareBy({ it.first }, { it.second }))
            .forEach { (name, host) -> writer.println("blocking-allowed-entry $name $host") }
        org.visadahyu.datapavan.network.blocking.Tallies.parse(Engine.nativeBlocked())
            .forEach { writer.println("blocked ${it.uid} ${it.host} ${it.lookups} ${it.connections}") }
        // Internet per app (ADR 0067): each choice by package, then what the engine refused by UID, -1 for what has no name.
        val internet = org.visadahyu.datapavan.network.internet.InternetSettings.of(this)
        internet.choices().toSortedMap().forEach { (name, choice) ->
            writer.println("internet $name ${choice.use.word} wifi=${!choice.offWifi} mobile=${!choice.offMobile} shown=${choice.whileShown}")
        }
        internet.allowed(now).toSortedMap().forEach { (name, until) -> writer.println("internet-allowed $name $until") }
        // Apps installed from now on (ADR 0070): what they start with, how many are kept as there, who is not looked at yet, and who has not tried.
        writer.println("internet-new ${internet.forNew.word} there ${internet.there()?.size ?: "none"} waits ${newApps?.waits()?.sorted()?.joinToString(",")?.ifEmpty { "none" } ?: "off"} came $newCame")
        internet.newcomers().toSortedMap().forEach { (name, why) -> writer.println("internet-newcomer $name ${why.word}") }
        org.visadahyu.datapavan.network.internet.InternetTries.parse(Engine.nativeInternetTries()).toSortedMap()
            .forEach { (uid, tries) -> writer.println("internet-tries $uid $tries") }
    }

    /**
     * Debug builds only, for the A40 real-apps lab: [command], one of tracker blocking's lab commands
     * ([LabCommand.blocking]). A command that changes blocking starts as a job on the lab's blocking worker, one at a
     * time in their order, and gives `blocking-started N` at once: dumpsys cuts a service's dump after 5 s, so the dump
     * never waits for the handover (the lab's review, R9). The job applies the change as the "Now" screen does, by the
     * same [BlockingSettings] calls and the handover with `full` false; `blocking-switch` and the forced arm
     * ([org.visadahyu.datapavan.network.blocking.LabForce]) hand over with `full` true, which reads the table's bytes
     * again; and it waits at most [BLOCKING_WAIT_MS] for the handover. `blocking-poll N` gives `blocking-running N` while
     * the job runs, `blocking-lost N` where this process knows no job N, and once it is done its lines:
     * `blocking-refused HOST` for each host the table does not hold, which the handover would drop and which is not
     * kept, `blocking-forced-cleared`, `blocking-force-failed` where the forced table's handover did not give the engine
     * a new reading with every forced row `block` and the block count risen by the rows newly forced (a refused table,
     * or a handover that threw), `blocking-waiting` or `blocking-failed` as `blocking-set` prints them, then
     * `blocking-done N`. The lines go before the blocking lines.
     */
    private fun labBlocking(command: LabCommand, settings: org.visadahyu.datapavan.network.blocking.BlockingSettings): List<String> {
        if (command is LabCommand.BlockingPoll) {
            return when (val polled = labJobs.poll(LAB_BLOCKING, command.n)) {
                is LabJobs.Polled.Done -> polled.lines + "blocking-done ${command.n}"
                LabJobs.Polled.Running -> listOf("blocking-running ${command.n}")
                LabJobs.Polled.Lost -> listOf("blocking-lost ${command.n}")
            }
        }
        val n = labBlockingJobs.incrementAndGet()
        val job = labWorker(LAB_BLOCKING).submit(java.util.concurrent.Callable { labBlockingJob(command, settings) })
        labJobs.add(LAB_BLOCKING, n, job, listOf("blocking-failed"))
        return listOf("blocking-started $n")
    }

    /** The work of a lab blocking command ([labBlocking]), on the lab's blocking worker: the lines its poll gives. */
    private fun labBlockingJob(command: LabCommand, settings: org.visadahyu.datapavan.network.blocking.BlockingSettings): List<String> {
        val lines = mutableListOf<String>()
        val before = org.visadahyu.datapavan.network.blocking.BlockingState.facts.value
        val table = before?.table?.takeIf { it.rows.isNotEmpty() }
            ?: org.visadahyu.datapavan.network.blocking.BlockingFacts.read(this, settings.browsers, covering = false, hand = null).table
        fun held(hosts: List<String>): List<String> {
            val (known, refused) = hosts.partition { table.row(it) != null }
            refused.forEach { lines += "blocking-refused $it" }
            return known
        }
        val now = System.currentTimeMillis()
        var forcedNew = emptyList<String>()
        val full = when (command) {
            is LabCommand.Switch -> true.also { settings.on = command.on }
            is LabCommand.AllowApp -> false.also { settings.allowApp(command.packageName, now) }
            is LabCommand.BlockApp -> false.also { settings.blockAppAgain(command.packageName) }
            is LabCommand.AllowEntries -> false.also { settings.allowEntries(command.packageName, held(command.hosts)) }
            is LabCommand.BlockEntries -> false.also { settings.blockEntriesAgain(command.packageName, held(command.hosts)) }
            is LabCommand.Force -> true.also {
                val hosts = held(command.hosts)
                forcedNew = hosts - org.visadahyu.datapavan.network.blocking.LabForce.hosts
                org.visadahyu.datapavan.network.blocking.LabForce.force(hosts)
            }
            LabCommand.ForceClear -> true.also {
                org.visadahyu.datapavan.network.blocking.LabForce.clear()
                lines += "blocking-forced-cleared"
            }
            else -> return lines
        }
        try {
            blocking.apply(full = full).get(BLOCKING_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (command is LabCommand.Force && !forceHeld(before, forcedNew)) lines += "blocking-force-failed"
        } catch (e: java.util.concurrent.TimeoutException) {
            lines += "blocking-waiting"
        } catch (e: java.util.concurrent.ExecutionException) {
            lines += "blocking-failed"
        }
        return lines
    }

    /**
     * Whether the forced arm's handover took (the lab's review, minor 5): the engine was handed a new reading (the
     * handover catches what it throws and keeps the old one), its counts are not empty (a table it refused), every forced
     * row is `block` in it, and its block count rose by the [forcedNew] rows that were not `block` [before].
     */
    private fun forceHeld(before: org.visadahyu.datapavan.network.blocking.BlockingFacts?, forcedNew: List<String>): Boolean {
        val after = org.visadahyu.datapavan.network.blocking.BlockingState.facts.value ?: return false
        if (after === before || after.counts.size != 4) return false
        val block = org.visadahyu.datapavan.network.blocking.BlockingTable.Grade.BLOCK
        if (org.visadahyu.datapavan.network.blocking.LabForce.hosts.any { after.table.row(it)?.grade != block }) return false
        if (before == null || before.counts.size != 4) return true
        val rose = forcedNew.count { before.table.row(it)?.grade != block }
        return after.counts[1] >= before.counts[1] + rose
    }

    /**
     * Debug builds only, for the A40 real-apps lab (scripts/real-apps/FORMAT.md, section 2; one command a call):
     * `lab-trace start [CAPACITY]|stop|drain|status|poll N`, the engine's burst trace ([LabTrace]), whose drain writes
     * `trace-N.bin` to the lab's folder; `lab-packets start UID[,UID...] [CAPACITY]|stop|drain|status|poll N`, its packet
     * trace for the shapes lab, of those apps alone, whose drain writes `packets-N.bin` there; `log-json FROM_MS TO_MS` and `log-json-poll N`, the log's records of the window,
     * to `log-N.jsonl` there; and `lab-state`. The lab's folder is `noBackupFilesDir/lab`, which the runner reads with
     * `run-as` and empties; a file appears there whole or not at all. A lab command whose arguments are not its own
     * prints its `lab-usage` line. Tracker blocking's lab commands run among the blocking lines ([debugBlocking]).
     * Nothing here waits: what takes time runs as a job on a worker of the lab's, and its poll says when it is done,
     * since dumpsys cuts a service's dump after 5 s. Nothing here prints a destination an app reached: `log-json`,
     * which exists to export the log, writes it to its file alone.
     */
    private fun debugLab(command: LabCommand?, log: ConnectionLog, writer: PrintWriter) {
        when (command) {
            is LabCommand.Trace -> labTrace(command, writer)
            is LabCommand.TracePoll -> command.of.run {
                labPoll(files, command.n, "$word drain-running", "$word drain-lost", writer)
            }
            is LabCommand.LogJson -> labLogJson(command, log, writer)
            is LabCommand.LogJsonPoll -> labPoll(LAB_LOG, command.n, "log-json-running", "log-json-lost", writer)
            LabCommand.State -> labState(writer)
            LabCommand.Kept -> writer.println(LabTrace.call(LabCommands.KEPT_CODE)?.toString(Charsets.UTF_8)?.trimEnd() ?: "lab-kept absent")
            is LabCommand.Usage -> writer.println(command.line)
            else -> Unit
        }
    }

    /** A poll of the lab's job [n] of [kind]: its lines once done, else `RUNNING N` or, where this process knows no such job, `LOST N`. */
    private fun labPoll(kind: String, n: Int, running: String, lost: String, writer: PrintWriter) {
        when (val polled = labJobs.poll(kind, n)) {
            is LabJobs.Polled.Done -> polled.lines.forEach(writer::println)
            LabJobs.Polled.Running -> writer.println("$running $n")
            LabJobs.Polled.Lost -> writer.println("$lost $n")
        }
    }

    /**
     * `lab-trace`: `lab-trace started CAPACITY`, `lab-trace stopped`, `lab-trace on|off FILL CAPACITY EPOCH`; for a
     * drain, the engine's events are taken at once and `lab-trace drain-started N EVENTS DROPPED` printed, while the
     * lab's trace worker writes `trace-N.bin`: `lab-trace poll N` then gives `lab-trace drained N EVENTS DROPPED` once it
     * is written, `lab-trace drain-failed N` if it could not be (its events are then lost),
     * `lab-trace drain-running N` before, and `lab-trace drain-lost N` where this process knows no drain N. A drain
     * whose events cannot be filed at all prints `lab-trace drain-failed`. `lab-trace absent` with a library built
     * without the trace. `lab-packets` answers with its own word and `packets-N.bin`; its status ends with one number more,
     * the packets that were not of its apps; it prints `lab-packets refused` where the engine refuses a start, and
     * `lab-packets drain-failed` also where the trace has no file to give, never started or its last one given.
     */
    private fun labTrace(command: LabCommand.Trace, writer: PrintWriter) {
        val word = command.of.word
        val answer = LabTrace.call(command.code, command.capacity.toLong(), command.uids.toIntArray())
        if (answer == null) {
            writer.println("$word absent")
            return
        }
        if (command.action == LabCommand.Trace.Action.DRAIN) {
            val files = command.of.files
            val drained = LabCommands.drained(answer, command.of)
            val n = drained?.let { labNumber(files, ".bin") }
            if (drained == null || n == null) {
                writer.println("$word drain-failed")
                return
            }
            val done = "$word drained $n ${drained.first} ${drained.second}"
            val job = labWorker(files).submit(
                java.util.concurrent.Callable {
                    val written = labWrite("$files-$n.bin") { out -> out.write(answer) }
                    listOf(if (written) done else "$word drain-failed $n")
                },
            )
            labJobs.add(files, n, job, listOf("$word drain-failed $n"))
            writer.println("$word drain-started $n ${drained.first} ${drained.second}")
            return
        }
        val status = LabCommands.status(answer, command.of)
        writer.println(
            when {
                status == null -> "$word refused"
                command.action == LabCommand.Trace.Action.START -> "$word started ${status.capacity}"
                command.action == LabCommand.Trace.Action.STOP -> "$word stopped"
                else -> "$word ${if (status.on) "on" else "off"} ${status.fill} ${status.capacity} ${status.epoch}" +
                    status.others?.let { " $it" }.orEmpty()
            },
        )
    }

    /**
     * `log-json`: prints `log-json-started N` at once and, as a job on the lab's log worker, flushes the log as
     * `log-flush` does and writes every record of the local days the window touches whose span overlaps it to
     * `log-N.jsonl`, one [org.visadahyu.datapavan.network.log.LogJson] line each. `log-json-poll N` then gives, once it
     * is done, one `log-json-locked DAY` for each day whose key was not open (an earlier day on a locked phone) and
     * `log-json N COUNT`, or `log-json-failed N` if the file could not be written; `log-json-running N` before, and
     * `log-json-lost N` where this process knows no export N. `log-json-failed 0` where the lab's folder cannot be made.
     */
    private fun labLogJson(command: LabCommand.LogJson, log: ConnectionLog, writer: PrintWriter) {
        val n = labNumber("log", ".jsonl")
        if (n == null) {
            writer.println("log-json-failed 0")
            return
        }
        val job = labWorker(LAB_LOG).submit(
            java.util.concurrent.Callable {
                val locked = mutableListOf<Long>()
                var count = 0L
                val written = try {
                    Engine.nativeFlushLog()
                    log.settle()
                    labWrite("log-$n.jsonl") { out ->
                        val text = out.bufferedWriter(Charsets.UTF_8)
                        for (day in log.dayOf(command.from)..log.dayOf(command.to)) {
                            val records = log.read(day)
                            if (records == null) {
                                locked += day
                                continue
                            }
                            for (record in records) {
                                if (!org.visadahyu.datapavan.network.log.LogJson.overlaps(record, command.from, command.to)) continue
                                text.write(org.visadahyu.datapavan.network.log.LogJson.line(record))
                                text.write("\n")
                                count++
                            }
                        }
                        text.flush()
                    }
                } catch (e: RuntimeException) {
                    false
                }
                if (written) locked.map { "log-json-locked $it" } + "log-json $n $count" else listOf("log-json-failed $n")
            },
        )
        labJobs.add(LAB_LOG, n, job, listOf("log-json-failed $n"))
        writer.println("log-json-started $n")
    }

    /** The lab's jobs that outlast a dump, by kind and number ([LabJobs]). */
    private val labJobs = LabJobs()

    /** The numbers of the lab's blocking jobs in this process. */
    private val labBlockingJobs = java.util.concurrent.atomic.AtomicInteger()

    /** The lab's workers, one thread each, by kind: a kind's jobs run one at a time in the order they came. */
    private val labWorkers = HashMap<String, java.util.concurrent.ExecutorService>()

    private fun labWorker(kind: String): java.util.concurrent.ExecutorService = synchronized(labWorkers) {
        labWorkers.getOrPut(kind) {
            java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "lab-$kind").apply { isDaemon = true } }
        }
    }

    /**
     * `lab-state`: the trace's state, whether Datapavan is exempt from battery optimisation, the apps left out of the
     * tunnel by package (`-` for none), and the trace's epoch (`-` with no trace): what the dump's other lines lack.
     */
    private fun labState(writer: PrintWriter) {
        val status = LabTrace.call(LabCommand.Trace.Action.STATUS.code)?.let(LabCommands::status)
        writer.println("lab-state trace ${status?.let { if (it.on) "on" else "off" } ?: "absent"}")
        val power = getSystemService(android.os.PowerManager::class.java)
        writer.println("lab-state exempt ${if (power?.isIgnoringBatteryOptimizations(packageName) == true) "yes" else "no"}")
        writer.println("lab-state left-out ${LeftOut.of(this).apps.sorted().joinToString(" ").ifEmpty { "-" }}")
        writer.println("lab-state epoch ${status?.epoch ?: "-"}")
    }

    /** The last number given to a lab file of each kind in this process, by kind ([LabCommands.next]). */
    private val labNumbers = HashMap<String, Int>()

    /** The lab's folder in the app's no-backup files (scripts/real-apps/FORMAT.md). */
    private val labFolder: java.io.File get() = java.io.File(noBackupFilesDir, LabCommands.FOLDER) // Stores: NETWORK_LAB

    /** The number of the next lab file `PREFIX-N.SUFFIX`, taken now; null where the lab's folder cannot be made. */
    private fun labNumber(prefix: String, suffix: String): Int? = synchronized(labNumbers) {
        val folder = labFolder
        if (!folder.isDirectory && !folder.mkdirs()) return null
        LabCommands.next(folder.list().orEmpty().toList(), prefix, suffix, labNumbers[prefix] ?: 0).also { labNumbers[prefix] = it }
    }

    /**
     * Writes the lab's file [name] with [write]: to a `.part` file first, renamed once whole, so that the runner never
     * reads half a file. Whether it was written.
     */
    private fun labWrite(name: String, write: (java.io.OutputStream) -> Unit): Boolean {
        val part = java.io.File(labFolder, "$name.part")
        val written = try {
            part.outputStream().use(write)
            part.renameTo(java.io.File(labFolder, name))
        } catch (e: IOException) {
            false
        }
        if (!written) part.delete()
        return written
    }

    /**
     * Debug builds only, for scripts/verify-proxies.sh (ADR 0052): `messenger-client FAMILY PACKAGE` adds a package of
     * this project's own (`org.visadahyu.datapavan.` and after) to the clients of `telegram`, `whatsapp` or `signal`,
     * and refuses any other, so that a real app is never read as another's; `messenger-clear` takes them away; and (the
     * proxy record's unit C) `proxy-log PACKAGE on|off` turns the user's choice "Log where APP connects through a
     * proxy" on or off for the app of a package of this project's own
     * ([org.visadahyu.datapavan.network.proxy.LoggedApps.debugAllowed]), every package of its UID with it, as the
     * screens do, and refuses any other; and (unit D, D8) `tool-log PACKAGE on|off` likewise for the choice "Log where
     * TOOL connects for itself", by the same rule. Then, always, the kept flows that went through a proxy, one
     * `flow-proxy` line each (no credential: none is kept); `proxy-logged UID...` (or `-`), the chosen apps' UIDs the last
     * hand-over gave the engine; `proxy-logged-tools UID...` (or `-`), the chosen tools' UIDs it gave; `proxy-tools
     * read=N chosen=PACKAGE UID...` (or `-` for none), how many readings of the tools this run published, the chain's
     * tool the last one counted, and the tools the last hand-over gave, the chain's among them, for the chain shard's
     * wait after the chain is turned off (audit-D m14);
     * and on Android 15 and later one `proxy-sandbox UID SANDBOX` for each, the SDK Runtime's UID Android
     * gives that app, for the check that the engine's rule matches Android's; `proxy-handed COUNT`, the hand-overs so
     * far; one `proxy-ended PACKAGE WHY` for each choice that ended without the user while the process lives
     * (`installed-again`, `shared`, `tool` or `removed`); and one `packages-handed PACKAGE COUNT` for each package
     * whose change ran a hand-over, for the checks of an update and a reinstall (review C-rest 6 and 11).
     */
    private fun debugProxies(args: List<String>, writer: PrintWriter) {
        val at = args.indexOf("messenger-client")
        if (at >= 0) {
            val family = MESSENGER_FAMILIES.indexOf(args.getOrNull(at + 1))
            val name = args.getOrNull(at + 2).orEmpty()
            if (family >= 0 && name.startsWith("org.visadahyu.datapavan.")) {
                main.post {
                    debugClients[name] = family
                    if (active) applyProxies()
                }
                writer.println("messenger-client ${MESSENGER_FAMILIES[family]} $name")
            } else {
                writer.println("messenger-client refused")
            }
        }
        // "Log where these apps connect", as the screen's switch sets it, for the check that an app's own proxy follows it.
        when (args.indexOf("log-destinations").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }) {
            "on", "off" -> {
                val on = args[args.indexOf("log-destinations") + 1] == "on"
                main.post {
                    org.visadahyu.datapavan.network.chain.ChainSettings.of(this).logDestinations = on
                    if (active) applyRoutes()
                }
                writer.println("log-destinations ${if (on) "on" else "off"}")
            }
        }
        if ("messenger-clear" in args) {
            main.post {
                debugClients.clear()
                if (active) applyProxies()
            }
            writer.println("messenger-clear")
        }
        val choosing = args.indexOf("proxy-log")
        if (choosing >= 0) {
            val name = args.getOrNull(choosing + 1).orEmpty()
            val how = args.getOrNull(choosing + 2)
            val packages = org.visadahyu.datapavan.network.proxy.LoggedApps.packages(packageManager)
            val uid = packages.uidOf(name)
            if (org.visadahyu.datapavan.network.proxy.LoggedApps.debugAllowed(name) && uid != null && (how == "on" || how == "off")) {
                // The store asks this service, while it runs, to hand the choice again.
                val store = org.visadahyu.datapavan.network.proxy.LoggedApps.of(this)
                if (how == "on") {
                    store.choose(org.visadahyu.datapavan.network.proxy.LoggedApps.entriesOfUid(packages, uid))
                } else {
                    store.stop(packages.packagesOf(uid) + name)
                }
                writer.println("proxy-log $name $how")
            } else {
                writer.println("proxy-log refused")
            }
        }
        val toolChoosing = args.indexOf("tool-log")
        if (toolChoosing >= 0) {
            val name = args.getOrNull(toolChoosing + 1).orEmpty()
            val how = args.getOrNull(toolChoosing + 2)
            val packages = org.visadahyu.datapavan.network.proxy.LoggedApps.packages(packageManager)
            val uid = packages.uidOf(name)
            if (org.visadahyu.datapavan.network.proxy.LoggedApps.debugAllowed(name) && uid != null && (how == "on" || how == "off")) {
                // As the screens write it: the store asks this service, while it runs, to hand the choice again.
                val store = org.visadahyu.datapavan.network.proxy.LoggedApps.of(this)
                val tool = org.visadahyu.datapavan.network.proxy.LoggedApps.Kind.TOOL
                if (how == "on") {
                    store.choose(org.visadahyu.datapavan.network.proxy.LoggedApps.entriesOfUid(packages, uid), tool)
                } else {
                    store.stop(packages.packagesOf(uid) + name, tool)
                }
                writer.println("tool-log $name $how")
            } else {
                writer.println("tool-log refused")
            }
        }
        Engine.nativeFlowProxies().lineSequence().filter { it.isNotBlank() }.forEach { writer.println("flow-proxy $it") }
        writer.println("proxy-logged ${loggedHanded.joinToString(" ").ifEmpty { "-" }}")
        writer.println("proxy-logged-tools ${toolsLoggedHanded.joinToString(" ").ifEmpty { "-" }}")
        // The log switch as the engine is handed it and as stored (W9, part 3: off under the profile whatever is stored).
        val chainSettings = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        writer.println(
            "log-switch ${if (chainSettings.logDestinationsInEffect) "on" else "off"} stored ${if (chainSettings.logDestinations) "on" else "off"}",
        )
        writer.println("proxy-tools read=$toolsReadings chosen=${toolsReadChosen ?: "-"} ${toolsHanded.joinToString(" ").ifEmpty { "-" }}")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            for (uid in loggedHanded) writer.println("proxy-sandbox $uid ${android.os.Process.getSdkSandboxUidForAppUid(uid)}")
        }
        writer.println("proxy-handed $proxiesHanded")
        for ((name, why) in org.visadahyu.datapavan.network.proxy.LoggedApps.of(this).ended().toSortedMap()) {
            writer.println("proxy-ended $name ${why.name.lowercase().replace('_', '-')}")
        }
        for ((name, count) in debugPackagesHanded.toSortedMap()) writer.println("packages-handed $name $count")
        writer.println("proxy-on-link ${Engine.nativeProxyOnLink()}")
        // What "Now" holds of Android's own setting (the proxy record's unit B): the whole phone's, the network's, the PAC
        // handler's UID and the tools' count.
        org.visadahyu.datapavan.network.proxy.ProxyContext.state.value.let { context ->
            fun word(setting: org.visadahyu.datapavan.network.proxy.AndroidProxy.Setting?) = when (setting) {
                null -> "-"
                is org.visadahyu.datapavan.network.proxy.AndroidProxy.Setting.Pac -> "pac"
                is org.visadahyu.datapavan.network.proxy.AndroidProxy.Setting.Server -> "${setting.host}:${setting.port}"
            }
            writer.println(
                "proxy-context global=${word(context.android.global)} network=${word(context.android.network)} " +
                    "pac-handler=${context.pacHandler ?: "-"} tools=${context.tools.size}",
            )
        }
    }

    /**
     * Debug builds only, for scripts/verify-activity.sh (ADR 0046): `activity-read` has the tracker read the
     * apps' states now and waits until the engine has them. Then, always, what the live view would draw,
     * with no destination: `activity-states` says what the last reading knew (`states`, `no-access`,
     * `locked`, or `none-yet`), how far it told, how many readings the tracker told, and the screen;
     * `activity-late` how many usage events came later than a reading's margin, and the latest by how much; one
     * `activity-app` line for each app, its UID (`-` for flows of no app), its state now (an
     * [org.visadahyu.datapavan.network.log.AppState] name, which says why where there is none), whether it is
     * the user's tool and whether it went through it, how many destinations it reached, whether some of a tool's bytes
     * have no place in the windows (`servers-hidden`, the proxy record's unit D), and its bytes up and
     * down in each window (`10m`, `1h`, `screen`, and `off`, while the screen was off), for each column: no
     * state, in use, with its notification, in the background, not told yet, then the bytes in no state by
     * why (no usage access, no events, told too late, no app, not told); after it, for an app's own proxies, one
     * `activity-proxy` line each, and (unit D, audit-D M5) for a circumvention tool's places with no proxy, the chain's
     * tool's or another's that the last hand-over named, one `activity-place UID ADDRESS:PORT FLAGS named-by=N NAME
     * 10m=UP/DOWN` line each, FLAGS `v` for a place shown here only, for its window, or `-`; and `activity-off` the window
     * while the screen was off, when the screen went off and came on again (0 for none, and while still off).
     * `activity-clear` first clears the live view's memory, as ADR 0047's profile will at each screen-off,
     * and says so; `activity-tracker [HOST PORT]` reads the table of trackers from the data pack, says how many
     * trackers, alternatives and refused alternatives it holds, and which trackers it finds for the host given,
     * a test's own (W5's third part).
     */
    private fun debugActivity(args: List<String>, writer: PrintWriter) {
        if ("activity-read" in args) {
            writer.println("activity-read ${tracker?.readNow(ACTIVITY_READ_WAIT_MS) ?: false}")
        }
        if ("activity-clear" in args) {
            NetworkProcess.forgetLive(this, goesOn = true)
            writer.println("activity-cleared")
        }
        // The table of trackers from the data pack the audit verifies, as "Now" reads it, and what it finds for
        // one host and port given (W5's third part): no destination of any app is printed.
        val asked = args.indexOf("activity-tracker").takeIf { it >= 0 }
        if (asked != null) {
            val read = NowActivity.loadTables(this)
            writer.println("activity-trackers ${read.joinToString(" ").ifEmpty { "none" }}")
            val host = args.getOrNull(asked + 1)
            val port = args.getOrNull(asked + 2)
            if (host != null && port != null) {
                val matches = NowActivity.matchTrackers(listOf("$host\t$port")).values.flatten()
                writer.println("activity-tracker ${matches.map { it.name }.distinct().joinToString(",").ifEmpty { "-" }}")
            }
        }
        val snapshot = org.visadahyu.datapavan.network.activity.Snapshot.parse(Engine.nativeActivity()) ?: return
        val known = when (snapshot.known) {
            org.visadahyu.datapavan.network.activity.Snapshot.STATES -> "states"
            org.visadahyu.datapavan.network.activity.Snapshot.NO_ACCESS -> "no-access"
            org.visadahyu.datapavan.network.activity.Snapshot.LOCKED -> "locked"
            else -> "none-yet"
        }
        val screen = when (snapshot.screen) {
            org.visadahyu.datapavan.network.activity.Snapshot.SCREEN_ON -> "on"
            org.visadahyu.datapavan.network.activity.Snapshot.SCREEN_OFF -> "off"
            else -> "unknown"
        }
        writer.println(
            "activity-states $known told-until ${snapshot.toldUntil} readings ${tracker?.readings ?: 0} " +
                "screen $screen since ${snapshot.screenOnSince}",
        )
        // The usage events that came into Android's record later than a reading's margin, and the latest by
        // how much, for the lab's measure of how late they come (review b3 of W5's second part, fresh, m1).
        val (late, latest) = tracker?.late ?: (0 to 0L)
        writer.println("activity-late $late latest-ms $latest")
        writer.println("activity-off ${snapshot.offFrom} ${snapshot.offUntil}")
        val windows = listOf("10m", "1h", "screen", "off")
        // The tools the last hand-over named, the chain's among them (unit D), and the chain's tool by the snapshot's own bit.
        val tools = toolsHanded.toSet()
        for (app in snapshot.apps) {
            val bytes = windows.indices.joinToString(" ") { window ->
                windows[window] + "=" + (0 until org.visadahyu.datapavan.network.activity.Snapshot.COLUMNS)
                    .joinToString(",") { "${app.up(window, it)}/${app.down(window, it)}" }
            }
            writer.println(
                "activity-app ${app.uid ?: "-"} now=${org.visadahyu.datapavan.network.log.AppState.name(app.now)} " +
                    "tool=${if (app.isTool) 1 else 0} through-tool=${if (app.throughTool) 1 else 0} " +
                    "places=${app.destinations.size} servers-hidden=${if (app.serversHidden) 1 else 0} $bytes",
            )
            // An app's own proxies as "Now" holds them (ADR 0052): its kind, what was asked and the proxy's name where kept,
            // and the place's bytes up and down in the last 10 minutes, by which scripts/verify-proxies.sh tells a flow
            // opened after the switch went off from an earlier one that reached the same first hop.
            val tenMinutes = org.visadahyu.datapavan.network.activity.Snapshot.TEN_MINUTES * 2
            for (place in app.destinations) {
                val proxy = place.proxy ?: continue
                writer.println(
                    "activity-proxy ${app.uid ?: "-"} ${proxyWords(proxy, place.shownOnly)} " +
                        "${place.address.hostAddress}:${place.port} " +
                        "named-by=${place.namedBy} ${place.name.ifEmpty { "-" }} " +
                        "10m=${place.bytes[tenMinutes]}/${place.bytes[tenMinutes + 1]}",
                )
            }
            // A circumvention tool's own places, with no proxy (unit D, audit-D M5): the chain shard counts them by address
            // and port, and reads whether each is shown here only.
            if (app.isTool || app.uid in tools) {
                for (place in app.destinations) {
                    if (place.proxy != null) continue
                    writer.println(
                        "activity-place ${app.uid ?: "-"} ${place.address.hostAddress}:${place.port} " +
                            "${if (place.shownOnly) "v" else "-"} named-by=${place.namedBy} ${place.name.ifEmpty { "-" }} " +
                            "10m=${place.bytes[tenMinutes]}/${place.bytes[tenMinutes + 1]}",
                    )
                }
            }
        }
    }

    /**
     * Debug builds only, for W6's end-to-end test: `chain HOST PORT TOOL_UID udp|no-udp all|UID,UID
     * [USER PASSWORD]` turns chaining on through the SOCKS5 proxy at HOST and PORT, and `unchain` turns
     * it off. Each prints `chain on` or `chain off`; credentials are never printed.
     *
     * `chain-stored on|off [all|PACKAGE,PACKAGE]` turns the chain's stored setting on, for every app or for the apps
     * named by package, or off, as the screen's switch does, and hands every route as that switch's change does
     * ([applyRoutes]: the known apps with them), so that the service's own search finds the tool and chains through it,
     * for scripts/verify-tool-port.sh's check of the search a refusal wakes (the review's E10) and for ADR 0058's checks,
     * which route apps the user's way; it prints `chain-stored on` or `chain-stored off`, and the tool the chain last
     * went through as `chain-tool PORT` once a search found it (no host, no package).
     */
    private fun debugChain(args: List<String>, writer: PrintWriter) {
        val storedAt = args.indexOf("chain-stored").takeIf { it >= 0 }
        val stored = storedAt?.let { args.getOrNull(it + 1) }
        if (stored == "on" || stored == "off") {
            val settings = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
            // The apps as the chain screen keeps them, by package (ADR 0058's checks), or every app.
            val chosen = storedAt.let { args.getOrNull(it + 2) }
                ?.takeIf { stored == "on" && it != "all" && it.matches(Regex("[A-Za-z0-9._,]+")) }
                ?.split(',')?.filter { it.isNotEmpty() }?.toSet()
            settings.allApps = chosen == null
            if (chosen != null) settings.apps = chosen
            settings.on = stored == "on"
            main.post {
                if (!active) return@post
                applyRoutes()
                ownersTurn()
                refreshChain()
            }
            writer.println("chain-stored $stored")
        }
        if ("chain-tool" in args) {
            writer.println("chain-tool ${org.visadahyu.datapavan.network.chain.ChainSettings.of(this).lastTool?.port?.takeIf { toolConfirmed } ?: "-"}")
        }
        if ("unchain" in args) {
            Engine.nativeChain("", 0, null, null, 0, null, udp = false, logDestinations = false)
            writer.println("chain off")
            return
        }
        val at = args.indexOf("chain").takeIf { it >= 0 } ?: return
        val (host, port, tool, udp, apps) = args.drop(at + 1).take(5).takeIf { it.size == 5 } ?: return
        val user = args.getOrNull(at + 6)?.toByteArray()
        val password = args.getOrNull(at + 7)?.toByteArray()
        val uids = if (apps == "all") null else apps.split(',').mapNotNull { it.toIntOrNull() }.toIntArray()
        val on = Engine.nativeChain(
            host,
            port.toIntOrNull() ?: 0,
            user,
            password,
            tool.toIntOrNull() ?: -1,
            uids,
            udp = udp == "udp",
            logDestinations = false,
        )
        writer.println(if (on) "chain on" else "chain off")
    }

    /** Debug builds only: the apps routed through a tunnel by [debugTunnels], with their tunnels' numbers. */
    private val debugRoutes = mutableMapOf<Int, Int>()

    /**
     * Debug builds only, for W7's emulator check (scripts/verify-wireguard.sh): `tunnel-add ID FILE [local]`
     * sets the WireGuard configuration in the file FILE of the network part's private storage (its files directory,
     * which `run-as` writes) as the tunnel ID, "Local network directly" on with `local`, and prints `tunnel-set
     * ID` and a `tunnel-apps ID only|except PACKAGE` line for each app the configuration names, or `tunnel-refused
     * ID WHY`; `tunnel-remove ID` removes its configuration, its routes kept, so that its apps wait;
     * `tunnel-route UID ID` sends the app UID through the tunnel ID, or its other way with ID 0, and prints
     * `tunnel-routed UID ID`. Then, always, one `tunnel` line for each tunnel's state, with no key, address or
     * endpoint, and a `flow-route UID ROUTE COUNT` line for each app and way its kept flows went. The file's
     * bytes are zeroed once handed over; part 2 brings the import and the Keystore.
     */
    /**
     * Debug builds only, for scripts/verify-dns.sh (W8, part 1): `dns-strict on|off`, `dns-only on|off`, `dns-choice
     * odoh`, `dns-choice preset ID`, `dns-choice doh|dot AT ADDRS`, `dns-pairs SPEC|default`, `dns-notify on|off` and
     * `dns-refresh LOW HIGH|off` (seconds a target's key fetch waits after a 401) set the user's setting; `dns-apply`
     * hands the engine the tables again (the lab's, where the check put them in the network part's files) and prints
     * what it read; every one of them applies the setting. `dns-search DOMAINS` (by commas) hands the engine those
     * search domains as Android's would be, through the public suffix list, and prints `dns-search-set` and what it
     * kept. `dns-network-resolver ADDRESS:PORT|android` asks the network's resolver there in plain DNS, for the lab, in
     * place of Android's resolver of the network ([org.visadahyu.datapavan.network.dns.Exchanger.networkResolverForTests]).
     * `dns-validated on|off|android` and `dns-portal on|off|android` tell the engine the network beneath is validated or
     * not, and behind a captive portal or not, in place of what Android says, or again what Android says now, and print
     * `dns-validated-set` and `dns-portal-set` with the override or `android`; the dump's `dns-validated` and `dns-portal`
     * lines say what the engine was told.
     * `dns-only-odoh on|off` turns "Only Oblivious DoH" on or off as the screen's switch does, and `dns-pause on|off` pauses it or
     * ends its pause, and prints `dns-pause-set on|off`; the dump's `dns-only-odoh` line says what the engine has: `on`, `off`, or
     * `paused` and the seconds left.
     * `dns-times-clear` forgets the durations the engine kept, so that the dump's `dns-latency` lines read only the
     * exchanges after it (the speed budget's check, ADR 0039), and prints `dns-times-cleared`. For the DoT crash's
     * check: `dns-network-changed` raises the network beneath's generation, then tells the exchanger the network
     * changed ([org.visadahyu.datapavan.network.dns.Exchanger.networkChanged]), on the dump's own thread, which is the
     * main one, as onAvailable does on a new network (the network itself stays), and prints `dns-network-changed done`;
     * an open in flight then is not kept, and the next exchange opens a connection of the new generation.
     * `dot-connections` prints `dot-connections OPEN OPENING`, the DoT connections that take queries and the DoT opens
     * in flight;
     * `network-generation` prints `network-generation N`, the network beneath's generation.
     * `dns-proxy` prints `dns-proxy GEN ADDRESSES WHY FIRST`: the resolver's proxy for the network of GEN, its addresses
     * or `none`; `network` or `global` for the proxy it follows, the network beneath's own or Android's global one, and
     * otherwise why it follows none ([org.visadahyu.datapavan.network.dns.NetworkProxy.Why]); and which way comes
     * first, `direct-first`, `proxy-first`, `direct-only` for the global proxy while the network lets the resolver
     * connect directly ([org.visadahyu.datapavan.network.dns.DirectReach]), or `-`.
     * `dns-proxy-first` has the resolver's proxy come first, as after the proxy answered where a direct try gave none
     * ([org.visadahyu.datapavan.network.dns.ResolverProxy.answeredBy]), and prints `dns-proxy-first ADDRESS` or
     * `dns-proxy-first none`: for the measurement of Android 17's local-network grant on an emulator whose direct
     * connections cannot be refused (S2's review, M2).
     * `beneath-proxy` prints `beneath-proxy ADDRESSES WHY first=direct|proxy names=0|1 password=0|1 always=0|1
     * no-grant=0|1`: the network's own proxy as the engine has it (the proxy record's unit S2), its `address:port`s
     * comma-separated, `hold` for the switch's hold (S2's review, m2) or `none`; `network`, or why it has none, as
     * `dns-proxy`'s reasons with `global` (Android's global proxy, never the engine's); whether the proxy comes first,
     * whether names do, whether it asked for a password, all as the running engine learned them; the user's choice "Send
     * apps through this proxy"; and whether "Now" advises the local-network grant for it. It names no credential.
     * `proxy-through on|off` sets that choice for the network's own proxy as the last settle found it, as "Now"'s switch
     * does, and prints `proxy-through on|off`, or `proxy-through refused` where the settle found none: also for a
     * proxy whose name does not resolve, for which "Now" draws no switch until the engine has an address, so that the
     * switch's hold has an emulator row (scripts/measure-proxy-settings.sh, PASSES=10; S2's review, m2).
     */
    private fun debugDns(args: List<String>, writer: PrintWriter) {
        fun after(command: String, n: Int) = args.indexOf(command).takeIf { it >= 0 }?.let { args.drop(it + 1).take(n) }
        val settings = org.visadahyu.datapavan.network.dns.DnsSettings.of(this)
        if ("dns-times-clear" in args) {
            Engine.nativeDnsTimesClear()
            writer.println("dns-times-cleared")
        }
        if ("dns-network-changed" in args) {
            // On this thread, the main one, on purpose: closing a DoT connection here is what crashed the network part.
            // As onAvailable does, but for the network itself: a debug build has no other one to set.
            networkGeneration++
            recomputeResolverProxy()
            exchanger.networkChanged()
            writer.println("dns-network-changed done")
        }
        if ("dot-connections" in args) {
            val (open, opening) = exchanger.dotConnections()
            writer.println("dot-connections $open $opening")
        }
        if ("network-generation" in args) writer.println("network-generation $networkGeneration")
        if ("dns-proxy" in args) {
            // One reading of the route and its reason (the global proxy's review, note 4).
            val (route, why) = synchronized(resolverProxyLock) { resolverProxy to resolverProxyWhy }
            val closure = route?.let { exchanger.closure(it.generation) }
            val first = when {
                route == null -> "-"
                route.global && closure == null -> "direct-only"
                route.proxyFirst(closure = closure) -> "proxy-first"
                else -> "direct-first"
            }
            writer.println("dns-proxy ${route?.generation ?: networkGeneration} ${route?.toString() ?: "none"} ${why.word} $first")
        }
        after("proxy-through", 1)?.firstOrNull()?.let { how ->
            // The key of the network's own proxy as the last settle found it, which "Now"'s switch is drawn for.
            val key = org.visadahyu.datapavan.network.proxy.ProxyContext.state.value.beneath.key
            if (key != null && (how == "on" || how == "off")) {
                // The store has this service hand the choice to the engine again, as "Now"'s switch does.
                org.visadahyu.datapavan.network.proxy.ThroughProxy.of(this).set(key, how == "on")
                writer.println("proxy-through $how")
            } else {
                writer.println("proxy-through refused")
            }
        }
        if ("beneath-proxy" in args) {
            val (handed, why) = synchronized(resolverProxyLock) { beneathHand.handed to beneathWhy }
            val state = Engine.nativeBeneathState().toIntOrNull() ?: 0
            writer.println(
                "beneath-proxy ${handed?.proxies?.joinToString(",") { org.visadahyu.datapavan.network.activity.ProxyFacts.hostPort(it.address.hostAddress.orEmpty(), it.port) }?.ifEmpty { "hold" } ?: "none"} ${why.word} first=${if (state and 1 != 0) "proxy" else "direct"} " +
                    "names=${state shr 1 and 1} password=${state shr 2 and 1} always=${if (handed?.always == true) 1 else 0} " +
                    "no-grant=${if (org.visadahyu.datapavan.network.proxy.ProxyContext.state.value.beneath.noGrant) 1 else 0}",
            )
        }
        if ("dns-proxy-first" in args) {
            val route = synchronized(resolverProxyLock) { resolverProxy }
            val via = route?.proxy()
            if (route != null && via != null) route.answeredBy(via, closure = route.takeIf { it.global }?.let { exchanger.closure(it.generation) })
            writer.println("dns-proxy-first ${via?.let { "${it.address.hostAddress}:${it.port}" } ?: "none"}")
        }
        var changed = "dns-apply" in args
        after("dns-strict", 1)?.let {
            settings.strict = it.firstOrNull() == "on"
            changed = true
        }
        after("dns-notify", 1)?.let {
            settings.notify = it.firstOrNull() == "on"
            changed = true
        }
        after("dns-only", 1)?.let {
            settings.only = it.firstOrNull() == "on"
            changed = true
        }
        after("dns-only-odoh", 1)?.let {
            settings.turnOnlyOdoh(it.firstOrNull() == "on", notifies = !org.visadahyu.datapavan.safety.Profile.on(this))
            changed = true
        }
        after("dns-refresh", 2)?.let {
            val (low, high) = (it + listOf("", "")).take(2).map { n -> n.toIntOrNull() }
            settings.refreshForTests = if (low != null && high != null) "$low $high" else ""
            changed = true
        }
        after("dns-network-resolver", 1)?.let {
            exchanger.networkResolverForTests = it.firstOrNull()?.let(org.visadahyu.datapavan.network.dns.Exchanger::parseAddress)
            writer.println("dns-network-resolver-set ${exchanger.networkResolverForTests ?: "android"}")
        }
        after("dns-search", 1)?.let {
            val kept = org.visadahyu.datapavan.network.dns.SearchDomains.accepted(it.firstOrNull().orEmpty(), suffixes)
            main.post { tellDnsNetwork(null, null, kept) }
            writer.println("dns-search-set $kept")
        }
        after("dns-pairs", 1)?.let {
            settings.pairs = it.firstOrNull()?.takeIf { p -> p != "default" }.orEmpty()
            changed = true
        }
        fun override(word: String?) = when (word) {
            "on" -> true
            "off" -> false
            else -> null
        }
        after("dns-validated", 1)?.let {
            validatedForTests = override(it.firstOrNull())
            main.post(::tellAndroidsDnsNetwork)
            writer.println("dns-validated-set ${validatedForTests ?: "android"}")
        }
        after("dns-portal", 1)?.let {
            portalForTests = override(it.firstOrNull())
            main.post(::tellAndroidsDnsNetwork)
            writer.println("dns-portal-set ${portalForTests ?: "android"}")
        }
        after("dns-choice", 3)?.let {
            settings.choice = org.visadahyu.datapavan.network.dns.DnsSettings.Choice.read(it.joinToString(" "))
            changed = true
        }
        if (changed) {
            val read = handNames(this)
            writer.println("dns-applied ${read.joinToString(" ")}")
            main.post(::showDnsNotice)
        }
        // After the setting, so that one call can turn the switch on and pause it.
        after("dns-pause", 1)?.let {
            writer.println("dns-pause-set ${if (Engine.nativePauseOnlyOdoh(it.firstOrNull() == "on")) "on" else "off"}")
        }
    }

    private fun debugTunnels(args: List<String>, writer: PrintWriter) {
        fun after(command: String, n: Int) = args.indexOf(command).takeIf { it >= 0 }?.let { args.drop(it + 1).take(n) }
        after("tunnel-add", 3)?.let { given ->
            val id = given.getOrNull(0)?.toIntOrNull() ?: return@let
            val name = given.getOrNull(1)?.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) } ?: return@let
            val text = java.io.File(filesDir, name).takeIf { it.isFile }?.readBytes() // Stores: LAB_INPUT
            if (text == null) {
                writer.println("tunnel-refused $id no-file")
                return@let
            }
            try {
                val why = Engine.nativeTunnelSet(id, text, localNetwork = given.getOrNull(2) == "local")
                writer.println(if (why.isEmpty()) "tunnel-set $id" else "tunnel-refused $id $why")
                if (why.isEmpty()) {
                    // The apps' lines alone: the rest of the description names the endpoint and the addresses,
                    // which the dump never prints.
                    Engine.nativeTunnelParse(text).lineSequence().drop(1)
                        .filter { it.startsWith("only ") || it.startsWith("except ") }
                        .forEach { writer.println("tunnel-apps $id $it") }
                }
            } finally {
                text.fill(0)
            }
        }
        after("tunnel-remove", 1)?.firstOrNull()?.toIntOrNull()?.let { id ->
            // The routes stay, in the engine and here: the apps wait for the tunnel.
            Engine.nativeTunnelRemove(id)
            writer.println("tunnel-removed $id")
        }
        after("tunnel-route", 2)?.takeIf { it.size == 2 }?.let { (uid, id) ->
            val (app, tunnel) = (uid.toIntOrNull() ?: return@let) to (id.toIntOrNull() ?: return@let)
            if (tunnel == 0) debugRoutes.remove(app) else debugRoutes[app] = tunnel
            val routes = debugRoutes.entries.toList()
            Engine.nativeTunnelRoutes(
                routes.map { it.key }.toIntArray(),
                routes.map { it.value }.toIntArray(),
                logDestinations = false,
            )
            writer.println("tunnel-routed $app $tunnel")
        }
        debugStoreRoutes(args, writer)
        Engine.nativeTunnelStates().lineSequence().filter { it.isNotBlank() }.forEach { writer.println("tunnel $it") }
        Engine.nativeFlowRoutes().lineSequence().filter { it.isNotBlank() }.forEach { writer.println("flow-route $it") }
        writer.println("known-apps $knownHanded")
        writer.println("freed-pages given ${FreedPages.given.get()} purge ${FreedPages.lastPurge.get()}")
        writer.println("small-pages ${SmallPages.held()}")
        debugOwners(args, writer)
        debugStore(args, writer)
    }

    /**
     * Debug builds only: how many questions whose a connection is Android has taken from Datapavan since its system
     * process started, and whether this phone's Android loses a descriptor at each (network.owner). `owner-leak-files`
     * reads the phone's own code now, whatever its version, and says in how many microseconds.
     */
    private fun debugOwners(args: List<String>, writer: PrintWriter) {
        // `owner-bounds WARN STOP RESERVE USUAL` lowers the stages' bounds and takes this phone for one whose Android loses
        // a descriptor at each question, whatever its version, for the emulator check; `owner-bounds off` ends that.
        args.indexOf("owner-bounds").takeIf { it >= 0 }?.let { at ->
            val owners = org.visadahyu.datapavan.network.owner.Owners
            val given = args.drop(at + 1).take(4).mapNotNull(String::toLongOrNull)
            owners.forced = given.size == 4
            owners.bounds = if (given.size == 4) {
                org.visadahyu.datapavan.network.owner.OwnerStages.Bounds(given[0], given[1], given[2], given[3])
            } else {
                org.visadahyu.datapavan.network.owner.OwnerStages.Bounds()
            }
            owners.looked()
        }
        val leak = org.visadahyu.datapavan.network.owner.Owners.leak
        writer.println("owner-questions ${org.visadahyu.datapavan.network.owner.Owners.said()}")
        writer.println("owner-stage ${org.visadahyu.datapavan.network.owner.Owners.state()}")
        org.visadahyu.datapavan.network.owner.Owners.view.value?.let { writer.println("owner-lines ${it.lines.joinToString(" ")} left-ms ${it.leftMs ?: "-"}") }
        writer.println("owner-notice ${Notices.shown(this, Notices.Kind.OWNERS)}")
        writer.println("owner-leak ${leak?.reading?.name?.lowercase()?.replace('_', '-') ?: "unread"} ${leak?.why ?: "-"}")
        if ("owner-leak-files" in args) {
            val began = System.nanoTime()
            val files = org.visadahyu.datapavan.network.owner.OwnerLeak.ofFiles()
            val us = (System.nanoTime() - began) / 1_000
            writer.println("owner-leak-files ${files.reading.name.lowercase().replace('_', '-')} ${files.why} us $us")
        }
    }

    /**
     * Debug builds only, for ADR 0058's emulator checks, which route apps the user's way: kept in the store, as the
     * screens keep them, and handed from there by [applyTunnels] with every installed app's UID, never by the dump's own
     * routes alone (`tunnel-route`, which hands no known apps). `tunnel-store-add FILE local|- PACKAGE,PACKAGE|-` keeps
     * the configuration in the file FILE of the network part's files directory, "Local network directly" on with
     * `local`, with the apps named sent through it, and prints `tunnel-store-added SLOT` and a `tunnel-apps SLOT
     * only|except PACKAGE` line for each app the configuration names, or `tunnel-store-refused WHY`;
     * `tunnel-store-route PACKAGE SLOT` sends the app through the slot's configuration, or its other way with 0, and
     * prints `tunnel-store-routed PACKAGE SLOT`; `tunnel-store-remove SLOT` removes the slot's configuration with its
     * apps left waiting, and prints `tunnel-store-removed SLOT`. Each hands the store's routes at once, on this thread,
     * the main one. The file's bytes are zeroed once kept. `known-apps-hand on|off` hands every installed app's UID, or
     * none, as the store's routes hand them, for a check that sets the chain through the dump's `chain` (its tool's
     * password is the check's, not the network part's), and prints `known-apps-handed N|none`.
     */
    private fun debugStoreRoutes(args: List<String>, writer: PrintWriter) {
        fun after(command: String, n: Int) = args.indexOf(command).takeIf { it >= 0 }?.let { args.drop(it + 1).take(n) }
        val store = org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
        val packages = Regex("[A-Za-z0-9._]+(,[A-Za-z0-9._]+)*")
        var changed = false
        after("tunnel-store-add", 3)?.takeIf { it.size == 3 }?.let { (name, local, apps) ->
            val file = name.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) }?.let { java.io.File(filesDir, it) } // Stores: LAB_INPUT
            val text = file?.takeIf { it.isFile }?.readBytes()
            if (text == null) {
                writer.println("tunnel-store-refused no-file")
                return@let
            }
            try {
                val chosen = apps.takeIf { it != "-" && it.matches(packages) }?.split(',')?.toSet().orEmpty()
                val described = Engine.nativeTunnelParse(text).lineSequence().toList()
                val slot = store.add("lab", text, local = local == "local", apps = chosen)
                if (slot == null) {
                    writer.println("tunnel-store-refused full")
                    return@let
                }
                writer.println("tunnel-store-added $slot")
                // The apps' lines alone, as `tunnel-add` prints them: the rest names the endpoint and the addresses.
                described.drop(1).filter { it.startsWith("only ") || it.startsWith("except ") }.forEach { writer.println("tunnel-apps $slot $it") }
                changed = true
            } finally {
                text.fill(0)
            }
        }
        after("tunnel-store-route", 2)?.takeIf { it.size == 2 && it[0].matches(packages) }?.let { (app, slot) ->
            val to = slot.toIntOrNull() ?: return@let
            store.route(app, to.takeIf { it != 0 })
            writer.println("tunnel-store-routed $app $to")
            changed = true
        }
        after("tunnel-store-remove", 1)?.firstOrNull()?.toIntOrNull()?.let { slot ->
            store.remove(slot, appsWait = true)
            writer.println("tunnel-store-removed $slot")
            changed = true
        }
        if (changed && active) applyTunnels().also { ownersTurn() }
        after("known-apps-hand", 1)?.firstOrNull()?.takeIf { it == "on" || it == "off" }?.let { how ->
            handKnownApps(if (how == "on") installedUids() else null, held = false)
            writer.println("known-apps-handed $knownHanded")
        }
    }

    /**
     * Debug builds only, for W7's second emulator check (scripts/verify-wireguard-import.sh): `tunnel-store` prints a
     * `tunnel-slot N default|other local|- name STATE set|unset routes K` line for each configuration the store keeps
     * (STATE `known`, `locked`, `unavailable`, `lost` or `removed`; `set` when this run set it in the engine), a
     * `tunnel-waiting N routes K` line for each removed slot apps still wait for, a `tunnel-engine-route UID N` line
     * for each route last handed to the engine, a `tunnel-key-of N a|b` line for each configuration's key, `tunnel-profile
     * on|off notice shown|none`, and `tunnel-key HOME`; `tunnel-profile on|off` turns ADR 0047's profile on or off and
     * wraps every configuration again under its key (the choice for one app's proxy follows the switch's file alone,
     * W9 part 3), printing `tunnel-profile on|off moved K unmoved L`; no name, key,
     * address or
     * endpoint. `tunnel-key-time` opens each configuration as a start does and prints `tunnel-opened N MS` (zeroed at
     * once). `tunnel-key-probe make|open|clear` measures a key that needs an unlocked phone, as ADR 0035 asks of
     * `setUnlockedDeviceRequired`: `make` makes one (alias `network-tunnels-probe`) and wraps 32 random bytes in the
     * network part's files, `open` unwraps them and prints `tunnel-key-probe open ok|locked|lost MS`, `clear` deletes
     * both. `qr-decode FILE` hands the file FILE of the network part's files directory to the QR decoder's isolated
     * process and prints `qr-decoded BYTES MS` or `qr-failed WHY MS`, never the text.
     */
    private fun debugStore(args: List<String>, writer: PrintWriter) {
        val store = org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
        if ("tunnel-store" in args) {
            writer.println("tunnel-lost notice ${if (Notices.shown(this, Notices.Kind.LOST)) "shown" else "none"}")
            for (answer in Engine.nativeAppAnswers().lines().filter { it.isNotBlank() }) writer.println("tunnel-asked $answer")
            writer.println("packages-follow ${if (packages != null) "on" else "off"}")
            val state = try {
                store.state()
            } catch (e: org.visadahyu.datapavan.network.tunnel.TunnelStore.StateLost) {
                writer.println("tunnel-state lost")
                return
            } catch (e: java.security.GeneralSecurityException) {
                writer.println("tunnel-state closed")
                return
            }
            for (slot in state.order) {
                val name = when (store.name(slot)) {
                    is org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Known -> "known"
                    org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Locked -> "locked"
                    org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Unavailable -> "unavailable"
                    org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Lost -> "lost"
                    org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Removed -> "removed"
                }
                writer.println(
                    "tunnel-slot $slot ${if (slot == state.default) "default" else "other"} ${if (slot in state.local) "local" else "-"} " +
                        "name $name ${if (slot in tunnelsSet) "set" else "unset"} routes ${state.routes.count { it.value == slot }}",
                )
            }
            for (slot in state.routes.values.distinct().filter { it !in state.order }) {
                writer.println("tunnel-waiting $slot routes ${state.routes.count { it.value == slot }}")
            }
            // What the engine was last handed, by UID: an app installed again is routed by its new one (M1).
            for ((uid, slot) in routesSet) writer.println("tunnel-engine-route $uid $slot")
            // Which key wraps each configuration, and the profile (the maintainer's decision on key B).
            for (slot in state.order) writer.println("tunnel-key-of $slot ${store.keyOf(slot)?.name?.lowercase() ?: "-"}")
            writer.println("tunnel-profile ${if (state.profile) "on" else "off"} notice ${if (Notices.shown(this, Notices.Kind.UNLOCK)) "shown" else "none"}")
            writer.println("tunnel-unlock waiting ${if (unlockWait != null) "yes" else "no"} seen $unlocksSeen")
            writer.println("tunnel-key ${store.home().name.lowercase()}")
        }
        // The package receiver off and on again, for the check that an app installed again is asked of the network part
        // at its first flow (the maintainer, 2026-11-20); and key A deleted, as a Keystore reset would, for the check
        // of a state lost for good.
        when (args.indexOf("packages-follow").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }) {
            "off" -> {
                packagesOff = true
                packages?.let { unregisterReceiver(it) }
                packages = null
                writer.println("packages-follow off")
            }
            "on" -> {
                packagesOff = false
                if (active) followPackages()
                writer.println("packages-follow ${if (packages != null) "on" else "off"}")
            }
        }
        if (args.indexOf("tunnel-key-delete").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) } == "a") {
            org.visadahyu.datapavan.network.tunnel.KeystoreWrap(org.visadahyu.datapavan.safety.Stores.TUNNELS_KEY_A.name).destroy()
            writer.println("tunnel-key-deleted a")
        }
        // ADR 0047's profile, which W9's switch turns on and off: every configuration wrapped again under its key.
        val profile = args.indexOf("tunnel-profile").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        if (profile == "on" || profile == "off") {
            val moved = store.setProfile(profile == "on")
            // The choice for one app follows the switch's file alone, as NetworkProcess.apply brings it into line (W9,
            // part 1: the switch is the only source of the flag): the checks write the file and restart the process.
            writer.println("tunnel-profile $profile moved ${moved.moved.size} unmoved ${moved.unmoved.size}")
            main.post { if (active) applyTunnels() }
        }
        if ("tunnel-key-time" in args) {
            for (slot in store.state().order) {
                val started = SystemClock.elapsedRealtimeNanos()
                val opened = store.text(slot)
                (opened as? org.visadahyu.datapavan.network.tunnel.Opened.Plain)?.bytes?.fill(0)
                writer.println("tunnel-opened $slot ${(SystemClock.elapsedRealtimeNanos() - started) / 1_000_000}")
            }
        }
        val probe = args.indexOf("tunnel-key-probe").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        if (probe != null) {
            // The store sets how the network part tells a locked phone; the probe's key is read the same way.
            org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
            val wrap = org.visadahyu.datapavan.network.tunnel.KeystoreWrap(org.visadahyu.datapavan.safety.Stores.TUNNELS_PROBE_KEY.name, unlockedOnly = true)
            val file = java.io.File(filesDir, org.visadahyu.datapavan.safety.Stores.TUNNEL_KEY_PROBE.name)
            val started = SystemClock.elapsedRealtimeNanos()
            val said = when (probe) {
                "make" -> {
                    wrap.destroy()
                    val plain = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
                    file.writeBytes(wrap.wrap(1, org.visadahyu.datapavan.network.tunnel.Wrap.Part.TEXT, plain))
                    plain.fill(0)
                    "made ${wrap.home().name.lowercase()}"
                }
                "open" -> when (val opened = wrap.unwrap(1, org.visadahyu.datapavan.network.tunnel.Wrap.Part.TEXT, file.takeIf { it.isFile }?.readBytes() ?: ByteArray(0))) {
                    is org.visadahyu.datapavan.network.tunnel.Opened.Plain -> "open ok".also { opened.bytes.fill(0) }
                    org.visadahyu.datapavan.network.tunnel.Opened.Locked -> "open locked"
                    org.visadahyu.datapavan.network.tunnel.Opened.Unavailable -> "open unavailable"
                    org.visadahyu.datapavan.network.tunnel.Opened.Lost -> "open lost"
                }
                else -> {
                    wrap.destroy()
                    file.delete()
                    "cleared"
                }
            }
            writer.println("tunnel-key-probe $said ${(SystemClock.elapsedRealtimeNanos() - started) / 1_000_000} ${wrap.lastError ?: "-"}")
        }
        val picture = args.indexOf("qr-decode").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) }
        if (picture != null) {
            val file = java.io.File(filesDir, picture) // Stores: LAB_INPUT
            val started = SystemClock.elapsedRealtimeNanos()
            var result: org.visadahyu.datapavan.network.tunnel.qr.QrDecode.Result? = null
            // The binding's callbacks come on a thread of their own; this one waits for the answer.
            Thread {
                result = try {
                    org.visadahyu.datapavan.network.tunnel.qr.QrClient.decode(
                        this,
                        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                    )
                } catch (e: java.io.FileNotFoundException) {
                    org.visadahyu.datapavan.network.tunnel.qr.QrDecode.Result.Failed(org.visadahyu.datapavan.network.tunnel.qr.QrDecode.Failure.NOT_A_PICTURE)
                }
            }.apply {
                start()
                join(QR_WAIT_MS)
            }
            val ms = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000
            when (val read = result) {
                is org.visadahyu.datapavan.network.tunnel.qr.QrDecode.Result.Text -> {
                    writer.println("qr-decoded ${read.bytes.size} $ms")
                    read.bytes.fill(0)
                }
                is org.visadahyu.datapavan.network.tunnel.qr.QrDecode.Result.Failed -> writer.println("qr-failed ${read.why.name.lowercase()} $ms")
                null -> writer.println("qr-failed waiting $ms")
            }
        }
    }

    /**
     * Debug builds only, for scripts/verify-log.sh: `log-flush` hands the log every waiting record and
     * each open flow's segment so far, and waits until they are written, `log-today`
     * prints today's records, `log-day N` says whether day N (days since 1970) opens now, `log-test-day N`
     * writes a test record dated day N, `log-put-day N` writes one even past retention (as if put back by
     * hand), `log-retention N` sets retention, `log-raw` (in [dump]) prints the rows by day as the file
     * holds them, `log-wipe` wipes the log, and `log-model SEED STEPS` starts the log's model test
     * ([org.visadahyu.datapavan.network.log.LogModel]), whose result `log-model-result` prints. For scripts/verify-sends.sh, `log-sends` and
     * `log-fill` (with `log-fill-result`) put made-up days into it, and `log-days-time` reads them ([org.visadahyu.datapavan.network.log.LogFill]).
     */
    private fun debugLog(log: ConnectionLog, args: List<String>, writer: PrintWriter) {
        fun after(command: String) = args.indexOf(command).takeIf { it >= 0 }?.let { args.getOrNull(it + 1)?.toLongOrNull() }
        val day = after("log-day")
        val testDay = after("log-test-day") ?: after("log-put-day")
        val retention = after("log-retention")?.toInt()
        org.visadahyu.datapavan.network.log.LogFill.answer(this, log, args)?.let(writer::println)
        when {
            "log-wipe" in args -> {
                val done = java.util.concurrent.CountDownLatch(1)
                var gone = false
                log.wipe {
                    gone = it
                    done.countDown()
                }
                writer.println("log-wiped ${done.await(10, java.util.concurrent.TimeUnit.SECONDS) && gone}")
            }
            "log-retention" in args && retention in ConnectionLog.RETENTION_CHOICES -> {
                log.retentionDays = retention ?: return
                log.settle()
                writer.println("log-retention $retention set")
            }
            "log-model" in args -> {
                val seed = after("log-model") ?: System.nanoTime()
                val steps = args.getOrNull(args.indexOf("log-model") + 2)?.toIntOrNull() ?: 300
                writer.println(org.visadahyu.datapavan.network.log.LogModel.start(this, seed, steps))
            }
            "log-model-result" in args -> writer.println(org.visadahyu.datapavan.network.log.LogModel.result())
            "log-flush" in args -> {
                Engine.nativeFlushLog()
                log.settle()
                writer.println("log-flushed")
            }
            "log-today" in args -> log.read(log.today())?.forEach { writer.println("log-record ${describe(it)}") }
            "log-day" in args && day != null -> {
                val records = log.read(day)
                writer.println(if (records == null) "log-day $day locked" else "log-day $day open ${records.size}")
            }
            testDay != null -> {
                val noon = java.time.LocalDate.ofEpochDay(testDay).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val record = java.nio.ByteBuffer.allocate(1 + 1 + 4 + 8 + 8 + 4 + 8 + 8 + 1).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    .put(LogRecord.VERSION).put(2).putInt(-1).putLong(noon).putLong(noon).putInt(1).putLong(0).putLong(0)
                    .put(org.visadahyu.datapavan.network.log.AppState.NO_APP.toByte()).array()
                val batch = java.nio.ByteBuffer.allocate(4 + 2 + record.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    .putInt(1).putShort(record.size.toShort()).put(record).array()
                log.write(batch, pastRetention = "log-put-day" in args)
                log.settle()
                writer.println("${if ("log-put-day" in args) "log-put-day" else "log-test-day"} $testDay written")
            }
        }
    }

    /** Debug builds' `find-tool`: what the network part found of the user's tool, one line, for W6's checks. */
    private fun describe(search: org.visadahyu.datapavan.network.chain.ToolSearch): String = when (search) {
        org.visadahyu.datapavan.network.chain.ToolSearch.NoneInstalled -> "tool none"
        is org.visadahyu.datapavan.network.chain.ToolSearch.NotAnswering ->
            "tool installed ${search.installed.joinToString(",") { it.packageName }} not-answering"
        is org.visadahyu.datapavan.network.chain.ToolSearch.Answering -> with(search.found) {
            val owner = when (ownerConfirmed) {
                true -> "yes"
                false -> "no"
                null -> "unknown"
            }
            "tool answering ${tool.packageName} $host:$port uid $uid password ${if (needsPassword) "yes" else "no"} owner $owner"
        }
    }

    /**
     * A record as `log-today` prints it: the DNS answer's name, where it differs from the connection's own,
     * whether the flow came in, and the app's state (ADR 0046) last, so that the fields before keep their
     * places, and the record's start and end, in milliseconds since 1970, after them.
     */
    /**
     * A proxy as the debug builds' dump writes it: `kind:how:flags:asked:proxy-name`, `-` for none; no credential is
     * kept. The flags are `s`, `p`, `o`, `l`, then `n` (local) and `u` (unsure) from log version 7, as the engine's own
     * dump writes them. The flag `v`, a first hop "Now" shows only, is given by the caller: a record of the log never
     * has it.
     */
    private fun proxyWords(proxy: LogRecord.Proxy, shownOnly: Boolean = false): String {
        val kind = listOf("-", "socks5", "socks4", "connect", "forward", "mtproto", "whatsapp", "signal").getOrElse(proxy.kind) { "?" }
        val flags = listOfNotNull(
            "s".takeIf { proxy.setting }, "p".takeIf { proxy.password }, "o".takeIf { proxy.outsideMaker }, "l".takeIf { proxy.leftOut },
            // Version 7 (the proxy record's unit B): on the user's own network, and the engine could not tell.
            "n".takeIf { proxy.local == true }, "u".takeIf { proxy.unsure },
            "v".takeIf { shownOnly },
        ).joinToString("").ifEmpty { "-" }
        val asked = if (proxy.askedPort >= 0) "${proxy.asked}@${proxy.askedPort}" else "-"
        return "$kind:${if (proxy.declared) "read" else "inferred"}:$flags:$asked:${proxy.proxyName.ifEmpty { "-" }}"
    }

    private fun describe(record: LogRecord): String = when (record) {
        is LogRecord.Segment -> listOfNotNull(
            if (record.protocol == 6) "tcp" else "udp", record.uid ?: "-", "${record.address.hostAddress}:${record.port}",
            "up=${record.up}", "down=${record.down}", if (record.continues) "continues" else "ended",
            "wire=${record.wireUp}/${record.wireDown}", record.name.ifEmpty { "-" }, "flow=${record.flow}",
            record.dnsName.takeIf { it.isNotEmpty() }?.let { "dns-name=$it" }, "came-in".takeIf { record.cameIn },
            "state=${org.visadahyu.datapavan.network.log.AppState.name(record.state)}", "at=${record.start}-${record.end}",
            record.proxy?.let { "proxy=${proxyWords(it)}" },
            // Version 6 (W8, part 3a): a flow tracker blocking refused, by its row's SDK, never a host.
            "blocked=${record.blockedSdk.ifEmpty { "-" }}".takeIf { record.blocked },
            "cut".takeIf { record.cut },
        ).joinToString(" ")
        is LogRecord.Lookups ->
            "lookups ${record.uid ?: "-"} ${record.count} wire=${record.wireUp}/${record.wireDown} " +
                "state=${org.visadahyu.datapavan.network.log.AppState.name(record.state)}"
    }

    companion object {
        /** The messengers' families, by the code the engine takes (`nativeProxies`), and as its table names them. */
        private val MESSENGER_FAMILIES = listOf("telegram", "whatsapp", "signal")

        const val ACTION_START = "org.visadahyu.datapavan.network.START"
        const val ACTION_STOP = "org.visadahyu.datapavan.network.STOP"

        /** The tunnel's return by itself ([Return]). */
        const val ACTION_RETURN = "org.visadahyu.datapavan.network.RETURN"

        /** For how long the alarm for the routes in halves holds the phone awake ([LookAtHalves]): a quiet moment, and the look before it. */
        private const val AWAKE_MS = (QuietMoment.SECONDS + 3) * 1_000L

        /** From this share of a session's progress on Android itself installs it (`PackageInstallerSession`, Android 10 to 16). */
        private const val INSTALLING = 0.8f

        /**
         * From the network screens and the store itself: the user's choice for one app changed (the proxy record's unit
         * C, `proxy.LoggedApps`), handed to the engine again.
         */
        /** Ends the user's pause of "Only Oblivious DoH", from its notification. */
        const val ACTION_END_NAMES_PAUSE = "org.visadahyu.datapavan.network.END_NAMES_PAUSE"
        const val ACTION_APPLY_PROXIES = "org.visadahyu.datapavan.network.APPLY_PROXIES"

        /** Android 17's local-network grant (ADR 0034, decision 5), by name: no constant before API 37. */
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

        /** At most so many addresses of Android's setting's names handed under strict Private DNS ([applyProxies]). */
        private const val MAX_SETTING_ADDRESSES = 32

        /** The chain's settings changed: hand them to the engine (W6). */
        const val ACTION_APPLY_CHAIN = "org.visadahyu.datapavan.network.APPLY_CHAIN"

        /**
         * Which writing of each slot's configuration the engine took last, and when, on the clock that counts the phone's sleep
         * too, as the engine's own does for a handshake's age: for the button that deletes a configuration's file
         * ([org.visadahyu.datapavan.network.tunnel.PickedFiles]). Main thread only.
         */
        internal val tunnelsTaken = mutableMapOf<Int, org.visadahyu.datapavan.network.tunnel.PickedFiles.Taken>()

        /** From the network screen: the WireGuard configurations or their apps changed (W7, part 2). */
        const val ACTION_APPLY_TUNNELS = "org.visadahyu.datapavan.network.APPLY_TUNNELS"

        /** From the network screen: the apps left out changed, so the tunnel is set up again if it is up, at its [EXTRA_TURN]. */
        const val ACTION_APPLY_LEFT_OUT = "org.visadahyu.datapavan.network.APPLY_LEFT_OUT"

        /** When, one of [LeftOutTurn]'s words. */
        const val EXTRA_TURN = "turn"

        /** The addresses a socket inside the tunnel may have, whichever set the tunnel has now. */
        private val TUNNEL_ADDRESSES = setOf(TunnelAddresses.COMMON.tun4, TunnelAddresses.SPARE.tun4)

        /**
         * From the network screens: tracker blocking changed (W8, part 3a), handed to the engine again; [EXTRA_FULL]
         * false for a tap of the undo or the pause, which reads nothing of the phone again, true (the default) for a
         * setting that changes what is covered.
         */
        const val ACTION_APPLY_BLOCKING = "org.visadahyu.datapavan.network.APPLY_BLOCKING"

        /** From the network screens: a choice of an app's internet changed (ADR 0067). */
        const val ACTION_APPLY_INTERNET = "org.visadahyu.datapavan.network.APPLY_INTERNET"

        /** With it: whether an app left out is taken back in for its choice, for which the tunnel is set up again at once. */
        const val EXTRA_TAKES_BACK = "takes_back"
        const val EXTRA_FULL = "full"

        /** How long the debug commands `blocking-set` and `blocking-browsers` wait for the handover. */
        private const val BLOCKING_WAIT_MS = 10_000L

        /**
         * The kinds of the lab's jobs ([LabJobs]), each with its own worker: blocking changes and log exports, and each
         * trace's files under their own name ([LabCommand.Trace.Of.files]).
         */
        private const val LAB_BLOCKING = "blocking"
        private const val LAB_LOG = "log"

        /** How long blocking waits after a change of the scan or the pack before it hands over again: writes come in bursts. */
        private const val FILES_SETTLE_MS = 2_000L

        /** The folder of the imported data pack in the app's no-backup files (DataPackStore). */
        private val PACK_DIRECTORY = org.visadahyu.datapavan.safety.Stores.DATAPACK.name

        /** How long the debug command `activity-read` waits for the reading. */
        private const val ACTIVITY_READ_WAIT_MS = 10_000L

        /** How long the debug command `find-tool` waits for the search. */
        private const val SEARCH_WAIT_MS = 10_000L

        /** How long the debug command `qr-decode` waits for the decoder. */
        private const val QR_WAIT_MS = 20_000L

        /** When a configuration still closed after an unlock is tried again. */
        private val UNLOCK_RETRIES_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L)

        /** When the tool is looked for again while the chosen apps are held for it: then every two minutes. */
        private val CHAIN_RETRIES_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L, 60_000L, 120_000L)

        /** The least time between two searches the engine's refusals of the tool's port wake ([toolRefused], C1). */
        private const val REFUSED_SEARCH_MS = 3_000L

        /** The tunnel no configuration has, that every app is held to while the store's state cannot be opened. */
        private const val HOLD_TUNNEL = Int.MAX_VALUE

        /** The UID given for a tool that is not installed: no app has it. */
        private const val NO_UID = Int.MAX_VALUE

        /** No app to leave out for Android 10's stop (ADR 0066), and how often Android's setting that decides it is read then. */
        private const val NO_OWNER = org.visadahyu.datapavan.network.owner.OwnerStages.NOBODY
        private const val OWNERS_LOOK_MS = 60_000L

        /** Where the chain points while the profile's tool is not found yet: loopback's first port, which no tool uses. */
        private const val HELD_PROXY = "127.0.0.1"
        private const val HELD_PORT = 1

        /** Debug builds: a comma-separated list of the only apps to send through the tunnel. */
        const val EXTRA_ONLY_APPS = "only_apps"
        private const val TAG = "Network"
        private const val KEPT_FLOWS = 512

        /** The asset of the table from address to organisation, stored uncompressed (build.gradle.kts). */
        private const val ORGANISATIONS = "asn.bin"


        private val state = MutableStateFlow(false)

        /** Whether the tunnel is up, for the network part's own screens. */
        val running: StateFlow<Boolean> = state.asStateFlow()

        /** The service whose tunnel is set up, for Android's always-on and lockdown read again ([vpnSettings]). */
        @Volatile
        private var live: NetworkVpnService? = null

        /**
         * Always-on and lockdown as Android answers them now to the running tunnel, which it answers only while the
         * tunnel is set up; null while none is (W9 part 2's review T1). Android does not start an app's VPN again when
         * the user turns either on or off while it runs (AOSP's `Vpn.setAlwaysOnPackageInternal`), so the start's
         * reading goes stale; each decision that needs them reads them again here.
         */
        fun vpnSettings(): Pair<Boolean, Boolean>? {
            val service = live ?: return null
            return try {
                service.isAlwaysOn to service.isLockdownEnabled
            } catch (e: RuntimeException) {
                // Android's VPN service could not answer now: the last reading stands.
                null
            }
        }

        /**
         * What Android says of the network beneath the running tunnel, for the page of an app (ADR 0073): whether it wants a [signIn], and for how many seconds Android has not
         * confirmed that it has internet, null where it has. Android's word alone: what it asks can itself be what a network stops.
         */
        internal data class AndroidSays(val signIn: Boolean, val unconfirmed: Long?)

        /** Null while Android said nothing of it. */
        internal fun androidSays(): AndroidSays? = live?.let { service ->
            service.toldDnsNetwork?.let { told -> AndroidSays(told.portal, if (told.validated) null else (SystemClock.elapsedRealtime() - service.toldValidatedSince) / 1_000) }
        }

        /** Whether Android holds the network part's own packets back, for the same page ([OwnFilter.stands]). */
        internal val ownHeld: Boolean get() = live?.ownFilterStands == true

        private val heldState = MutableStateFlow(false)

        /**
         * Whether the running tunnel holds every app until onboarding's start step is passed (N5, ADR 0047 decision 7),
         * for the first line of the network screen and of onboarding, behind the code; never in a notification.
         */
        val held: StateFlow<Boolean> = heldState.asStateFlow()

        private val leftOutState = MutableStateFlow<LeftOutNow?>(null)

        /** The apps left out as the running tunnel has them, and when it takes the user's list; null while it is off. */
        internal val leftOutNow: StateFlow<LeftOutNow?> = leftOutState.asStateFlow()

        /**
         * Until when an app that the user left out was outside the tunnel ([org.visadahyu.datapavan.network.activity.NowRows.outsideUntil]),
         * by the list that Android took, which has no app that is not installed; or every app, until the tunnel started: of a time in
         * it nothing can be said of every app.
         */
        @Volatile
        internal var outsideUntil = 0L
            private set

        /** Whether the tunnel runs in this process or a start of it is under way. Main thread only. */
        internal val meantNow: Boolean get() = instance?.meant == true

        /**
         * [Return.Keeper] was ended while the tunnel runs, by Android or by a maker's battery saver: it is started again a little
         * later. Main thread only.
         */
        internal fun keepAgain() {
            instance?.takeIf { it.active }?.let { it.main.postDelayed(it::keepProcess, it.soundCheck, Return.UP_MS) }
        }

        /** The screen went off: what waits for the least felt moment ([wholeRoutesLater]). Main thread only. */
        internal fun screenWentOff() {
            instance?.wholeRoutesLater()
        }

        /** The screen went on or off: whether the engine asks a relay itself goes by it ([askRelay]). Main thread only. */
        internal fun screenTurned() {
            instance?.askRelay()
        }

        /** The user changed the list again ([leftOutChangedAgain]). Main thread only. */
        internal fun leftOutChanged() {
            instance?.takeIf { it.active }?.leftOutChangedAgain()
        }

        private val strangerState = MutableStateFlow(false)

        /**
         * Whether, since the tunnel started, the engine refused a session because Android named another app as the owner
         * of the tool's port (W9, the threat model's fixes, C1; the review's E9), for one calm line in the chain section:
         * the engine sent that app nothing. In memory only; it goes when the tunnel stops, and under ADR 0047's profile at
         * each clear of the live view ([forgetStranger]).
         */
        val portStranger: StateFlow<Boolean> = strangerState.asStateFlow()

        /** Under ADR 0047's profile, at each screen-off and screen-on, with the live view: [portStranger] goes. */
        fun forgetStranger() {
            strangerState.value = false
        }

        /**
         * Onboarding's start step was passed: the running service ends a hold, on the main thread ([releaseHold]),
         * never by `startService`, which Android may refuse from the background (as [handChoice]). From the network
         * process.
         */
        fun handSetupDone() {
            mainThread.post { instance?.takeIf { it.active }?.releaseHold() }
        }

        /**
         * Has the running service follow the sealed settings (W9, part 3b): they opened after they could not, they were
         * lost, or the user read of their loss on the network screen ([SealedSettings.changed]). On the main thread.
         */
        fun handSettings() {
            mainThread.post { instance?.takeIf { it.active }?.followSettings() }
        }

        /** How long the sealed settings wait between tries once the growing pauses are spent. */
        private const val SETTINGS_RETRY_MS = 60_000L

        /** The debug builds' dump commands that ProfileLab answers (src/debug), the sealed settings' among them. */
        private val PROFILE_LAB = setOf("profile-seed", "profile-state", "settings-state", "settings-seen")

        private val dnsState = MutableStateFlow<PrivateDns?>(null)

        /**
         * Private DNS on the network part's network while the tunnel is up, else null, for the network part's own
         * screens.
         */
        val privateDns: StateFlow<PrivateDns?> = dnsState.asStateFlow()

        private val beneathState = MutableStateFlow(false)

        /** Whether the running tunnel has a network beneath it, as it has none in airplane mode. */
        val beneath: StateFlow<Boolean> = beneathState.asStateFlow()

        /** The exchanger of the service that runs, for the screen's check of a resolver ([Exchanger.probe]); else null. */
        @Volatile
        internal var exchangerNow: org.visadahyu.datapavan.network.dns.Exchanger? = null
            private set

        /**
         * The service of this process, set in `onCreate` and cleared in `onDestroy`, main thread only: the network
         * process hands it a change of the one-app and one-tool choice, or of the log switch's effective value, by a
         * call on the main thread ([handChoice], [handLogSwitch]), never by `startService`, which Android may refuse
         * from the background (W9, part 3, decision 1).
         */
        private var instance: NetworkVpnService? = null

        private val mainThread by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

        /**
         * Has the running service hand the choice of apps and tools to the engine again, on the main thread, then runs
         * [after] there, whether or not it ran; nothing is handed while the tunnel is off. From any thread of the
         * network process.
         */
        fun handChoice(after: () -> Unit = {}) {
            mainThread.post {
                instance?.takeIf { it.active }?.let { service ->
                    service.applyProxies()
                    service.recomputeResolverProxy()
                }
                after()
            }
        }

        /**
         * Has the running service hand the log switch's effective value to the engine again (W9, part 3, the audit's
         * critical 1), on the main thread: the chain and the tunnels' routes as they were handed, with only that value
         * changed, never a chain turned off. Nothing while the tunnel is off.
         */
        fun handLogSwitch() {
            mainThread.post { instance?.takeIf { it.active }?.rehandLogSwitch() }
        }

        /**
         * The names' setting changed: the engine is handed it ([org.visadahyu.datapavan.network.dns.DnsSettings.apply]), then the
         * running service settles the resolver's proxy again, which "Only Oblivious DoH" decides too, on the main thread. Off
         * the main thread: it reads the data pack.
         */
        fun handNames(context: android.content.Context): IntArray {
            val read = org.visadahyu.datapavan.network.dns.DnsSettings.apply(context)
            mainThread.post { instance?.takeIf { it.active }?.recomputeResolverProxy() }
            return read
        }

        /** Has the running service look at the names' notifications again: the setting, the profile or a leave changed. */
        fun noticeNames() {
            mainThread.post { instance?.showDnsNotice() }
        }

        /**
         * The profile was turned on or off, or a wipe took the list by which a new app is known (ADR 0070, decision 9): it goes to where it is kept now, and the running service takes it anew where there is
         * none, and settles the notice; on the main thread, where it is read and written. Nothing is read while the tunnel is off.
         */
        fun newAppsAnew(context: android.content.Context) {
            val app = context.applicationContext
            mainThread.post {
                org.visadahyu.datapavan.network.internet.InternetSettings.of(app).moveThere()
                instance?.takeIf { it.active }?.let {
                    it.appsChanged = true
                    it.applyInternet()
                }
            }
        }

        /** Has the running service read blocking's facts again and hand them, as a change of what is covered does. */
        fun handBlocking() {
            mainThread.post { instance?.takeIf { it.active }?.let { it.blocking.apply(full = true) } }
        }
    }
}
