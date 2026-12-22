package org.visadahyu.datapavan.network.sensors

/** What a session of the sensor log uses: the microphone, by a recording, or a camera. */
enum class SensorKind { MICROPHONE, CAMERA }

/**
 * What held at one moment of the sensor log (ADR 0060, decision 1), read once at Android's word of a change: the wall
 * clock, the time since the phone started, by which lengths are counted, the screen, the lock, and the audio mode as the
 * mode itself (`AudioManager.getMode`), never only as "a call".
 */
data class Moment(
    /** Milliseconds since 1970 (UTC). */
    val wall: Long,
    /** `SystemClock.elapsedRealtime`: it goes on while the phone sleeps, and no one can set it. */
    val elapsed: Long,
    val interactive: Boolean,
    val locked: Boolean,
    val mode: Int,
)

/** Why a session starts or ends where it does. */
enum class Edge {
    /** The recording or the camera itself. */
    SENSOR,

    /** The log: it was in use already when the log began or was cleared. */
    LOG,

    /** The phone's own call began or ended there, which splits a session (ADR 0060, decision 1). */
    CALL,
}

/**
 * A stretch of a recording over which Android gave its app sound, or silence ([silenced]), by the wall clock; [until] is
 * null while it lasts. BH3 names an app from Android's own record by these: from Android 12 that record holds a
 * recording only while it has sound (docs/spikes/2026-12-bh3-ops-record.md, "The rule").
 */
data class Stretch(val from: Long, val until: Long?, val silenced: Boolean)

/**
 * One session of the sensor log, as "Now" may show it (ADR 0060, decision 3): a recording, or a camera in use, from its
 * start to its end, or the part of it within the phone's own call, or outside it. Nothing of it names an app as known.
 */
data class SensorSession(
    /** Its place in the log, from 1 since the log began or was last cleared. */
    val number: Long,
    val kind: SensorKind,
    /** A recording's audio source (`MediaRecorder.AudioSource`), as Android gives it; null for a camera. */
    val source: Int?,
    /** A recording's audio session, which the parts a call splits one into share; null for a camera. */
    val audioSession: Int?,
    /** The camera's id; null for a recording. */
    val camera: String?,
    val start: Moment,
    val startedBy: Edge,
    /** Null while it lasts. */
    val end: Moment?,
    val endedBy: Edge?,
    /**
     * Whether it ran during the phone's own call. Such a session is for "Now" alone: the history has only the day's
     * count and minutes of them ([CallDay]), never a time or a candidate.
     */
    val duringCall: Boolean,
    /** A recording's stretches with sound and without, in order; empty for a camera. */
    val stretches: List<Stretch>,
    /** Whether stretches between the first and the last were dropped for the bound ([SensorLog.MAX_STRETCHES]). */
    val stretchesDropped: Boolean,
    val inferred: Inferred,
)

/**
 * The microphone's and the cameras' use while the screen was off, for the summary's line (ADR 0060, decision 3): from
 * the screen's last going off to its coming on, [until] null while it is off. Each length is the time at least one
 * recording, or one camera, was in use, two at once counted once.
 */
data class ScreenOffUse(
    val from: Long,
    val until: Long? = null,
    /** With no call of the phone's own up, a recording Android gave sound. */
    val microphoneMs: Long = 0,
    /** With no call up, recordings that Android gave silence only: apart, so that the line can say either. */
    val silencedMs: Long = 0,
    val cameraMs: Long = 0,
    /** During the phone's own call, whether Android gave sound or silence, as it gives every other app's recording then. */
    val callMicrophoneMs: Long = 0,
    val callCameraMs: Long = 0,
    /** The recordings and cameras in use in it with no call up, each once: the opt-in notice's count. */
    val events: Int = 0,
)

/**
 * The sessions during the phone's own calls on one local day (days since 1970): how many recordings and cameras ran, and
 * how long, with no time and no candidate, so that the history never becomes a record of the user's calls (ADR 0060,
 * decision 3). A session that runs over midnight counts on both days, each with its own minutes.
 */
data class CallDay(
    val day: Long,
    val recordings: Int = 0,
    val microphoneMs: Long = 0,
    val cameras: Int = 0,
    val cameraMs: Long = 0,
)

/** The sensor log at one moment, for the screens: a copy that no later event changes. */
data class SensorSnapshot(
    /** When it was taken, in milliseconds since 1970 (UTC). */
    val taken: Long,
    /** The sessions held, the oldest first. */
    val sessions: List<SensorSession>,
    /** How many earlier ones the bound dropped ([SensorLog.MAX_SESSIONS]) since the log began or was last cleared. */
    val dropped: Int,
    /** The last time the screen was off, or is; null before the first, after a clear, and always under the profile. */
    val screenOff: ScreenOffUse?,
    /** Today's sessions during the phone's own calls; null under the profile, which keeps no day's count. */
    val calls: CallDay?,
    /** Whether Android told the log of recordings, and of cameras: false is "not seen", never "not used". */
    val seesMicrophone: Boolean,
    val seesCameras: Boolean,
)
