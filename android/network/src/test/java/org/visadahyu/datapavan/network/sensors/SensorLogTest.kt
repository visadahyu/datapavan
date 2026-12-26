package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.ReadingRules
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.LAUNCHER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.SECOND
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/** The sensor log's own rules (ADR 0060, decisions 1, 3 and 5): the split at a call, the day, the minutes, the bounds, the clear. */
class SensorLogTest {
    private val microphone = Candidates.TYPE_MICROPHONE

    private fun at(text: String, zone: String = "UTC") = LocalDateTime.parse(text).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()

    /** Only the stretch within the call counts as one; the parts share their recording and its candidates. */
    @Test
    fun aSessionIsSplitWhereACallBeginsAndEnds() {
        val phone = SensorBench()
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.camera("0", inUse = true)
        phone.pass(10_100)
        phone.recordings(silence(17))
        phone.mode(IN_CALL)
        phone.pass(1_000)
        phone.mode(IN_COMMUNICATION)
        phone.pass(29_000)
        phone.mode(NORMAL)
        phone.pass(15_000)
        phone.recordings()
        phone.camera("0", inUse = false)
        phone.pass(70_000)
        val parts = phone.sessions().filter { it.kind == SensorKind.MICROPHONE }
        assertEquals(listOf(InCall.NO, InCall.MAYBE, InCall.NO), parts.map { it.inCall })
        assertEquals(listOf(10_100L, 30_000L, 15_000L), parts.map { it.end!!.elapsed - it.start.elapsed })
        assertEquals(listOf(Edge.SENSOR, Edge.CALL, Edge.CALL), parts.map { it.startedBy })
        assertEquals(listOf(Edge.CALL, Edge.CALL, Edge.SENSOR), parts.map { it.endedBy })
        assertEquals("they are one recording", setOf(1L), parts.map { it.use }.toSet())
        assertEquals("each part begins with the silence that holds", listOf(true), parts[1].stretches.map { it.silenced })
        assertEquals(setOf(listOf(FIXTURE)), parts.map { phone.names(it) }.toSet())
        assertEquals("the camera likewise", 3, phone.sessions().count { it.kind == SensorKind.CAMERA })
        val calls = phone.snapshot().calls!!
        assertEquals("under the phone's own mode, for a second", CallDay(calls.day, 1, 1_000, 1, 1_000), calls)
        val recording = phone.uses.single { it.kind == SensorKind.MICROPHONE }
        assertEquals("whole, with its own two times", parts.first().start to parts.last().end, recording.times?.let { it.start to it.end })
    }

    /** The app that records is the same through the call: the parts keep the answer of the recording's own start. */
    @Test
    fun thePartsOfASplitSessionKeepTheAppsOfItsStart() {
        val phone = SensorBench()
        phone.front(FIXTURE)
        phone.recordings(sound(17))
        phone.pass(10_000)
        phone.front(LAUNCHER, from = FIXTURE)
        phone.pass(300_000)
        val readings = phone.readings
        phone.mode(IN_CALL)
        phone.pass(10_000)
        assertEquals(listOf(listOf(FIXTURE), listOf(FIXTURE)), phone.sessions().map { phone.names(it) })
        assertEquals("nothing is asked again", readings, phone.readings)
    }

    /** Two at once are two sessions of the day, and one length of time. */
    @Test
    fun theMinutesDuringCallsCountTheTimeOnce() {
        val phone = SensorBench()
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(60_000)
        phone.recordings(sound(17), silence(18))
        phone.pass(60_000)
        phone.recordings(silence(18))
        phone.pass(60_000)
        phone.recordings()
        phone.pass(60_000)
        assertEquals(2 to 180_000L, phone.snapshot().calls!!.let { it.recordings to it.microphoneMs })
    }

