package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import org.visadahyu.datapavan.network.log.LogClock

/**
 * The sensor log (ADR 0060, decisions 1, 3 and 5; DESIGN §13.3, BH2): each recording and each camera in use while the
 * tunnel runs, in the network process's memory alone, as a function of what Android told, so that the JVM tests drive it
 * with the spike's scripted sessions. [SensorWatch] feeds it on the phone and guards it with a lock.
 *
 * - **A recording** is one client of Android's list of recordings, from the list's first holding it to its leaving, with
 *   each change of its silence. **A camera** is in use from its "unavailable" to its next "available".
 * - **The phone's own call** ([call]) splits a session where it begins and ends. The session's parts share the question
 *   of which app ([Question]), asked once, at its start: the app that records is the same throughout.
 * - **What each is for.** The sessions, for "Now", at most [MAX_SESSIONS]; those with no call are what the history may
 *   take, with their times and candidates, and those during one are not: of them it gets a count and minutes for the day
 *   ([CallDay]), handed to `dayOver` once the day is over, never a time. A day with no call is handed over too, all
 *   noughts, so that a file with a call and one without have the same rows (ADR 0037, decision 7).
 * - **The time in use** ([ScreenOffUse], [CallDay]) is added up at each event from the one before, by the time since the
 *   phone started, so a sleep counts, a clock set meanwhile does not, and no timer runs.
 * - **Under ADR 0047's profile** ([profile]) a session begun while the screen is off is not recorded, no time while it is
 *   off is added up, and no day's count is kept. [clear] forgets everything at each screen-off and screen-on: what is
 *   still in use then shows again from that moment, as this session's, its app asked for anew.
 */
