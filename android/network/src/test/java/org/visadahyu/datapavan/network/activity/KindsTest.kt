package org.visadahyu.datapavan.network.activity

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.Kinds.Kind
import org.visadahyu.datapavan.network.activity.TrackerMarks.Match
import org.visadahyu.datapavan.network.log.LogRecord

/** Which kinds a destination counts under (ADR 0061, decision 2, with the build's audit of 2026-12-27, C1 and C2). */
class KindsTest {
    /** A name's source, as the log codes it. */
    private val dns = 0
    private val tls = 1
    private val quic = 2
    private val organisation = 3
    private val unknown = 4
    private val proxied = 5

    private fun told(
        by: Int, name: String, address: String = "192.0.2.1", port: Int = 443, proxy: LogRecord.Proxy? = null, group: String? = null, list: Kinds.Trackers = MadeUpList.trackers,
    ): Kinds.Told = Kinds.asked(by, name, address, port, proxy).let { Kinds.of(it, list.matching(it.hosts), group, list) }

    /** Each kind that the list states, by its own word; a name off the list; and no name. */
    @Test
    fun aDestinationCountsUnderItsTrackersKinds() {
        for ((name, kind) in listOf(
            "a.counts.example" to Kind.ANALYTICS, "a.adverts.example" to Kind.ADVERTISEMENT, "a.profiles.example" to Kind.PROFILING,
            "a.who.example" to Kind.IDENTIFICATION, "a.where.example" to Kind.LOCATION, "a.crashes.example" to Kind.CRASH_REPORTING,
            "a.nokind.example" to Kind.LEFT_OPEN, "a.unlisted.example" to Kind.OTHER,
        )) {
            for (by in listOf(tls, quic)) assertEquals(name, Kinds.Told(setOf(kind), setOf(kind), byDns = false), told(by, name))
        }
        assertEquals("one tracker of two kinds", setOf(Kind.ANALYTICS, Kind.PROFILING), told(tls, "a.two.example").kinds)
        assertEquals("a word this does not know leaves the others", setOf(Kind.ANALYTICS), told(tls, "a.new.example").kinds)
        assertEquals("a signature matches inside a longer word too, as the list's do", setOf(Kind.LOCATION), told(tls, "elsewhere.example").kinds)
        assertEquals(setOf(Kind.NO_NAME), told(unknown, "").kinds)
    }

    /**
     * C1, by chance: the app talks to its own server behind an address that another app's lookup of a tracker was answered with. Its
     * hello sends its own name, and the tracker's stands beside it on the row. By every name on the row the app is one that sent
     * to analytics trackers; by its own, it is not.
     */
    @Test
    fun aNameBesideTheConnectionsOwnGivesNoKind() {
        val row = listOf("own.app.example", "a.counts.example", "192.0.2.1").map { "$it\t443" }
        assertEquals("the old rule", setOf("Counts"), MadeUpList.trackers.matching(row).values.flatten().map { it.name }.toSet())
        // The rule does not even take the name beside it.
        assertEquals(Kinds.Told(setOf(Kind.OTHER), setOf(Kind.OTHER), byDns = false), told(tls, "own.app.example"))
        val entry = History.day(1, listOf(MadeUpList.segment("own.app.example", tls, dnsName = "a.counts.example")), MadeUpList.APP, null).entries.single()
        assertEquals("a.counts.example", entry.dnsName)
        val asked = (Split.went(entry, tool = false) as Split.Went.To).asked
        assertEquals(listOf("own.app.example\t443"), asked.hosts)
    }

    /**
     * C1, on purpose: another app looks up a name of its own zone that a signature matches, `a.counts.example.evil.example`, and
     * answers it with the address of this app's server. This app's connection sends no name: its kind is told, as one by a DNS
     * answer, and days are not compared by it.
     */
    @Test
    fun aNameFromADnsAnswerIsToldAsSuchAndIsNotSure() {
        assertEquals(Kinds.Told(setOf(Kind.ANALYTICS), setOf(Kind.OTHER), byDns = true), told(dns, "a.counts.example.evil.example"))
        assertEquals(Kinds.Told(setOf(Kind.OTHER), setOf(Kind.OTHER), byDns = true), told(dns, "unlisted.example"))
        // Nor is a name the app's own company's by a DNS answer alone, for sure.
        assertEquals(Kinds.Told(setOf(Kind.SAME_COMPANY), setOf(Kind.OTHER), byDns = true), told(dns, "a.counts.example", group = "counting"))
    }