    /** The day's calls for the screens: a call over midnight in both days, in the phone's zone; and each day that ends is told of. */
    @Test
    fun eachDayHasItsOwnCallsInMemory() {
        val zone = "Europe/Istanbul"
        val phone = SensorBench(start = at("2026-12-22T23:50:00", zone), zone = ZoneId.of(zone))
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(9 * 60_000L)
        assertEquals(CallDay(day("2026-12-22"), recordings = 1, microphoneMs = 9 * 60_000L), phone.snapshot().calls)
        phone.pass(16 * 60_000L)
        phone.recordings()
        phone.mode(NORMAL)
        assertEquals(listOf(day("2026-12-23")), phone.days)
        assertEquals(CallDay(day("2026-12-23"), recordings = 1, microphoneMs = 15 * 60_000L), phone.snapshot().calls)
        phone.pass(24 * 3_600_000L)
        assertEquals("nothing says the day is over yet: no timer", 1, phone.days.size)
        assertEquals(CallDay(day("2026-12-24")), phone.snapshot().calls)
        assertEquals(listOf(day("2026-12-23"), day("2026-12-24")), phone.days)
    }

    /** The day's count for the screens holds no time and no app: what it is made of says so. */
    @Test
    fun theDaysCountHasNoTimeAndNoCandidate() {
        assertEquals(
            setOf("day", "recordings", "microphoneMs", "cameras", "cameraMs"),
            CallDay::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet(),
        )
    }

    /** The clock may be set while something runs: lengths are by the time since the phone started. */
    @Test
    fun aClockSetMeanwhileChangesNoLength() {
        val phone = SensorBench()
        phone.service(FIXTURE, microphone)
        phone.pass(30_000)
        phone.read()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.setClock(-3_600_000)
        phone.pass(120_000)
        phone.recordings()
        phone.pass(70_000)
        assertEquals(121_000L, phone.snapshot().screenOff!!.microphoneMs)
        val session = phone.sessions().single()
        assertEquals(121_000L, session.end!!.elapsed - session.start.elapsed)
        assertEquals("asked before the clock was set, answered after", listOf(FIXTURE), phone.names(session))
    }

    /** A session begun on the new clock before the setting was found is asked for at its own moment, either way. */
    @Test
    fun aSessionBegunOnceTheClockWasSetIsAskedForWhenItWas() {
        for (step in listOf(-3_600_000L, 3_600_000L)) {
            val phone = SensorBench()
            phone.service(FIXTURE, microphone)
            phone.pass(5_000)
            phone.read()
            phone.pass(1_000)
            // Android's time was set, the session began, and only then the tracker found it.
            phone.setClock(step, found = false)
            phone.pass(100)
            phone.recordings(sound(17))
            phone.pass(100)
            phone.read()
            phone.pass(10_000)
            assertEquals("$step", listOf(FIXTURE), phone.names(phone.sessions().single()))
        }
    }

    /** The clock set ahead before a session's question is answered: the recorder, whose event Android moved, is found. */
    @Test
    fun aClockSetAheadBeforeTheAnswerLosesNoApp() {
        val phone = SensorBench()
        phone.front(LAUNCHER)
        phone.pass(30_000)
        phone.read()
        phone.screen(false, shown = LAUNCHER)
        phone.pass(1_000)
        phone.service(FIXTURE, microphone)
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.setClock(3_600_000)
        phone.pass(120_000)
        assertEquals(listOf(FIXTURE, LAUNCHER), phone.names(phone.sessions().single()))
    }

