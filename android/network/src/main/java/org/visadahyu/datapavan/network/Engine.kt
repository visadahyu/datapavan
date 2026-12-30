package org.visadahyu.datapavan.network

/**
 * The packet engine in Rust (`core/net`, ADR 0012), through its JNI bridge (`core/network-jni`). One
 * engine runs at a time; it owns the tunnel's descriptor from [nativeStart] or [nativeSwapTunnel] until
 * [nativeStop].
 */
internal object Engine {
    init {
        System.loadLibrary("datapavan_network")
    }

    /**
     * Starts the engine on the tunnel descriptor [fd], which it takes over (from
     * `ParcelFileDescriptor.detachFd()`). It calls back into [service] for `ownerUid` and
     * `protectSocket`. [keepFlows] is how many of the latest flows it keeps for debug builds; 0 in
     * release builds, where the connection log (W4) decides what is recorded. [tableFd], if not -1, is
     * a descriptor of the IP-to-organisation table (ADR 0036), [tableLength] bytes from [tableStart],
     * which the engine takes over as well.
     */
    external fun nativeStart(
        service: NetworkVpnService,
        fd: Int,
        mtu: Int,
        keepFlows: Int,
        tableFd: Int,
        tableStart: Long,
        tableLength: Long,
        /** The tunnel's spare addresses, for a network that uses the common ones itself (ADR 0041). */
        spareAddresses: Boolean,
    ): Boolean

    /**
     * Hands the running engine the tunnel set up again with the same addresses on the same VPN network
     * ([TunnelSetup]), the descriptor [fd], which it takes over as [nativeStart] does (from
     * `ParcelFileDescriptor.detachFd()`): the engine goes
     * on with it in place of the old tunnel, keeping its connections, mappings, ping sockets, chain,
     * names, stand-ins and counters. It handles what was still queued on the old one, and closes it a second
     * later (ADR 0044, unit 12b). Returns whether it took it; false, with [fd] closed, when no engine
     * runs or it could not take it.
     */
    external fun nativeSwapTunnel(fd: Int): Boolean

    /**
     * Before Android is asked for a tunnel in the place of the running one: from now on the engine hands the apps nothing more of what
     * they download, and this returns once they have what was on its way, a tenth of a second later at the most. So nothing of it is
     * sent while the tunnel has no routes, when it would leave on the network beneath (ADR 0044). Returns whether nothing was on its
     * way in the end; false as well when no engine runs. The downloads go on once the engine has the new tunnel ([nativeSwapTunnel])
     * and its routes are there, at [nativeLetGo], or three seconds later.
     */
    external fun nativeHold(): Boolean

    /** Ends what [nativeHold] began, where no new tunnel came or another engine took it. */
    external fun nativeLetGo()

    /** Stops the engine and closes the tunnel's descriptor. */
    external fun nativeStop()

    /**
     * The MTU the kernel keeps for the route of the connected socket [fd] (`IP_MTU`), or -1 when it says
     * nothing: how [TunnelMtu]'s probe reads the first hop's, since `android.system.Os` offers apps no
     * `getsockoptInt`. The caller keeps [fd] open for the call; no engine needs to run.
     */
    external fun nativeRouteMtu(fd: Int): Int

    /**
     * Whether Android's filter for the apps inside a VPN holds the network part itself ([OwnFilter]): 1 where it does, 0 where not,
     * -1 where that cannot be told. [fd] is a new UDP socket, of IPv4 where [v4], bound to the network beneath, whose interface is
     * [network]; the caller keeps it open for the call, half a second at the most. Nothing leaves the phone; no engine needs to run.
     */
    external fun nativeOwnFilter(fd: Int, v4: Boolean, network: Int): Int

    /** The release month of the organisation table the engine reads, such as "2026-11", or "" for none. */
    external fun nativeOrganisations(): String

    /**
     * The network beneath the tunnel or its DNS server changed; [dns] is its DNS server's address, or
     * "" for none, and [moved] says whether the network itself is another one, which closes UDP flows.
     */
    external fun nativeNetworkChanged(dns: String, moved: Boolean)

