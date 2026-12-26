package org.visadahyu.datapavan.network.sensorspike

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorUse
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.CallDay
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.InCall
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.Recorded
import org.visadahyu.datapavan.network.sensors.ScreenOffLine
import org.visadahyu.datapavan.network.sensors.ScreenOffUse
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorLog
import org.visadahyu.datapavan.network.sensors.SensorSession
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.sensors.SeenBeside
import org.visadahyu.datapavan.network.sensors.SeenUse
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
        val used = SeenUse(
            7, SensorKind.MICROPHONE, 7, null, SeenUse.Side(1_000, 1, Edge.SENSOR, interactive = false, locked = true), null, running = false, pieces = 2,
            SeenUse.During.PARTLY, SensorUse.Silence.PARTLY, 3_000, recording.inferred,
            Recorded(Recorded.Answer.SEVERAL, listOf("com.example.other", "org.visadahyu.lab.sensorfixture")),
        )
        val log = SensorSnapshot(
            9_000, 400, 8_600, SensorSnapshot.InUse.NO, SensorSnapshot.InUse.YES, listOf(used), listOf(SeenBeside(SensorKind.CAMERA, Inferred(Basis.NO_ACCESS))),
            mapOf(SensorKind.CAMERA to 5), ScreenOffUse(500, null, 1, 3, 4, 5, 2, 6), CallDay(20_000, 1, 2, 3, 4), true, false,
            line = ScreenOffLine(8_000, 485, 480, 5, 60), events = 3, seen = 1,
        )
        assertEquals(
            listOf(
                "sensor-session n=3 kind=mic key=17 source=VOICE_COMMUNICATION start=1000 end=5000 silenced=1000:false|2000:true " +
                    "screen_start=off lock_start=locked mode_start=IN_CALL screen_end=on lock_end=unlocked mode_end=NORMAL " +
                    "during_call=true in_call=MAYBE use=2 started_by=SENSOR ended_by=CALL said=ONE_OF_THESE more=0 " +
                    "candidates=org.visadahyu.lab.sensorfixture/fgs-typed+in-use/granted/1;other/keyboard/denied/6",
                "sensor-session n=4 kind=camera key=0 start=1000 end=open screen_start=off lock_start=locked mode_start=IN_CALL " +
                    "during_call=false in_call=NO use=2 started_by=SENSOR ended_by=- said=NO_USAGE_ACCESS more=0 candidates=-",
                "sensor-totals dropped=2 sees_microphone=true sees_cameras=false",
                "sensor-off from=500 until=- microphone_ms=1 silenced_ms=2 camera_ms=3 call_microphone_ms=4 call_camera_ms=5 events=6",
                "sensor-calls day=20000 recordings=1 microphone_ms=2 cameras=3 camera_ms=4",
                "sensor-outside minutes=485 microphone=480 camera=5 silent=60 events=3 seen=1",
                "sensor-now taken=9000 since=400 held_ms=8600 microphone=NO cameras=YES dropped=5",
                "sensor-use n=7 kind=mic sensor=VOICE_COMMUNICATION start=1000 started_by=SENSOR screen_start=off lock_start=locked end=- " +
                    "running=false pieces=2 during=PARTLY silence=PARTLY silenced_ms=3000 " +
                    "recorded=SEVERAL record_apps=other;org.visadahyu.lab.sensorfixture record_waits=false said=ONE_OF_THESE more=0 " +
                    "candidates=org.visadahyu.lab.sensorfixture/fgs-typed+in-use/granted/1;other/keyboard/denied/6",
                "sensor-beside kind=camera recorded=false candidates=-",
            ),
            ProductDump.lines(listOf(recording, camera), 2, log, SensorFormat::redacted),
        )
    }

    /** The history's rows, each kind in its words, its apps as a session's (check.py, criterion 6). */
    @Test
    fun theHistorysRowsInTheChecksWords() {
        val apps = Inferred(Basis.EVENTS, listOf(Candidate("a.b", setOf(Reason.SERVICE, Reason.JUST_LEFT), granted = true)))
        fun lines(record: SensorRecord) = ProductDump.row(20_000, record) { it }
        assertEquals(
            listOf(
                "sensor-row what=session day=20000 kind=mic sensor=MIC start=5 end=9 started_by=SENSOR screen_start=on lock_start=unlocked " +
                    "ended_by=- screen_end=- lock_end=- silence=PARTLY recorded=c.d candidates=a.b/fgs+recently-used/granted/3",
            ),
            lines(
                SensorRecord.Session(
                    SensorKind.MICROPHONE, 1, null, SensorRecord.Side(5, Edge.SENSOR, interactive = true, locked = false), SensorRecord.Side(9, null), SensorUse.Silence.PARTLY, apps, "c.d",
                ),
            ),
        )
        assertEquals(
            listOf(
                "sensor-row what=session day=20000 kind=camera sensor=0 start=5 end=9 started_by=- screen_start=- lock_start=- " +
                    "ended_by=LOG screen_end=off lock_end=locked silence=- recorded=- candidates=-",
            ),
            lines(
                SensorRecord.Session(
                    SensorKind.CAMERA, null, "0", SensorRecord.Side(5, null), SensorRecord.Side(9, Edge.LOG, interactive = false, locked = true), null, Inferred(Basis.NO_ACCESS),
                ),
            ),
        )
        assertEquals(
            listOf(
                "sensor-row what=day day=20000 recordings=1 microphone_min=2 cameras=3 camera_min=4 left_out=5 bytes=2048",
                "sensor-row what=touched day=20000 kind=mic outside_min=1 maybe_min=5 silenced_min=15 recorded=false candidates=-",
                "sensor-row what=running day=20000 kind=camera recorded=false candidates=-",
            ),
            lines(
                SensorRecord.Day(
                    1, 2, 3, 4, 5, listOf(SensorRecord.Touched(SensorKind.MICROPHONE, 1, 5, 15, Inferred(Basis.EVENTS))),
                    listOf(SensorRecord.Running(SensorKind.CAMERA, Inferred(Basis.NO_ACCESS))),
                ),
            ),
        )
    }

    /** Each piece as Android told of it, to its bound: the shortest goes first, never the latest, nor one that runs. */
    @Test
    fun thePiecesKeepTheirBound() {
        fun piece(n: Int, ms: Long?) = SensorSession(
            n.toLong(), n.toLong(), SensorKind.CAMERA, null, null, "0", Moment(n * 1_000L, n * 1_000L, true, false, 0), Edge.SENSOR,
            ms?.let { Moment(n * 1_000L + it, n * 1_000L + it, true, false, 0) }, ms?.let { Edge.SENSOR }, InCall.NO, emptyList(), false, Inferred(Basis.NOT_YET),
        )
        val kept = KeptPieces()
        kept.began { piece(0, null) }
        for (n in 1..SensorLog.MAX_SESSIONS + 9) kept.began { piece(n, if (n == 1) 900 else 100) }
        assertEquals(SensorLog.MAX_SESSIONS to 10, kept.shown().size to kept.dropped)
        assertEquals("the one that runs, the longest, and the oldest of the rest went", listOf(0L, 1L, 12L), kept.shown().take(3).map { it.number })
        kept.cleared()
        assertEquals(0 to 0, kept.shown().size to kept.dropped)
    }
}