    /** Two told apart before the clock is set, and answered after: the one in front of then, not of an hour before. */
    @Test
    fun aClockSetMovesWhenTwoWereToldApart() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE)
        phone.recordings(sound(17))
        phone.pass(30_000)
        phone.recordings(sound(17), silence(18))
        phone.pass(500)
        phone.setClock(-3_600_000)
        phone.pass(20_000)
        assertEquals(listOf(FIXTURE, SECOND), phone.names(phone.sessions().first()))
    }

    /** Each window with the screen off begins anew, and ends as the screen comes on. */
    @Test
    fun theTimeWhileTheScreenWasOff() {
        val phone = SensorBench()
        assertNull(phone.snapshot().screenOff)
        phone.recordings(sound(17))
        phone.pass(60_000)
        phone.screen(false)
        val from = phone.wall
        phone.pass(120_000)
        phone.camera("0", inUse = true)
        phone.pass(30_000)
        phone.recordings()
        phone.pass(30_000)
        phone.screen(true)
        phone.pass(60_000)
        phone.camera("0", inUse = false)
        assertEquals(
            "from the screen's going off, though the recording began before; not after it came on",
            ScreenOffUse(from, from + 180_000, microphoneMs = 150_000, cameraMs = 60_000, events = 2),
            phone.snapshot().screenOff,
        )
        phone.screen(false)
        phone.pass(5_000)
        assertEquals(ScreenOffUse(from + 240_000, null), phone.snapshot().screenOff)
    }

    /** The log's own count, which the lab checks and nothing shows: a recording that runs through two nights is in each. Outside the app it counts once ([OutsideTest]). */
    @Test
    fun aRecordingIsAnEventOfEachTimeTheScreenWasOff() {
        val phone = SensorBench()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.screen(true)
        phone.pass(1_000)
        phone.screen(false)
        phone.pass(2_000)
        assertEquals(1 to 2_000L, phone.snapshot().screenOff!!.let { it.events to it.microphoneMs })
    }

    /** A recording with a call in its middle is one event to look at, not two; and the call's minutes are apart. */
    @Test
    fun aRecordingACallSplitsIsOneEvent() {
        val phone = SensorBench()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(10_000)
        phone.mode(IN_CALL)
        phone.pass(20_000)
        phone.mode(NORMAL)
        phone.pass(5_000)
        phone.recordings()
        val off = phone.snapshot().screenOff!!
        assertEquals(Triple(15_000L, 20_000L, 1), Triple(off.microphoneMs, off.callMicrophoneMs, off.events))
    }

    /** What was in use before the log began is said to have been, never given a start of its own. */
    @Test
    fun whatWasInUseBeforeTheLogSaysSo() {
        val phone = SensorBench()
        phone.recordings(sound(17), already = true)
        phone.camera("0", inUse = true, already = true)
        phone.pass(1_000)
        phone.recordings(sound(17), sound(18))
        assertEquals(listOf(Edge.LOG, Edge.LOG, Edge.SENSOR), phone.sessions().map { it.startedBy })
    }

    /** An app may give its recording the audio session of another's: it is still a session of its own. */
    @Test
    fun aRecordingThatSharesAnothersAudioSessionIsNotHidden() {
        val phone = SensorBench()
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.recordings(sound(17), sound(17))
        phone.pass(1_000)
        phone.recordings(sound(17), sound(17), sound(17, VOICE_COMMUNICATION))
        phone.pass(1_000)
        phone.recordings(sound(17))
        val sessions = phone.sessions()
        assertEquals(listOf(MIC, MIC, VOICE_COMMUNICATION), sessions.map { it.source })
        assertEquals(1, sessions.count { it.end == null })
    }

    /** Without usage access no app is named, which is said; once it is given, the sessions held are answered too. */
    @Test
    fun withoutUsageAccessThatIsSaidAndOnceGivenTheAppsAreTold() {
        val phone = SensorBench(knows = States.NO_ACCESS)
        phone.namedNow = Named(assistant = "assistant")
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.recordings(sound(17))
        assertEquals("before any reading", Said.NOT_YET, phone.sessions().single().inferred.said)
        phone.pass(10_000)
        assertEquals(1, phone.readings)
        phone.recordings()
        phone.pass(10_000)
        assertEquals("answered, though not known: its end asks for none", 1, phone.readings)
        val session = phone.sessions().single()
        assertEquals(Said.NO_USAGE_ACCESS, session.inferred.said)
        assertEquals("no list, which would leave out the likeliest", emptyList<Candidate>(), session.inferred.candidates)
        phone.pass(3_600_000)
        assertEquals("it does not go on asking", 1, phone.readings)
        phone.knows = States.KNOWN
        phone.read()
        assertEquals(listOf(FIXTURE, "assistant"), phone.names(phone.sessions().single()))
        for ((knows, said) in listOf(States.LOCKED to Said.BEFORE_UNLOCK, ReadingRules.REFUSED to Said.NOT_ANSWERED)) {
            phone.knows = knows
            phone.recordings(sound(18))
            phone.pass(10_000)
            phone.recordings()
            assertEquals(said, phone.sessions().last().inferred.said)
        }
        assertEquals("what was answered stays", Said.ONE_OF_THESE, phone.sessions().first().inferred.said)
    }

    /** One reading a session, within ADR 0046's rates: five seconds with the screen on, a minute with it off. */
    @Test
    fun eachSessionAsksForOneReadingWithinTheRates() {
        val phone = SensorBench()
        phone.service(FIXTURE, microphone)
        phone.pass(30_000)
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.recordings()
        assertEquals(Said.NOT_YET, phone.sessions().single().inferred.said)
        phone.pass(5_000)
        assertEquals(1, phone.readings)
        assertEquals(listOf(FIXTURE), phone.names(phone.sessions().single()))
        phone.recordings(sound(18))
        phone.pass(1_000)
        phone.recordings()
        phone.pass(50_000)
        assertEquals("not a second within the minute", 1, phone.readings)
        phone.pass(10_000)
        assertEquals(2, phone.readings)
        assertEquals("told of its own moment, a minute later", FIXTURE, phone.names(phone.sessions().last()).single())
        phone.pass(3_600_000)
        assertEquals(2, phone.readings)
    }

    /** The uses held have a bound, and how many went is said; one still running stays. */
    @Test
    fun theLogKeepsItsBoundAndSaysWhatItDropped() {
        val phone = SensorBench()
        phone.recordings(sound(1))
        repeat(SensorLog.MAX_SESSIONS + 10) {
            phone.camera("0", inUse = true)
            phone.pass(10)
            phone.camera("0", inUse = false)
            phone.pass(20_000)
        }
        val now = phone.now()
        assertEquals("those that are over, and the one that runs", SensorLog.MAX_SESSIONS + 1, now.uses.size)
        assertEquals(mapOf(SensorKind.CAMERA to 10), now.dropped)
        assertEquals("the recording still running", 1L, now.uses.first().number)
        assertTrue(now.uses.first().running)
        assertEquals("the oldest of the equally short went", 12L, now.uses[1].number)
        phone.pass(26 * 3_600_000L)
        assertEquals("a day later none of it is told, nor how many went", 1 to emptyMap<SensorKind, Int>(), phone.now().let { it.uses.size to it.dropped })
    }

    /** A flood of short uses pushes out no long one, by the length of the whole, and the latest show, short as they are. */
    @Test
    fun aFloodPushesOutNoLongUse() {
        val phone = SensorBench()
        // Half an hour in pieces of ten seconds, each shorter than any of the flood.
        repeat(180) {
            phone.recordings(sound(1))
            phone.pass(10_000)
            phone.recordings()
            phone.pass(100)
        }
        phone.pass(60_000)
        repeat(2 * SensorLog.MAX_SESSIONS) { i ->
            phone.recordings(sound(i + 2))
            phone.pass(20_200 - i % 100L)
            phone.recordings()
            phone.pass(20_000)
        }
        val held = phone.now().uses
        assertEquals("the half hour, whole", 180 to 180 * 10_100L - 100, held.first().let { it.pieces to it.lengthMs })
        val last = 180L + 2 * SensorLog.MAX_SESSIONS
        assertEquals((last - SensorLog.RECENT_SESSIONS + 1..last).toList(), held.takeLast(SensorLog.RECENT_SESSIONS).map { it.number })
    }

    /** An app that has its recording silenced and given sound again and again fills no memory; the ends are kept. */
    @Test
    fun aSessionsStretchesKeepTheirBound() {
        val phone = SensorBench()
        val from = phone.wall
        phone.recordings(sound(17))
        repeat(100) {
            phone.pass(100)
            phone.recordings(silence(17))
            phone.pass(100)
            phone.recordings(sound(17))
        }
        phone.pass(100)
        phone.recordings()
        val session = phone.sessions().single()
        assertEquals(SensorLog.MAX_STRETCHES, session.stretches.size)
        assertTrue(session.stretchesDropped)
        assertEquals(Stretch(from, from + 100, silenced = false), session.stretches.first())
        assertEquals(Stretch(phone.wall - 100, phone.wall, silenced = false), session.stretches.last())
    }

    /**
     * ADR 0047's profile, along a screen-off and a screen-on as the network process clears at each: with the screen off
     * nothing is recorded and no time added up; what still runs shows from the clear, its app asked for anew; and nothing
     * of before is left, not the sessions, their numbers, the counts, nor the name of the app that was on screen.
     */
    @Test
    fun underTheProfileNothingIsKeptAcrossTheClear() {
        val phone = SensorBench(profile = true)
        phone.front("app.before")
        phone.service(FIXTURE, microphone)
        phone.pass(5_000)
        phone.camera("0", inUse = true)
        phone.pass(1_000)
        phone.camera("0", inUse = false)
        phone.recordings(sound(17))
        phone.pass(10_000)
        assertEquals(2, phone.sessions().size)
        assertTrue("app.before" in phone.names(phone.sessions().last()))
        phone.screen(false, shown = "app.before")
        phone.clear()
        assertEquals("the recording runs on, unrecorded", emptyList<SensorSession>(), phone.sessions())
        phone.pass(1_000)
        phone.camera("1", inUse = true)
        phone.mode(IN_CALL)
        phone.pass(2_000)
        phone.read()
        assertEquals("all that is held while the screen is off", setOf(FIXTURE), phone.watch.timeline.held())
        phone.pass(28_000)
        phone.mode(NORMAL)
        val off = phone.snapshot()
        assertEquals(emptyList<SensorSession>(), off.sessions)
        assertNull(off.screenOff)
        assertNull(off.calls)
        phone.camera("1", inUse = false)
        phone.screen(true)
        val on = phone.wall
        phone.clear()
        phone.pass(5_000)
        val session = phone.sessions().single()
        assertEquals(1L to 1L, session.number to session.use)
        assertEquals(on, session.start.wall)
        assertEquals(Edge.LOG, session.startedBy)
        assertEquals(on, session.stretches.single().from)
        assertEquals("the app left before the screen went off is not told", listOf(FIXTURE), phone.names(session))
        assertEquals("nor its name held", setOf(FIXTURE), phone.watch.timeline.held())
        assertNull(phone.snapshot().screenOff)
        phone.recordings()
        phone.pass(48 * 3_600_000L)
        phone.snapshot()
        assertEquals("no day is ever told of", emptyList<Long>(), phone.days)
        assertEquals("nor a recording", emptyList<SensorUse>(), phone.uses)
    }

    /** The review's M1 (2026-12-22): an app used before the lock is named nowhere in the timeline, an hour and a clear later. */
    @Test
    fun theNamesOfTheAppsUsedBeforeAClearGo() {
        val phone = SensorBench(profile = true)
        phone.front("app.before")
        phone.pass(5_000)
        phone.recordings(sound(17))
        phone.pass(10_000)
        phone.recordings()
        phone.front(LAUNCHER, from = "app.before")
        phone.pass(3_000)
        phone.read()
        assertTrue("app.before" in phone.watch.timeline.held())
        phone.screen(false, shown = LAUNCHER)
        phone.clear()
        assertEquals("at once, but for what was still open", setOf(LAUNCHER), phone.watch.timeline.held())
        phone.pass(2_500)
        phone.read()
        assertEquals("nothing runs: no name at all", emptySet<String>(), phone.watch.timeline.held())
        phone.pass(3_600_000)
        phone.screen(true)
        phone.clear()
        phone.pass(60_000)
        phone.read()
        assertEquals(emptySet<String>(), phone.watch.timeline.held())
    }

    /** A wipe with the screen off and no profile: once the screen is on again, an app just left is a candidate as ever. */
    @Test
    fun afterAWipeWithTheScreenOffTheAppsAreToldAgainFromItsComingOn() {
        val phone = SensorBench()
        phone.screen(false)
        phone.clear()
        phone.pass(60_000)
        phone.screen(true)
        phone.unlock()
        phone.front(FIXTURE)
        phone.pass(5_000)
        phone.front(LAUNCHER, from = FIXTURE)
        phone.denied += LAUNCHER
        phone.pass(5_000)
        phone.recordings(sound(17))
        phone.pass(10_000)
        assertEquals(listOf(FIXTURE, LAUNCHER), phone.names(phone.sessions().single()))
    }

    /** The review's minor 3: a clock set back after a clear, and the app in front is still told. */
    @Test
    fun aClockSetBackAfterAClearHidesNoApp() {
        val phone = SensorBench(profile = true)
        phone.front(LAUNCHER)
        phone.pass(5_000)
        phone.screen(false, shown = LAUNCHER)
        phone.clear()
        phone.pass(60_000)
        phone.screen(true)
        phone.clear()
        phone.unlock()
        phone.front(FIXTURE)
        phone.pass(10_000)
        phone.read()
        phone.setClock(-3_600_000)
        phone.pass(60_000)
        phone.front("app.after", from = FIXTURE)
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.pass(20_000)
        assertEquals(listOf("app.after", FIXTURE), phone.names(phone.sessions().single()))
    }

    /** Android's word of before a clear that comes after it shows nothing of before it. */
    @Test
    fun aLateWordOfBeforeTheClearBeginsAtTheClear() {
        val phone = SensorBench(profile = true)
        val before = phone.moment()
        phone.pass(500)
        phone.clear()
        phone.late(before) { phone.recordings(sound(17)) }
        val session = phone.sessions().single()
        assertEquals(phone.wall, session.start.wall)
        assertEquals(Edge.LOG, session.startedBy)
        // And one of the moment the screen was still on, told once it is off and cleared, is not recorded.
        val on = phone.moment()
        phone.screen(false)
        phone.pass(100)
        phone.clear()
        phone.late(on) { phone.recordings(sound(17), sound(18)) }
        assertEquals(emptyList<SensorSession>(), phone.sessions())
    }

    /** A word that comes behind a later one, from another thread, is late for the lengths too: no second is counted twice. */
    @Test
    fun aLateWordCountsNoTimeTwice() {
        val phone = SensorBench()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(8_000)
        val before = phone.moment()
        phone.pass(2_000)
        phone.recordings()
        phone.pass(5_000)
        phone.snapshot()
        phone.late(before) { phone.recordings(sound(18)) }
        phone.pass(5_000)
        assertEquals("ten, and from the last word on", 15_000L, phone.snapshot().screenOff!!.microphoneMs)
    }

    /** A recording Android gave silence only is in no minutes, and still an event to look at (ADR 0060, amended 2026-12-22). */
    @Test
    fun aSilencedRecordingIsAnEventAndNoMinutes() {
        val phone = SensorBench()
        phone.screen(false)
        phone.recordings(silence(17))
        phone.pass(60_000)
        assertEquals(ScreenOffUse(SensorBench.START, silencedMs = 60_000, events = 1), phone.snapshot().screenOff)
        phone.recordings()
        phone.pass(60_000)
        phone.snapshot()
        assertEquals("the history says so", SensorUse.Silence.THROUGHOUT, phone.uses.single().silence)
    }

    /** Turning the profile on forgets what was held; off again, the log keeps from then on, and restores nothing. */
    @Test
    fun turningTheProfileOnForgetsAndOffRestoresNothing() {
        val phone = SensorBench()
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.camera("0", inUse = true)
        phone.pass(1_000)
        phone.camera("0", inUse = false)
        phone.watch.follow(false)
        assertEquals("no change", 2, phone.sessions().size)
        phone.watch.follow(true)
        val session = phone.sessions().single()
        assertEquals(17 to Edge.LOG, session.audioSession to session.startedBy)
        assertNull(phone.snapshot().calls)
        phone.pass(20_000)
        phone.watch.follow(false)
        val off = phone.moment()
        assertEquals(1, phone.sessions().size)
        assertEquals(CallDay(day("2026-12-22")), phone.snapshot().calls)
        phone.screen(false)
        phone.pass(1_000)
        assertEquals(1_000L, phone.snapshot().screenOff!!.microphoneMs)
        phone.recordings()
        phone.pass(60_000)
        phone.snapshot()
        assertEquals("the history has it from the switch only", off to Edge.LOG, phone.uses.single().times?.let { it.start to it.startedBy })
    }

    /** The review's minor 7: the switch turned off within a call: what runs is counted with its minutes. */
    @Test
    fun theSwitchTurnedOffWithinACallCountsWhatRuns() {
        val phone = SensorBench(profile = true)
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.watch.follow(false)
        phone.pass(60_000)
        assertEquals(1 to 60_000L, phone.snapshot().calls!!.let { it.recordings to it.microphoneMs })
    }

    /** The review's minor 8: the switch turned on in the moment the tunnel starts, told while nothing runs yet, is followed. */
    @Test
    fun aSwitchTurnedOnAsTheTunnelStartsIsFollowed() {
        val phone = SensorBench(profile = false, profileNext = true)
        phone.screen(false)
        phone.recordings(sound(17))
        assertEquals(emptyList<SensorSession>(), phone.sessions())
        assertNull(phone.snapshot().calls)
    }

    /** Without the profile a wipe forgets the same way, and the log goes on, the screen off included. */
    @Test
    fun aWipeForgetsWhatWasHeldAndTheLogGoesOn() {
        val phone = SensorBench()
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(5_000)
        phone.screen(false)
        phone.pass(5_000)
        phone.clear()
        val now = phone.snapshot()
        assertEquals(1, now.sessions.size)
        assertEquals("a call's count begins anew with it", 1 to 0L, now.calls!!.let { it.recordings to it.microphoneMs })
        assertEquals(ScreenOffUse(phone.wall, null), now.screenOff)
        phone.mode(NORMAL)
        assertEquals("what runs on is one event of the window that began with it", 1, phone.snapshot().screenOff!!.events)
        phone.pass(1_000)
        phone.clear()
        assertEquals("and of the next", 1, phone.snapshot().screenOff!!.events)
    }

    /** An answer that comes after a clear reaches nothing of after it. */
    @Test
    fun anAnswerOfBeforeAClearIsDropped() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.pass(3_000)
        phone.whileAnswering = { phone.clear() }
        phone.pass(1_200)
        assertNull("the answer was under way", phone.whileAnswering)
        assertEquals(Said.NOT_YET, phone.sessions().single().inferred.said)
    }

    /** Two at once told while a reading is being answered: the order waits for the next reading, and is not lost. */
    @Test
    fun aSecondRecordingToldWhileTheFirstIsAnsweredStillCounts() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE)
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.pass(3_000)
        phone.whileAnswering = { phone.recordings(sound(17), silence(18)) }
        phone.pass(1_200)
        assertEquals("the service of the microphone's type first", listOf(SECOND, FIXTURE), phone.names(phone.sessions().first()))
        phone.pass(10_000)
        assertEquals("the app in front, which Android gave sound", listOf(FIXTURE, SECOND), phone.names(phone.sessions().first()))
    }

    /** Told apart while the apps could not be known: once they are, each part is told by the reading that covers its moment. */
    @Test
    fun twoToldApartWhileNothingWasKnownAreToldOnceItIs() {
        val phone = SensorBench(knows = States.NO_ACCESS)
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.service(SECOND, microphone)
        phone.pass(5_000)
        phone.recordings(sound(17))
        phone.pass(10_000)
        phone.recordings(silence(17), sound(18))
        phone.read()
        phone.pass(1_000)
        phone.knows = States.KNOWN
        phone.read()
        assertEquals("the apps are told, not yet which had the sound", SECOND, phone.names(phone.sessions().first()).first())
        phone.pass(10_000)
        assertEquals("the silenced one ranks the other first", FIXTURE, phone.names(phone.sessions().first()).first())
    }

    /** Which of two Android gave sound is taken once, as they were first told apart, with the screen as it was then. */
    @Test
    fun whichOfTwoHasSoundIsTakenOnce() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE)
        phone.pass(1_000)
        phone.recordings(sound(17), silence(18))
        phone.pass(200)
        phone.recordings(silence(17), sound(18))
        phone.pass(200)
        phone.screen(false, shown = FIXTURE)
        phone.pass(70_000)
        assertEquals(listOf(FIXTURE, SECOND), phone.sessions().map { phone.names(it).first() })
    }

    /** With the screen off, of two the one whose service started last has the sound, though an app was in front before. */
    @Test
    fun twoToldApartWithTheScreenOffAreToldByTheirServices() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE)
        phone.pass(30_000)
        phone.recordings(sound(18))
        phone.pass(10_000)
        phone.screen(false, logged = 50)
        phone.recordings(sound(18), silence(17))
        phone.pass(100_000)
        assertEquals("not the app that was in front as the first began", SECOND, phone.names(phone.sessions().first()).first())
    }

    /** The phone sleeps before the reading comes: an hour later the apps of the session's own moment are still told. */
    @Test
    fun aReadingAnHourLateTellsOfTheMomentAsked() {
        val phone = SensorBench()
        phone.front(FIXTURE)
        phone.pass(30_000)
        phone.read()
        phone.recordings(sound(17))
        phone.pass(500)
        phone.screen(false, shown = FIXTURE)
        phone.pass(3_600_000, asleep = true)
        assertEquals(listOf(FIXTURE), phone.names(phone.sessions().single()))
    }

    /** The review's minor 6: a camera taken out is told "unavailable" as one in use is; it is in no use. */
    @Test
    fun aCameraTakenOutIsNotInUse() {
        val phone = SensorBench()
        phone.there = setOf("0", "ext")
        phone.camera("ext", inUse = false)
        phone.there = setOf("0")
        phone.camera("ext", inUse = true)
        assertEquals(emptyList<SensorSession>(), phone.sessions())
        phone.camera("7", inUse = true)
        assertEquals("one Android never listed is in use", "7", phone.sessions().single().camera)
        phone.there = null
        phone.camera("0", inUse = true)
        assertEquals("and where it lists none now, each is", 2, phone.sessions().size)
    }

    /** Taken out while in use, Android says nothing more of it: its use ends when the screen changes, or the log is shown. */
    @Test
    fun aCameraTakenOutWhileInUseEnds() {
        for (shown in listOf(true, false)) {
            val phone = SensorBench()
            phone.there = setOf("0", "ext")
            phone.camera("ext", inUse = false)
            phone.camera("ext", inUse = true)
            phone.pass(60_000)
            phone.there = setOf("0")
            if (!shown) phone.screen(false)
            val taken = phone.moment()
            phone.pass(if (shown) 0 else 8 * 3_600_000L)
            assertEquals(taken, phone.sessions().single().end)
            assertEquals(0L, phone.snapshot().screenOff?.cameraMs ?: 0)
        }
    }

    /** A camera in use over midnight, in a call, counts on both days as a recording does. */
    @Test
    fun aCameraInACallOverMidnightCountsOnBothDays() {
        val phone = SensorBench(start = at("2026-12-22T23:59:00"))
        phone.mode(IN_CALL)
        phone.camera("0", inUse = true)
        phone.pass(120_000)
        val today = phone.snapshot().calls
        assertEquals(listOf(day("2026-12-23")), phone.days)
        assertEquals(CallDay(day("2026-12-23"), cameras = 1, cameraMs = 60_000), today)
    }

    /** A log begun with the screen off counts its window from then; one begun with it on has none. */
    @Test
    fun aLogBegunWithTheScreenOffCountsFromThen() {
        val phone = SensorBench(interactive = false)
        phone.recordings(sound(17), already = true)
        phone.pass(5_000)
        assertEquals(ScreenOffUse(SensorBench.START, microphoneMs = 5_000, events = 1), phone.snapshot().screenOff)
    }

    /** A change of silence during a call is kept, as any other. */
    @Test
    fun aChangeOfSilenceDuringACallIsKept() {
        val phone = SensorBench()
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.pass(1_000)
        assertEquals(listOf(true, false), phone.sessions().single().stretches.map { it.silenced })
    }

    /** What Android did not tell the log of is said, never read as nothing used. */
    @Test
    fun whatIsNotSeenIsSaid() {
        val phone = SensorBench()
        assertTrue(phone.snapshot().seesMicrophone && phone.snapshot().seesCameras)
        phone.watch.sees(microphone = false, cameras = true)
        val now = phone.snapshot()
        assertFalse(now.seesMicrophone)
        assertTrue(now.seesCameras)
    }

    /** With the tunnel the log ends: nothing is told or shown any more, and what ran is handed over to there. */
    @Test
    fun theLogEndsWithTheTunnel() {
        val phone = SensorBench()
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.recordings(sound(17))
        phone.pass(10_000)
        assertEquals(phone.watch, SensorWatch.current)
        val end = phone.moment()
        phone.watch.stop()
        assertNull(SensorWatch.current)
        assertNull(phone.watch.snapshot())
        phone.recordings(sound(17), sound(18))
        phone.watch.clear()
        val use = phone.uses.single()
        assertEquals(end to Edge.LOG, use.times?.let { it.end to it.endedBy })
        assertEquals(FIXTURE, use.inferred.candidates.single().app)
    }
}