    /**
     * An everyday address, as Microsoft's sign-in, has none of the kinds that the list states of the tracker it counts it as: its kind is left open. A stranger's host that
     * only holds the name stays as the list has it, and so does what a signature of its own names.
     */
    @Test
    fun anEverydayAddressLeavesItsKindOpen() {
        fun sure(kind: Kind) = Kinds.Told(setOf(kind), setOf(kind), byDns = false)
        for (name in listOf("login.microsoftonline.com", "management.azure.com", "accounts.google.com")) assertEquals(name, sure(Kind.LEFT_OPEN), told(tls, name))
        assertEquals(sure(Kind.ANALYTICS), told(tls, "login.microsoftonline.com.evil.example"))
        assertEquals(sure(Kind.ADVERTISEMENT), told(tls, "ads.google.com"))
        assertEquals(sure(Kind.SAME_COMPANY), told(tls, "accounts.google.com", group = "counting"))
        assertEquals("by its id, which a stranger's host and a sign-in share", setOf(Kind.LEFT_OPEN), Kinds.ofKept(listOf(63), null, MadeUpList.trackers))
        assertEquals("as before for these two", setOf(Kind.LEFT_OPEN), Kinds.ofKept(listOf(71, 72), null, MadeUpList.trackers))
    }

    /** The address says where a connection went only where the connection sent no name; it is sure, since no lookup gives it. */
    @Test
    fun theAddressCountsOnlyWhereTheConnectionSentNoName() {
        val listed = "198.51.100.7"
        for (by in listOf(organisation, unknown)) {
            assertEquals(Kinds.Told(setOf(Kind.LOCATION), setOf(Kind.LOCATION), byDns = false), told(by, if (by == unknown) "" else "Some Net", listed))
        }
        assertEquals("beside a DNS answer's name", Kinds.Told(setOf(Kind.ANALYTICS, Kind.LOCATION), setOf(Kind.LOCATION), byDns = true), told(dns, "a.counts.example", listed))
        assertEquals("the connection's own name decides", setOf(Kind.OTHER), told(tls, "own.app.example", listed).kinds)
        assertEquals("another port", setOf(Kind.NO_NAME), told(unknown, "", "203.0.113.9", port = 80).kinds)
        assertEquals("the port the list names", setOf(Kind.ADVERTISEMENT), told(unknown, "", "203.0.113.9", port = 8080).kinds)
    }

    /** An organisation's name is the owner of an address, not a name seen: even one that a signature would match gives no kind. */
    @Test
    fun anOrganisationsNameIsNoNameSeen() {
        assertEquals(Kinds.Told(setOf(Kind.NO_NAME), setOf(Kind.NO_NAME), byDns = false), told(organisation, "counts.example Inc."))
    }

    /** What the app asked its proxy for is as sure as its own hello; the proxy's own address says nothing of where it went. */
    @Test
    fun whatAProxyWasAskedForIsSure() {
        fun asked(what: String, port: Int = 443) = LogRecord.Proxy(LogRecord.PROXY_SOCKS5, asked = what, askedPort = port, proxyName = "a.adverts.example", trackers = listOf(2))
        val sure = Kinds.Told(setOf(Kind.ANALYTICS), setOf(Kind.ANALYTICS), byDns = false)
        assertEquals(sure, told(proxied, "a.counts.example", "198.51.100.7", 1080, asked("a.counts.example")))
        assertEquals("off the list, whatever the proxy's names match", setOf(Kind.OTHER), told(proxied, "own.app.example", "198.51.100.7", 1080, asked("own.app.example")).kinds)
        assertEquals("by the port asked for", setOf(Kind.ADVERTISEMENT), told(proxied, "203.0.113.9", "192.0.2.1", 1080, asked("203.0.113.9", 8080)).kinds)
        // Asked for by its address: the name, if there is one, is a DNS answer's for that address.
        assertEquals(Kinds.Told(setOf(Kind.ANALYTICS), setOf(Kind.OTHER), byDns = true), told(proxied, "a.counts.example", "192.0.2.9", 1080, asked("192.0.2.1")))
        for (address in listOf("192.0.2.1", "2001:db8:0:0:0:0:0:1")) {
            assertEquals(address, Kinds.Told(setOf(Kind.NO_NAME), setOf(Kind.NO_NAME), byDns = false), told(proxied, address, "192.0.2.9", 1080, asked(address)))
        }
    }

