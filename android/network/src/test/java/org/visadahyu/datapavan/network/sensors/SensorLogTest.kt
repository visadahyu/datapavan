package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
        phone.pass(10_000)
        phone.recordings(silence(17))
        phone.mode(IN_CALL)
        phone.pass(1_000)
        phone.mode(IN_COMMUNICATION)
        phone.pass(29_000)
        phone.mode(NORMAL)
        phone.pass(5_000)
        phone.recordings()
        phone.camera("0", inUse = false)
        phone.pass(70_000)
        val parts = phone.sessions().filter { it.kind == SensorKind.MICROPHONE }
        assertEquals(listOf(false, true, false), parts.map { it.duringCall })
        assertEquals(listOf(10_000L, 30_000L, 5_000L), parts.map { it.end!!.elapsed - it.start.elapsed })
        assertEquals(listOf(Edge.SENSOR, Edge.CALL, Edge.CALL), parts.map { it.startedBy })
        assertEquals(listOf(Edge.CALL, Edge.CALL, Edge.SENSOR), parts.map { it.endedBy })
        assertEquals(setOf(17), parts.map { it.audioSession }.toSet())
        assertEquals("each part begins with the silence that holds", listOf(true), parts[1].stretches.map { it.silenced })
        assertEquals(setOf(listOf(FIXTURE)), parts.map { phone.names(it) }.toSet())
        assertEquals("the camera likewise", 3, phone.sessions().count { it.kind == SensorKind.CAMERA })
        val calls = phone.snapshot().calls!!
        assertEquals(CallDay(calls.day, recordings = 1, microphoneMs = 30_000, cameras = 1, cameraMs = 30_000), calls)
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

    /** A day's record once it is over, a call over midnight in both, a day with no call all the same, in the phone's zone. */
    @Test
    fun eachDaysCallsAreHandedOverOnceItIsOver() {
        val zone = "Europe/Istanbul"
        val phone = SensorBench(start = at("2026-12-22T23:50:00", zone), zone = ZoneId.of(zone))
        phone.mode(IN_CALL)
        phone.recordings(sound(17))
        phone.pass(25 * 60_000L)
        assertEquals("nothing says the day is over yet: no timer", emptyList<CallDay>(), phone.days)
        phone.recordings()
        phone.mode(NORMAL)
        assertEquals(listOf(CallDay(day("2026-12-22"), recordings = 1, microphoneMs = 10 * 60_000L)), phone.days)
        assertEquals(CallDay(day("2026-12-23"), recordings = 1, microphoneMs = 15 * 60_000L), phone.snapshot().calls)
        phone.pass(24 * 3_600_000L)
        phone.log.event(phone.moment())
        assertEquals(2, phone.days.size)
        phone.pass(24 * 3_600_000L)
        phone.log.event(phone.moment())
        assertEquals("a day with no call hands over the same record, all noughts", CallDay(day("2026-12-24")), phone.days.last())
    }

    /** The day handed over holds no time, no app and no source: what it is made of says so. */
    @Test
    fun theDaysRecordHasNoTimeAndNoCandidate() {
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
        phone.setBack(3_600_000)
        phone.pass(120_000)
        phone.recordings()
        phone.pass(70_000)
        assertEquals(121_000L, phone.snapshot().screenOff!!.microphoneMs)
        val session = phone.sessions().single()
        assertEquals(121_000L, session.end!!.elapsed - session.start.elapsed)
        assertEquals("asked before the clock was set, answered after", listOf(FIXTURE), phone.names(session))
    }

    /** A session begun on the new clock before the setting was found is asked for at its own moment, not an hour before. */
    @Test
    fun aSessionBegunOnceTheClockWasSetBackIsAskedForWhenItWas() {
        val phone = SensorBench()
        phone.service(FIXTURE, microphone)
        phone.pass(5_000)
        phone.read()
        phone.pass(1_000)
        // Android's time was set, the session began, and only then the tracker found it.
        phone.setClock(phone.wall - 3_600_000)
        phone.pass(100)
        phone.recordings(sound(17))
        phone.pass(100)
        phone.clockFoundSetBack(3_600_000)
        phone.pass(10_000)
        assertEquals(listOf(FIXTURE), phone.names(phone.sessions().single()))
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

    /** A recording that runs through two nights is an event of each. */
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
        val phone = SensorBench(basis = Basis.NO_ACCESS)
        phone.named = Named(assistant = "assistant")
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
        val readings = phone.readings
        phone.pass(3_600_000)
        assertEquals("it does not go on asking", readings, phone.readings)
        phone.basis = Basis.EVENTS
        phone.read()
        assertEquals(listOf(FIXTURE, "assistant"), phone.names(phone.sessions().single()))
        phone.basis = Basis.LOCKED
        phone.recordings(sound(18))
        phone.pass(10_000)
        assertEquals(listOf(Said.ONE_OF_THESE, Said.BEFORE_UNLOCK), phone.sessions().map { it.inferred.said })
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

    /** The sessions held have a bound: the oldest that ended goes, and how many went is said; one still running stays. */
    @Test
    fun theLogKeepsItsBoundAndSaysWhatItDropped() {
        val phone = SensorBench()
        phone.recordings(sound(1))
        repeat(SensorLog.MAX_SESSIONS + 9) {
            phone.camera("0", inUse = true)
            phone.pass(10)
            phone.camera("0", inUse = false)
        }
        val now = phone.snapshot()
        assertEquals(SensorLog.MAX_SESSIONS, now.sessions.size)
        assertEquals(10, now.dropped)
        assertEquals("the recording still running", 1L, now.sessions.first().number)
        assertNull(now.sessions.first().end)
        assertEquals(12L, now.sessions[1].number)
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
     * of before is left, not the sessions, their numbers, the counts, nor the app that was on screen.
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
        phone.pass(30_000)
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
        assertEquals(1L, session.number)
        assertEquals(on, session.start.wall)
        assertEquals(Edge.LOG, session.startedBy)
        assertEquals(on, session.stretches.single().from)
        assertEquals("the app left before the screen went off is not told", listOf(FIXTURE), phone.names(session))
        assertNull(phone.snapshot().screenOff)
        assertEquals(emptyList<CallDay>(), phone.days)
        phone.pass(48 * 3_600_000L)
        phone.log.event(phone.moment())
        assertEquals("and no day is ever handed over", emptyList<CallDay>(), phone.days)
    }

    /** Android's word of before a clear that comes after it shows nothing of before it. */
    @Test
    fun aLateWordOfBeforeTheClearBeginsAtTheClear() {
        val phone = SensorBench(profile = true)
        val before = phone.moment()
        phone.pass(500)
        phone.clear()
        phone.log.recordings(before, listOf(sound(17)), Named())
        val session = phone.sessions().single()
        assertEquals(phone.wall, session.start.wall)
        assertEquals(Edge.LOG, session.startedBy)
        // And one of the moment the screen was still on, told once it is off and cleared, is not recorded.
        val on = phone.moment()
        phone.screen(false)
        phone.pass(100)
        phone.clear()
        phone.log.recordings(on, listOf(sound(17), sound(18)), Named())
        assertEquals(emptyList<SensorSession>(), phone.sessions())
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
        phone.log.follow(phone.moment(), false, Named())
        assertEquals("no change", 2, phone.sessions().size)
        phone.log.follow(phone.moment(), true, Named())
        val session = phone.sessions().single()
        assertEquals(17 to Edge.LOG, session.audioSession to session.startedBy)
        assertNull(phone.snapshot().calls)
        phone.log.follow(phone.moment(), false, Named())
        assertEquals(1, phone.sessions().size)
        assertEquals(CallDay(day("2026-12-22")), phone.snapshot().calls)
        phone.screen(false)
        phone.pass(1_000)
        assertEquals(1_000L, phone.snapshot().screenOff!!.microphoneMs)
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
    }

    /** An answer that comes after a clear reaches nothing of after it. */
    @Test
    fun anAnswerOfBeforeAClearIsDropped() {
        val phone = SensorBench()
        phone.service(SECOND, microphone)
        phone.front(LAUNCHER)
        phone.recordings(sound(17))
        phone.pass(1_000)
        var asked = 0
        phone.log.answer(phone.wall + 60_000) { question ->
            asked++
            phone.log.clear(phone.moment(), Named())
            assertEquals(SensorKind.MICROPHONE, question.kind)
            Inferred(Basis.EVENTS, listOf(Candidate("stale", setOf(Reason.SERVICE), true)))
        }
        assertEquals(1, asked)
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
        phone.pass(1_000)
        phone.log.answer(phone.wall + 1_000) { question ->
            assertNull(question.contest)
            phone.recordings(sound(17), silence(18))
            Inferred(Basis.EVENTS, listOf(SECOND, FIXTURE).map { Candidate(it, setOf(Reason.SERVICE), true) })
        }
        assertEquals(listOf(SECOND, FIXTURE), phone.names(phone.sessions().first()))
        phone.pass(10_000)
        assertEquals("the app in front, which Android gave sound", listOf(FIXTURE, SECOND), phone.names(phone.sessions().first()))
    }

    /** What Android did not tell the log of is said, never read as nothing used. */
    @Test
    fun whatIsNotSeenIsSaid() {
        val phone = SensorBench()
        val now = phone.log.snapshot(phone.moment(), seesMicrophone = false, seesCameras = true)
        assertFalse(now.seesMicrophone)
        assertTrue(now.seesCameras)
    }
}
