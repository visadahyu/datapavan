package org.visadahyu.datapavan.network.sensors

import java.time.LocalDate
import java.util.EnumSet
import org.visadahyu.datapavan.network.log.LogClock

/**
 * The sensor log (ADR 0060, decisions 1, 3 and 5; DESIGN §13.3, BH2): each recording and each camera in use while the
 * tunnel runs, in the network process's memory alone, as a function of what Android told, so that the JVM tests drive it
 * with the spike's scripted sessions. [SensorWatch] feeds it on the phone and guards it with a lock.
 *
 * - **A recording** is one client of Android's list of recordings, from the list's first holding it to its leaving, with
 *   each change of its silence. **A camera** is in use from its "unavailable" to its next "available".
 * - **The phone's own call** ([PhoneCall], the one place of its rule) splits a session where it begins and at its careful
 *   end. The parts are of one use, and share its question of which app ([Question]), asked once, at its start: the app that
 *   records is the same throughout.
 * - **For "Now"** ([snapshot]): the sessions, at most [MAX_SESSIONS], a call's among them.
 * - **For the history:** each recording and camera's use, whole, once it is over and its apps are told, to `useOver`
 *   ([SensorUse], which has no time where an edge is a call's); and the day's count and minutes of what ran under the
 *   phone's own call mode, to `dayOver` once the day is over ([CallDay]). A day with no call is handed over too, all
 *   noughts, so that a file with a call and one without have the same rows (ADR 0037, decision 7). Both come at the first
 *   event after, so whoever writes the history calls [event] before a write.
 * - **For the summary and the notice** ([ScreenOffUse]): the time in use while the screen was off, a call's apart until its
 *   early end.
 * - **Every length** is added up at each event from the one before, by the time since the phone started, so a sleep counts,
 *   a clock set meanwhile does not, and no timer runs.
 * - **Under ADR 0047's profile** ([profile]) a session begun while the screen is off is not recorded, no time while it is
 *   off is added up, no day's count is kept and nothing is handed over. [clear] forgets everything at each screen-off and
 *   screen-on: what is still in use then shows again from that moment, as this session's, its app asked for anew.
 */
