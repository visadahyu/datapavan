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
 * - **Which app** is asked once for each ([Question]), at its start: the app that records is the same throughout.
 * - **Whose it was, by Android's own record,** with the optional mode on ([Namings]): beside that list, never in it.
 * - **For "Now"** ([snapshot]): the uses of the last day, a call's among them, at most [MAX_SESSIONS] ([HeldUse], [HeldUses]).
 *   Pieces that follow each other at once are one use, joined by the history's own functions as they stand ([chains]), then for
 *   good as the history settles them ([handOver]); under the profile likewise, though nothing is handed over there. An edge is a
 *   phone call's by [Called]'s rule, and an hour after the call [forgetCall] takes from memory what would date it.
 * - **For the history** ([SensorHistory]): each recording and camera's use, whole, once it is over and its apps are told
 *   ([SensorUse], which has no time where an edge is a call's, and otherwise nothing that a call changed), several of one app
 *   that follow each other at once as one ([next]); and how long the log ran each day, and what ran on as the day ended. They
 *   come at the first event after, so whoever writes the history calls [event] before a write.
 * - **While the screen was off:** for "Now" the last such time to the minute, a call's apart until its early end ([ScreenOffUse]). For what
 *   shows outside the app, as the phone is unlocked and by no other time ([unlocked]): how long the uses ran that no call began or cut
 *   ([ScreenOffLine], [RanTogether]), and how many there are to look at ([events]). Whether a call was is told by neither.
 * - **Every length** is added up at each event from the one before, by the time since the phone started, so a sleep counts,
 *   a clock set meanwhile does not, and no timer runs; and every age goes by that time too, for the events and for each look at
 *   the page ([event]).
 * - **Under ADR 0047's profile** ([profile]) a session begun while the screen is off is not recorded, no time while it is
 *   off is added up, no day's count is kept and nothing is handed over. [clear] forgets everything at each screen-off and
 *   screen-on: what is still in use then shows again from that moment, as this session's, its app asked for anew.
 */
internal class SensorLog(
    private val clock: LogClock = LogClock.Phone,
    toldEveryMode: Boolean = true,
    private val history: SensorHistory = SensorHistory(clock),
    private val pieces: Pieces? = null,
    /** Names the apps from Android's own record, with the optional mode on. */
    private val namings: Namings = Namings(sdk = 0, user = 0),
) {
    /** One client of Android's list of recordings, which names no app (`AudioRecordingConfiguration`). */
    data class Recording(val audioSession: Int, val source: Int, val silenced: Boolean)

    /** A recording or a camera in use, recorded in the log ([held]) or not. */
    private class Use(val kind: SensorKind, val source: Int?, val audioSession: Int?, val camera: String?, var silenced: Boolean) {
        /** Its number since the log began or was last cleared, once it is recorded. */
        var number = 0L

        /** What "Now" holds of it, and of those it goes on from; null where it is not recorded. */
        var held: HeldUse? = null

        /** What Android's record tells of it; null with the mode off as it began. */
        var naming: Naming? = null

        /** The piece of it that runs, where one hears it ([Pieces]). */
        var piece: Session? = null

        /** Whether another began that may go on from it, once it is over. */
        var followed = false

        /** Whether the present window with the screen off counted it already, and the day's count of calls its present side of a call. */
        var counted = false
        var countedInDay = false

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

    /** A piece of [use], for who hears it. */
    private class Session(val number: Long, val use: Use, val start: Moment, val startedBy: Edge, var inCall: InCall, val asked: Asked) {
        var end: Moment? = null
        var endedBy: Edge? = null
        val stretches = Stretches()

        fun shown() = SensorSession(
            number, use.number, use.kind, use.source, use.audioSession, use.camera, start, startedBy, end, endedBy, inCall,
            stretches.list.toList(), stretches.dropped, asked.shown,
        )
    }

    /** What is in use now, by its key, in the order it came; and what ended and is not handed over yet. */
    private val uses = LinkedHashMap<String, Use>()
    private val over = ArrayDeque<Use>()
    private var number = 0L
    private var useNumber = 0L

    /** For "Now": what is over for good; since when, by the time since the phone started; and what changes the view, counted. */
    private val view = HeldUses()
    private var since = 0L
    private var turns = Long.MAX_VALUE

    /** Rises with each change of what [snapshot] would show, so that a page asks for a copy only then ([SensorWatch.look]). */
    var changes = 0L
        private set

    /** How many times a call's hour ended ([forgetCall]), or that of what "Now" tells to the minute ([exactUntil]): a copy of before is not to be shown on. */
    var forgotten = 0
        private set

    /** The last event's moment, up to which the time in use is added up; and the last [clear]'s. */
    private var told: Moment? = null
    private var cleared: Moment? = null
    private var off: ScreenOffUse? = null
    private var day: CallDay? = null

    /**
     * When the last window with the screen off ended, by the time since the phone started; the calls that touched it; and whether
     * one of these is an hour past: then its minutes and its silence would tell how long the call was, and they go; as the
     * screen comes on where the window still runs, since till then nobody sees it.
     */
    private var offUntil: Long? = null
    private val offCalls = HashSet<Called>()
    private var offGone = false

    /** The time with the screen off since the last unlock, by who ran; and what was told of it at that unlock, until the next. */
    private val together = RanTogether()
    var line: ScreenOffLine? = null
        private set

    /**
     * Until when "Now" tells that time to the minute, a call's apart, by the time since the phone started: where it was one stretch, till
     * [EXACT_MS] after it began. No call that touches it is an hour past before; and it goes by that time's age, not by a call's. Null after.
     */
    private var exactUntil: Long? = null

    /** The uses counted for the notice since the log began or was cleared, and how many of them were looked at ([looked]). */
    var events = 0
        private set
    private var seen = 0

    private val call = PhoneCall(toldEveryMode)

    /** Whether the minutes count as a call's now: from its beginning to its early end. */
    private var apart = false

    /** When the last call ended, by the time since the phone started, for as long as an edge may be near it. */
    private var callEnded: Long? = null

    /** The phone's call as "Now" goes by it: the one that is up, or the last, which says no more when it was once its hour is over. */
    private var called: Called? = null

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
        since = at.elapsed
        call.begin(at.mode, at.elapsed)
        followCall(at)
        apart = inCallsMinutes(at)
        if (!profile) {
            beginDay(at)
            if (!at.interactive) {
                offBegins(at)
                together.screen(off = true, at.elapsed)
            }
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
        followCall(now)
        if (after == before) return again(now)
        changes++
        val recorded = uses.values.filter { it.held != null }
        if (before == InCall.NO || after == InCall.NO) {
            if (after == InCall.NO) callEnded = now.elapsed.takeIf { !profile } else callBegan(now)
            for (use in recorded) {
                end(use, now, Edge.CALL)
                open(use, now, Edge.CALL)
            }
        } else {
            for (use in recorded) if (after == InCall.MAYBE) use.piece?.inCall = InCall.MAYBE else countInDay(use)
        }
        again(now)
    }

    /**
     * The call as "Now" goes by it, once more at [now] ([Called]): a new one where the phone's own mode comes and none was up; its
     * early end, which a phone's own mode takes back; and its end by the normal mode.
     */
    private fun followCall(now: Moment) {
        val last = called?.takeIf { it.up(now.elapsed) }
        if (call.now == InCall.NO) {
            last?.ended = now.elapsed
            return
        }
        val one = last ?: if (call.now == InCall.YES || called == null) Called() else return
        one.early = call.overBy(now.elapsed)
        one.left = call.left
        if (one === last) return
        called = one
        // What lies just before it, or since the ring that became it, is the call's too.
        val from = ringsSince(now.elapsed) ?: now.elapsed
        one.from = from
        namings.call(one)
        together.callBegan(now.elapsed - from + NEAR_CALL_MS)
        for (use in uses.values + over) use.held?.let {
            if (near(it.lastBegan, from)) it.begunBeside(one)
            if (near(use.ended?.elapsed, from)) it.endedBeside(one)
            it.callBegan(from)
        }
        if (off != null && (off?.until == null || near(offUntil, from))) offCalls += one
        changes++
    }

    /** The call whose an edge at [at] is, up to [margin] after it. */
    private fun callAt(at: Long, margin: Long = NEAR_CALL_MS): Called? = called?.takeIf { it.touches(at, margin) }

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
        changes++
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
                use.naming?.let { namings.silence(it, now.elapsed, recording.silenced) }
                use.piece?.stretches?.silence(now.wall, recording.silenced)
                changes++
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

    /** The screen came [on] or went off; whether it came on with no lock ([unlocked]). */
    fun screen(at: Moment, on: Boolean): Boolean {
        val now = event(at)
        changes++
        together.screen(off = !on && !profile, now.elapsed)
        if (on) {
            off = off?.let {
                if (it.until != null) return@let it
                offUntil = now.elapsed
                // Where it is told to the minute it began as [together] did: so long ago by the clock as it is now, set meanwhile or not.
                it.copy(from = together.began?.takeIf { together.times == 1 }?.let { began -> now.wall - (now.elapsed - began) } ?: it.from, until = now.wall)
            }
            if (offGone) offForgotten()
        } else if (!profile && (off == null || off?.until != null)) {
            exactUntil = null
            offBegins(now)
            for (use in uses.values) {
                use.counted = false
                count(use)
            }
        }
        return on && !at.locked && unlocked(at)
    }

    /**
     * The phone was unlocked at [at], or its screen came on with no lock: what shows outside the app is worked out here, once, and stands
     * until the next unlock whatever is learned meanwhile, so that no change of it tells of a call. False where the screen was not off since
     * the last unlock: then nothing is new.
     *
     * **It says nothing that the cards of "Now" do not say an hour after a call.** A use counts whole where both its edges are its own, or
     * where it still runs from such a beginning; one that a call cut is not in the line, one that a call began only once it ran for hours
     * ([HeldUse.entersLine]), and either in the number only hours later ([HeldUse.countsFrom]). Where a call may yet begin and make what lies
     * just before it its own, that counts as a call would leave it.
     */
    fun unlocked(at: Moment): Boolean {
        val now = event(at)
        val began = together.began ?: return false
        val open = ringsSince(now.elapsed) ?: now.elapsed
        val chains = chains().map { chain -> chain.map { checkNotNull(it.held) } }
        val counting = java.util.IdentityHashMap<HeldUse, Boolean>()
        val staying = java.util.IdentityHashMap<HeldUse, Boolean>()
        val wholes = chains.map { chain ->
            chain.reduce(HeldUse::goesOnIn).also { whole ->
                val counts = whole.own(open) && whole.whileOff(chain.sumOf(together::openOff))
                for (piece in chain) counting[piece] = counts
                for (piece in chain) staying[piece] = whole.staysInLine(open)
            }
        }
        val last = chains.mapTo(java.util.Collections.newSetFromMap(java.util.IdentityHashMap())) { it.last() }
        fun total(kind: SensorKind) = together.total(kind) { (counting[it.use] == true || staying[it.use] == true) && (it.within || it.use !in last) }
        val entering = (view.held().map { listOf(it) to it } + chains.zip(wholes)).filter { (_, whole) -> whole.entersLine(now.elapsed, began, since, open) }
        // Where the line first has one that a call began it counts for all of the time: for how long of it that ran would tell the call's hour.
        fun used(kind: SensorKind) = if (entering.any { (_, whole) -> whole.kind == kind && whole.sounded }) together.offMs else total(kind).first
        val microphone = used(SensorKind.MICROPHONE)
        val silent = if (entering.any { (_, whole) -> whole.kind == SensorKind.MICROPHONE }) together.offMs - microphone else total(SensorKind.MICROPHONE).second
        line = ScreenOffLine.of(now.elapsed, together.offMs, microphone, used(SensorKind.CAMERA), silent)
        for ((pieces, _) in entering) for (piece in pieces) piece.inLine = true
        count(now, view.held().map { listOf(it) to it } + chains.zip(wholes), counting, open)
        exactUntil = (began + EXACT_MS).takeIf { together.times == 1 && now.elapsed < it }
        together.unlocked()
        changes++
        return true
    }

    /**
     * Counts for the notice, at an unlock, each of [uses], its pieces and the whole of them, that was not counted yet: one of its own
     * ([counting] says so of those that are not over), once; one that a call began or cut once its time has come. The microphone and a camera
     * in use at one moment, counted at one unlock, are one.
     */
    private fun count(now: Moment, uses: List<Pair<List<HeldUse>, HeldUse>>, counting: Map<HeldUse, Boolean>, open: Long) {
        val new = ArrayList<HeldUse>()
        for ((pieces, use) in uses.sortedBy { (_, use) -> use.start.at?.elapsed ?: Long.MAX_VALUE }) {
            if (use.counted) continue
            val own = counting[pieces.first()] ?: (use.own(open) && use.whileOff())
            val later = use.countsFrom(since)?.let { now.elapsed >= it } == true && !use.besideCall(now.elapsed) && use.whileOff()
            if (!own && !later) {
                pieces.last().passedOver(now.elapsed, since)
                continue
            }
            if (!own || new.none { it.kind != use.kind && it.meets(use) }) events++
            if (own) new += use
            for (one in pieces) one.counted = true
        }
    }

    /** "Now" showed how many there were to look at, up to the [upTo]th. */
    fun looked(upTo: Int) {
        seen = maxOf(seen, minOf(upTo, events))
    }

    /** How many there are to look at since then. */
    val new: Int get() = events - seen

    private fun offBegins(at: Moment) {
        offForgotten()
        off = ScreenOffUse(from = at.wall)
        callAt(at.elapsed)?.let(offCalls::add)
    }

    private fun offForgotten() {
        off = null
        offUntil = null
        offCalls.clear()
        offGone = false
    }

    /**
     * Forgets everything at [at]: with the live view at each screen-off and screen-on under the profile, and at a wipe.
     * What is in use and may be recorded shows again from now, its app asked for from now, with [named] read now.
     */
    fun clear(at: Moment, named: Named) {
        told = at
        cleared = at
        since = at.elapsed
        turns = Long.MAX_VALUE
        view.clear()
        namings.clear()
        pieces?.cleared()
        over.clear()
        number = 0
        useNumber = 0
        changes++
        callEnded = null
        called = null
        followCall(at)
        apart = inCallsMinutes(at)
        offForgotten()
        together.clear()
        line = null
        exactUntil = null
        events = 0
        seen = 0
        if (!profile && !at.interactive) {
            offBegins(at)
            together.screen(off = true, at.elapsed)
        }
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
        // What is over under the profile is settled under it: none of it is the history's.
        event(at)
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
        // For "Now" nothing begins anew: what is over goes on as it would have.
        for (chain in chains()) {
            val last = chain.last()
            chain.dropLast(1).forEachIndexed { i, use -> goOn(use, chain[i + 1]) }
            if (last !in uses.values) keep(last, now)
        }
        over.clear()
        beginDay(now)
        for (use in uses.values) if (use.held != null) {
            begin(use, now, Edge.LOG)
            use.countedInDay = false
            countInDay(use)
        }
    }

    /** Something else of what a screen shows changed. */
    fun changed() {
        changes++
    }

    /** The log up to [at], for the screens. */
    fun snapshot(at: Moment): SensorSnapshot {
        val now = event(at)
        val live = chains().map { chain -> chain.map { checkNotNull(it.held) }.reduce(HeldUse::goesOnIn) to chain.last().silenced }
        val (uses, beside, dropped) = view.seen(now, since, live)
        turns = view.turns(now.elapsed, since, live.map { it.first })
        fun inUse(kind: SensorKind): SensorSnapshot.InUse {
            val all = this.uses.values.filter { it.held != null && it.kind == kind }
            return if (all.isEmpty()) SensorSnapshot.InUse.NO else if (all.all { it.silenced }) SensorSnapshot.InUse.SILENCED else SensorSnapshot.InUse.YES
        }
        return SensorSnapshot(
            now.wall, now.wall - (now.elapsed - since), now.elapsed - since, inUse(SensorKind.MICROPHONE), inUse(SensorKind.CAMERA),
            uses, beside, dropped, off, day, went = view.went(), forgotten = forgotten,
            line = line, exact = exactUntil != null, events = events, seen = seen,
        )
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
        followCall(now)
        runOn(last.elapsed, now.elapsed)
        if (namings.settle(now)) answered()
        val early = if (apart) call.overBy(now.elapsed) else null
        if (early == null) {
            whileOff(length)
        } else {
            val inCall = (early - last.elapsed).coerceIn(0, length)
            whileOff(inCall)
            again(now)
            whileOff(length - inCall)
        }
        if (call.now == InCall.YES) for (use in uses.values) if (use.held != null) use.inCall(last.elapsed, now.elapsed)
        if (call.now == InCall.NO) away(maxOf(last.elapsed, callEnded?.plus(NEAR_CALL_MS) ?: last.elapsed), now.elapsed)
        turnDay(last.wall, now.wall, length)
        handOver(now)
        forgetCall(now)
        if (exactUntil?.let { now.elapsed >= it } == true) {
            exactUntil = null
            changes++
            forgotten++
        }
        if (view.expire(now.elapsed) || now.elapsed >= turns) {
            turns = Long.MAX_VALUE
            changes++
        }
        return now
    }

    /** What runs did so from [from] to [until], for "Now": in the call as far as it goes ([Called]), else outside any, and away from it once its margin is over. */
    private fun runOn(from: Long, until: Long) {
        val one = called
        val inCall = if (one == null || one.ended != null) from else (one.limit ?: until).coerceIn(from, until)
        val margin = one?.ended?.plus(NEAR_CALL_MS)
        val away = maxOf(inCall, minOf(margin ?: from, one?.limit ?: Long.MAX_VALUE))
        val told = one?.takeUnless { it.forgotten(until) }
        val open = ringsSince(until) ?: until
        for (use in uses.values) use.held?.let {
            if (inCall > from) it.ran(inCall - from, told, call.now, use.silenced)
            if (until > inCall) it.ran(until - inCall, null, InCall.NO, use.silenced)
            if (until > away) it.away(away, use.silenced)
            it.settledBy(open)
        }
        val beside = minOf(away, until)
        if (beside > from) together.besideCall(beside - from)
        ranTogether(maxOf(beside, from), until)
        together.settled(until - open + NEAR_CALL_MS)
    }

    /** What ran at once from [from] to [until], away from any call as far as is known, for [together]. */
    private fun ranTogether(from: Long, until: Long) {
        val running = uses.values.mapNotNull { use -> use.held?.let { Ran(it, use.silenced) } }
        fun pauseEnds(use: Use) = checkNotNull(use.ended).elapsed + NEAR_CALL_MS
        var at = from
        while (at < until) {
            // Another piece may go on from one that is just over: then the pause between is the use's as well.
            val pausing = over.filter { !it.followed && it.held != null && pauseEnds(it) > at }
            val to = minOf(until, pausing.minOfOrNull(::pauseEnds) ?: until)
            together.ran(to - at, (running + pausing.map { Ran(checkNotNull(it.held), it.silenced, paused = true) }).toSet())
            at = to
        }
    }

    /**
     * An hour after a call ([Called.forgotten]) "Now" forgets it, in memory and not only on the screen: what it touched keeps the
     * edges that are not the call's, and what an app did as a piece of it began in the call is told no more ([HeldUse.forget]);
     * the line of a window with the screen off that it touched goes whole. What the sealed history still has to write of it stays
     * in that ([SensorHistory]).
     */
    private fun forgetCall(now: Moment) {
        val gone = { one: Called -> one.forgotten(now.elapsed) }
        var any = view.forget(now.elapsed, since, (uses.values + over).mapNotNull { it.held }, gone)
        if (offCalls.any(gone)) {
            any = true
            offCalls.clear()
            if (off?.until == null) offGone = true else offForgotten()
        }
        namings.forget(now.wall - now.elapsed, gone)
        if (any) together.forgetCall()
        called?.takeIf(gone)?.let {
            it.forget()
            call.forget()
        }
        if (any) {
            changes++
            forgotten++
        }
    }

    /** From [from] to [until] no call was up nor had just ended: each use had sound then, or silence. */
    private fun away(from: Long, until: Long) {
        if (from < until) for (use in uses.values) if (use.held != null) (if (use.silenced) use.silent else use.heard).seen(from)
    }

    /** [length] more milliseconds of the screen off, if it is. */
    private fun whileOff(length: Long) {
        val now = off?.takeIf { it.until == null } ?: return
        val recordings = uses.values.filter { it.held != null && it.kind == SensorKind.MICROPHONE }
        val heard = if (recordings.any { !it.silenced }) length else 0
        val silenced = if (recordings.isNotEmpty() && heard == 0L) length else 0
        val camera = if (uses.values.any { it.held != null && it.kind == SensorKind.CAMERA }) length else 0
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
        for (use in uses.values) if (use.held != null) runsOn(use, held.day)
        history.turn(today)
        day = CallDay(today)
        for (use in uses.values) if (use.held != null) {
            use.countedInDay = false
            countInDay(use)
        }
        addToDay(length - before)
    }

    /** [use] still ran as [over] ended; its apps are asked for once that day is written. */
    private fun runsOn(use: Use, over: Long) {
        val before = use.before
        val asked = use.asked ?: return
        history.running(over, use.kind, use.held?.recordedAlone(use.beganInCall)) { Names(before?.apps ?: Names()).add(asked.kept).inferred() }
    }

    private fun addToDay(length: Long) {
        val held = day ?: return
        history.ran(length)
        val recorded = uses.values.filter { it.held != null }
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

    /** One more in the day's count of what runs under the phone's own call mode, once for each use, call and day. */
    private fun countInDay(use: Use) {
        val held = day ?: return
        if (call.now != InCall.YES || use.countedInDay) return
        use.countedInDay = true
        day = if (use.kind == SensorKind.MICROPHONE) held.copy(recordings = held.recordings + 1) else held.copy(cameras = held.cameras + 1)
    }

    private fun start(key: String, use: Use, at: Moment, named: Named, already: Boolean) {
        uses[key] = use
        record(use, at, if (already || at === cleared) Edge.LOG else Edge.SENSOR, named)
        for (one in over) if (follows(one, use, emptyMap())) one.followed = true
    }

    /** Begins to record [use] at [at]: under the profile nothing is while the screen is off (ADR 0060, decision 5). */
    private fun record(use: Use, at: Moment, by: Edge, named: Named) {
        if (profile && !at.interactive) return
        use.number = ++useNumber
        val asked = Asked(use.kind, at, named)
        use.asked = asked
        begin(use, at, by)
        val beside = callAt(at.elapsed, Candidates.RECENT_MS)
        use.naming = if (named.record) namings.began(use.kind, use.source, use.number, at, use.silenced, already = by == Edge.LOG) else null
        use.held = HeldUse(use.number, use.kind, use.source, use.camera, at, by, beside, asked, use.naming).also {
            if (beside != null && beside.up(at.elapsed)) it.runs(beside, call.now)
        }
        open(use, at, by)
        changes++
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

    /** A side of [use] begins, of an edge of a call or the first. */
    private fun open(use: Use, at: Moment, by: Edge) {
        number++
        if (pieces != null) {
            val piece = Session(number, use, at, by, call.now, checkNotNull(use.asked))
            if (use.kind == SensorKind.MICROPHONE) piece.stretches.silence(at.wall, use.silenced)
            use.piece = piece
            pieces.began(piece::shown)
        }
        use.countedInDay = false
        countInDay(use)
        count(use)
    }

    /** One more in use while the screen is off with no call's minutes running, once for each use in each such window. */
    private fun count(use: Use) {
        val now = off ?: return
        if (now.until != null || use.counted || use.held == null || apart) return
        use.counted = true
        off = now.copy(events = now.events + 1)
    }

    private fun finish(key: String, at: Moment, by: Edge) {
        val use = uses.remove(key) ?: return
        val mine = use.held ?: return
        end(use, at, by)
        mine.end.at = at
        mine.end.by = by
        mine.end.call = callAt(at.elapsed)
        use.naming?.let {
            it.endedInCall = mine.end.call != null
            namings.ended(it, at.elapsed)
        }
        changes++
        use.ended = at
        use.endedBy = by
        use.endInCall = call.now != InCall.NO || near(callEnded, at.elapsed)
        if (use.days.isEmpty()) {
            // Over in the moment it began.
            use.days += UseDay(clock.dayOf(at.wall))
            (if (use.silenced) use.silent else use.heard).seen(at.elapsed)
            if (mine.end.call == null) mine.away(at.elapsed, use.silenced)
        }
        // One over in the moment it began is one of the call's too.
        if (call.now == InCall.YES) use.inCall(at.elapsed, at.elapsed)
        over.addLast(use)
        if (over.size > MAX_WAITING) {
            // Not handed over before its time, which might lie beside a call; the shortest, as elsewhere.
            val shortest = over.minBy { (it.ended?.elapsed ?: 0) - ((it.before?.begun ?: it.begun)?.elapsed ?: 0) }
            over.remove(shortest)
            keep(shortest, at)
            if (!profile) history.leftOut(shortest.days.last().day)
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
            val goesOn = goesOn(use, following, over)
            if (goesOn != null) {
                join(use, goesOn)
                goOn(use, goesOn)
            } else {
                if (!profile) hand(use)
                keep(use, at)
            }
        }
    }

    /**
     * What waits to be handed over and what runs, as they go on in each other by what is known now, for "Now": by the functions that
     * [handOver] settles it with, so that the two agree once it has. While the apps of either are not told it may be one app's, and
     * the answer can part them.
     */
    private fun chains(): List<List<Use>> {
        val from = HashMap<Use, Use>()
        val waiting = over.toMutableList()
        for (use in over) {
            waiting.remove(use)
            goesOn(use, next(use, from), waiting, from)?.let { from[it] = use }
        }
        val gone = from.values.toSet()
        return (over + uses.values.filter { it.held != null }).filter { it !in gone }.map { last -> generateSequence(last) { from[it] }.toList().asReversed() }
    }

    /** The one of [following] that [use] goes on in, if any; [waiting], the others that are over; [from], what goes on already as it stands. */
    private fun goesOn(use: Use, following: List<Use>, waiting: Collection<Use>, from: Map<Use, Use> = emptyMap()): Use? {
        val began = beganInCall(generateSequence(use) { from[it] }.last())
        return nearest(use, following.filter { mayBeOneApp(use, it) && !(began && anotherGoesOnIn(it, waiting, from)) })
    }

    /** "Now" holds [use] and [next], which it goes on in, as one. */
    private fun goOn(use: Use, next: Use) {
        val (one, other) = (use.held ?: return) to (next.held ?: return)
        one.settle()
        val both = one.goesOnIn(other)
        next.held = both
        together.goesOn(one, other, both)
    }

    /** "Now" holds [use], which is over and goes on in no other: whether it counts outside the app is known then. */
    private fun keep(use: Use, at: Moment) = use.held?.let {
        together.over(it, counts = it.own(Long.MAX_VALUE) && it.whileOff() || it.staysInLine(Long.MAX_VALUE))
        view.add(it, at.elapsed)
    }

    private fun apps(use: Use): Inferred = use.asked?.kept ?: Inferred(Basis.NOT_TOLD)

    /** Whether it began in a call or near one, as the history goes by it; under the profile, which keeps no call's end for that, as "Now" does. */
    private fun beganInCall(use: Use) = use.beganInCall || profile && use.held?.start?.call != null

    private fun mayBeOneApp(use: Use, next: Use) =
        Candidates.mayBeOneApp(apps(use), apps(next), anyReason = next.startInCall || profile && next.held?.begunBeside() == true)

    /**
     * Whether [next] may go on from a use that ended and did not begin in a call: then one that did leaves it to that. The call's own
     * recording, which can end some seconds after the call, would else take a recorder's next piece, and the recorder's times would
     * end there: where the call did.
     */
    private fun anotherGoesOnIn(next: Use, waiting: Collection<Use>, from: Map<Use, Use>) =
        waiting.any { !beganInCall(it) && follows(it, next, from) && mayBeOneApp(it, next) }

    /**
     * The uses that [use], which ended, may go on in, in the order they began. A recorder that writes its recording in pieces is so
     * one use, and the pieces a call touched are no gap among the others' times.
     */
    private fun next(use: Use, from: Map<Use, Use> = emptyMap()): List<Use> = (over + uses.values).filter { follows(use, it, from) }.sortedBy { it.number }

    /**
     * Whether [next] is of the source or camera of [use], begun no later than [NEAR_CALL_MS] after its end, nor long before it, over
     * no sooner than it, and going on from no other.
     */
    private fun follows(use: Use, next: Use, from: Map<Use, Use>): Boolean {
        val end = use.ended?.elapsed ?: return false
        val begun = next.begun?.elapsed ?: return false
        return next.kind == use.kind && next.source == use.source && next.camera == use.camera && next.held != null && next.before == null && next !in from &&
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
                use.held?.recordedAlone(edge = times == null),
            ),
        )
    }

    private fun silence(some: Boolean, all: Boolean) = when {
        !some -> SensorUse.Silence.NEVER
        all -> SensorUse.Silence.THROUGHOUT
        else -> SensorUse.Silence.PARTLY
    }

    /** The side of [use] that runs ends, at an edge of a call or its own. */
    private fun end(use: Use, at: Moment, by: Edge) {
        val piece = use.piece ?: return
        piece.end = at
        piece.endedBy = by
        piece.stretches.end(at.wall)
        use.piece = null
    }

    /**
     * Two recordings at once, one given sound and the other silence: each keeps which of the two it was, the first time, and
     * for the history the first time away from any call.
     */
    private fun contest(at: Moment) {
        val recordings = uses.values.filter { it.held != null && it.kind == SensorKind.MICROPHONE }
        if (recordings.all { it.silenced } || recordings.none { it.silenced }) return
        val beside = call.now != InCall.NO || near(callEnded, at.elapsed) || callAt(at.elapsed) != null
        for (use in recordings) {
            val asked = use.asked ?: continue
            if (asked.first != null && (beside || asked.away != null)) continue
            val apart = Apart(Contest(at.wall, at.elapsed, at.interactive, use.silenced))
            if (asked.first == null) asked.first = apart
            if (!beside && asked.away == null) asked.away = apart
        }
    }

    /** The questions of what runs, of what waits to be handed over, and of the uses held. */
    private fun asked(): List<Asked> {
        val live = uses.values + over
        return (view.asked() + live.flatMap { it.held?.asked().orEmpty() } + live.mapNotNull { it.asked }).distinct()
    }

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
                waiting += Triple(asked, aparts, Question(asked.kind, asked.wall, asked.interactive, asked.named, asked.ranked, aparts.map { it.contest }))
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
            if (waiting.isNotEmpty()) answered()
        }
    }

    /** Answers came. */
    private fun answered() {
        view.settle()
        changes++
    }

    /** Nothing is known of the apps, and [why]: the questions that wait say so. */
    fun unknown(why: Basis) {
        for (asked in asked()) {
            if (asked.ranked.basis != Basis.EVENTS) asked.ranked = Inferred(why)
            asked.aparts().forEach { it.settled = true }
        }
        answered()
    }

    /** Up to when a reading must tell for the next question to be answered; null when none waits for one. */
    fun nextQuestion(): Long? = asked().flatMap { it.waits() }.minOrNull()?.plus(Candidates.SETTLE_MS)

    /** What is to be asked of Android's record now, and when the log is to be woken for it though nothing happens ([Namings]). */
    fun recordAsks(): List<Namings.Ask> = namings.asks()

    fun recordNext(): Long? = namings.next()

    /** What came of [ask], by [at]. */
    fun recorded(at: Moment, ask: Namings.Ask, read: RecordRead) {
        val now = event(at)
        namings.answered(ask, read, now.elapsed)
        if (read == RecordRead.Off) answered()
    }

    /** The oldest moment a question still waits for, which the timeline keeps the apps of. */
    fun oldestQuestion(): Long? = asked().flatMap { it.open() }.minOrNull()

    /**
     * The wall clock was set, ahead or back, and reads [now]: the moments the questions wait for are told by it from here
     * on, as the events will be, by the time gone by since each.
     */
    fun clockSet(now: Moment) {
        changes++
        fun moved(elapsed: Long) = now.wall - (now.elapsed - elapsed)
        for (asked in asked()) {
            if (asked.open().isEmpty()) continue
            asked.wall = moved(asked.elapsed)
            asked.aparts().forEach { it.contest = it.contest.copy(wall = moved(it.contest.elapsed)) }
        }
    }

    companion object {
        /**
         * The most uses held for "Now" once they are over. A full log of them took 0.3 MB of a JVM's heap with six candidates and one
         * change of silence each, and 1.1 MB with the most candidates each, of the network part's 36 MB (docs/network-memory.md).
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

        /**
         * How long after its beginning "Now" tells a time with the screen off to the minute. A call that touches it was over ten minutes before that
         * beginning at the earliest, where an app held its mode on ([Called.LATE_MS]): so no call's hour ends sooner, and nothing goes by it.
         */
        const val EXACT_MS = Called.HOUR_MS - Called.LATE_MS

        /** Whether [edge] is within [ms] before [of], or after it. */
        fun near(edge: Long?, of: Long, ms: Long = NEAR_CALL_MS) = edge != null && of - edge <= ms
    }
}
