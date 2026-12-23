package org.visadahyu.datapavan.network

import android.net.ConnectivityManager
import android.system.OsConstants
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import org.visadahyu.datapavan.network.owner.Owners

/**
 * Debug builds only: the measurement of C1's step 1 (W9, the threat model's fixes; BRIEF-threat-model.md and its audit's
 * J1): `owner-probe HOST PORT [N]` opens N TCP connections (1 to 50, 20 by default) from the network part's own process
 * to HOST:PORT, as the engine opens one to the tool's proxy, writes nothing, and asks Android who owns the other end
 * (`getConnectionOwnerUid` with the tool's end as `local`, the network part's as `remote`), again 20 ms apart, at most
 * five more times, while the answer is root's 0 or none, as the engine and the search do. It prints one
 * `owner-probe-row I FIRST FINAL TRIES FIRST_US READY_US` line per connection (each UID, or -1 for none), then
 * `owner-probe N=.. first-uid .. first-root .. first-none .. final-uid .. final-root .. final-none .. tries-max ..
 * lookup-us-median .. lookup-us-max .. ready-us-max .. uids .. reversed ..`, where `reversed` is the answer for the
 * same connection asked the other way round (the network part's own end as `local`), which must name the network part
 * itself, so that a lookup made the wrong way round is told apart. Ports and UIDs only; nothing is sent.
 */
internal object OwnerProbe {
    private const val TRIES = 5
    private const val PAUSE_MS = 20L
    private const val ROOT = 0

    fun dump(connectivity: ConnectivityManager, args: List<String>, writer: PrintWriter) {
        OwnerFlood.dump(connectivity, args, writer)
        val at = args.indexOf("owner-probe").takeIf { it >= 0 } ?: return
        val host = args.getOrNull(at + 1)
        val port = args.getOrNull(at + 2)?.toIntOrNull()
        if (host == null || port == null || port !in 1..65535) {
            writer.println("owner-probe usage HOST PORT [N]")
            return
        }
        val n = args.getOrNull(at + 3)?.toIntOrNull()?.coerceIn(1, 50) ?: 20
        var lines: List<String> = listOf("owner-probe running")
        // Android runs dump on the main thread, where sockets are not allowed.
        Thread { lines = run(connectivity, host, port, n) }.apply {
            start()
            join(4_000)
        }
        lines.forEach(writer::println)
    }

    private fun owner(connectivity: ConnectivityManager, local: InetSocketAddress, remote: InetSocketAddress): Int = try {
        Owners.uid(connectivity, OsConstants.IPPROTO_TCP, local, remote)
    } catch (e: SecurityException) {
        -2
    } catch (e: IllegalArgumentException) {
        -3
    }

    private fun run(connectivity: ConnectivityManager, host: String, port: Int, n: Int): List<String> {
        val lines = mutableListOf<String>()
        val firsts = mutableListOf<Int>()
        val finals = mutableListOf<Int>()
        val lookups = mutableListOf<Long>()
        val readies = mutableListOf<Long>()
        var triesMax = 0
        var reversed = "-"
        repeat(n) { i ->
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 1_000)
                    val tool = socket.remoteSocketAddress as InetSocketAddress
                    val own = socket.localSocketAddress as InetSocketAddress
                    val began = System.nanoTime()
                    val first = owner(connectivity, tool, own)
                    val firstUs = (System.nanoTime() - began) / 1_000
                    var answer = first
                    var tries = 0
                    while ((answer == ROOT || answer < 0) && tries < TRIES) {
                        Thread.sleep(PAUSE_MS)
                        tries++
                        answer = owner(connectivity, tool, own)
                    }
                    val readyUs = (System.nanoTime() - began) / 1_000
                    if (i == 0) reversed = owner(connectivity, own, tool).toString()
                    firsts += first
                    finals += answer
                    lookups += firstUs
                    readies += readyUs
                    triesMax = maxOf(triesMax, tries)
                    lines += "owner-probe-row $i $first $answer $tries $firstUs $readyUs"
                }
            } catch (e: java.io.IOException) {
                lines += "owner-probe-row $i failed ${e.javaClass.simpleName}"
            }
        }
        fun count(of: List<Int>, kind: (Int) -> Boolean) = of.count(kind)
        val sorted = lookups.sorted()
        lines += "owner-probe N=$n first-uid ${count(firsts) { it > 0 }} first-root ${count(firsts) { it == ROOT }} " +
            "first-none ${count(firsts) { it < 0 }} final-uid ${count(finals) { it > 0 }} final-root ${count(finals) { it == ROOT }} " +
            "final-none ${count(finals) { it < 0 }} tries-max $triesMax lookup-us-median ${sorted.getOrNull(sorted.size / 2) ?: "-"} " +
            "lookup-us-max ${sorted.lastOrNull() ?: "-"} ready-us-max ${readies.maxOrNull() ?: "-"} " +
            "uids ${finals.distinct().sorted().joinToString(",").ifEmpty { "-" }} reversed $reversed"
        return lines
    }
}
