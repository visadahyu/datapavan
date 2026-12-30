package org.visadahyu.datapavan.network.ask

import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.Split
import org.visadahyu.datapavan.network.activity.TrackerMarks.Mark
import org.visadahyu.datapavan.network.activity.TrackerMarks.Match
import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * The letter to an app's maker (ADR 0068), as pure functions the JVM tests hold: whose maker can be asked, which destinations count as
 * contacted, by which names the letter calls them, and the text filled in. It takes no time, no server's name and nothing of another app, so that none can get into it.
 */
internal object MakerLetter {
    /** The text in the data pack, whose first line is the subject. */
    const val PATH = "letters/maker.txt"

    /** What the user sends: nothing here has an address. */
    data class Letter(val subject: String, val body: String)

    /**
     * Whether the maker of the app of [uid] can be asked: an app somebody installed or the phone came with, by a package of its own; not Android's own parts, its SDK
     * Runtime among them, nor Datapavan ([self]). Not a browser nor a circumvention tool ([carrier]): what they reach is what the user's websites and other apps
     * asked for, which their makers do not choose. And nothing of it is there under ADR 0047's [profile].
     */
    fun offered(uid: Int?, packages: List<String>, self: String, carrier: Boolean, profile: Boolean): Boolean =
        !profile && !carrier && uid != null && ProxyChoice.application(uid) && packages.isNotEmpty() && self !in packages

    /**
     * Whom an app was seen to contact: the hosts of each destination (`host<TAB>port`, as the engine's library matches them), the trackers that the engine matched
     * before a proxy's destinations were left out, by their ids, and whether anything went where Datapavan does not know, or was not to keep.
     */
    data class Contacted(val places: Set<List<String>>, val kept: Set<Int>, val untold: Boolean)

    /**
     * What [entries] of the log and the destinations [now] in memory say of it. Only what answered counts: not what tracker blocking or the user's own limit
     * refused, nor what the network did not let through. And only by what the app itself gave ([Split.went]): a DNS answer's name for an address can be from
     * another app's lookup, and a letter is no place for a guess.
     */
    fun contacted(entries: List<History.Entry>, now: List<Snapshot.Destination>): Contacted {
        val kept = entries.filter { !it.blocked && !it.cut && it.received > 0 }.map { Split.went(it, tool = false) }
        // Up and down, by window.
        val went = kept + now.filter { place -> place.bytes.chunked(2).any { (it.getOrNull(1) ?: 0) > 0 } }.map { Split.went(it) }
        return Contacted(
            places = went.filterIsInstance<Split.Went.To>().map { it.asked.sure }.filter { it.isNotEmpty() }.toSet(),
            kept = went.filterIsInstance<Split.Went.Proxied>().flatMap { it.trackers }.toSet(),
            untold = went.any { it !is Split.Went.To },
        )
    }

    /**
     * Where Datapavan looked: in a log that keeps [logDays] days, 0 for none, of which [closed] could not be opened now, and in its [memory], where its VPN is on;
     * and whether some of what the app reached is [untold].
     */
    data class Looked(val logDays: Int, val closed: Int, val memory: Boolean, val untold: Boolean)

    /**
     * Signatures of the list that name one product and match much more than it, each with its tracker's id: every host under google.com is "Google Ads" by the first,
     * signing in and maps among them, and Microsoft's sign-in is "Mobile Engagement" by the second. "Now" shows the list as it is; a letter to a maker does not say it.
     */
    val TOO_BROAD: Map<String, Int> = mapOf("\\.google\\.com" to 71, "login\\.microsoftonline\\.com" to 63)

    /** Of what the list said of one host, what names a service for certain. */
    fun certain(matches: List<Match>): List<Match> = matches.filter { it.alternative !in TOO_BROAD }

    /** The same of the trackers known by their ids alone, where it is not known which signature matched. */
    fun certain(ids: Set<Int>): Set<Int> = ids - TOO_BROAD.values.toSet()

    /**
     * The names of the services that [marks] stand for, one mark's list for each destination: a tracker's as the public list has it, or its company's where one
     * signature names several of a company. A server of the app's own company group is no recipient, and is left out. In the alphabet's order, so that the
     * letter says nothing of how often or when.
     */
    fun services(marks: List<List<Mark>>): List<String> = marks.flatten().mapNotNull { mark ->
        when (mark) {
            is Mark.Tracker -> mark.name
            is Mark.Company -> mark.name
            is Mark.SameCompany -> null
        }
    }.distinct().sortedBy { it.lowercase() }

    /**
     * The letter from [text], with the app's [label], its [packageName] and the [services] put in; null where the text is not one that this version can fill
     * in, or where there is nothing to name.
     */
    fun of(text: String?, label: String, packageName: String, services: List<String>): Letter? {
        if (text == null || services.isEmpty() || PLACES.any { it !in text }) return null
        val (subject, body) = text.replace("\r\n", "\n").split("\n\n", limit = 2).takeIf { it.size == 2 } ?: return null
        val app = oneLine(label).ifEmpty { packageName }
        // In one go, so that a name that looks like a place is not filled in itself.
        val fill = mapOf(APP to app, PACKAGE to packageName, SERVICES to services.joinToString("\n") { "- ${oneLine(it)}" })
        fun String.filled() = PLACE.replace(this) { fill[it.value] ?: it.value }
        return Letter(oneLine(subject.filled()), body.filled().trim())
    }

    /** An app gives itself its name: no line break and nothing that turns the text around it gets into the letter. */
    private fun oneLine(name: String): String = name.filterNot { it.isISOControl() && !it.isWhitespace() || it in TURNS }.replace(Regex("\\s+"), " ").trim()

    private const val APP = "{app}"
    private const val PACKAGE = "{package}"
    private const val SERVICES = "{services}"
    private val PLACES = listOf(APP, PACKAGE, SERVICES)
    private val PLACE = Regex("\\{[a-z]+\\}")

    /** Unicode's directional marks, embeddings, overrides and isolates. */
    private val TURNS = setOf('\u061c', '\u200e', '\u200f') + ('\u202a'..'\u202e') + ('\u2066'..'\u2069')
}