    /**
     * C2: several trackers behind one alternative, and nobody can tell which was reached. Only what each of them states is told;
     * where that is nothing, that the list leaves it open. Another alternative that matched tells more.
     */
    @Test
    fun oneBroadSignatureGivesOnlyTheKindsAllItsTrackersState() {
        assertEquals("analytics, advertising, identification and none", setOf(Kind.LEFT_OPEN), told(tls, "www.broad.example").kinds)
        assertEquals("both state one kind of their two", setOf(Kind.ADVERTISEMENT), told(tls, "a.half.example").kinds)
        assertEquals("a narrower alternative of one of them", setOf(Kind.ANALYTICS), told(tls, "counts.broad.example").kinds)
        assertEquals("the ids alone, whose alternatives are not known", setOf(Kind.LEFT_OPEN), Kinds.ofKept(listOf(1, 2), null, MadeUpList.trackers))
        assertEquals(setOf(Kind.ANALYTICS), Kinds.ofKept(listOf(1, 8), null, MadeUpList.trackers))
        assertEquals("an id the list has no longer", emptySet<Kind>(), Kinds.ofKept(listOf(99), null, MadeUpList.trackers))
        assertEquals(emptySet<Kind>(), Kinds.ofKept(emptyList(), null, MadeUpList.trackers))
    }

    /** A tracker of the app's own company is told as that, never by its kind; one of another company beside it keeps its own. */
    @Test
    fun theAppsOwnCompanysTrackersAreToldAsThat() {
        assertEquals(setOf(Kind.SAME_COMPANY), told(tls, "a.counts.example", group = "counting").kinds)
        assertEquals("another company's app", setOf(Kind.ANALYTICS), told(tls, "a.counts.example", group = "other").kinds)
        assertEquals("both, behind two alternatives", setOf(Kind.SAME_COMPANY, Kind.ADVERTISEMENT), told(tls, "a.counts.example.adverts.example", group = "counting").kinds)
        // Behind one alternative: which of the two was reached is not known, so neither is the other's kind.
        assertEquals(setOf(Kind.SAME_COMPANY, Kind.LEFT_OPEN), told(tls, "a.shared.example", group = "counting").kinds)
        assertEquals("never a destination off the list", setOf(Kind.OTHER), told(tls, "counting.example", group = "counting").kinds)
        assertEquals("an app whose company is not known", setOf(Kind.LEFT_OPEN), told(tls, "a.nokind.example", group = null).kinds)
        assertEquals(setOf(Kind.SAME_COMPANY), Kinds.ofKept(listOf(1), "counting", MadeUpList.trackers))
    }