    /**
     * The counters: TCP flows, UDP flows, bytes up, bytes down, flows without an owner, refused,
     * unreachable, failed, packets skipped, packets in, packets out, server names read from TLS and
     * from QUIC, QUIC flows whose name could not be read, hellos that offered ECH, hellos whose name
     * was an ECH public name, and flows of an app's own plain and encrypted DNS; then those that
     * `Counters::snapshot` in core/net lists after them: among them the refusals and evictions of the
     * budget for the engine and for each app, the echo requests carried, their replies, and those
     * refused, unsupported or dropped (ADR 0044, decisions 3 and 5), and last the datagrams put together
     * from the apps' fragments, those the engine's kernel refused to send as too long, dropped, and the
     * routers' "fragmentation needed" and "packet too big" passed on to the apps (the proposal for decision 5;
     * the 20th counts the fragments dropped); and last the seconds, and segments with no count, placed in no
     * state because their app's state was told too late (W5, ADR 0046); and at 67 to 70 tracker blocking's
     * (W8, part 3a, ADR 0053): lookups answered with no address, connections refused, of those the ones refused
     * by their address, and connections whose start was held while it read as an unfinished hello. New ones are
     * only appended. None names a destination.
     * Empty when no engine runs.
     */
    external fun nativeCounters(): LongArray

    /**
     * What the tunnel carried for each app since its engine began, or since the live view was last cleared, as Android may have
     * counted it (BH4; core/net/src/engine/counted.rs): the least of all that was read and given to a flow, then for each app its UID, -1
     * for traffic Android named no app for, the bytes received and the most of those sent. Read by [org.visadahyu.datapavan.network.outside.Counted].
     * Empty when no engine runs.
     */
    external fun nativeCounted(): LongArray

    /** Hands the connection log every waiting record now, with each open flow's segment so far; debug builds' test only. */
    external fun nativeFlushLog()

    /**
     * Gives the native allocator's free pages back to the system, by bionic's own purge: 2 where `M_PURGE_ALL` did it
     * (Android 14 and later), 1 where `M_PURGE` did, 0 where neither did. Holds no lock of the engine ([FreedPages]).
     */
    external fun nativePurgeMemory(): Int

    /**
     * Turns chaining on (W6, ADR 0038): [proxy] and [port] are the address of the tool's SOCKS5 proxy,
     * [user] and [password] its credentials or null, [toolUid] the tool's UID, [apps] the UIDs of the
     * chained apps or null for every app but the tool, [udp] whether the tool carries UDP, and
     * [logDestinations] whether chained flows' destinations go to the log. An empty [proxy] turns
     * chaining off. Returns whether a chain is on; false when no engine runs, as at a start, where
     * the network part sets the chain before the engine (unit 12b), or for a moment while the tunnel is set up
     * again with other addresses: the chain is kept all the same, and the next engine starts with it
     * (ADR 0044, unit 12). Stopping the tunnel forgets it.
     */
    external fun nativeChain(
        proxy: String,
        port: Int,
        user: ByteArray?,
        password: ByteArray?,
        toolUid: Int,
        apps: IntArray?,
        udp: Boolean,
        logDestinations: Boolean,
    ): Boolean

    /**
     * Sets the WireGuard configuration [text], in wg-quick's form, as the tunnel [id] (not 0), in place of the
     * one of that number if any (W7, ADR 0035), with "Local network directly" as [localNetwork] says. The text
     * is handed over unwrapped; the caller zeroes its array after. Returns "" when it is set, else why it is
     * refused: a code, a line and a key, never a value (core/net/src/wireguard/config.rs, `Refusal`), or
     * `too-many` for a new one past the engine's bound of eight (`MAX_TUNNELS`, W7, part 2). Kept for the
     * engines to come while none runs, as the chain is; stopping the tunnel forgets it.
     */
    external fun nativeTunnelSet(id: Int, text: ByteArray, localNetwork: Boolean): String

    /**
     * Removes the configuration of the tunnel [id] (W7). The routes to it stay: its apps wait, their flows
     * refused and never sent directly, until [nativeTunnelRoutes] sends them elsewhere or the configuration is
     * set again.
     */
    external fun nativeTunnelRemove(id: Int)

