package org.visadahyu.datapavan.network.activity

import java.net.InetAddress
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * What "Now" and each app's history say of an app's own proxy (W8, part 2a; ADR 0052), as a pure function the JVM
 * tests hold: the proxy's kind, how the network part knows it (read from the connection, or inferred from where and how
 * it connects), where it is, and the facts beside it. Never who runs it: an address's organisation hosts it, it does
 * not run it (ADR 0036, decision 4); never whether the user chose it; never a password, which the engine never keeps.
 */
object ProxyFacts {
    /** Where a proxy's address is: on the user's local network, in a network the organisation table names, or neither. */
    enum class Where { LOCAL, NETWORK, UNKNOWN }

    /**
     * The kinds as the screens name them: a SOCKS5, SOCKS4 or HTTP (`CONNECT`) proxy, whose reply confirmed it, or a
     * messenger's; and [REQUEST], a plain HTTP request in the absolute form a proxy takes, which nothing confirms:
     * origin servers take that form too, so its row says what the request asked for, never that the server is a
     * proxy (fix round of W8 part 2a).
     */
    enum class Kind { SOCKS5, SOCKS4, HTTP, REQUEST, MTPROTO, WHATSAPP, SIGNAL }

    /**
     * What a row says of its proxy. [kept] is false when the engine left the flow's own address and names out for
     * the switch ([LogRecord.Proxy.leftOut], never read from an address of zeros): then only the kind and the facts
     * that name nothing are shown. [at] is the proxy's own name or its address, with its port; [asked] the
     * destination asked for, with its port, for a declared proxy, and empty for a plain request's while the switch
     * is off ([askedLeftOut]); [maker] the company whose network the address is not, where the network part can tell;
     * [cover] and [coverOwner] the name an inferred proxy's hello sent and, where the owners' table names both, the
     * company it belongs to beside the network's; [shownOnly] whether "Now" shows this first hop only for its window,
     * as the engine marks it (snapshot version 5), never in the history; [unsure] whether the engine could not tell
     * that a record left out was this messenger's proxy ([LogRecord.Proxy.unsure]), a record's only.
     */
    data class Facts(
        val kind: Kind,
        val declared: Boolean,
        val kept: Boolean,
        val at: String,
        val asked: String,
        val where: Where,
        val organisation: String,
        val maker: String,
        val setting: Boolean,
        val password: Boolean,
        val cover: String,
        val coverOwner: Pair<String, String>?,
        val shownOnly: Boolean = false,
        val unsure: Boolean = false,
    ) {
        /** Whether a plain request's destination asked for was left out for the switch, its server kept. */
        val askedLeftOut: Boolean get() = kind == Kind.REQUEST && asked.isEmpty()
    }

    /**
     * The facts of [proxy] at [address] and [port]. [appMaker] is the app's company group's name, where the owners'
     * table knows it, and [networkGroup] and [coverGroup] give the company group of a network by its AS number and of
     * a host name, with [groupName] naming a group; for an inferred proxy outside its maker's network the maker is
     * the messenger's own name. [shownOnly] is the snapshot's mark of a first hop "Now" shows only; a record of the
     * history never has it.
     */
    fun of(
        proxy: LogRecord.Proxy,
        address: InetAddress,
        port: Int,
        asn: Long = 0,
        appMaker: String? = null,
        networkGroup: (Long) -> String? = { null },
        coverGroup: (String) -> String? = { null },
        groupName: (String) -> String = { it },
        shownOnly: Boolean = false,
    ): Facts {
        val kind = when (proxy.kind) {
            LogRecord.PROXY_SOCKS5 -> Kind.SOCKS5
            LogRecord.PROXY_SOCKS4 -> Kind.SOCKS4
            LogRecord.PROXY_CONNECT -> Kind.HTTP
            LogRecord.PROXY_FORWARD -> Kind.REQUEST
            LogRecord.PROXY_MTPROTO -> Kind.MTPROTO
            LogRecord.PROXY_WHATSAPP -> Kind.WHATSAPP
            else -> Kind.SIGNAL
        }
        val kept = proxy.kept
        // "Local" is the engine's, from the network beneath's on-link prefixes, in every snapshot and every record from
        // log version 7, whatever the switch says; only an older record, which never said, is read from its address.
        val where = when {
            proxy.local ?: isLocal(address) -> Where.LOCAL
            proxy.organisation.isNotEmpty() -> Where.NETWORK
            else -> Where.UNKNOWN
        }
        val network = networkGroup(asn).takeIf { asn != 0L }
        val maker = when {
            !proxy.declared && proxy.outsideMaker -> when (kind) {
                Kind.MTPROTO -> "Telegram"
                Kind.WHATSAPP -> "WhatsApp"
                else -> ""
            }
            // A declared proxy's network is said not to be the app maker's only where the owners' table names both
            // companies, and they differ.
            appMaker != null && network != null && groupName(network) != appMaker -> appMaker
            else -> ""
        }
        val coverOwner = proxy.cover.takeIf { it.isNotEmpty() }?.let(coverGroup)?.let { cover ->
            network?.takeIf { it != cover }?.let { groupName(cover) to groupName(it) }
        }
        val at = proxy.proxyName.ifEmpty { address.hostAddress.orEmpty() }
        return Facts(
            kind = kind,
            declared = proxy.declared,
            kept = kept,
            at = if (kept) hostPort(at, port) else "",
            asked = if (proxy.askedPort >= 0) hostPort(proxy.asked, proxy.askedPort) else "",
            where = where,
            organisation = proxy.organisation,
            maker = maker,
            setting = proxy.setting,
            password = proxy.password,
            cover = proxy.cover,
            coverOwner = coverOwner,
            shownOnly = shownOnly,
            unsure = proxy.unsure,
        )
    }

