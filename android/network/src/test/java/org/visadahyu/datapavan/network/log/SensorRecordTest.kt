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

    /** One of each kind of record, with every code in one of them. */
    private val records = listOf(
        SensorRecord.Session(
            SensorKind.MICROPHONE, 7, null, SensorRecord.Side(t, Edge.SENSOR, interactive = false, locked = true),
            SensorRecord.Side(t + 5_400_000, Edge.LOG, interactive = true, locked = false), Silence.PARTLY,
            Inferred(Basis.EVENTS, listOf(everyReason, Candidate("b.shown", setOf(Reason.IN_USE), granted = false)), more = 3),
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
        SensorRecord.Untimed(
            SensorKind.MICROPHONE, 1, 180, 2, Inferred(Basis.EVENTS, listOf(Candidate("a.recorder", emptySet(), true), Candidate("b.shown", emptySet(), false)), 1),
        ),
        SensorRecord.Untimed(SensorKind.CAMERA, 0, 70_000, 0, Inferred(Basis.NO_ACCESS)),
        SensorRecord.Untimed(SensorKind.CAMERA, 5, 0, 0, Inferred(Basis.NOT_TOLD)),
        SensorRecord.Calls(0, 0, 0, 0, 0),
        SensorRecord.Calls(2, 61, 1, 7, 300),
    )

    private val path = "org/visadahyu/datapavan/network/log/sensor-records.hex"
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private val fixture: List<ByteArray> by lazy {
        checkNotNull(javaClass.getResource("sensor-records.hex")) { "sensor-records.hex is missing" }.readText().lines()
            .filterNot { it.startsWith("#") || it.isBlank() }.map { line -> line.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
    }

    /** The writer writes the fixture. Run with DATAPAVAN_WRITE_FIXTURE=1 to write it anew, for a new version or kind alone. */
    @Test
    fun theFixtureIsWhatIsWritten() {
        if (System.getenv("DATAPAVAN_WRITE_FIXTURE") == "1") {
            val head = "# The sensor log's records in the connection log (SensorRecord.kt, version 1), one in each line, in hex. Written by\n" +
                "# SensorRecordTest with DATAPAVAN_WRITE_FIXTURE=1, which fails when they are written otherwise. Not edited by hand.\n"
            File("src/test/resources/$path").writeText(head + records.joinToString("\n", postfix = "\n") { hex(it.bytes()) })
            return
        }
        assertEquals(records.map { hex(it.bytes()) }, fixture.map(::hex))
    }

    /** The reader reads the same fixture, field by field. */
    @Test
    fun theFixtureIsReadBack() = assertEquals(records, fixture.map(SensorRecord::parse))

    /** A record cut short, with a byte over, or with any one byte a code this does not know, is not read; never as another. */
    @Test
    fun whatIsNotARecordOfThisVersionIsNotRead() {
        for (bytes in fixture) {
            for (size in 0 until bytes.size) assertNull("$size of ${hex(bytes)}", SensorRecord.parse(bytes.copyOf(size)))
            assertNull("a byte over", SensorRecord.parse(bytes + 0))
            for (at in 0..2) for (code in 0..255) if (code.toByte() != bytes[at] && !(at == 2 && code in 1..3)) {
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
        assertNull("a camera with a silence", SensorRecord.parse(fixture[1].copyOf().also { it[it.size - 7] = 1 }))
        assertNull("a reason with no time to it", SensorRecord.parse(fixture[4].copyOf().also { it[22] = 0x81.toByte() }))
        assertNull("minutes below nought", SensorRecord.parse(fixture[4].copyOf().also { it[7] = 0x80.toByte() }))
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

    /** A record without its times has no field for one, nor for what might stand in for one; the day's is of one length. */
    @Test
    fun aRecordWithoutTimesHasNoPlaceForOne() {
        fun fields(of: Class<*>) = of.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet()
        assertEquals(setOf("kind", "outsideMinutes", "maybeMinutes", "silencedMinutes", "inferred"), fields(SensorRecord.Untimed::class.java))
        assertEquals(setOf("recordings", "microphoneMinutes", "cameras", "cameraMinutes", "leftOut"), fields(SensorRecord.Calls::class.java))
        assertEquals(1, records.filterIsInstance<SensorRecord.Calls>().map { it.bytes().size }.distinct().size)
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
