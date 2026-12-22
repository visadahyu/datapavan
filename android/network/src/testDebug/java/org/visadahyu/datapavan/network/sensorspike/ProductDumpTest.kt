package org.visadahyu.datapavan.network.sensorspike

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.CallDay
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.InCall
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.ScreenOffUse
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSession
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.sensors.Stretch

/** The product's log in the words lab/sensor-log/check.py reads (debug builds only): what its self-test reads is this. */
class ProductDumpTest {
    @Test
    fun theProductsSessionsInTheChecksWords() {
        val recording = SensorSession(
            number = 3, use = 2, kind = SensorKind.MICROPHONE, source = 7, audioSession = 17, camera = null,
            start = Moment(1_000, 1, interactive = false, locked = true, mode = 2), startedBy = Edge.SENSOR,
            end = Moment(5_000, 2, interactive = true, locked = false, mode = 0), endedBy = Edge.CALL, inCall = InCall.MAYBE,
            stretches = listOf(Stretch(1_000, 2_000, silenced = false), Stretch(2_000, 5_000, silenced = true)), stretchesDropped = false,
            inferred = Inferred(
                Basis.EVENTS,
                listOf(
                    Candidate("org.visadahyu.lab.sensorfixture", setOf(Reason.IN_USE, Reason.SERVICE_OF_SENSOR), true),
                    Candidate("com.example.keyboard", setOf(Reason.KEYBOARD), false),
                ),
            ),
        )
        val camera = recording.copy(
            number = 4, kind = SensorKind.CAMERA, source = null, audioSession = null, camera = "0", end = null, endedBy = null,
            inCall = InCall.NO, stretches = emptyList(), inferred = Inferred(Basis.NO_ACCESS),
        )
        val log = SensorSnapshot(9_000, listOf(recording, camera), 2, ScreenOffUse(500, null, 1, 3, 4, 5, 2, 6), CallDay(20_000, 1, 2, 3, 4), true, false)
        assertEquals(
            listOf(
                "sensor-session n=3 kind=mic key=17 source=VOICE_COMMUNICATION start=1000 end=5000 silenced=1000:false|2000:true " +
                    "screen_start=off lock_start=locked mode_start=IN_CALL screen_end=on lock_end=unlocked mode_end=NORMAL " +
                    "during_call=true in_call=MAYBE use=2 started_by=SENSOR ended_by=CALL said=ONE_OF_THESE more=0 " +
                    "candidates=org.visadahyu.lab.sensorfixture/fgs-typed+in-use/granted/1;other/keyboard/denied/6",
                "sensor-session n=4 kind=camera key=0 start=1000 end=open screen_start=off lock_start=locked mode_start=IN_CALL " +
                    "during_call=false in_call=NO use=2 started_by=SENSOR ended_by=- said=NO_USAGE_ACCESS more=0 candidates=-",
                "sensor-totals dropped=2 sees_microphone=true sees_cameras=false other_profiles=false",
                "sensor-off from=500 until=- microphone_ms=1 silenced_ms=2 camera_ms=3 call_microphone_ms=4 call_camera_ms=5 events=6",
                "sensor-calls day=20000 recordings=1 microphone_ms=2 cameras=3 camera_ms=4",
            ),
            ProductDump.lines(log, SensorFormat::redacted),
        )
    }
}
