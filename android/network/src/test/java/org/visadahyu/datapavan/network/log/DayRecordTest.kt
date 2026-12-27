package org.visadahyu.datapavan.network.log

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The log's own records of its days as they are sealed: written and read by one fixture (`day-records.hex`), so that a day sealed by
 * one version of the app is read by the next, or not at all.
 */
class DayRecordTest {
    /** An app's numbers: [some] of them by their place, the rest nought. */
    private fun app(vararg some: Pair<Int, Long>, leftOut: Long = 0, blocked: Set<String> = emptySet(), maybe: Map<Int, Long> = emptyMap()) =
        DayRecord.App(some.toMap().let { by -> List(DayRecord.ALL) { by[it] ?: 0L } }, leftOut, blocked, List(DayRecord.NUMBERS) { maybe[it] ?: 0L })

    /** One of each kind, with every state, the first and the last number, and what no app was named for. */
    private val records = listOf(
        DayRecord.Hour,
        DayRecord.Returned(setOf(10_123, 1_010_124)),
        DayRecord.Sums(
            "00112233445566778899aabbccddeeff".repeat(2), 17, setOf(10_123),
            mapOf(
                null to app(10 to 77),
                1_000 to app(0 to 1, 9 to 2, 10 to 3, 19 to 4, 20 to 5, 29 to 6, 30 to 7, 39 to Long.MAX_VALUE),
                10_123 to app(0 to 240_000, 1 to 240_000, leftOut = 10_000, blocked = setOf("com.google.firebase:firebase-analytics", "é.example:sdk", "")),
                10_124 to app(blocked = setOf("org.example:ads")),
            ),
        ),
        DayRecord.Sums("f".repeat(64), 0, emptySet(), emptyMap()),
        DayRecord.Sums("0f".repeat(32), 24, emptySet(), mapOf(10_123 to app(0 to 9, 9 to 9, maybe = mapOf(1 to 5, 9 to 6)))),
    )

