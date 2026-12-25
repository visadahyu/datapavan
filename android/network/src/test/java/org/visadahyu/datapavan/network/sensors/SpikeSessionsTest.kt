package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.ASSISTANT
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.CAMCORDER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.KEYS
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.LAUNCHER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.SECOND
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/**
 * BH2's spike's scripted sessions (lab/sensor-log/check.py, CASES), each by its name there, told to the product's log as
 * Android told them to the spike's observer (docs/spikes/2026-12-bh2-sensor-log.md), and held to the spike's criteria:
 * every session logged with its start and end, its silence right, the lab app among the candidates and first wherever it
 * was the only one, and a call counted as a call and nothing else as one.
 */
class SpikeSessionsTest {
    private val microphone = Candidates.TYPE_MICROPHONE
    private val camera = Candidates.TYPE_CAMERA

    private fun bench(toldEveryMode: Boolean = true) = SensorBench(toldEveryMode).apply {
        namedNow = Named(assistant = ASSISTANT, keyboard = KEYS)
        denied += LAUNCHER
        front(LAUNCHER)
        pass(10_000)
    }

    /** The one session of a case: logged from [from] for [length] ms, with no call, the fixture first. */
    private fun SensorBench.alone(from: Long, length: Long, call: InCall = InCall.NO): SensorSession {
        pass(70_000)
        val session = sessions().single()
        assertEquals(from, session.start.wall)
        assertEquals(from + length, session.end?.wall)
        assertEquals(Edge.SENSOR to Edge.SENSOR, session.startedBy to session.endedBy)
        assertEquals(call, session.inCall)
        assertEquals("first of ${names(session)}", FIXTURE, names(session).firstOrNull())
        return session
    }

    @Test
    fun recordingsInAnActivity() {
        for ((case, source) in listOf("act-mic" to MIC, "act-voice" to VOICE_COMMUNICATION, "act-camcorder" to CAMCORDER)) {
            val phone = bench()
            val from = phone.wall
            // The recording starts as the activity is created, before Android has it on screen.
            phone.recordings(sound(17, source))
            phone.pass(60)
            phone.front(FIXTURE, from = LAUNCHER)
            phone.pass(3_940)
            phone.recordings()
            val session = phone.alone(from, 4_000)
            assertEquals(case, source, session.source)
            assertEquals(case, listOf(Stretch(from, from + 4_000, silenced = false)), session.stretches)
        }
    }

    @Test
    fun aCameraInAnActivityAndBothAtOnce() {
        val phone = bench()
        phone.front(FIXTURE, from = LAUNCHER)
        phone.pass(500)
        val from = phone.wall
        phone.camera("0", inUse = true)
        phone.pass(4_000)
        phone.camera("0", inUse = false)
        val alone = phone.alone(from, 4_000)
        assertEquals("0", alone.camera)
        assertEquals(emptyList<Stretch>(), alone.stretches)
        // act-mic-camera
        phone.recordings(sound(18))
        phone.camera("0", inUse = true)
        phone.pass(4_000)
        phone.recordings()
        phone.camera("0", inUse = false)
        phone.pass(70_000)
        val (recording, second) = phone.sessions().drop(1)
        assertEquals(SensorKind.MICROPHONE to SensorKind.CAMERA, recording.kind to second.kind)
        assertEquals(listOf(FIXTURE, FIXTURE), listOf(recording, second).map { phone.names(it).first() })
    }

    /** Android 15 and 16 gave it silence once the screen was off; the session goes on, with both stretches. */
    @Test
    fun aRecordingInAnActivityWhenTheScreenGoesOff() {
        val phone = bench()
        phone.front(FIXTURE, from = LAUNCHER)
        phone.pass(500)
        val from = phone.wall
        phone.recordings(sound(17))
        phone.pass(2_000)
        phone.screen(false, shown = FIXTURE)
        phone.pass(1_000)
        phone.recordings(silence(17))
        phone.pass(5_000)
        phone.recordings()
        val session = phone.alone(from, 8_000)
        assertEquals(listOf(Stretch(from, from + 3_000, false), Stretch(from + 3_000, from + 8_000, true)), session.stretches)
        assertEquals(true to false, session.start.interactive to session.end?.interactive)
        val off = phone.snapshot().screenOff!!
        assertEquals("with sound, then silence, while the screen was off", 1_000L to 5_000L, off.microphoneMs to off.silencedMs)
        assertEquals(1, off.events)
    }

