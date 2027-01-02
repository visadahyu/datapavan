package org.visadahyu.datapavan.network.setup

import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.setup.SummaryChoice

/**
 * The setup checklist (W9, part 2; ADR 0034's health check): one screen after the start, reachable from Settings and
 * the network screen, each item with its state read from the phone and its action. An item comes back to "needs
 * attention" when what it reads changes (a restart without always-on, a battery restriction). Pure: [items] decides from
 * [Facts], which the screen reads ([PhoneFacts]).
 */
object Checklist {
    /** What an item says of itself. */
    enum class State {
        /** Set as recommended. */
        OK,

        /** Something to look at: counted on the network screen's way in. */
        ATTENTION,

        /** Said, with nothing to fix, or not known until the network part runs. */
        INFO,
    }

    enum class Kind { OWNERS, RETENTION, NOTIFICATIONS, SUMMARY, LOCAL_NETWORK, PRIVATE_DNS, ALWAYS_ON, BATTERY, TILES }

    /** Private DNS as far as it can be known: before the tunnel only strict ([dns]), under it `PrivateDns.of`'s answer. */
    enum class Dns {
        /** The tunnel is off and no strict provider is set: off or automatic, which the tunnel tells apart. */
        NOT_STRICT_YET,

        /** Strict, to a provider: every app's lookups go there past Advanced's resolver. */
        STRICT,

        /** Read under the tunnel: automatic with a network server that encrypts (port 853 refused under the tunnel). */
        AUTOMATIC,

        /** Read under the tunnel: off, or automatic with nothing to encrypt to; Advanced names every lookup. */
        PLAIN,
    }

    /** Whether Android shows a notification: the leave or the switch for all of Advanced's, or this one's own channel, can be off. */
    enum class Reach { SHOWS, NOT_ALLOWED, CHANNEL_OFF }

    /** The phone's battery manager's hold on Advanced, each read without a permission. */
    data class Battery(
        /** `isIgnoringBatteryOptimizations`: the app is in Android's "not optimised" list. */
        val ignoringOptimisations: Boolean,
        /** `ActivityManager.isBackgroundRestricted()`: the user restricted its background use. */
        val backgroundRestricted: Boolean,
        /** `UsageStatsManager.getAppStandbyBucket()`; the restricted bucket (45) stops the log's expiry job. */
        val bucket: Int?,
        /**
         * "Pause app activity if unused" (Android 12 and later) as `PackageManager.isAutoRevokeWhitelisted()` reads it:
         * true once the user turned it off for Advanced; null before Android 12: Android 10 has none, and Android 11's
         * only takes back runtime permissions, of which Advanced holds none there. Android exempts no VPN app from it
         * (PermissionController's HibernationPolicy, read for W9; VPN.md).
         */
        val pauseIfUnusedOff: Boolean?,
    ) {
        val restrictedBucket: Boolean get() = bucket != null && bucket >= RESTRICTED_BUCKET
    }

