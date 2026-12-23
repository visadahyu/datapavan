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
 * start to its end, or the part of it on one side of an edge of the phone's own call. Nothing of it names an app as known.
 */
data class SensorSession(
    /** Its place in the log, from 1 since the log began or was last cleared. */
    val number: Long,
    /** The recording or the camera's use it is of, which the parts a call splits it into share; from 1 as [number] is. */
    val use: Long,
    val kind: SensorKind,
    /** A recording's audio source (`MediaRecorder.AudioSource`), as Android gives it; null for a camera. */
    val source: Int?,
    /** A recording's audio session, by which Android knows it; null for a camera. */
    val audioSession: Int?,
    /** The camera's id; null for a recording. */
    val camera: String?,
    val start: Moment,
    val startedBy: Edge,
    /** Null while it lasts. */
    val end: Moment?,
    val endedBy: Edge?,
    /**
     * Whether it ran during the phone's own call, by the call's careful end. "Now" shows its times either way; the history
     * never gets the time of one that did ([SensorUse]).
     */
    val inCall: InCall,
    /** A recording's stretches with sound and without, in order; empty for a camera. */
    val stretches: List<Stretch>,
    /** Whether stretches between the first and the last were dropped for the bound ([SensorLog.MAX_STRETCHES]). */
    val stretchesDropped: Boolean,
    val inferred: Inferred,
)

/**
 * One use of the microphone or of a camera, whole, once it is over and its apps are told: what the history may write of it
 * (ADR 0060, decision 3, amended 2026-12-22 and 2026-12-23), and nothing it may not. **Recordings of one source that follow
 * each other within [SensorLog.NEAR_CALL_MS] and may be one app's are one use,** and so are a camera's: else the pieces
 * missing among a recorder's would show when a call was. One that began before a call and ended after it has its own two
 * times, and nothing here says that a call was up: so it has no minutes, which would leave out the call's, and no silence
 * that a call may have brought. One with an edge inside a call, or within [SensorLog.NEAR_CALL_MS] of one or of the ring
 * before it, or begun within [Candidates.RECENT_MS] after one, has no time, since that edge would be the call's: only its
 * day, its candidates and its minutes, to be written with the day's record.
 */
data class SensorUse(
    val kind: SensorKind,
    val source: Int?,
    val camera: String?,
    /** With its times, of the pieces begun away from any call alone: more would tell of the call. */
    val inferred: Inferred,
    /** Whether Android gave a recording silence: with its times, away from any call alone; null for a camera. */
    val silence: Silence?,
    /** Its own two edges, or null where one is a call's: [startInCall] and [endInCall] say which. */
    val times: Times?,
    val startInCall: Boolean,
    val endInCall: Boolean,
    /** The local day it ended on (days since 1970). */
    val endDay: Long,
    /** Where it has no times, how long it ran on each local day, in order. */
    val days: List<UseDay>,
    /** Where it has no times, when it ran under the phone's own call mode, by the time since the phone started: for the day's count. */
    val inCalls: List<Span> = emptyList(),
) {
    data class Times(val start: Moment, val startedBy: Edge, val end: Moment, val endedBy: Edge)

    /** From [from] to [until], in milliseconds since the phone started. */
    data class Span(val from: Long, val until: Long)

    enum class Silence { NEVER, PARTLY, THROUGHOUT }

    /** Whether the history tells of its apps: not where all of it ran under the phone's own call mode. */
    val hasRow: Boolean get() = times != null || days.any { it.outsideMs + it.maybeMs > 0 }
}

/** How long a [SensorUse] ran on one local day (days since 1970). */
data class UseDay(
    val day: Long,
    /** Outside the phone's own call. */
    val outsideMs: Long = 0,
    /** Where it "may have been during a call" ([InCall.MAYBE]). */
    val maybeMs: Long = 0,
    /** Of those two, how long Android gave it silence. */
    val silencedMs: Long = 0,
)

/**
 * The microphone's and the cameras' use while the screen was off, for the summary's line (ADR 0060, decision 3): from
 * the screen's last going off to its coming on, [until] null while it is off. Each length is the time at least one
 * recording, or one camera, was in use, two at once counted once; a call's minutes are apart until its early end
 * ([PhoneCall]).
 */
data class ScreenOffUse(
    val from: Long,
    val until: Long? = null,
    /** With no call of the phone's own up. */
    val microphoneMs: Long = 0,
    val cameraMs: Long = 0,
    /** During the phone's own call. */
    val callMicrophoneMs: Long = 0,
    val callCameraMs: Long = 0,
    /**
     * With recordings that Android gave silence only, in a call or not: in none of the minutes above, since nothing was
     * heard (amended 2026-12-22).
     */
    val silencedMs: Long = 0,
    /** The recordings, silenced ones too, and cameras in use in it with no call up, each once: the opt-in notice's count. */
    val events: Int = 0,
)

/**
 * The sessions under the phone's own call mode on one local day (days since 1970), for the screens, in memory alone: how many
 * recordings and cameras ran, and how long. A session that runs over midnight counts on both days, each with its own minutes.
 * The history's count is another ([SensorHistory]): it leaves out the uses that have their times there.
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
    val seesMicrophone: Boolean = true,
    val seesCameras: Boolean = true,
    /**
     * Whether the phone has another profile of this user's, as a work profile: its apps' recordings are in the list, and
     * its apps never among the candidates, since usage events are of this user alone.
     */
    val otherProfiles: Boolean = false,
)
