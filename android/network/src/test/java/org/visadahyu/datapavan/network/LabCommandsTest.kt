package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.network.LabCommand.Trace.Action

/** The A40 real-apps lab's commands to the debug dump, as scripts/real-apps/FORMAT.md, section 2, writes them. */
class LabCommandsTest {
    private fun parse(line: String) = LabCommands.parse(line.split(' ').filter { it.isNotEmpty() })

    private fun usage(line: String) = (parse(line) as? LabCommand.Usage)?.line

    /** No lab command in the words: none, so that the dump's other commands go on as before. */
    @Test
    fun wordsWithoutALabCommandAreNone() {
        assertNull(parse(""))
        assertNull(parse("log-flush"))
        assertNull(parse("blocking-set on"))
        assertNull(parse("lab-traces start"))
    }

    /** `lab-trace start [CAPACITY]|stop|drain|status`, the capacity from 1 to the engine's bound. */
    @Test
    fun readsTheTracesCommands() {
        assertEquals(LabCommand.Trace(Action.START, 262_144), parse("lab-trace start"))
        assertEquals(LabCommand.Trace(Action.START, 1_000), parse("lab-trace start 1000"))
        assertEquals(LabCommand.Trace(Action.START, 1_048_576), parse("lab-trace start 1048576"))
        assertEquals(LabCommand.Trace(Action.STOP), parse("lab-trace stop"))
        assertEquals(LabCommand.Trace(Action.DRAIN), parse("lab-trace drain"))
        assertEquals(LabCommand.Trace(Action.STATUS), parse("lab-trace status"))
        // The words after the command are its arguments, whatever came before it.
        assertEquals(LabCommand.Trace(Action.DRAIN), parse("x lab-trace drain"))
        assertEquals(listOf(0, 1, 2, 3), listOf(Action.STATUS, Action.START, Action.STOP, Action.DRAIN).map { it.code })
        val line = "lab-usage lab-trace start [CAPACITY 1-1048576]|stop|drain|status"
        for (wrong in listOf("lab-trace", "lab-trace begin", "lab-trace start 0", "lab-trace start 1048577", "lab-trace start x", "lab-trace stop 5", "lab-trace START")) {
            assertEquals(wrong, line, usage(wrong))
        }
    }

    /** `log-json FROM_MS TO_MS`: two times in order, at most 31 days apart. */
    @Test
    fun readsTheLogsWindow() {
        assertEquals(LabCommand.LogJson(1_794_873_600_000, 1_794_877_200_000), parse("log-json 1794873600000 1794877200000"))
        assertEquals(LabCommand.LogJson(5, 5), parse("log-json 5 5"))
        assertEquals(LabCommand.LogJson(0, LabCommands.MAX_WINDOW_MS), parse("log-json 0 ${LabCommands.MAX_WINDOW_MS}"))
        for (wrong in listOf("log-json", "log-json 5", "log-json 6 5", "log-json -1 5", "log-json a b", "log-json 1 2 3", "log-json 0 ${LabCommands.MAX_WINDOW_MS + 1}")) {
            assertEquals(wrong, "lab-usage log-json FROM_MS TO_MS (at most 31 days)", usage(wrong))
        }
    }

    /** The allowances as "Now" makes them: one package, or a package and its rows, hosts once each. */
    @Test
    fun readsTheAllowances() {
        assertEquals(LabCommand.AllowApp("org.example.app"), parse("blocking-allow-app org.example.app"))
        assertEquals(LabCommand.BlockApp("org.example.app"), parse("blocking-block-app org.example.app"))
        assertEquals(
            LabCommand.AllowEntries("org.example.app", listOf("app-measurement.com", "graph.facebook.com")),
            parse("blocking-allow-entries org.example.app app-measurement.com graph.facebook.com app-measurement.com"),
        )
        assertEquals(LabCommand.BlockEntries("org.example.app", listOf("app-measurement.com")), parse("blocking-block-entries org.example.app app-measurement.com"))
        assertEquals("lab-usage blocking-allow-app PACKAGE", usage("blocking-allow-app"))
        assertEquals("lab-usage blocking-allow-app PACKAGE", usage("blocking-allow-app org.example.app more"))
        assertEquals("lab-usage blocking-block-app PACKAGE", usage("blocking-block-app notapackage"))
        assertEquals("lab-usage blocking-allow-entries PACKAGE HOST...", usage("blocking-allow-entries org.example.app"))
        assertEquals("lab-usage blocking-block-entries PACKAGE HOST...", usage("blocking-block-entries 1org.example x.example.com"))
    }

