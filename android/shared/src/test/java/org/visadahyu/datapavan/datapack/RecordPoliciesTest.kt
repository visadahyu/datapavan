package org.visadahyu.datapavan.datapack

import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which policies of the public record are held over the APK's pack and an imported one (ADR 0062, decision 3). */
class RecordPoliciesTest {
    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** A pack with these policies: name, text and end, in the table's order; [table] overrides the table. */
    private fun pack(vararg policies: Triple<String, String, String>, table: String? = null): DataPack {
        val files = policies.associate { (name, text, _) -> RecordPolicies.path(name) to text } +
            (RecordPolicies.TABLE to (table ?: policies.joinToString("", "# name, SHA-256, end\n") { (name, text, until) -> "$name\t${sha256(text)}\t$until\n" }))
        var bytes = ByteArray(0)
        val ranges = files.toSortedMap().mapValues { (_, text) ->
            val start = bytes.size
            bytes += text.toByteArray()
            start until bytes.size
        }
        return DataPack(bytes, 0, 1, "2027-01-01", emptyList(), emptyList(), ranges)
    }

    private fun held(bundled: DataPack, installed: DataPack? = null) =
        RecordPolicies.held(bundled, installed).map { Triple(it.name, String(it.text), it.until?.toString() ?: "-") }

    private val first = Triple("generic-1", "log a", "-")
    private val second = Triple("generic-2", "log b", "-")
    private val ours = pack(first, second)

    @Test
    fun `the newest policy is tried first, and a pack's own before the APK's`() {
        assertEquals(listOf(second, first), held(ours))
        val third = Triple("generic-3", "log c", "-")
        assertEquals(listOf(third, second, first), held(ours, pack(first, second, third)))
        assertEquals(listOf(second, first), held(ours, pack(first, second)))
    }

    @Test
    fun `a named policy's text is the APK's, whatever a pack brings under its name`() {
        assertEquals(listOf(second, first), held(ours, pack(Triple("generic-1", "log of a thief", "-"), second)))
    }

    @Test
    fun `an end can only come earlier`() {
        val ended = Triple("generic-1", "log a", "2027-06-30")
        assertEquals(listOf(second, ended), held(ours, pack(ended, second)))
        assertEquals(listOf(ended), held(pack(ended), pack(first)))
        assertEquals(listOf(ended), held(pack(ended), pack(Triple("generic-1", "log a", "2027-12-31"))))
        assertEquals(listOf(Triple("generic-1", "log a", "2027-03-31")), held(pack(ended), pack(Triple("generic-1", "log a", "2027-03-31"))))
        // Another text under the name can end it too: the end is the name's.
        assertEquals(listOf(second, ended), held(ours, pack(Triple("generic-1", "log of a thief", "2027-06-30"), second)))
    }

    @Test
    fun `a pack cannot drop a policy that the APK holds`() {
        assertEquals(listOf(second, first), held(ours, pack(second)))
        assertEquals(listOf(second, first), held(ours, pack()))
    }

    /** The engine answers no question about more than 16: a pack that brings many could else keep every proof from passing. */
    @Test
    fun `a pack that brings many leaves the APK's own in place`() {
        val many = (1..16).map { Triple("pack-$it", "log $it", "-") }
        val both = held(ours, pack(*many.toTypedArray()))
        assertEquals(16, both.size)
        assertEquals(listOf(second, first), both.takeLast(2))
        assertEquals(many.reversed().take(14), both.take(14))
    }

    @Test
    fun `a row that does not fit its file, or whose end cannot be read, holds nothing`() {
        val rows = listOf(
            "generic-1\t${sha256("another")}\t-",
            "generic-1\t${sha256("log a")}\tnever",
            "generic-1\t${sha256("log a")}\t2027-02-30",
            // Days a calendar has and no policy ends on: the first has none after it, and the second lies before 1970.
            "generic-1\t${sha256("log a")}\t+999999999-12-31",
            "generic-1\t${sha256("log a")}\t1969-12-31",
            "generic-1\t${sha256("log a")}\t",
            "generic-1\t${sha256("log a")}",
            "generic-9\t${sha256("log a")}\t-",
            "../generic-1\t${sha256("log a")}\t-",
        )
        for (row in rows) assertEquals(row, emptyList<Any>(), held(pack(first, table = "$row\n")))
        assertEquals(listOf(first), held(pack(first, table = "generic-1\t${sha256("log a")}\t-\n")))
        // A name twice: the earliest end.
        val twice = "generic-1\t${sha256("log a")}\t-\ngeneric-1\t${sha256("log a")}\t2027-06-30\n"
        assertEquals(listOf(Triple("generic-1", "log a", "2027-06-30")), held(pack(first, table = twice)))
    }

    @Test
    fun `an end is the last second of its day in UTC`() {
        assertNull(RecordPolicy("a", ByteArray(0), null).lastSecond)
        assertEquals(1_798_761_599L, RecordPolicy("a", ByteArray(0), LocalDate.of(2026, 12, 31)).lastSecond)
    }

    /** What `TrustChanges.between` tells: any change of what is held, and nothing else. */
    @Test
    fun `a pack that adds, ends or drops a policy is told, one that changes nothing held is not`() {
        fun told(candidate: DataPack, installed: DataPack? = null) = TrustChanges.between(ours, installed, candidate, network = false)
        val third = Triple("generic-3", "log c", "-")
        val more = pack(first, second, third)
        val change = listOf(TrustChange.RECORD_POLICIES)
        assertEquals(change, told(more))
        assertEquals(change, told(pack(Triple("generic-1", "log a", "2027-06-30"), second)))
        // One that an imported pack brought: changed, ended, dropped, or its end lifted.
        assertEquals(change, told(pack(first, second, Triple("generic-3", "log d", "-")), more))
        assertEquals(change, told(pack(first, second, Triple("generic-3", "log c", "2027-06-30")), more))
        assertEquals(change, told(ours, more))
        assertEquals(change, told(more, pack(first, second, Triple("generic-3", "log c", "2027-06-30"))))
        assertEquals(emptyList<TrustChange>(), told(ours))
        assertEquals(emptyList<TrustChange>(), told(more, more))
        assertEquals(emptyList<TrustChange>(), told(pack(second, first)))
        assertEquals(emptyList<TrustChange>(), told(pack(Triple("generic-1", "log of a thief", "-"), second)))
        assertEquals(emptyList<TrustChange>(), told(pack()))
    }

    /** The repository's own dataset, as the APK carries it. */
    @Test
    fun `the APK's own table names its files as they are`() {
        val folder = File("../../data/transparency")
        val table = File(folder, "policies.tsv").readText()
        val rows = table.lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
        val files = rows.map { Triple(it[0], File(folder, "policy-${it[0]}.txt").readText(), it[2]) }
        assertEquals(files.reversed(), held(pack(*files.toTypedArray(), table = table)))
        assertEquals("sigsum-generic-2025-1", files.first().first)
    }
}