internal class SensorLog(
    private val clock: LogClock = LogClock.Phone,
    private val mostSessions: Int = MAX_SESSIONS,
    private val dayOver: (CallDay) -> Unit = {},
) {
    /** One client of Android's list of recordings, which names no app (`AudioRecordingConfiguration`). */
    data class Recording(val audioSession: Int, val source: Int, val silenced: Boolean)

    /** A recording or a camera in use, recorded in the log ([session]) or not. */
    private class Use(val kind: SensorKind, val source: Int?, val audioSession: Int?, val camera: String?, var silenced: Boolean) {
        var session: Session? = null

        /** Whether the present window with the screen off counted it already. */
        var counted = false
    }

    /** Which app: a [Question] and its answer, shared by the sessions a call splits one use into. */
    private class Asked(val kind: SensorKind, val at: Moment, val named: Named) {
        /** [at] by the wall clock as it is set now ([setBack]). */
        var wall = at.wall
        var inferred = Inferred(Basis.NOT_YET)
        var contest: Contest? = null

        /** Whether [inferred] holds what [contest] says. */
        var settled = true

        /** The moments still to be told of: the first and the last; null once answered. */
        fun waitsFor(): LongRange? = when {
            inferred.basis != Basis.EVENTS -> minOf(wall, contest?.wall ?: wall)..maxOf(wall, contest?.wall ?: wall)
            settled -> null
            else -> contest?.let { it.wall..it.wall }
        }
    }

    private class Session(
        val number: Long,
        val use: Use,
        val start: Moment,
        val startedBy: Edge,
        val duringCall: Boolean,
        val asked: Asked,
    ) {
        var end: Moment? = null
        var endedBy: Edge? = null
        val stretches = ArrayList<Stretch>(1)
        var stretchesDropped = false

        fun silence(at: Long, silenced: Boolean) {
            endStretch(at)
            stretches += Stretch(at, null, silenced)
            if (stretches.size > MAX_STRETCHES) {
                // The first says what held at the start, the last ones what held at the end: those between go first.
                stretches.removeAt(1)
                stretchesDropped = true
            }
        }

        fun endStretch(at: Long) {
            val last = stretches.lastOrNull() ?: return
            stretches[stretches.lastIndex] = last.copy(until = at)
        }

        fun shown() = SensorSession(
            number, use.kind, use.source, use.audioSession, use.camera, start, startedBy, end, endedBy, duringCall,
            stretches.toList(), stretchesDropped, asked.inferred,
        )
    }

    /** What is in use now, by its key, in the order it came. */
    private val uses = LinkedHashMap<String, Use>()
    private val sessions = ArrayDeque<Session>()
    private var number = 0L
    private var dropped = 0

    /** The last event's moment, up to which the time in use is added up; and the last [clear]'s. */
    private var told: Moment? = null
    private var cleared: Moment? = null
    private var callUp = false
    private var off: ScreenOffUse? = null
    private var day: CallDay? = null

    /** Whether ADR 0047's profile holds; [follow] changes it. */
    var profile = false
        private set

    /** The log begins at [at]: the switch, and whether the phone's own call is up. */
    fun begin(at: Moment, profile: Boolean, call: Boolean) {
        this.profile = profile
        told = at
        callUp = call
        if (!profile) {
            day = CallDay(clock.dayOf(at.wall))
            if (!at.interactive) off = ScreenOffUse(from = at.wall)
        }
    }

    /**
     * Android's list of recordings is [listed]: one not listed any more ends, a new one starts, and a change of silence
     * is kept. Two of one audio session are two, since an app may give its recording a session of another's (the NDK's
     * `AAudioStreamBuilder_setSessionId`) and so hide it behind that one. [already]: what was listed when the log began.
     */
    fun recordings(at: Moment, listed: List<Recording>, named: Named, already: Boolean = false) {
        val now = event(at)
        val same = HashMap<String, Int>()
        val keyed = LinkedHashMap<String, Recording>()
        for (recording in listed) {
            val key = "${recording.audioSession}:${recording.source}"
            val nth = same.merge(key, 1, Int::plus)
            keyed["$key:$nth"] = recording
        }
        for (key in uses.filter { it.value.kind == SensorKind.MICROPHONE && it.key !in keyed }.keys) finish(key, now)
        for ((key, recording) in keyed) {
            val use = uses[key]
            if (use == null) {
                start(key, Use(SensorKind.MICROPHONE, recording.source, recording.audioSession, null, recording.silenced), now, named, already)
            } else if (use.silenced != recording.silenced) {
                use.silenced = recording.silenced
                use.session?.silence(now.wall, recording.silenced)
            }
        }
        contest(now)
    }

    /** Camera [id] is in use, by an app or by the system, or no longer. */
    fun camera(at: Moment, id: String, inUse: Boolean, named: Named, already: Boolean = false) {
        val now = event(at)
        val key = "camera:$id"
        if (!inUse) finish(key, now) else if (key !in uses) start(key, Use(SensorKind.CAMERA, null, null, id, false), now, named, already)
    }

    /** The phone's own call is [up] or not ([PhoneCall]): a session it begins or ends in is split there. */
    fun call(at: Moment, up: Boolean) {
        if (up == callUp) return
        val now = event(at)
        callUp = up
        for (use in uses.values) {
            val before = use.session ?: continue
            end(before, now, Edge.CALL)
            open(use, now, Edge.CALL, before.asked)
        }
    }

    /** The screen came [on] or went off. */
    fun screen(at: Moment, on: Boolean) {
        val now = event(at)
        if (on) {
            off = off?.let { if (it.until == null) it.copy(until = now.wall) else it }
        } else if (!profile && (off == null || off?.until != null)) {
            off = ScreenOffUse(from = now.wall)
            for (use in uses.values) {
                use.counted = false
                count(use)
            }
        }
    }

    /**
     * Forgets everything at [at]: with the live view at each screen-off and screen-on under the profile, and at a wipe.
     * What is in use and may be recorded shows again from now, its app asked for from now, with [named] read now.
     */
    fun clear(at: Moment, named: Named) {
        told = at
        cleared = at
        sessions.clear()
        number = 0
        dropped = 0
        off = if (profile || at.interactive) null else ScreenOffUse(from = at.wall)
        day = if (profile) null else CallDay(clock.dayOf(at.wall))
        for (use in uses.values) {
            use.session = null
            use.counted = false
            if (recorded(at)) open(use, at, Edge.LOG, Asked(use.kind, at, named))
        }
        contest(at)
    }

    /** The switch is [profile] now: turned on, what it would not have kept goes at once (ADR 0047, decision 4). */
    fun follow(at: Moment, profile: Boolean, named: Named) {
        if (profile == this.profile) return
        this.profile = profile
        if (profile) clear(at, named) else day = CallDay(clock.dayOf(event(at).wall))
    }

    /** The log up to [at], for the screens. */
    fun snapshot(at: Moment, seesMicrophone: Boolean, seesCameras: Boolean): SensorSnapshot {
        val now = event(at)
        return SensorSnapshot(now.wall, sessions.map { it.shown() }, dropped, off, day, seesMicrophone, seesCameras)
    }

    /**
     * Brings the time in use, and the day, up to [at]: each event does so first, and so does whoever takes the day's
     * record at the first write after its end. The moment to go on with: [at], or the last clear's where Android's word
     * is from before it, since nothing of before a clear may show after it.
     */
    fun event(at: Moment): Moment {
        val floor = cleared
        val now = if (floor != null && at.elapsed < floor.elapsed) floor else at
        val last = told
        if (last == null || now.elapsed < last.elapsed) return now
        told = now
        val length = now.elapsed - last.elapsed
        val recordings = uses.values.filter { it.session != null && it.kind == SensorKind.MICROPHONE }
        val cameras = uses.values.any { it.session != null && it.kind == SensorKind.CAMERA }
        off?.takeIf { it.until == null }?.let {
            val microphone = if (recordings.isEmpty()) 0 else length
            val camera = if (cameras) length else 0
            off = when {
                callUp -> it.copy(callMicrophoneMs = it.callMicrophoneMs + microphone, callCameraMs = it.callCameraMs + camera)
                recordings.all { use -> use.silenced } -> it.copy(silencedMs = it.silencedMs + microphone, cameraMs = it.cameraMs + camera)
                else -> it.copy(microphoneMs = it.microphoneMs + microphone, cameraMs = it.cameraMs + camera)
            }
        }
        turnDay(last.wall, now.wall, length, if (callUp) recordings.size else 0, callUp && cameras)
        return now
    }

    /**
     * Adds [length] milliseconds of a call's [recordings] and [cameras] to the day, those before midnight to the day that
     * ends there, which is then over. A clock set to another day ends the day held too, so that a day may be handed over
     * twice; its reader adds both up.
     */
    private fun turnDay(from: Long, until: Long, length: Long, recordings: Int, cameras: Boolean) {
        val held = day ?: return
        fun add(to: CallDay, ms: Long) = to.copy(
            microphoneMs = to.microphoneMs + if (recordings > 0) ms else 0,
            cameraMs = to.cameraMs + if (cameras) ms else 0,
        )
        val zone = clock.zone()
        val today = clock.dayOf(until, zone)
        if (today == held.day) {
            day = add(held, length)
            return
        }
        val midnight = LocalDate.ofEpochDay(held.day + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val before = if (today > held.day) (midnight - from).coerceIn(0, length) else 0
        dayOver(add(held, before))
        val running = uses.values.count { it.session?.duringCall == true && it.kind == SensorKind.CAMERA }
        day = add(CallDay(today, recordings = recordings, cameras = running), length - before)
    }

    /** Under the profile nothing is recorded while the screen is off (ADR 0060, decision 5). */
    private fun recorded(at: Moment) = !profile || at.interactive

    private fun start(key: String, use: Use, at: Moment, named: Named, already: Boolean) {
        uses[key] = use
        if (recorded(at)) open(use, at, if (already || at === cleared) Edge.LOG else Edge.SENSOR, Asked(use.kind, at, named))
    }

    private fun open(use: Use, at: Moment, by: Edge, asked: Asked) {
        val session = Session(++number, use, at, by, callUp, asked)
        if (use.kind == SensorKind.MICROPHONE) session.silence(at.wall, use.silenced)
        use.session = session
        sessions.addLast(session)
        if (sessions.size > mostSessions) {
            // The oldest that ended goes, never one still running while any has ended.
            val oldest = sessions.indexOfFirst { it.end != null }.coerceAtLeast(0)
            sessions.removeAt(oldest)
            dropped++
        }
        if (callUp) {
            day = day?.let { if (use.kind == SensorKind.MICROPHONE) it.copy(recordings = it.recordings + 1) else it.copy(cameras = it.cameras + 1) }
        }
        count(use)
    }

    /** One more in use while the screen is off with no call up, once for each use in each such window. */
    private fun count(use: Use) {
        val now = off ?: return
        val session = use.session
        if (now.until != null || use.counted || session == null || session.duringCall) return
        use.counted = true
        off = now.copy(events = now.events + 1)
    }

    private fun finish(key: String, at: Moment) {
        uses.remove(key)?.session?.let { end(it, at, Edge.SENSOR) }
    }

    private fun end(session: Session, at: Moment, by: Edge) {
        session.end = at
        session.endedBy = by
        session.endStretch(at.wall)
    }

    /** Two recordings at once, one given sound and the other silence: each keeps which of the two it was, once. */
    private fun contest(at: Moment) {
        val recordings = uses.values.filter { it.session != null && it.kind == SensorKind.MICROPHONE }
        if (recordings.all { it.silenced } || recordings.none { it.silenced }) return
        for (use in recordings) {
            val asked = use.session?.asked ?: continue
            if (asked.contest != null) continue
            asked.contest = Contest(at.wall, at.elapsed, at.interactive, use.silenced)
            asked.settled = false
        }
    }

    private fun asked(): List<Asked> = sessions.mapTo(LinkedHashSet()) { it.asked }.toList()

    /**
     * Answers, by [infer], every question whose moments a reading of the usage events up to [until] tells of
     * ([Candidates.SETTLE_MS] after them); one asked while nothing was known is answered by the first reading that knows.
     * [infer] asks Android, so [locked] runs it outside the lock that guards this log.
     */
    fun answer(until: Long, locked: (() -> Unit) -> Unit = { it() }, infer: (Question) -> Inferred) {
        val waiting = ArrayList<Pair<Asked, Question>>()
        locked {
            for (asked in asked()) {
                val moments = asked.waitsFor() ?: continue
                if (moments.last + Candidates.SETTLE_MS > until) continue
                waiting += asked to Question(asked.kind, asked.wall, asked.at.interactive, asked.named, asked.inferred, asked.contest)
            }
        }
        val answers = waiting.map { (_, question) -> infer(question) }
        locked {
            waiting.forEachIndexed { i, (asked, question) ->
                asked.inferred = answers[i]
                // One that came while this was answered waits for the next reading.
                asked.settled = asked.contest == question.contest
            }
        }
    }

    /** Nothing is known of the apps ([why]: [Basis.NO_ACCESS] or [Basis.LOCKED]): the questions that wait say so. */
    fun unknown(why: Basis) {
        for (asked in asked()) {
            if (asked.inferred.basis != Basis.EVENTS) asked.inferred = Inferred(why)
            asked.settled = true
        }
    }

    /** Up to when a reading must tell for the next question to be answered; null when none waits for one. */
    fun nextQuestion(): Long? = asked()
        .filter { it.inferred.basis == Basis.NOT_YET || it.inferred.basis == Basis.EVENTS }
        .mapNotNull { it.waitsFor()?.last }.minOrNull()?.plus(Candidates.SETTLE_MS)

    /** The oldest moment a question still waits for, which the timeline keeps the apps of. */
    fun oldestQuestion(): Long? = asked().mapNotNull { it.waitsFor()?.first }.minOrNull()

    /**
     * The wall clock was set back, and reads [now]: the moments the questions wait for are told by it from here on, as the
     * events will be, by the time gone by since each.
     */
    fun setBack(now: Moment) {
        fun moved(elapsed: Long) = now.wall - (now.elapsed - elapsed)
        for (asked in asked()) {
            if (asked.waitsFor() == null) continue
            asked.wall = moved(asked.at.elapsed)
            asked.contest = asked.contest?.let { it.copy(wall = moved(it.elapsed)) }
        }
    }

    companion object {
        /**
         * The most sessions held. A full log of them took 0.2 MB of a JVM's heap with six candidates and one change of
         * silence each, and 1.1 MB with every bound of a session's reached too, of the network part's 36 MB
         * (docs/network-memory.md).
         */
        const val MAX_SESSIONS = 256

        /** The most stretches held of one session. */
        const val MAX_STRETCHES = 32
    }
}