    data class Facts(
        val sdk: Int,
        val running: Boolean,
        /** ADR 0047's profile as it holds now (unasked reads as on in Advanced). */
        val profile: Boolean,
        val retentionAsked: Boolean,
        val summary: SummaryChoice,
        /** Android 13 and later: whether Advanced may post notifications; true before 13. */
        val notificationsAllowed: Boolean,
        /** Android 17: whether Advanced holds the local-network grant; null before 17, which has no such grant. */
        val localNetwork: Boolean?,
        val dns: Dns,
        /** What the running tunnel last read of always-on and lockdown; null while never read. */
        val alwaysOn: Boolean?,
        val lockdown: Boolean?,
        /** Another VPN, not Advanced's, is up now. */
        val otherVpn: Boolean,
        /** A circumvention tool answers in proxy mode. */
        val toolInProxyMode: Boolean,
        /** The phone restarted since the tunnel last ran without always-on: it stays off until the user starts it. */
        val offSinceRestart: Boolean,
        val battery: Battery,
        /** Both tiles are in Quick Settings, as their services were told. */
        val tilesAdded: Boolean,
        /**
         * How many apps the user left out of the VPN (ADR 0041, decision 2): under "Block connections without VPN" they
         * cannot reach the internet at all, since Android exempts from the block only the VPN's own app and an allowlist
         * its settings do not offer (AOSP's `Vpn.setVpnForcedLocked`, read for W9 part 2's review K2).
         */
        val leftOut: Int = 0,
        /**
         * Whether this phone's Android 10 loses a descriptor at each question whose a connection is, or may (ADR 0066): null
         * where it does not, false while there is nothing to do yet, true once the user is told of it.
         */
        val losesDescriptors: Boolean? = null,
        /** Whether the user said yes to the summary's line on the microphone and the cameras (ADR 0060, decision 3). */
        val sensors: Boolean = false,
        /** Whether the user turned on the notice of their uses, and whether Android shows it. */
        val events: Boolean = false,
        val eventsReach: Reach = Reach.SHOWS,
        /** Whether that notice also counts the days marked in what apps sent, whether anything marks days, and whether too many came. */
        val marks: Boolean = false,
        val marksHistory: Boolean = false,
        val marksStopped: Boolean = false,
        /** Whether the last yes to it was not taken, this phone not keeping what it needs. */
        val marksRefused: Boolean = false,
    )

    data class Item(val kind: Kind, val state: State)

    /** The items in their order, each with its state; the retention only while it was never chosen without the profile. */
    fun items(facts: Facts): List<Item> = buildList {
        facts.losesDescriptors?.let { add(Item(Kind.OWNERS, if (it) State.ATTENTION else State.INFO)) }
        if (!facts.profile && !facts.retentionAsked) add(Item(Kind.RETENTION, State.ATTENTION))
        add(Item(Kind.NOTIFICATIONS, if (facts.notificationsAllowed) State.OK else State.ATTENTION))
        // The summary's own switch, and under it that of its line on the sensors; under the profile each is off and greyed. None is recommended.
        add(Item(Kind.SUMMARY, State.INFO))
        facts.localNetwork?.let { add(Item(Kind.LOCAL_NETWORK, if (it) State.OK else State.ATTENTION)) }
        add(Item(Kind.PRIVATE_DNS, privateDns(facts)))
        add(Item(Kind.ALWAYS_ON, alwaysOn(facts)))
        add(Item(Kind.BATTERY, battery(facts.battery)))
        add(Item(Kind.TILES, if (facts.tilesAdded) State.OK else State.INFO))
    }

    /**
     * Private DNS as the checklist can know it (the audit's minor 10): once the tunnel runs, as `PrivateDns.of` reads the
     * setting and the VPN's own network ([underTunnel], as NetworkVpnService publishes it); before, only strict, by the same
     * reading of the setting and the active network ([strictBefore]).
     */
    fun dns(running: Boolean, underTunnel: org.visadahyu.datapavan.network.PrivateDns?, strictBefore: Boolean): Dns = when {
        running && underTunnel is org.visadahyu.datapavan.network.PrivateDns.Strict -> Dns.STRICT
        running && underTunnel == org.visadahyu.datapavan.network.PrivateDns.Network -> Dns.AUTOMATIC
        running && underTunnel == org.visadahyu.datapavan.network.PrivateDns.Plain -> Dns.PLAIN
        strictBefore -> Dns.STRICT
        else -> Dns.NOT_STRICT_YET
    }

    /** How many items need attention: the count on the network screen's way in. */
    fun attention(facts: Facts): Int = items(facts).count { it.state == State.ATTENTION }

    /**
     * Strict Private DNS is not asked to be turned off (that would show the lookups to the network); it needs attention
     * only where it stops what the user set up, the chain through a tool, which needs off or automatic (ADR 0038).
     */
    fun privateDns(facts: Facts): State = when (facts.dns) {
        Dns.STRICT -> if (facts.toolInProxyMode) State.ATTENTION else State.INFO
        Dns.NOT_STRICT_YET -> State.INFO
        Dns.AUTOMATIC, Dns.PLAIN -> State.OK
    }