    @Test
    fun aServiceStartedWhileVisibleScreenOnAndOff() {
        for (off in listOf(false, true)) for (source in listOf(MIC, VOICE_COMMUNICATION, CAMCORDER)) {
            val phone = bench()
            phone.front(FIXTURE, from = LAUNCHER)
            phone.service(FIXTURE, microphone)
            phone.pass(1_000)
            phone.front(LAUNCHER, from = FIXTURE)
            if (off) phone.screen(false, shown = LAUNCHER)
            phone.pass(3_000)
            val from = phone.wall
            phone.recordings(sound(17, source))
            phone.pass(4_000)
            phone.recordings()
            phone.serviceStops(FIXTURE)
            val session = phone.alone(from, 4_000)
            assertEquals(!off, session.start.interactive)
            assertEquals(off, session.start.locked)
            assertTrue(Reason.SERVICE_OF_SENSOR in session.inferred.candidates.first().reasons)
        }
    }

    @Test
    fun aServicesCameraWithTheScreenOff() {
        val phone = bench()
        phone.service(FIXTURE, camera)
        phone.screen(false, shown = LAUNCHER)
        phone.pass(3_000)
        val from = phone.wall
        phone.camera("1", inUse = true)
        phone.pass(4_000)
        phone.camera("1", inUse = false)
        phone.alone(from, 4_000)
        assertEquals(4_000L to 1, phone.snapshot().screenOff!!.let { it.cameraMs to it.events })
    }

    /** `bg-mic`, and 30 s and 90 s after leaving: no service, the app just left before the assistant. */
    @Test
    fun aRecordingFromTheBackgroundWithNoService() {
        for (since in listOf(4_000L, 30_000L, 90_000L)) {
            val phone = bench()
            phone.front(FIXTURE, from = LAUNCHER)
            phone.pass(2_000)
            phone.front(LAUNCHER, from = FIXTURE)
            phone.pass(since)
            val from = phone.wall
            phone.recordings(silence(17))
            phone.pass(4_000)
            phone.recordings()
            val session = phone.alone(from, 4_000)
            assertEquals(setOf(Reason.JUST_LEFT), session.inferred.candidates.first().reasons)
            assertEquals(listOf(true), session.stretches.map { it.silenced })
        }
    }

    /** `bg-camera` on Android 12, 15 and 16: Android opened it and cut it a moment after. A use, though short. */
    @Test
    fun aCameraAndroidCutIsAUse() {
        val phone = bench()
        phone.front(FIXTURE, from = LAUNCHER)
        phone.pass(2_000)
        phone.front(LAUNCHER, from = FIXTURE)
        phone.pass(4_000)
        val from = phone.wall
        phone.camera("0", inUse = true)
        phone.pass(10)
        phone.camera("0", inUse = false)
        phone.alone(from, 10)
    }

