package org.visadahyu.datapavan.network.sensors

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.ASSISTANT
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.DIALER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.HELPER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.LAUNCHER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.SECOND
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/**
 * The sensor log as "Now" holds it: whole uses, by the time since the phone started, for a day after their end, and what is left of
 * those a phone call touched once its hour is over, in memory and not only on the screen.
 */
class NowUsesTest {
    private val microphone = Candidates.TYPE_MICROPHONE
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** A phone whose recorder runs a service of the microphone's type, a minute after its log began at [start]. */
    private fun recorder(start: String = "2026-12-22T00:20:00", interactive: Boolean = false, profile: Boolean = false) =
        SensorBench(start = at(start), interactive = interactive, profile = profile, heard = false).also {
            it.service(FIXTURE, microphone)
            it.pass(minute)
        }

    private fun SensorBench.until(text: String) = pass(at(text) - wall)

    /** What records now, by audio session, whatever else does. */
    private val listed = LinkedHashMap<Int, SensorLog.Recording>()

    private fun SensorBench.record(session: Int, now: SensorLog.Recording?) {
        if (now == null) listed.remove(session) else listed[session] = now
        recordings(*listed.values.toTypedArray())
    }

    /** A call of [length] now, as the phone's own mode shows it; its own recording begins and ends within it. */
    private fun SensorBench.call(length: Long = 10 * minute) {
        mode(RINGTONE)
        pass(20_000)
        service(DIALER, microphone)
        for (session in listed.keys.toList()) record(session, listed.getValue(session).copy(silenced = true))
        mode(IN_CALL)
        pass(4_000)
        record(90, sound(90, VOICE_COMMUNICATION))
        pass(length - 6_000)
        record(90, null)
        pass(2_000)
        mode(NORMAL)
        serviceStops(DIALER)
        for (session in listed.keys.toList()) record(session, listed.getValue(session).copy(silenced = false))
    }

    /** [use] by what a card says of it, its times by the time since the phone started. */
    private fun told(use: SeenUse) = listOf(use.start?.elapsed, use.end?.elapsed, use.running, use.during)

    private fun apps(inferred: Inferred) = inferred.candidates.map { it.app }

    // L1: joining.

    /** The audit's finding 4: a night in pieces of a minute is one use, from the first start to the last end, not a hundred. */
    @Test
    fun aNightInPiecesIsOneUse() {
        val phone = recorder()
        val from = phone.wall
        repeat(500) {
            phone.recordings(sound(17))
            phone.pass(minute - 200)
            phone.recordings()
            phone.pass(200)
        }
        val until = phone.wall - 200
        assertEquals("before the last piece is settled", 1, phone.now().uses.size)
        phone.pass(5 * minute)
        val now = phone.now()
        val use = now.uses.single()
        assertEquals(from to until, use.start!!.wall to use.end!!.wall)
        assertEquals(500 to emptyMap<SensorKind, Int>(), use.pieces to now.dropped)
        assertEquals(listOf(FIXTURE), apps(use.inferred))
        assertEquals(SensorUse.Silence.NEVER to 0L, use.silence to use.silencedMs)
    }

    /** It is one from the moment the next piece begins, ten seconds after at the latest, of one source or camera. */
    @Test
    fun aPieceGoesOnFromItsBeginning() {
        for ((gap, uses) in listOf(200L to 1, 10_000L to 1, 10_001L to 2)) {
            val phone = recorder()
            phone.recordings(sound(17))
            phone.camera("0", inUse = true)
            phone.pass(minute)
            phone.recordings()
            phone.camera("0", inUse = false)
            phone.pass(gap)
            phone.recordings(sound(18))
            phone.camera("0", inUse = true)
            for (later in listOf(0L, 5 * minute)) {
                phone.pass(later)
                val now = phone.now().uses
                assertEquals("$gap after $later", listOf(uses, uses), SensorKind.entries.map { kind -> now.count { it.kind == kind } })
                assertTrue(now.takeLast(2).all { it.running && it.pieces == 3 - uses })
            }
        }
        val phone = recorder()
        phone.recordings(sound(17))
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.recordings()
        phone.camera("0", inUse = false)
        phone.pass(200)
        phone.recordings(sound(18, VOICE_COMMUNICATION))
        phone.camera("1", inUse = true)
        assertEquals("another source and another camera are others", 4, phone.now().uses.size)
    }

    /** While the apps of two pieces are not told they count as one; that they cannot be one app's parts them. */
    @Test
    fun theAnswerPartsTwoThatAreNotOneApps() {
        val phone = SensorBench(interactive = false)
        phone.service(FIXTURE, microphone)
        phone.pass(minute)
        phone.read()
        phone.recordings(sound(17))
        phone.pass(20_000)
        phone.recordings()
        phone.serviceStops(FIXTURE)
        phone.pass(3_000)
        phone.service(SECOND, microphone)
        phone.recordings(sound(18))
        val before = phone.now()
        assertEquals(1, before.uses.size)
        assertEquals(Said.NOT_YET, before.uses.single().inferred.said)
        phone.pass(2 * minute)
        assertEquals(listOf(listOf(FIXTURE), listOf(SECOND)), phone.now().uses.map { apps(it.inferred) })
        assertEquals(listOf(false, true), phone.now().uses.map { it.running })
    }

    /** The apps of all its pieces are its apps, whichever ran as each began. */
    @Test
    fun aUseHasTheAppsOfAllItsPieces() {
        val phone = recorder()
        for (app in listOf(SECOND, null, "third.recorder")) {
            if (app != null) phone.service(app, microphone)
            phone.pass(2 * minute)
            phone.recordings(sound(17))
            phone.pass(minute)
            phone.recordings()
            if (app != null) phone.serviceStops(app)
            // A piece in the time between, so that the three are one use.
            repeat(2) {
                phone.pass(5_000)
                phone.recordings(sound(17))
                phone.pass(minute)
                phone.recordings()
            }
        }
        val (one, two, three) = phone.now().uses
        assertEquals(listOf(3, 3, 3), listOf(one, two, three).map { it.pieces })
        assertEquals(listOf(setOf(FIXTURE, SECOND), setOf(FIXTURE), setOf(FIXTURE, "third.recorder")), listOf(one, two, three).map { apps(it.inferred).toSet() })
        phone.pass(5 * minute)
        assertEquals("settled, they are the same", listOf(one, two, three).map { apps(it.inferred).toSet() }, phone.now().uses.map { apps(it.inferred).toSet() })
    }

    /** Of two that end beside each other one goes on in what follows, and the other in nothing: before it is settled as after. */
    @Test
    fun whatIsShownBeforeItIsSettledIsWhatIsSettled() {
        val phone = recorder()
        phone.recordings(sound(17), sound(18))
        phone.pass(minute)
        phone.recordings(sound(18))
        phone.pass(100)
        phone.recordings()
        phone.pass(200)
        phone.recordings(sound(19))
        phone.pass(3_000)
        fun lengths() = phone.now().uses.map { it.pieces to it.lengthMs }
        val before = lengths()
        assertEquals(listOf(2 to null, 1 to minute + 100), before)
        phone.pass(5 * minute)
        assertEquals(before, lengths())
    }

    /** Under the profile too, though nothing is handed over there; nor when it is turned off. */
    @Test
    fun underTheProfilePiecesAreOneUseAndNothingIsHandedOver() {
        val phone = recorder(interactive = true, profile = true)
        repeat(20) {
            phone.recordings(sound(17))
            phone.pass(20_000)
            phone.recordings()
            phone.pass(200)
        }
        assertEquals(1 to 20, phone.now().uses.let { it.size to it.single().pieces })
        // Over for good by the time the switch turns, which is the first the log hears since.
        phone.pass(30_000)
        phone.watch.follow(false)
        phone.pass(5 * minute)
        assertEquals("as it was, and not begun anew", 1 to 20, phone.now().uses.let { it.size to it.single().pieces })
        assertEquals(emptyList<SensorUse>(), phone.uses)
        assertEquals(0, phone.watch.rows.due().size)
        phone.screen(false)
        phone.screen(true)
        phone.watch.follow(true)
        assertEquals(emptyList<SeenUse>(), phone.now().uses)
    }

