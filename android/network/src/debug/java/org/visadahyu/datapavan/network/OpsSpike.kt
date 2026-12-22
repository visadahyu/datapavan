package org.visadahyu.datapavan.network

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import java.io.PrintWriter
import org.visadahyu.datapavan.network.sensorspike.OpsFormat
import org.visadahyu.datapavan.network.sensorspike.OpsNames
import org.visadahyu.datapavan.network.sensorspike.OpsReader
import org.visadahyu.datapavan.network.sensorspike.OpsTimeline
import org.visadahyu.datapavan.network.sensorspike.RecordOp
import org.visadahyu.datapavan.network.sensorspike.SensorLog

/**
 * Debug builds only: BH3's spike of Android's own record of use (DESIGN §13.3, BH3; ADR 0060, decision 4), beside BH2's
 * observer ([SensorSpike]) in the network part's process, where the product will read it at each session's start and
 * end. The debug manifest alone declares `GET_APP_OPS_STATS` (network/src/debug/AndroidManifest.xml), which does nothing
 * until `adb shell pm grant` gives it; the release APK check refuses this file's words. Driven through the service's
 * dump by lab/sensor-log/run.sh --ops:
 *
 * - `sensor-ops-read [op=record_audio,...] [label=WORD] [forced]`: asks each operation of the list once ([RecordOp];
 *   all of them by default), one per call, and prints the answer (`sensor-ops-read`) and each app's entry
 *   (`sensor-ops-entry`); without the grant it asks nothing, unless `forced`, which asks to see what Android does;
 * - `sensor-start ops`: beside each session's open and close the observer reads the record at once and again within the
 *   second after (`sensor-ops-edge`), and every half second between, and `sensor-dump` holds each change of an app's
 *   entry (`sensor-ops-change`). The product reads once per open and close, with no timer; the readings between are the
 *   spike's, to tell how late the record shows a use.
 *
 * It asks for no operation's history, and calls no clipboard method: the clipboard's operation says when, never what.
 */
internal object OpsSpike {
    /** The permission of the record, which `Manifest.permission` does not list for an app: its name as Android has it. */
    private const val GRANT = "android.permission.GET_APP_OPS_STATS"

    private fun reader(context: Context): OpsReader {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return OpsReader(
            granted = { context.checkSelfPermission(GRANT) == PackageManager.PERMISSION_GRANTED },
            byName = { names -> packagesByName(ops, names) },
            byCode = { name -> packagesByCode(ops, name) },
        )
    }

    /** `getPackagesForOps(String[])`: a system API on every version since 10, so open to an app's reflection. */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
    private fun packagesByName(ops: AppOpsManager, names: Array<String>): Any? =
        AppOpsManager::class.java.getMethod("getPackagesForOps", Array<String>::class.java).invoke(ops, names)

    /** The older `getPackagesForOps(int[])`, asked only where a version's image closes the first. */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
    private fun packagesByCode(ops: AppOpsManager, name: String): Any? {
        val code = AppOpsManager::class.java.getMethod("strOpToOp", String::class.java).invoke(null, name) as Int
        return AppOpsManager::class.java.getMethod("getPackagesForOps", IntArray::class.java).invoke(ops, intArrayOf(code))
    }

    /** One reading of each operation asked for, printed whole on an emulator; on a phone, other apps' entries unnamed. */
    fun read(context: Context, args: List<String>, redact: Boolean, named: Set<String>, writer: PrintWriter) {
        val reader = reader(context)
        val label = OpsFormat.label(args)
        val forced = "forced" in args
        // On a phone, only entries of the last ten minutes, the run's own time, are shown for other apps.
        val names = OpsNames(redact, named, System.currentTimeMillis() - RECENT_MS)
        for (op in RecordOp.asked(args)) {
            val from = System.nanoTime()
            val answer = reader.ask(op, forced)
            val took = (System.nanoTime() - from) / 1000
            val time = System.currentTimeMillis()
            writer.println(OpsFormat.answer(answer, label, time, Process.myPid(), forced, took) + " sdk=${Build.VERSION.SDK_INT}")
            for (entry in answer.entries) {
                val shown = names.of(entry) ?: continue
                writer.println("sensor-ops-entry label=$label at=$time " + OpsFormat.entry(entry, shown))
            }
        }
    }

