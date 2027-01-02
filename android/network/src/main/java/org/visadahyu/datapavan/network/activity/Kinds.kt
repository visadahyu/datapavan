package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.activity.TrackerMarks.Match
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * The kinds of destination that what an app sent is split by (ADR 0061, decision 2): the one rule that "Now", an app's history
 * and its days before share, as pure functions.
 *
 * **Which name gives a kind.** On a row a reader sees every name of a destination, with where each came from; in a sum nobody
 * does. So here only a name that the connection itself sent, or asked its proxy for, says surely where it went, and a DNS
 * answer's name beside it says nothing. An address keeps the last name that any app's lookup gave it (core/net/src/names.rs):
 * where a DNS answer's name is all there is, its kind is told as such ([Told.byDns]) and is not among the [Told.sure] ones, by
 * which a day is marked, or another app's lookup could make this one a sender to trackers ([DayCounter] says what becomes of it). An organisation's name is no name
 * seen. The address itself counts only where the connection sent no name.
 *
 * **Which kinds a match has.** Several trackers can share one alternative of the list's signatures, as seven of Facebook's share
 * `\.facebook\.com`, and Datapavan cannot tell which of them was reached: only the kinds that every one of them states are told
 * of that alternative. The kinds of all the alternatives that matched count together, and [Kind.LEFT_OPEN] where none is left.
 *
 * **An everyday address** ([TrackerMarks.TOO_BROAD]: a sign-in, a map) has none of the kinds that the list states of the tracker it counts it as: its kind is left open.
 */
internal object Kinds {
    /**
     * The ten kinds. The first six by the list's own word ([listed]); [LEFT_OPEN], a tracker, or several that share a name, for
     * which the list leaves the kind open; [SAME_COMPANY], a tracker of the app's own company group (ADR 0020), which is never
     * said of a destination off the list; [OTHER], one off the list; and [NO_NAME], one with no name seen.
     */
    enum class Kind(val listed: String? = null) {
        ANALYTICS("Analytics"),
        ADVERTISEMENT("Advertisement"),
        PROFILING("Profiling"),
        IDENTIFICATION("Identification"),
        LOCATION("Location"),
        CRASH_REPORTING("Crash reporting"),
        LEFT_OPEN,
        SAME_COMPANY,
        OTHER,
        NO_NAME;

        /** Whether it is said of a tracker, the app's own company's included. */
        val tracker: Boolean get() = this < OTHER
    }

    /** Every kind that a tracker can have: of what may have gone to any. */
    val ANY_TRACKER: Set<Kind> = Kind.entries.filterTo(HashSet()) { it.tracker }

    /**
     * The list, as a caller holds it: the trackers that match a host (`host<TAB>port`, as the engine's library takes them), any
     * number of hosts at a time; a tracker by its id; and the kinds the list states of it.
     */
    class Trackers(
        val matching: (List<String>) -> Map<String, List<Match>>,
        val byId: (Int) -> Match?,
        val kindsOf: (Int) -> Set<Kind>,
        /** A tracker's company group, null where the owners' table does not know it. */
        val groupOf: (Match) -> String?,
        /** Which tables these are, with the rule that reads them ([RULE]), as a SHA-256 in hex: sums made by others are made anew. */
        val lists: String,
        /** The same of each kind that is compared ([Kinds.byPlace]), for numbers that cannot be made anew ([Baseline]). */
        val byPlace: List<Long> = List(SendMarks.NUMBERS - 1) { 0 },
    )

    /**
     * What is asked of the list for one destination: the hosts that say surely where it went, the one that a DNS answer alone
     * gave ([byDns]), and whether any name was seen.
     */
    data class Asked(val sure: List<String>, val byDns: String?, val named: Boolean) {
        val hosts: List<String> get() = sure + listOfNotNull(byDns)
    }