    /** The history wiped, or a retention chosen, while a recorder is between two pieces: "Now" keeps its use whole. */
    @Test
    fun aHistoryThatBeginsAnewLeavesNowAsItIs() {
        val phone = recorder()
        phone.recordings(sound(17))
        phone.pass(minute)
        val end = phone.elapsed
        phone.recordings()
        phone.pass(2_000)
        phone.recordings(sound(18))
        phone.recordings(sound(18), sound(20, VOICE_COMMUNICATION))
        phone.pass(100)
        phone.recordings(sound(18))
        phone.pass(500)
        phone.watch.rows.forget()
        phone.pass(minute)
        val (one, other) = phone.now().uses
        assertEquals(listOf(end - minute, null, true, SeenUse.During.NO), told(one))
        assertEquals(2, one.pieces)
        assertEquals("what was over is held on", VOICE_COMMUNICATION to 100L, other.source to other.lengthMs)
    }

    /**
     * Every timed row of the history has a use with the same times in "Now", for as long as "Now" holds it: over random phones, their
     * recordings, silences, cameras, calls, rings, clocks and midnights.
     */
    @Test
    fun everyTimedRowOfTheHistoryHasItsUse() {
        var rows = 0
        var pieces = 0
        for (seed in 0 until 400) {
            val random = Random(seed)
            val phone = SensorBench()
            val recordings = LinkedHashMap<Pair<Int, Int>, Boolean>()
            val cameras = LinkedHashSet<String>()
            var seen = 0
            repeat(80) { step ->
                when (random.nextInt(10)) {
                    0, 1, 2 -> {
                        val key = random.nextInt(1, 4) to if (random.nextBoolean()) MIC else VOICE_COMMUNICATION
                        if (recordings.remove(key) == null) recordings[key] = random.nextBoolean()
                    }
                    3 -> recordings.keys.randomOrNull(random)?.let { recordings[it] = !recordings.getValue(it) }
                    4 -> random.nextInt(2).toString().let { id -> phone.camera(id, if (cameras.remove(id)) false else cameras.add(id)) }
                    5, 6 -> phone.mode(listOf(NORMAL, IN_CALL, IN_COMMUNICATION, RINGTONE).random(random))
                    7 -> phone.screen(!phone.interactive)
                    8 -> phone.setClock(random.nextLong(-2 * hour, 2 * hour), found = random.nextBoolean())
                }
                phone.recordings(*recordings.map { (key, silenced) -> SensorLog.Recording(key.first, key.second, silenced) }.toTypedArray())
                phone.pass(if (random.nextInt(12) == 0) random.nextLong(10 * hour) else random.nextLong(15_000))
                val now = phone.now()
                val times = now.uses.map { Triple(it.kind, it.start?.elapsed, it.end?.elapsed) }
                for (use in phone.uses.drop(seen).filter { it.times != null && phone.elapsed - it.times.end.elapsed < day }) {
                    rows++
                    assertTrue("seed $seed, step $step: $use", Triple(use.kind, use.times!!.start.elapsed, use.times.end.elapsed) in times)
                }
                seen = phone.uses.size
                pieces += now.uses.count { it.pieces != 1 }
                // One that began in a call that is an hour past is not told on a page younger than six hours, and else each is.
                val running = now.uses.count { it.running }
                assertTrue("seed $seed, step $step", if (now.wide) running == recordings.size + cameras.size else running <= recordings.size + cameras.size)
            }
        }
        assertTrue("$rows rows, $pieces times one of several pieces", rows > 1_000 && pieces > 1_000)
    }

    /** Without usage access no answer comes: the questions held of one use keep their bound, and are answered once it is given. */
    @Test
    fun theQuestionsOfAUseKeepTheirBound() {
        val phone = SensorBench(knows = States.NO_ACCESS)
        phone.service(FIXTURE, microphone)
        repeat(100) {
            phone.recordings(sound(17))
            phone.pass(20_000)
            phone.recordings()
            phone.pass(200)
        }
        phone.pass(minute)
        assertEquals(Said.NO_USAGE_ACCESS, phone.now().uses.single().inferred.said)
        assertEquals(HeldUse.MOST_PARTS, reached(phone.watch) { it is Asked }.size)
        phone.knows = States.KNOWN
        phone.read()
        assertEquals(listOf(FIXTURE), apps(phone.now().uses.single().inferred))
        assertEquals("answered, they are held no more", 0, reached(phone.watch) { it is Asked }.size)
    }

    // L2: the clock.

    /** The clock set a day on and back while a use runs, and after another ended: the times shown move with it, and nothing goes. */
    @Test
    fun aClockSetMovesTheTimesAndEmptiesNothing() {
        val phone = recorder()
        phone.recordings(sound(17))
        phone.pass(hour)
        phone.recordings()
        phone.pass(hour)
        phone.recordings(sound(18))
        phone.pass(hour)
        for (step in listOf(day, -2 * day, day + 5)) {
            phone.setClock(step)
            val now = phone.now()
            val (over, runs) = now.uses
            assertEquals("$step", listOf(-3 * hour, -2 * hour, -1 * hour), listOf(over.start!!.wall, over.end!!.wall, runs.start!!.wall).map { it - phone.wall })
            assertEquals("since when", -3 * hour - minute, now.since - phone.wall)
            assertEquals(hour to true, over.lengthMs to runs.running)
        }
        assertEquals("their order is by the time since the phone started", listOf(1L, 2L), phone.now().uses.map { it.number })
    }

    // L3: a day.

    /** A use goes a day after its end, to the millisecond, at a look at the page alone; one that runs stays, for days. */
    @Test
    fun aUseGoesADayAfterItsEnd() {
        val phone = recorder()
        phone.camera("0", inUse = true)
        phone.recordings(sound(17))
        phone.pass(hour)
        phone.recordings()
        phone.pass(day - 1)
        val before = checkNotNull(phone.watch.look())
        assertEquals(2, phone.now().uses.size)
        assertEquals("nothing changed", before, phone.watch.look())
        phone.pass(1)
        assertNotEquals("the page hears of it", before, phone.watch.look())
        assertEquals("the camera that runs", listOf(SensorKind.CAMERA), phone.now().uses.map { it.kind })
        phone.pass(5 * day)
        assertEquals(6 * day + hour, phone.elapsed - phone.now().uses.single().start!!.elapsed)
    }

    // L4: whose an edge is.

    /**
     * The audit's finding 11: an app that sets the call's mode in a call and holds it all night does not take the times from its
     * night. What it records from ten minutes after the call's early end on has its times, though the normal mode never came.
     */
    @Test
    fun anAppThatHoldsTheModeDoesNotHideItsNight() {
        val phone = recorder("2026-12-22T14:00:00")
        phone.until("2026-12-22T22:30:00")
        phone.mode(IN_CALL)
        phone.pass(10 * minute)
        phone.mode(IN_COMMUNICATION)
        phone.until("2026-12-22T22:49:59")
        phone.recordings(sound(16))
        phone.pass(1_000)
        phone.camera("0", inUse = true)
        phone.until("2026-12-22T23:49:59")
        phone.recordings()
        phone.camera("0", inUse = false)
        phone.until("2026-12-23T02:00:00")
        phone.recordings(sound(17))
        phone.until("2026-12-23T04:00:00")
        phone.recordings()
        phone.until("2026-12-23T07:00:00")
        val (exactly, late, night) = phone.now().uses
        assertEquals("ten minutes after it", at("2026-12-22T22:50:00"), exactly.start?.wall)
        assertEquals("within ten minutes of the call", null to at("2026-12-22T23:49:59"), late.start to late.end?.wall)
        assertEquals(at("2026-12-23T02:00:00") to at("2026-12-23T04:00:00"), night.start?.wall to night.end?.wall)
        assertEquals("nor is it said to have been in a call", SeenUse.During.NO, night.during)
        assertEquals("the history goes by the careful end, as it did", setOf(null), phone.uses.map { it.times }.toSet())
        phone.mode(NORMAL)
        phone.pass(5_000)
        phone.recordings(sound(18))
        phone.pass(minute)
        phone.recordings()
        phone.pass(2 * hour)
        assertEquals("the normal mode at dawn is no call's end", minute, phone.now().uses.last().lengthMs)
    }

