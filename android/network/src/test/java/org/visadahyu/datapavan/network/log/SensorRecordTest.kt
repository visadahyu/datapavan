package org.visadahyu.datapavan.network.log

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorUse.Silence

/**
 * The sensor log's records as they are sealed: written and read by one fixture (`sensor-records.hex`), so that a day sealed
 * by one version of the app is read by the next, or not at all.
 */
class SensorRecordTest {
    private val t = 1_797_933_600_000L
    private val everyReason = Candidate("a.recorder", Reason.entries.toSet(), granted = true)

    /** The one app that Android's own record had. */
    private val alone = Inferred(Basis.EVENTS, listOf(Candidate("c.recorded", setOf(Reason.ACCESSIBILITY), granted = true)))

    /** One of each kind of record, with every code in one of them. */
    private val records = listOf(
        SensorRecord.Session(
            SensorKind.MICROPHONE, 7, null, SensorRecord.Side(t, Edge.SENSOR, interactive = false, locked = true),
            SensorRecord.Side(t + 5_400_000, Edge.LOG, interactive = true, locked = false), Silence.PARTLY,
            Inferred(Basis.EVENTS, listOf(everyReason, Candidate("b.shown", setOf(Reason.IN_USE), granted = false)), more = 3), recorded = "c.recorded",
        ),
        SensorRecord.Session(
            SensorKind.CAMERA, null, "0", SensorRecord.Side(t, null), SensorRecord.Side(t + 86_400_000, null), null, Inferred(Basis.LOCKED),
        ),
        SensorRecord.Session(
            SensorKind.MICROPHONE, 1, null, SensorRecord.Side(t, Edge.LOG, interactive = false, locked = false),
            SensorRecord.Side(t, Edge.SENSOR, interactive = true, locked = true), Silence.THROUGHOUT, Inferred(Basis.REFUSED),
        ),
        SensorRecord.Session(
            SensorKind.MICROPHONE, 6, null, SensorRecord.Side(t, Edge.SENSOR, interactive = true, locked = false),
            SensorRecord.Side(t + 1, Edge.SENSOR, interactive = true, locked = false), Silence.NEVER, Inferred(Basis.EVENTS),
        ),
        SensorRecord.Day(
            2, 61, 1, 7, 300,
            listOf(
                SensorRecord.Touched(
                    SensorKind.MICROPHONE, 1, 180, 2,
                    Inferred(Basis.EVENTS, listOf(Candidate("a.recorder", Reason.AT_ANY_TIME, true), Candidate("b.shown", emptySet(), false)), 1),
                ),
                SensorRecord.Touched(SensorKind.CAMERA, 0, 70_020, 0, Inferred(Basis.NO_ACCESS)),
                SensorRecord.Touched(SensorKind.CAMERA, 5, 0, 0, alone, recorded = true),
            ),
            listOf(
                SensorRecord.Running(SensorKind.CAMERA, Inferred(Basis.NOT_TOLD)), SensorRecord.Running(SensorKind.MICROPHONE, Inferred(Basis.EVENTS)),
                SensorRecord.Running(SensorKind.MICROPHONE, alone, recorded = true),
            ),
        ),
        SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), emptyList()),
    )

    private val path = "org/visadahyu/datapavan/network/log/sensor-records.hex"
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** A line of the fixture: the bytes in hex, and `+N` for N noughts at its end, which a day's record has many of. */
    private fun line(bytes: ByteArray): String {
        val noughts = bytes.reversed().takeWhile { it.toInt() == 0 }.size.takeIf { it > 100 } ?: return hex(bytes)
        return hex(bytes.copyOf(bytes.size - noughts)) + "+$noughts"
    }

    private fun bytes(line: String): ByteArray =
        line.substringBefore('+').chunked(2).map { it.toInt(16).toByte() }.toByteArray() + ByteArray(line.substringAfter('+', "0").toInt())

    private val fixture: List<ByteArray> by lazy {
        checkNotNull(javaClass.getResource("sensor-records.hex")) { "sensor-records.hex is missing" }.readText().lines()
            .filterNot { it.startsWith("#") || it.isBlank() }.map(::bytes)
    }

    /** The writer writes the fixture. Run with DATAPAVAN_WRITE_FIXTURE=1 to write it anew, for a new version or kind alone. */
    @Test
    fun theFixtureIsWhatIsWritten() {
        if (System.getenv("DATAPAVAN_WRITE_FIXTURE") == "1") {
            val head = "# The sensor log's records in the connection log (SensorRecord.kt, version 1), one in each line, in hex, +N for N noughts. Written by\n" +
                "# SensorRecordTest with DATAPAVAN_WRITE_FIXTURE=1, which fails when they are written otherwise. Not edited by hand.\n"
            File("src/test/resources/$path").writeText(head + records.joinToString("\n", postfix = "\n") { line(it.bytes()) })
            return
        }
        assertEquals(records.map { line(it.bytes()) }, fixture.map(::line))
    }

    /** The reader reads the same fixture, field by field. */
    @Test
    fun theFixtureIsReadBack() = assertEquals(records, fixture.map(SensorRecord::parse))

    /** An app that Android's record had stands alone in a day's record: beside another it is neither written nor read. */
    @Test
    fun anAppByAndroidsRecordStandsAlone() {
        val two = Inferred(Basis.EVENTS, listOf(everyReason, everyReason).map { it.copy(reasons = emptySet()) })
        for (of in listOf(two, alone.copy(more = 1), Inferred(Basis.EVENTS), Inferred(Basis.NO_ACCESS))) for (record in listOf(
            SensorRecord.Day(0, 0, 0, 0, 0, listOf(SensorRecord.Touched(SensorKind.MICROPHONE, 1, 0, 0, of)), emptyList()),
            SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), listOf(SensorRecord.Running(SensorKind.MICROPHONE, of))),
        )) {
            val bytes = record.bytes()
            assertNotNull(SensorRecord.parse(bytes))
            // The code that says so is the last before the next list, or before the noughts.
            val at = bytes.indexOfLast { it.toInt() != 0 }.let { last -> if (of.candidates.isEmpty()) (if (record.touched.isEmpty()) 25 else 36) + 7 else last + 1 }
            assertNull("$of at $at", SensorRecord.parse(bytes.copyOf().also { it[at] = 1 }))
            val named = if (record.touched.isEmpty()) record.copy(running = record.running.map { it.copy(recorded = true) }) else record.copy(touched = record.touched.map { it.copy(recorded = true) })
            assertTrue("$of", runCatching { named.bytes() }.exceptionOrNull() is IllegalArgumentException)
        }
        for (code in 2..255) {
            val bytes = SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), listOf(SensorRecord.Running(SensorKind.MICROPHONE, alone, recorded = true))).bytes()
            assertNull("$code", SensorRecord.parse(bytes.also { it[bytes.indexOfLast { one -> one.toInt() != 0 }] = code.toByte() }))
        }
    }

    /** A record cut short, with a byte over, or with any one byte a code this does not know, is not read; never as another. */
    @Test
    fun whatIsNotARecordOfThisVersionIsNotRead() {
        for (bytes in fixture) {
            for (size in 0 until bytes.size) assertNull("$size of ${hex(bytes)}", SensorRecord.parse(bytes.copyOf(size)))
            assertNull("a byte over", SensorRecord.parse(bytes + 0))
            for (at in 0..2) for (code in 0..255) if (code.toByte() != bytes[at] && !(at == 2 && code in 1..2)) {
                assertNull("byte $at $code", SensorRecord.parse(bytes.copyOf().also { it[at] = code.toByte() }))
            }
        }
        val session = fixture[0]
        fun with(at: Int, code: Int) = SensorRecord.parse(session.copyOf().also { it[at] = code.toByte() })
        // Mark, version, record; the sensor, 4 of the source, 16 of the times; the two sides, the silence, the basis; 4 of the more, the count.
        val start = 24
        assertNotNull("the start, by the log with the screen on", with(start, 0x12))
        for (code in listOf(0x03, 0x41, 0x81, 0x10, 0x30)) assertNull("side %02x".format(code), with(start, code))
        for (code in listOf(0, 4)) assertNull("silence $code", with(start + 2, code))
        for (code in listOf(0, 2, 6)) assertNull("basis $code, with apps", with(start + 3, code))
        assertNull("an end before the start", SensorRecord.parse(session.copyOf().also { it[21] = 0 }))
        assertNull("a candidate for no reason", with(start + 9, 0x80))
        assertNull("a camera with a silence", SensorRecord.parse(fixture[1].copyOf().also { it[it.size - 8] = 1 }))
        // A day's: its five numbers, how many were touched, the first one's sensor, three numbers, basis, more, count, then its first app.
        val day = fixture[4]
        fun day(at: Int, code: Int) = SensorRecord.parse(day.copyOf().also { it[at] = code.toByte() })
        assertNotNull(day(3, 5))
        // What the phone was set to, each by itself or none; never that the app was active, alone or beside those.
        for (code in listOf(0x80, 0x90, 0xa0, 0xc0, 0x70)) assertNotNull("reasons %02x".format(code), day(43, code))
        for (active in listOf(0x01, 0x02, 0x04, 0x08)) for (code in listOf(0x80, 0xf0)) assertNull("reasons %02x".format(code or active), day(43, code or active))
        assertNull("minutes below nought", day(28, 0x80))
        assertNull("more touched than there are", day(23, 4))
        assertNull("something in the noughts", day(day.size - 1, 1))
        assertNull("a length that is not the first to hold it", SensorRecord.parse(day.copyOf(8_192)))
        assertNull(SensorRecord.parse(day.copyOf(2_000)))
    }

    /** Neither kind of record is ever read as the other. */
    @Test
    fun theTwoKindsAreToldApart() {
        assertTrue(fixture.all(SensorRecord::isOne))
        assertTrue("the engine's reader reads none", fixture.all { LogRecord.parse(it) == null })
        assertFalse(EngineRecords.records.any { (_, bytes) -> SensorRecord.isOne(bytes) || SensorRecord.parse(bytes) != null })
        assertTrue("nor will a version of the engine's to come soon", LogRecord.VERSION < SensorRecord.MARK - 10)
        assertFalse(SensorRecord.isOne(ByteArray(0)))
    }

    /** A day's record has no field for a time, nor for how many uses it tells of; and whatever is in it, it is as long as any other. */
    @Test
    fun aDaysRecordHasNoPlaceForATimeAndOneLength() {
        fun fields(of: Class<*>) = of.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet()
        assertEquals(setOf("kind", "outsideMinutes", "maybeMinutes", "silencedMinutes", "inferred", "recorded"), fields(SensorRecord.Touched::class.java))
        assertEquals(setOf("kind", "inferred", "recorded"), fields(SensorRecord.Running::class.java))
        assertEquals(
            setOf("recordings", "microphoneMinutes", "cameras", "cameraMinutes", "leftOut", "touched", "running"),
            fields(SensorRecord.Day::class.java),
        )
        fun day(uses: Int, name: Int) = SensorRecord.Day(
            uses, uses, 0, 0, 0,
            List(uses) { n ->
                SensorRecord.Touched(SensorKind.MICROPHONE, 1, 1, 1, Inferred(Basis.EVENTS, List(uses) { Candidate("%0${name}d".format(100 * n + it), emptySet(), true) }))
            },
            emptyList(),
        )
        assertEquals(setOf(2_048), records.filterIsInstance<SensorRecord.Day>().map { it.bytes().size }.toSet() + day(6, 40).bytes().size)
        for ((record, length) in listOf(day(10, 40) to 8_192, day(25, 40) to 32_768, day(32, 60) to 131_072, day(32, 255) to 3 * 131_072)) {
            assertEquals(length, record.bytes().size)
            assertEquals(record, SensorRecord.parse(record.bytes()))
        }
    }

    /** No day's record says that an app was active as a use began: the connections beside it say when that was. */
    @Test
    fun aDaysRecordRefusesWhatWouldDateACall() {
        for (reason in Reason.entries) {
            val app = Inferred(Basis.EVENTS, listOf(Candidate("a.recorder", setOf(reason, Reason.KEYBOARD), true)))
            val days = listOf(
                SensorRecord.Day(0, 0, 0, 0, 0, listOf(SensorRecord.Touched(SensorKind.CAMERA, 1, 0, 0, app)), emptyList()),
                SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), listOf(SensorRecord.Running(SensorKind.CAMERA, app))),
            )
            for (day in days) {
                val read = runCatching { SensorRecord.parse(day.bytes()) }
                assertEquals("$reason", if (reason in setOf(Reason.ACCESSIBILITY, Reason.ASSISTANT, Reason.KEYBOARD)) day else null, read.getOrNull())
                assertEquals("$reason", read.getOrNull() == null, read.exceptionOrNull() is IllegalArgumentException)
            }
        }
        // Nor is one read that says so, for an app of either list: its reasons are the byte before its name's length.
        val keyboard = Inferred(Basis.EVENTS, listOf(Candidate("a.recorder", setOf(Reason.KEYBOARD), true)))
        for (day in listOf(
            SensorRecord.Day(0, 0, 0, 0, 0, listOf(SensorRecord.Touched(SensorKind.CAMERA, 1, 0, 0, keyboard)), emptyList()),
            SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), listOf(SensorRecord.Running(SensorKind.CAMERA, keyboard))),
        )) {
            val bytes = day.bytes()
            val reasons = String(bytes, Charsets.ISO_8859_1).indexOf("a.recorder") - 2
            assertEquals("the keyboard, with the permission", 0xc0.toByte(), bytes[reasons])
            for (active in listOf(0x01, 0x02, 0x04, 0x08)) {
                assertNull("$active", SensorRecord.parse(bytes.copyOf().also { it[reasons] = (0xc0 or active).toByte() }))
            }
            assertNotNull("the assistant too", SensorRecord.parse(bytes.copyOf().also { it[reasons] = 0xe0.toByte() }))
        }
    }

    /** The longest Android could make one is written and read whole. */
    @Test
    fun theLongestIsWrittenWhole() {
        val apps = List(255) { Candidate("%03d".format(it) + "x".repeat(252), setOf(Reason.SERVICE), true) }
        val record = SensorRecord.Session(
            SensorKind.CAMERA, null, "c".repeat(255), SensorRecord.Side(t, null), SensorRecord.Side(t, null), null, Inferred(Basis.EVENTS, apps, Int.MAX_VALUE),
        )
        assertEquals(record, SensorRecord.parse(record.bytes()))
    }
}