    /**
     * The record read beside the sessions, on a thread of its own, so that a slow answer never delays the callbacks'
     * times. [note] keeps a line in the observer's timeline.
     */
    class Beside(context: Context, redact: Boolean, named: Set<String>, private val note: (String) -> Unit) {
        private val thread = HandlerThread("sensor-ops").apply { start() }
        private val handler = Handler(thread.looper)
        private val reader = reader(context)
        private val timeline = OpsTimeline(OpsNames(redact, named, System.currentTimeMillis())::of)
        private val took = HashMap<RecordOp, MutableList<Long>>()

        /** How many apps' entries ran at the last reading of each operation: a number, so that a phone's dump can hold it. */
        private val running = HashMap<RecordOp, Int>()
        private var grantSeen: Boolean? = null
        private var failures = 0

        private val between = object : Runnable {
            override fun run() {
                both()
                handler.postDelayed(this, BETWEEN_MS)
            }
        }

        fun start() {
            handler.post(between)
        }

        /** A session of [kind] opened or closed at [at], the time its line in the dump holds. */
        fun edge(kind: SensorLog.Kind, at: Long) {
            handler.postAtFrontOfQueue {
                val op = RecordOp.of(kind)
                val time = read(op)
                note(
                    "sensor-ops-edge at=$at kind=${kind.word} read=${time ?: "-"} grant=$grantSeen " +
                        "running=${if (time == null) "-" else running[op]} took_us=${took[op]?.lastOrNull() ?: "-"}",
                )
            }
            for (delay in AFTER_MS) handler.postDelayed({ read(RecordOp.of(kind)) }, delay)
        }

        private fun both() {
            read(RecordOp.MICROPHONE)
            read(RecordOp.CAMERA)
        }

        /** One reading of [op]: its changes noted; its time, or null where the grant is not held or Android refused. */
        private fun read(op: RecordOp): Long? {
            val from = System.nanoTime()
            val answer = reader.ask(op)
            val us = (System.nanoTime() - from) / 1000
            val time = System.currentTimeMillis()
            if (answer.granted != grantSeen) {
                grantSeen = answer.granted
                note("sensor-ops-grant at=$time granted=${answer.granted}")
            }
            if (answer.result != "ok") {
                if (answer.granted && failures++ < 20) note("sensor-ops-failed at=$time op=${op.word} result=${answer.result} error=${answer.error}")
                return null
            }
            took.getOrPut(op) { mutableListOf() } += us
            running[op] = answer.entries.count { it.running }
            timeline.read(time, op, answer.entries).forEach(note)
            return time
        }

        /** How many readings there were of each operation and how long they took, waited for at most two seconds. */
        fun lines(): List<String> {
            val done = java.util.concurrent.CountDownLatch(1)
            val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
            handler.post {
                for ((op, times) in took) {
                    val sorted = times.sorted()
                    lines += "sensor-ops-stats op=${op.word} readings=${sorted.size} failed=$failures median_us=${sorted[sorted.size / 2]} " +
                        "p95_us=${sorted[sorted.size * 95 / 100]} max_us=${sorted.last()}"
                }
                done.countDown()
            }
            done.await(2, java.util.concurrent.TimeUnit.SECONDS)
            return lines.toList()
        }

        fun stop() {
            handler.removeCallbacksAndMessages(null)
            thread.quitSafely()
        }
    }

    /** The spike's own readings between sessions, and after each open and close. */
    private const val BETWEEN_MS = 500L
    private val AFTER_MS = longArrayOf(50, 100, 200, 300, 400, 600, 800, 1000, 1500)

    private const val RECENT_MS = 600_000L
}
