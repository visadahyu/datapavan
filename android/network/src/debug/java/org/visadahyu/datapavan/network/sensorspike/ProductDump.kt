package org.visadahyu.datapavan.network.sensorspike

import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.InCall
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSession
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.sensors.SeenUse

/**
 * Debug builds only: the product's sensor log ([org.visadahyu.datapavan.network.sensors.SensorLog]) in the words of the
 * spike's dump ([SensorFormat]), so that lab/sensor-log/check.py holds what the product logged to the same criteria. A
 * session says itself whether it ran during the phone's own call (`during_call`), since the product tells its pieces so
 * ([KeptPieces]); and what "Now" holds of them, joined and with what a call took from it, stands in lines of its own
 * (`sensor-use`, `sensor-beside`), for criterion 7, which holds the pages to them.
 */
internal object ProductDump {
    /** [pieces] as the log told of them, of which [dropped] were let go; and [log], as the screens get it. */
    fun lines(pieces: List<SensorSession>, dropped: Int, log: SensorSnapshot, name: (String) -> String): List<String> = pieces.map { session(it, name) } + listOf(
        "sensor-totals dropped=$dropped sees_microphone=${log.seesMicrophone} sees_cameras=${log.seesCameras}",
        log.screenOff.let {
            "sensor-off from=${it?.from ?: "-"} until=${it?.until ?: "-"} microphone_ms=${it?.microphoneMs ?: 0} " +
                "silenced_ms=${it?.silencedMs ?: 0} camera_ms=${it?.cameraMs ?: 0} call_microphone_ms=${it?.callMicrophoneMs ?: 0} " +
                "call_camera_ms=${it?.callCameraMs ?: 0} events=${it?.events ?: 0}"
        },
        log.calls.let {
            "sensor-calls day=${it?.day ?: "-"} recordings=${it?.recordings ?: 0} microphone_ms=${it?.microphoneMs ?: 0} " +
                "cameras=${it?.cameras ?: 0} camera_ms=${it?.cameraMs ?: 0}"
        },
        // What it says outside the app since the last unlock (criterion 7's stage `outside`), for a reader of a run that failed.
        log.line.let { "sensor-outside minutes=${it?.minutes ?: "-"} microphone=${it?.microphone ?: 0} camera=${it?.camera ?: 0} silent=${it?.silent ?: 0} events=${log.events} seen=${log.seen}" },
        "sensor-now taken=${log.taken} since=${log.since} held_ms=${log.heldMs} microphone=${log.microphone} cameras=${log.cameras} dropped=${log.dropped.values.sum()}",
    ) + log.uses.map { use(it, name) } + log.beside.map { "sensor-beside kind=${kind(it.kind)} recorded=${it.recorded} candidates=${candidates(it.inferred, name)}" }

    private fun use(use: SeenUse, name: (String) -> String): String {
        fun side(which: String, side: SeenUse.Side?) = " $which=${side?.wall ?: "-"}" +
            (side?.let { " ${which}ed_by=${it.by.name} screen_$which=${if (it.interactive) "on" else "off"} lock_$which=${if (it.locked) "locked" else "unlocked"}" } ?: "")
        return "sensor-use n=${use.number} kind=${kind(use.kind)} sensor=${use.camera ?: SensorFormat.source(use.source)}${side("start", use.start)}${side("end", use.end)} " +
            "running=${use.running} pieces=${use.pieces ?: "-"} during=${use.during.name} silence=${use.silence?.name ?: "-"} silenced_ms=${use.silencedMs ?: "-"} " +
            "recorded=${use.recorded?.answer?.name ?: "-"} record_apps=${use.recorded?.apps?.joinToString(";", transform = name)?.ifEmpty { null } ?: "-"} record_waits=${use.recordWaits} " +
            "said=${use.inferred.said.name} more=${use.inferred.more} candidates=${candidates(use.inferred, name)}"
    }