    /**
     * The kinds of one destination: as they are told, as they count where days are compared, and whether a DNS answer's name was
     * the only one seen.
     */
    data class Told(val kinds: Set<Kind>, val sure: Set<Kind>, val byDns: Boolean)

    /** [Trackers.lists] of [tables], each whole. */
    fun lists(tables: List<ByteArray>): String = digest(RULE, tables)

    private fun digest(rule: Byte, tables: List<ByteArray>): String = java.security.MessageDigest.getInstance("SHA-256").run {
        update(rule)
        for (table in tables) {
            update(java.nio.ByteBuffer.allocate(4).putInt(table.size).array())
            update(table)
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * By what each of the nine kinds that are compared is told, in the order of [SendMarks]' places: a number that is another once anything
     * of it is. For a kind of tracker that is each tracker that states it, with its network signature and its website, and each that shares
     * an alternative with one of them, since such a one can take the kind away; for [Kind.LEFT_OPEN], the app's own company and what is not on
     * the list, every one: a host that one tracker with a kind and one with none both match, by two signatures, is left open once the first
     * is not on the list any more. The [companies]' tables are part of all, since they can turn a tracker of any kind into one of the app's
     * own company. An everyday address ([TrackerMarks.TOO_BROAD]) is left open, so its signature is of that place alone, and a tracker's only by its others.
     */
    fun byPlace(table: String, companies: List<ByteArray>): List<Long> {
        val rows = table.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.filter { it.size >= 6 && it[5].isNotEmpty() }.toList()
        val stated = byId(table)
        val sharing = rows.flatMap { row -> row[5].split('|').map { it to row } }.filter { it.first !in TrackerMarks.TOO_BROAD }.groupBy({ it.first }, { it.second }).values
        val broad = TrackerMarks.TOO_BROAD.keys.sorted()
        fun kinds(row: List<String>) = row[0].toIntOrNull()?.let(stated::get).orEmpty()
        fun told(place: Int): Collection<List<String>> = when (place) {
            in SendMarks.FIRST_KIND until SendMarks.LAST_KIND -> Kind.entries[place - 1].let { kind -> sharing.filter { rows -> rows.any { kind in kinds(it) } }.flatten().toSet() }
            else -> rows
        }
        return (SendMarks.FIRST_KIND until SendMarks.NUMBERS).map { place ->
            val lines = told(place).map { row -> listOf(row[0], row[2], row[3], row[5]).joinToString("\t") }.distinct().sorted() + if (place == SendMarks.NO_STATED_KIND) broad else emptyList()
            digest(PLACES, listOf(lines.joinToString("\n").toByteArray()) + companies).take(16).toULong(16).toLong()
        }
    }

    /** The rule of this file and of [Split.went], one more with each change that moves bytes from one kind to another. */
    private const val RULE: Byte = 5

    /** The same of [byPlace], one more with a change that is of every kind: what is of some alone is in their lines, so that the others' baselines go on. */
    private const val PLACES: Byte = 4

    /** The kinds the table (`exodus/trackers.tsv`, six columns) states of each tracker, by its id; one with a word unknown here has the others. */
    fun byId(table: String): Map<Int, Set<Kind>> = table.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('\t') }
        .filter { it.size >= 6 }
        .mapNotNull { columns ->
            val words = columns[2].split(',')
            columns[0].toIntOrNull()?.let { id -> id to Kind.entries.filterTo(HashSet()) { it.listed != null && it.listed in words } }
        }
        .toMap()

    /**
     * What to ask the list of a destination whose name the log codes as [namedBy], at [address] and [port], through [proxy], if
     * any: one whose own names were kept.
     */
    fun asked(namedBy: Int, name: String, address: String, port: Int, proxy: LogRecord.Proxy? = null): Asked {
        fun at(host: String, port: Int) = "$host\t$port"
        val unnamed = Asked(listOf(at(address, port)), null, named = false)
        if (name.isEmpty()) return unnamed
        return when (NowRows.namedBy(namedBy)) {
            NowRows.NamedBy.TLS, NowRows.NamedBy.QUIC -> Asked(listOf(at(name, port)), null, named = true)
            NowRows.NamedBy.DNS -> Asked(listOf(at(address, port)), at(name, port), named = true)
            // The engine names one asked for by its address after a DNS answer for that address, where it holds one.
            NowRows.NamedBy.PROXY -> {
                val to = proxy?.asked.orEmpty()
                val sure = if (to.isEmpty()) emptyList() else listOf(at(to, proxy?.askedPort ?: port))
                if (to == name) Asked(sure, null, named = !isAddress(to)) else Asked(sure, at(name, port), named = true)
            }
            NowRows.NamedBy.ORGANISATION, NowRows.NamedBy.UNKNOWN -> unnamed
        }
    }

    /** The kinds of the destination [asked], by what the list said of its hosts ([matches]), for an app of [appGroup]. */
    fun of(asked: Asked, matches: Map<String, List<Match>>, appGroup: String?, trackers: Trackers): Told {
        val none = setOf(if (asked.named) Kind.OTHER else Kind.NO_NAME)
        val sure = asked.sure.flatMap { matches[it].orEmpty() }
        val all = sure + asked.byDns?.let { matches[it] }.orEmpty()
        return Told(
            kinds = of(all, appGroup, trackers).ifEmpty { none },
            sure = of(sure, appGroup, trackers).ifEmpty { none },
            byDns = asked.byDns != null,
        )
    }

    /**
     * The kinds of a flow whose destination was left out, by the trackers that the engine kept of what the app itself gave ([ids],
     * [Split.Went.Proxied]): which alternative each matched by is not known, so they count as sharing one. Empty for none kept.
     */
    fun ofKept(ids: List<Int>, appGroup: String?, trackers: Trackers): Set<Kind> =
        of(ids.mapNotNull { id -> trackers.byId(id)?.copy(alternative = "") }, appGroup, trackers)

    /**
     * Every kind that a flow can have reached of which only some of [ids] are true, which of them not known ([Split.Went.Proxied.untold]):
     * those of each by itself, and [Kind.LEFT_OPEN], which several of them together can come to. Where there are as many as a record
     * holds, others were left out of it, and it can be any kind of tracker.
     */
    fun possible(ids: List<Int>, appGroup: String?, trackers: Trackers): Set<Kind> = when {
        ids.size >= LogRecord.Proxy.MAX_TRACKERS -> ANY_TRACKER
        ids.size > 1 -> ids.flatMapTo(hashSetOf(Kind.LEFT_OPEN)) { ofKept(listOf(it), appGroup, trackers) }
        else -> ofKept(ids, appGroup, trackers)
    }

    private fun of(matches: List<Match>, appGroup: String?, trackers: Trackers): Set<Kind> {
        if (matches.isEmpty()) return emptySet()
        fun own(match: Match) = appGroup != null && trackers.groupOf(match) == appGroup
        val kinds = java.util.EnumSet.noneOf(Kind::class.java)
        val others = matches.distinct().groupBy { it.alternative }.values.filterNot { it.all(::own) }
        if (matches.any(::own)) kinds += Kind.SAME_COMPANY
        // One of the app's own company that shares the alternative may be the one reached, so its word is asked too.
        if (others.isNotEmpty()) {
            kinds += others.flatMap { sharing -> sharing.map { if (TrackerMarks.certain(it)) trackers.kindsOf(it.id) else emptySet() }.reduce(Set<Kind>::intersect) }.ifEmpty { listOf(Kind.LEFT_OPEN) }
        }
        return kinds
    }

    /** Whether a destination asked of a proxy is an address: digits and points, or with a colon, as no host name is. */
    private fun isAddress(text: String): Boolean = ':' in text || text.all { it.isDigit() || it == '.' }
}
