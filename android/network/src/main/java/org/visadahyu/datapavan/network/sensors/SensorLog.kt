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
 * - **The phone's own call** ([PhoneCall], the one place of its rule) splits a session where it begins and at its careful
 *   end. The parts are of one use, and share its question of which app ([Question]), asked once, at its start: the app that
 *   records is the same throughout.
 * - **For "Now"** ([snapshot]): the sessions, at most [MAX_SESSIONS], a call's among them.
 * - **For the history** ([SensorHistory]): each recording and camera's use, whole, once it is over and its apps are told
 *   ([SensorUse], which has no time where an edge is a call's, and otherwise nothing that a call changed), several of one app
 *   that follow each other at once as one ([next]); and how long the log ran each day, and what ran on as the day ended. They
 *   come at the first event after, so whoever writes the history calls [event] before a write.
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
    private val history: SensorHistory = SensorHistory(clock),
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
         * For the history: its question, its own two edges and which of them are a call's; whether it had sound, and
         * silence, away from any call; its days; when it ran under the phone's own call mode; and what the uses that it goes
         * on from left ([next]).
         */
        var asked: Asked? = null
        var begun: Moment? = null
        var begunBy = Edge.SENSOR
        var ended: Moment? = null
        var endedBy = Edge.SENSOR
        var startInCall = false
        var endInCall = false
        var heard = Away()
        var silent = Away()
        val days = ArrayList<UseDay>(1)
        val inCalls = ArrayList<SensorUse.Span>(0)
        var before: Whole? = null

        /** Whether it began in a call or near one, with those it goes on from. */
        val beganInCall: Boolean get() = before?.startInCall ?: startInCall

        fun inCall(from: Long, until: Long) {
            val last = inCalls.lastOrNull()
            if (last != null && from <= last.until) inCalls[inCalls.lastIndex] = last.copy(until = until) else inCalls += SensorUse.Span(from, until)
        }
    }

    /** What the history may be told of [use] with those it goes on from: one use, from the first one's start. */
    private class Whole(use: Use) {
        val begun: Moment = use.before?.begun ?: checkNotNull(use.begun)
        val begunBy: Edge = use.before?.begunBy ?: use.begunBy
        val startInCall: Boolean = use.before?.startInCall ?: use.startInCall
        val heard: Boolean = use.before?.heard == true || use.heard.held
        val silent: Boolean = use.before?.silent == true || use.silent.held
        val days: List<UseDay> = (use.before?.days.orEmpty() + use.days).groupBy { it.day }.map { (day, all) ->
            UseDay(day, all.sumOf { it.outsideMs }, all.sumOf { it.maybeMs }, all.sumOf { it.silencedMs })
        }
        val inCalls: List<SensorUse.Span> = use.before?.inCalls.orEmpty() + use.inCalls

        /** The apps of all of them, and of those alone that began away from any call. */
        val apps: Names = Names(use.before?.apps ?: Names()).add(checkNotNull(use.asked).kept)
        val away: Names = Names(use.before?.away ?: Names()).also { if (!use.startInCall) it.add(checkNotNull(use.asked).kept) }
    }

    /**
     * Whether something held away from any call: outside it, and not within [NEAR_CALL_MS] of one, since Android silences a
     * recording as a call begins and may tell of either first. So it is sure only once no call began for that long.
     */
    private class Away {
        private var sure = false
        private var since: Long? = null

        fun seen(at: Long) {
            if (since == null) since = at
        }

        fun callBegan(from: Long) {
            if (near(since, from)) since = null else sure = sure || since != null
        }

        val held: Boolean get() = sure || since != null
    }

    /** A moment two recordings were told apart, and the app Android gives sound to then ([Candidates.favoured]), once read. */
    private class Apart(var contest: Contest) {
        var favoured: String? = null
        var settled = false
    }

    /** Which app: a [Question] and its answer, shared by the sessions a call splits one use into. */
    private class Asked(val kind: SensorKind, val at: Moment, val named: Named) {
        /** [at] by the wall clock as it is set now ([clockSet]). */
        var wall = at.wall

        /** The apps of the use's start, ranked. */
        var ranked = Inferred(Basis.NOT_YET)

        /**
         * The first moment it was told apart from another recording, which "Now" ranks it by; and the first such moment away
         * from any call, the one the history may show: two ranked by a call's own recording would tell of the call.
         */
        var first: Apart? = null
        var away: Apart? = null

        val shown: Inferred get() = by(first)
        val kept: Inferred get() = by(away)

        private fun by(apart: Apart?) = if (apart == null || ranked.basis != Basis.EVENTS) ranked else
            ranked.copy(candidates = Candidates.contested(ranked.candidates, apart.favoured, apart.contest.silenced))

        fun aparts(): List<Apart> = listOfNotNull(first, away).distinct()

        /** Whether [apart] is to be answered: once more too where nothing was known when it was. */
        fun open(apart: Apart) = !apart.settled || ranked.basis != Basis.EVENTS

        /** The moments still to be told of. */
        fun open(): List<Long> = listOfNotNull(wall.takeIf { ranked.basis != Basis.EVENTS }) + aparts().filter(::open).map { it.contest.wall }

        /** Of those, the ones a reading is still to come for; one that cannot be known is told as such. */
        fun waits(): List<Long> = listOfNotNull(wall.takeIf { ranked.basis == Basis.NOT_YET }) + aparts().filter { !it.settled }.map { it.contest.wall }

        /** Whether what the history gets waits for a reading. */
        val keptWaits: Boolean get() = ranked.basis == Basis.NOT_YET || away?.settled == false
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
            stretches.list.toList(), stretches.dropped, asked.shown,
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

    /** Since when the phone rings, by its mode, for as long as it does: a call it becomes began then ([RING_MS]). */
    private var rings: Long? = null
    private var ringing = false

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
            beginDay(at)
            if (!at.interactive) off = ScreenOffUse(from = at.wall)
        }
    }

    /** The days begin with [at]'s, for the screens and for the history. */
    private fun beginDay(at: Moment) = CallDay(clock.dayOf(at.wall)).let {
        day = it
        history.begin(it.day)
    }

    /**
     * The log ends with the tunnel, at [at]: what is still in use ends there, by the log, and everything that waits is
     * handed over as it stands.
     */
    fun close(at: Moment) {
        val now = event(at)
        for (key in uses.keys.toList()) finish(key, now, Edge.LOG)
        // Whether the phone that rings is answered will not be told: its ring counts as a call's.
        if (ringsSince(now.elapsed) != null) callBegan(now)
        handOver(now, all = true)
    }

    /** The audio mode is [mode], read at [at] or told then. */
    fun mode(at: Moment, mode: Int) {
        val ring = mode == PhoneCall.RINGTONE
        if (ring && !ringing) rings = event(at).elapsed
        ringing = ring
        calls(at) { call.mode(mode, it.elapsed) }
        if (!ring) rings = null
    }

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

    /** A call begins, or began with the ring before it: what lies just before that, or since, is the call's too. */
    private fun callBegan(at: Moment) {
        val from = ringsSince(at.elapsed) ?: at.elapsed
        for (use in uses.values + over) {
            if (near(use.begun?.elapsed, from)) use.startInCall = true
            if (near(use.ended?.elapsed, from)) use.endInCall = true
            use.heard.callBegan(from)
            use.silent.callBegan(from)
            use.asked?.let { if (near(it.away?.contest?.elapsed, from)) it.away = null }
        }
    }

    /** A ring of any app's is one, so one that goes on for longer than a call's may is none. */
    private fun ringsSince(now: Long) = rings?.takeIf { now - it <= RING_MS }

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
        day = null
        if (profile) history.forget() else beginDay(at)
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
        if (profile) clear(at, named) else beginHistory(at)
    }

    /**
     * The history begins at [at]: the profile was turned off, the history wiped, or a retention chosen. What ran before is
     * not handed over any more, and what runs begins there.
     */
    fun beginHistory(at: Moment) {
        if (profile) return history.forget()
        val now = event(at)
        over.clear()
        beginDay(now)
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
        if (call.now == InCall.YES) for (use in uses.values) if (use.session != null) use.inCall(last.elapsed, now.elapsed)
        if (call.now == InCall.NO) away(maxOf(last.elapsed, callEnded?.plus(NEAR_CALL_MS) ?: last.elapsed), now.elapsed)
        turnDay(last.wall, now.wall, length)
        handOver(now)
        return now
    }

    /** From [from] to [until] no call was up nor had just ended: each use had sound then, or silence. */
    private fun away(from: Long, until: Long) {
        if (from < until) for (use in uses.values) if (use.session != null) (if (use.silenced) use.silent else use.heard).seen(from)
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
     * before midnight to the day that ends there, which is then over: the history hears what runs on. A clock set to another
     * day ends the day held too.
     */
    private fun turnDay(from: Long, until: Long, length: Long) {
        val held = day ?: return
        val zone = clock.zone()
        val today = clock.dayOf(until, zone)
        if (today == held.day) return addToDay(length)
        val midnight = LocalDate.ofEpochDay(held.day + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val before = if (today > held.day) (midnight - from).coerceIn(0, length) else 0
        addToDay(before)
        for (use in uses.values) if (use.session != null) runsOn(use, held.day)
        history.turn(today)
        day = CallDay(today)
        for (use in uses.values) use.session?.let {
            it.counted = false
            countInDay(it)
        }
        addToDay(length - before)
    }

    /** [use] still ran as [over] ended; its apps are asked for once that day is written. */
    private fun runsOn(use: Use, over: Long) {
        val before = use.before
        val asked = use.asked ?: return
        history.running(over, use.kind) { Names(before?.apps ?: Names()).add(asked.kept).inferred() }
    }

    private fun addToDay(length: Long) {
        val held = day ?: return
        history.ran(length)
        val recorded = uses.values.filter { it.session != null }
        if (call.now == InCall.YES) {
            fun ran(kind: SensorKind) = if (recorded.any { it.kind == kind }) length else 0
            day = held.copy(
                microphoneMs = held.microphoneMs + ran(SensorKind.MICROPHONE), cameraMs = held.cameraMs + ran(SensorKind.CAMERA),
            )
        }
        if (length > 0) for (use in recorded) {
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

    /**
     * What the history may be told of [use] begins at [at]. After a call it is the call's for as long as an app that left the
     * screen is a candidate, since the call's own screen then is one, and its name beside a time would tell of the call.
     */
    private fun begin(use: Use, at: Moment, by: Edge) {
        use.begun = at
        use.begunBy = by
        use.startInCall = call.now != InCall.NO || near(callEnded, at.elapsed, Candidates.RECENT_MS)
        use.heard = Away()
        use.silent = Away()
        use.days.clear()
        use.inCalls.clear()
        use.before = null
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
            (if (use.silenced) use.silent else use.heard).seen(at.elapsed)
        }
        // One over in the moment it began is one of the call's too.
        if (call.now == InCall.YES) use.inCall(at.elapsed, at.elapsed)
        over.addLast(use)
        if (over.size > MAX_WAITING) {
            // Not handed over before its time, which might lie beside a call; the shortest, as elsewhere.
            val shortest = over.minBy { (it.ended?.elapsed ?: 0) - ((it.before?.begun ?: it.begun)?.elapsed ?: 0) }
            over.remove(shortest)
            history.leftOut(shortest.days.last().day)
        }
    }

    /**
     * Hands over what ended, once a call that began near its end would have shown, and its apps are told; [all] of it as it
     * stands where nothing more is told.
     */
    private fun handOver(at: Moment, all: Boolean = false) {
        if (!near(callEnded, at.elapsed, Candidates.RECENT_MS)) callEnded = null
        // While the phone rings, whether a call began beside what ended since is not known yet; what ended well before goes, or
        // its place in the file would tell of the ring.
        val open = ringsSince(at.elapsed) ?: at.elapsed
        for (use in over.toList()) {
            // A second more, by when it is told which of those that may follow it were over as another began.
            val soon = near(use.ended?.elapsed, open) || near(use.ended?.elapsed, at.elapsed, NEAR_CALL_MS + OVERLAP_MS)
            if (!all && (soon || use.asked?.keptWaits == true)) continue
            val following = next(use)
            // Whether it goes on is told by the apps of what follows it, which a reading may still have to tell.
            if (!all && following.any { it.asked?.ranked?.basis == Basis.NOT_YET }) continue
            over.remove(use)
            val goesOn = nearest(use, following.filter { mayBeOneApp(use, it) && !(use.beganInCall && anotherGoesOnIn(it)) })
            if (goesOn != null) join(use, goesOn) else hand(use)
        }
    }

    private fun apps(use: Use): Inferred = use.asked?.kept ?: Inferred(Basis.NOT_TOLD)

    private fun mayBeOneApp(use: Use, next: Use) = Candidates.mayBeOneApp(apps(use), apps(next), anyReason = next.startInCall)

    /**
     * Whether [next] may go on from a use that ended and did not begin in a call: then one that did leaves it to that. The call's own
     * recording, which can end some seconds after the call, would else take a recorder's next piece, and the recorder's times would
     * end there: where the call did.
     */
    private fun anotherGoesOnIn(next: Use) = over.any { !it.beganInCall && follows(it, next) && mayBeOneApp(it, next) }

    /**
     * The uses that [use], which ended, may go on in, in the order they began. A recorder that writes its recording in pieces is so
     * one use, and the pieces a call touched are no gap among the others' times.
     */
    private fun next(use: Use): List<Use> = (over + uses.values).filter { follows(use, it) }.sortedBy { it.number }

    /**
     * Whether [next] is of the source or camera of [use], begun no later than [NEAR_CALL_MS] after its end, nor long before it, over
     * no sooner than it, and going on from no other.
     */
    private fun follows(use: Use, next: Use): Boolean {
        val end = use.ended?.elapsed ?: return false
        val begun = next.begun?.elapsed ?: return false
        return next.kind == use.kind && next.source == use.source && next.camera == use.camera && next.session != null && next.before == null &&
            next.number > use.number && begun >= end - OVERLAP_MS && begun <= end + NEAR_CALL_MS && (next.ended?.elapsed ?: Long.MAX_VALUE) >= end
    }

    /**
     * The one of [following] that [use] goes on in: of two that ran at once the one of its own audio session, but never past one
     * that was over as that began, which lies between the two. An audio session's number comes back: with two recordings an app
     * makes by turns, and on Android 11 each time its audio server starts again, so that a short piece has the number of the one
     * before the last; led by it, a recorder would be two uses, and the second, begun in a call, would lose its times.
     */
    private fun nearest(use: Use, following: List<Use>): Use? {
        val same = following.firstOrNull { it.audioSession == use.audioSession } ?: return following.firstOrNull()
        val begun = same.begun?.elapsed ?: return same
        return following.firstOrNull { it.number < same.number && (it.ended?.elapsed ?: Long.MAX_VALUE) <= begun + OVERLAP_MS } ?: same
    }

    /** [use] goes on in [next], which is from here on both. */
    private fun join(use: Use, next: Use) {
        // Between the two the day ended: the use ran on.
        val ended = use.days.last().day
        val today = day?.day
        if (today != null && ended != (next.days.firstOrNull()?.day ?: today)) runsOn(use, ended)
        next.before = Whole(use)
    }

    private fun hand(use: Use) {
        val end = use.ended ?: return
        val whole = Whole(use)
        val times = SensorUse.Times(whole.begun, whole.begunBy, end, use.endedBy).takeIf { !whole.startInCall && !use.endInCall }
        val ran = whole.days.sumOf { it.outsideMs + it.maybeMs }
        val silenced = whole.days.sumOf { it.silencedMs }
        val silence = when {
            use.kind == SensorKind.CAMERA -> null
            // With its times, only what held away from any call: more would tell of the call.
            times != null -> silence(some = whole.silent, all = !whole.heard)
            else -> silence(some = silenced > 0, all = silenced >= ran)
        }
        history.use(
            SensorUse(
                use.kind, use.source, use.camera, (if (times != null) whole.away else whole.apps).inferred(), silence, times,
                whole.startInCall, use.endInCall, use.days.last().day,
                if (times == null) whole.days else emptyList(), if (times == null) whole.inCalls else emptyList(),
            ),
        )
    }

    private fun silence(some: Boolean, all: Boolean) = when {
        !some -> SensorUse.Silence.NEVER
        all -> SensorUse.Silence.THROUGHOUT
        else -> SensorUse.Silence.PARTLY
    }

    private fun end(session: Session, at: Moment, by: Edge) {
        session.end = at
        session.endedBy = by
        session.stretches.end(at.wall)
    }

    /**
     * Two recordings at once, one given sound and the other silence: each keeps which of the two it was, the first time, and
     * for the history the first time away from any call.
     */
    private fun contest(at: Moment) {
        val recordings = uses.values.filter { it.session != null && it.kind == SensorKind.MICROPHONE }
        if (recordings.all { it.silenced } || recordings.none { it.silenced }) return
        val beside = call.now != InCall.NO || near(callEnded, at.elapsed)
        for (use in recordings) {
            val asked = use.session?.asked ?: continue
            if (asked.first != null && (beside || asked.away != null)) continue
            val apart = Apart(Contest(at.wall, at.elapsed, at.interactive, use.silenced))
            if (asked.first == null) asked.first = apart
            if (!beside && asked.away == null) asked.away = apart
        }
    }

    /** The questions of the sessions held, and of what waits to be handed over. */
    private fun asked(): List<Asked> = (sessions.map { it.asked } + over.mapNotNull { it.asked }).toSet().toList()

    /**
     * Answers, by [infer], every question whose moments a reading of the usage events up to [until] tells of
     * ([Candidates.SETTLE_MS] after them), each of its moments apart; one asked while nothing was known is answered by the
     * first reading that knows. [infer] asks Android, so [locked] runs it outside the lock that guards this log.
     */
    fun answer(until: Long, locked: (() -> Unit) -> Unit = { it() }, infer: (Question) -> Answer) {
        fun told(wall: Long) = wall + Candidates.SETTLE_MS <= until
        val waiting = ArrayList<Triple<Asked, List<Apart>, Question>>()
        locked {
            for (asked in asked()) {
                val known = asked.ranked.basis == Basis.EVENTS
                val aparts = asked.aparts().filter { asked.open(it) && told(it.contest.wall) }
                if (if (known) aparts.isEmpty() else !told(asked.wall)) continue
                waiting += Triple(asked, aparts, Question(asked.kind, asked.wall, asked.at.interactive, asked.named, asked.ranked, aparts.map { it.contest }))
            }
        }
        val answers = waiting.map { (_, _, question) -> infer(question) }
        locked {
            waiting.forEachIndexed { i, (asked, aparts, _) ->
                // Of those told apart while nothing was known, the ones not answered now wait for the next reading.
                if (asked.ranked.basis != Basis.EVENTS) asked.aparts().forEach { it.settled = false }
                asked.ranked = answers[i].ranked
                aparts.forEachIndexed { j, apart ->
                    apart.favoured = answers[i].favoured[j]
                    apart.settled = true
                }
            }
        }
    }

    /** Nothing is known of the apps, and [why]: the questions that wait say so. */
    fun unknown(why: Basis) {
        for (asked in asked()) {
            if (asked.ranked.basis != Basis.EVENTS) asked.ranked = Inferred(why)
            asked.aparts().forEach { it.settled = true }
        }
    }

    /** Up to when a reading must tell for the next question to be answered; null when none waits for one. */
    fun nextQuestion(): Long? = asked().flatMap { it.waits() }.minOrNull()?.plus(Candidates.SETTLE_MS)

    /** The oldest moment a question still waits for, which the timeline keeps the apps of. */
    fun oldestQuestion(): Long? = asked().flatMap { it.open() }.minOrNull()

    /**
     * The wall clock was set, ahead or back, and reads [now]: the moments the questions wait for are told by it from here
     * on, as the events will be, by the time gone by since each.
     */
    fun clockSet(now: Moment) {
        fun moved(elapsed: Long) = now.wall - (now.elapsed - elapsed)
        for (asked in asked()) {
            if (asked.open().isEmpty()) continue
            asked.wall = moved(asked.at.elapsed)
            asked.aparts().forEach { it.contest = it.contest.copy(wall = moved(it.contest.elapsed)) }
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

        /** The most uses that wait to be handed over; of more the shortest are left out. */
        const val MAX_WAITING = 512

        /**
         * How near a call's beginning or end an edge of a recording is taken for the call's, so that its time does not date
         * the call. Not measured: ten seconds are several times what an app takes to follow the phone's state, and are BH2's
         * to set once a recorder of the project's has been measured beside real calls (ADR 0060, decision 8).
         */
        const val NEAR_CALL_MS = 10_000L

        /**
         * How long before a recording's end the next may begin and still go on from it: a recorder may open its next piece
         * before it closes the last. Not measured.
         */
        private const val OVERLAP_MS = 1_000L

        /**
         * How long a ring may be of the call that follows it: any app can set its mode, so one that holds it on puts no more than
         * this off. Not measured: longer than a phone rings before its voice mail answers, as far as the project knows.
         */
        const val RING_MS = 120_000L

        /** Whether [edge] is within [ms] before [of], or after it. */
        private fun near(edge: Long?, of: Long, ms: Long = NEAR_CALL_MS) = edge != null && of - edge <= ms
    }
}
