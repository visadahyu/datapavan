package org.visadahyu.datapavan.network.ui

import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.TriedPlaces
import org.visadahyu.datapavan.network.activity.TriedPlaces.Companion.MINUTE_MS
import org.visadahyu.datapavan.network.activity.TriedPlaces.How
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.tunnel.TunnelStates.Kind

/** The way the user sends an app: directly, through their circumvention tool, or through the WireGuard configuration named. */
internal sealed interface AppWay {
    data object Direct : AppWay
    data object Tool : AppWay

    /** [name] and [slot], the configuration's number, null where the configurations cannot be opened now. */
    data class Tunnel(val name: String?, val slot: Int? = null) : AppWay

    /** Whether what went by [via], and the tunnel numbered so, as the log codes them, went this way: the network's own proxy is no way of the user's. */
    fun takes(via: Int, tunnel: Long): Boolean = when (this) {
        Direct -> via == LogRecord.VIA_DIRECT || via == LogRecord.VIA_NETWORK_PROXY
        Tool -> via == LogRecord.VIA_TOOL
        is Tunnel -> via == LogRecord.VIA_TUNNEL && slot != null && tunnel == slot.toLong()
    }
}

/** What the user set that can keep an app from working, in the order in which it may be the cause (ADR 0067, decision 5 (c)). */
internal enum class Cause { INTERNET, TRACKERS, UNNAMED, WAY, NAMES }

/** What holds for the whole phone and may be why an app does not work (ADR 0073, decision 2). */
internal sealed interface PhoneFact {
    data object NoNetwork : PhoneFact

    /** Android holds Datapavan's own packets back, after an update, until the phone starts again ([org.visadahyu.datapavan.network.OwnFilter]). */
    data object OwnHeld : PhoneFact

    /** Android's own word of the network, which can be what a network stops: it asks for a sign-in, or Android found no internet on it. */
    data object SignIn : PhoneFact
    data object NoInternet : PhoneFact

    /** Names have had no answer [since]: for the apps that go directly, or for all of them. */
    data class Names(val since: Long, val all: Boolean) : PhoneFact

    /** The WireGuard configuration that the app goes through does not answer, or cannot be used. */
    data class Tunnel(val way: AppWay.Tunnel, val kind: Kind) : PhoneFact
}

/** What is known of the phone at the look: of its network, of its names, of Datapavan's own packets, and of the configuration the app goes through. */
internal data class PhoneNow(
    /** Whether the tunnel has a network beneath it, and what Android says of that one; null while it said nothing. */
    val network: Boolean = true,
    val portal: Boolean? = null,
    val validated: Boolean? = null,
    /** For how many seconds the user's own way for names has had no answer, where they allow no other; else null: nothing tells it. */
    val namesOut: Long? = null,
    /** Whether Android asks Datapavan for the address of a provider that every app's names go to. */
    val provider: Boolean = false,
    val ownHeld: Boolean = false,
    /** The state of the configuration that the app goes through; null for an app that goes another way, or where it cannot be told. */
    val tunnel: Kind? = null,
)

/** One sentence of the account, or two that belong together, in the order in which they stand (ADR 0073, decisions 4 to 6 and 9). */
internal sealed interface Said {
    /** Android is no longer asked whose a connection is: nothing can be said of one app. */
    data object Unasked : Said

    /** Of the [places] tried, no data came back [from] some: behind [AppAccount.SILENT_SAID]. */
    data class From(val places: Int, val from: Int) : Said
    data class NoneOf(val places: Int) : Said
    data class EachOf(val places: Int) : Said

    /** Whether any data came back, with no number. */
    data object Back : Said
    data object NoneBack : Said

    /** Why there is no number: not every place is kept. */
    data object NotKept : Said

    /** No data passed [since]; [beside] what Datapavan refused, which stands above. */
    data class Nothing(val since: Long, val beside: Boolean) : Said

    /** Datagrams that nothing came back for, which are not counted: [alone], where there is nothing else to say. */
    data class Datagrams(val alone: Boolean) : Said

    /** What Datapavan refused is not counted either. */
    data object RefusedApart : Said

    /** The time it is of: the ten minutes before [at]; since a moment in them; or less than a minute. */
    data class TenMinutes(val at: Long) : Said
    data class Between(val since: Long, val at: Long) : Said
    data object Short : Said

    /** What a try that nobody answers takes to show here; and that it may not show at all, through WireGuard. */
    data object Late : Said
    data object LateTunnel : Said