    /**
     * Reads the WireGuard configuration [text] without setting it, for the import (W7, part 2): `refused WHY`, or
     * `ok` and what it does, a line each and never a key (core/net's `Config::describe`): `endpoint HOST PORT`,
     * `address A/P`, `dns A`, `allowed A/P`, `everything 1|0` (whether `AllowedIPs` carry every destination of
     * each version it has an address of), `preshared 1|0`, `mtu N`, `keepalive N` where set, and last a line for
     * each app it names, `only PACKAGE` (`IncludedApplications`) or `except PACKAGE` (`ExcludedApplications`),
     * which the import offers as the choice of apps for the user to confirm ([org.visadahyu.datapavan.network.tunnel.Import]).
     * The endpoint is for the screen alone: the dump and the log never print it. The caller zeroes its array after.
     */
    external fun nativeTunnelParse(text: ByteArray): String

    /**
     * Puts the tunnels [ids] first, in that order (W7, part 2): the first is the default tunnel, which flows of no
     * app and ICMP echo take while any app goes through a tunnel. The others stay after them as they were, and
     * each keeps its session.
     */
    external fun nativeTunnelOrder(ids: IntArray)

    /**
     * Sends each app of [uids] through the tunnel at the same place in [tunnels], every other app its other way,
     * and keeps their destinations only where [logDestinations] says ("Log where these apps connect", W6's
     * switch). Replaces every route (W7).
     */
    external fun nativeTunnelRoutes(uids: IntArray, tunnels: IntArray, logDestinations: Boolean)

    /**
     * Every installed app's UID, while the network part routes any app (a configuration or the tool), or null when it
     * routes none (W7, part 2, fix round, the maintainer's word of 2026-11-20): a flow of a UID outside them, an app
     * installed since, waits while the engine asks [NetworkVpnService.routeOfApp], and goes nowhere until it answers.
     * [held] says the network part holds every app (ADR 0047, decision 7, or a state that cannot be opened): the
     * lookups Android names no app for are then held too (ADR 0058, decision 1).
     */
    external fun nativeKnownApps(uids: IntArray?, held: Boolean)

    /**
     * Debug builds: the engine's answers for the apps the network part did not name, one per line, `uid
     * direct|tool|tunnel:N|refused`.
     */
    external fun nativeAppAnswers(): String

    /**
     * Each tunnel's state, one per line: `id handshake received error not-answering plain-dns connected flows
     * configured resolutions`, the times in milliseconds ago and `-` for none; `configured` is 0 for a tunnel apps
     * are routed to whose configuration is not set, whose apps wait. No key, no address, no endpoint. Empty when
     * no engine runs.
     */
    external fun nativeTunnelStates(): String

    /**
     * Debug builds' check (scripts/verify-wireguard.sh): how many of the flows kept went each way, by app, one
     * per line: `uid route count`, the route `direct`, `tool` or `tunnel:N`, the UID `-` for flows of no app. No
     * destination.
     */
    external fun nativeFlowRoutes(): String

    /**
     * Whether the answers of the tunnel's DNS address reach the apps with a time to live of 0, so that
     * Android's resolver, which keeps one cache for all apps of a network, keeps none of them; debug
     * builds' DNS spike only, for now (W6).
     */
    external fun nativeUncacheAnswers(on: Boolean)

    /**
     * Hands the running engine a reading of the apps' states ([org.visadahyu.datapavan.network.activity.States],
     * ADR 0046, decision 1): it places every second the reading covers and cuts the log's segments where an
     * app's state changed. Whether an engine took it; false when none runs or the message is not one of its
     * version.
     */
    external fun nativeStates(message: ByteArray): Boolean

    /**
     * What the live view "Now" draws ([org.visadahyu.datapavan.network.activity.Snapshot]): each app's bytes by
     * state in the last 10 minutes, the last hour and since the screen came on, and its destinations, from
     * the engine's memory. Empty when no engine runs. Cheap: read every second while the view is open.
     */
    external fun nativeActivity(): ByteArray

    /**
     * Checks a data pack's signature against [keys] and reads its header, with the same Rust code as the audit
     * ([org.visadahyu.datapavan.datapack.PackNative]), so that the network part reads the pack the audit verifies.
     */
    external fun nativeReadDataPack(pack: ByteArray, keys: String): IntArray

    /** Reads the header of the APK's own data payload; as [nativeReadDataPack]. */
    external fun nativeReadDataPayload(payload: ByteArray): IntArray