    /** An edge is a call's from ten seconds before it or its ring; until two minutes after it for a start, ten seconds for an end. */
    @Test
    fun anEdgeNearACallIsTheCalls() {
        fun edges(ring: Boolean, steps: SensorBench.(call: () -> Unit) -> Unit): Pair<Boolean, Boolean> {
            val phone = recorder()
            phone.until("2026-12-22T08:00:00")
            phone.steps {
                if (ring) {
                    phone.mode(RINGTONE)
                    phone.pass(30_000)
                }
                phone.mode(IN_CALL)
                phone.pass(5 * minute)
                phone.mode(NORMAL)
            }
            phone.until("2026-12-22T22:00:00")
            return phone.now().uses.single().let { (it.start == null) to (it.end == null) }
        }
        for (ring in listOf(false, true)) for ((before, near) in listOf(10_000L to true, 10_001L to false)) {
            assertEquals("begun $before before, ring $ring", near to false, edges(ring) { call ->
                recordings(sound(17))
                pass(before)
                call()
                pass(7 * hour)
                recordings()
            })
            assertEquals("ended $before before, ring $ring", false to near, edges(ring) { call ->
                recordings(sound(17))
                pass(hour)
                recordings()
                pass(before)
                call()
            })
            assertEquals("ended $before after", false to near, edges(ring) { call ->
                recordings(sound(17))
                pass(hour)
                call()
                pass(before)
                recordings()
            })
        }
        for ((after, near) in listOf(2 * minute to true, 2 * minute + 1 to false)) {
            assertEquals("begun $after after", near to false, edges(false) { call ->
                call()
                pass(after)
                recordings(sound(17))
                pass(7 * hour)
                recordings()
            })
        }
    }

    /** A mode of the phone's that comes again long after an early end, with no normal mode between, is another call. */
    @Test
    fun aSecondCallUnderAModeHeldOnIsACall() {
        val phone = recorder("2026-12-22T08:00:00")
        phone.mode(IN_CALL)
        phone.pass(10 * minute)
        phone.mode(IN_COMMUNICATION)
        phone.until("2026-12-22T10:00:00")
        phone.recordings(sound(17))
        phone.pass(6 * hour - 5_000)
        phone.recordings()
        phone.pass(5_000)
        phone.mode(IN_CALL)
        phone.pass(10 * minute)
        phone.recordings(sound(18))
        assertEquals(SeenUse.During.THROUGHOUT, phone.now().uses.last().during)
        phone.pass(10 * minute)
        phone.recordings()
        phone.mode(NORMAL)
        phone.pass(hour - 1)
        assertEquals("within the hour each has its times", 2, phone.now().uses.count { it.start != null && it.end != null })
        phone.pass(1)
        assertEquals("the one before it has lost its end, the one within it has none", listOf(true to false) to 1, phone.now().let { now ->
            now.uses.map { (it.start != null) to (it.end != null) } to now.beside.size
        })
    }

    // L5: the hour, and what is left.

    /** The hour runs from the first sign that the call was over; where none comes, from when the mode was no more the phone's. */
    @Test
    fun theHourRunsFromTheCallsEnd() {
        /** How long after the call's begin the start of a recording within it goes, the recording running on. */
        fun gone(call: SensorBench.() -> Unit): Long {
            val phone = recorder()
            phone.until("2026-12-22T08:00:00")
            val begun = phone.elapsed
            phone.mode(IN_CALL)
            phone.recordings(sound(17))
            phone.call()
            repeat(4 * 3_600) {
                if (phone.now().uses.first().start == null) return phone.elapsed - begun
                phone.pass(1_000)
            }
            return -1
        }
        assertEquals("the normal mode", 10 * minute + hour, gone {
            pass(10 * minute)
            mode(NORMAL)
            pass(minute)
        })
        assertEquals("the mode an app holds on, later than a carrier's call goes to it", 10 * minute + hour, gone {
            pass(10 * minute)
            mode(IN_COMMUNICATION)
            pass(30 * minute)
        })
        assertEquals("its own recording's end, three seconds after", 10 * minute + 3_000 + hour, gone {
            pass(1_000)
            mode(IN_COMMUNICATION)
            pass(3_000)
            recordings(sound(17), sound(90, VOICE_COMMUNICATION))
            pass(10 * minute - 4_000)
            recordings(sound(17))
            pass(20 * minute)
            mode(NORMAL)
        })
        assertEquals("that, with the normal mode five minutes later", 10 * minute + 3_000 + hour, gone {
            pass(1_000)
            mode(IN_COMMUNICATION)
            pass(3_000)
            recordings(sound(17), sound(90, VOICE_COMMUNICATION))
            pass(10 * minute - 4_000)
            recordings(sound(17))
            pass(5 * minute)
            mode(NORMAL)
        })
        assertEquals("no sign", 1_000 + hour, gone {
            pass(1_000)
            mode(IN_COMMUNICATION)
        })
    }

    /** What is left of each once the hour is over: both edges its own, one, or none. */
    @Test
    fun whatIsLeftAnHourAfterACall() {
        val phone = recorder()
        phone.namedNow = Named(assistant = ASSISTANT, accessibility = setOf(HELPER))
        phone.until("2026-12-22T08:00:00")
        phone.record(17, sound(17))
        phone.camera("0", inUse = true)
        phone.until("2026-12-22T09:00:00")
        phone.mode(RINGTONE)
        phone.pass(20_000)
        phone.mode(IN_CALL)
        phone.record(17, silence(17))
        phone.pass(minute)
        phone.record(18, sound(18, VOICE_COMMUNICATION))
        phone.camera("1", inUse = true)
        phone.pass(9 * minute)
        phone.camera("0", inUse = false)
        phone.camera("1", inUse = false)
        phone.mode(NORMAL)
        phone.record(17, sound(17))
        phone.until("2026-12-22T20:00:00")
        phone.record(17, null)
        phone.record(18, null)
        phone.pass(5 * minute)
        val now = phone.now()
        val (through, ended, begun) = now.uses
        assertEquals("the whole of it: its two times, and no word of the call", listOf(at("2026-12-22T08:00:00"), at("2026-12-22T20:00:00")), listOf(through.start?.wall, through.end?.wall))
        assertEquals(SeenUse.During.NO to SensorUse.Silence.NEVER, through.during to through.silence)
        assertEquals("nor for how long, which would tell the call's length", 0L, through.silencedMs)
        assertTrue("its apps with their reasons", Reason.SERVICE_OF_SENSOR in through.inferred.candidates.first { it.app == FIXTURE }.reasons)
        assertEquals("its end is the call's: no end, no length", listOf(at("2026-12-22T08:00:00"), null, null), listOf(ended.start?.wall, ended.end?.wall, ended.lengthMs))
        assertFalse("nor does it look as if it ran", ended.running)
        assertEquals("its beginning is", listOf(null, at("2026-12-22T20:00:00"), null), listOf(begun.start?.wall, begun.end?.wall, begun.lengthMs))
        assertEquals("of none begun in it that it was active then", setOf(setOf(), setOf(Reason.ASSISTANT), setOf(Reason.ACCESSIBILITY)), begun.inferred.candidates.map { it.reasons }.toSet())
        assertEquals("both: its apps alone", listOf(SensorKind.CAMERA), now.beside.map { it.kind })
        assertEquals(setOf(FIXTURE, ASSISTANT, HELPER), apps(now.beside.single().inferred).toSet())
        assertTrue(now.beside.single().inferred.candidates.all { Reason.AT_ANY_TIME.containsAll(it.reasons) })
    }

