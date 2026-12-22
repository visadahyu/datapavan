package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.InCall.MAYBE
import org.visadahyu.datapavan.network.sensors.InCall.NO
import org.visadahyu.datapavan.network.sensors.InCall.YES
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.CALL_SCREENING
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION

/** What counts as a call, the phone's own, and its two ends (ADR 0060, decision 1, amended 2026-12-21 and 2026-12-22). */
class PhoneCallTest {
    private fun call(toldEveryMode: Boolean = true, mode: Int = NORMAL) = PhoneCall(toldEveryMode).apply { begin(mode, 0) }

    /** Android 12 and later, along the modes Android tells a second apart: how each moment stands to a call. */
    private fun told(vararg modes: Int): List<InCall> = call().let { call ->
        modes.mapIndexed { i, mode ->
            call.mode(mode, 1_000L * (i + 1))
            call.now
        }
    }

    /** The careful end: the Galaxy A56's carrier calls (Android 17), `IN_CALL` for a second, then any app's mode to the end. */
    @Test
    fun aCallLastsFromItsModeToTheNextNormalAndUnderAnyAppsModeItMayBe() {
        assertEquals(listOf(NO, YES, MAYBE, MAYBE, NO), told(RINGTONE, IN_CALL, IN_COMMUNICATION, RINGTONE, NORMAL))
        assertEquals(listOf(YES, NO, NO), told(CALL_SCREENING, NORMAL, IN_COMMUNICATION))
        assertEquals("a redirect is the phone's too (API 33)", listOf(YES, NO), told(5, NORMAL))
        assertEquals("the phone's mode again is a call for certain", listOf(YES, MAYBE, YES), told(IN_CALL, IN_COMMUNICATION, IN_CALL))
    }

    /**
     * A messenger's call, and a recorder that claims one: the communication mode is any app's to set, so it begins no call;
     * nor does its redirect (6) or Android 17's assistant conversation (7), which are not the phone's call modes.
     */
    @Test
    fun anAppsOwnModeIsNoCall() {
        assertEquals(listOf(NO, NO, NO, NO, NO), told(IN_COMMUNICATION, 6, 7, RINGTONE, NORMAL))
    }

    /** The early end's first sign: from the phone's mode to an app's, but in the call's first seconds, as on the A56. */
    @Test
    fun theModeLeavingThePhonesIsASignButInTheCallsFirstSeconds() {
        val a56 = call()
        a56.mode(IN_CALL, 1_000)
        a56.mode(IN_COMMUNICATION, 2_053)
        assertNull("how the phone shows its call", a56.overBy(3_600_000))
        val late = call()
        late.mode(IN_CALL, 1_000)
        late.mode(IN_COMMUNICATION, 4_000)
        assertNull("three seconds after it began", late.overBy(60_000))
        val held = call()
        held.mode(IN_CALL, 1_000)
        held.mode(IN_COMMUNICATION, 4_001)
        assertEquals(4_001L, held.overBy(60_000))
        assertEquals("not by the careful end", MAYBE, held.now)
        held.mode(IN_CALL, 70_000)
        assertNull("the phone's own mode again: the call goes on", held.overBy(80_000))
        held.mode(IN_COMMUNICATION, 71_000)
        assertEquals("and its first seconds are long past", 71_000L, held.overBy(80_000))
    }

    /** The second sign: the call's own recording ended, and none like it began within three seconds, before or after. */
    @Test
    fun theEndOfTheCallsOwnRecordingIsASign() {
        fun a56() = call().apply {
            mode(IN_CALL, 1_000)
            mode(IN_COMMUNICATION, 2_000)
            recording("own", VOICE_COMMUNICATION, 5_000, heard = true)
        }
        val ended = a56().apply { recordingEnded("own", 60_000) }
        assertNull("not yet: the A56's mode was normal 1.66 and 1.81 s after", ended.overBy(63_000))
        assertEquals(63_000L, ended.overBy(63_001))
        val moved = a56().apply {
            recordingEnded("own", 60_000)
            recording("again", VOICE_COMMUNICATION, 62_900, heard = false)
        }
        assertNull("its route changed", moved.overBy(3_600_000))
        val before = a56().apply {
            recording("again", VOICE_COMMUNICATION, 59_900, heard = true)
            recordingEnded("own", 60_000)
        }
        assertNull("the next began before the last ended", before.overBy(3_600_000))
        val tooLate = a56().apply {
            recordingEnded("own", 60_000)
            recording("again", VOICE_COMMUNICATION, 63_500, heard = true)
        }
        assertEquals(63_000L, tooLate.overBy(70_000))
    }

