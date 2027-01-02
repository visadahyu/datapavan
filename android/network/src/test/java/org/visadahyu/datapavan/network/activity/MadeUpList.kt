package org.visadahyu.datapavan.network.activity

import java.net.InetAddress
import org.visadahyu.datapavan.network.activity.TrackerMarks.Match
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord

/** A small list of trackers in the form of `exodus/trackers.tsv`, matched as the engine's library matches, for the tests of the kinds. */
internal object MadeUpList {
    const val APP = 10_123
    private const val COUNTING = "https://counting.example"
    private const val OTHER = "https://other.example"

    private val table = """
        # id	name	categories	website	code_signature	network_signature
        1	Counts	Analytics	$COUNTING		counts\.example
        2	Adverts	Advertisement	$OTHER		adverts\.example|203\.0\.113\.9:8080/path/
        3	Profiles	Profiling	$OTHER		profiles\.example
        4	Who	Identification	$OTHER		who\.example
        5	Where	Location	$OTHER		where\.example|198\.51\.100\.7
        6	Crashes	Crash reporting	$OTHER		crashes\.example
        7	None		$OTHER		nokind\.example
        8	Two	Analytics,Profiling	$OTHER		two\.example
        9	New	Analytics,Something new	$OTHER		new\.example
        10	Broad login	Identification	$OTHER		\.broad\.example
        11	Broad counts	Analytics	$OTHER		\.broad\.example|counts\.broad\.example
        12	Broad adverts	Advertisement	$OTHER		\.broad\.example
        13	Broad other		$OTHER		\.broad\.example
        14	Half one	Advertisement,Analytics	$OTHER		half\.example
        15	Half two	Advertisement,Location	$OTHER		half\.example
        16	Shared own	Analytics	$COUNTING		shared\.example
        17	Shared other	Advertisement	$OTHER		shared\.example
        63	Mobile Engagement	Analytics	$OTHER		login\.microsoftonline\.com|management\.azure\.com
        71	Google Ads		$COUNTING		\.google\.com
        72	Ads themselves	Advertisement	$COUNTING		ads\.google\.com
    """.trimIndent()

    private val byId = TrackerMarks.byId(table)
    private val kinds = Kinds.byId(table)

    /** Each alternative: its tracker, the host's part and the port it names, if any. */
    private val alternatives = table.lines().filter { !it.startsWith("#") }.map { it.split('\t') }.flatMap { row ->
        row[5].split('|').map { alternative ->
            val port = Regex(":([0-9]+)/").find(alternative)
            Triple(Match(row[0].toInt(), row[1], row[3], alternative), Regex(port?.let { alternative.substring(0, it.range.first) } ?: alternative), port?.groupValues?.get(1))
        }
    }

    val trackers = Kinds.Trackers(
        matching = { hosts ->
            hosts.associateWith { asked ->
                val (host, port) = asked.split('\t')
                alternatives.filter { (_, name, only) -> name.containsMatchIn(host) && (only == null || only == port) }.map { (match) -> TrackerMarks.parse(listOf(match.id, match.name, match.website, match.alternative).joinToString("\u001f"), host).single() }
            }
        },
        byId = byId::get,
        kindsOf = { kinds[it].orEmpty() },
        groupOf = { if (it.website == COUNTING) "counting" else null },
        lists = Kinds.lists(listOf(table.toByteArray())),
    )

    fun segment(
        name: String, namedBy: Int, up: Long = 1_000, state: Int = AppState.BACKGROUND, uid: Int? = APP, dnsName: String = "", down: Long = 7, start: Long = 1_000,
        address: String = "192.0.2.1", outcome: Int = 0, via: Int = LogRecord.VIA_DIRECT, tunnel: Long = 0, proxy: LogRecord.Proxy? = null, blockedSdk: String = "",
    ) = LogRecord.Segment(
        flow = 1, uid = uid, start = start, end = start + 1_000, up = up, down = down, wireUp = 9_999, wireDown = 9_999, protocol = 6, outcome = outcome, namedBy = namedBy, ech = 0,
        dns = 0, continues = false, cameIn = false, address = InetAddress.getByName(address), port = 443, asn = 0, network = 0, name = name, resolver = "", dnsName = dnsName,
        state = state, via = via, tunnel = tunnel, proxy = proxy, blockedSdk = blockedSdk,
    )

    /** A flow whose destination the switch left out, as the engine writes it: at an address of zeros, with no name. */
    fun leftOut(up: Long, via: Int = LogRecord.VIA_TOOL, tunnel: Long = 0, state: Int = AppState.BACKGROUND, uid: Int? = APP, proxy: LogRecord.Proxy? = null) =
        segment("", 4, up, state, uid, address = "0.0.0.0", via = via, tunnel = tunnel, proxy = proxy)
}