    /** The lists are known by all their bytes and by which table each is in, so that sums made by others are made anew. */
    @Test
    fun theListsAreKnownByTheirBytes() {
        fun of(vararg tables: String) = Kinds.lists(tables.map { it.toByteArray() })
        val all = listOf(of("a", "b"), of("a", "c"), of("ab", ""), of("", "ab"), of("a", "b", ""))
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.all { it.length == 64 } && of("a", "b") == all[0])
        // By the rule too, whose number is the first byte: sums that the rule before 2027-01-02 made, the fourth, are made anew. By Python's hashlib, as the fifth gives it.
        assertEquals("1c7a41879be23f5c901213cfa7c6be2e629cfc94ff84c41fb0a3479b9355ac00", of("a", "b"))
    }

    /**
     * What tells each kind that is compared, by its place: a change of a tracker changes the kinds that it states, those of the trackers that
     * share its name, and what every tracker decides, a kind left open, the app's own company and "not on the list"; no other. One of the companies' tables
     * changes all.
     */
    @Test
    fun aChangeOfTheListIsOfTheKindsItTellsOtherwise() {
        fun row(id: Int, kinds: String, signature: String, website: String = "https://a.example") = "$id\tName\t$kinds\t$website\tcode\t$signature"
        val rows = listOf(
            row(1, "Analytics", "one\\.example"), row(2, "Location", "two\\.example"), row(3, "", "three\\.example"), row(4, "Analytics,Profiling", "four\\.example|five\\.example"),
            row(5, "Identification", "five\\.example"), row(6, "Advertisement", ""),
        )
        fun of(rows: List<String>, companies: String = "x") = Kinds.byPlace("# id\n" + rows.joinToString("\n"), listOf(companies.toByteArray()))
        val before = of(rows)
        fun changed(after: List<Long>) = before.indices.filter { before[it] != after[it] }.map { it + 1 }
        fun with(at: Int, row: String) = changed(of(rows.toMutableList().also { it[at] = row }))
        val always = listOf(SendMarks.NO_STATED_KIND, SendMarks.SAME_COMPANY, SendMarks.OFF_LIST)
        assertEquals(SendMarks.NUMBERS - 1, before.size)
        assertEquals("the same list in another order", emptyList<Int>(), changed(of(rows.reversed())))
        assertEquals("a name and the signature of the app's code tell no kind", emptyList<Int>(), with(0, rows[0].replace("Name", "Other").replace("code", "other")))
        assertEquals(listOf(SendMarks.LOCATION) + always, with(1, row(2, "Location", "two\\.example|more\\.example")))
        assertEquals("another website is of another company", listOf(SendMarks.LOCATION) + always, with(1, row(2, "Location", "two\\.example", "https://b.example")))
        assertEquals(listOf(SendMarks.LOCATION, SendMarks.CRASH_REPORTING) + always, with(1, row(2, "Crash reporting", "two\\.example")))
        assertEquals("the list leaves the kind open", always, with(2, row(3, "", "more\\.example")))
        assertEquals(
            "one that shares a name", listOf(SendMarks.ANALYTICS, SendMarks.PROFILING, SendMarks.IDENTIFICATION) + always, with(4, row(5, "Identification", "five\\.example|six\\.example")),
        )
        assertEquals("with no signature it tells nothing", emptyList<Int>(), with(5, row(6, "Location", "")))
        assertEquals((1 until SendMarks.NUMBERS).toList(), changed(of(rows, companies = "y")))
        assertEquals("one that matches everyday addresses tells no kind of its own", always, changed(of(rows + row(63, "Analytics", "login\\.microsoftonline\\.com"))))
        // The nine numbers that the rule before 2027-01-02 gave these two rows, by Python's hashlib: of them all, analytics and the kind left open are told otherwise now.
        val old = listOf(
            -8511911642921578933L, -2634177170866355064L, -2634177170866355064L, -2634177170866355064L, 7248633445965318807L,
            -2634177170866355064L, -8511911642921578933L, -8511911642921578933L, -8511911642921578933L,
        )
        val now = of(listOf(row(1, "Analytics,Location", "one\\.example"), row(63, "Analytics", "login\\.microsoftonline\\.com|management\\.azure\\.com")))
        assertEquals(listOf(SendMarks.ANALYTICS, SendMarks.NO_STATED_KIND), old.indices.filter { old[it] != now[it] }.map { it + 1 })
        val own = File("../../data/exodus/trackers.tsv").readText()
        // The review's minor 4: a host that a tracker of a stated kind and one of none both match, by two signatures, is left open once the first leaves the list.
        val overlap = listOf(row(1, "Analytics", "ads\\.example"), row(2, "", "\\.example"))
        assertTrue(SendMarks.NO_STATED_KIND - 1 in before.indices.filter { of(overlap)[it] != of(overlap.drop(1))[it] })
        assertEquals("the list as it is, the last two being of all of it, and the kind left open of the everyday addresses too", SendMarks.NUMBERS - 2, Kinds.byPlace(own, emptyList()).toSet().size)
    }

    /**
     * The list as it is: every word it has for a kind is one of the six here, so that a new one is noticed when the list is; and each
     * alternative gives the kinds that all its trackers state, counted here by another way.
     */
    @Test
    fun everyAlternativeOfTheListGivesWhatAllItsTrackersState() {
        val text = File("../../data/exodus/trackers.tsv").readText()
        val rows = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val words = Kind.entries.mapNotNull { it.listed }
        assertEquals(emptySet<String>(), rows.flatMap { it[2].split(',') }.filter { it.isNotEmpty() }.toSet() - words.toSet())
        val kinds = Kinds.byId(text)
        assertEquals(rows.size, kinds.size)
        val sharing = HashMap<String, MutableList<List<String>>>()
        for (row in rows.filter { it[5].length > 3 }) for (alternative in row[5].split('|')) sharing.getOrPut(alternative) { mutableListOf() } += row
        assertTrue("${sharing.size} alternatives", sharing.size > 500)
        var several = 0
        for ((alternative, trackers) in sharing) {
            val stated = words.filter { word -> trackers.all { word in it[2].split(',') } }.map { word -> Kind.entries.first { it.listed == word } }.toSet()
            val list = Kinds.Trackers(
                matching = { hosts -> hosts.associateWith { trackers.map { Match(it[0].toInt(), it[1], it[3], alternative) } } }, byId = { null }, kindsOf = kinds::getValue, groupOf = { null }, lists = "",
            )
            assertEquals(alternative, stated.ifEmpty { setOf(Kind.LEFT_OPEN) }, told(tls, "any.example", list = list).kinds)
            if (trackers.map { it[2] }.toSet().size > 1) several++
        }
        assertTrue("alternatives that name trackers of different kinds: $several", several >= 5)
    }
}
