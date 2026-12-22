package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.CALL_SCREENING
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE

/** What counts as a call: the phone's own (ADR 0060, decision 1, amended 2026-12-21). */
class PhoneCallTest {
    /** Android 12 and later, along the modes Android tells: whether a call is up after each. */
    private fun told(vararg modes: Int): List<Boolean> = PhoneCall(toldEveryMode = true).let { call -> modes.map { call.mode(it, 0) } }

    /** The Galaxy A56's carrier calls (Android 17): `IN_CALL` for a second, then an app's mode to the end. */
    @Test
    fun aCarriersCallLastsFromItsModeToTheNextNormal() {
        assertEquals(listOf(false, true, true, true, false), told(RINGTONE, IN_CALL, IN_COMMUNICATION, RINGTONE, NORMAL))
        assertEquals(listOf(true, false, false), told(CALL_SCREENING, NORMAL, IN_COMMUNICATION))
        assertEquals("a redirect is the phone's too (API 33)", listOf(true, false), told(5, NORMAL))
    }

    /**
     * A messenger's call, and a recorder that claims one: the communication mode is any app's to set, so it begins no call;
     * nor does its redirect (6) or Android 17's assistant conversation (7), which are not the phone's call modes.
     */
    @Test
    fun anAppsOwnModeIsNoCall() {
        assertEquals(listOf(false, false, false, false, false), told(IN_COMMUNICATION, 6, 7, RINGTONE, NORMAL))
    }

    /** Before Android 12, with nothing told of the phone's calls, a reading of a mode not the phone's ends the call. */
    @Test
    fun beforeAndroid12AModeReadThatIsNotThePhonesEndsTheCall() {
        val call = PhoneCall(toldEveryMode = false)
        assertTrue(call.mode(IN_CALL, 0))
        assertFalse(call.mode(IN_COMMUNICATION, 1_000))
        assertTrue(call.mode(IN_CALL, 2_000))
        assertFalse(call.mode(NORMAL, 3_000))
    }

    /** With the state of the phone's calls told, a call that shows another mode in its middle goes on to its end. */
    @Test
    fun beforeAndroid12TheStateOfThePhonesCallsEndsIt() {
        val call = PhoneCall(toldEveryMode = false)
        assertFalse("ringing begins none", call.state(any = true, elapsed = 0))
        assertTrue(call.mode(IN_CALL, 1_000))
        assertTrue(call.mode(IN_COMMUNICATION, 2_000))
        assertFalse(call.state(any = false, elapsed = 60_000))
        assertFalse("the mode is set back a moment later", call.mode(IN_CALL, 60_100))
        assertFalse(call.mode(NORMAL, 60_300))
        assertTrue("a phone whose call Android's state does not tell of", call.mode(IN_CALL, 60_000 + PhoneCall.MODE_LAG_MS + 1))
    }

    /** Any app that manages its own calls, a normal permission, can have Android tell of a call: alone it begins none. */
    @Test
    fun theStateOfTheCallsAloneBeginsNone() {
        val call = PhoneCall(toldEveryMode = false)
        assertFalse(call.state(any = true, elapsed = 0))
        assertFalse(call.mode(IN_COMMUNICATION, 100))
        assertFalse(call.mode(NORMAL, 1_000))
        assertFalse(call.up)
    }
}
