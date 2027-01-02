package org.visadahyu.datapavan.network.ui

import org.visadahyu.datapavan.network.activity.ProxyFacts
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.TriedPlaces
import org.visadahyu.datapavan.network.activity.TriedPlaces.Companion.MINUTE_MS
import org.visadahyu.datapavan.network.activity.TriedPlaces.How
import org.visadahyu.datapavan.network.internet.InternetChoice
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

    /** The same where the user set a Private DNS provider in Android, which may be all that does not answer: Android confirms no network then. */
    data object Provider : PhoneFact

    /** Names have had no answer [since]: for the apps that go directly, or for all of them. */
    data class Names(val since: Long, val all: Boolean) : PhoneFact

    /** The WireGuard configuration that the app goes through does not answer, or cannot be used. */
    data class Tunnel(val way: AppWay.Tunnel, val kind: Kind) : PhoneFact
}

/** What is known of the phone at the look: of its network, of its names, of Datapavan's own packets, and of the configuration the app goes through. */
internal data class PhoneNow(
    /** Whether the tunnel has a network beneath it; whether Android says that this one wants a sign-in; and for how many seconds Android has not confirmed it, null where it has. */
    val network: Boolean = true,
    val signIn: Boolean = false,
    val unconfirmed: Long? = null,
    /** For how many seconds the user's own way for names has had no answer, where they allow no other; else null: nothing tells it. */
    val namesOut: Long? = null,
    /** Whether the user set a Private DNS provider in Android: every app's names go there, and Android asks Datapavan for its address. */
    val provider: Boolean = false,
    val ownHeld: Boolean = false,
    /** The state of the configuration that the app goes through; null for an app that goes another way, or where it cannot be told. */
    val tunnel: Kind? = null,
)

/** What Datapavan itself refused the app (ADR 0073, decision 3), with the setting whose undo stands beneath it; null where that stands with the other settings, further down. */
internal enum class Refused(val undo: Cause?) {
    /** Its internet, by the user's limit. */
    INTERNET(Cause.INTERNET),

    /** A connection to a tracker in these minutes. */
    TRACKERS(Cause.TRACKERS),

    /** An address for a tracker's name, at some time: the engine counts such lookups, and not when they were. */
    TRACKER_NAMES(null),
}

/** One sentence of the account, or two that belong together, in the order in which they stand (ADR 0073, decisions 4 to 6 and 9). */
internal sealed interface Said {
    /** Android is no longer asked whose a connection is: nothing can be said of one app. */
    data object Unasked : Said

    /** Of the [places] tried, no data came back [from] some: behind [AppAccount.SILENT_SAID]. [local]: one of them is on the user's own network, and so they are not all on the internet. */
    data class From(val places: Int, val from: Int, val local: Boolean = false) : Said
    data class NoneOf(val places: Int, val local: Boolean = false) : Said
    data class EachOf(val places: Int, val local: Boolean = false) : Said

    /** Whether any data came back, with no number. */
    data object Back : Said
    data object NoneBack : Said

    /** No data arrived [since]; [beside] what Datapavan refused, which stands above. */
    data class Nothing(val since: Long, val beside: Boolean) : Said

    /** Datagrams that nothing came back for, which are not counted: [alone], where there is nothing else to say. */
    data class Datagrams(val alone: Boolean) : Said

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

    /** What it cannot tell; [beside] what Datapavan refused, and with the settings that stand [below], where any do. */
    data class CannotTell(val beside: Boolean, val below: Boolean) : Said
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
    /** Whether the VPN turned off would show the network what the user hid from it ([offUncovers]). */
    val uncovers: Boolean = true,
    /** Whether Android holds Datapavan's own packets back: no network and no tool changes anything until the phone starts again. */
    val ownHeld: Boolean = false,
)

/**
 * Whether turning the VPN off uncovers an app's way or undoes a choice of the user's, so that the page does not advise it (ADR 0073, decision 7): where any app goes through the
 * tool ([chained]) or a WireGuard configuration ([tunnelled], null where that cannot be read now), any is [limited], or "Only Oblivious DoH" is on ([onlyOdoh]). Not where names go
 * their usual encrypted way, which the network then sees all the same: the advice says so itself.
 */
