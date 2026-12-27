package org.visadahyu.datapavan.network

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future

/**
 * A command of the A40 real-apps lab to the debug builds' dump (scripts/real-apps/FORMAT.md, section 2): one a call,
 * its arguments the words after it to the end, as [LabCommands.parse] reads them. Nothing here runs: the service does,
 * in its dump's debug branch only.
 */
internal sealed interface LabCommand {
    /**
     * `lab-trace start [CAPACITY]|stop|drain|status`: the engine's burst trace ([LabTrace]);
     * `lab-packets start UID[,UID...] [CAPACITY]|stop|drain|status`: its packet trace, for the shapes lab (F2), of the apps
     * its start names alone ([uids]), which it refuses to start without; `poll N` is [TracePoll].
     */
    data class Trace(
        val action: Action,
        val capacity: Int = LabCommands.DEFAULT_CAPACITY,
        val of: Of = Of.BURSTS,
        val uids: List<Int> = emptyList(),
    ) : LabCommand {
        /** The code the library takes. */
        val code: Int get() = of.codes + action.code

        /** What is asked of a trace, with its code for the burst trace. */
        enum class Action(val code: Int) { STATUS(0), START(1), STOP(2), DRAIN(3) }

        /**
         * Which trace: the dump's [word] for it, what the library adds to an action's code ([codes]), the start of its
         * files' names ([files]), its files' [magic] and bytes, of a [header] and of a [record], and those of its [status].
         */
        enum class Of(
            val word: String,
            val codes: Int,
            val files: String,
            val magic: String,
            val header: Int,
            val record: Int,
            val status: Int,
        ) {
            BURSTS("lab-trace", 0, "trace", "DPLT", 32, 20, 16),
            PACKETS("lab-packets", 4, "packets", "DPSH", 40, 36, 20),
        }
    }

    /** `lab-trace poll N` or `lab-packets poll N`: whether drain N's file is written ([LabJobs]). */
    data class TracePoll(val n: Int, val of: Trace.Of = Trace.Of.BURSTS) : LabCommand

    /** `log-json FROM_MS TO_MS`: the log's records whose span overlaps the window, to a file. */
    data class LogJson(val from: Long, val to: Long) : LabCommand

    /** `log-json-poll N`: whether export N is written ([LabJobs]). */
    data class LogJsonPoll(val n: Int) : LabCommand

    /** `blocking-switch on|off`: tracker blocking on or off, as `blocking-set` but as a job that the dump does not wait for. */
    data class Switch(val on: Boolean) : LabCommand

    /** `blocking-poll N`: whether the lab's blocking job N is done, and its lines ([LabJobs]). */
    data class BlockingPoll(val n: Int) : LabCommand

    /** `blocking-allow-app PACKAGE`: "Allow trackers in this app" for its hour. */
    data class AllowApp(val packageName: String) : LabCommand

    /** `blocking-block-app PACKAGE`: its undo, "Block trackers again". */
    data class BlockApp(val packageName: String) : LabCommand

    /** `blocking-allow-entries PACKAGE HOST…`: rows allowed in the app until blocked again. */
    data class AllowEntries(val packageName: String, val hosts: List<String>) : LabCommand

    /** `blocking-block-entries PACKAGE HOST…`: those rows blocked in the app again. */
    data class BlockEntries(val packageName: String, val hosts: List<String>) : LabCommand

    /** `blocking-force HOST…`: the rows blocked as `block` rows, in memory only (the forced arm, audit B1). */
    data class Force(val hosts: List<String>) : LabCommand

    /** `blocking-force-clear`: no row forced any more. */
    data object ForceClear : LabCommand

    /**
     * `lab-kept`: what the engine's own rule stated of the apps that kept a connection open, a reading each five minutes
     * (lab/own-connection; core/net/src/engine/standing.rs); and, on lines that begin with `sends`, of those that kept sending
     * (core/net/src/engine/sending.rs; `Counts::lab_sends` says what a line holds).
     */
    data object Kept : LabCommand