    /** It is of every app that shares this one's number in Android. */
    data object Together : Said

    /** Whether data came back for other apps by the same way. */
    data object OthersBack : Said
    data object OthersNone : Said

    /** What it cannot tell; [beside] what Datapavan refused. */
    data class CannotTell(val beside: Boolean) : Said
}

/** What helps to find the cause (ADR 0073, decision 7), the nearest first. */
internal enum class Help { NETWORK, TOOL, LEAVE_OUT, VPN_OFF }

/** What decides which [Help] fits, beside the settings that stand. */
internal data class HelpFacts(
    val network: Boolean = true,
    /** Whether a tool is set up in Datapavan, that this app could go through; and whether this app is that tool. */
    val tool: Boolean = false,
    val isTool: Boolean = false,
    /** Android's "Block connections without VPN", null where Android did not say. */
    val lockdown: Boolean? = null,
    /** Whether the VPN turned off would show the network what was hidden from it ([offUncovers]). */
    val uncovers: Boolean = true,
)

/**
 * Whether turning the VPN off uncovers other apps, so that the page does not advise it (ADR 0073, decision 7): where any app goes through the tool ([chained]) or a WireGuard
 * configuration ([tunnelled], null where that cannot be read now), any is [limited], or "Only Oblivious DoH" is on ([onlyOdoh]).
 */
internal fun offUncovers(chained: Boolean, tunnelled: Boolean?, limited: Boolean, onlyOdoh: Boolean): Boolean = chained || tunnelled != false || limited || onlyOdoh

/**
 * What helps an app that goes [way], with [found] the settings of the user's that stand and may be the cause, and [limited] whether its internet is limited by choice,
 * now or after its hour.
 *
 * Without a network nothing does. Another network and the tool tell something only while Datapavan lets the app out. The last two tell whether it is Datapavan, and only where no setting is left to
 * change first. The VPN is turned off only where that uncovers nobody, and where the phone has internet without it. Leaving one app out tells the same of an app that
 * goes directly; but where Android blocks connections without a VPN that app would have none at all, and so nothing is advised where Android did not say.
 */
internal fun helps(found: List<Cause>, way: AppWay, limited: Boolean, facts: HelpFacts): List<Help> = buildList {
    if (!facts.network) return@buildList
    if (Cause.INTERNET !in found) {
        add(Help.NETWORK)
        if (way == AppWay.Direct && facts.tool && !facts.isTool) add(Help.TOOL)
    }
    if (found.isNotEmpty()) return@buildList
    if (!facts.uncovers) {
        if (facts.lockdown != true) add(Help.VPN_OFF)
    } else if (way == AppWay.Direct && !facts.isTool && !limited && facts.lockdown == false) {
        add(Help.LEAVE_OUT)
    }
}

/** What the page says at one look: of the phone, what Datapavan refused ([refused], of [Cause.INTERNET] and [Cause.TRACKERS]), and of the app. */
internal data class Account(val phone: List<PhoneFact>, val refused: List<Cause>, val said: List<Said>, val facts: HelpFacts = HelpFacts())

/**
 * What "This app does not work" says that Datapavan saw of an app, and never why (ADR 0073): a rule without Android, from what the network part holds already.
 *
 * **It counts places, never connections:** a name, however it was learned, whatever the protocol and the address; an address where there is no name. Of each it asks one
 * thing: whether any of the app's own data came down in the window. That a connection opened says nothing: through WireGuard it counts as open before a packet has left.
 */
internal object AppAccount {
    /**
     * Whether the page says from how many places no data came back where data came from others. **Off until ordinary apps that work were looked at** (ADR 0073, decision 4):
     * where they show such places as a rule, the sentence would frighten for nothing. Off, the page says only that data came back, or that none did from any place.
     */
    const val SILENT_SAID = false

    /** How long names are without an answer before the page says so, as the notification does ([org.visadahyu.datapavan.network.dns.OnlyOdoh.NOTICE_AFTER_S]). */
    private const val NAMES_AFTER_S = 10L
    private const val TCP = 6

    /** The app and its way, and what it is read from. */
    class Asked(
        val uid: Int,
        val way: AppWay,
        val snapshot: Snapshot,
        val held: TriedPlaces.Held,
        /** Whether Android is asked whose a connection is ([org.visadahyu.datapavan.network.owner.Owners.asks]). */
        val asks: Boolean = true,
        /** Whether other apps share its number. */
        val together: Boolean = false,
        /** Whether its internet is limited now, and something of it was refused since that was counted. */
        val limits: Boolean = false,
        /** Whether tracker blocking refuses this app a name, which the engine counts at once and the log's record tells a minute later. */
        val blocks: (String) -> Boolean = { false },
        val phone: PhoneNow = PhoneNow(),
    )

