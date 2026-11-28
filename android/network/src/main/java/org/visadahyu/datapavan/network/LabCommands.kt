package org.visadahyu.datapavan.network

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A command of the A40 real-apps lab to the debug builds' dump (scripts/real-apps/FORMAT.md, section 2): one a call,
 * its arguments the words after it to the end, as [LabCommands.parse] reads them. Nothing here runs: the service does,
 * in its dump's debug branch only.
 */
internal sealed interface LabCommand {
    /** `lab-trace start [CAPACITY]|stop|drain|status`: the engine's burst trace ([LabTrace]). */
    data class Trace(val action: Action, val capacity: Int = LabCommands.DEFAULT_CAPACITY) : LabCommand {
        /** What is asked of the trace, with the code the library takes. */
        enum class Action(val code: Int) { STATUS(0), START(1), STOP(2), DRAIN(3) }
    }

    /** `log-json FROM_MS TO_MS`: the log's records whose span overlaps the window, to a file. */
    data class LogJson(val from: Long, val to: Long) : LabCommand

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

    /** `lab-state`: what the lab's runner checks that the dump's other lines do not say. */
    data object State : LabCommand

    /** A lab command whose arguments are not its own: the [line] that says what it takes. */
    data class Usage(val line: String) : LabCommand

    /** Whether it is one of tracker blocking's, which the dump runs among its blocking lines. */
    val blocking: Boolean
        get() = this is AllowApp || this is BlockApp || this is AllowEntries || this is BlockEntries || this is Force || this == ForceClear
}

/** The reading of the lab's commands and of what the engine's trace gives back, as pure functions for the JVM tests. */
internal object LabCommands {
    /** The trace's capacity in events when `lab-trace start` names none, and the most it takes (the engine's bounds). */
    const val DEFAULT_CAPACITY = 262_144
    const val MAX_CAPACITY = 1_048_576

    /** The longest window `log-json` reads: the log keeps 30 days at most, and a window may start in a day before. */
    const val MAX_WINDOW_MS = 31L * 24 * 60 * 60 * 1000

    /** The folder of the lab's files in the app's no-backup files. */
    const val FOLDER = "lab"

    private const val TRACE = "lab-trace"
    private const val LOG_JSON = "log-json"
    private const val ALLOW_APP = "blocking-allow-app"
    private const val BLOCK_APP = "blocking-block-app"
    private const val ALLOW_ENTRIES = "blocking-allow-entries"
    private const val BLOCK_ENTRIES = "blocking-block-entries"
    private const val FORCE = "blocking-force"
    private const val FORCE_CLEAR = "blocking-force-clear"
    private const val STATE = "lab-state"
    private val NAMES = setOf(TRACE, LOG_JSON, ALLOW_APP, BLOCK_APP, ALLOW_ENTRIES, BLOCK_ENTRIES, FORCE, FORCE_CLEAR, STATE)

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
            TRACE -> trace(words)
            LOG_JSON -> logJson(words)
            ALLOW_APP, BLOCK_APP -> words.singleOrNull()?.takeIf { PACKAGE.matches(it) }
                ?.let { if (name == ALLOW_APP) LabCommand.AllowApp(it) else LabCommand.BlockApp(it) }
            ALLOW_ENTRIES, BLOCK_ENTRIES -> words.firstOrNull()?.takeIf { PACKAGE.matches(it) && words.size > 1 }?.let {
                val hosts = words.drop(1).distinct()
                if (name == ALLOW_ENTRIES) LabCommand.AllowEntries(it, hosts) else LabCommand.BlockEntries(it, hosts)
            }
            FORCE -> words.takeIf { it.isNotEmpty() }?.let { LabCommand.Force(it.distinct()) }
            FORCE_CLEAR -> LabCommand.ForceClear.takeIf { words.isEmpty() }
            STATE -> LabCommand.State.takeIf { words.isEmpty() }
            else -> null
        } ?: usage
    }

    private fun trace(words: List<String>): LabCommand? {
        val action = LabCommand.Trace.Action.entries.firstOrNull { it.name.lowercase() == words.firstOrNull() } ?: return null
        return when {
            words.size == 1 -> LabCommand.Trace(action)
            action == LabCommand.Trace.Action.START && words.size == 2 ->
                words[1].toIntOrNull()?.takeIf { it in 1..MAX_CAPACITY }?.let { LabCommand.Trace(action, it) }
            else -> null
        }
    }

    private fun logJson(words: List<String>): LabCommand? {
        if (words.size != 2) return null
        val from = words[0].toLongOrNull() ?: return null
        val to = words[1].toLongOrNull() ?: return null
        return LabCommand.LogJson(from, to).takeIf { from in 0..to && to - from <= MAX_WINDOW_MS }
    }

    private fun usage(name: String): String = when (name) {
        TRACE -> "start [CAPACITY 1-$MAX_CAPACITY]|stop|drain|status"
        LOG_JSON -> "FROM_MS TO_MS (at most 31 days)"
        ALLOW_APP, BLOCK_APP -> "PACKAGE"
        ALLOW_ENTRIES, BLOCK_ENTRIES -> "PACKAGE HOST..."
        FORCE -> "HOST..."
        else -> "(no arguments)"
    }

    /** The trace's state as the library gives it: 16 bytes, on, fill, capacity and epoch, each a u32, little-endian. */
    data class TraceStatus(val on: Boolean, val fill: Long, val capacity: Long, val epoch: Long)

    /** The [TraceStatus] in [bytes], or null where they are not one. */
    fun status(bytes: ByteArray): TraceStatus? {
        if (bytes.size != 16) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val words = LongArray(4) { buffer.int.toLong() and 0xffffffffL }
        return TraceStatus(words[0] == 1L, words[1], words[2], words[3])
    }

    /** The events and the events dropped that a drain's [file] says, or null where it is not the lab's file. */
    fun drained(file: ByteArray): Pair<Long, Long>? {
        if (file.size < HEADER || !file.copyOfRange(0, 4).contentEquals(MAGIC)) return null
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val events = buffer.getInt(28).toLong() and 0xffffffffL
        if (file.size.toLong() != HEADER + RECORD * events) return null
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

    private const val HEADER = 32
    private const val RECORD = 20
    private val MAGIC = "DPLT".toByteArray(Charsets.US_ASCII)
}