    /** `lab-state`: what the lab's runner checks that the dump's other lines do not say. */
    data object State : LabCommand

    /** A lab command whose arguments are not its own: the [line] that says what it takes. */
    data class Usage(val line: String) : LabCommand

    /** Whether it is one of tracker blocking's, which the dump runs among its blocking lines. */
    val blocking: Boolean
        get() = this is Switch || this is AllowApp || this is BlockApp || this is AllowEntries || this is BlockEntries ||
            this is Force || this == ForceClear || this is BlockingPoll
}

/** The reading of the lab's commands and of what the engine's trace gives back, as pure functions for the JVM tests. */
internal object LabCommands {
    /** A trace's capacity in events or packets when its `start` names none, and the most it takes (the engine's bounds). */
    const val DEFAULT_CAPACITY = 262_144
    const val MAX_CAPACITY = 1_048_576

    /** The most apps the packet trace is started of (the engine's bound), and what an app's UID is, in each user's hundred thousand. */
    const val MAX_UIDS = 16
    private const val USER_UIDS = 100_000
    private val APP_UIDS = 10_000..19_999

    /** The longest window `log-json` reads: the log keeps 30 days at most, and a window may start in a day before. */
    const val MAX_WINDOW_MS = 31L * 24 * 60 * 60 * 1000

    /** The folder of the lab's files in the app's no-backup files. */
    val FOLDER = org.visadahyu.datapavan.safety.Stores.NETWORK_LAB.name

    /** The largest number of a lab file or job, as [next] gives them (nine digits). */
    const val MAX_NUMBER = 999_999_999

    private const val LOG_JSON = "log-json"
    private const val LOG_JSON_POLL = "log-json-poll"
    private const val SWITCH = "blocking-switch"
    private const val BLOCKING_POLL = "blocking-poll"
    private const val ALLOW_APP = "blocking-allow-app"
    private const val BLOCK_APP = "blocking-block-app"
    private const val ALLOW_ENTRIES = "blocking-allow-entries"
    private const val BLOCK_ENTRIES = "blocking-block-entries"
    private const val FORCE = "blocking-force"
    private const val FORCE_CLEAR = "blocking-force-clear"
    private const val STATE = "lab-state"
    private const val KEPT = "lab-kept"

    /** The code the library takes for [LabCommand.Kept]. */
    const val KEPT_CODE = 8
    private val TRACES = LabCommand.Trace.Of.entries.associateBy { it.word }
    private val NAMES = TRACES.keys + setOf(
        LOG_JSON, LOG_JSON_POLL, SWITCH, BLOCKING_POLL, ALLOW_APP, BLOCK_APP, ALLOW_ENTRIES, BLOCK_ENTRIES, FORCE,
        FORCE_CLEAR, STATE, KEPT,
    )

    /** A Java package name, as Android's are: two parts or more, each a letter and then letters, digits or `_`. */
    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /**
     * The lab command in [args], the dump's words: the first word that names one, with every word after it as its
     * arguments; null where none is named. Arguments that are not the command's give its [LabCommand.Usage].
     */
    fun parse(args: List<String>): LabCommand? {
        val at = args.indexOfFirst { it in NAMES }
        if (at < 0) return null
        val name = args[at]
        val words = args.subList(at + 1, args.size)
        val usage = LabCommand.Usage("lab-usage $name ${usage(name)}")
        return when (name) {
            in TRACES -> trace(words, TRACES.getValue(name))
            LOG_JSON -> logJson(words)
            LOG_JSON_POLL -> number(words)?.let { LabCommand.LogJsonPoll(it) }
            SWITCH -> words.singleOrNull()?.takeIf { it == "on" || it == "off" }?.let { LabCommand.Switch(it == "on") }
            BLOCKING_POLL -> number(words)?.let { LabCommand.BlockingPoll(it) }
            ALLOW_APP, BLOCK_APP -> words.singleOrNull()?.takeIf { PACKAGE.matches(it) }
                ?.let { if (name == ALLOW_APP) LabCommand.AllowApp(it) else LabCommand.BlockApp(it) }
            ALLOW_ENTRIES, BLOCK_ENTRIES -> words.firstOrNull()?.takeIf { PACKAGE.matches(it) && words.size > 1 }?.let {
                val hosts = words.drop(1).distinct()
                if (name == ALLOW_ENTRIES) LabCommand.AllowEntries(it, hosts) else LabCommand.BlockEntries(it, hosts)
            }
            FORCE -> words.takeIf { it.isNotEmpty() }?.let { LabCommand.Force(it.distinct()) }
            FORCE_CLEAR -> LabCommand.ForceClear.takeIf { words.isEmpty() }
            STATE -> LabCommand.State.takeIf { words.isEmpty() }
            KEPT -> LabCommand.Kept.takeIf { words.isEmpty() }
            else -> null
        } ?: usage
    }