    /**
     * The engine's counters of apps' own proxies (ADR 0052), by their places: declared, with a password, inferred,
     * substituted, taken back, covers; (the proxy record's unit U) the `UDP ASSOCIATE`s tied, and the relays named
     * elsewhere; (unit S2) the network's own proxy's: its tries, opened, refused, password, unreachable, by name,
     * stale and the flows its switch's hold kept waiting (S2's review, m2); and (the forwarder) the flows sent to that
     * proxy in absolute form, sent by `CONNECT` after all, reset, whose first byte came late, and sent at once by a
     * refusal remembered. The last two groups say that this phone's network names a proxy. And the connections refused at
     * the address given to another app's name, and at one no longer known, which only apps sent through a tool make.
     */
    val COUNTERS: Set<Int> = (61..66).toSet() + (71..85) + (89..90)

    /**
     * The engine's counters as the network part's dump writes them: all of them in a debuggable build; in a release,
     * the proxies' as `-`, in their places, since they say that apps on the phone used proxies of their own, which ADR
     * 0047's searched phone must not show (fix round of W8 part 2a, S-m5).
     */
    fun dumpedCounters(counters: LongArray, debuggable: Boolean): List<String> =
        counters.mapIndexed { i, n -> if (debuggable || i !in COUNTERS) n.toString() else "-" }

    /** A host and port as people write them: an IPv6 address in brackets. */
    fun hostPort(host: String, port: Int): String = if (':' in host) "[$host]:$port" else "$host:$port"

    /**
     * Whether an address is on the user's own network by its range alone, for a record before log version 7, which never
     * said ([LogRecord.Proxy.local]): link-local (169.254/16, fe80::/10), private (10/8, 172.16/12, 192.168/16), or IPv6's
     * unique local addresses (fc00::/7). It is the engine's rule with no on-link prefixes told (core/net/src/local.rs,
     * rule 5; the proxy record's unit B): never CGNAT (100.64/10), never the deprecated site-local fec0::/10 (RFC 3879),
     * never an address of zeros. An IPv4-mapped IPv6 address reads as its IPv4 address. Loopback never reaches the
     * network part: a proxy on the phone itself is not seen.
     */
    fun isLocal(address: InetAddress): Boolean {
        val raw = address.address
        val mapped = raw.size == 16 && (0 until 10).all { raw[it].toInt() == 0 } && raw[10].toInt() == -1 && raw[11].toInt() == -1
        val b = (if (mapped) raw.copyOfRange(12, 16) else raw).map { it.toInt() and 0xff }
        return if (b.size == 4) {
            b[0] == 10 || (b[0] == 172 && b[1] in 16..31) || (b[0] == 192 && b[1] == 168) || (b[0] == 169 && b[1] == 254)
        } else {
            (b[0] and 0xfe) == 0xfc || (b[0] == 0xfe && (b[1] and 0xc0) == 0x80)
        }
    }
}