    /**
     * How long Android gave silence is told of a use that a call lay in as of any other: were it missing there, it would tell that a
     * call lay between the use's two times, however near those are.
     */
    @Test
    fun aSilenceIsToldAlikeWithACallAndWithout() {
        fun told(call: Boolean, silent: Long = 5 * minute): SeenUse {
            listed.clear()
            val phone = recorder()
            phone.until("2026-12-22T08:00:00")
            phone.record(17, sound(17))
            phone.pass(minute)
            phone.record(17, silence(17))
            phone.pass(silent)
            if (silent == 0L) for (now in listOf(null, silence(17), null)) phone.record(17, now)
            phone.record(17, sound(17))
            phone.pass(minute)
            if (call) phone.call()
            phone.until("2026-12-22T08:30:00")
            phone.record(17, null)
            phone.until("2026-12-22T18:00:00")
            return phone.now().uses.single { it.source == MIC }.copy(number = 0)
        }
        assertEquals(SensorUse.Silence.PARTLY to 5 * minute, told(call = false).let { it.silence to it.silencedMs })
        assertEquals(told(call = false), told(call = true))
        assertEquals("silent for no time at all", told(call = false, silent = 0), told(call = true, silent = 0))
        listed.clear()
    }

    /**
     * What Android gave a recorder in the call alone goes with the hour, as the history never had it: the two say the same of the use, or
     * they would tell together that a call lay in it. So the words for a silence throughout leave a call out (`sensor_silence_all`).
     */
    @Test
    fun soundInACallAloneIsToldAsTheHistoryHasIt() {
        listed.clear()
        val phone = recorder()
        phone.record(17, silence(17))
        phone.pass(hour)
        phone.mode(IN_CALL)
        phone.record(17, sound(17))
        phone.pass(10 * minute)
        phone.record(17, silence(17))
        phone.mode(NORMAL)
        phone.pass(minute)
        assertEquals("within the hour", SensorUse.Silence.PARTLY, phone.now().uses.single().silence)
        phone.pass(3 * hour)
        phone.record(17, null)
        phone.pass(minute)
        val use = phone.now().uses.single()
        assertEquals("an hour after it", SeenUse.During.NO to SensorUse.Silence.THROUGHOUT, use.during to use.silence)
        assertEquals(use.silence, phone.uses.single { it.times != null }.silence)
        listed.clear()
    }

    /** Within the hour a use says how it stood to the call, and has its times. */
    @Test
    fun withinTheHourAUseSaysThatThereWasACall() {
        val phone = recorder()
        phone.record(17, sound(17))
        phone.pass(minute)
        phone.mode(IN_CALL)
        phone.record(17, silence(17))
        phone.record(18, sound(18, VOICE_COMMUNICATION))
        phone.pass(minute)
        phone.record(18, null)
        phone.mode(IN_COMMUNICATION)
        phone.pass(10_000)
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.camera("0", inUse = false)
        phone.mode(NORMAL)
        phone.record(17, sound(17))
        phone.pass(minute)
        phone.record(17, null)
        phone.pass(20 * minute)
        val now = phone.now().uses
        assertEquals(listOf(SeenUse.During.PARTLY, SeenUse.During.THROUGHOUT, SeenUse.During.MAYBE), now.map { it.during })
        assertTrue(now.all { it.start != null && it.end != null })
        assertEquals(SensorUse.Silence.PARTLY to 2 * minute + 10_000, now.first().silence to now.first().silencedMs)
    }

    /** What the call's own recording made of the order goes with the hour, as the history never had it. */
    @Test
    fun theOrderBesideTheCallsRecordingGoesWithTheHour() {
        val phone = recorder()
        phone.service("another.recorder", microphone)
        phone.until("2026-12-22T08:00:00")
        phone.record(17, sound(17))
        phone.pass(hour)
        phone.call()
        phone.pass(5 * minute)
        val before = apps(phone.now().uses.first { it.source == MIC }.inferred)
        phone.record(17, null)
        phone.pass(2 * hour)
        val after = apps(phone.now().uses.first { it.source == MIC }.inferred)
        assertEquals(listOf(listOf(FIXTURE, "another.recorder"), listOf("another.recorder", FIXTURE)), listOf(before, after))
        assertEquals("as the history has it", after, apps(phone.uses.single { it.times != null }.inferred))
    }

    /**
     * An app that is there for a piece begun in the call alone, as the phone's own dialer, is named by a use that has both its times no
     * more; and one that has neither tells of no app that it was active, whichever piece began away from a call.
     */
    @Test
    fun thePiecesBegunInACallLeaveNoNameAndNoReason() {
        val phone = recorder()
        phone.until("2026-12-22T08:00:00")
        fun pieces(count: Int) = repeat(count) {
            phone.record(17, sound(17))
            phone.pass(minute - 200)
            phone.record(17, null)
            phone.pass(200)
        }
        pieces(5)
        phone.service(DIALER, microphone)
        phone.mode(IN_CALL)
        pieces(5)
        phone.mode(NORMAL)
        phone.serviceStops(DIALER)
        pieces(5)
        phone.pass(5 * minute)
        assertEquals(setOf(FIXTURE, DIALER), apps(phone.now().uses.single().inferred).toSet())
        phone.pass(hour)
        val whole = phone.now().uses.single()
        assertEquals("fifteen minutes, by its recorder", listOf(FIXTURE) to 15 * minute - 200, apps(whole.inferred) to whole.lengthMs)
        assertEquals(setOf(Reason.SERVICE_OF_SENSOR), whole.inferred.candidates.single().reasons)
        phone.mode(IN_CALL)
        pieces(5)
        phone.mode(NORMAL)
        pieces(10)
        phone.mode(IN_CALL)
        pieces(1)
        phone.mode(NORMAL)
        phone.until("2026-12-22T14:00:00")
        val timeless = phone.now().beside.single().inferred.candidates.single()
        assertEquals("from one call to another", FIXTURE to emptySet<Reason>(), timeless.app to timeless.reasons)
    }

    /**
     * The phone sleeps from the call's end on, so that no reading came before its hour was over: the apps of what the call touched are
     * told as one comes, and not said for good to come in a moment.
     */
    @Test
    fun theAppsAreToldThoughTheReadingComesAfterTheHour() {
        for ((ownBeginning, held) in listOf(false to false, false to true, true to false, true to true)) {
            listed.clear()
            val phone = recorder()
            phone.until("2026-12-22T08:00:00")
            if (ownBeginning) {
                phone.record(17, sound(17))
                phone.pass(minute)
                phone.record(17, null)
            }
            phone.mode(IN_CALL)
            phone.service(DIALER, microphone)
            phone.record(17, sound(17))
            phone.pass(1_000)
            phone.record(17, null)
            phone.serviceStops(DIALER)
            phone.mode(NORMAL)
            // A retention chosen just then: the use is held for good before its apps are told.
            if (held) phone.watch.rows.forget()
            phone.sleep(7 * hour)
            // The screen comes on, and the log hears of it before the reading.
            phone.now()
            fun told() = phone.now().let { now -> if (ownBeginning) now.uses.single().inferred else now.beside.single().inferred }
            if (!ownBeginning) assertEquals(Said.NOT_YET, told().said)
            phone.pass(2 * minute)
            for (later in listOf(0L, minute)) {
                phone.pass(later)
                assertEquals("$ownBeginning, $held, $later", Said.ONE_OF_THESE to setOf(FIXTURE, DIALER), told().let { it.said to apps(it).toSet() })
                assertEquals(
                    "a reason of the piece begun away from the call alone",
                    mapOf(FIXTURE to if (ownBeginning) setOf(Reason.SERVICE_OF_SENSOR) else emptySet(), DIALER to emptySet()), told().candidates.associate { it.app to it.reasons },
                )
            }
        }
        listed.clear()
    }