    /** The one word of [words] as a lab file's or job's number, 1 to [MAX_NUMBER]; null where it is not one. */
    private fun number(words: List<String>): Int? =
        words.singleOrNull()?.takeIf { it.length <= 9 && it.all(Char::isDigit) }?.toInt()?.takeIf { it in 1..MAX_NUMBER }

    private fun trace(words: List<String>, of: LabCommand.Trace.Of): LabCommand? {
        if (words.firstOrNull() == "poll") return number(words.drop(1))?.let { LabCommand.TracePoll(it, of) }
        val action = LabCommand.Trace.Action.entries.firstOrNull { it.name.lowercase() == words.firstOrNull() } ?: return null
        if (of == LabCommand.Trace.Of.PACKETS && action == LabCommand.Trace.Action.START) {
            val uids = words.getOrNull(1)?.let(::uids) ?: return null
            val capacity = if (words.size == 2) DEFAULT_CAPACITY else words.drop(2).singleOrNull()?.toIntOrNull()
            return capacity?.takeIf { it in 1..MAX_CAPACITY }?.let { LabCommand.Trace(action, it, of, uids) }
        }
        return when {
            words.size == 1 -> LabCommand.Trace(action, of = of)
            action == LabCommand.Trace.Action.START && words.size == 2 ->
                words[1].toIntOrNull()?.takeIf { it in 1..MAX_CAPACITY }?.let { LabCommand.Trace(action, it, of) }
            else -> null
        }
    }

    /**
     * The apps' UIDs in [word], `UID[,UID...]`, each once; null where one is no app's, as a capacity in its place, or where
     * there are more than [MAX_UIDS].
     */
    private fun uids(word: String): List<Int>? {
        val uids = word.split(',').map { it.toIntOrNull()?.takeIf { uid -> uid > 0 && uid % USER_UIDS in APP_UIDS } ?: return null }
        return uids.distinct().takeIf { it.size <= MAX_UIDS }
    }

    private fun logJson(words: List<String>): LabCommand? {
        if (words.size != 2) return null
        val from = words[0].toLongOrNull() ?: return null
        val to = words[1].toLongOrNull() ?: return null
        return LabCommand.LogJson(from, to).takeIf { from in 0..to && to - from <= MAX_WINDOW_MS }
    }

    private fun usage(name: String): String = when (name) {
        LabCommand.Trace.Of.PACKETS.word -> "start UID[,UID...] [CAPACITY 1-$MAX_CAPACITY]|stop|drain|status|poll N"
        in TRACES -> "start [CAPACITY 1-$MAX_CAPACITY]|stop|drain|status|poll N"
        LOG_JSON -> "FROM_MS TO_MS (at most 31 days)"
        LOG_JSON_POLL, BLOCKING_POLL -> "N"
        SWITCH -> "on|off"
        ALLOW_APP, BLOCK_APP -> "PACKAGE"
        ALLOW_ENTRIES, BLOCK_ENTRIES -> "PACKAGE HOST..."
        FORCE -> "HOST..."
        else -> "(no arguments)"
    }