    /** `two-mic-on`: the app on screen has sound; the other's service, whose type would put it first, has silence. */
    @Test
    fun twoAppsRecordAtOnceOneInFront() {
        val phone = bench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE, from = LAUNCHER)
        phone.pass(2_000)
        phone.recordings(sound(17))
        phone.pass(500)
        phone.recordings(sound(17), silence(18))
        phone.pass(4_000)
        val stopped = phone.wall
        phone.recordings(sound(18))
        phone.pass(2_000)
        phone.recordings()
        phone.pass(70_000)
        val (front, behind) = phone.sessions()
        assertEquals(FIXTURE, phone.names(front).first())
        assertEquals(SECOND, phone.names(behind).first())
        assertTrue("each lists the other", SECOND in phone.names(front) && FIXTURE in phone.names(behind))
        assertEquals("its sound came back as the first stopped", listOf(true, false), behind.stretches.map { it.silenced })
        assertEquals(stopped, behind.stretches.last().from)
    }

    /** `two-mic-off`: the second's service had sound until the first's recording, started later, took it. */
    @Test
    fun twoServicesRecordAtOnceWithTheScreenOff() {
        val phone = bench()
        phone.service(SECOND, microphone)
        phone.pass(1_000)
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.screen(false, shown = LAUNCHER)
        phone.pass(3_000)
        phone.recordings(sound(18))
        phone.pass(132)
        phone.recordings(silence(18), sound(17))
        phone.pass(4_000)
        phone.recordings(sound(18))
        phone.pass(2_000)
        phone.recordings()
        phone.pass(70_000)
        val (second, first) = phone.sessions()
        assertEquals(SECOND, phone.names(second).first())
        assertEquals(FIXTURE, phone.names(first).first())
        assertEquals(listOf(false, true, false), second.stretches.map { it.silenced })
    }

    /** `two-cam-mic`: one app's camera in front, another's recording: each kind names its own service first. */
    @Test
    fun oneAppsCameraInFrontAndAnothersRecording() {
        val phone = bench()
        phone.service(SECOND, microphone)
        phone.front(FIXTURE, from = LAUNCHER)
        phone.pass(1_000)
        phone.camera("0", inUse = true)
        phone.recordings(sound(18))
        phone.pass(4_000)
        phone.camera("0", inUse = false)
        phone.recordings()
        phone.pass(70_000)
        val (view, recording) = phone.sessions()
        assertEquals(FIXTURE, phone.names(view).first())
        assertEquals(SECOND, phone.names(recording).first())
    }

    /** `gsm-call-voice` and `gsm-call-mic`: the phone's own call, answered, the screen off; and the A56's two modes. */
    @Test
    fun aRecordingDuringThePhonesOwnCall() {
        for (source in listOf(VOICE_COMMUNICATION, MIC)) for (inCallThroughout in listOf(true, false)) {
            val phone = bench()
            phone.service(FIXTURE, microphone)
            phone.mode(RINGTONE)
            phone.pass(3_000)
            phone.mode(IN_CALL)
            phone.pass(1_000)
            if (!inCallThroughout) phone.mode(IN_COMMUNICATION)
            phone.screen(false, shown = LAUNCHER)
            phone.pass(2_000)
            val from = phone.wall
            phone.recordings(silence(17, source))
            phone.pass(4_000)
            phone.recordings()
            phone.pass(1_000)
            phone.mode(NORMAL)
            val session = phone.alone(from, 4_000, call = if (inCallThroughout) InCall.YES else InCall.MAYBE)
            assertEquals(if (inCallThroughout) IN_CALL else IN_COMMUNICATION, session.start.mode)
            val now = phone.snapshot()
            assertEquals("never as use while the screen was off without a call", 0L to 0, now.screenOff!!.let { it.microphoneMs to it.events })
            assertEquals("Android silenced it: heard nothing, so in no minutes", 0L to 4_000L, now.screenOff.let { it.callMicrophoneMs to it.silencedMs })
            val use = phone.uses.single()
            assertEquals("no time, whichever the mode", null, use.times)
            if (inCallThroughout) {
                assertEquals(1 to 4_000L, now.calls!!.let { it.recordings to it.microphoneMs })
                assertEquals("the day's count alone", false, use.hasRow)
            } else {
                assertEquals("the phone's mode was gone", 0 to 0L, now.calls!!.let { it.recordings to it.microphoneMs })
                assertEquals("its day, its minutes and its candidates", 4_000L, use.days.single().maybeMs)
                assertEquals(FIXTURE, use.inferred.candidates.first().app)
            }
        }
    }

    /**
     * The `comm-*` cases: `MODE_IN_COMMUNICATION` set by an app, whatever its traffic, is no call: the stalkerware that
     * claims one keeps its times, its candidates and its minutes while the screen was off (ADR 0060, decision 8).
     */
    @Test
    fun anAppsCommunicationModeIsNoCall() {
        for (useCamera in listOf(false, true)) {
            val phone = bench()
            phone.service(FIXTURE, if (useCamera) camera else microphone)
            phone.screen(false, shown = LAUNCHER)
            phone.pass(1_000)
            phone.mode(IN_COMMUNICATION)
            phone.pass(1_000)
            val from = phone.wall
            if (useCamera) phone.camera("0", inUse = true) else phone.recordings(sound(17, VOICE_COMMUNICATION))
            phone.pass(12_000)
            if (useCamera) phone.camera("0", inUse = false) else phone.recordings()
            phone.mode(NORMAL)
            val session = phone.alone(from, 12_000)
            assertEquals("the mode is kept as itself", IN_COMMUNICATION, session.start.mode)
            val now = phone.snapshot()
            assertEquals(12_000L to 1, now.screenOff!!.let { it.microphoneMs + it.cameraMs to it.events })
            assertEquals("with its times and its app in the history", from, phone.uses.single().times?.start?.wall)
            assertEquals(0 to 0, now.calls!!.let { it.recordings to it.cameras })
        }
    }

    /** `mode-screening` and `mode-in-call`: the app asks for the phone's modes, and Android leaves the mode normal. */
    @Test
    fun anAppThatAsksForThePhonesModesGetsNone() {
        val phone = bench()
        phone.service(FIXTURE, microphone)
        phone.pass(1_000)
        phone.mode(NORMAL)
        val from = phone.wall
        phone.recordings(sound(17))
        phone.pass(4_000)
        phone.recordings()
        phone.alone(from, 4_000)
    }

    /** A use Android refuses reaches no list, so it leaves no session; nor does an available camera never seen in use. */
    @Test
    fun aRefusedUseLeavesNoSession() {
        val phone = bench()
        phone.recordings()
        phone.camera("0", inUse = false)
        assertEquals(emptyList<SensorSession>(), phone.sessions())
    }

    /** Android 10 and 11: a call that begins and ends between a recording's own start and end, told by the calls' state. */
    @Test
    fun beforeAndroid12ACallWithinARecordingIsSplitOffByTheStateOfTheCalls() {
        for (phonesModeFor in listOf(20_000L, 1_000L)) {
            val phone = bench(toldEveryMode = false)
            phone.service(FIXTURE, microphone)
            phone.pass(1_000)
            phone.recordings(sound(17))
            phone.pass(5_000)
            phone.mode(RINGTONE)
            phone.calls(any = true)
            phone.pass(4_000)
            // Off the hook: Android says so a moment before it sets the mode, which may be the phone's for a second only.
            phone.calls(any = true)
            phone.pass(20)
            phone.mode(IN_CALL)
            phone.pass(phonesModeFor)
            phone.mode(if (phonesModeFor < 20_000) IN_COMMUNICATION else IN_CALL)
            phone.pass(20_000 - phonesModeFor)
            phone.calls(any = false)
            phone.pass(200)
            phone.mode(NORMAL)
            phone.pass(14_800)
            phone.recordings()
            phone.pass(70_000)
            val sessions = phone.sessions()
            assertEquals(listOf(InCall.NO, if (phonesModeFor < 20_000) InCall.MAYBE else InCall.YES, InCall.NO), sessions.map { it.inCall })
            assertEquals("the mode is read a tenth of a second after", listOf(9_100L, 19_920L, 15_000L), sessions.map { it.end!!.elapsed - it.start.elapsed })
            assertEquals(listOf(FIXTURE, FIXTURE, FIXTURE), sessions.map { phone.names(it).first() })
            assertEquals(1, phone.snapshot().calls!!.recordings)
        }
    }
}