    /** The forced arm and its end, and the lab's state; which of them run among the blocking lines. */
    @Test
    fun readsTheForcedArmAndTheState() {
        assertEquals(LabCommand.Force(listOf("firebaseinstallations.googleapis.com", "graph.facebook.com")), parse("blocking-force firebaseinstallations.googleapis.com graph.facebook.com"))
        assertEquals(LabCommand.ForceClear, parse("blocking-force-clear"))
        assertEquals(LabCommand.State, parse("lab-state"))
        assertEquals("lab-usage blocking-force HOST...", usage("blocking-force"))
        assertEquals("lab-usage blocking-force-clear (no arguments)", usage("blocking-force-clear now"))
        assertEquals("lab-usage lab-state (no arguments)", usage("lab-state trace"))
        val blocking = listOf(
            "blocking-allow-app a.b", "blocking-block-app a.b", "blocking-allow-entries a.b c.d", "blocking-block-entries a.b c.d",
            "blocking-force c.d", "blocking-force-clear",
        )
        for (line in blocking) assertEquals(line, true, parse(line)?.blocking)
        for (line in listOf("lab-trace drain", "log-json 1 2", "lab-state", "blocking-force")) assertEquals(line, false, parse(line)?.blocking)
    }

    /** The trace's status and a drain's header as the library gives them, and nothing else read as them. */
    @Test
    fun readsTheTracesAnswers() {
        val status = byteArrayOf(1, 0, 0, 0, 2, 0, 0, 0, 0, 0, 4, 0, -1, -1, -1, -1)
        assertEquals(LabCommands.TraceStatus(true, 2, 262_144, 0xffffffffL), LabCommands.status(status))
        assertNull(LabCommands.status(ByteArray(15)))
        val header = ByteArray(32).also {
            "DPLT".toByteArray().copyInto(it)
            it[24] = 7
            it[28] = 2
        }
        assertEquals(2L to 7L, LabCommands.drained(header + ByteArray(40)))
        assertNull(LabCommands.drained(header + ByteArray(39)))
        assertNull(LabCommands.drained(ByteArray(72)))
        assertNull(LabCommands.drained(ByteArray(0)))
    }

    /** A lab file's number is one more than any in the folder, its unfinished one included, and than the last given. */
    @Test
    fun numbersTheLabsFilesOnward() {
        assertEquals(1, LabCommands.next(emptyList(), "trace", ".bin", 0))
        assertEquals(4, LabCommands.next(listOf("trace-3.bin", "trace-1.bin", "log-9.jsonl"), "trace", ".bin", 0))
        assertEquals(10, LabCommands.next(listOf("log-9.jsonl.part", "trace-3.bin"), "log", ".jsonl", 2))
        assertEquals(6, LabCommands.next(listOf("trace-3.bin"), "trace", ".bin", 5))
        assertEquals(1, LabCommands.next(listOf("trace-x.bin", "trace-3.binx", "xtrace-3.bin"), "trace", ".bin", 0))
    }

    /** Without the engine's library, as in these tests, the trace answers nothing: the dump prints `lab-trace absent`. */
    @Test
    fun withoutTheLibraryTheTraceIsAbsent() {
        assertNull(LabTrace.call(LabCommand.Trace.Action.STATUS.code))
    }
}
