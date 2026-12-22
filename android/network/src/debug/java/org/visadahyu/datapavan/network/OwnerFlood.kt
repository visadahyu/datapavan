package org.visadahyu.datapavan.network

import android.net.ConnectivityManager
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import java.io.PrintWriter
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import org.visadahyu.datapavan.network.owner.Owners

/**
 * Debug builds only: a counted number of questions whose a connection is, put to Android at a set rate, as the engine's
 * flows put them, for the measurement of what each costs Android's system process (lab/owner-descriptors).
 * `owner-flood KIND COUNT PER_SECOND` starts one and returns; without it the dump says how the last one stands. KIND is
 * the way the question takes through Android's code:
 *
 * - `tcp`: a TCP connection of the network part's own on the loopback, found at the first try;
 * - `udp`: an unconnected UDP socket of its own, found only by the second, wider search;
 * - `none`: a connection that does not exist, for which every search comes back with nothing.
 *
 * Nothing leaves the phone. Its start and each thousand are lines in Android's log too, since a dump may fail once Android's system
 * process has no descriptor left.
 */
internal object OwnerFlood {
    private const val TAG = "OwnerFlood"
    private const val WORKERS = 8
    private const val MOST = 60_000
    private const val MOST_PER_SECOND = 5_000

    private class Run(val kind: String, val count: Int, val perSecond: Int) {
        val next = AtomicInteger()
        val asked = AtomicInteger()
        val named = AtomicInteger()
        val none = AtomicInteger()
        val refused = AtomicInteger()
        val began = SystemClock.elapsedRealtimeNanos()

        @Volatile
        var ended = 0L

        override fun toString(): String {
            val ms = ((if (ended != 0L) ended else SystemClock.elapsedRealtimeNanos()) - began) / 1_000_000
            return "kind $kind of $count per-second $perSecond asked ${asked.get()} named ${named.get()} none ${none.get()} " +
                "refused ${refused.get()} ms $ms done ${ended != 0L}"
        }
    }

    @Volatile
    private var last: Run? = null

    fun dump(connectivity: ConnectivityManager, args: List<String>, writer: PrintWriter) {
        val at = args.indexOf("owner-flood").takeIf { it >= 0 }
        if (at != null) {
            val kind = args.getOrNull(at + 1)
            val count = args.getOrNull(at + 2)?.toIntOrNull()
            val perSecond = args.getOrNull(at + 3)?.toIntOrNull()
            if (kind !in setOf("tcp", "udp", "none") || count !in 1..MOST || perSecond !in 1..MOST_PER_SECOND) {
                writer.println("owner-flood usage tcp|udp|none COUNT PER_SECOND")
                return
            }
            if (last?.ended == 0L) {
                writer.println("owner-flood refused one-runs")
                return
            }
            val run = Run(kind!!, count!!, perSecond!!)
            last = run
            Thread({ run(connectivity, run) }, "owner-flood").start()
        }
        last?.let { writer.println("owner-flood $it") }
    }

    private fun run(connectivity: ConnectivityManager, run: Run) {
        Log.i(TAG, "$run ${Owners.said()}")
        val loopback = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, loopback).use { server ->
            Socket(loopback, server.localPort).use { connection ->
                DatagramSocket(InetSocketAddress(loopback, 0)).use { datagrams ->
                    val nowhere = InetSocketAddress(loopback, 9)
                    val (protocol, local, remote) = when (run.kind) {
                        "tcp" -> Triple(
                            OsConstants.IPPROTO_TCP,
                            connection.localSocketAddress as InetSocketAddress,
                            connection.remoteSocketAddress as InetSocketAddress,
                        )
                        "udp" -> Triple(OsConstants.IPPROTO_UDP, datagrams.localSocketAddress as InetSocketAddress, nowhere)
                        else -> Triple(OsConstants.IPPROTO_TCP, InetSocketAddress(loopback, 1), nowhere)
                    }
                    val workers = List(WORKERS) { Thread({ work(connectivity, run, protocol, local, remote) }, "owner-flood-$it") }
                    workers.forEach(Thread::start)
                    workers.forEach(Thread::join)
                }
            }
        }
        run.ended = SystemClock.elapsedRealtimeNanos()
        Log.i(TAG, "$run")
    }

    private fun work(
        connectivity: ConnectivityManager,
        run: Run,
        protocol: Int,
        local: InetSocketAddress,
        remote: InetSocketAddress,
    ) {
        while (true) {
            val index = run.next.getAndIncrement()
            if (index >= run.count) return
            val due = run.began + index * 1_000_000_000L / run.perSecond
            val wait = due - SystemClock.elapsedRealtimeNanos()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            try {
                val uid = Owners.uid(connectivity, protocol, local, remote)
                (if (uid >= 0) run.named else run.none).incrementAndGet()
            } catch (e: RuntimeException) {
                // Android refused it, the tunnel being down, or its system process ended.
                run.refused.incrementAndGet()
            }
            if (run.asked.incrementAndGet() % 1_000 == 0) Log.i(TAG, "$run ${Owners.said()}")
        }
    }
}