    /**
     * A recorder's pieces are as long as each other, so their number tells how long the use was, and with its other edge when the call
     * was; and how long it had silence tells how long it was at the least. Neither is told of a use that lost an edge.
     */
    @Test
    fun aUseThatLostAnEdgeDoesNotTellItsLength() {
        for (beginsInIt in listOf(true, false)) {
            listed.clear()
            val phone = recorder()
            fun pieces(count: Int) = repeat(count) {
                phone.record(17, sound(17))
                phone.pass(30_000)
                phone.record(17, silence(17))
                phone.pass(29_800)
                phone.record(17, null)
                phone.pass(200)
            }
            if (!beginsInIt) pieces(420)
            phone.mode(IN_CALL)
            pieces(5)
            phone.mode(NORMAL)
            if (beginsInIt) pieces(420)
            assertEquals("within the hour", 425.takeUnless { beginsInIt }, phone.now().uses.single().pieces)
            phone.pass(2 * hour)
            val use = phone.now().uses.single()
            assertEquals(beginsInIt, use.start == null)
            assertEquals("$beginsInIt", null to null, use.pieces to use.silencedMs)
            assertEquals(SensorUse.Silence.PARTLY, use.silence)
        }
        // The first of them past the hour already as the next begins.
        listed.clear()
        val phone = recorder()
        phone.mode(IN_CALL)
        phone.record(17, sound(17))
        phone.pass(minute)
        phone.mode(NORMAL)
        phone.pass(7 * hour)
        assertEquals("one is one", 1, phone.now().uses.single().pieces)
        repeat(3) {
            phone.record(17, null)
            phone.pass(200)
            phone.record(17, sound(17))
            phone.pass(minute)
            assertEquals(null to true, phone.now().uses.single().let { it.pieces to it.running })
        }
        listed.clear()
    }

    /** The block without times: each sensor's own, whatever the app, and in the order of the apps, not of the calls. */
    @Test
    fun theBlockTellsNeitherAnotherSensorNorWhichCameFirst() {
        listed.clear()
        val phone = SensorBench(start = at("2026-12-22T00:20:00"), interactive = false)
        for (app in listOf("z.recorder", "a.recorder")) {
            phone.service(app, microphone or Candidates.TYPE_CAMERA)
            phone.pass(minute)
            phone.mode(IN_CALL)
            phone.record(17, sound(17))
            phone.camera("0", inUse = true)
            phone.pass(minute)
            phone.record(17, null)
            phone.camera("0", inUse = false)
            phone.mode(NORMAL)
            phone.serviceStops(app)
            phone.pass(hour)
        }
        phone.pass(6 * hour)
        assertEquals(
            SensorKind.entries.flatMap { kind -> listOf("a.recorder", "z.recorder").map { kind to listOf(it) } },
            phone.now().beside.map { it.kind to apps(it.inferred) },
        )
        listed.clear()
    }

    /** A flood of short recordings pushes out none that lost an edge to a call: how long it was is not known, so it is not the shortest. */
    @Test
    fun aFloodPushesOutNoUseThatLostAnEdge() {
        val phone = recorder()
        phone.until("2026-12-22T08:00:00")
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.mode(IN_CALL)
        phone.camera("0", inUse = false)
        phone.mode(NORMAL)
        phone.pass(2 * hour)
        repeat(SensorLog.MAX_SESSIONS + 50) {
            phone.recordings(sound(17))
            phone.pass(minute + it)
            phone.recordings()
            phone.pass(15_000)
        }
        phone.pass(minute)
        val now = phone.now()
        assertEquals(mapOf(SensorKind.MICROPHONE to 51), now.dropped)
        assertEquals(at("2026-12-22T08:00:00") to null, now.uses.single { it.kind == SensorKind.CAMERA }.let { it.start?.wall to it.end })
    }

    /** Why no app of such a use is known would date the call too, as that the phone was not unlocked yet since it started. */
    @Test
    fun aCallBeforeTheFirstUnlockIsNotToldToHaveBeenThen() {
        val phone = recorder()
        phone.knows = States.LOCKED
        phone.mode(IN_CALL)
        phone.camera("0", inUse = true)
        phone.pass(5 * minute)
        phone.camera("0", inUse = false)
        phone.mode(NORMAL)
        phone.pass(minute)
        assertEquals("within the hour", Said.BEFORE_UNLOCK, phone.now().uses.single().inferred.said)
        phone.knows = States.KNOWN
        phone.pass(7 * hour)
        assertEquals(Said.NOT_ANSWERED, phone.now().beside.single().inferred.said)
    }

    /**
     * A word on a call stands only where the call can lie anywhere in six hours or more: before, the use is left out; and one whose
     * own edge lies nearer than that to the page's is told without it.
     */
    @Test
    fun aWordOnACallWaitsForSixHours() {
        val phone = recorder("2026-12-22T12:00:00")
        phone.until("2026-12-22T13:00:00")
        phone.camera("0", inUse = true)
        phone.recordings(sound(17))
        phone.pass(hour)
        phone.mode(IN_CALL)
        phone.recordings()
        phone.pass(minute)
        phone.camera("1", inUse = true)
        phone.recordings(sound(18, VOICE_COMMUNICATION))
        phone.pass(minute)
        phone.camera("1", inUse = false)
        phone.mode(NORMAL)
        phone.pass(minute)
        phone.recordings()
        phone.pass(hour)
        val early = phone.now()
        assertFalse(early.wide)
        assertEquals("the camera that ran on, alone", listOf(false), early.uses.map { it.start == null })
        assertEquals(emptyList<SeenBeside>(), early.beside)
        phone.until("2026-12-22T17:59:59")
        assertEquals(1 to 0, phone.now().let { it.uses.size to it.beside.size })
        val before = phone.watch.look()
        phone.pass(1_000)
        assertNotEquals("the page hears of it by the time alone", before, phone.watch.look())
        val wide = phone.now()
        assertEquals("the others, without their times", listOf(1, 2), listOf(wide.uses.size, wide.beside.size))
        phone.until("2026-12-22T19:00:00")
        val later = phone.now()
        assertEquals("from its own beginning six hours have passed", listOf(null, MIC), later.uses.map { it.source })
        assertEquals(at("2026-12-22T13:00:00") to null, later.uses.last().let { it.start!!.wall to it.end })
        assertEquals(2, later.beside.size)
    }