internal fun offUncovers(chained: Boolean, tunnelled: Boolean?, limited: Boolean, onlyOdoh: Boolean): Boolean = chained || tunnelled != false || limited || onlyOdoh

/**
 * What helps an app that goes [way], with [found] the settings of the user's that stand and may be the cause, and the [choice] of its internet.
 *
 * Without a network nothing does. Another network and the tool tell something only where neither Android holds Datapavan back nor a limit keeps the app off some network or all.
 * The last two tell whether it is Datapavan, and only where no setting is left to change first. The VPN is turned off only where that undoes no choice of the user's. Leaving one
 * app out tells the same of an app that goes directly. Neither tells anything where Android blocks connections without a VPN, and so neither is advised where Android did not say.
 */
internal fun helps(found: List<Cause>, way: AppWay, choice: InternetChoice, facts: HelpFacts): List<Help> = buildList {
    if (!facts.network) return@buildList
    val kept = Cause.INTERNET in found && choice.plain().let { it.use == InternetChoice.Use.NEVER || it.offWifi || it.offMobile }
    if (!facts.ownHeld && !kept) {
        add(Help.NETWORK)
        if (way == AppWay.Direct && facts.tool && !facts.isTool) add(Help.TOOL)
    }
    if (found.isNotEmpty() || facts.lockdown != false) return@buildList
    if (!facts.uncovers) add(Help.VPN_OFF) else if (way == AppWay.Direct && !facts.isTool && !choice.cuts) add(Help.LEAVE_OUT)
}

/** Whether tracker blocking stands for the app of the [packages]: it is on and not paused, and the app is not allowed for now. */
private fun BlockingView.stands(packages: List<String>): Boolean = on && pausedUntil == null && packages.none { it in appsAllowed }

/** The rows that the engine counted for the app [uid], but for those that the user allowed it. An SDK Runtime's number is its app's, as the engine counts it. */
private fun BlockingView.counted(uid: Int, packages: List<String>) = tallies.filter { it.uid == ProxyChoice.appOf(uid) && packages.none { app -> app to it.host in entriesAllowed } }

/**
 * Whether blocking refuses the app [uid] of the [packages] a name now, as far as the engine counted connections that it refused: by the row that the name reaches. The log's
 * record of such a connection comes a minute later (ADR 0073).
 */
internal fun refusesNow(view: BlockingView, uid: Int, packages: List<String>): (String) -> Boolean {
    val table = view.facts?.table
    if (table == null || !view.stands(packages)) return { false }
    val hosts = view.counted(uid, packages).filter { it.connections > 0 }.map { it.host }.toSet()
    return { name -> table.find(name)?.host in hosts }
}

/** Whether blocking gave the app no address for some tracker, and stands for it still: most of what it refuses, and it leaves no record, but a count with no time. */
internal fun namesRefused(view: BlockingView, uid: Int, packages: List<String>): Boolean = view.stands(packages) && view.counted(uid, packages).any { it.lookups > 0 }

