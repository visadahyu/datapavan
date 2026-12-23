package org.visadahyu.datapavan.network.sensors

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.ReadingRules
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.DIALER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/**
 * What the sensor log's rows are in the connection log's file, and that **no row tells when a call was** (ADR 0060, decisions 3
 * and 7): the real watch and its queue, and the function the connection log files each batch with.
 */
class SensorHistoryTest {
    private val microphone = Candidates.TYPE_MICROPHONE

    private fun at(text: String, zone: ZoneId = ZoneOffset.UTC) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    /** A row of the file as the test reads it: its batch, its day and its bytes; [record] null for a flow's. */
    private data class Row(val batch: Int, val day: Long, val bytes: List<Byte>) {
        val record: SensorRecord? get() = SensorRecord.parse(bytes.toByteArray())
    }

    /** The connection log's file, a batch each minute, as while an app is online: one flow's record, then what is due. */
    private class Written(val phone: SensorBench, val first: Long = Long.MIN_VALUE) {
        val rows = mutableListOf<Row>()
        private val clock = object : LogClock {
            override fun now() = phone.wall
            override fun zone() = phone.zone
        }
        private var batches = 0

        fun batch() {
            val lookups = ByteBuffer.allocate(6 + 43).order(ByteOrder.LITTLE_ENDIAN).putInt(1).putShort(43).put(LogRecord.VERSION).put(2)
                .putInt(10_100).putLong(phone.wall).putLong(phone.wall).putInt(1).putLong(0).putLong(0).put(AppState.BACKGROUND.toByte())
            rows += ConnectionLog.file(lookups.array(), clock, first, pastRetention = false) { error("skipped") }
                .map { Row(batches, it.day, it.bytes.toList()) }
            rows += phone.watch.rows.due().filter { it.day >= first }.map { Row(batches, it.day, it.bytes.toList()) }
            phone.watch.rows.written()
            batches++
        }

        /** The time goes on to [wall], with a batch at each whole minute, whose flow asks for a reading as the engine does. */
        fun until(wall: Long) {
            while (true) {
                val next = (phone.wall / 60_000 + 1) * 60_000
                if (next > wall) break
                phone.pass(next - phone.wall)
                batch()
                phone.wantedFor(phone.wall)
            }
            phone.pass(wall - phone.wall)
        }

        val sensors: List<SensorRecord> get() = rows.mapNotNull { it.record }
    }

    /** What is due now, taken as a write that worked takes it. */
    private fun SensorBench.taken(): List<HeldRow> = watch.rows.due().also { watch.rows.written() }

    private class Step(val at: Long, val run: SensorBench.() -> Unit)