    /** A row of the sealed history of [day] (days since 1970), as it is read back, its apps as in a session's line; a day's record in several. */
    internal fun row(day: Long, record: SensorRecord, name: (String) -> String): List<String> = when (record) {
        is SensorRecord.Session -> listOf(
            "what=session day=$day kind=${kind(record.kind)} sensor=${record.camera ?: SensorFormat.source(record.source)} " +
                "start=${record.start.wall} end=${record.end.wall}${side("start", record.start)}${side("end", record.end)} " +
                "silence=${record.silence?.name ?: "-"} recorded=${record.recorded?.let(name) ?: "-"} candidates=${candidates(record.inferred, name)}",
        )
        is SensorRecord.Day -> listOf(
            "what=day day=$day recordings=${record.recordings} microphone_min=${record.microphoneMinutes} " +
                "cameras=${record.cameras} camera_min=${record.cameraMinutes} left_out=${record.leftOut} bytes=${record.bytes().size}",
        ) + record.touched.map {
            "what=touched day=$day kind=${kind(it.kind)} outside_min=${it.outsideMinutes} maybe_min=${it.maybeMinutes} " +
                "silenced_min=${it.silencedMinutes} recorded=${it.recorded} candidates=${candidates(it.inferred, name)}"
        } + record.running.map { "what=running day=$day kind=${kind(it.kind)} recorded=${it.recorded} candidates=${candidates(it.inferred, name)}" }
    }.map { "sensor-row $it" }

    private fun side(which: String, side: SensorRecord.Side): String {
        fun word(yes: Boolean?, one: String, other: String) = if (yes == null) "-" else if (yes) one else other
        return " ${which}ed_by=${side.by?.name ?: "-"} screen_$which=${word(side.interactive, "on", "off")} lock_$which=${word(side.locked, "locked", "unlocked")}"
    }

    private fun kind(kind: SensorKind) = if (kind == SensorKind.MICROPHONE) "mic" else "camera"

    private fun candidates(inferred: Inferred, name: (String) -> String) = inferred.candidates.joinToString(";") { c ->
        "${name(c.app)}/${c.reasons.sorted().joinToString("+", transform = ::word)}/${if (c.granted) "granted" else "denied"}/${c.tier}"
    }.ifEmpty { "-" }

    private fun session(s: SensorSession, name: (String) -> String) = buildString {
        val recording = s.kind == SensorKind.MICROPHONE
        append("sensor-session n=${s.number} kind=${kind(s.kind)} key=${s.audioSession ?: s.camera}")
        if (recording) append(" source=${SensorFormat.source(s.source)}")
        append(" start=${s.start.wall} end=${s.end?.wall ?: "open"}")
        if (recording) append(" silenced=" + s.stretches.joinToString("|") { "${it.from}:${it.silenced}" })
        append(moment("start", s.start))
        s.end?.let { append(moment("end", it)) }
        append(" during_call=${s.inCall != InCall.NO} in_call=${s.inCall.name} use=${s.use} started_by=${s.startedBy.name} ended_by=${s.endedBy?.name ?: "-"}")
        append(" said=${s.inferred.said.name} more=${s.inferred.more}")
        append(" candidates=" + candidates(s.inferred, name))
    }

    private fun moment(which: String, at: Moment) =
        " screen_$which=${if (at.interactive) "on" else "off"} lock_$which=${if (at.locked) "locked" else "unlocked"} mode_$which=${SensorFormat.mode(at.mode)}"

    private fun word(reason: Reason) = when (reason) {
        Reason.SERVICE_OF_SENSOR -> "fgs-typed"
        Reason.IN_USE -> "in-use"
        Reason.SERVICE -> "fgs"
        Reason.JUST_LEFT -> "recently-used"
        Reason.ACCESSIBILITY -> "accessibility"
        Reason.ASSISTANT -> "assistant"
        Reason.KEYBOARD -> "keyboard"
    }
}