    /**
     * The history's test of calls, on the view: an hour after a call, at four times of the day, it is the same, but for the own edge of
     * a use that has one; and the same as without the call but for what says that there was one.
     */
    @Test
    fun theViewIsTheSameWheneverTheCallWas() {
        val calls = listOf("2026-12-22T01:07:00", "2026-12-22T09:30:20", "2026-12-22T12:00:00", "2026-12-22T21:44:50")
        val (dawn, night) = "2026-12-22T00:30:00" to "2026-12-22T23:30:00"
        val ways = mapOf<String, SensorBench.(call: (SensorBench.() -> Unit) -> Unit) -> Unit>(
            "a call alone" to { call -> call { call() } },
            "wholly within it" to { call ->
                call {
                    mode(IN_CALL)
                    record(17, sound(17))
                    pass(5 * minute)
                    record(17, null)
                    mode(NORMAL)
                }
            },
            "one recording, all day" to { call ->
                until(dawn)
                record(17, sound(17))
                call { call() }
                until(night)
                record(17, null)
            },
            "one that still runs" to { call ->
                until(dawn)
                record(17, sound(17))
                call { call() }
            },
            "a camera, all day" to { call ->
                until(dawn)
                camera("0", inUse = true)
                call { call() }
                until(night)
                camera("0", inUse = false)
            },
            "one that begins in it and still runs" to { call ->
                call {
                    mode(IN_CALL)
                    record(17, sound(17))
                    pass(5 * minute)
                    mode(NORMAL)
                }
            },
            "one that ends in it" to { call ->
                until(dawn)
                record(17, sound(17))
                call {
                    mode(IN_CALL)
                    pass(5 * minute)
                    record(17, null)
                    pass(5 * minute)
                    mode(NORMAL)
                }
            },
        )
        for ((way, steps) in ways) {
            val views = (calls + null).map { time ->
                listed.clear()
                val phone = recorder()
                phone.namedNow = Named(assistant = ASSISTANT)
                phone.steps { run -> if (time != null) phone.until(time).also { phone.run() } }
                phone.until("2026-12-22T23:59:00")
                phone.screen(true)
                phone.now()
            }
            for ((time, view) in calls.zip(views)) assertEquals("$way, at $time", views.first().copy(uses = numbered(views.first())), view.copy(uses = numbered(view)))
            if (way.endsWith("all day") || way.startsWith("one that still")) {
                val (with, without) = views.first() to views.last()
                assertEquals("$way: as without a call", without.uses, with.uses.filter { it.source != VOICE_COMMUNICATION })
            }
        }
        listed.clear()
    }

    /**
     * A use that keeps both its times an hour after a call is told as it is of the same day without that call, whatever the call did to it:
     * over random days of recordings, pieces and cameras, with the call at a random time of each.
     */
    @Test
    fun aUseThatKeepsItsTimesIsToldAsWithoutTheCall() {
        var through = 0
        for (seed in 0 until 300) {
            /** The day's steps, the same with the call and without: what begins, ends and is silenced, by the time since it began. */
            val random = Random(seed)
            val steps = ArrayList<Pair<Long, (SensorBench, MutableMap<Int, Boolean>) -> Unit>>()
            var time = minute
            while (time < 10 * hour) {
                val session = random.nextInt(1, 4)
                val camera = random.nextInt(2).toString()
                steps += time to when (random.nextInt(8)) {
                    0, 1, 2 -> { _, now -> if (now.remove(session) == null) now[session] = false }
                    3 -> { _, now -> if (session in now) now[session] = !now.getValue(session) }
                    4 -> { phone, _ -> phone.camera(camera, inUse = "camera:$camera" !in phone.running()) }
                    5 -> { phone, _ -> phone.screen(!phone.interactive) }
                    6 -> { phone, _ -> phone.front(listOf(LAUNCHER, SECOND).random(Random(time)), from = null) }
                    else -> { _, now -> if (now.remove(session) == null) now[session] = true }
                }
                time += if (random.nextInt(4) == 0) random.nextLong(2 * hour) else random.nextLong(20_000)
            }
            val at = random.nextLong(2 * minute, 10 * hour)
            val opposite = random.nextBoolean()
            fun view(call: Boolean): SensorSnapshot {
                listed.clear()
                val phone = recorder()
                val from = phone.elapsed
                val now = HashMap<Int, Boolean>()
                var up = false
                fun tell() {
                    val own = if (up) listOf(sound(90, VOICE_COMMUNICATION)) else emptyList()
                    phone.recordings(*(now.toSortedMap().map { (session, silent) -> SensorLog.Recording(session, MIC, if (up) !opposite || !silent else silent) } + own).toTypedArray())
                }
                val calls = if (!call) emptyList() else listOf<Pair<Long, (SensorBench, MutableMap<Int, Boolean>) -> Unit>>(
                    at to { one, _ -> one.mode(IN_CALL).also { up = true }.also { one.service(DIALER, microphone) } },
                    at + 5 * minute to { one, _ -> one.serviceStops(DIALER).also { up = false }.also { tell() }.also { one.mode(NORMAL) } },
                )
                for ((whenever, step) in (steps + calls).sortedBy { it.first }) {
                    phone.pass(from + whenever - phone.elapsed)
                    step(phone, now)
                    tell()
                }
                phone.pass(from + 12 * hour - phone.elapsed)
                return phone.now()
            }
            val (with, without) = view(call = true) to view(call = false)
            fun shown(use: SeenUse) = use.copy(number = 0, silence = null, silencedMs = null, inferred = use.inferred.copy(candidates = emptyList()))
            for (use in with.uses.filter { it.start != null && (it.end != null || it.running) }) {
                val same = without.uses.find { shown(it) == shown(use) }
                assertNotNull("seed $seed, the call at $at: $use\nof ${without.uses.filter { it.kind == use.kind && it.start == use.start }}", same)
                for (app in use.inferred.candidates) assertTrue("seed $seed: $app, $same", same!!.inferred.candidates.any { it.app == app.app && it.reasons.containsAll(app.reasons) })
                if (use.kind == SensorKind.CAMERA) continue
                // The call's time, and the seconds beside it, count as what it had before, and nothing in the words says that something does.
                assertTrue("seed $seed: $use, $same", kotlin.math.abs(same!!.silencedMs!! - use.silencedMs!!) <= 5 * minute + 20_000)
                if (use.silence == SensorUse.Silence.PARTLY) assertTrue("$use", use.silencedMs > 0)
                if (use.silence == SensorUse.Silence.NEVER) assertEquals("$use", 0L, use.silencedMs)
                if (use.start!!.elapsed < 1_000_000 + minute + at && (use.end?.elapsed ?: Long.MAX_VALUE) > 1_000_000 + minute + at) through++
            }
        }
        assertTrue("$through uses that a call lay in", through > 100)
        listed.clear()
    }

    /**
     * One whose beginning is not told stands by its end, and its number says no place: between what began before and after it, it would
     * date the call as its time did.
     */
    @Test
    fun aUseWithNoBeginningStandsByItsEnd() {
        val phone = recorder()
        phone.until("2026-12-22T08:00:00")
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.camera("0", inUse = false)
        phone.pass(hour)
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(minute)
        phone.mode(NORMAL)
        phone.pass(hour / 2)
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.camera("0", inUse = false)
        assertEquals(listOf(SensorKind.CAMERA, SensorKind.MICROPHONE, SensorKind.CAMERA), phone.now().uses.map { it.kind })
        phone.until("2026-12-22T20:00:00")
        phone.recordings()
        phone.pass(minute)
        val now = phone.now().uses
        assertEquals(listOf(SensorKind.CAMERA, SensorKind.CAMERA, SensorKind.MICROPHONE), now.map { it.kind })
        assertEquals("the numbers of what began before and after it are left as they are", listOf(1L, 3L, -1L), now.map { it.number })
        phone.mode(IN_CALL)
        phone.camera("1", inUse = true)
        phone.mode(NORMAL)
        phone.pass(hour)
        assertEquals("one that runs stands last", listOf(1L, 3L, -1L, -2L), phone.now().uses.map { it.number })
    }

    /** The numbers are the order's alone. */
    private fun numbered(view: SensorSnapshot) = view.uses.mapIndexed { i, use -> use.copy(number = i.toLong()) }