    /**
     * Always-on with "Block connections without VPN" is recommended where Advanced is the phone's one VPN: no VPN tool,
     * or a tool in proxy mode (VPN.md, "Connectivity"). While another VPN is up it is not, since always-on for Advanced
     * would keep that tool from starting its own VPN mode. With apps left out of the VPN, the block cuts them off the
     * internet, so always-on without it is as sound a choice, and needs no look either; the item says what the block does
     * to them (review K2). Known only from the running tunnel (Android answers `isAlwaysOn` to the VPN's own app while it
     * runs); a restart that left it off is attention whatever was read.
     */
    fun alwaysOn(facts: Facts): State = when {
        facts.offSinceRestart -> State.ATTENTION
        facts.otherVpn && !facts.running -> State.INFO
        facts.alwaysOn == null -> State.INFO
        facts.alwaysOn && facts.lockdown == true -> State.OK
        facts.alwaysOn && facts.leftOut > 0 -> State.OK
        else -> State.ATTENTION
    }

    /**
     * The battery item needs attention where Android stops or may stop the network part: background use restricted, the
     * restricted bucket, or "Pause app activity if unused" left on, which after months without opening Advanced revokes
     * its permissions and, from Android 12, stops it. Android's "not optimised" list is said, not asked for: the network
     * part keeps network access in Doze without it (ADR 0034).
     */
    fun battery(battery: Battery): State =
        if (battery.backgroundRestricted || battery.restrictedBucket || battery.pauseIfUnusedOff == false) State.ATTENTION else State.OK

    /**
     * What the Private DNS item says for each mode (the brief's check: the screen's text per mode), as the network part's
     * strings: strict names the provider's route past Advanced, that Advanced does not ask to turn it off, and that the
     * chain needs off or automatic; before the tunnel only strict is known; off and automatic leave the names to
     * Advanced, automatic's encryption refused under the tunnel (ADR 0042, decision 9).
     */
    fun dnsWords(dns: Dns): List<Int> = when (dns) {
        Dns.STRICT -> listOf(R.string.setup_dns_strict_quoted, R.string.setup_dns_strict_stays, R.string.setup_dns_chain_quoted)
        Dns.NOT_STRICT_YET -> listOf(R.string.setup_dns_unknown_quoted)
        Dns.AUTOMATIC, Dns.PLAIN -> listOf(R.string.setup_dns_plain_quoted)
    }

    /** What the always-on item says of the state now, in the order [alwaysOn] decides it. */
    fun alwaysOnWords(facts: Facts): Int = when {
        facts.offSinceRestart -> R.string.setup_always_on_restarted
        facts.otherVpn && !facts.running -> R.string.setup_always_on_other_vpn
        facts.alwaysOn == null -> R.string.setup_always_on_unknown
        facts.alwaysOn && facts.lockdown == true -> R.string.setup_always_on_set
        facts.alwaysOn -> R.string.setup_always_on_no_block
        else -> R.string.setup_always_on_off
    }

    /**
     * What stands under the switch of the marks in the notice: that this phone could not take the yes; that there are none without a history of
     * the days; or that too many came, and the notice counts none for now, while the app shows them all the same. Null where there is nothing
     * to say.
     */
    fun marksWords(facts: Facts): Int? = when {
        facts.profile -> null
        facts.marksRefused && !facts.marks -> R.string.setup_marks_refused
        !facts.marksHistory -> R.string.setup_marks_needs
        facts.marks && facts.marksStopped -> R.string.setup_marks_stopped
        else -> null
    }

    /** What stands under the notice's switches while the notice cannot show, with the way to Android's page for it; null where it can. */
    fun eventsWords(facts: Facts): Int? = when {
        facts.profile -> R.string.setup_events_profile
        !facts.events && !facts.marks || facts.eventsReach == Reach.SHOWS -> null
        facts.eventsReach == Reach.NOT_ALLOWED -> R.string.setup_events_needs_notifications
        else -> R.string.setup_events_channel_off
    }

    /** `UsageStatsManager.STANDBY_BUCKET_RESTRICTED`. */
    const val RESTRICTED_BUCKET = 45
}