internal class SensorLog(
    private val clock: LogClock = LogClock.Phone,
    toldEveryMode: Boolean = true,
    private val dayOver: (CallDay) -> Unit = {},
    private val useOver: (SensorUse) -> Unit = {},
) {
    /** One client of Android's list of recordings, which names no app (`AudioRecordingConfiguration`). */
    data class Recording(val audioSession: Int, val source: Int, val silenced: Boolean)

    /** A recording or a camera in use, recorded in the log ([sessions]) or not. */
    private class Use(val kind: SensorKind, val source: Int?, val audioSession: Int?, val camera: String?, var silenced: Boolean) {
        /** Its number since the log began or was last cleared, once it is recorded. */
        var number = 0L
        var session: Session? = null

        /** Whether the present window with the screen off counted it already. */
        var counted = false

        /**
         * For the history: its question, its own two edges and which of them are a call's; how it stood to a call while
         * it had sound, and while it had silence; and its days.
         */
        var asked: Asked? = null
        var begun: Moment? = null
        var begunBy = Edge.SENSOR
        var ended: Moment? = null
        var endedBy = Edge.SENSOR
        var startInCall = false
        var endInCall = false
        val heard: MutableSet<InCall> = EnumSet.noneOf(InCall::class.java)
        val silent: MutableSet<InCall> = EnumSet.noneOf(InCall::class.java)
        val days = ArrayList<UseDay>(1)
    }

    /** Which app: a [Question] and its answer, shared by the sessions a call splits one use into. */
    private class Asked(val kind: SensorKind, val at: Moment, val named: Named) {
        /** [at] by the wall clock as it is set now ([clockSet]). */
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

        /** Whether a reading is still to come that answers it; one that cannot be known is told as such. */
        val waits: Boolean get() = inferred.basis == Basis.NOT_YET || !settled
    }

    /** The stretches of a recording, at most [MAX_STRETCHES]. */
    private class Stretches {
        val list = ArrayList<Stretch>(1)
        var dropped = false

        fun silence(at: Long, silenced: Boolean) {
            end(at)
            list += Stretch(at, null, silenced)
            if (list.size > MAX_STRETCHES) {
                // The first says what held at the start, the last ones what held at the end: those between go first.
                list.removeAt(1)
                dropped = true
            }
        }

        fun end(at: Long) {
            val last = list.lastOrNull() ?: return
            list[list.lastIndex] = last.copy(until = at)
        }
    }

    private class Session(val number: Long, val use: Use, val start: Moment, val startedBy: Edge, var inCall: InCall, val asked: Asked) {
        var end: Moment? = null
        var endedBy: Edge? = null
        val stretches = Stretches()

        /** Whether the day's count of calls has it. */
        var counted = false

        fun shown() = SensorSession(
            number, use.number, use.kind, use.source, use.audioSession, use.camera, start, startedBy, end, endedBy, inCall,
            stretches.list.toList(), stretches.dropped, asked.inferred,
        )
    }

    /** What is in use now, by its key, in the order it came; and what ended and is not handed over yet. */
    private val uses = LinkedHashMap<String, Use>()
    private val over = ArrayDeque<Use>()
    private val sessions = ArrayDeque<Session>()
    private var number = 0L
    private var useNumber = 0L
    private var dropped = 0

    /** The last event's moment, up to which the time in use is added up; and the last [clear]'s. */
    private var told: Moment? = null
    private var cleared: Moment? = null
    private var off: ScreenOffUse? = null
    private var day: CallDay? = null

    private val call = PhoneCall(toldEveryMode)

    /** Whether the minutes count as a call's now: from its beginning to its early end. */
    private var apart = false

    /** When the last call ended, by the time since the phone started, for as long as an edge may be near it. */
    private var callEnded: Long? = null

    /** Whether ADR 0047's profile holds; [follow] changes it. */
    var profile = false
        private set

    /** The log begins at [at], with the switch. */
    fun begin(at: Moment, profile: Boolean) {
        this.profile = profile
        told = at
        call.begin(at.mode, at.elapsed)
        apart = inCallsMinutes(at)
        if (!profile) {
            day = CallDay(clock.dayOf(at.wall))
            if (!at.interactive) off = ScreenOffUse(from = at.wall)
        }
    }

    /**
     * The log ends with the tunnel, at [at]: what is still in use ends there, by the log, and everything that waits is
     * handed over as it stands. The day's counts so far are lost, as ADR 0060 decision 3 accepts.
     */
    fun close(at: Moment) {
        val now = event(at)
        for (key in uses.keys.toList()) finish(key, now, Edge.LOG)
        handOver(now, all = true)
    }

    /** The audio mode is [mode], read at [at] or told then. */
    fun mode(at: Moment, mode: Int) = calls(at) { call.mode(mode, it.elapsed) }

    /** Android 10 and 11: Android said that a call rings or runs ([any]), or none. */
    fun state(at: Moment, any: Boolean) = calls(at) { call.state(any, it.elapsed) }

    /** What [change] makes of the call: a session is split where it begins and at its careful end. */
    private fun calls(at: Moment, change: (Moment) -> Unit) {
        val now = event(at)
        val before = call.now
        change(now)
        val after = call.now
        if (after == before) return again(now)
        if (before == InCall.NO || after == InCall.NO) {
            if (after == InCall.NO) callEnded = now.elapsed.takeIf { !profile } else callBegan(now)
            for (use in uses.values) {
                val open = use.session ?: continue
                end(open, now, Edge.CALL)
                open(use, now, Edge.CALL, open.asked)
            }
        } else {
            for (use in uses.values) use.session?.let {
                if (after == InCall.MAYBE) it.inCall = InCall.MAYBE else countInDay(it)
            }
        }
        again(now)
    }

    /** Looks again whether the minutes are a call's ([apart]): once they are not, what runs is an event of the window. */
    private fun again(at: Moment) {
        apart = inCallsMinutes(at)
        if (!apart) uses.values.forEach(::count)
    }

    private fun inCallsMinutes(at: Moment) = call.now != InCall.NO && call.overBy(at.elapsed) == null

    /** A call begins: an edge just before it is the call's too. */
    private fun callBegan(at: Moment) {
        for (use in uses.values) if (near(use.begun?.elapsed, at.elapsed)) use.startInCall = true
        for (use in over) {
            if (near(use.begun?.elapsed, at.elapsed)) use.startInCall = true
            if (near(use.ended?.elapsed, at.elapsed)) use.endInCall = true
        }
    }

    private fun near(before: Long?, after: Long) = before != null && after - before <= NEAR_CALL_MS

    /**
     * Android's list of recordings is [listed]: one not listed any more ends, a new one starts, and a change of silence
     * is kept. Two of one audio session are two, since an app may give its recording a session of another's (the NDK's
     * `AAudioStreamBuilder_setSessionId`) and so hide it behind that one; where the source is the same too, Android's list
     * does not tell which of them ended, and the last begun is taken to have. [already]: what was listed when the log began.
     */
    fun recordings(at: Moment, listed: List<Recording>, named: Named, already: Boolean = false) {
        mode(at, at.mode)
        val now = event(at)
        val same = HashMap<String, Int>()
        val keyed = LinkedHashMap<String, Recording>()
        for (recording in listed) {
            val key = "${recording.audioSession}:${recording.source}"
            val nth = same.merge(key, 1, Int::plus)
            keyed["$key:$nth"] = recording
        }
        for (key in uses.filter { it.value.kind == SensorKind.MICROPHONE && it.key !in keyed }.keys) {
            call.recordingEnded(key, now.elapsed)
            finish(key, now, Edge.SENSOR)
        }
        for ((key, recording) in keyed) {
            call.recording(key, recording.source, now.elapsed, heard = !recording.silenced)
            val use = uses[key]
            if (use == null) {
                start(key, Use(SensorKind.MICROPHONE, recording.source, recording.audioSession, null, recording.silenced), now, named, already)
            } else if (use.silenced != recording.silenced) {
                use.silenced = recording.silenced
                use.session?.stretches?.silence(now.wall, recording.silenced)
            }
        }
        contest(now)
    }

    /** Camera [id] is in use, by an app or by the system, or no longer. */
    fun camera(at: Moment, id: String, inUse: Boolean, named: Named, already: Boolean = false) {
        mode(at, at.mode)
        val now = event(at)
        val key = "camera:$id"
        if (!inUse) {
            finish(key, now, Edge.SENSOR)
        } else if (key !in uses) {
            start(key, Use(SensorKind.CAMERA, null, null, id, false), now, named, already)
        }
    }

    /** The cameras in use now, by their ids. */
    fun cameras(): List<String> = uses.values.mapNotNull { it.camera }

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
        over.clear()
        number = 0
        useNumber = 0
        dropped = 0
        callEnded = null
        apart = inCallsMinutes(at)
        off = if (profile || at.interactive) null else ScreenOffUse(from = at.wall)
        day = if (profile) null else CallDay(clock.dayOf(at.wall))
        for ((key, use) in uses.toList()) {
            uses[key] = Use(use.kind, use.source, use.audioSession, use.camera, use.silenced).also { record(it, at, Edge.LOG, named) }
        }
        contest(at)
    }

    /**
     * The switch is [profile] now: turned on, what it would not have kept goes at once; turned off, nothing is restored,
     * and what runs counts for the day and the history from now (ADR 0047, decision 4).
     */
    fun follow(at: Moment, profile: Boolean, named: Named) {
        if (profile == this.profile) return
        this.profile = profile
        if (profile) return clear(at, named)
        val now = event(at)
        day = CallDay(clock.dayOf(now.wall))
        for (use in uses.values) use.session?.let {
            begin(use, now, Edge.LOG)
            it.counted = false
            countInDay(it)
        }
    }

    /** The log up to [at], for the screens. */
    fun snapshot(at: Moment): SensorSnapshot {
        val now = event(at)
        return SensorSnapshot(now.wall, sessions.map { it.shown() }, dropped, off, day)
    }

    /**
     * Brings the time in use, and the day, up to [at], and hands over what is over: each event does so first, and so does
     * whoever writes the history, before a write. The moment to go on with: [at], or the last clear's where Android's word
     * is from before it, since nothing of before a clear may show after it.
     */
    fun event(at: Moment): Moment {
        val floor = cleared
        val now = if (floor != null && at.elapsed < floor.elapsed) floor else at
        val last = told
        // A word from another thread may come behind a later one: its time is added up already.
        if (last == null || now.elapsed < last.elapsed) return now
        told = now
        val length = now.elapsed - last.elapsed
        val early = if (apart) call.overBy(now.elapsed) else null
        if (early == null) {
            whileOff(length)
        } else {
            val inCall = (early - last.elapsed).coerceIn(0, length)
            whileOff(inCall)
            again(now)
            whileOff(length - inCall)
        }
        turnDay(last.wall, now.wall, length)
        handOver(now)
        return now
    }

    /** [length] more milliseconds of the screen off, if it is. */
    private fun whileOff(length: Long) {
        val now = off?.takeIf { it.until == null } ?: return
        val recordings = uses.values.filter { it.session != null && it.kind == SensorKind.MICROPHONE }
        val heard = if (recordings.any { !it.silenced }) length else 0
        val silenced = if (recordings.isNotEmpty() && heard == 0L) length else 0
        val camera = if (uses.values.any { it.session != null && it.kind == SensorKind.CAMERA }) length else 0
        off = if (apart) {
            now.copy(
                callMicrophoneMs = now.callMicrophoneMs + heard, callCameraMs = now.callCameraMs + camera,
                silencedMs = now.silencedMs + silenced,
            )
        } else {
            now.copy(microphoneMs = now.microphoneMs + heard, cameraMs = now.cameraMs + camera, silencedMs = now.silencedMs + silenced)
        }
    }

    /**
     * Adds [length] milliseconds to the days: of a call's sessions to the day's count, and to each use its own, those
     * before midnight to the day that ends there, which is then over. A clock set to another day ends the day held too, so
     * that a day may be handed over twice; its reader adds both up.
     */
    private fun turnDay(from: Long, until: Long, length: Long) {
        val held = day ?: return
        val zone = clock.zone()
        val today = clock.dayOf(until, zone)
        if (today == held.day) return addToDay(length)
        val midnight = LocalDate.ofEpochDay(held.day + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val before = if (today > held.day) (midnight - from).coerceIn(0, length) else 0
        addToDay(before)
        day?.let(dayOver)
        day = CallDay(today)
        for (use in uses.values) use.session?.let {
            it.counted = false
            countInDay(it)
        }
        addToDay(length - before)
    }

    private fun addToDay(length: Long) {
        val held = day ?: return
        val recorded = uses.values.filter { it.session != null }
        if (call.now == InCall.YES) {
            fun ran(kind: SensorKind) = if (recorded.any { it.kind == kind }) length else 0
            day = held.copy(
                microphoneMs = held.microphoneMs + ran(SensorKind.MICROPHONE), cameraMs = held.cameraMs + ran(SensorKind.CAMERA),
            )
        }
        if (length > 0) for (use in recorded) {
            (if (use.silenced) use.silent else use.heard) += call.now
            if (use.days.lastOrNull()?.day != held.day) use.days += UseDay(held.day)
            if (call.now == InCall.YES) continue
            val now = use.days.last()
            use.days[use.days.lastIndex] = now.copy(
                outsideMs = now.outsideMs + if (call.now == InCall.NO) length else 0,
                maybeMs = now.maybeMs + if (call.now == InCall.MAYBE) length else 0,
                silencedMs = now.silencedMs + if (use.silenced) length else 0,
            )
        }
    }

    /** One more in the day's count of what runs under the phone's own call mode, once for each session and day. */
    private fun countInDay(session: Session) {
        val held = day ?: return
        if (call.now != InCall.YES || session.counted) return
        session.counted = true
        day = if (session.use.kind == SensorKind.MICROPHONE) held.copy(recordings = held.recordings + 1) else held.copy(cameras = held.cameras + 1)
    }

    private fun start(key: String, use: Use, at: Moment, named: Named, already: Boolean) {
        uses[key] = use
        record(use, at, if (already || at === cleared) Edge.LOG else Edge.SENSOR, named)
    }

    /** Begins to record [use] at [at]: under the profile nothing is while the screen is off (ADR 0060, decision 5). */
    private fun record(use: Use, at: Moment, by: Edge, named: Named) {
        if (profile && !at.interactive) return
        use.number = ++useNumber
        val asked = Asked(use.kind, at, named)
        use.asked = asked
        begin(use, at, by)
        open(use, at, by, asked)
    }

    /** What the history may be told of [use] begins at [at]. */
    private fun begin(use: Use, at: Moment, by: Edge) {
        use.begun = at
        use.begunBy = by
        use.startInCall = call.now != InCall.NO || near(callEnded, at.elapsed)
    }

    private fun open(use: Use, at: Moment, by: Edge, asked: Asked) {
        val session = Session(++number, use, at, by, call.now, asked)
        if (use.kind == SensorKind.MICROPHONE) session.stretches.silence(at.wall, use.silenced)
        use.session = session
        sessions.addLast(session)
        if (sessions.size > MAX_SESSIONS) drop()
        countInDay(session)
        count(use)
    }

    /**
     * Drops one session for the bound: of those that ended, but the [RECENT_SESSIONS] last begun, the shortest, so that a
     * flood of short ones pushes out no long one, and the latest show whatever their length; the oldest of all where none
     * of them ended.
     */
    private fun drop() {
        val old = sessions.subList(0, sessions.size - RECENT_SESSIONS).filter { it.end != null }
        val shortest = old.minByOrNull { (it.end?.elapsed ?: 0) - it.start.elapsed }
        sessions.remove(shortest ?: sessions.first())
        dropped++
    }

    /** One more in use while the screen is off with no call's minutes running, once for each use in each such window. */
    private fun count(use: Use) {
        val now = off ?: return
        if (now.until != null || use.counted || use.session == null || apart) return
        use.counted = true
        off = now.copy(events = now.events + 1)
    }

    private fun finish(key: String, at: Moment, by: Edge) {
        val use = uses.remove(key) ?: return
        val session = use.session ?: return
        end(session, at, by)
        if (profile) return
        use.ended = at
        use.endedBy = by
        use.endInCall = call.now != InCall.NO || near(callEnded, at.elapsed)
        if (use.days.isEmpty()) {
            // Over in the moment it began.
            use.days += UseDay(clock.dayOf(at.wall))
            (if (use.silenced) use.silent else use.heard) += call.now
        }
        over.addLast(use)
        if (over.size > MAX_WAITING) hand(over.removeFirst())
    }

    /**
     * Hands over what ended, once a call that began near its end would have shown, and its apps are told; [all] of it as it
     * stands where nothing more is told.
     */
    private fun handOver(at: Moment, all: Boolean = false) {
        if (callEnded?.let { at.elapsed - it > NEAR_CALL_MS } == true) callEnded = null
        over.filter { all || (at.elapsed - (it.ended?.elapsed ?: 0) > NEAR_CALL_MS && it.asked?.waits != true) }.forEach {
            over.remove(it)
            hand(it)
        }
    }

    private fun hand(use: Use) {
        val asked = use.asked ?: return
        val start = use.begun ?: return
        val end = use.ended ?: return
        val times = SensorUse.Times(start, use.begunBy, end, use.endedBy).takeIf { !use.startInCall && !use.endInCall }
        // With its times, what held outside the call alone: more would tell of the call.
        val told = if (times != null) setOf(InCall.NO) else setOf(InCall.NO, InCall.MAYBE)
        val silence = when {
            use.kind == SensorKind.CAMERA -> null
            use.silent.none { it in told } -> SensorUse.Silence.NEVER
            use.heard.none { it in told } -> SensorUse.Silence.THROUGHOUT
            else -> SensorUse.Silence.PARTLY
        }
        val days = if (times == null) use.days.toList() else emptyList()
        useOver(SensorUse(use.kind, use.source, use.camera, asked.inferred, silence, times, use.startInCall, use.endInCall, days))
    }

    private fun end(session: Session, at: Moment, by: Edge) {
        session.end = at
        session.endedBy = by
        session.stretches.end(at.wall)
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

    /** The questions of the sessions held, and of what waits to be handed over. */
    private fun asked(): List<Asked> = (sessions.map { it.asked } + over.mapNotNull { it.asked }).toSet().toList()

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

    /** Nothing is known of the apps, and [why]: the questions that wait say so. */
    fun unknown(why: Basis) {
        for (asked in asked()) {
            if (asked.inferred.basis != Basis.EVENTS) asked.inferred = Inferred(why)
            asked.settled = true
        }
    }

    /** Up to when a reading must tell for the next question to be answered; null when none waits for one. */
    fun nextQuestion(): Long? = asked().filter { it.waits }.mapNotNull { it.waitsFor()?.last }.minOrNull()?.plus(Candidates.SETTLE_MS)

    /** The oldest moment a question still waits for, which the timeline keeps the apps of. */
    fun oldestQuestion(): Long? = asked().mapNotNull { it.waitsFor()?.first }.minOrNull()

    /**
     * The wall clock was set, ahead or back, and reads [now]: the moments the questions wait for are told by it from here
     * on, as the events will be, by the time gone by since each.
     */
    fun clockSet(now: Moment) {
        fun moved(elapsed: Long) = now.wall - (now.elapsed - elapsed)
        for (asked in asked()) {
            if (asked.waitsFor() == null) continue
            asked.wall = moved(asked.at.elapsed)
            asked.contest = asked.contest?.let { it.copy(wall = moved(it.elapsed)) }
        }
    }

    companion object {
        /**
         * The most sessions held. A full log of them took 0.4 MB of a JVM's heap with six candidates and one change of
         * silence each, and 1.8 MB with every bound of a session's reached too, no name shared in either, of the network
         * part's 36 MB (docs/network-memory.md).
         */
        const val MAX_SESSIONS = 256

        /** Of those, how many of the last begun are never dropped for being short. */
        const val RECENT_SESSIONS = 64

        /** The most stretches held of one session. */
        const val MAX_STRETCHES = 32

        /** The most uses that wait to be handed over; past it the oldest goes as it stands. */
        const val MAX_WAITING = 512

        /**
         * How near a call's beginning or end an edge of a recording is taken for the call's, so that its time does not date
         * the call. Not measured: ten seconds are several times what an app takes to follow the phone's state, and are BH2's
         * to set once a recorder of the project's has been measured beside real calls (ADR 0060, decision 8).
         */
        const val NEAR_CALL_MS = 10_000L
    }
}