    /**
     * **On the memory itself:** an hour after a call no field of the log holds a time of it, by either clock, whatever it touched, with
     * the mode normal or held on. What the sealed history has still to write of it is its own: [SensorHistory], and of a use that
     * still runs what the day's record counts by, when it began and when it ran under the phone's mode.
     */
    @Test
    fun anHourAfterACallNothingInMemoryDatesIt() {
        for (way in listOf("normal", "as the A56 shows it", "held on", "held on with no sign")) for (runsOn in listOf(false, true)) {
            listed.clear()
            val phone = recorder(interactive = true)
            phone.namedNow = Named(assistant = ASSISTANT)
            phone.record(17, sound(17))
            phone.until("2026-12-22T08:00:00")
            phone.screen(false)
            phone.pass(hour)
            val from = phone.wall to phone.elapsed
            phone.mode(RINGTONE)
            phone.pass(15_000)
            phone.service(DIALER, microphone)
            phone.record(17, silence(17))
            phone.mode(IN_CALL)
            phone.pass(2_000)
            if (way != "normal") phone.mode(IN_COMMUNICATION)
            phone.record(18, sound(18))
            if (way != "held on with no sign") phone.record(90, sound(90, VOICE_COMMUNICATION))
            phone.camera("0", inUse = true)
            phone.pass(10 * minute)
            phone.camera("0", inUse = false)
            phone.record(90, null)
            phone.pass(2_000)
            if (!way.startsWith("held")) phone.mode(NORMAL)
            phone.serviceStops(DIALER)
            phone.record(17, sound(17))
            phone.pass(8_000)
            if (!runsOn) phone.record(18, null)
            phone.pass(1_000)
            phone.camera("1", inUse = true)
            phone.pass(3_000)
            val until = phone.wall to phone.elapsed
            phone.pass(20 * minute)
            if (!runsOn) phone.recordings().also { phone.camera("1", inUse = false) }
            phone.screen(true)
            phone.pass(20 * minute)
            // Nor what is reckoned from it: ten minutes after its early end an edge is no longer its.
            fun held() = times(phone.watch).filterValues { of ->
                listOf(of, of - Called.LATE_MS).any { it in from.first..until.first || it in from.second..until.second }
            }.keys
            assertTrue("$way: within the hour it is there", held().any { "view" in it || "held" in it })
            phone.pass(2 * hour)
            assertNotNull(phone.watch.look())
            val history = Regex("""watch\.log\.uses\.\d+\.(begun\.(wall|elapsed)|inCalls\.\d+\.(from|until)|(silent|heard)\.since)""")
            assertEquals("$way, $runsOn", emptyList<String>(), held().filterNot { runsOn && history.matches(it) }.sorted())
        }
        listed.clear()
    }

    /**
     * Nor does a length tell it: how long a use ran that lost its beginning, reckoned from now or from its end, would be that beginning. So at one
     * moment, hours after, the screen on once since but the phone not unlocked, the memory is the same whenever the call was, but for the sealed
     * history's own.
     */
    @Test
    fun anHourAfterACallNoLengthInMemoryDatesIt() {
        for (runsOn in listOf(true, false)) for (camera in listOf(false, true)) for (silent in listOf(false, true)) for (open in listOf(false, true)) {
            fun held(call: Long): Map<String, Long> {
                val phone = SensorBench(heard = false)
                phone.screen(false)
                phone.pass(call)
                phone.mode(IN_CALL)
                phone.pass(minute)
                phone.recordings(SensorLog.Recording(17, SensorBench.MIC, silent))
                if (camera) phone.camera("0", inUse = true)
                phone.pass(minute)
                phone.mode(NORMAL)
                // With a page open, that looks each second, what is added up only since the call's hour ended would tell of it as well.
                while (phone.elapsed < 1_000_000 + 8 * hour) phone.pass(minute).also { if (open) phone.watch.look() }
                // A recorder in pieces goes on in others, the first of which alone began in the call.
                repeat(3) { i -> phone.recordings(SensorLog.Recording(18 + i, SensorBench.MIC, silent)).also { phone.pass(5 * minute) } }
                if (!runsOn) phone.recordings().also { phone.camera("0", inUse = false) }
                phone.pass(3 * minute)
                phone.screen(true)
                assertNotNull(phone.watch.look())
                return times(phone.watch)
            }
            val history = Regex("""watch\.log\.uses\.\d+\.(before\.)?(begun\.(wall|elapsed)|inCalls\.\d+\.(from|until)|(silent|heard)\.since|days\.\d+\.(outside|silenced)Ms)""")
            val (one, other) = held(hour) to held(hour + 40 * minute)
            assertTrue("something of it is held", one.keys.any { ".uses." in it || ".view." in it })
            assertEquals("runs on: $runsOn, a camera: $camera, silent: $silent, a page open: $open", emptyList<String>(), (one.keys + other.keys).filter { one[it] != other[it] && !history.matches(it) })
        }
    }

    /** One that a call began with the screen on, and that runs on with it off once the call's hour is over, still counts for the notice. */
    @Test
    fun aUseWhoseBeginningIsForgottenStillCountsOnceItRanOn() {
        val phone = SensorBench(heard = false)
        phone.mode(IN_CALL)
        phone.pass(minute)
        phone.recordings(sound(17))
        phone.pass(minute)
        phone.mode(NORMAL)
        phone.pass(2 * hour)
        phone.screen(false)
        phone.pass(11 * hour)
        phone.screen(true)
        phone.unlock()
        assertEquals("and in the line, by then", 660 to 1, phone.outside.single().let { it.line!!.microphone to it.new })
    }

    /** The line of a window with the screen off goes with the hour, if a call touched it; another stays. */
    @Test
    fun theLineOfTheScreenOffTimeGoesIfACallTouchedIt() {
        for ((way, stays) in listOf("no call" to true, "within it" to false, "it ended as the phone rang" to false, "long after it" to true, "it began after one" to false)) {
            val phone = recorder(interactive = true)
            if (way == "it began after one") {
                phone.mode(IN_CALL)
                phone.pass(minute)
                phone.mode(NORMAL)
                phone.pass(9_000)
            }
            phone.screen(false)
            phone.recordings(sound(17))
            phone.pass(hour)
            if (way == "within it") phone.mode(IN_CALL).also { phone.pass(minute) }.also { phone.mode(NORMAL) }
            phone.pass(minute)
            phone.screen(true)
            phone.pass(if (way == "it ended as the phone rang") 9_000 else 11_000)
            if (way.startsWith("it ended") || way.startsWith("long")) phone.mode(RINGTONE).also { phone.pass(20_000) }.also { phone.mode(IN_CALL) }
            phone.pass(minute)
            phone.mode(NORMAL)
            phone.pass(50 * minute)
            if (way != "it began after one") assertNotNull("$way, within the hour", phone.now().screenOff)
            phone.pass(20 * minute)
            assertEquals(way, stays, phone.now().screenOff != null)
            phone.screen(false)
            phone.pass(minute)
            assertEquals("$way: the next has a line of its own", minute, phone.now().screenOff!!.microphoneMs)
        }
    }

    /** One whose end is a call's goes a day after, by steps of six hours: when it goes dates the call no closer. */
    @Test
    fun whatHasNoEndGoesBySteps() {
        val went = listOf("06:30:00", "09:00:00", "12:10:00").map { time ->
            val phone = recorder("2026-12-22T00:00:00")
            phone.camera("1", inUse = true)
            phone.until("2026-12-22T$time")
            phone.mode(IN_CALL)
            phone.camera("0", inUse = true)
            phone.pass(minute)
            phone.camera("0", inUse = false)
            phone.camera("1", inUse = false)
            phone.mode(NORMAL)
            phone.pass(2 * hour)
            assertEquals(1 to 1, phone.now().let { it.uses.size to it.beside.size })
            val gone = mutableListOf<Long>()
            for (what in listOf<(SensorSnapshot) -> Int>({ it.beside.size }, { it.uses.size })) {
                for (i in 1..3_000) if (what(phone.now()) > 0) phone.pass(minute)
                gone += (phone.wall - at("2026-12-23T00:00:00")) / minute
            }
            gone
        }
        assertEquals("the first two calls lie in one stretch of six hours from the log's beginning, or the use's", listOf(listOf(360L, 361L), listOf(360L, 361L), listOf(720L, 721L)), went)
    }