/** What the page says at one look: of the phone, what Datapavan refused, and of the app. */
internal data class Account(
    val phone: List<PhoneFact>,
    val refused: List<Refused>,
    val said: List<Said>,
    val facts: HelpFacts = HelpFacts(),
    /** Whether the user gave the app no internet at all, and something of it was refused for that: the cause is known. */
    val noInternet: Boolean = false,
) {
    /**
     * The account's last sentence, which is always there (ADR 0073, decision 6): what it cannot tell, with the user's settings where any stand [below]. Not where Android holds
     * Datapavan's own packets back, or the app has no internet by the user's choice: there the cause is known.
     */
    fun cannotTell(below: Boolean): Said? = if (PhoneFact.OwnHeld in phone || noInternet) null else Said.CannotTell(beside = refused.isNotEmpty(), below)
}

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

    /**
     * How long something does not answer before the page says so: names, as the notification does ([org.visadahyu.datapavan.network.dns.OnlyOdoh.NOTICE_AFTER_S]), and Android's
     * own question, which takes some seconds on every new network.
     */
    private const val AFTER_S = 10L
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
        /** Whether it has no internet at all by the user's choice, and something of it was refused since that was counted. */
        val limits: Boolean = false,
        /** Whether tracker blocking refuses this app a name ([refusesNow]), and whether it gave it no address for some ([namesRefused]). */
        val blocks: (String) -> Boolean = { false },
        val namesRefused: Boolean = false,
        /** The circumvention tools, whose connections are other apps' traffic, and so are those of Android's PAC proxy. */
        val carriers: Set<Int> = emptySet(),
        val phone: PhoneNow = PhoneNow(),
    )

    fun of(asked: Asked, facts: HelpFacts = HelpFacts(), silentSaid: Boolean = SILENT_SAID): Account {
        val at = asked.snapshot.taken
        val phone = phone(asked.phone, asked.way, at)
        val places = Places(asked)
        val refused = buildList {
            if (asked.limits || places.limited) add(Refused.INTERNET)
            if (places.blocked) add(Refused.TRACKERS) else if (asked.namesRefused) add(Refused.TRACKER_NAMES)
        }
        if (!asked.asks) return Account(phone, refused, listOf(Said.Unasked), facts, asked.limits)
        // No try brings it anything while it has no internet, and there is nothing to look for.
        if (asked.limits && places.nothing && !places.datagrams) return Account(phone, refused, emptyList(), facts, noInternet = true)
        val start = TriedPlaces.firstMinute(at) * MINUTE_MS
        val since = maxOf(start, asked.held.since, asked.held.back[ProxyChoice.appOf(asked.uid)] ?: 0)
        val first = when {
            places.nothing && places.datagrams -> Said.Datagrams(alone = true)
            places.nothing -> Said.Nothing(since, beside = refused.isNotEmpty())
            places.partly -> if (places.anyBack) Said.Back else Said.NoneBack
            places.back == 0 -> Said.NoneOf(places.silent, places.local)
            !silentSaid -> Said.Back
            places.silent == 0 -> Said.EachOf(places.back, places.local)
            else -> Said.From(places.back + places.silent, places.silent, places.local)
        }
        val said = buildList {
            add(first)
            if (first is Said.NoneOf && places.datagrams) add(Said.Datagrams(alone = false))
            when {
                at - since < MINUTE_MS -> add(Said.Short)
                // It has its time.
                first is Said.Nothing -> Unit
                since == start -> add(Said.TenMinutes(at))
                else -> add(Said.Between(since, at))
            }
            // Where data came back, what has not shown yet changes nothing in what is said; through WireGuard it may never show.
            if (places.tunnelled) add(Said.LateTunnel) else if (first != Said.Back && first !is Said.EachOf) add(Said.Late)
            if (asked.together) add(Said.Together)
            others(asked)?.let(::add)
        }
        return Account(phone, refused, said, facts, asked.limits)
    }

    /** What holds for the whole phone at [at], for an app that goes [way]. */
    fun phone(now: PhoneNow, way: AppWay, at: Long): List<PhoneFact> = buildList {
        if (!now.network) add(PhoneFact.NoNetwork)
        if (now.ownHeld) add(PhoneFact.OwnHeld)
        if (now.network) {
            if (now.signIn) {
                add(PhoneFact.SignIn)
            } else if (now.unconfirmed != null && now.unconfirmed >= AFTER_S) {
                add(if (now.provider) PhoneFact.Provider else PhoneFact.NoInternet)
            }
            // The tool and a WireGuard configuration look names up themselves.
            if (now.namesOut != null && now.namesOut >= AFTER_S && (way == AppWay.Direct || now.provider)) add(PhoneFact.Names(at - now.namesOut * 1_000, all = now.provider))
        }
        if (way is AppWay.Tunnel) {
            when (now.tunnel) {
                // No server answers a phone without a network, nor one whose packets Android holds back: that is said already.
                Kind.NOT_ANSWERING, Kind.NAME_UNANSWERED -> if (now.network && !now.ownHeld) add(PhoneFact.Tunnel(way, now.tunnel))
                Kind.MISSING, Kind.LOCKED, Kind.UNAVAILABLE, Kind.LOST -> add(PhoneFact.Tunnel(way, now.tunnel))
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
    private val Snapshot.Destination.place: String? get() = TriedPlaces.placeOf(name, namedBy, dnsName, address)

    /** Whether [uid] is the app's own number, or that of the SDK Runtime that runs code of its. */
    private fun Asked.owns(uid: Int?): Boolean = uid != null && ProxyChoice.appOf(uid) == ProxyChoice.appOf(this.uid)

    /** The places of the app that was asked about, added up. */
    private class Places(asked: Asked) {
        /** Those that data came back from, and those that none did; and whether one of them is on the user's own network. */
        var back = 0
            private set
        var silent = 0
            private set
        var local = false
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
            val apps = asked.snapshot.apps.filter { asked.owns(it.uid) }
            val all = apps.flatMap { it.destinations }
            val reached = all.filter { it.passed }
            val tried = asked.held.tried.filter { asked.owns(it.uid) }
            tunnelled = asked.way is AppWay.Tunnel || reached.any { it.via == LogRecord.VIA_TUNNEL }
            val answered = HashSet<String>()
            val sent = HashSet<String>()
            val datagramsTo = HashSet<String>()
            // The name that a DNS answer gave an address whose connection then named itself otherwise: a try that never opened has that one alone.
            val also = HashMap<String, String>()
            for (to in reached) {
                val place = to.place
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
            // A connection that answered before and now only sent is most likely one that the app closed, which sends some bytes and waits for none.
            val before = all.filter { it.bytes[2 * Snapshot.HOUR + 1] > 0 }.mapNotNullTo(HashSet()) { it.place }
            val counted = HashSet(answered)
            for (place in sent + failedAt.keys - answered) {
                val refused = refusedAt[place]
                val failed = failedAt[place]
                when {
                    // One that failed after Datapavan refused it last was let through since, and nobody answered.
                    refused != null && (failed == null || failed <= refused) -> Unit
                    failed == null && asked.blocks(place) -> blocked = true
                    failed == null && place in before -> Unit
                    else -> counted += place
                }
            }
            back = answered.size
            silent = counted.size - back
            local = reached.any { it.place in counted && ProxyFacts.isLocal(it.address) } || tried.any { it.local && it.place in counted }
            if ((datagramsTo - sent - failedAt.keys).isNotEmpty()) datagrams = true
            if (apps.sumOf { total(it).first } != reached.sumOf { it.up } || apps.sumOf { total(it).second } != reached.sumOf { it.down }) partly = true
            if (asked.held.more.any { asked.owns(it) }) partly = true
            // Tries were lost as the phone's clock was set: a number would be too small.
            if (asked.held.lost && counted.isNotEmpty()) partly = true
            anyBack = apps.any { total(it).second > 0 }
        }
    }

    /**
     * Whether data came back for other apps in the same time and by the same way, which parts the phone from the app; null where none of them tried. Not the connections of a
     * circumvention tool or of Android's PAC proxy, which are other apps' traffic, nor Android's own parts; and for an app that goes directly, nothing of the user's own network,
     * where a television answers though the internet is gone.
     */
    private fun others(asked: Asked): Said? {
        fun other(uid: Int?) = uid != null && !asked.owns(uid) && ProxyChoice.application(ProxyChoice.appOf(uid)) && uid !in asked.carriers
        fun near(local: Boolean) = local && asked.way == AppWay.Direct
        var tried = asked.held.tried.any { other(it.uid) && it.how == How.UNANSWERED && asked.way.takes(it.via, it.tunnel) && !near(it.local) }
        for (app in asked.snapshot.apps) {
            if (!other(app.uid) || app.isTool) continue
            for (to in app.destinations.filter { it.passed && asked.way.takes(it.via, it.tunnel) && !near(ProxyFacts.isLocal(it.address)) }) {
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