    /**
     * Reads the εxodus network signatures of the data pack's `exodus/trackers.tsv` ([table]) and keeps them for
     * [nativeTrackersOf], in place of any before: how many trackers have one, how many alternatives were read
     * and how many were refused as outside the subset the network part matches; empty for a table that is not one. No
     * engine needs to run.
     */
    external fun nativeTrackers(table: ByteArray): IntArray

    /**
     * For each line `host<TAB>port` of [hosts] (a name, or an address as text), the names of the trackers whose
     * network signature matches it, separated by tabs, one line each, empty for none.
     */
    external fun nativeTrackersOf(hosts: String): String

    /**
     * Forgets everything the live view holds: every app's bytes in every window, its destinations, the window
     * while the screen was off and the organisations looked up; seconds before now stay out of the view when
     * they are placed later. ADR 0047's profile will call it at each screen-off (W9); for now only debug
     * builds' dump reaches it (`activity-clear`). It cannot clear the flows still open, nor what waits for the
     * log. Nothing when no engine runs.
     */
    external fun nativeClearActivity()

    /**
     * The messengers' apps whose built-in proxies the engine infers, each UID of [uids] of the family at the same
     * place in [families] (0 Telegram, 1 WhatsApp, 2 Signal), and the proxies Android's setting names, one `host port`
     * a line in [android] (W8, part 2a, ADR 0052), and whether Private DNS is strict on the network part's network
     * ([strictDns]), which hides the apps' lookups from the network part; and the network beneath's on-link prefixes,
     * one `address length` a line in [onLink], with its [transport] (0 none, 1 Wi-Fi, 2 Ethernet, 3 cellular, 4 other),
     * for the "local" fact (the proxy record's unit B); and (unit C) the apps whose own proxies the user chose to log,
     * by UID ([logged]), the circumvention tools by UID ([tools]), and Android's PAC handler's UID, or -1 for none
     * ([pacHandler]), which the engine never counts among the chosen; and (unit D) the tools whose own connections the
     * user chose to log, by UID ([loggedTools]); and (W9, the threat model's fixes, M1) whether Android 17's local-network
     * rule holds ([localRule]: the permission resolves and no proxy of Android's setting is in force), with the network
     * beneath's DNS servers, one address a line ([localDns]), whose port 53 it exempts. Kept for the engines to come, as
     * the chain is.
     */
    external fun nativeProxies(
        families: IntArray,
        uids: IntArray,
        android: String,
        strictDns: Boolean,
        onLink: String,
        transport: Int,
        logged: IntArray,
        tools: IntArray,
        pacHandler: Int,
        loggedTools: IntArray,
        localRule: Boolean,
        localDns: String,
    )

    /**
     * The network beneath's own HTTP proxy for the engine (the proxy record's unit S2), or none: the network's handle
     * ([network], `Network.getNetworkHandle`), the proxy's usable socket addresses, one `address port` a line
     * ([proxies]; empty for none), its exclusion list as Android gives it, comma-separated,
     * whether the network has IPv4 and IPv6 ([ipv4], [ipv6]: a destination of a family it has not never goes to the
     * proxy), and the user's choice "Send apps through this proxy" ([always]). A direct app's TCP
     * that cannot connect directly then goes through it by `CONNECT`, or every one with [always]. Kept for the engines
     * to come, as the chain is; the engine keeps what it learned of a proxy handed again the same.
     */
    external fun nativeBeneathProxy(network: Long, proxies: String, exclusions: String, ipv4: Boolean, ipv6: Boolean, always: Boolean)

    /**
     * What the running engine learned of the network's own proxy (S2): one digit, 1 where the proxy comes first, plus 2
     * where names come first through it, plus 4 where it asked for a password; empty while none is set or no engine
     * runs.
     */
    external fun nativeBeneathState(): String

    /**
     * The network beneath's on-link prefixes and transport the engines were last handed, as `TRANSPORT ADDRESS/LENGTH...`
     * (the proxy record's unit B, the "local" fact); debug builds only.
     */
    external fun nativeProxyOnLink(): String

    /** The messengers' client packages the engine's table holds (`data/messengers`), one `family package` a line. */
    external fun nativeMessengerClients(): String