    /**
     * A trace's state as the library gives it: on, fill, capacity and epoch, each a u32, little-endian, 16 bytes; and of the
     * packet trace, 20 bytes, how many packets were not of its apps ([others], null of the burst trace).
     */
    data class TraceStatus(val on: Boolean, val fill: Long, val capacity: Long, val epoch: Long, val others: Long? = null)

    /** The [TraceStatus] of the trace [of] in [bytes], or null where they are not one. */
    fun status(bytes: ByteArray, of: LabCommand.Trace.Of = LabCommand.Trace.Of.BURSTS): TraceStatus? {
        if (bytes.size != of.status) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val words = LongArray(bytes.size / 4) { buffer.int.toLong() and 0xffffffffL }
        return TraceStatus(words[0] == 1L, words[1], words[2], words[3], words.getOrNull(4))
    }

    /**
     * The events, or packets, and those dropped that a drain's [file] of the trace [of] says, which both formats hold at
     * the same places, or null where it is not that trace's file.
     */
    fun drained(file: ByteArray, of: LabCommand.Trace.Of = LabCommand.Trace.Of.BURSTS): Pair<Long, Long>? {
        if (file.size < of.header || !file.copyOfRange(0, 4).contentEquals(of.magic.toByteArray(Charsets.US_ASCII))) return null
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val events = buffer.getInt(28).toLong() and 0xffffffffL
        if (file.size.toLong() != of.header + of.record * events) return null
        return events to (buffer.getInt(24).toLong() and 0xffffffffL)
    }

    /**
     * The number of the next file `PREFIX-N.SUFFIX` in a folder that holds [names], the last given in this process
     * being [last]: one more than both, so that it never takes the name of a file the runner has not pulled yet, even
     * after the process started again.
     */
    fun next(names: Collection<String>, prefix: String, suffix: String, last: Int): Int {
        val pattern = Regex(Regex.escape("$prefix-") + "(\\d{1,9})" + Regex.escape(suffix) + "(\\.part)?")
        val most = names.mapNotNull { pattern.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return maxOf(most, last) + 1
    }
}

/**
 * The lab's commands that take longer than a dump may: dumpsys cuts `dumpsys activity service`'s dump after 5 s
 * (ActivityManager reads the app's answer through a TransferPipe, whose default timeout that is), so the dump starts
 * each as a job on a worker and answers at once, and a poll gives the job's lines once it is done (the lab's review,
 * R9). Jobs are kept by kind and number, the last [KEEP] of each kind, so that a poll repeated after a cut dump gets the
 * same answer; a job this process does not know (it started again since, or it was never started) is [Polled.Lost].
 */
internal class LabJobs {
    /** What a poll finds. */
    sealed interface Polled {
        /** The job is done: the lines it gives. */
        data class Done(val lines: List<String>) : Polled

        /** The job still runs. */
        data object Running : Polled

        /** No such job in this process. */
        data object Lost : Polled
    }

    private class Job(val future: Future<List<String>>, val failed: List<String>)

    private val jobs = HashMap<String, LinkedHashMap<Int, Job>>()

    /** Keeps [future] as job [n] of [kind], whose lines are [failed] if it throws or is cancelled. */
    @Synchronized
    fun add(kind: String, n: Int, future: Future<List<String>>, failed: List<String>) {
        val kept = jobs.getOrPut(kind) { LinkedHashMap() }
        kept.remove(n)
        kept[n] = Job(future, failed)
        while (kept.size > KEEP) kept.remove(kept.keys.first())
    }

    /** What job [n] of [kind] is now ([Polled]). */
    @Synchronized
    fun poll(kind: String, n: Int): Polled {
        val job = jobs[kind]?.get(n) ?: return Polled.Lost
        if (!job.future.isDone) return Polled.Running
        return Polled.Done(
            try {
                job.future.get()
            } catch (e: ExecutionException) {
                job.failed
            } catch (e: CancellationException) {
                job.failed
            },
        )
    }

    companion object {
        /** How many jobs of each kind are remembered. */
        const val KEEP = 64
    }
}