    private val path = "org/visadahyu/datapavan/network/log/day-records.hex"
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private val fixture: List<ByteArray> by lazy {
        checkNotNull(javaClass.getResource("day-records.hex")) { "day-records.hex is missing" }.readText().lines()
            .filterNot { it.startsWith("#") || it.isBlank() }.map { line -> line.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
    }

    /** The writer writes the fixture. Run with DATAPAVAN_WRITE_FIXTURE=1 to write it anew, for a new version or kind alone. */
    @Test
    fun theFixtureIsWhatIsWritten() {
        if (System.getenv("DATAPAVAN_WRITE_FIXTURE") == "1") {
            val head = "# The connection log's own records of its days (DayRecord.kt, version 1), one in each line, in hex. Written by DayRecordTest with\n" +
                "# DATAPAVAN_WRITE_FIXTURE=1, which fails when they are written otherwise. Not edited by hand.\n"
            File("src/test/resources/$path").writeText(head + records.joinToString("\n", postfix = "\n") { hex(it.bytes()) })
            return
        }
        assertEquals(records.map { hex(it.bytes()) }, fixture.map(::hex))
    }

    /** The reader reads the same fixture, field by field. */
    @Test
    fun theFixtureIsReadBack() {
        assertEquals(records, fixture.map(DayRecord::parse))
        val sums = records[2] as DayRecord.Sums
        val app = sums.apps.getValue(1_000)
        assertEquals(listOf(1L, 2L, 0L), listOf(app.at(DayRecord.State.BACKGROUND, 0), app.at(DayRecord.State.BACKGROUND, 9), app.at(DayRecord.State.BACKGROUND, 1)))
        assertEquals(listOf(3L, 5L, 7L, Long.MAX_VALUE), listOf(app.at(DayRecord.State.NONE, 0), app.at(DayRecord.State.NOTIFICATION, 0), app.at(DayRecord.State.IN_USE, 0), app.at(DayRecord.State.IN_USE, 9)))
    }

    /** Whatever order the apps were counted in, the row is the same. */
    @Test
    fun theOrderOfCountingLeavesNoTrace() {
        val sums = records[2] as DayRecord.Sums
        val turned = sums.copy(apps = sums.apps.entries.reversed().associate { (uid, app) -> uid to app.copy(blocked = app.blocked.reversed().toSet()) }, returned = sums.returned.reversed().toSet())
        assertEquals(hex(sums.bytes()), hex(turned.bytes()))
    }

    /** A record cut short, with a byte over, or with a version or a code this does not know is not read; never as another. */
    @Test
    fun whatIsNotARecordOfThisVersionIsNotRead() {
        for (bytes in fixture) {
            for (size in 0 until bytes.size) assertNull("$size of ${hex(bytes)}", DayRecord.parse(bytes.copyOf(size)))
            assertNull("a byte over", DayRecord.parse(bytes + 0))
            for (at in 0..2) for (code in 0..255) if (code.toByte() != bytes[at]) assertNull("byte $at $code", DayRecord.parse(bytes.copyOf().also { it[at] = code.toByte() }))
        }
        assertNull("none came back", DayRecord.parse(byteArrayOf(DayRecord.MARK, 1, 2, 0, 0, 0, 0)))
        assertNull("one twice", DayRecord.parse(byteArrayOf(DayRecord.MARK, 1, 2, 2, 0, 0, 0, 5, 0, 0, 0, 5, 0, 0, 0)))
        assertNull("a UID below nought", DayRecord.parse(byteArrayOf(DayRecord.MARK, 1, 2, 1, 0, 0, 0, -1, -1, -1, -1)))
        // A day's sums: 3, the hash of 32, the hours, one that came back, then the apps, the first of them no app's.
        val sums = fixture[2]
        fun with(at: Int, code: Int) = DayRecord.parse(sums.copyOf().also { it[at] = code.toByte() })
        assertNull("hours below nought", with(38, 0x80))
        assertNull("more apps than bytes", with(50, 0x7f))
        val app = 51
        assertNull("a UID below nought that is not no app's", with(app, 0xfe))
        assertNull("left out below nought", with(app + 11, 0x80))
        assertNull("a number there is no place for", with(app + 12 + 6, 4))
        assertNull("a number said and nought", with(app + 20, 0))
        assertNull("the same app twice", DayRecord.parse(sums.copyOf().also { bytes -> for (i in 0 until 4) bytes[app + 32 + i] = -1 }))
    }

    /** None of the three kinds of row is ever read as another. */
    @Test
    fun theThreeKindsAreToldApart() {
        assertTrue(fixture.all { DayRecord.isOne(it) && !SensorRecord.isOne(it) })
        assertTrue(fixture.all { LogRecord.parse(it) == null && SensorRecord.parse(it) == null })
        assertFalse(EngineRecords.records.any { (_, bytes) -> DayRecord.isOne(bytes) || DayRecord.parse(bytes) != null })
        assertFalse(DayRecord.isOne(SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), emptyList()).bytes()))
        assertTrue("nor will a version of the engine's to come soon", LogRecord.VERSION < DayRecord.MARK - 10)
        assertFalse(DayRecord.isOne(ByteArray(0)))
    }

    /** An hour's row says neither which hour nor anything of an app; and no row has a field for a time or a destination. */
    @Test
    fun noRowHasAPlaceForATimeOrADestination() {
        assertEquals(3, DayRecord.Hour.bytes().size)
        fun fields(of: Class<*>) = of.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet()
        assertEquals(setOf("uids"), fields(DayRecord.Returned::class.java))
        assertEquals(setOf("lists", "hours", "returned", "apps"), fields(DayRecord.Sums::class.java))
        assertEquals(setOf("sent", "leftOut", "blocked", "maybe"), fields(DayRecord.App::class.java))
    }

    /** What could not be read back is not written. */
    @Test
    fun whatIsNoRecordIsNotWritten() {
        val sums = records[3] as DayRecord.Sums
        for (wrong in listOf(
            DayRecord.Returned(emptySet()), DayRecord.Returned(setOf(-1)), sums.copy(lists = "ab"), sums.copy(hours = -1), sums.copy(apps = mapOf(-1 to app())),
            sums.copy(apps = mapOf(1 to app(0 to -1))), sums.copy(apps = mapOf(1 to app(leftOut = -1))), sums.copy(apps = mapOf(1 to DayRecord.App(listOf(1)))),
            sums.copy(apps = mapOf(1 to app(maybe = mapOf(1 to -1)))), sums.copy(apps = mapOf(1 to app().copy(maybe = listOf(1)))),
            sums.copy(apps = mapOf(1 to app(blocked = setOf("x".repeat(256))))),
        )) assertTrue("$wrong", runCatching { wrong.bytes() }.exceptionOrNull() is IllegalArgumentException)
    }
}