    fun of(asked: Asked, facts: HelpFacts = HelpFacts(), silentSaid: Boolean = SILENT_SAID): Account {
        val at = asked.snapshot.taken
        val phone = phone(asked.phone, asked.way, at)
        val places = Places(asked)
        val refused = buildList {
            if (asked.limits || places.limited) add(Cause.INTERNET)
            if (places.blocked) add(Cause.TRACKERS)
        }
        if (!asked.asks) return Account(phone, refused, listOf(Said.Unasked, Said.CannotTell(refused.isNotEmpty())), facts)
        val start = TriedPlaces.firstMinute(at) * MINUTE_MS
        val since = maxOf(start, asked.held.since, asked.held.back[asked.uid] ?: 0)
        val said = buildList {
            val nothing = places.nothing
            when {
                nothing && places.datagrams -> add(Said.Datagrams(alone = true))
                nothing -> add(Said.Nothing(since, beside = refused.isNotEmpty()))
                places.partly -> {
                    add(if (places.anyBack) Said.Back else Said.NoneBack)
                    add(Said.NotKept)
                }
                places.back == 0 -> add(Said.NoneOf(places.silent))
                !silentSaid -> add(Said.Back)
                places.silent == 0 -> add(Said.EachOf(places.back))
                else -> add(Said.From(places.back + places.silent, places.silent))
            }
            if (!nothing && places.datagrams) add(Said.Datagrams(alone = false))
            if (!nothing && refused.isNotEmpty()) add(Said.RefusedApart)
            when {
                at - since < MINUTE_MS -> add(Said.Short)
                nothing && !places.datagrams -> Unit
                since == start -> add(Said.TenMinutes(at))
                else -> add(Said.Between(since, at))
            }
            add(if (places.tunnelled) Said.LateTunnel else Said.Late)
            if (asked.together) add(Said.Together)
            others(asked)?.let(::add)
            add(Said.CannotTell(refused.isNotEmpty()))
        }
        return Account(phone, refused, said, facts)
    }

    /** What holds for the whole phone at [at], for an app that goes [way]. */
    fun phone(now: PhoneNow, way: AppWay, at: Long): List<PhoneFact> = buildList {
        if (!now.network) add(PhoneFact.NoNetwork)
        if (now.ownHeld) add(PhoneFact.OwnHeld)
        if (now.network) {
            if (now.portal == true) add(PhoneFact.SignIn) else if (now.validated == false) add(PhoneFact.NoInternet)
            // The tool and a WireGuard configuration look names up themselves.
            if (now.namesOut != null && now.namesOut >= NAMES_AFTER_S && (way == AppWay.Direct || now.provider)) add(PhoneFact.Names(at - now.namesOut * 1_000, all = now.provider))
        }
        if (way is AppWay.Tunnel) {
            when (now.tunnel) {
                Kind.NOT_ANSWERING, Kind.NAME_UNANSWERED, Kind.MISSING, Kind.LOCKED, Kind.UNAVAILABLE, Kind.LOST -> add(PhoneFact.Tunnel(way, now.tunnel))
                Kind.OFF, Kind.CONNECTED, Kind.IDLE, null -> Unit
            }
        }
    }

    /** What the app's bytes up and down came to in the last ten minutes, in every state. */
    private fun total(app: Snapshot.App): Pair<Long, Long> =
        (AppState.NONE..AppState.NOT_YET).let { states -> states.sumOf { app.up(Snapshot.TEN_MINUTES, it) } to states.sumOf { app.down(Snapshot.TEN_MINUTES, it) } }

    private val Snapshot.Destination.up: Long get() = bytes[2 * Snapshot.TEN_MINUTES]
    private val Snapshot.Destination.down: Long get() = bytes[2 * Snapshot.TEN_MINUTES + 1]
    private val Snapshot.Destination.passed: Boolean get() = up > 0 || down > 0

    /** The places of the app that was asked about, added up. */
    private class Places(asked: Asked) {
        /** Those that data came back from, and those that none did. */
        var back = 0
            private set
        var silent = 0
            private set

        /** Whether datagrams went somewhere that nothing came back from. */
        var datagrams = false
            private set