    /**
     * The kept flows that went through a proxy, one per line as `protocol app destination uid kind how flags asked
     * proxy-name cover name` (core/network-jni's `proxy_line`); debug builds only. No credential: the engine keeps none.
     */
    external fun nativeFlowProxies(): String

    /**
     * The flows kept, one per line as `protocol app destination uid outcome named-by ech dns network dns-name name`,
     * `dns-name` being the DNS answer's name where it differs from the connection's own; debug builds only.
     */
    external fun nativeFlows(): String

    /**
     * The reply to the engine's exchange [ticket] (W8, part 1; [org.visadahyu.datapavan.network.dns.Exchanger]):
     * [outcome] 200 or 0 with [body], another HTTP status, or -1 (no answer in time), -2 (reset once the TLS hello
     * was out, or a certificate that does not check), -3 (refused, closed, or anything else). Whether a lookup
     * still waited for it. From any thread; it never waits for the engine.
     */
    external fun nativeExchanged(ticket: Long, outcome: Int, body: ByteArray?): Boolean

    /**
     * The encrypted resolver for direct apps' names (W8, part 1): the data pack's ODoH relays, targets and pairs and
     * the presets, and the user's [setting] ([org.visadahyu.datapavan.network.dns.DnsSettings.engineSetting]); kept
     * for the engines to come and set on the one that runs. How many relays, targets, pairs allowed and presets
     * were read.
     */
    external fun nativeDns(relays: String, targets: String, pairs: String, presets: String, setting: String): IntArray

    /**
     * What Android says of the network beneath: whether it is behind a captive portal ([portal]: no failure of the
     * encrypted ways counts while it is), whether Android validated it ([validated]: when it becomes so, the ways'
     * holds go), and its search domains.
     */
    external fun nativeDnsNetwork(portal: Boolean, validated: Boolean, domains: String)

    /**
     * The encrypted resolver's state, `key value` lines: `way` (`off`, `none`, the way that answered last, or
     * `fallback SECONDS`, `failing SECONDS`), `strict`, `validated`, `portal`, `held`, `answers ...`. It names no
     * lookup.
     */
    external fun nativeDnsStatus(): String

    /**
     * The user pauses "Only Oblivious DoH" ([on]), where it is on, or ends its pause: while it lasts, names go by the other
     * encrypted ways after Oblivious DoH's, never to the network's resolver. It ends by itself once Oblivious DoH answers a
     * name, on another network, by another setting, and after an hour at the latest, asleep or awake. Kept in the engine's
     * memory alone. Whether it is paused now.
     */
    external fun nativePauseOnlyOdoh(on: Boolean): Boolean

    /**
     * The engine asks a relay of Oblivious DoH itself, at most once for each call, by a question that names nothing (`.` NS), where
     * "Only Oblivious DoH" is on, not paused, and names have no answer; when to call it is [org.visadahyu.datapavan.network.dns.OnlyOdoh.askInMs]'s.
     * An answer ends that names have none, which the engine then tells (`NetworkVpnService.dnsChanged`). Returns at once; nothing when
     * no engine runs.
     */
    external fun nativeAskRelay()

    /**
     * Forgets the durations of exchanges the encrypted resolver kept for [nativeDnsStatus]'s `latency` lines, so
     * that they read only the exchanges answered after it: debug builds' `dns-times-clear`, for the speed budget's
     * check (ADR 0039). Nothing when no engine runs.
     */
    external fun nativeDnsTimesClear()

    /**
     * A way through the resolver's proxy opened where there was none (ADR 0042, "Android's proxy"): the encrypted
     * steps' holds and what the resolver learned of them go, as on a change of network, and the answers kept stay, so
     * that a step that failed without the proxy is tried again at once. Nothing when no engine runs.
     */
    external fun nativeDnsWaysChanged()

    /**
     * The ways of the four tables for the network screen, as [org.visadahyu.datapavan.network.dns.DnsCatalogue] reads
     * them.
     */
    external fun nativeDnsCatalogue(relays: String, targets: String, pairs: String, presets: String): String

