package org.visadahyu.datapavan.network.blocking

import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The A40 real-apps lab's forced arm (its plan's audit, B1): in a debug build a forced `keep` or `code` row becomes a
 * `block` row with no condition, in the bytes both parsers read, and nothing else changes; a release build forces
 * nothing. The fixture's rewrite is the file the engine's test reads too (core/net/src/engine/labtrace.rs,
 * `the_forced_table_reads_in_the_engine`), so the two sides read the same bytes.
 */
class LabForceTest {
    private val table = File("../../core/net/testdata/lab-force/table.tsv").readBytes()
    private val forced = File("../../core/net/testdata/lab-force/forced.tsv").readBytes()
    private val keep = "config.lab.example"
    private val code = "graph.lab.example"

    @After
    fun clear() = LabForce.clear()

    private val debug = LabRow.ROW.isNotEmpty()

    /** A `keep` and a `code` row forced: both `block` with condition `-`, byte for byte the fixture the engine reads. */
    @Test
    fun aForcedKeepAndCodeRowBecomeBlockRows() {
        LabForce.force(listOf(keep, code))
        val rewritten = LabForce.rewrite(table)
        if (!debug) {
            assertSame(table, rewritten)
            assertEquals(emptySet<String>(), LabForce.hosts)
            return
        }
        assertEquals(setOf(keep, code), LabForce.hosts)
        assertArrayEquals(forced, rewritten)
        val before = checkNotNull(BlockingTable.parse(String(table)))
        val after = checkNotNull(BlockingTable.parse(String(rewritten)))
        assertEquals(BlockingTable.Grade.KEEP, before.row(keep)?.grade)
        assertEquals(BlockingTable.Grade.CODE, before.row(code)?.grade)
        for (host in listOf(keep, code)) {
            assertEquals(BlockingTable.Grade.BLOCK, after.row(host)?.grade)
            assertEquals(emptyList<String>() to emptyList<String>(), after.row(host)?.let { it.blockWith to it.keepWith })
        }
        val untouched = before.rows.filter { it.host != keep && it.host != code }
        assertTrue(untouched.isNotEmpty())
        assertEquals(untouched, after.rows.filter { it.host != keep && it.host != code })
        // Every other line, the comment included, is as it was.
        val lines = { bytes: ByteArray -> String(bytes).split('\n').filter { !it.startsWith(keep) && !it.startsWith(code) } }
        assertEquals(lines(table), lines(rewritten))
        assertEquals(before.rows.count { it.grade == BlockingTable.Grade.BLOCK } + 2, after.rows.count { it.grade == BlockingTable.Grade.BLOCK })
    }

    /** The table as the engine and Kotlin get it, the lab's row after the pack's, carries the forced rows too. */
    @Test
    fun theTablesBytesCarryTheForcedRows() {
        LabForce.force(listOf(keep, "tracker.blocklab.home.arpa"))
        val read = checkNotNull(BlockingTable.parse(String(BlockingFacts.tableBytes(table))))
        assertEquals(if (debug) BlockingTable.Grade.BLOCK else BlockingTable.Grade.KEEP, read.row(keep)?.grade)
        LabForce.clear()
        assertEquals(BlockingTable.Grade.KEEP, BlockingTable.parse(String(BlockingFacts.tableBytes(table)))?.row(keep)?.grade)
    }

    /** An app's exception that keeps a forced row is handed as `block`; its other rows, and every row unforced, as they were. */
    @Test
    fun anExceptionForAForcedRowIsHandedAsBlock() {
        val decided = mapOf(
            10_001 to mapOf(keep to Grades.Decided.EXCEPTED, code to Grades.Decided.KEEP, "cdn.lab.example" to Grades.Decided.NOT_READ),
            10_002 to mapOf(code to Grades.Decided.BLOCK),
        )
        assertSame(decided, LabForce.decided(decided))
        LabForce.force(listOf(keep))
        val handed = LabForce.decided(decided)
        if (!debug) {
            assertSame(decided, handed)
            return
        }
        assertEquals(
            mapOf(
                10_001 to mapOf(keep to Grades.Decided.BLOCK, code to Grades.Decided.KEEP, "cdn.lab.example" to Grades.Decided.NOT_READ),
                10_002 to mapOf(code to Grades.Decided.BLOCK),
            ),
            handed,
        )
        val text = Handover.text(true, false, 0, listOf(10_001, 10_002), handed, emptyMap(), emptyList())
        assertTrue(text, text.lines().contains("graded 10001 $keep block"))
    }

    /** Nothing forced, or the forced rows cleared: the same bytes, untouched. */
    @Test
    fun nothingForcedChangesNothing() {
        assertSame(table, LabForce.rewrite(table))
        LabForce.force(listOf(keep))
        LabForce.clear()
        assertEquals(emptySet<String>(), LabForce.hosts)
        assertSame(table, LabForce.rewrite(table))
    }
}
