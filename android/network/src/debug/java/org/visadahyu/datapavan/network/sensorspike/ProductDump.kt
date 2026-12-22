package org.visadahyu.datapavan.network.sensorspike

import org.visadahyu.datapavan.network.sensors.InCall
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSession
import org.visadahyu.datapavan.network.sensors.SensorSnapshot

/**
 * Debug builds only: the product's sensor log ([org.visadahyu.datapavan.network.sensors.SensorLog]) in the words of the
 * spike's dump ([SensorFormat]), so that lab/sensor-log/check.py holds what the product logged to the same criteria. A
 * session says itself whether it ran during the phone's own call (`during_call`), since the product splits it there.
 */
object ProductDump {
    fun lines(log: SensorSnapshot, name: (String) -> String): List<String> = log.sessions.map { session(it, name) } + listOf(
        "sensor-totals dropped=${log.dropped} sees_microphone=${log.seesMicrophone} sees_cameras=${log.seesCameras} other_profiles=${log.otherProfiles}",
        log.screenOff.let {
            "sensor-off from=${it?.from ?: "-"} until=${it?.until ?: "-"} microphone_ms=${it?.microphoneMs ?: 0} " +
                "silenced_ms=${it?.silencedMs ?: 0} camera_ms=${it?.cameraMs ?: 0} call_microphone_ms=${it?.callMicrophoneMs ?: 0} " +
                "call_camera_ms=${it?.callCameraMs ?: 0} events=${it?.events ?: 0}"
        },
        log.calls.let {
            "sensor-calls day=${it?.day ?: "-"} recordings=${it?.recordings ?: 0} microphone_ms=${it?.microphoneMs ?: 0} " +
                "cameras=${it?.cameras ?: 0} camera_ms=${it?.cameraMs ?: 0}"
        },
    )

    private fun session(s: SensorSession, name: (String) -> String) = buildString {
        val recording = s.kind == SensorKind.MICROPHONE
        append("sensor-session n=${s.number} kind=${if (recording) "mic" else "camera"} key=${s.audioSession ?: s.camera}")
        if (recording) append(" source=${SensorFormat.source(s.source)}")
        append(" start=${s.start.wall} end=${s.end?.wall ?: "open"}")
        if (recording) append(" silenced=" + s.stretches.joinToString("|") { "${it.from}:${it.silenced}" })
        append(moment("start", s.start))
        s.end?.let { append(moment("end", it)) }
        append(" during_call=${s.inCall != InCall.NO} in_call=${s.inCall.name} use=${s.use} started_by=${s.startedBy.name} ended_by=${s.endedBy?.name ?: "-"}")
        append(" said=${s.inferred.said.name} more=${s.inferred.more}")
        append(" candidates=" + s.inferred.candidates.joinToString(";") { c ->
            "${name(c.app)}/${c.reasons.sorted().joinToString("+", transform = ::word)}/${if (c.granted) "granted" else "denied"}/${c.tier}"
        }.ifEmpty { "-" })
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