    /** One that went before its day was over: till a day has passed for sure, nothing says that no use of its kind was seen. */
    @Test
    fun whatWentByStepsIsNotSaidToHaveNotBeen() {
        val phone = recorder("2026-12-22T00:00:00")
        phone.until("2026-12-22T11:00:00")
        phone.mode(IN_CALL)
        phone.camera("0", inUse = true)
        phone.pass(minute)
        phone.camera("0", inUse = false)
        phone.mode(NORMAL)
        val ended = phone.elapsed
        phone.pass(2 * hour)
        assertEquals(1 to true, phone.now().let { it.beside.size to it.showsAll(SensorKind.CAMERA) })
        for (i in 1..2 * 24 * 60) if (phone.now().beside.isNotEmpty()) phone.pass(minute)
        assertTrue("it went before its day was over", phone.elapsed - ended < day)
        assertEquals(false to true, phone.now().let { it.showsAll(SensorKind.CAMERA) to it.showsAll(SensorKind.MICROPHONE) })
        var last = phone.watch.look()
        for (i in 1..24 * 60) if (!phone.now().showsAll(SensorKind.CAMERA)) {
            last = phone.watch.look()
            phone.pass(minute)
        }
        assertTrue(phone.now().showsAll(SensorKind.CAMERA))
        assertTrue("a day, and no more than six hours on it", phone.elapsed - ended in day..day + 6 * hour)
        assertNotEquals("the page hears of it", last, phone.watch.look())
    }

    // L7: a look costs little.

    /** The number rises with each change of what is shown, and with nothing else. */
    @Test
    fun theNumberRisesWithEachChange() {
        val phone = recorder(interactive = true)
        fun look() = checkNotNull(phone.watch.look())
        var last = look()
        fun changed(what: String, rose: Boolean, step: () -> Unit) {
            step()
            val now = look()
            assertEquals(what, rose, now > last)
            last = now
        }
        changed("nothing", false) { repeat(100) { phone.pass(1_000).also { assertEquals(last, look()) } } }
        changed("a recording", true) { phone.recordings(sound(17)) }
        changed("its app", true) { phone.pass(10_000) }
        changed("it runs on", false) { phone.pass(hour) }
        changed("the same list again", false) { phone.recordings(sound(17)) }
        changed("its silence", true) { phone.recordings(silence(17)) }
        changed("its end", true) { phone.recordings() }
        changed("a camera", true) { phone.camera("0", inUse = true) }
        phone.pass(minute)
        last = look()
        changed("a call", true) { phone.mode(IN_CALL) }
        changed("the call goes on", false) { phone.pass(minute) }
        changed("its end", true) { phone.mode(NORMAL) }
        changed("the call's margins go", false) { phone.pass(10 * minute) }
        changed("the hour", true) { phone.pass(hour) }
        changed("the clock", true) { phone.setClock(hour) }
        changed("what Android does not tell", true) { phone.watch.sees(microphone = false, cameras = true) }
        changed("a clear", true) { phone.clear() }
        phone.pass(minute)
        last = look()
        changed("six hours, for the words on a call", false) { phone.pass(5 * hour) }
        phone.now()
        last = look()
        changed("and once they are full", true) { phone.pass(hour) }
        phone.watch.stop()
        assertNull(phone.watch.look())
    }

    /** What no page asks for costs no question of Android's: a look asks nothing, and neither tells of other profiles. */
    @Test
    fun aLookAsksAndroidNothing() {
        val asked = mutableListOf<String>()
        val phone = object : SensorPhone {
            override val own = "own"
            override val toldEveryMode = true
            override fun granted(app: String, kind: SensorKind) = true.also { asked += "granted" }
            override fun types(service: Service) = 0.also { asked += "types" }
            override fun moment() = Moment(10, 10, true, false, NORMAL).also { asked += "moment" }
            override fun times() = Moment(20, 20, true, false, NORMAL)
            override fun named() = Named().also { asked += "named" }
            override fun profile() = false
            override fun cameras() = emptySet<String>().also { asked += "cameras" }
            override fun watch(events: SensorEvents) = Unit
            override fun unwatch() = Unit
            override fun later(ms: Long, work: () -> Unit) = Unit
            override val sdk = 34
            override val user = 0
            override fun record(kind: SensorKind, then: (RecordRead) -> Unit) = Unit.also { asked += "record" }
        }
        val watch = SensorWatch(phone, object : LogClock {
            override fun now() = 10L
            override fun zone() = ZoneOffset.UTC
        })
        watch.start(object : org.visadahyu.datapavan.network.activity.EventsSource {
            override fun wantedFor(moment: Long) = Unit
            override fun forget(at: Long) = Unit
        })
        asked.clear()
        repeat(60) { watch.look() }
        assertEquals(emptyList<String>(), asked)
        watch.snapshot()
        assertEquals(listOf("moment", "cameras"), asked)
        watch.stop()
        assertFalse(SensorPhone::class.java.declaredMethods.any { "rofiles" in it.name })
    }

    // L8: since when.

    /** Since the log began, or was cleared, whichever is later. */
    @Test
    fun theViewSaysSinceWhen() {
        val phone = SensorBench(start = at("2026-12-22T00:20:00"))
        phone.pass(3 * hour)
        assertEquals(at("2026-12-22T00:20:00") to 3 * hour, phone.now().let { it.since to it.heldMs })
        phone.clear()
        phone.pass(hour)
        assertEquals(at("2026-12-22T03:20:00") to hour, phone.now().let { it.since to it.heldMs })
        phone.watch.rows.forget()
        assertEquals("the history begun anew clears nothing here", hour, phone.now().heldMs)
    }

    /** What runs now is told by itself, whether or not its use may be told yet. */
    @Test
    fun whatIsInUseNow() {
        val phone = recorder()
        assertEquals(SensorSnapshot.InUse.NO to SensorSnapshot.InUse.NO, phone.now().let { it.microphone to it.cameras })
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        assertEquals(SensorSnapshot.InUse.SILENCED, phone.now().microphone)
        phone.recordings(silence(17), sound(18))
        phone.camera("0", inUse = true)
        phone.mode(NORMAL)
        phone.pass(2 * hour)
        val now = phone.now()
        assertEquals("begun in a call, on a page younger than six hours", emptyList<SeenUse>(), now.uses)
        assertEquals(SensorSnapshot.InUse.YES to SensorSnapshot.InUse.YES, now.microphone to now.cameras)
    }

    /** Every long number the log holds in memory, by the way to it; what the sealed history holds is its own. */
    internal fun times(watch: SensorWatch): Map<String, Long> {
        val found = LinkedHashMap<String, Long>()
        walk(watch) { path, value -> if (value is Long) found[path] = value }
        return found
    }

    private fun reached(watch: SensorWatch, wanted: (Any) -> Boolean): List<Any> {
        val found = ArrayList<Any>()
        walk(watch) { _, value -> if (wanted(value) && found.none { it === value }) found += value }
        return found
    }

    /** Each thing [watch]'s log holds, however deep, by the names of the fields that lead to it. */
    private fun walk(watch: SensorWatch, visit: (String, Any) -> Unit) {
        val seen = java.util.IdentityHashMap<Any, Unit>()
        fun go(path: String, value: Any?) {
            if (value == null || value is SensorHistory || value is LogClock || value is Function<*> || value is Pieces) return
            visit(path, value)
            when (value) {
                is Number, is String, is Boolean, is Enum<*>, is Class<*> -> return
                is Map<*, *> -> value.entries.forEachIndexed { i, (key, one) -> go("$path.key$i", key).also { go("$path.$i", one) } }
                is Collection<*> -> value.forEachIndexed { i, one -> go("$path.$i", one) }
                else -> {
                    if (!value.javaClass.name.startsWith("org.visadahyu") && value !is Pair<*, *> || seen.put(value, Unit) != null) return
                    for (field in value.javaClass.declaredFields) {
                        if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                        field.isAccessible = true
                        go("$path.${field.name}", field.get(value))
                    }
                }
            }
        }
        val log = SensorWatch::class.java.getDeclaredField("log").also { it.isAccessible = true }
        go("watch.log", log.get(watch))
    }
}
