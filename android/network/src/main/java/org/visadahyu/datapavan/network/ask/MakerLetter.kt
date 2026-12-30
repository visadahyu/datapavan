package org.visadahyu.datapavan.network.ask

import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.TrackerMarks.Mark

/**
 * The letter to an app's maker (ADR 0068), as pure functions the JVM tests hold: which destinations count as contacted, by which names the letter
 * calls them, and the text filled in. It takes no time, no server's name and nothing of another app, so that none can get into it.
 */
internal object MakerLetter {
    /** The text in the data pack, whose first line is the subject. */
    const val PATH = "letters/maker.txt"

    /** What the user sends: nothing here has an address. */
    data class Letter(val subject: String, val body: String)

    /**
     * Whether the maker of the app of [uid] can be asked: an app somebody installed or the phone came with, by a package of its own; not Android's own parts, nor
     * Datapavan ([self]); and nothing of it is there under ADR 0047's [profile].
     */
    fun offered(uid: Int?, packages: List<String>, self: String, profile: Boolean): Boolean =
        !profile && uid != null && uid % USER >= FIRST_APP && packages.isNotEmpty() && self !in packages

    /**
     * The hosts (`host<TAB>port`, as the engine's library matches them) that the app of these [entries] reached: not what tracker blocking or the
     * user's own limit refused, which the app did not reach, and not what the log keeps no destination of.
     */
    fun hosts(entries: List<History.Entry>): Set<String> = entries.asSequence()
        .filter { !it.blocked && !it.cut && !it.unlogged && it.proxy?.leftOut != true }
        .flatMap { entry -> sequenceOf(entry.name, entry.dnsName, entry.address).filter(String::isNotEmpty).map { "$it\t${entry.port}" } }
        .toSet()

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

    /** Android's own parts have the UIDs below this one (`Process.FIRST_APPLICATION_UID`), in each user's hundred thousand. */
    private const val FIRST_APP = 10_000
    private const val USER = 100_000

    private const val APP = "{app}"
    private const val PACKAGE = "{package}"
    private const val SERVICES = "{services}"
    private val PLACES = listOf(APP, PACKAGE, SERVICES)
    private val PLACE = Regex("\\{[a-z]+\\}")

    /** Unicode's directional marks, embeddings, overrides and isolates. */
    private val TURNS = setOf('\u061c', '\u200e', '\u200f') + ('\u202a'..'\u202e') + ('\u2066'..'\u2069')
}