    /**
     * Reads tracker blocking's graded table (W8, part 3a; ADR 0053): [table] is `blocking/hosts.tsv` of the data pack
     * the audit verifies, with a debug build's row for the lab's names after it
     * ([org.visadahyu.datapavan.network.blocking.LabRow]), nine tab-separated columns a row. The library keeps it for
     * [nativeBlocking], in place of any before, and returns how many rows it holds and how many are graded `block`,
     * `keep` and `code`; empty for a table it refuses, which keeps none, so that nothing is blocked by half a table.
     * No engine needs to run. A new table empties the engine's tallies: they count by its rows.
     */
    external fun nativeBlockingTable(table: ByteArray): IntArray

    /**
     * Sets tracker blocking whole ([org.visadahyu.datapavan.network.blocking.Handover.text]), on the table
     * [nativeBlockingTable] last read: one `key value...` a line, `on 0|1`, `tool-dns 0|1`, `paused MS` (the global
     * pause's milliseconds left), `covered UID UID ...`, `graded UID HOST block|keep` (a row's grade decided for one
     * app: a `code` row from the app's code, or an exception's `keep`), `allowed UID MS|-` (an app allowed for MS more
     * milliseconds, or `-` until blocked again) and `entry UID HOST` (one row allowed in one app), HOST written as the
     * table writes it. The library turns the times into deadlines on the time since the phone started, so that a
     * clock set back stretches none, and keeps the setting for the engines to come; stopping the tunnel forgets it.
     */
    external fun nativeBlocking(setting: String)

    /**
     * What blocking counted in the running engine's memory, one line per app and row,
     * `uid<TAB>host<TAB>lookups<TAB>connections<TAB>sinceMs`: lookups answered with no address apart from connections
     * refused, and since when, in milliseconds since 1970 ([org.visadahyu.datapavan.network.blocking.Tallies]). Empty
     * when no engine runs; [nativeClearActivity] clears it. Never written anywhere (ADR 0047): "Now" alone reads it.
     */
    external fun nativeBlocked(): String

    /**
     * Sets the apps whose internet the user cut (ADR 0067), whole each time ([org.visadahyu.datapavan.network.internet.InternetHandover]),
     * one `key value...` a line: `unnamed 0|1` (whether what Android names no app for is refused while any app is cut; 0 too once
     * Android is no longer asked whose a flow is), `paced 0|1` (Android 10, where each question costs a descriptor: an app
     * refused again and again gets its resets later and later, 0 where the line is not there), `network KIND HANDLE` (the network
     * beneath: KIND as [nativeProxies]' transport, 0 none known, 1 Wi-Fi, 2 Ethernet, 3 mobile data, 4 other, and its
     * `Network.getNetworkHandle`, 0 for none; an app cut on one kind is refused while it is not known, as where the line is not
     * there) and `cut UID KINDS LEFT` for each app: KINDS the sum of 1, cut on Wi-Fi and every other network but mobile data, 2,
     * on mobile data, and 4, let through only while the user uses it; LEFT the milliseconds left of "Allow for an hour", 0
     * for none. What it cuts that is open ends at once, idle connections too; the same setting again does nothing (while an hour runs its LEFT is
     * another each time, which ends nothing either). To be called before [nativeStart], and again at each change of the network, in the callback itself
     * and before [nativeNetworkChanged].
     * Kept for the engines to come, as the chain is; stopping the tunnel forgets it.
     */
    external fun nativeInternet(setting: String)

    /**
     * What the running engine refused of each app whose internet is cut, since it was cut or since [nativeClearActivity], one line
     * per app, `uid<TAB>lookups<TAB>connections` ([org.visadahyu.datapavan.network.internet.InternetTries]), the UID unsigned,
     * 4294967295 for what Android names no app for: lookups answered with no address apart from connections, datagrams and
     * pings refused. Empty when no engine runs. Never written anywhere (ADR 0047): "Now" alone reads it.
     */
    external fun nativeInternetTries(): String
}

/** The network part's Rust reader of data packs (core/engine's `datapack`, through the network part's own library). */
internal object NetworkPacks : org.visadahyu.datapavan.datapack.PackNative {
    override fun readDataPack(pack: ByteArray, keys: String): IntArray = Engine.nativeReadDataPack(pack, keys)

    override fun readDataPayload(payload: ByteArray): IntArray = Engine.nativeReadDataPayload(payload)
}
