package org.visadahyu.datapavan.network.sensors

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.Recorded.Answer
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.DIALER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound
import org.visadahyu.datapavan.record.RecordedAccess

/** The names from Android's record in the sensor log itself (ADR 0060, decision 4): what a card says, and that it never tells of a phone call. */
class RecordedDaysTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val versions = listOf(29, 30, 34)

    private fun bench(sdk: Int, start: Long = SensorBench.START) = SensorBench(toldEveryMode = sdk >= Naming.SOUND_ONLY, start = start, heard = false, sdk = sdk)

    private fun SensorBench.call(mode: Int) {
        mode(mode)
        if (sdk < Naming.SOUND_ONLY) calls(mode != NORMAL)
    }

    private fun word(use: SeenUse) = (use.recorded?.let { "${it.answer} ${it.apps.joinToString(" ")}".trim() } ?: "-") + if (use.recordWaits) ", waits" else ""

    @Test
    fun aCardHasItsAppFromAndroidsRecord() {
        for (sdk in versions) {
            val phone = bench(sdk)
            val record = BenchRecord(phone) { "app$it" }
            phone.pass(minute)
            record.recordings(listOf(sound(1)))
            assertEquals("$sdk: just begun", listOf("-, waits"), phone.now().uses.map(::word))
            phone.pass(3_000)
            // On Android 10 only once it is over: another app may join it, and the log would not hear of it.
            assertEquals("$sdk: a second after its opening", listOf(if (sdk < RecordPhone.WHOLE_LIST) "-, waits" else "ONE app1"), phone.now().uses.map(::word))
            record.recordings(emptyList())
            phone.pass(minute)
            record.camera("0", inUse = true)
            phone.pass(1_200)
            assertEquals("$sdk", listOf("ONE app1", "-, waits"), phone.now().uses.map(::word))
            phone.pass(3_000)
            record.camera("0", inUse = false)
            phone.pass(minute)
            assertEquals("$sdk", listOf("ONE app1", "ONE app0"), phone.now().uses.map(::word))
            val asked = phone.asked.size
            phone.pass(hour)
            repeat(60) { phone.watch.look() }
            assertEquals("$sdk: nothing is asked but as a use opens and closes", asked, phone.asked.size)
        }
    }

    /** With the mode off nothing is asked, and a card says nothing of it; turned on, it is of what begins from then on. */
    @Test
    fun withTheModeOffNothingIsAsked() {
        val phone = bench(34)
        phone.recordings(sound(1))
        phone.pass(minute)
        assertTrue(phone.asked.isEmpty())
        val record = BenchRecord(phone) { "app$it" }
        record.recordings(listOf(sound(1), sound(2)))
        phone.pass(minute)
        record.recordings(emptyList())
        phone.pass(minute)
        assertEquals(listOf("-", "SEVERAL app1 app2"), phone.now().uses.map(::word))
        // The permission taken back: what is asked for then finds the mode off.
        phone.recorded = { RecordRead.Off }
        record.recordings(listOf(sound(3)))
        phone.pass(minute)
        record.recordings(emptyList())
        phone.pass(minute)
        assertNull(phone.now().uses.last().recorded)
        phone.recorded = { RecordRead.Failed }
        record.recordings(listOf(sound(4)))
        phone.pass(minute)
        record.recordings(emptyList())
        phone.pass(minute)
        assertEquals("no answer this time", "UNSETTLED", word(phone.now().uses.last()))
    }

    /** A recorder that writes in pieces is one use with one name; another app's piece among them makes it several. */
    @Test
    fun aUseOfPiecesHasOneAnswer() {
        for (sdk in versions) {
            fun pieces(vararg apps: String): String {
                val phone = bench(sdk)
                val record = BenchRecord(phone) { apps[it as Int] }
                for (i in apps.indices) {
                    record.recordings(listOf(sound(i)))
                    phone.pass(minute)
                    record.recordings(emptyList())
                    phone.pass(3_000)
                }
                phone.pass(minute)
                return phone.now().uses.map(::word).single()
            }
            assertEquals("$sdk", "ONE a", pieces("a", "a", "a"))
            assertEquals("$sdk", "SEVERAL a b", pieces("a", "b", "a"))
        }
    }

    /** The yes, or the permission, comes or goes while a recorder writes its pieces: what was not read is no part of the answer for the whole. */
    @Test
    fun aPieceFromBeforeTheYesIsNotNamedByALaterOne() {
        for (sdk in versions) for (read in listOf(listOf(false, true), listOf(true, false), listOf(false, true, true), listOf(true, false, true), listOf(false, false))) {
            val phone = bench(sdk)
            // What was not read may have been another app's, and the log joins the two all the same.
            val record = BenchRecord(phone) { if (read[it as Int]) "app1" else "app2" }
            phone.pass(minute)
            for ((i, on) in read.withIndex()) {
                phone.namedNow = phone.namedNow.copy(record = on)
                record.recordings(listOf(sound(i)))
                phone.pass(20 * minute)
                record.recordings(emptyList())
                phone.pass(300)
            }
            phone.pass(minute)
            val told = word(phone.now().uses.single())
            // On Android 10 the record has the app of just before as well.
            if (sdk < RecordPhone.WHOLE_LIST && true in read) assertTrue("$sdk, $read: $told", told == "PART app1" || told == "SEVERAL app1 app2")
            else assertEquals("$sdk, $read", if (true in read) "PART app1" else "-", told)
        }
    }

    /** Under the profile the log is cleared as the screen goes on and off: an app whose use ended just then names nothing of what runs on. */
    @Test
    fun whatEndedAsTheLogWasClearedNamesNothing() {
        for (sdk in versions) {
            val phone = bench(sdk)
            phone.namedNow = phone.namedNow.copy(record = true)
            var ended = Long.MAX_VALUE
            phone.recorded = { _ ->
                val (began, until) = ended - 500 to minOf(ended, phone.elapsed)
                val access = RecordedAccess("appX", 10_050, 200, 8, phone.wall - (phone.elapsed - began), phone.wall - (phone.elapsed - until), until - began, runs = phone.elapsed < ended)
                Reading(if (ended == Long.MAX_VALUE) emptyList() else listOf(access), phone.wall, phone.elapsed)
            }
            phone.pass(minute)
            phone.recordings(sound(90))
            phone.pass(minute)
            ended = phone.elapsed + 100
            phone.clear()
            phone.pass(minute)
            phone.recordings()
            phone.pass(minute)
            assertEquals("$sdk", "UNSETTLED", word(phone.now().uses.single()))
        }
    }

    /**
     * The audit's case: X records for two hours, having begun just after another app's recording ended, so that its opening does not name it; in the
     * middle a call, whose own screen records. An hour after the call X's card says what it says on the day without it; on Android 10, where the record alone
     * tells what ran beside it, that is not settled.
     */
    @Test
    fun anHourAfterACallItsOwnRecordingIsNotToldOf() {
        for (sdk in versions) {
            fun told(call: Boolean, late: Boolean): List<String> {
                val phone = bench(sdk)
                val record = BenchRecord(phone) { if (it == 90) DIALER else "app$it" }
                phone.pass(minute)
                record.recordings(listOf(sound(1, SensorBench.CAMCORDER)))
                phone.pass(minute)
                record.recordings(emptyList())
                phone.pass(if (sdk < RecordPhone.WHOLE_LIST) 1_500 else 400)
                record.recordings(listOf(sound(2)))
                phone.pass(hour)
                if (call) phone.call(IN_CALL)
                if (call) record.recordings(listOf(silence(2), sound(90, VOICE_COMMUNICATION)))
                phone.pass(5 * minute)
                record.recordings(listOf(sound(2)))
                if (call) phone.call(NORMAL)
                phone.pass(if (late) 2 * hour else hour / 2)
                record.recordings(emptyList())
                val now = phone.run {
                    pass(minute)
                    now().uses.map(::word)
                }
                phone.pass(3 * hour)
                return now + phone.now().uses.map(::word)
            }
            assertEquals("$sdk", listOf("ONE app1", "ONE app2"), told(call = false, late = false).takeLast(2))
            assertEquals("$sdk: it ends within the call's hour", listOf("ONE app1", if (sdk < RecordPhone.WHOLE_LIST) "UNSETTLED" else "ONE app2"), told(call = true, late = false).takeLast(2))
            // What it lay across is forgotten before it ends.
            assertEquals("$sdk: it ends after it", listOf("ONE app1", "UNSETTLED"), told(call = true, late = true).takeLast(2))
        }
    }

    /** Android's record names one app of what a call touched: an hour after it that app stands alone in the lists of those without times too. */
    @Test
    fun whatACallTouchedHasThatAppAlone() {
        val phone = bench(34)
        val record = BenchRecord(phone) { if (it == 90) DIALER else "app$it" }
        phone.namedNow = phone.namedNow.copy(assistant = SensorBench.ASSISTANT, accessibility = setOf(SensorBench.HELPER))
        phone.pass(8 * hour)
        fun callWith(session: Int) {
            phone.call(IN_CALL)
            record.recordings(listOf(sound(session)))
            phone.pass(minute)
            record.recordings(emptyList())
            phone.pass(minute)
            phone.call(NORMAL)
            phone.pass(hour / 2)
        }
        callWith(1)
        assertEquals("within the hour its card is as it was", "ONE app1", word(phone.now().uses.single()))
        assertTrue(phone.now().uses.single().inferred.candidates.size > 1)
        phone.pass(3 * hour)
        // Both its edges were the call's, and its only name was learned in it.
        assertEquals(listOf(false), phone.now().beside.map { it.recorded })
        record.recordings(listOf(sound(2)))
        phone.pass(hour)
        phone.call(IN_CALL)
        phone.pass(minute)
        record.recordings(emptyList())
        phone.pass(minute)
        phone.call(NORMAL)
        phone.pass(8 * hour)
        val cut = phone.now().uses.single()
        assertEquals("cut by the call, and named as it began", "ONE app2" to listOf("app2"), word(cut) to cut.inferred.candidates.map { it.app })
    }

    /**
     * What a call alone puts into Android's record: an app that records it, which goes on for hours, or whose use of it stands in the place of one it made
     * hours before. Beside a use that its opening does not name, the answer is that of the day without the call, or none is settled.
     */
    @Test
    fun whatACallAddsToTheRecordIsNotTold() {
        for (sdk in versions) for ((way, steps) in mapOf<String, (SensorBench, BenchRecord, Boolean) -> Unit>(
            "a recorder of the call that goes on" to { phone, record, call ->
                // Another app has the sound before its first and its second stretch, so that no reading of its beginnings names it.
                record.recordings(listOf(sound(5, SensorBench.CAMCORDER)))
                phone.pass(10 * minute)
                record.recordings(listOf(sound(1)))
                phone.pass(10 * minute)
                record.recordings(listOf(silence(1), sound(5, SensorBench.CAMCORDER)))
                phone.pass(10 * minute)
                record.recordings(listOf(sound(1)))
                phone.pass(hour)
                if (call) phone.call(IN_CALL)
                val recorder = if (call) listOf(sound(9, SensorBench.CAMCORDER)) else emptyList()
                record.recordings(listOf(sound(1)) + recorder)
                phone.pass(5 * minute)
                if (call) phone.call(NORMAL)
                phone.pass(hour / 2)
                record.recordings(recorder)
            },
            "one that recorded hours before too" to { phone, record, call ->
                record.recordings(listOf(sound(1), sound(9, SensorBench.CAMCORDER)))
                phone.pass(5 * minute)
                record.recordings(listOf(sound(1)))
                phone.pass(10 * minute)
                record.recordings(listOf(silence(1)))
                phone.pass(hour)
                if (call) phone.call(IN_CALL)
                record.recordings(listOf(silence(1)) + if (call) listOf(sound(9, SensorBench.CAMCORDER)) else emptyList())
                phone.pass(5 * minute)
                record.recordings(listOf(silence(1)))
                if (call) phone.call(NORMAL)
                phone.pass(hour / 2)
                record.recordings(emptyList())
            },
            "sound that comes as the call ends, another app's recording having ended with it" to { phone, record, call ->
                record.recordings(listOf(silence(1), sound(5, SensorBench.CAMCORDER)))
                phone.pass(hour)
                if (call) phone.call(IN_CALL)
                if (call) record.recordings(listOf(silence(1)))
                phone.pass(5 * minute)
                if (call) record.recordings(listOf(sound(1)))
                if (call) phone.call(NORMAL)
                phone.pass(hour / 2)
                record.recordings(emptyList())
            },
            "a camera, and another in the call" to { phone, record, call ->
                record.camera("0", inUse = true)
                record.camera("1", inUse = true)
                phone.pass(5 * minute)
                record.camera("1", inUse = false)
                phone.pass(hour)
                if (call) phone.call(IN_CALL)
                if (call) record.camera("2", inUse = true)
                phone.pass(5 * minute)
                if (call) record.camera("2", inUse = false)
                if (call) phone.call(NORMAL)
                phone.pass(hour / 2)
                record.camera("0", inUse = false)
            },
        )) {
            fun told(call: Boolean): String {
                val phone = bench(sdk)
                phone.there = setOf("0", "1", "2")
                val record = BenchRecord(phone) { "app$it" }
                phone.pass(8 * hour)
                steps(phone, record, call)
                phone.pass(3 * hour)
                return word(phone.now().uses.first { it.source == MIC || it.camera == "0" })
            }
            // Before Android 12 the record has a silenced recording as any other: there the call only ended the other app's, and that day is another day.
            if (sdk < Naming.SOUND_ONLY && way.startsWith("sound that comes")) continue
            val (with, without) = told(call = true) to told(call = false)
            assertTrue("$sdk, $way: $with, without the call $without", with == without || with == "UNSETTLED")
        }
    }

    /** One that began in a call and went on: within the hour by all that is known, after it by its own end alone. */
    @Test
    fun oneThatBeganInACallIsNamedByItsEnd() {
        for (sdk in versions) for (length in listOf(20 * minute, 8 * hour)) {
            val phone = bench(sdk)
            val record = BenchRecord(phone) { if (it == 90) DIALER else "app$it" }
            phone.pass(8 * hour)
            phone.call(IN_CALL)
            record.recordings(listOf(sound(1)))
            phone.pass(5 * minute)
            phone.call(NORMAL)
            phone.pass(length)
            record.recordings(emptyList())
            phone.pass(3 * hour)
            val use = phone.now().uses.single()
            assertNull("$sdk", use.start)
            assertEquals("$sdk", "ONE app1", word(use))
        }
    }

    /**
     * Android 10: one that began in a call and went on, and beside it, long after the call, another app's recording that Android's list never had. Within the hour
     * both are told; after it, when its own end is all that is held of it, not the one app that was left by then.
     */
    @Test
    fun android10AnotherAppUnlistedAfterTheCallIsNotForgotten() {
        for (another in listOf(false, true)) {
            val phone = bench(29)
            val record = BenchRecord(phone) { "app$it" }
            phone.pass(8 * hour)
            phone.call(IN_CALL)
            record.recordings(listOf(sound(1)))
            phone.pass(5 * minute)
            phone.call(NORMAL)
            phone.pass(10 * minute)
            if (another) record.heard(listOf(sound(1), sound(2)))
            phone.pass(5 * minute)
            record.heard(listOf(sound(1)))
            phone.pass(10 * minute)
            record.recordings(emptyList())
            phone.pass(minute)
            assertEquals(if (another) "SEVERAL app1 app2" else "ONE app1", word(phone.now().uses.single()))
            phone.pass(3 * hour)
            assertEquals(if (another) "UNSETTLED" else "ONE app1", word(phone.now().uses.single()))
        }
    }

    /**
     * **An answer never tells of a call.** On random days of recordings, silences, pieces and cameras, the call with a recording of its own at a
     * random time of each: an hour after it each card that has its times has the answer of the same day without the call, or none is settled; or, from
     * Android 12 on, one app alone, where the call silenced pieces that would have had another beside it. One app is an answer of a day without any
     * call as well, so that it tells of none; "for a part", "several" and silence would. And the page does not say more by then than it said before.
     */
    @Test
    fun aCardHasTheAnswerOfTheSameDayWithoutTheCall() {
        for (sdk in versions) {
            var through = 0
            var same = 0
            for (seed in 0 until 300) {
                val early = HashMap<Triple<SensorKind, Long, Long>, Recorded>()
                val random = Random(seed.toLong())
                val steps = ArrayList<Pair<Long, (BenchRecord, SensorBench, MutableMap<Int, Boolean>) -> Unit>>()
                var time = minute
                while (time < 10 * hour) {
                    val session = 1 + random.nextInt(4)
                    val camera = random.nextInt(2).toString()
                    steps += time to when (random.nextInt(7)) {
                        0, 1, 2 -> { _, _, now -> if (now.remove(session) == null) now[session] = false }
                        3 -> { _, _, now -> if (session in now) now[session] = !now.getValue(session) }
                        4 -> { record, phone, _ -> record.camera(camera, inUse = "camera:$camera" !in phone.running()) }
                        5 -> { _, phone, _ -> phone.screen(!phone.interactive) }
                        else -> { _, _, now -> if (now.remove(session) == null) now[session] = true }
                    }
                    time += if (random.nextInt(4) == 0) (random.nextDouble() * 2 * hour).toLong() else random.nextInt(20_000).toLong()
                }
                val at = 2 * minute + (random.nextDouble() * 9 * hour).toLong()
                val opposite = random.nextBoolean()
                val length = listOf(20_000L, 5 * minute, 40 * minute)[random.nextInt(3)]
                fun view(call: Boolean): SensorSnapshot {
                    val phone = bench(sdk)
                    // Sessions 3 and 4 are one app's, so that it has two recordings at once.
                    val record = BenchRecord(phone) { if (it == 90) DIALER else if (it == 4) "app3" else "app$it" }
                    val from = phone.elapsed
                    val now = HashMap<Int, Boolean>()
                    var up = false
                    fun tell() {
                        val own = if (up) listOf(sound(90, MIC)) else emptyList()
                        record.recordings(now.toSortedMap().map { (session, silent) -> SensorLog.Recording(session, MIC, if (up) !opposite || !silent else silent) } + own)
                    }
                    val calls = if (!call) emptyList() else listOf<Pair<Long, (BenchRecord, SensorBench, MutableMap<Int, Boolean>) -> Unit>>(
                        at to { _, one, _ -> one.call(IN_CALL).also { up = true } },
                        at + length to { _, one, _ -> up = false.also { tell() }.also { one.call(NORMAL) } },
                    )
                    for ((whenever, step) in (steps + calls).sortedBy { it.first }) {
                        phone.pass(from + whenever - phone.elapsed)
                        step(record, phone, now)
                        tell()
                        if (call) for (use in phone.now().uses) if (use.end != null && !use.recordWaits) use.recorded?.takeIf { phone.elapsed < from + at + length + 50 * minute }?.let { early[Triple(use.kind, use.start!!.elapsed, use.end!!.elapsed)] = it }
                    }
                    phone.pass(from + 13 * hour - phone.elapsed)
                    return phone.now()
                }
                val (with, without) = view(call = true) to view(call = false)
                for (use in with.uses.filter { it.start != null && it.end != null }) {
                    val before = early[Triple(use.kind, use.start!!.elapsed, use.end!!.elapsed)] ?: continue
                    // Nor does the page name an app only then: it did before, or it had the call's own recording beside it, which has no card any more.
                    if (use.recorded?.answer == Answer.ONE) assertTrue("$sdk, seed $seed, the call at $at for $length: ${word(use)}, before the hour was over $before", use.recorded == before || DIALER in before.apps)
                }
                for (use in with.uses.filter { it.start != null && (it.end != null || it.running) }) {
                    val other = without.uses.find { it.kind == use.kind && it.source == use.source && it.camera == use.camera && it.start == use.start && it.end == use.end }
                    assertNotNull("$sdk, seed $seed, the call at $at for $length: $use", other)
                    assertTrue(
                        "$sdk, seed $seed, the call at $at for $length: ${word(use)}, without it ${word(other!!)}\n$use\n$other",
                        use.recorded == other.recorded || use.recorded == Recorded.UNSETTLED ||
                            sdk >= Naming.SOUND_ONLY && use.recorded?.answer == Answer.ONE && other.recorded?.answer != Answer.ONE,
                    )
                    assertEquals("$sdk, seed $seed", other.recordWaits, use.recordWaits)
                    if (use.start!!.elapsed < 1_000_000 + at && (use.end?.elapsed ?: Long.MAX_VALUE) > 1_000_000 + at + length) {
                        through++
                        if (use.recorded == other.recorded && other.recorded?.answer == Answer.ONE) same++
                    }
                }
            }
            println("recorded days on $sdk: $through uses that a call lay in, $same with their name")
            assertTrue("$sdk: $through uses that a call lay in, $same with their name", through > 100 && same > through / 10)
        }
    }

    /**
     * A recorder that writes in pieces, all day, with a call in the middle that silences it from Android 12 on: an hour later it has the name that its
     * other pieces have (the maintainer, 2026-12-26), running still or over, in a day's record too; but not where a piece that the call touched had
     * another app's sound.
     */
    @Test
    fun aRecorderInPiecesKeepsItsNameThroughACall() {
        for (sdk in versions) for (runsOn in listOf(true, false)) for (another in listOf(false, true)) {
            fun told(call: Boolean): String {
                val phone = bench(sdk)
                val record = BenchRecord(phone) { if (it == 90) DIALER else "app$it" }
                phone.pass(hour)
                for (piece in 0 until 60) {
                    val inCall = call && piece in 20..22
                    if (call && piece == 20) phone.call(IN_CALL)
                    if (call && piece == 23) phone.call(NORMAL)
                    val silenced = inCall && !another && sdk >= Naming.SOUND_ONLY
                    val own = if (inCall) listOf(sound(90, MIC)) else emptyList()
                    record.recordings(listOf(SensorLog.Recording(if (another && piece in 20..22) 2 else 1, MIC, silenced)) + own)
                    phone.pass(5 * minute)
                    if (!runsOn || piece < 59) record.recordings(emptyList()).also { phone.pass(300) }
                }
                phone.pass(2 * hour)
                return word(phone.now().uses.first { it.kind == SensorKind.MICROPHONE && it.start != null })
            }
            val (with, without) = told(call = true) to told(call = false)
            val way = "$sdk, runs on: $runsOn, another app's sound in the call: $another: $with, without the call $without"
            when {
                another -> assertTrue(way, with.startsWith("UNSETTLED"))
                // Before it no recording is silenced: each piece in the call has the call's own beside it, and the record does not say which was whose.
                sdk < Naming.SOUND_ONLY -> assertTrue(way, with.startsWith("UNSETTLED"))
                else -> assertEquals(way, "ONE app1", with).also { assertEquals(way, without, with) }
            }
        }
    }

    /** An hour after a call no field of the log holds a time of it, by either clock, nor what is reckoned from it: with the record read, too. */
    @Test
    fun anHourAfterACallNothingOfTheRecordInMemoryDatesIt() {
        for (sdk in versions) for (runsOn in listOf(false, true)) for (named in listOf(false, true)) {
            val phone = bench(sdk, start = SensorBench.START - 10 * hour)
            val record = BenchRecord(phone) { if (it == 90) DIALER else "app$it" }
            phone.pass(hour)
            if (!named) record.recordings(listOf(sound(16, SensorBench.CAMCORDER))).also { phone.pass(minute) }.also { record.recordings(emptyList()) }.also { phone.pass(300) }
            record.recordings(listOf(sound(17)))
            phone.pass(hour)
            val from = phone.wall to phone.elapsed
            phone.call(RINGTONE)
            phone.pass(15_000)
            phone.call(IN_CALL)
            record.recordings(listOf(silence(17), sound(90, VOICE_COMMUNICATION)))
            phone.pass(20_000)
            record.recordings(listOf(silence(17), sound(90, VOICE_COMMUNICATION), sound(18)))
            record.camera("0", inUse = true)
            phone.pass(10 * minute)
            record.camera("0", inUse = false)
            record.recordings(listOf(silence(17), sound(18)))
            phone.pass(2_000)
            phone.call(NORMAL)
            record.recordings(listOf(sound(17), sound(18)))
            phone.pass(8_000)
            if (!runsOn) record.recordings(listOf(sound(17)))
            phone.pass(1_000)
            record.camera("1", inUse = true)
            phone.pass(3_000)
            val until = phone.wall to phone.elapsed
            phone.pass(15 * minute)
            record.recordings(listOf(sound(17)) + (if (runsOn) listOf(sound(18)) else emptyList()) + sound(19))
            phone.pass(20 * minute)
            if (!runsOn) record.recordings(emptyList()).also { record.camera("1", inUse = false) }
            phone.pass(20 * minute)
            fun held() = NowUsesTest().times(phone.watch).filterValues { of ->
                listOf(of, of - Called.LATE_MS, of - Naming.LATE_MS, of - Namings.SHORT_MS).any { it in from.first..until.first || it in from.second..until.second }
            }.keys
            if (runsOn) assertTrue("$sdk: within the hour it is there: ${held()}", held().any { "naming" in it })
            phone.pass(2 * hour)
            assertNotNull(phone.watch.look())
            // What the history has still to write of a use that runs is its own, as in NowUsesTest.
            val history = Regex("""watch\.log\.uses\.\d+\.(begun\.(wall|elapsed)|inCalls\.\d+\.(from|until)|(silent|heard)\.since)""")
            assertEquals("$sdk, $runsOn, $named", emptyList<String>(), held().filterNot { runsOn && history.matches(it) }.sorted())
        }
    }
}
