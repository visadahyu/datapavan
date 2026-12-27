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
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.HELPER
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
        follow = if (recordOn) BenchRecord(phone) { if (it == 90) DIALER else "app$it" } else null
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
        follow?.heard(listed.values.toList())
        recordings(*listed.values.toTypedArray())
    }

    /** Whether the optional mode is on in [day], and Android's record beside it, of an app for each audio session. */
    private var recordOn = false
    private var follow: BenchRecord? = null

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

    /** Pieces of [chunk] ms back to back, a fifth of a second between two. */
    private fun pieces(from: Long, to: Long, chunk: Long, session: Int = 17, gap: Long = 200) =
        (from until to step chunk).flatMap { recorder(it, it + chunk - gap, session) }

    private fun Written.day(day: String): SensorRecord.Day? =
        rows.filter { it.day == at("${day}T00:00:00") / 86_400_000 }.mapNotNull { it.record as? SensorRecord.Day }.singleOrNull()

    private val nothing = SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), emptyList())

    /** Calls through the day, the last so late that what it touches ends seconds before midnight. */
    private val calls = listOf("2026-12-22T01:07:00", "2026-12-22T09:30:20", "2026-12-22T12:00:00", "2026-12-22T21:44:50").map(::at)

    /**
     * Each way a recording lies to a call, the call at four times of the day: the files are the same to the byte, rows, order,
     * sizes, days and batches, whatever is in the rows. So none of it says when the call was.
     */
    @Test
    fun theFileIsTheSameWheneverTheCallWas() {
        val length = 600_000L
        val (dawn, night) = at("2026-12-22T00:30:00") to at("2026-12-22T23:30:00")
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
            // The review's M1 to M3 (2026-12-23).
            "a recorder in pieces of a minute, all day" to { c -> call(c) + pieces(dawn, night, 60_000) },
            "a recorder in pieces of five minutes, all day" to { c -> call(c, a56 = true) + pieces(dawn, night, 300_000) },
            "a recorder in pieces that a call ends" to { c -> call(c) + pieces(c - 1_800_000, c + 30_000, 300_000) },
            "one recording, all day" to { c -> call(c, a56 = true) + recorder(dawn, night) },
            // The reasons a day's record keeps: the same whenever the call was.
            "beside an accessibility service, the assistant and the keyboard" to { c ->
                call(c) + settings(dawn - 60_000) + recorder(c - hour / 2, c + 60_000)
            },
        )
        val whole = setOf("a recorder in pieces of a minute, all day", "a recorder in pieces of five minutes, all day", "one recording, all day")
        for ((way, steps) in ways) {
            val files = calls.map { c -> day(steps(c)).also { listed.clear() } }
            val first = files.first()
            for ((file, c) in files.zip(calls)) assertEquals("$way, at $c", first.rows, file.rows)
            val times = first.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall to it.end.wall }
            assertEquals("$way: no time but its own", if (way in whole) 1 else 0, times.size)
            if (way in whole) assertTrue("$way: $times", times.single().let { (from, to) -> from == dawn && night - to <= 200 })
            assertEquals("$way: the day's record", 1, first.sensors.count { it is SensorRecord.Day })
            val day = first.sensors.filterIsInstance<SensorRecord.Day>().single()
            val told = when (way) {
                "a call alone", "wholly within it", "a recorder in pieces of a minute, all day" -> 0
                // Of the third, the call's own recording is one that may have been a call's.
                "two apps, one after the other", "its mode changes in its middle" -> 2
                else -> 1
            }
            assertTrue("$way: $day", day.touched.size <= told && (day.touched.isEmpty() == (told == 0)))
            assertEquals("$way: nothing ran on", emptyList<SensorRecord.Running>(), day.running)
        }
    }

    /** A call through an app is no call of the phone's: its recording keeps its times in the file, for as long as the log is kept. */
    @Test
    fun aCallThroughAnAppKeepsItsTimes() {
        val from = at("2026-12-22T10:00:00")
        val file = day(listOf(Step(from - 2_000) { mode(IN_COMMUNICATION) }) + recorder(from, from + 600_000, source = VOICE_COMMUNICATION) + Step(from + 601_000) { mode(NORMAL) })
        val use = file.sensors.filterIsInstance<SensorRecord.Session>().single()
        assertEquals(from to from + 600_000, use.start.wall to use.end.wall)
        assertEquals("said of its source", VOICE_COMMUNICATION, use.source)
    }

    /**
     * What lies well apart from every call, or runs on both sides of one, in one piece or in many, is written as if there was
     * none: with no call at all, with one or with three, the files have the same rows of the same sizes in the same batches,
     * and differ within the day's record alone. A call that recorded nothing itself is not even in that (the review's M2).
     */
    @Test
    fun whatNoCallTouchesIsWrittenAsWithoutOne() {
        val long = recorder(at("2026-12-22T00:40:00"), at("2026-12-22T23:20:00")) +
            Step(at("2026-12-22T05:00:00")) { camera("1", inUse = true) } + Step(at("2026-12-22T23:00:30")) { camera("1", inUse = false) } +
            recorder(at("2026-12-22T03:00:00"), at("2026-12-22T03:01:00"), session = 21, source = SensorBench.CAMCORDER)
        val inPieces = pieces(at("2026-12-22T00:40:00"), at("2026-12-22T23:20:00"), 120_000)
        fun List<Row>.masked() = map { if (it.record is SensorRecord.Day) it.copy(bytes = it.bytes.map { 0 }) else it }
        for (own in listOf(long, inPieces)) {
            val without = day(own).also { listed.clear() }
            assertEquals(nothing, without.sensors.last())
            for (a56 in listOf(false, true)) for (times in listOf(calls.take(1), calls.subList(1, 2), calls.dropLast(1))) {
                val file = day(own + times.flatMap { call(it, a56 = a56) }).also { listed.clear() }
                assertEquals("$a56 $times", without.rows.masked(), file.rows.masked())
                val day = file.sensors.last() as SensorRecord.Day
                assertEquals("how many calls there were is told by the day's count alone", if (a56) 1 else 0, day.touched.size)
                assertEquals(if (a56) 0 to 0 else times.size to 10 * times.size, day.recordings to day.microphoneMinutes)
            }
            val silent = day(own + calls.dropLast(1).flatMap { c -> call(c).filterNot { it.at == c + 4_000 || it.at == c + 598_200 } }).also { listed.clear() }
            assertEquals("the day's counts point at no recording that has its times", without.rows, silent.rows)
        }
    }

    /**
     * A recorder's pieces are one use whatever their audio sessions. Android 11 counts these from the beginning each time its audio
     * server starts again, so that a piece has the number of the one before the last: the last of twelve was then a use of its own,
     * without its times (run 51315879941, the first list).
     */
    @Test
    fun aRecordersPiecesAreOneUseWhateverTheirAudioSessions() {
        val c = calls[1]
        val call = listOf(Step(c - 2_000) { mode(RINGTONE) }, Step(c) { mode(IN_CALL) }, Step(c + 11_000) { mode(NORMAL) })
        val sessions = mapOf(
            "as Android 11 gave them" to listOf(241, 249, 9, 17, 65, 9, 9, 25, 9, 17, 9, 17),
            "two by turns" to List(12) { if (it % 2 == 0) 17 else 25 },
            "three by turns" to List(12) { 17 + it % 3 },
            "each its own" to List(12) { 100 + it },
            "one" to List(12) { 17 },
        )
        for ((way, numbers) in sessions) for (gap in listOf(20L, 1_500L, -500L)) for (chunk in listOf(5_000L, 3_000L)) {
            // Two of one number at once are told apart by nothing (SensorLog.recordings).
            if (gap < 0 && numbers.zipWithNext().any { (one, next) -> one == next }) continue
            val from = c - 21_000
            val count = if (chunk == 5_000L) 1 else 2
            val all = List(count) { numbers }.flatten()
            val file = day(call + all.flatMapIndexed { i, session -> recorder(from + i * (chunk + gap), from + i * (chunk + gap) + chunk, session) })
            listed.clear()
            val whole = file.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall - from to it.end.wall - from }
            assertEquals("$way, $gap ms between pieces of $chunk", listOf(0L to all.lastIndex * (chunk + gap) + chunk), whole)
            assertEquals("$way, $gap: no piece is told of as a call's", nothing, file.sensors.last())
        }
    }

    /** Of two recordings at once the audio session tells which goes on: the call's own, begun as one piece ends, does not end a recorder's use. */
    @Test
    fun aCallsOwnRecordingBegunBetweenTwoPiecesIsNoneOfThem() {
        val c = calls[1]
        for (before in listOf(-100L, 100L, 900L)) {
            // The call's own recording begins, at four seconds, so long before one of the pieces ends, or after it.
            val first = c + 4_000 + before - 59_800 - 30 * 60_000
            val pieces = (0 until 120).flatMap { i ->
                (first + i * 60_000L).let { recorder(it, it + 59_800, session = 17, source = VOICE_COMMUNICATION) }
            }
            // It ends well away from any piece's beginning.
            val file = day(call(c, length = 630_000) + pieces).also { listed.clear() }
            val whole = file.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall to it.end.wall }
            assertEquals("$before ms", listOf(first to first + 119 * 60_000L + 59_800), whole)
        }
    }

    /**
     * The call's own recording can be of the recorder's source and end some seconds after the call. It takes no piece of the recorder's
     * that begins then: the recorder's times would end there, just after the call. It has its times whole, or none.
     */
    @Test
    fun aCallsOwnRecordingThatOutlastsItCutsNoRecorder() {
        val c = calls[1]
        val length = 600_000L
        for (chunk in listOf(20_000L, 60_000L)) for (ownNumber in listOf(true, false)) for (ends in listOf(-1_800L, 500L, 2_000L, 5_000L, 9_000L)) {
            val told = (0 until 10).map { phase ->
                val from = c - 1_800_000 + phase * chunk / 10
                val count = (3_600_000 / chunk).toInt()
                val pieces = (0 until count).flatMap { i ->
                    (from + i * chunk).let { recorder(it, it + chunk - 200, session = if (ownNumber) 17 else 200 + i, source = VOICE_COMMUNICATION) }
                }
                val call = listOf(
                    Step(c - 30_000) { mode(RINGTONE) },
                    Step(c) {
                        service(DIALER, microphone)
                        mode(IN_CALL)
                    },
                    Step(c + 4_000) { recording(90, sound(90, VOICE_COMMUNICATION)) },
                    Step(c + length) { mode(NORMAL) },
                    Step(c + length + ends) { recording(90, null) },
                    Step(c + length + ends + 100) { serviceStops(DIALER) },
                )
                val file = day(call + pieces).also { listed.clear() }
                val times = file.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall - c to it.end.wall - c }
                val whole = listOf(from - c to from - c + count * chunk - 200)
                assertTrue("$chunk $ownNumber $ends, phase $phase: $times of $whole", times.isEmpty() || times == whole)
                times.size
            }
            assertTrue("$chunk $ownNumber $ends: some have them", told.sum() > 0)
        }
    }

    /**
     * A recorder begun in a call goes on in its next piece, though another app's recording ends beside it: left to that, which cannot go
     * on in it, the piece would begin a use of its own, and its time tell of the call before.
     */
    @Test
    fun aRecorderBegunInACallKeepsItsPiecesBesideAnotherApps() {
        val c = calls[1]
        val other = "another.recorder"
        val steps = listOf(Step(c) { mode(IN_CALL) }, Step(c + 600_000) { mode(NORMAL) }, Step(c + 60_000) { service(other, microphone) }) +
            // It ends between two of the pieces: three seconds after the one, two before the other.
            recorder(c - 1_800_000, c + 903_000) + Step(c + 903_000) { serviceStops(FIXTURE) } +
            (0 until 31).flatMap { (c + 65_000 + it * 60_000L).let { from -> recorder(from, from + 55_000, session = 21) } }
        val times = day(steps).also { listed.clear() }.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall - c to it.end.wall - c }
        assertEquals("the other app's alone, across the call", listOf(-1_800_000L to 903_000L), times)
    }

    /** On a phone like the A56 the day's calls are told together, whatever other app ran beside each (the review's M3). */
    @Test
    fun aDaysCallsAreToldTogether() {
        val apps = listOf("com.example.mail", "com.example.maps", "com.example.reader")
        val steps = calls.dropLast(1).zip(apps).zip(listOf(2L, 11L, 47L)).flatMap { (one, minutes) ->
            call(one.first, minutes * 60_000, a56 = true) + Step(one.first - 60_000) { service(one.second, microphone) } +
                Step(one.first + minutes * 60_000) { serviceStops(one.second) }
        }
        val day = day(steps).also { listed.clear() }.sensors.single() as SensorRecord.Day
        assertEquals("its own mode went to any app's after a second", 0 to 0, day.recordings to day.microphoneMinutes)
        val told = day.touched.single()
        assertEquals("an hour less six seconds of each", 60, told.maybeMinutes)
        assertEquals(DIALER, told.inferred.candidates.first().app)
        assertTrue("every app that was one of any call's", told.inferred.candidates.map { it.app }.containsAll(apps))
    }

    /** The test itself: a row written as its use ended, or one that told a call's time, would make two files differ. */
    @Test
    fun theComparisonSeesARowThatMoves() {
        fun one(c: Long) = day(recorder(c, c + hour)).also { listed.clear() }
        assertNotEquals(one(calls[0]).rows.map { it.batch to it.bytes.size }, one(calls[1]).rows.map { it.batch to it.bytes.size })
    }

    /** The day's record goes a quarter of an hour into the next day, after that batch's flows; of two that a call ended, it does not say which came first. */
    @Test
    fun theDaysRecordGoesOnceItIsOver() {
        val c = calls[1]
        fun file(first: Int, second: Int) = day(
            call(c) + recorder(c - hour, c + first * 60_000L, session = 17) + recorder(c - 2 * hour, c + second * 60_000L, session = 21, source = SensorBench.CAMCORDER),
        ).also { listed.clear() }
        val file = file(1, 2)
        val row = file.rows.single { it.record != null }
        assertEquals("the first batch after a reading told of 00:15", at("2026-12-23T00:16:00"), at("2026-12-22T00:20:00") + (row.batch + 1) * 60_000L)
        assertEquals("the flow's before it", null, file.rows.first { it.batch == row.batch }.record)
        assertEquals(at("2026-12-22T00:00:00") / 86_400_000, row.day)
        assertEquals("which ended first is not told", file.rows, file(2, 1).rows)
        val told = (row.record as SensorRecord.Day).touched.single()
        assertEquals("three hours of the two", 180, told.outsideMinutes)
    }

    /** The uses of each app are told of by themselves, in the order of the apps' names, a camera's after the recordings. */
    @Test
    fun eachAppsUsesAreToldTogether() {
        val c = calls[1]
        val apps = listOf("z.recorder", "a.recorder")
        val steps = calls.dropLast(1).flatMap { at -> call(at, a56 = true) } + apps.flatMapIndexed { i, app ->
            listOf(
                Step(c - 200_000L * (2 - i)) { service(app, microphone) }, Step(c - 200_000L * (2 - i) + 5_000) { recording(30 + i, sound(30 + i, 5 + i)) },
                Step(c - 200_000L * (2 - i) + 10_000) { serviceStops(app) }, Step(c + 60_000 * (i + 1)) { recording(30 + i, null) },
            )
        } + Step(c + 2 * hour) { mode(IN_CALL) } + Step(c + 2 * hour + 1_000) { camera("0", inUse = true) } +
            Step(c + 2 * hour + 60_000) { mode(NORMAL) } + Step(c + 2 * hour + 120_000) { camera("0", inUse = false) }
        val day = day(steps).also { listed.clear() }.sensors.single() as SensorRecord.Day
        assertEquals(
            listOf(SensorKind.MICROPHONE to "a.recorder", SensorKind.MICROPHONE to DIALER, SensorKind.MICROPHONE to "z.recorder", SensorKind.CAMERA to FIXTURE),
            day.touched.map { it.kind to it.inferred.candidates.first().app },
        )
        assertEquals(1 to 1, day.cameras to day.cameraMinutes)
    }

    /** Minutes in steps, never fewer than there were: beside a camera's own times a recording's would date the call to the minute. */
    @Test
    fun theMinutesAreInCoarseSteps() {
        val steps = listOf(0L to 0, 1L to 1, 60_000L to 1, 60_001L to 5, 5 * 60_000L to 5, 6 * 60_000L to 15, 16 * 60_000L to 30, 31 * 60_000L to 60, 61 * 60_000L to 120, 7 * hour + 1 to 480)
        for ((ms, minutes) in steps) assertEquals("$ms", minutes, SensorHistory.coarse(ms))
        val start = at("2026-12-22T10:00:00")
        val told = listOf(16, 20, 24, 29).map { minutes ->
            val c = start + minutes * 60_000L
            val file = day(call(c) + Step(start) { camera("0", inUse = true) } + Step(start + 40 * 60_000) { camera("0", inUse = false) } + recorder(start, c + 1_000)).also { listed.clear() }
            file.rows
        }
        assertEquals("a call anywhere in a quarter of an hour", 1, told.toSet().size)
    }

    /** A use a call touches that runs over midnight is told of on the day it ended: on two it would date the call by midnight. */
    @Test
    fun aUseWithoutTimesOverMidnightIsOfTheDayItEnded() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"), interactive = false)
        phone.service(FIXTURE, microphone)
        val file = Written(phone)
        file.until(at("2026-12-22T22:00:00"))
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        file.until(at("2026-12-22T22:30:00"))
        phone.mode(NORMAL)
        phone.recordings(sound(17))
        file.until(at("2026-12-23T07:00:00"))
        phone.recordings()
        file.until(at("2026-12-24T01:00:00"))
        val app = Inferred(Basis.EVENTS, listOf(Candidate(FIXTURE, emptySet(), granted = true)))
        assertEquals("that it still ran", nothing.copy(running = listOf(SensorRecord.Running(SensorKind.MICROPHONE, app))), file.day("2026-12-22"))
        assertEquals(
            "eight and a half hours, with no reason, which the flows would date",
            SensorRecord.Day(1, 30, 0, 0, 0, listOf(SensorRecord.Touched(SensorKind.MICROPHONE, 540, 0, 0, app)), emptyList()), file.day("2026-12-23"),
        )
    }

    /** The phone from [at] on: its screen on, an accessibility service of [helper]'s, an assistant and a keyboard. */
    private fun settings(at: Long, helper: String = HELPER) = listOf(
        Step(at) {
            namedNow = Named(assistant = SensorBench.ASSISTANT, accessibility = setOf(helper), keyboard = SensorBench.KEYS)
            screen(true)
        },
    )

    /**
     * Of each app a day's record keeps whether it was the assistant, the keyboard or an accessibility service, by which it can use a
     * sensor at any time; and never that it was active, not where it was both either, since the connections say when that was.
     */
    @Test
    fun aDaysRecordKeepsWhatThePhoneWasSetToAlone() {
        val c = calls[1]
        val (at, night) = c - hour to at("2026-12-22T23:50:00")
        val active = mapOf<String, List<Step>>(
            "never active" to emptyList(),
            "on the screen" to listOf(Step(c - hour / 2 - 30_000) { front(HELPER) }),
            "a service of the sensor's" to listOf(Step(c - hour / 2 - 30_000) { service(HELPER, microphone) }),
            "just left" to listOf(Step(c - hour / 2 - 60_000) { front(HELPER) }, Step(c - hour / 2 - 30_000) { front(SensorBench.LAUNCHER, from = HELPER) }),
        )
        fun reasons(names: Inferred) = names.candidates.associate { it.app to it.reasons }
        val settings = mapOf(
            HELPER to setOf(Reason.ACCESSIBILITY), SensorBench.ASSISTANT to setOf(Reason.ASSISTANT), SensorBench.KEYS to setOf(Reason.KEYBOARD),
            FIXTURE to emptySet(), SensorBench.LAUNCHER to emptySet(),
        )
        for ((way, steps) in active) {
            // One use that ends in the call, and one of another source that runs on over midnight.
            val file = day(settings(at) + steps + call(c) + recorder(c - hour / 2, c + 60_000) + recorder(night, night + hour, session = 21, source = SensorBench.CAMCORDER))
            listed.clear()
            val day = file.day("2026-12-22")!!
            for ((what, told) in mapOf("touched" to day.touched.map { it.inferred }, "running" to day.running.map { it.inferred })) {
                assertTrue("$way, $what", told.isNotEmpty())
                for (one in told.map(::reasons)) {
                    assertTrue("$way, $what: $one", one.keys.containsAll(settings.keys - SensorBench.LAUNCHER))
                    for ((app, why) in one) if (app != DIALER) assertEquals("$way, $what: $app", settings[app], why)
                }
            }
        }
        // Told together: what held at any of them.
        val turnedOn = settings(c + hour)
        val both = calls.subList(1, 3).flatMap { call(it) + recorder(it - hour / 2, it + 60_000) }
        val day = day(both + turnedOn).also { listed.clear() }.day("2026-12-22")!!
        assertEquals(setOf(Reason.ACCESSIBILITY), reasons(day.touched.single().inferred)[HELPER])
        assertEquals(emptySet<Reason>(), reasons(day.touched.single().inferred)[FIXTURE])
        assertEquals("with none set, none is told", setOf(emptySet<Reason>()), day(both).also { listed.clear() }.day("2026-12-22")!!.touched.flatMap { reasons(it.inferred).values }.toSet())
    }

    /** A recorder that never stops is in each day's record, and so in the history whatever ends the process (the review's M4). */
    @Test
    fun whatRunsOnIsInEachDaysRecord() {
        for (chunk in listOf(0L, 60_000L)) {
            val phone = SensorBench(start = at("2026-12-22T07:00:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(10_000)
            val file = Written(phone)
            phone.camera("0", inUse = true)
            var wall = at("2026-12-22T08:00:00")
            file.until(wall)
            phone.recordings(sound(17))
            while (chunk > 0 && wall < at("2026-12-24T08:00:00")) {
                file.until(wall + chunk - 200)
                phone.recordings()
                file.until(wall + chunk)
                phone.recordings(sound(17))
                wall += chunk
            }
            file.until(at("2026-12-24T08:00:00"))
            for (day in listOf("2026-12-22", "2026-12-23")) {
                val told = file.day(day)!!.running
                assertEquals("$chunk $day", listOf(SensorKind.MICROPHONE to FIXTURE, SensorKind.CAMERA to FIXTURE), told.map { it.kind to it.inferred.candidates.single().app })
                assertEquals(emptySet<Reason>(), told.first().inferred.candidates.single().reasons)
            }
            assertEquals("no time of it yet", 0, file.sensors.count { it is SensorRecord.Session })
        }
    }

    /** Pieces that end just before midnight and go on just after it: the recorder ran on, though nothing did at the moment itself. */
    @Test
    fun aRecorderBetweenTwoPiecesAtMidnightRanOn() {
        for ((after, ranOn) in listOf(3_000L to true, 30_000L to false)) {
            val midnight = at("2026-12-23T00:00:00")
            val file = day(recorder(midnight - hour, midnight - 2_000) + recorder(midnight + after, midnight + 600_000)).also { listed.clear() }
            assertEquals("$after", if (ranOn) listOf(FIXTURE) else emptyList(), file.day("2026-12-22")!!.running.map { it.inferred.candidates.single().app })
            assertEquals("$after", 2, file.sensors.count { it is SensorRecord.Session })
        }
    }

    /**
     * A day the log ran less than six hours of has no record, nor is anything of it told elsewhere: a tunnel started ten minutes
     * before midnight would date a call to them. The hours count from the start, a wipe or a retention chosen; a stop is a day's end.
     */
    @Test
    fun aDayOfFewHoursHasNoRecord() {
        fun file(start: String, forget: String? = null, stop: String? = null): List<HeldRow> {
            val phone = SensorBench(start = at(start), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(10_000)
            phone.mode(IN_CALL)
            phone.recordings(silence(17))
            phone.pass(60_000)
            phone.mode(NORMAL)
            phone.pass(60_000)
            phone.recordings()
            if (forget != null) {
                phone.pass(at(forget) - phone.wall)
                phone.watch.rows.forget()
            }
            phone.pass(at(stop ?: "2026-12-23T00:30:00") - phone.wall)
            if (stop != null) phone.watch.stop() else phone.read()
            return phone.taken()
        }
        val day = at("2026-12-22T00:00:00") / 86_400_000
        fun touched(rows: List<HeldRow>) = rows.map { it.day to (SensorRecord.parse(it.bytes) as SensorRecord.Day).touched.size }
        assertEquals("ten minutes before midnight", 0, file("2026-12-22T23:50:00").size)
        assertEquals("a minute short of six hours", 0, file("2026-12-22T18:01:00").size)
        assertEquals(listOf(day to 1), touched(file("2026-12-22T18:00:00")))
        assertEquals("a wipe in between", 0, file("2026-12-22T12:00:00", forget = "2026-12-22T18:01:00").size)
        assertEquals("nothing of before it", listOf(day to 0), touched(file("2026-12-22T12:00:00", forget = "2026-12-22T17:00:00")))
        assertEquals("a tunnel stopped after five hours", 0, file("2026-12-22T12:00:00", stop = "2026-12-22T17:00:00").size)
        assertEquals("and after eleven", listOf(day to 1), touched(file("2026-12-22T12:00:00", stop = "2026-12-22T23:00:00")))
    }

    /** An app that holds a mode as the tunnel starts has no time all day, and its name in the day's record, at a stop too (the review's M5). */
    @Test
    fun anAppThatHoldsAModeKeepsItsName() {
        val phone = SensorBench(start = at("2026-12-22T08:00:00"), interactive = false, mode = IN_COMMUNICATION)
        phone.service(FIXTURE, microphone)
        for (hours in 9..21) {
            phone.pass(at("2026-12-22T%02d:00:00".format(hours)) - phone.wall)
            phone.recordings(sound(hours))
            phone.pass(50 * 60_000)
            phone.recordings()
        }
        phone.pass(hour)
        phone.watch.stop()
        val told = (SensorRecord.parse(phone.taken().single().bytes) as SensorRecord.Day).touched.single()
        assertEquals(FIXTURE to 11 * 60, told.inferred.candidates.single().app to told.maybeMinutes)
    }

    /**
     * A phone that slept over midnight: the first batch after it wakes may come before its apps are read. The day's record waits
     * for the reading, whether or not a use does.
     */
    @Test
    fun theDaysRecordWaitsForAReadingOfTheNextDay() {
        for (touched in listOf(true, false)) {
            val phone = SensorBench(start = at("2026-12-22T12:00:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(12 * hour - 600_000)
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
            assertEquals(if (touched) 1 else 0, rows.filterIsInstance<SensorRecord.Day>().single().touched.size)
            assertEquals(!touched, rows.any { it is SensorRecord.Session })
            assertEquals("held no more", 0, phone.taken().size)
        }
    }

    /**
     * Pieces are one use where one app may have made them, at once after each other and of one source: its times are the first
     * one's start and the last one's end. A pause, another source or another app's is a use of its own.
     */
    @Test
    fun thePiecesOfOneRecorderAreOneUse() {
        fun spans(vararg told: Triple<Long, Long, Int>, other: Boolean = false, source: (Int) -> Int = { SensorBench.MIC }): List<Pair<Long, Long>> {
            val from = at("2026-12-22T10:00:00")
            val steps = told.flatMapIndexed { i, (begins, ends, session) ->
                listOfNotNull(
                    if (other && i == 1) Step(from + begins - 1_000) { serviceStops(FIXTURE); service("another.recorder", microphone) } else null,
                    Step(from + begins) { recording(session, sound(session, source(i))) }, Step(from + ends) { recording(session, null) },
                )
            }
            return day(steps).also { listed.clear() }.sensors.filterIsInstance<SensorRecord.Session>().map { it.start.wall - from to it.end.wall - from }.sortedBy { it.first }
        }
        val three = arrayOf(Triple(0L, 60_000L, 17), Triple(60_200L, 120_000L, 18), Triple(129_900L, 180_000L, 19))
        assertEquals(listOf(0L to 180_000L), spans(*three))
        assertEquals("a pause of more than ten seconds", listOf(0L to 60_000L, 70_001L to 120_000L), spans(Triple(0L, 60_000L, 17), Triple(70_001L, 120_000L, 17)))
        assertEquals("the next begun just before the last ends", listOf(0L to 120_000L), spans(Triple(0L, 60_000L, 17), Triple(59_500L, 120_000L, 18)))
        assertEquals("two at once are two", listOf(0L to 60_000L, 30_000L to 120_000L), spans(Triple(0L, 60_000L, 17), Triple(30_000L, 120_000L, 18)))
        assertEquals("another source", listOf(0L to 60_000L, 60_200L to 120_000L), spans(*three.take(2).toTypedArray(), source = { if (it == 0) SensorBench.MIC else SensorBench.CAMCORDER }))
        assertEquals("another app", listOf(0L to 60_000L, 65_000L to 120_000L), spans(Triple(0L, 60_000L, 17), Triple(65_000L, 120_000L, 18), other = true))
        assertEquals("two recorders side by side, each in pieces", listOf(0L to 120_000L, 500L to 121_000L), spans(Triple(0L, 60_000L, 17), Triple(500L, 60_500L, 21), Triple(60_100L, 120_000L, 17), Triple(60_600L, 121_000L, 21)))
    }

    /** A use of several pieces names every app that was one of theirs, the one of most first; and none that a call alone brought. */
    @Test
    fun theAppsOfAllPiecesAreNamed() {
        val from = at("2026-12-22T10:00:00")
        val steps = pieces(from, from + 600_000, 60_000) + call(from + 150_000, 60_000) + Step(from + 30_000) { service("another.recorder", microphone) } +
            Step(from + 90_000) { serviceStops("another.recorder") }
        val session = day(steps).also { listed.clear() }.sensors.filterIsInstance<SensorRecord.Session>().single()
        assertEquals("the call's own screen is not said", listOf(FIXTURE, "another.recorder"), session.inferred.candidates.map { it.app })
        assertEquals(setOf(Reason.SERVICE_OF_SENSOR), session.inferred.candidates.first().reasons)
    }

    /** A use told only once its day's record is written, or whose day has none, is in no other day's. */
    @Test
    fun aUseToldAfterItsDayWentIsNowhere() {
        val history = SensorHistory(object : LogClock {
            override fun now() = 0L
            override fun zone() = ZoneOffset.UTC
        })
        fun due(text: String) = at(text).let { history.due(it, it, closing = false) }.also { history.written() }.map { it.day to SensorRecord.parse(it.bytes) }
        val day = at("2026-12-22T00:00:00") / 86_400_000
        val late = SensorUse(
            SensorKind.MICROPHONE, 1, null, Inferred(Basis.NO_ACCESS), null, null, true, false, day, listOf(UseDay(day, outsideMs = 1)), listOf(SensorUse.Span(0, 1)),
        )
        history.begin(day)
        history.ran(6 * hour)
        history.turn(day + 1)
        assertEquals("a quarter of an hour, to the millisecond", 0, due("2026-12-23T00:14:59.999").size)
        assertEquals(listOf(day to nothing), due("2026-12-23T00:15:00"))
        history.use(late)
        history.ran(6 * hour)
        history.turn(day + 2)
        history.use(late.copy(endDay = day + 1))
        history.ran(6 * hour - 1)
        history.turn(day + 3)
        history.use(late.copy(endDay = day + 2))
        assertEquals(
            "the second day's alone", listOf(day + 1 to nothing.copy(recordings = 1, microphoneMinutes = 1, touched = listOf(SensorRecord.Touched(SensorKind.MICROPHONE, 1, 0, 0, Inferred(Basis.NO_ACCESS))))),
            due("2026-12-26T00:15:00"),
        )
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

    /** At the stop: what runs is written to there; a day that is over goes, not yet a quarter of an hour into the next. */
    @Test
    fun atTheStopADayThatIsOverGoes() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"), interactive = false)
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
        val rows = phone.taken().map { it.day to SensorRecord.parse(it.bytes) }
        val day = at("2026-12-22T00:00:00") / 86_400_000
        assertEquals(listOf(day + 1 to "Session", day to "Day"), rows.map { it.first to it.second!!.javaClass.simpleName })
        val running = rows[0].second as SensorRecord.Session
        assertEquals(Edge.LOG, running.end.by)
        assertEquals(FIXTURE, running.inferred.candidates.single().app)
        assertEquals("yesterday's one", 1, (rows[1].second as SensorRecord.Day).recordings)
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
     * that there is no usage access; and those of which none was told are told together.
     */
    @Test
    fun whyNoAppIsKnownDatesNoCall() {
        for ((why, said) in listOf(States.LOCKED to Basis.NOT_TOLD, ReadingRules.REFUSED to Basis.NOT_TOLD, States.NO_ACCESS to Basis.NO_ACCESS)) {
            val phone = SensorBench(start = at("2026-12-22T12:00:00"), knows = why)
            fun touched(session: Int) {
                phone.mode(IN_CALL)
                phone.recordings(silence(session))
                phone.pass(60_000)
                phone.mode(NORMAL)
                phone.pass(60_000)
                phone.recordings()
                phone.pass(60_000)
                phone.read()
            }
            touched(17)
            if (said == Basis.NOT_TOLD) phone.knows = if (why == States.LOCKED) ReadingRules.REFUSED else States.LOCKED
            phone.camera("0", inUse = true)
            touched(18)
            val file = Written(phone)
            file.until(at("2026-12-23T00:30:00"))
            val day = file.day("2026-12-22")!!
            assertEquals(said to 2, day.touched.single().inferred.basis to day.recordings)
            assertEquals(said, day.running.single().inferred.basis)
        }
    }

    /** A wipe, or a retention chosen: nothing of before is written after, and what runs begins there; today's counts anew. */
    @Test
    fun theHistoryBeginsAnewAtAWipe() {
        val phone = SensorBench(start = at("2026-12-22T10:00:00"), interactive = false)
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
        assertEquals("nor the use a call touched", nothing, file.day("2026-12-22"))
        assertTrue("Now keeps its sessions", phone.sessions().size >= 4)
    }

    /**
     * A write that fails lets go of nothing: the same rows come with the next batch, in one batch still, with what fell due
     * since; and a wipe between the two forgets them.
     */
    @Test
    fun whatWasNotWrittenComesAgain() {
        for (wiped in listOf(false, true)) {
            val phone = SensorBench(start = at("2026-12-22T12:00:00"), interactive = false)
            phone.service(FIXTURE, microphone)
            phone.pass(10_000)
            phone.mode(IN_CALL)
            phone.recordings(silence(17))
            phone.pass(60_000)
            phone.mode(NORMAL)
            phone.pass(200_000)
            phone.recordings()
            phone.pass(20_000)
            phone.recordings(sound(18))
            phone.pass(60_000)
            phone.recordings()
            phone.pass(at("2026-12-23T00:20:00") - phone.wall)
            phone.read()
            fun kinds(rows: List<HeldRow>) = rows.map { SensorRecord.parse(it.bytes)!!.javaClass.simpleName }
            val first = phone.watch.rows.due()
            assertEquals(listOf("Session", "Day"), kinds(first))
            phone.recordings(sound(19))
            phone.pass(60_000)
            phone.recordings()
            phone.pass(80_000)
            if (wiped) phone.watch.rows.forget()
            val again = phone.watch.rows.due()
            assertEquals("$wiped", if (wiped) emptyList() else listOf("Session", "Session", "Day"), kinds(again))
            if (!wiped) assertTrue("the same rows", first.map { it.bytes.toList() }.all { row -> again.any { it.bytes.toList() == row } })
            phone.watch.rows.written()
            assertEquals("held no more", 0, phone.watch.rows.due().size)
        }
    }

    /** A disk that stays full: what waits keeps its bound, the day's record says how many were left out, and nothing is told twice. */
    @Test
    fun whatIsNeverWrittenKeepsItsBound() {
        val history = SensorHistory(object : LogClock {
            override fun now() = 0L
            override fun zone() = ZoneOffset.UTC
        })
        val noon = at("2026-12-22T12:00:00")
        val day = noon / 86_400_000
        fun moment(ms: Long) = Moment(ms, ms, false, true, 0)
        val apps = Inferred(Basis.NO_ACCESS)
        fun timed(n: Int) = SensorUse(
            SensorKind.CAMERA, null, "$n", apps, null, SensorUse.Times(moment(noon - n * 1_000L), Edge.SENSOR, moment(noon), Edge.SENSOR), false, false, day, emptyList(),
        )
        fun touched(from: Long) = SensorUse(
            SensorKind.CAMERA, null, "0", apps, null, null, true, false, day, listOf(UseDay(day, outsideMs = 60_000)), listOf(SensorUse.Span(from, from + 60_000)),
        )
        fun due() = history.due(noon + 24 * hour, noon + 24 * hour, closing = false).map { SensorRecord.parse(it.bytes) }
        history.begin(day)
        history.ran(12 * hour)
        repeat(3) { round ->
            for (n in 1..100) history.use(timed(round * 100 + n))
            // Two at once are one minute of a camera in use.
            repeat(2) { history.use(touched(round * hour)) }
            assertEquals("the day is not over", minOf(SensorHistory.MOST, 100 * (round + 1)), due().size)
        }
        history.turn(day + 1)
        // The clock goes back into the day whose record was given and not written.
        due()
        history.turn(day)
        history.ran(12 * hour)
        history.use(touched(5 * hour))
        history.turn(day + 1)
        val rows = due()
        assertEquals((45..300).toSet(), rows.filterIsInstance<SensorRecord.Session>().map { it.camera!!.toInt() }.toSet())
        assertEquals(
            listOf(SensorRecord.Day(0, 0, 7, 4, 44, listOf(SensorRecord.Touched(SensorKind.CAMERA, 15, 0, 0, apps)), emptyList())),
            rows.filterIsInstance<SensorRecord.Day>(),
        )
    }

    /** Asking for what is due takes no more memory than the rows are long, however many wait (the review's minor 5). */
    @Test
    fun aRecordTakesNoMoreRoomThanItNeeds() {
        val apps = Inferred(Basis.EVENTS, List(6) { Candidate("com.example.app$it", setOf(Reason.SERVICE), true) })
        val side = SensorRecord.Side(0, Edge.SENSOR)
        val record = SensorRecord.Session(SensorKind.MICROPHONE, 1, null, side, side, SensorUse.Silence.NEVER, apps)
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
        val phone = SensorBench(start = at("2026-12-22T10:00:00"), interactive = false)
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

    /** Of too many with their times the shortest are left out, and the day says how many; those a call touched are all told of. */
    @Test
    fun aFloodLeavesOutTheShortest() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"))
        phone.pass(5_000)
        // Each of a source of its own: of one, they would be the pieces of one use.
        fun flood() {
            phone.recordings(sound(1))
            phone.pass(hour / 60)
            repeat(SensorHistory.MOST + 5) {
                phone.recordings(sound(1), sound(100 + it, source = 1_000 + it))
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
        val day = file.day("2026-12-22")!!
        assertEquals("six", 6, day.leftOut)
        assertEquals("a minute, and what the short ones add", 5, day.touched.single().maybeMinutes)
    }

    /** What waits for its apps has a bound too, and past it the shortest goes rather than one before its time. */
    @Test
    fun aFloodThatWaitsForItsAppsKeepsItsBound() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"))
        phone.recordings(sound(1))
        phone.pass(500)
        repeat(SensorLog.MAX_WAITING + 3) {
            phone.recordings(sound(1), sound(100 + it, source = 1_000 + it))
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
        assertEquals("told of, as those the queue leaves out", 3 + 1 + SensorLog.MAX_WAITING - SensorHistory.MOST, file.day("2026-12-22")!!.leftOut)
    }

    /** The same flood of one source is one use, however many pieces (the review's M1). */
    @Test
    fun aFloodOfPiecesIsOneUse() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"))
        phone.front(FIXTURE)
        phone.pass(5_000)
        repeat(3_000) {
            phone.recordings(sound(100 + it))
            phone.pass(400)
            phone.recordings()
            phone.pass(100)
        }
        phone.pass(100_000)
        phone.snapshot()
        assertEquals(1, phone.uses.size)
        assertEquals(1_499_900L, phone.uses.single().times!!.let { it.end.elapsed - it.start.elapsed })
    }

    /** A clock set back into a day whose record waits: the day has one record, with both parts of its counts. */
    @Test
    fun aDayMetTwiceHasOneRecord() {
        val phone = SensorBench(start = at("2026-12-22T12:00:00"), interactive = false)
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
        phone.setClock(-8 * hour)
        call(18)
        val file = Written(phone)
        file.until(at("2026-12-23T01:00:00"))
        assertEquals(SensorRecord.Day(2, 2, 0, 0, 0, emptyList(), emptyList()), file.day("2026-12-22"))
    }

    /** Of a day whose record is written, a later part that a clock was set back into has one only where it is six hours by itself. */
    @Test
    fun aSecondPartOfAWrittenDayIsADayOfItsOwn() {
        val day = at("2026-12-22T00:00:00") / 86_400_000
        val late = at("2026-12-24T12:00:00")
        for ((hours, written) in listOf(5 to true, 6 to true, 5 to false)) {
            val history = SensorHistory(object : LogClock {
                override fun now() = 0L
                override fun zone() = ZoneOffset.UTC
            })
            fun due() = history.due(late, late, closing = false).map { SensorRecord.parse(it.bytes) as SensorRecord.Day }
            fun part(hours: Int) {
                history.ran(hours * hour)
                history.running(day, SensorKind.CAMERA) { Inferred(Basis.NO_ACCESS) }
                history.leftOut(day)
                history.turn(day + 1)
            }
            history.begin(day)
            part(12)
            assertEquals(1, due().single().leftOut)
            // Back into the day while its record is on its way.
            history.turn(day)
            part(hours)
            if (written) history.written()
            assertEquals("$hours $written", if (!written) listOf(2) else if (hours == 6) listOf(1) else emptyList(), due().map { it.leftOut })
            // And two parts more, too short each and long enough together.
            if (hours == 6) {
                repeat(2) {
                    history.turn(day)
                    part(5)
                }
                history.written()
                assertEquals(listOf(2), due().map { it.leftOut })
            }
        }
    }

    /** The minutes in calls are those that anything ran, however the uses overlap and whichever ends first; and a day tells of so many apps at most. */
    @Test
    fun aDaysMinutesAreCountedOnceAndItsAppsHaveABound() {
        val day = at("2026-12-22T00:00:00") / 86_400_000
        val history = SensorHistory(object : LogClock {
            override fun now() = 0L
            override fun zone() = ZoneOffset.UTC
        })
        fun app(n: Int) = Inferred(Basis.EVENTS, listOf(Candidate("app%03d".format(n), setOf(Reason.SERVICE), true)))
        history.begin(day)
        history.ran(6 * hour)
        val spans = listOf(100L to 110L, 0L to 30L, 20L to 40L, 105L to 108L, 40L to 41L, 60L to 60L)
        for ((from, until) in spans) history.use(
            SensorUse(SensorKind.CAMERA, null, "0", app(0), null, null, true, true, day, emptyList(), listOf(SensorUse.Span(from * 60_000, until * 60_000))),
        )
        for (n in 1..SensorHistory.MOST_APPS + 5) {
            history.running(day, SensorKind.MICROPHONE) { app(n) }
            repeat(2) { history.use(SensorUse(SensorKind.MICROPHONE, 1, null, app(n), null, null, true, true, day, listOf(UseDay(day, outsideMs = 1)))) }
        }
        history.turn(day + 1)
        val told = SensorRecord.parse(history.due(at("2026-12-23T00:15:00"), at("2026-12-23T00:15:00"), closing = false).single().bytes) as SensorRecord.Day
        assertEquals(6 to 51, told.cameras to told.cameraMinutes)
        assertEquals("one wholly in calls is counted and names no app", 0, told.touched.count { it.kind == SensorKind.CAMERA })
        assertEquals(List(SensorHistory.MOST_APPS) { "app%03d".format(it + 1) }, told.touched.map { it.inferred.candidates.single().app })
        assertEquals(List(SensorHistory.MOST_APPS) { "app%03d".format(it + 1) }, told.running.map { it.inferred.candidates.single().app })
        assertEquals("two uses of each of five apps, and five that ran on", 15, told.leftOut)
    }

    /** A day past retention is not written: of a use that ran into today, today's part alone. */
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

    /**
     * With the optional mode on: a use that has its times has the app Android's record had for all of it, and one that a call touched has that app
     * alone, in place of every app that was active then; the file is the same to the byte with the call at four times of the day, names in it.
     */
    @Test
    fun aNameFromAndroidsRecordTellsOfNoCall() {
        recordOn = true
        val length = 600_000L
        val (dawn, night) = at("2026-12-22T00:30:00") to at("2026-12-22T23:30:00")
        fun timed(app: String?): (Written) -> Unit = { file -> assertEquals(listOf(app), file.sensors.filterIsInstance<SensorRecord.Session>().map { it.recorded }) }
        fun touched(vararg apps: Pair<List<String>, Boolean>): (Written) -> Unit = { file ->
            val day = checkNotNull(file.day("2026-12-22"))
            assertEquals(apps.toList(), day.touched.map { one -> one.inferred.candidates.map { it.app } to one.recorded })
            assertTrue("of none that it was active", day.touched.flatMap { it.inferred.candidates }.all { Reason.AT_ANY_TIME.containsAll(it.reasons) })
        }
        val ways = listOf<Triple<String, (Written) -> Unit, (Long) -> List<Step>>>(
            Triple("one recording, all day", timed("app17")) { c -> call(c) + recorder(dawn, night) },
            // A piece that the call silenced has no app, so the whole of them is not settled.
            Triple("a recorder in pieces, all day", timed(null)) { c -> call(c) + pieces(dawn, night, 300_000) },
            Triple("begins before it, ends in it", touched(listOf("app17") to true)) { c -> call(c) + recorder(c - hour / 2, c + 60_000) },
            Triple("begins in it, ends hours after", touched(listOf("app17") to true)) { c -> call(c) + recorder(c + 60_000, c + length + 2 * hour) },
            Triple("begins in it, ends within its hour", touched(listOf("app17") to true)) { c -> call(c) + recorder(c + 60_000, c + length + hour / 2) },
            Triple("two apps, one after the other", touched(listOf("app17") to true, listOf("app21") to true)) { c ->
                call(c) + recorder(c - hour / 2, c + 60_000) + recorder(c + 300_000, c + 2 * hour, session = 21)
            },
            Triple("wholly within it", touched()) { c -> call(c) + recorder(c + 60_000, c + 120_000) },
        )
        for ((way, told, steps) in ways) {
            val files = calls.map { c -> day(steps(c)).also { listed.clear() } }
            for ((file, c) in files.zip(calls)) assertEquals("$way, at $c", files.first().rows, file.rows)
            told(files.first())
        }
    }

    /** Only one app alone is a name; and one more use with none makes the list what it is without the record. */
    @Test
    fun onlyOneAppAloneIsAName() {
        recordOn = true
        val noon = at("2026-12-22T12:00:00")
        fun names(vararg steps: List<Step>) = day(steps.flatMap { it }).also { listed.clear() }.sensors.filterIsInstance<SensorRecord.Session>().map { it.recorded }
        assertEquals("app17", names(recorder(noon, noon + hour)).single())
        assertEquals("one of two at once", listOf(null, null), names(recorder(noon, noon + hour), recorder(noon + 300, noon + hour, session = 18, source = SensorBench.CAMCORDER)))
        val file = day(call(noon) + recorder(noon - hour, noon + 60_000) + Step(noon - 2 * hour) { follow?.let { namedNow = namedNow.copy(record = false) } }).also { listed.clear() }
        val touched = checkNotNull(file.day("2026-12-22")).touched.single()
        assertEquals("with the mode off then", listOf(FIXTURE) to false, touched.inferred.candidates.map { it.app } to touched.recorded)
    }

    /** What still ran as the day ended has its name, once the record gave it one. */
    @Test
    fun whatRunsOnHasItsName() {
        recordOn = true
        val file = day(recorder(at("2026-12-22T23:00:00"), at("2026-12-23T00:30:00")))
        listed.clear()
        val running = checkNotNull(file.day("2026-12-22")).running.single()
        assertEquals(listOf("app17") to true, running.inferred.candidates.map { it.app } to running.recorded)
    }
}