    /** A day from 00:20 to 01:00 of the next, the screen off, a recorder's service running throughout, with [steps] by the wall clock. */
    private fun day(steps: List<Step>): Written {
        val phone = SensorBench(start = at("2026-12-22T00:20:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        val file = Written(phone)
        for (step in steps.sortedBy { it.at }) {
            file.until(step.at)
            step.run(phone)
        }
        file.until(at("2026-12-23T01:00:00"))
        return file
    }

    /** The recordings listed now, by audio session: what [recording] adds to and takes from, whatever else records. */
    private val listed = LinkedHashMap<Int, SensorLog.Recording>()

    private fun SensorBench.recording(session: Int, now: SensorLog.Recording?) {
        if (now == null) listed.remove(session) else listed[session] = now
        recordings(*listed.values.toTypedArray())
    }

    private fun recorder(from: Long, to: Long, session: Int = 17, source: Int = SensorBench.MIC) = listOf(
        Step(from) { recording(session, sound(session, source)) },
        Step(to) { recording(session, null) },
    )

    /**
     * The phone's own call from [from] for [length]: its ring, its mode as the A56 shows it or to the end ([a56]), its own
     * recording, and the silence Android gives whatever else records, which comes a moment before its mode and goes after it.
     */
    private fun call(from: Long, length: Long = 600_000, a56: Boolean = false, normal: Boolean = true) = listOfNotNull(
        Step(from - 30_000) { mode(RINGTONE) },
        Step(from - 300) { listed.keys.toList().forEach { recording(it, silence(it, listed.getValue(it).source)) } },
        Step(from) {
            service(DIALER, microphone)
            mode(IN_CALL)
        },
        if (a56) Step(from + 1_000) { mode(IN_COMMUNICATION) } else null,
        Step(from + 4_000) { recording(90, sound(90, VOICE_COMMUNICATION)) },
        Step(from + length - 1_800) { recording(90, null) },
        if (normal) Step(from + length) { mode(NORMAL) } else null,
        Step(from + length + 100) { serviceStops(DIALER) },
        Step(from + length + 2_000) { listed.keys.toList().forEach { recording(it, sound(it, listed.getValue(it).source)) } },
    )

    private val hour = 3_600_000L

    /** Calls through the day, the last so late that what it touches ends seconds before midnight. */
    private val calls = listOf("2026-12-22T01:07:00", "2026-12-22T09:30:20", "2026-12-22T12:00:00", "2026-12-22T21:44:50").map(::at)

    /**
     * Each way a recording lies to a call, the call at four times of the day: the files are the same to the byte, rows, order,
     * sizes, days and batches, whatever is in the rows. So none of it says when the call was.
     */
    @Test
    fun theFileIsTheSameWheneverTheCallWas() {
        val length = 600_000L
        val ways = mapOf<String, (Long) -> List<Step>>(
            "a call alone" to { c -> call(c) },
            "a call like the A56's alone" to { c -> call(c, a56 = true) },
            "wholly within it" to { c -> call(c) + recorder(c + 60_000, c + 120_000) },
            "begins in it, ends hours after" to { c -> call(c) + recorder(c + 60_000, c + length + 2 * hour) },
            "begins before it, ends in it" to { c -> call(c) + recorder(c - hour / 2, c + 60_000) },
            "begins seconds before it" to { c -> call(c) + recorder(c - 5_000, c + 2 * hour) },
            "begins as it rings and ends before it is taken" to { c -> call(c) + recorder(c - 25_000, c - 2_000) },
            "ends seconds after it" to { c -> call(c) + recorder(c - hour / 2, c + length + 5_000) },
            "begins seconds after it" to { c -> call(c) + recorder(c + length + 5_000, c + 2 * hour) },
            "begins while its screen has just gone" to { c ->
                call(c) + Step(c - 1_000) { front(DIALER) } + Step(c + length + 20_000) { front(SensorBench.LAUNCHER, from = DIALER) } +
                    recorder(c + length + 60_000, c + 2 * hour)
            },
            "holds the mode over it, for hours" to { c ->
                call(c, normal = false) + Step(c + length) { mode(IN_COMMUNICATION) } + recorder(c - hour / 2, c + 2 * hour) +
                    Step(c + 2 * hour + 100) { mode(NORMAL) }
            },
            "its mode changes in its middle" to { c ->
                call(c) + Step(c + 200_000) { mode(IN_COMMUNICATION) } + Step(c + 400_000) { mode(IN_CALL) } + recorder(c + 100_000, c + 500_000)
            },
            "one like its own opened as it ends" to { c ->
                call(c) + recorder(c + length - 1_000, c + length + hour, source = VOICE_COMMUNICATION)
            },
            "two apps, one after the other" to { c -> call(c) + recorder(c - hour / 2, c + 60_000) + recorder(c + 300_000, c + 2 * hour, session = 21) },
            "a camera in it" to { c -> call(c) + Step(c + 5_000) { camera("0", inUse = true) } + Step(c + length + 60_000) { camera("0", inUse = false) } },
        )
        for ((way, steps) in ways) {
            val files = calls.map { c -> day(steps(c)).also { listed.clear() } }
            val first = files.first()
            for ((file, c) in files.zip(calls)) assertEquals("$way, at $c", first.rows, file.rows)
            assertTrue("$way: no time at all", first.sensors.none { it is SensorRecord.Session })
            assertEquals("$way: the day's record", 1, first.sensors.count { it is SensorRecord.Calls })
            val rowsWanted = when (way) {
                "a call alone", "wholly within it" -> 0
                // Of the second, the call's own recording is one that may have been a call's.
                "two apps, one after the other", "its mode changes in its middle" -> 2
                else -> 1
            }
            assertEquals("$way: ${first.sensors}", rowsWanted, first.sensors.count { it is SensorRecord.Untimed })
        }
    }

    /**
     * What lies well apart from every call, or runs on both sides of one, is written as if there was none: with no call at all the
     * file differs in the day's record alone, and that in its counts and not its length.
     */
    @Test
    fun whatNoCallTouchesIsWrittenAsWithoutOne() {
        val own = recorder(at("2026-12-22T00:40:00"), at("2026-12-22T23:20:00")) +
            Step(at("2026-12-22T05:00:00")) { camera("1", inUse = true) } + Step(at("2026-12-22T23:00:30")) { camera("1", inUse = false) } +
            recorder(at("2026-12-22T03:00:00"), at("2026-12-22T03:01:00"), session = 21)
        val without = day(own).also { listed.clear() }
        fun List<Row>.masked() = map { if (it.record is SensorRecord.Calls) it.copy(bytes = it.bytes.map { 0 }) else it }
        for (a56 in listOf(false, true)) for (c in calls.dropLast(1)) {
            val file = day(own + call(c, a56 = a56)).also { listed.clear() }
            val untimed = file.sensors.count { it is SensorRecord.Untimed }
            assertEquals("the A56's own recording is one that may have been a call's", if (a56) 1 else 0, untimed)
            assertEquals("$a56 $c", without.rows.masked(), file.rows.filterNot { it.record is SensorRecord.Untimed }.masked())
        }
        assertEquals(listOf(Triple(null, "1", null), Triple(1, null, SensorUse.Silence.NEVER), Triple(1, null, SensorUse.Silence.NEVER)), without.sensors.filterIsInstance<SensorRecord.Session>().map { Triple(it.source, it.camera, it.silence) }.sortedBy { it.first ?: 0 })
        assertEquals(SensorRecord.Calls(0, 0, 0, 0, 0), without.sensors.last())
    }

    /** The test itself: a row written as its use ended, or one that told a call's time, would make two files differ. */
    @Test
    fun theComparisonSeesARowThatMoves() {
        fun one(c: Long) = day(recorder(c, c + hour)).also { listed.clear() }
        assertNotEquals(one(calls[0]).rows.map { it.batch to it.bytes.size }, one(calls[1]).rows.map { it.batch to it.bytes.size })
    }

    /** All of a day's rows go in one batch, a quarter of an hour into the next day: the record of calls, then the rest by their bytes. */
    @Test
    fun theDaysRowsGoTogetherOnceItIsOver() {
        val c = calls[1]
        fun file(first: Int, second: Int) = day(
            call(c) + recorder(c - hour, c + first * 60_000L, session = 17) + recorder(c - 2 * hour, c + second * 60_000L, session = 21),
        ).also { listed.clear() }
        val file = file(1, 2)
        val rows = file.rows.filter { it.record != null }
        assertEquals(1, rows.map { it.batch }.distinct().size)
        assertEquals("the first batch after a reading told of 00:15, its flows first", at("2026-12-23T00:16:00"), at("2026-12-22T00:20:00") + (rows[0].batch + 1) * 60_000L)
        assertEquals(listOf(at("2026-12-22T00:00:00") / 86_400_000), rows.map { it.day }.distinct())
        assertTrue(rows[0].record is SensorRecord.Calls)
        assertEquals("the flow's before them", null, file.rows.first { it.batch == rows[0].batch }.record)
        assertEquals("which ended first is not told", file.rows, file(2, 1).rows)
    }

    /** A use a call touches that runs over midnight has one row, on the day it ended: two would date the call by midnight. */
    @Test
    fun anUntimedUseOverMidnightIsOneRow() {
        val phone = SensorBench(start = at("2026-12-22T22:00:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        val file = Written(phone)
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        file.until(at("2026-12-22T22:30:00"))
        phone.mode(NORMAL)
        phone.recordings(sound(17))
        file.until(at("2026-12-23T06:00:00"))
        phone.recordings()
        file.until(at("2026-12-23T23:59:59"))
        assertEquals("the call's day alone", listOf(SensorRecord.Calls(1, 30, 0, 0, 0)), file.sensors)
        file.until(at("2026-12-24T01:00:00"))
        val use = file.sensors.filterIsInstance<SensorRecord.Untimed>().single()
        assertEquals(7 * 60 + 30, use.outsideMinutes)
        assertEquals(at("2026-12-23T00:00:00") / 86_400_000, file.rows.last { it.record is SensorRecord.Untimed }.day)
        assertEquals("with no reason, which the flows would date", listOf(FIXTURE to emptySet<Reason>()), use.inferred.candidates.map { it.app to it.reasons })
    }

    /**
     * A phone that slept over midnight: the first batch after it wakes may come before its apps are read. The day's rows wait for
     * the reading, whether or not a use does, and so never come apart.
     */
    @Test
    fun theDaysRowsWaitForAReadingOfTheNextDay() {
        for (touched in listOf(true, false)) {
            val phone = SensorBench(start = at("2026-12-22T23:50:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(60_000)
            phone.read()
            if (touched) phone.mode(IN_CALL)
            phone.pass(1_000)
            phone.recordings(sound(17))
            phone.mode(NORMAL)
            phone.pass(1_000)
            phone.recordings()
            phone.sleep(6 * hour)
            assertEquals("due as it wakes, $touched", emptyList<SensorRecord>(), phone.taken().mapNotNull { SensorRecord.parse(it.bytes) }.filter { it !is SensorRecord.Session })
            phone.read()
            val rows = phone.taken().map { SensorRecord.parse(it.bytes) }
            assertEquals(if (touched) listOf(true, false) else listOf(false, true), listOf(rows.any { it is SensorRecord.Untimed }, rows.any { it is SensorRecord.Session }))
            assertEquals(1, rows.count { it is SensorRecord.Calls })
            assertEquals("held no more", 0, phone.taken().size)
        }
    }

    /** A use told only once its day's rows are written: it waits for the next day's, so as not to stand apart and say that it came last. */
    @Test
    fun aUseToldAfterItsDayWentWaitsForTheNextDay() {
        val history = SensorHistory(object : LogClock {
            override fun now() = 0L
            override fun zone() = ZoneOffset.UTC
        })
        fun due(text: String) = at(text).let { history.due(it, it, closing = false) }.also { history.written() }.map { it.day to SensorRecord.parse(it.bytes)!!.javaClass.simpleName }
        val day = at("2026-12-22T00:00:00") / 86_400_000
        history.day(CallDay(day))
        assertEquals("a quarter of an hour, to the millisecond", 0, due("2026-12-23T00:14:59.999").size)
        assertEquals(listOf(day to "Calls"), due("2026-12-23T00:15:00"))
        history.use(SensorUse(SensorKind.MICROPHONE, 1, null, Inferred(Basis.NO_ACCESS), null, null, true, false, day, listOf(UseDay(day, outsideMs = 1))))
        assertEquals(0, due("2026-12-23T18:00:00").size)
        history.day(CallDay(day + 1))
        assertEquals(listOf(day to "Untimed", day + 1 to "Calls"), due("2026-12-24T00:15:00"))
    }

    /**
     * Two recordings told apart: a use waits for that reading where the history shows it, and goes without waiting where a call's
     * own recording was the other, since coming a reading later would tell of it.
     */
    @Test
    fun aUseWaitsForWhatTheHistoryShowsAlone() {
        for (call in listOf(false, true)) {
            val phone = SensorBench(interactive = false)
            phone.service(FIXTURE, microphone)
            phone.service("another.recorder", microphone)
            phone.pass(10_000)
            phone.recordings(sound(17))
            phone.pass(300_000)
            phone.read()
            if (call) phone.mode(IN_CALL)
            phone.recordings(silence(17), sound(21))
            phone.pass(1_000)
            phone.recordings(sound(17))
            if (call) phone.mode(NORMAL)
            phone.pass(12_000)
            phone.recordings()
            phone.pass(12_000)
            fun first() = phone.taken().mapNotNull { SensorRecord.parse(it.bytes) as? SensorRecord.Session }.filter { it.end.wall - it.start.wall > 60_000 }
                .map { it.inferred.candidates.first().app }
            assertEquals("$call", if (call) listOf("another.recorder") else emptyList(), first())
            phone.pass(60_000)
            assertEquals("the one silenced ranks the other first", if (call) emptyList() else listOf(FIXTURE), first())
        }
    }

    /** Told apart from a call's own recording first, a use is told apart for the history by the next one, well after the call. */
    @Test
    fun theHistoryRanksByTheFirstRecordingBesideItAwayFromACall() {
        val phone = SensorBench(interactive = false)
        phone.service(FIXTURE, microphone)
        phone.service("another.recorder", microphone)
        phone.service(DIALER, microphone)
        phone.pass(10_000)
        phone.recordings(sound(17))
        phone.pass(300_000)
        phone.mode(IN_CALL)
        phone.recordings(silence(17), sound(90, VOICE_COMMUNICATION))
        phone.pass(60_000)
        phone.recordings(sound(17))
        phone.mode(NORMAL)
        phone.serviceStops(DIALER)
        phone.pass(60_000)
        phone.recordings(silence(17), sound(21))
        phone.pass(60_000)
        phone.recordings(sound(17))
        phone.pass(60_000)
        phone.recordings()
        phone.pass(80_000)
        val long = phone.taken().mapNotNull { SensorRecord.parse(it.bytes) as? SensorRecord.Session }.single { it.end.wall - it.start.wall > 200_000 }
        assertEquals("the later service had the sound, so the silenced one was more likely another", listOf(DIALER, FIXTURE, "another.recorder"), long.inferred.candidates.map { it.app })
    }

    /** The phone rings while a use waits for its apps: one that ended well before the ring goes as it would without it. */
    @Test
    fun aRingHoldsBackOnlyWhatEndedBesideIt() {
        for ((ring, held) in listOf(null to false, 30_000L to false, 5_000L to true)) {
            val phone = SensorBench(interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(10_000)
            phone.read()
            phone.recordings(sound(17))
            phone.pass(1_000)
            phone.recordings()
            phone.pass(ring ?: 30_000)
            if (ring != null) phone.mode(RINGTONE)
            phone.pass(65_000)
            assertEquals("$ring", if (held) 0 else 1, phone.taken().size)
            phone.mode(NORMAL)
            assertEquals("$ring", if (held) 1 else 0, phone.taken().size)
        }
    }

    /** A use with its own times goes with the next batch once its apps are told, a row for each local day, cut at its midnights. */
    @Test
    fun aUseWithItsTimesIsCutAtEachMidnight() {
        val zone = ZoneId.of("Asia/Kathmandu")
        val phone = SensorBench(start = at("2026-12-22T22:00:00", zone), zone = zone)
        phone.front(FIXTURE)
        phone.pass(5_000)
        val start = phone.wall
        phone.recordings(sound(17, VOICE_COMMUNICATION))
        phone.pass(10_000)
        phone.screen(false, shown = FIXTURE)
        val file = Written(phone)
        file.until(at("2026-12-24T07:00:00", zone))
        phone.watch.camera("0", inUse = true, already = false)
        phone.recordings()
        val end = phone.wall
        assertEquals("nothing of it while it runs", 0, file.sensors.count { it is SensorRecord.Session })
        file.until(end + 180_000)
        val rows = file.rows.filter { it.record is SensorRecord.Session }
        val sessions = rows.map { it.record as SensorRecord.Session }
        val midnights = listOf(at("2026-12-23T00:00:00", zone), at("2026-12-24T00:00:00", zone))
        assertEquals(listOf(start to midnights[0], midnights[0] to midnights[1], midnights[1] to end), sessions.map { it.start.wall to it.end.wall })
        assertEquals(rows[0].day + 1 to rows[0].day + 2, rows[1].day to rows[2].day)
        assertEquals(at("2026-12-22T00:00:00") / 86_400_000, rows[0].day)
        assertEquals(1, rows.map { it.batch }.distinct().size)
        assertEquals(SensorRecord.Side(start, Edge.SENSOR, interactive = true, locked = false), sessions[0].start)
        assertEquals(SensorRecord.Side(midnights[0], null), sessions[0].end)
        assertEquals(SensorRecord.Side(end, Edge.SENSOR, interactive = false, locked = true), sessions[2].end)
        assertTrue(sessions.all { it.source == VOICE_COMMUNICATION && it.inferred.candidates.first().let { app -> app.app == FIXTURE && Reason.IN_USE in app.reasons } })
    }

    /** A clock set while a use runs: its start is told by the clock as it is at its end, so that its length is right. */
    @Test
    fun aClockSetMeanwhileKeepsTheLength() {
        val phone = SensorBench()
        phone.front(FIXTURE)
        phone.pass(5_000)
        phone.recordings(sound(17))
        phone.pass(60_000)
        phone.setClock(-hour)
        phone.pass(60_000)
        phone.recordings()
        val end = phone.wall
        phone.pass(20_000)
        val session = phone.taken().map { SensorRecord.parse(it.bytes) as SensorRecord.Session }.single()
        assertEquals(end - 120_000 to end, session.start.wall to session.end.wall)
    }

    /** At the stop: what runs is written to there; a day that is over goes; the day that is not over takes its counts and its uses along. */
    @Test
    fun atTheStopTheDayThatIsNotOverIsLost() {
        val phone = SensorBench(start = at("2026-12-22T23:00:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        phone.pass(60_000)
        fun touched(session: Int) {
            phone.mode(IN_CALL)
            phone.recordings(silence(session))
            phone.pass(60_000)
            phone.mode(NORMAL)
            phone.pass(120_000)
            phone.recordings()
            phone.pass(200_000)
        }
        touched(17)
        phone.pass(at("2026-12-23T00:01:00") - phone.wall)
        touched(18)
        phone.recordings(sound(19))
        phone.pass(100_000)
        phone.read()
        assertEquals("not a quarter of an hour into the next", 0, phone.taken().size)
        phone.watch.stop()
        val rows = phone.taken()
        val records = rows.map { SensorRecord.parse(it.bytes) }
        assertEquals(1 to 1, records.count { it is SensorRecord.Calls } to records.count { it is SensorRecord.Untimed })
        val running = records.filterIsInstance<SensorRecord.Session>().single()
        assertEquals(Edge.LOG, running.end.by)
        assertEquals(FIXTURE, running.inferred.candidates.single().app)
        assertEquals("the untimed one and the counts are yesterday's", rows.last().day - 1, rows.first { SensorRecord.parse(it.bytes) is SensorRecord.Calls }.day - 1)
        assertEquals("nothing after", 0, phone.taken().size)
    }

    /** Where no reading came before the log ended, the history says that the app was not told, never that it comes in a moment. */
    @Test
    fun whatWasNeverToldSaysSo() {
        val phone = SensorBench()
        phone.recordings(sound(17))
        phone.pass(500)
        phone.watch.stop()
        val inferred = phone.taken().map { SensorRecord.parse(it.bytes) as SensorRecord.Session }.single().inferred
        assertEquals(Inferred(Basis.NOT_TOLD), inferred)
        assertEquals(Said.NOT_ANSWERED, inferred.said)
    }

    /**
     * Why no app is known would date a use without times, as "before the first unlock" does: it says only that none was told, or
     * that there is no usage access.
     */
    @Test
    fun whyNoAppIsKnownDatesNoCall() {
        for ((why, said) in listOf(States.LOCKED to Basis.NOT_TOLD, ReadingRules.REFUSED to Basis.NOT_TOLD, States.NO_ACCESS to Basis.NO_ACCESS)) {
            val phone = SensorBench(start = at("2026-12-22T23:00:00"), knows = why)
            phone.mode(IN_CALL)
            phone.recordings(silence(17))
            phone.pass(60_000)
            phone.mode(NORMAL)
            phone.pass(60_000)
            phone.recordings()
            phone.camera("0", inUse = true)
            val file = Written(phone)
            file.until(at("2026-12-23T00:30:00"))
            assertEquals(said, file.sensors.filterIsInstance<SensorRecord.Untimed>().single().inferred.basis)
        }
    }

    /** A wipe, or a retention chosen: nothing of before is written after, and what runs begins there; today's counts anew. */
    @Test
    fun theHistoryBeginsAnewAtAWipe() {
        val phone = SensorBench(start = at("2026-12-22T20:00:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        phone.pass(10_000)
        phone.camera("0", inUse = true)
        phone.pass(1_000)
        phone.camera("0", inUse = false)
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        phone.pass(60_000)
        phone.mode(NORMAL)
        phone.pass(200_000)
        phone.recordings(silence(17), sound(18))
        phone.pass(60_000)
        phone.recordings(sound(18))
        phone.pass(100_000)
        phone.recordings(silence(18))
        phone.pass(1_000)
        phone.recordings(sound(18))
        phone.camera("1", inUse = true)
        phone.pass(1_000)
        phone.camera("1", inUse = false)
        phone.watch.rows.forget()
        val from = phone.wall
        phone.pass(hour)
        phone.recordings()
        phone.pass(100_000)
        val file = Written(phone)
        file.until(at("2026-12-23T01:00:00"))
        val session = file.sensors.filterIsInstance<SensorRecord.Session>().single()
        assertEquals(SensorRecord.Side(from, Edge.LOG, interactive = false, locked = true), session.start)
        assertEquals("a silence of before is not told", SensorUse.Silence.NEVER, session.silence)
        assertEquals(listOf(SensorRecord.Calls(0, 0, 0, 0, 0)), file.sensors.filterIsInstance<SensorRecord.Calls>())
        assertEquals("nor the use a call touched", 0, file.sensors.count { it is SensorRecord.Untimed })
        assertTrue("Now keeps its sessions", phone.sessions().size >= 4)
    }

    /**
     * A write that fails lets go of nothing: the same rows come with the next batch, in one batch still, with what fell due
     * since; and a wipe between the two forgets them.
     */
    @Test
    fun whatWasNotWrittenComesAgain() {
        for (wiped in listOf(false, true)) {
            val phone = SensorBench(start = at("2026-12-22T22:00:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(10_000)
            phone.mode(IN_CALL)
            phone.recordings(silence(17))
            phone.pass(60_000)
            phone.mode(NORMAL)
            phone.pass(200_000)
            phone.recordings(sound(18))
            phone.pass(60_000)
            phone.recordings()
            phone.pass(at("2026-12-23T00:20:00") - phone.wall)
            phone.read()
            fun kinds(rows: List<HeldRow>) = rows.map { SensorRecord.parse(it.bytes)!!.javaClass.simpleName }
            val first = phone.watch.rows.due()
            assertEquals(listOf("Session", "Calls", "Untimed"), kinds(first))
            phone.recordings(sound(19))
            phone.pass(60_000)
            phone.recordings()
            phone.pass(80_000)
            if (wiped) phone.watch.rows.forget()
            val again = phone.watch.rows.due()
            assertEquals("$wiped", if (wiped) emptyList() else listOf("Session", "Session", "Calls", "Untimed"), kinds(again))
            if (!wiped) assertTrue("the same rows", first.map { it.bytes.toList() }.all { row -> again.any { it.bytes.toList() == row } })
            phone.watch.rows.written()
            assertEquals("held no more", 0, phone.watch.rows.due().size)
        }
    }

    /** A disk that stays full: what waits keeps its bound, and the day says how many were left out. */
    @Test
    fun whatIsNeverWrittenKeepsItsBound() {
        val history = SensorHistory(object : LogClock {
            override fun now() = 0L
            override fun zone() = ZoneOffset.UTC
        })
        val noon = at("2026-12-22T12:00:00")
        val day = noon / 86_400_000
        fun moment(ms: Long) = Moment(ms, ms, false, true, 0)
        fun use(n: Int, timed: Boolean) = SensorUse(
            SensorKind.CAMERA, null, "$n", Inferred(Basis.NO_ACCESS), null,
            if (timed) SensorUse.Times(moment(noon - n * 1_000L), Edge.SENSOR, moment(noon), Edge.SENSOR) else null, !timed, false, day,
            if (timed) emptyList() else listOf(UseDay(day, outsideMs = n * 60_000L)),
        )
        history.day(CallDay(day, recordings = 1, microphoneMs = 60_000))
        fun due() = history.due(noon + 24 * hour, noon + 24 * hour, closing = false).map { SensorRecord.parse(it.bytes) }
        repeat(3) { round ->
            for (n in 1..100) for (timed in listOf(true, false)) history.use(use(round * 100 + n, timed))
            due()
        }
        history.day(CallDay(day, recordings = 1, microphoneMs = 60_000))
        history.leftOut(day)
        val rows = due()
        assertEquals(SensorHistory.MOST, rows.count { it is SensorRecord.Session })
        assertEquals("the longest", (45..300).toSet(), rows.filterIsInstance<SensorRecord.Untimed>().map { it.outsideMinutes }.toSet())
        assertEquals(listOf(SensorRecord.Calls(2, 2, 0, 0, 44 + 44 + 1)), rows.filterIsInstance<SensorRecord.Calls>())
    }

    /** Asking for what is due takes no more memory than the rows are long, however many wait (the review's minor 5). */
    @Test
    fun aRecordTakesNoMoreRoomThanItNeeds() {
        val apps = Inferred(Basis.EVENTS, List(6) { Candidate("com.example.app$it", setOf(Reason.SERVICE), true) })
        val record = SensorRecord.Untimed(SensorKind.MICROPHONE, 1, 2, 3, apps)
        record.bytes()
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = bean.currentThreadAllocatedBytes
        repeat(100) { record.bytes() }
        val each = (bean.currentThreadAllocatedBytes - before) / 100
        assertTrue("$each bytes for ${record.bytes().size}", each < 4_000)
    }

    /** The tunnel stops while the phone rings: whether a call came of it is not known, so what began or ended since has no time. */
    @Test
    fun aStopWhileThePhoneRingsWritesNoTimeOfIt() {
        for ((ring, timed) in listOf(null to 2, 5_000L to 1, 40_000L to 0, SensorLog.RING_MS + 1_000 to 2)) {
            val phone = SensorBench(start = at("2026-12-22T10:00:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(60_000)
            phone.recordings(sound(17))
            phone.pass(200_000)
            fun ringAt(ms: Long) = if (ring == ms) phone.mode(RINGTONE) else Unit
            ringAt(SensorLog.RING_MS + 1_000)
            phone.pass(SensorLog.RING_MS + 1_000 - 40_000)
            ringAt(40_000)
            phone.pass(15_000)
            phone.recordings()
            phone.pass(20_000)
            ringAt(5_000)
            phone.pass(2_000)
            phone.recordings(sound(18))
            phone.pass(3_000)
            phone.watch.stop()
            assertEquals("$ring", timed, phone.taken().count { SensorRecord.parse(it.bytes) is SensorRecord.Session })
        }
    }

    /** Under the profile nothing waits to be written, and turning it on forgets what did. */
    @Test
    fun underTheProfileNothingWaits() {
        val phone = SensorBench(start = at("2026-12-22T20:00:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        phone.pass(10_000)
        phone.recordings(sound(17))
        phone.pass(100_000)
        phone.recordings()
        phone.pass(100_000)
        phone.recordings(sound(18))
        phone.snapshot()
        phone.watch.follow(true)
        phone.recordings()
        val file = Written(phone)
        file.until(at("2026-12-23T03:00:00"))
        phone.watch.stop()
        assertEquals(emptyList<SensorRecord>(), file.sensors)
        assertEquals(0, phone.taken().size)
    }

    /** Of too many the shortest are left out, and the day says how many. */
    @Test
    fun aFloodLeavesOutTheShortest() {
        val phone = SensorBench(start = at("2026-12-22T20:00:00"))
        phone.pass(5_000)
        fun flood() {
            phone.recordings(sound(1))
            phone.pass(hour / 60)
            repeat(SensorHistory.MOST + 5) {
                phone.recordings(sound(1), sound(100 + it))
                phone.pass(50)
                phone.recordings(sound(1))
            }
            phone.recordings()
        }
        flood()
        phone.pass(200_000)
        val timed = phone.taken().map { SensorRecord.parse(it.bytes) as SensorRecord.Session }
        assertEquals(SensorHistory.MOST, timed.size)
        assertTrue("the long one stays", timed.any { it.end.wall - it.start.wall > 60_000 })
        phone.mode(IN_CALL)
        phone.pass(1)
        phone.mode(IN_COMMUNICATION)
        flood()
        phone.mode(NORMAL)
        val file = Written(phone)
        file.until(at("2026-12-23T01:00:00"))
        assertEquals(SensorHistory.MOST, file.sensors.count { it is SensorRecord.Untimed })
        assertEquals("six of each", 12, file.sensors.filterIsInstance<SensorRecord.Calls>().single().leftOut)
        assertEquals(2, file.sensors.filterIsInstance<SensorRecord.Untimed>().maxOf { it.maybeMinutes })
    }

    /** What waits for its apps has a bound too, and past it the shortest goes rather than one before its time. */
    @Test
    fun aFloodThatWaitsForItsAppsKeepsItsBound() {
        val phone = SensorBench(start = at("2026-12-22T20:00:00"))
        phone.recordings(sound(1))
        phone.pass(500)
        repeat(SensorLog.MAX_WAITING + 3) {
            phone.recordings(sound(1), sound(100 + it))
            phone.pass(1)
            phone.recordings(sound(1))
        }
        phone.recordings()
        assertEquals("none before its time", 0, phone.uses.size)
        phone.pass(60_000)
        phone.snapshot()
        assertEquals(SensorLog.MAX_WAITING, phone.uses.size)
        assertTrue(phone.uses.any { it.times!!.let { times -> times.end.elapsed - times.start.elapsed } > 500 })
        val file = Written(phone)
        file.until(at("2026-12-23T01:00:00"))
        assertEquals("told of, as those the queue leaves out", 3 + 1 + SensorLog.MAX_WAITING - SensorHistory.MOST, file.sensors.filterIsInstance<SensorRecord.Calls>().single().leftOut)
    }

    /** A clock set back into a day whose record waits: the day has one record, with both parts of its counts. */
    @Test
    fun aDayMetTwiceHasOneRecord() {
        val phone = SensorBench(start = at("2026-12-22T23:50:00"), interactive = false)
        fun call(session: Int) {
            phone.mode(IN_CALL)
            phone.recordings(silence(session))
            phone.pass(60_000)
            phone.recordings()
            phone.mode(NORMAL)
        }
        call(17)
        phone.pass(at("2026-12-23T00:05:00") - phone.wall)
        phone.snapshot()
        phone.setClock(-600_000)
        call(18)
        val file = Written(phone)
        file.until(at("2026-12-23T01:00:00"))
        assertEquals(listOf(SensorRecord.Calls(2, 2, 0, 0, 0)), file.sensors.filterIsInstance<SensorRecord.Calls>())
    }

    /** A day past retention is not written: with a retention of a day, neither the day's record nor a use without times ever is. */
    @Test
    fun aDayPastRetentionIsNotWritten() {
        val phone = SensorBench(start = at("2026-12-22T23:00:00"), interactive = false)
        val today = at("2026-12-23T00:00:00") / 86_400_000
        val file = Written(phone, first = today)
        phone.pass(20_000)
        phone.recordings(sound(17))
        file.until(at("2026-12-23T00:30:00"))
        phone.recordings()
        file.until(at("2026-12-23T01:00:00"))
        assertEquals("the part of today alone", listOf(at("2026-12-23T00:00:00")), file.sensors.map { (it as SensorRecord.Session).start.wall })
    }
}
