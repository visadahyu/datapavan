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
        val line = "lab-usage lab-trace start [CAPACITY 1-1048576]|stop|drain|status|poll N"
        for (wrong in listOf("lab-trace", "lab-trace begin", "lab-trace start 0", "lab-trace start 1048577", "lab-trace start x", "lab-trace stop 5", "lab-trace START", "lab-trace poll", "lab-trace poll 0", "lab-trace poll 1000000000", "lab-trace poll -1", "lab-trace poll 3 4")) {
            assertEquals(wrong, line, usage(wrong))
        }
    }

    /** `lab-packets`: the packet trace's commands, the burst trace's words with codes of their own after its. */
    @Test
    fun readsThePacketTracesCommands() {
        val packets = LabCommand.Trace.Of.PACKETS
        assertEquals(LabCommand.TracePoll(3, packets), parse("lab-packets poll 3"))
        val codes = { word: String, start: String ->
            listOf("status", start, "stop", "drain").map { (parse("$word $it") as LabCommand.Trace).code }
        }
        assertEquals(listOf(0, 1, 2, 3), codes("lab-trace", "start"))
        assertEquals(listOf(4, 5, 6, 7), codes("lab-packets", "start 10123"))
        assertEquals(false, parse("lab-packets drain")?.blocking)
        for (wrong in listOf("lab-packets", "lab-packets stop 5", "lab-packets poll 0")) assertEquals(wrong, PACKETS_USAGE, usage(wrong))
    }

    /** The packet trace starts of the apps named, and of none it does not start: a capacity alone is no app. */
    @Test
    fun startsThePacketTraceOfNamedAppsAlone() {
        val start = { capacity: Int, uids: List<Int> -> LabCommand.Trace(Action.START, capacity, LabCommand.Trace.Of.PACKETS, uids) }
        assertEquals(start(262_144, listOf(10_123)), parse("lab-packets start 10123"))
        assertEquals(start(1_000, listOf(10_123, 1_010_124)), parse("lab-packets start 10123,1010124,10123 1000"))
        assertEquals(start(1_048_576, listOf(10_000, 19_999)), parse("lab-packets start 10000,19999 1048576"))
        val most = (1..16).joinToString(",") { "${10_000 + it}" }
        assertEquals(16, (parse("lab-packets start $most") as LabCommand.Trace).uids.size)
        val refused = listOf(
            "", " 262144", " 1048576", " 1000", " 0", " -1", " 9999", " 20000", " 99123", " 10123,", " ,10123", " 10123,1000",
            " 10123,x", " 10123 0", " 10123 1048577", " 10123 x", " 10123 1000 5", " 10123 10124 1000", " $most,10200",
        )
        for (wrong in refused) assertEquals(wrong, PACKETS_USAGE, usage("lab-packets start$wrong"))
        assertEquals(emptyList<Int>(), (parse("lab-trace start 1000") as LabCommand.Trace).uids)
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
        assertEquals(LabCommand.Kept, parse("lab-kept"))
        assertEquals(LabCommand.Usage("lab-usage lab-kept (no arguments)"), parse("lab-kept now"))
        assertEquals("lab-usage blocking-force HOST...", usage("blocking-force"))
        assertEquals("lab-usage blocking-force-clear (no arguments)", usage("blocking-force-clear now"))
        assertEquals("lab-usage lab-state (no arguments)", usage("lab-state trace"))
        val blocking = listOf(
            "blocking-allow-app a.b", "blocking-block-app a.b", "blocking-allow-entries a.b c.d", "blocking-block-entries a.b c.d",
            "blocking-force c.d", "blocking-force-clear", "blocking-switch on", "blocking-poll 3",
        )
        for (line in blocking) assertEquals(line, true, parse(line)?.blocking)
        for (line in listOf("lab-trace drain", "lab-trace poll 2", "log-json 1 2", "log-json-poll 2", "lab-state", "blocking-force")) {
            assertEquals(line, false, parse(line)?.blocking)
        }
    }

    /** The polls of the jobs that outlast a dump, and blocking switched as a job: a number from 1 to nine digits. */
    @Test
    fun readsThePollsAndTheSwitch() {
        assertEquals(LabCommand.TracePoll(7), parse("lab-trace poll 7"))
        assertEquals(LabCommand.LogJsonPoll(999_999_999), parse("log-json-poll 999999999"))
        assertEquals(LabCommand.BlockingPoll(1), parse("blocking-poll 1"))
        assertEquals(LabCommand.Switch(true), parse("blocking-switch on"))
        assertEquals(LabCommand.Switch(false), parse("blocking-switch off"))
        for (wrong in listOf("log-json-poll", "log-json-poll 0", "log-json-poll x", "log-json-poll 1 2", "log-json-poll 0001000000000")) {
            assertEquals(wrong, "lab-usage log-json-poll N", usage(wrong))
        }
        assertEquals("lab-usage blocking-poll N", usage("blocking-poll -3"))
        assertEquals("lab-usage blocking-switch on|off", usage("blocking-switch"))
        assertEquals("lab-usage blocking-switch on|off", usage("blocking-switch yes"))
    }

    /** A job is running until done, then gives its lines, the same at every poll; a failed one its failure; an unknown or forgotten one is lost. */
    @Test
    fun keepsTheJobsByKindAndNumber() {
        val jobs = LabJobs()
        val running = java.util.concurrent.CompletableFuture<List<String>>()
        jobs.add("log", 3, running, listOf("log-json-failed 3"))
        assertEquals(LabJobs.Polled.Running, jobs.poll("log", 3))
        assertEquals(LabJobs.Polled.Lost, jobs.poll("trace", 3))
        assertEquals(LabJobs.Polled.Lost, jobs.poll("log", 4))
        running.complete(listOf("log-json-locked 20420", "log-json 3 12"))
        val done = LabJobs.Polled.Done(listOf("log-json-locked 20420", "log-json 3 12"))
        assertEquals(done, jobs.poll("log", 3))
        assertEquals(done, jobs.poll("log", 3))
        jobs.add("log", 4, java.util.concurrent.CompletableFuture.failedFuture(IllegalStateException()), listOf("log-json-failed 4"))
        assertEquals(LabJobs.Polled.Done(listOf("log-json-failed 4")), jobs.poll("log", 4))
        val cancelled = java.util.concurrent.CompletableFuture<List<String>>().also { it.cancel(false) }
        jobs.add("blocking", 1, cancelled, listOf("blocking-failed"))
        assertEquals(LabJobs.Polled.Done(listOf("blocking-failed")), jobs.poll("blocking", 1))
        for (n in 10 until 10 + LabJobs.KEEP) {
            jobs.add("log", n, java.util.concurrent.CompletableFuture.completedFuture(listOf("log-json $n 0")), emptyList())
        }
        assertEquals(LabJobs.Polled.Lost, jobs.poll("log", 3))
        assertEquals(LabJobs.Polled.Done(listOf("log-json 10 0")), jobs.poll("log", 10))
    }

    /** The trace's status and a drain's header as the library gives them, and nothing else read as them. */
    @Test
    fun readsTheTracesAnswers() {
        val status = byteArrayOf(1, 0, 0, 0, 2, 0, 0, 0, 0, 0, 4, 0, -1, -1, -1, -1)
        assertEquals(LabCommands.TraceStatus(true, 2, 262_144, 0xffffffffL), LabCommands.status(status))
        assertNull(LabCommands.status(ByteArray(15)))
        // The packet trace's has the packets of other apps after them; neither is read as the other's.
        val packetStatus = status + byteArrayOf(7, 1, 0, 0)
        val ofPackets = LabCommand.Trace.Of.PACKETS
        assertEquals(LabCommands.TraceStatus(true, 2, 262_144, 0xffffffffL, 263), LabCommands.status(packetStatus, ofPackets))
        assertNull(LabCommands.status(packetStatus))
        assertNull(LabCommands.status(status, ofPackets))
        val header = ByteArray(32).also {
            "DPLT".toByteArray().copyInto(it)
            it[24] = 7
            it[28] = 2
        }
        assertEquals(2L to 7L, LabCommands.drained(header + ByteArray(40)))
        assertNull(LabCommands.drained(header + ByteArray(39)))
        assertNull(LabCommands.drained(ByteArray(72)))
        assertNull(LabCommands.drained(ByteArray(0)))
        // The packet trace's: a header of 40 bytes and records of 36; neither trace's file is read as the other's.
        val packets = LabCommand.Trace.Of.PACKETS
        val other = "DPSH".toByteArray() + header.copyOfRange(4, 32) + ByteArray(8)
        assertEquals(2L to 7L, LabCommands.drained(other + ByteArray(72), packets))
        assertNull(LabCommands.drained(other + ByteArray(71), packets))
        assertNull(LabCommands.drained(other.copyOf(39), packets))
        assertNull(LabCommands.drained(ByteArray(0), packets))
        assertNull(LabCommands.drained(other + ByteArray(72)))
        assertNull(LabCommands.drained(header + ByteArray(40), packets))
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

    private companion object {
        const val PACKETS_USAGE = "lab-usage lab-packets start UID[,UID...] [CAPACITY 1-1048576]|stop|drain|status|poll N"
    }
}
