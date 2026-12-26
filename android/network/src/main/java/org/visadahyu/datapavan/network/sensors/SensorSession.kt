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
 * One piece of a use, as Android told of it: a recording, or a camera in use, from its start to its end, or the part of it on
 * one side of an edge of the phone's own call. The log holds none that is over: who hears them ([Pieces]) is the lab's check, in
 * debug builds alone. Nothing of it names an app as known.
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
    /** Whether it ran during the phone's own call, by the call's careful end. */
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
    /**
     * The one app that Android's own record had for all of it, with the optional mode on, as if no call had been; null where it did not settle it to one.
     * Of a use without times it is told alone, in place of every app that was active then (the maintainer, 2026-12-26).
     */
    val recorded: String? = null,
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
 * The microphone's and the cameras' use while the screen was off to the minute, for "Now" within the last fifty minutes (ADR 0060, decision 3): from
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
    /** The recordings, silenced ones too, and cameras in use in it with no call up, each once: the lab's to check, and shown nowhere. */
    val events: Int = 0,
)

/**
 * What shows outside the app of the microphone's and the cameras' use while the screen was off, since the phone was unlocked before
 * (ADR 0060, decision 3, amended 2026-12-25): in minutes, by steps, rounded up, and never above [minutes]. Worked out once, at the unlock.
 * **It is of the uses alone that no phone call began or cut,** each with its whole time, a call's within it too ([SensorLog.unlocked]).
 */
data class ScreenOffLine(
    /** When the phone was unlocked, by the time since the phone started. */
    val at: Long,
    /** How long the screen was off. */
    val minutes: Int,
    /** With sound, by one recording or several at once; and by the cameras. */
    val microphone: Int = 0,
    val camera: Int = 0,
    /** With recordings that Android gave silence only: in "Now" alone. */
    val silent: Int = 0,
) {
    /** Whether there is anything to say outside the app. */
    val tells: Boolean get() = microphone > 0 || camera > 0

    companion object {
        fun of(at: Long, offMs: Long, microphoneMs: Long, cameraMs: Long, silentMs: Long): ScreenOffLine {
            // As the sentence of the traffic beside it counts them: whole ones, and of less than one, one.
            val minutes = (offMs / 60_000).toInt().coerceAtLeast(1)
            fun step(ms: Long) = minOf(SensorHistory.coarse(ms), minutes)
            return ScreenOffLine(at, minutes, step(microphoneMs), step(cameraMs), step(silentMs))
        }
    }
}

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

/**
 * One use of the microphone or of a camera, as "Now" may show it (ADR 0060, decision 3): the pieces that follow each other at once
 * as one, as in the history. Nothing of it names an app as known, and nothing puts what an app sent beside it (ADR 0061, 3a).
 */
data class SeenUse(
    /**
     * By this the screen knows a use again, and which began since: its place by its beginning, from 1 since the log began or was last
     * cleared; below nought, and no place, once its beginning is not told.
     */
    val number: Long,
    val kind: SensorKind,
    /** A recording's audio source (`MediaRecorder.AudioSource`), as Android gives it; null for a camera. */
    val source: Int?,
    /** The camera's id; null for a recording. */
    val camera: String?,
    /** Null once it is not told, being a phone call's: an hour after that. */
    val start: Side?,
    /** Null while the use goes on ([running]), and once it is not told. */
    val end: Side?,
    val running: Boolean,
    /** How many recordings it is made of, or times the camera was in use; null for several where an edge is not told, since their number would tell its length. */
    val pieces: Int?,
    val during: During,
    /** Whether Android gave the recording silence; null for a camera. */
    val silence: SensorUse.Silence?,
    /** For how long; once a call it ran in is an hour past, away from that alone. Null for a camera, and where an edge is not told. */
    val silencedMs: Long?,
    val inferred: Inferred,
    /**
     * With the optional mode on, whose Android's own record says that it was, as far as it settles it; null where that was not read. [inferred] is the
     * log's own list, made without it. And whether the record may yet name the app, the use going on or being just over.
     */
    val recorded: Recorded? = null,
    val recordWaits: Boolean = false,
) {
    /** One edge: when, by the wall clock as it is set now and by the time since the phone started; why there; the screen and the lock then. */
    data class Side(val wall: Long, val elapsed: Long, val by: Edge, val interactive: Boolean, val locked: Boolean)

    /** Whether the phone's own call was up while it ran, for an hour after the call; then [NO], as the history has it. */
    enum class During {
        NO,

        /** In a part of it, or in all of it under a mode of the phone's and then one that any app can set. */
        PARTLY,
        THROUGHOUT,

        /** Under a mode any app can set, after the phone's own ([InCall.MAYBE]). */
        MAYBE,
    }

    val lengthMs: Long? get() = if (start != null && end != null) end.elapsed - start.elapsed else null
}

/**
 * Uses with no time, since a phone call touched both their edges, told together by their most likely app, as the day's record of the
 * history has them: how many they were is not told, and of none of the apps that it was active then.
 */
data class SeenBeside(
    val kind: SensorKind,
    val inferred: Inferred,
    /** Whether its one app is by Android's own record, for each of these uses. */
    val recorded: Boolean = false,
)

/** The sensor log at one moment, for the screens: a copy that no later event changes. */
data class SensorSnapshot(
    /** When it was taken, in milliseconds since 1970 (UTC). */
    val taken: Long,
    /** Since when it holds what it saw: the log's beginning, or its last clear; by the wall clock as it is set now. */
    val since: Long,
    /** How long that is ago. */
    val heldMs: Long,
    /** Whether a recording runs now, and whether Android gives one of them sound; whether a camera is in use. */
    val microphone: InUse,
    val cameras: InUse,
    /** The uses held, those that run among them, in the order they began; one with no beginning stands by its end. */
    val uses: List<SeenUse>,
    /** Those of them with no time, which stand in none of [uses]. */
    val beside: List<SeenBeside>,
    /** How many the bound dropped of each kind in the last day ([SensorLog.MAX_SESSIONS]); none has no entry. */
    val dropped: Map<SensorKind, Int>,
    /** The last time the screen was off, or is; null before the first, after a clear, always under the profile, and once a call that touched it is an hour past. */
    val screenOff: ScreenOffUse?,
    /** Today's uses during the phone's own calls; null under the profile, which keeps no day's count. */
    val calls: CallDay?,
    /** Whether Android told the log of recordings, and of cameras: false is "not seen", never "not used". */
    val seesMicrophone: Boolean = true,
    val seesCameras: Boolean = true,
    /** The kinds of which a use whose end is not told may have gone before its day was over ([HeldUse.goes]). */
    val went: Set<SensorKind> = emptySet(),
    /** How many times a call's hour, or that of what is told to the minute, ended before it was taken: once there are more, it holds what is to be told no more ([SensorWatch.forgotten]). */
    val forgotten: Int = 0,
    /** What was told of the time with the screen off at the last unlock; and whether [screenOff] is that time and may be told to the minute, in its place. */
    val line: ScreenOffLine? = null,
    val exact: Boolean = false,
    /** The uses counted for the notice since the log began or was cleared, and how many of them "Now" had shown before. */
    val events: Int = 0,
    val seen: Int = 0,
) {
    enum class InUse { NO, SILENCED, YES }

    /** Whether a call could lie anywhere in six hours or more of it: only then is a word said of one that is an hour past. */
    val wide: Boolean get() = heldMs >= HeldUse.WIDE_MS

    /** Whether every use of [kind] in the time it holds would show in it: else that there is none does not say that none was seen. */
    fun showsAll(kind: SensorKind): Boolean = wide && kind !in went
}