        /** What Datapavan refused: the limit's, and tracker blocking's. */
        var limited = false
            private set
        var blocked = false
            private set

        /** Whether some places are not known: the destination is not kept, or there were more than are held. */
        var partly = false
            private set

        /** Whether any data came back at all; whether nothing was seen but what stands apart; and whether anything of it went through a WireGuard tunnel. */
        var anyBack = false
            private set
        val nothing: Boolean get() = back == 0 && silent == 0 && !partly
        val tunnelled: Boolean

        init {
            val app = asked.snapshot.apps.find { it.uid == asked.uid }
            val reached = app?.destinations.orEmpty().filter { it.passed }
            val tried = asked.held.tried.filter { it.uid == asked.uid }
            tunnelled = asked.way is AppWay.Tunnel || reached.any { it.via == LogRecord.VIA_TUNNEL }
            val answered = HashSet<String>()
            val sent = HashSet<String>()
            val datagramsTo = HashSet<String>()
            // The name that a DNS answer gave an address whose connection then named itself otherwise: a try that never opened has that one alone.
            val also = HashMap<String, String>()
            for (to in reached) {
                val place = TriedPlaces.placeOf(to.name, to.namedBy, to.dnsName, to.address)
                if (place == null) partly = true else {
                    (if (to.down > 0) answered else if (to.protocol == TCP) sent else datagramsTo) += place
                    if (to.dnsName.isNotEmpty()) also[TriedPlaces.placeOf(to.dnsName, 0, "", to.address).orEmpty()] = place
                }
            }
            val known = answered + sent + datagramsTo
            val failedAt = HashMap<String, Long>()
            val refusedAt = HashMap<String, Long>()
            for (one in tried) {
                val place = one.place?.let { if (it in known) it else also[it] ?: it }
                when (one.how) {
                    How.LIMITED -> limited = true
                    How.BLOCKED -> blocked = true
                    How.DATAGRAM -> if (place == null) datagrams = true else datagramsTo += place
                    How.UNANSWERED -> if (place == null) partly = true else failedAt.merge(place, one.minute, ::maxOf)
                }
                if (place != null && (one.how == How.LIMITED || one.how == How.BLOCKED)) refusedAt.merge(place, one.minute, ::maxOf)
            }
            for (place in sent + failedAt.keys - answered) {
                val refused = refusedAt[place]
                val failed = failedAt[place]
                when {
                    // One that failed after Datapavan refused it last was let through since, and nobody answered.
                    refused != null && (failed == null || failed <= refused) -> Unit
                    failed == null && asked.blocks(place) -> blocked = true
                    else -> silent++
                }
            }
            if ((datagramsTo - answered - sent - failedAt.keys).isNotEmpty()) datagrams = true
            back = answered.size
            val (up, down) = app?.let(::total) ?: (0L to 0L)
            if (up != reached.sumOf { it.up } || down != reached.sumOf { it.down } || asked.uid in asked.held.more) partly = true
            anyBack = down > 0
        }
    }

    /**
     * Whether data came back for other apps in the same time and by the same way, which parts the phone from the app; null where none of them tried. Not the tool's own
     * connections, which are other apps' traffic, nor Android's own parts.
     */
    private fun others(asked: Asked): Said? {
        fun other(uid: Int?) = uid != null && ProxyChoice.appOf(uid).let { it != ProxyChoice.appOf(asked.uid) && ProxyChoice.application(it) }
        var tried = asked.held.tried.any { other(it.uid) && it.how == How.UNANSWERED && asked.way.takes(it.via, it.tunnel) }
        for (app in asked.snapshot.apps) {
            if (!other(app.uid) || app.isTool) continue
            for (to in app.destinations.filter { it.passed && asked.way.takes(it.via, it.tunnel) }) {
                if (to.down > 0) return Said.OthersBack
                if (to.protocol == TCP) tried = true
            }
            // What went with its destination not kept has the app's own marks alone, and with both nobody can say which way it was.
            if (app.throughTool == (app.throughTunnel != 0L)) continue
            if (!asked.way.takes(if (app.throughTool) LogRecord.VIA_TOOL else LogRecord.VIA_TUNNEL, app.throughTunnel)) continue
            val (up, down) = total(app)
            if (down > app.destinations.sumOf { it.down }) return Said.OthersBack
            if (up > app.destinations.sumOf { it.up }) tried = true
        }
        return if (tried) Said.OthersNone else null
    }
}