    /** Which recordings are like the call's own: of its source, begun in the call, and given sound. */
    @Test
    fun anotherRecordingsEndIsNoSign() {
        val call = call()
        call.recording("before", VOICE_COMMUNICATION, 500, heard = true)
        call.mode(IN_CALL, 1_000)
        call.mode(IN_COMMUNICATION, 2_000)
        call.recording("recorder", MIC, 3_000, heard = true)
        call.recording("silenced", VOICE_COMMUNICATION, 3_000, heard = false)
        for (key in listOf("before", "recorder", "silenced")) call.recordingEnded(key, 20_000)
        assertNull(call.overBy(3_600_000))
        // An app's recording that began in the call and goes on for hours does not hide that the call's own ended.
        call.recording("app", VOICE_COMMUNICATION, 30_000, heard = true)
        call.recording("own", VOICE_COMMUNICATION, 31_000, heard = false)
        call.recording("own", VOICE_COMMUNICATION, 31_100, heard = true)
        call.recordingEnded("own", 60_000)
        assertNotNull(call.overBy(3_600_000))
    }

    /** While the mode is the phone's own, no sign is one: only the phone's call stack can have set it. */
    @Test
    fun underThePhonesModeTheCallGoesOn() {
        val call = call()
        call.mode(IN_CALL, 1_000)
        call.recording("own", VOICE_COMMUNICATION, 5_000, heard = true)
        call.recordingEnded("own", 60_000)
        assertNull(call.overBy(3_600_000))
        call.mode(NORMAL, 3_700_000)
        call.mode(IN_CALL, 3_800_000)
        assertNull("nothing of one call is left for the next", call.overBy(3_900_000))
        // One like the call's own that began in one call and ends in the next is not that next one's.
        call.mode(NORMAL, 4_000_000)
        call.mode(IN_CALL, 5_000_000)
        call.recording("runs on", VOICE_COMMUNICATION, 5_001_000, heard = true)
        call.mode(NORMAL, 5_100_000)
        call.mode(IN_CALL, 5_200_000)
        call.mode(IN_COMMUNICATION, 5_201_000)
        call.recordingEnded("runs on", 5_210_000)
        assertNull(call.overBy(5_300_000))
    }

    /** Before Android 12, with nothing told of the phone's calls, a reading of a mode not the phone's ends the call. */
    @Test
    fun beforeAndroid12AModeReadThatIsNotThePhonesEndsTheCall() {
        val call = call(toldEveryMode = false)
        fun after(mode: Int, elapsed: Long) = call.mode(mode, elapsed).let { call.now }
        assertEquals(YES, after(IN_CALL, 0))
        assertEquals(NO, after(IN_COMMUNICATION, 1_000))
        assertEquals(YES, after(IN_CALL, 2_000))
        assertEquals(NO, after(NORMAL, 3_000))
    }

    /** With the state of the phone's calls told, a call that shows another mode in its middle goes on to its end. */
    @Test
    fun beforeAndroid12TheStateOfThePhonesCallsEndsIt() {
        val call = call(toldEveryMode = false)
        fun after(mode: Int, elapsed: Long) = call.mode(mode, elapsed).let { call.now }
        fun state(any: Boolean, elapsed: Long) = call.state(any, elapsed).let { call.now }
        assertEquals("ringing begins none", NO, state(any = true, elapsed = 0))
        assertEquals(YES, after(IN_CALL, 1_000))
        assertEquals(MAYBE, after(IN_COMMUNICATION, 2_000))
        assertEquals(NO, state(any = false, elapsed = 60_000))
        assertEquals("the mode is set back a moment later", NO, after(IN_CALL, 60_100))
        assertEquals(NO, after(NORMAL, 60_300))
        assertEquals("a phone whose call Android's state does not tell of, two seconds on", YES, after(IN_CALL, 62_001))
    }

    /** Any app that manages its own calls, a normal permission, can have Android tell of a call: alone it begins none. */
    @Test
    fun theStateOfTheCallsAloneBeginsNone() {
        val call = call(toldEveryMode = false)
        call.state(any = true, elapsed = 0)
        call.mode(IN_COMMUNICATION, 100)
        assertEquals(NO, call.now)
        call.mode(NORMAL, 1_000)
        assertEquals(NO, call.now)
    }

    /** A log begun under a mode that may be a carrier's call: it may be one until the mode is normal, and counts for none. */
    @Test
    fun aLogThatBeginsUnderAnAppsModeMayBeginInACall() {
        val call = call(mode = IN_COMMUNICATION)
        assertEquals(MAYBE, call.now)
        assertNotNull("its minutes are no call's", call.overBy(0))
        call.mode(NORMAL, 1_000)
        assertEquals(NO, call.now)
        call.mode(IN_COMMUNICATION, 2_000)
        assertEquals("from then on an app's mode is an app's", NO, call.now)
        assertEquals(YES, call(mode = IN_CALL).now)
        assertEquals("ringing is no call yet", NO, call(mode = RINGTONE).now)
    }
}
