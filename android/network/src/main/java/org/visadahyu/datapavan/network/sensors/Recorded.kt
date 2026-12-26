package org.visadahyu.datapavan.network.sensors

import org.visadahyu.datapavan.record.RecordedAccess

/**
 * What Android's own record tells of whose a use was (ADR 0060, decision 4), with the optional mode on; no such answer where the
 * record was not read. The log's own list of apps never changes for it.
 */
data class Recorded(val answer: Answer, val apps: List<String> = emptyList()) {
    enum class Answer {
        /** The record leaves this one app possible, and shows its use. */
        ONE,

        /** This one app for a part of the use; for the rest the record does not settle it. */
        PART,

        /** It leaves these. */
        SEVERAL,

        /** This app used it then, but two recordings had sound at once, or two cameras were in use, and the record does not say which was whose. */
        BESIDE,

        /** Android 12 and later: the recording had no sound at all, and the record holds only those that have. */
        SILENT,

        /** Whatever the cause: it is never told which, since one of them is an app of the phone's other user, or a hidden space's. */
        UNSETTLED,
    }

    /**
     * What is told of two pieces of one use together, in whatever order they are put: one app in all of them is that app, one in some is it
     * for a part, and two apps are several. A piece that had no sound at all says nothing beside another: the words of one app are of all of the use
     * that had sound, before a phone call's hour is over as after it.
     */
    fun and(other: Recorded): Recorded {
        if (other == SILENT) return this
        if (this == SILENT) return other
        val apps = (apps + other.apps).distinct().sorted()
        val both = setOf(answer, other.answer)
        return when {
            apps.size > 1 -> Recorded(Answer.SEVERAL, apps)
            apps.isEmpty() -> UNSETTLED
            both == setOf(Answer.ONE) -> this
            Answer.ONE in both || Answer.PART in both -> Recorded(Answer.PART, apps)
            else -> Recorded(Answer.BESIDE, apps)
        }
    }

    companion object {
        val UNSETTLED = Recorded(Answer.UNSETTLED)
        val SILENT = Recorded(Answer.SILENT)
    }
}

/** The answers of a use's pieces, folded one by one, so that a recorder of ten thousand pieces holds no more than one of two. */
internal class Answers {
    private var read: Recorded? = null

    /** A piece was not read, the mode being off then. */
    private var off = false

    fun add(answer: Recorded?) {
        if (answer == null) off = true else read = read?.and(answer) ?: answer
    }

    fun add(other: Answers) {
        other.read?.let(::add)
        off = off || other.off
    }

    /** Null where the record was not read for any. */
    val whole: Recorded? get() = read?.let { if (off) it.and(Recorded.UNSETTLED) else it }
}

/** What came of asking for the record. */
internal sealed interface RecordRead {
    /** The mode is off: the permission is not held, nobody said yes in the app, or this phone does not give the record. */
    data object Off : RecordRead

    /** No answer, this time. */
    data object Failed : RecordRead
}


/** One reading of the record, and when it was taken: by the wall clock, and by the time since the phone started. */
internal class Reading(val accesses: List<RecordedAccess>, private val wall: Long, val elapsed: Long) : RecordRead {
    /** What the wall clock, as it was set at the reading, read at [at] by the time since the phone started. */
    fun wall(at: Long) = wall - (elapsed - at)

    /** The time since the phone started of what the record has at [wall]. */
    fun since(at: Long) = elapsed - (wall - at)
}

/** When one of the phone's calls was, its ring and the seconds beside it included, by the time since the phone started; [until] null while it is up. */
internal class CallSpan(val from: Long, val until: Long?) {
    operator fun contains(at: Long) = at >= from && (until == null || at <= until)
}

/**
 * Which recordings had sound and which cameras were in use, by the time since the phone started, for whether another was beside a use.
 * Held as far back as a use that is not told yet needs it ([forget]); of more than [MAX], the oldest of a kind are taken as one that
 * nobody's is, so that a name is given up sooner, never given falsely.
 */
internal class Together {
    private class Ran(val kind: SensorKind, val use: Long, var from: Long, var until: Long?)

    private val ran = ArrayList<Ran>()

    fun began(kind: SensorKind, use: Long, at: Long) {
        if (ran.any { it.use == use && it.kind == kind && it.until == null }) return
        ran += Ran(kind, use, at, null)
        if (ran.size <= MAX) return
        val over = ran.filter { it.until != null }.groupBy { it.kind }.values.maxByOrNull { it.size }?.takeIf { it.size > 1 } ?: return
        val (first, second) = over
        ran.remove(second)
        ran[ran.indexOf(first)] = Ran(first.kind, NOBODY, minOf(first.from, second.from), maxOf(first.until ?: 0, second.until ?: 0))
    }

    fun ended(kind: SensorKind, use: Long, at: Long) {
        ran.lastOrNull { it.use == use && it.kind == kind && it.until == null }?.until = at
    }

    /**
     * Whether another of [kind] than [use] ran at some moment from [from] to [until]; those begun in one of [but] left out. One that ended as this
     * began is none, since Android gives a recording silence and another sound in one word; one that began as this ended is, being in the record by
     * the time that is read.
     */
    fun another(kind: SensorKind, use: Long, from: Long, until: Long, but: List<CallSpan> = emptyList()): Boolean =
        ran.any { it.kind == kind && it.use != use && it.from <= until && (it.until ?: Long.MAX_VALUE) > from && but.none { span -> it.from in span } }

    /** What was over before [before] is needed no more. */
    fun forget(before: Long) {
        ran.removeAll { (it.until ?: Long.MAX_VALUE) < before }
    }

    /** Nor what was over by the end of a call that is to be forgotten: of what began before that, only that it did is kept. */
    fun forget(call: CallSpan) {
        val until = call.until ?: return
        forget(until + 1)
        ran.forEach { if (it.from <= until) it.from = 0 }
    }

    fun clear() = ran.clear()

    val size: Int get() = ran.size

    companion object {
        const val MAX = 128
        private const val NOBODY = Long.MIN_VALUE
    }
}

/**
 * Names the app of one recording or camera from Android's record, only where that leaves no other possible (ADR 0060, decision 4,
 * as amended with BH3's build). Pure: [Namings] tells it of each reading, and asks for the answer [LATE_MS] after it, by when the log
 * knows what else was in use as the record was read.
 *
 * What the record holds, by BH3's spike (docs/spikes/2026-12-bh3-ops-record.md): of each app its last access in each state it was in; from
 * Android 12 a recording's only while Android gives it sound, and a camera's only while it streams; and nothing of Android's own parts.
 * So the record can lack the app that is looked for, or show another beside it, and what it does not settle is said to be so.
 *
 * **On Android 10 the log cannot tell that a recording was alone:** Android's list leaves out one that begins while another runs, for as long as its sound is
 * neither taken nor given back, and with it the app that Android gives the sound, while the list has the one that is silenced. The record has both. So there it
 * is the record alone that shows it: an app is named once the use is over, and only where no other app's access reaches into it ([inTen]).
 *
 * **An answer could tell of a phone call,** whose own recording is "another" one. So it is worked out twice: [now], by all of it, for as
 * long as "Now" tells of the call; and [kept], as if the call had not been, or not at all.
 */
internal class Naming(
    val kind: SensorKind,
    /** A recording's audio source, as Android gives it. */
    private val source: Int?,
    val number: Long,
    /** When it opened, by the time since the phone started; the wall clock less that; and whether Android gave a recording silence then. */
    open: Long,
    val offset: Long,
    silent: Boolean,
    private val sdk: Int,
    /** The phone's user that Datapavan runs for: an app of another counts as possible and is never named. */
    private val user: Int,
    /** Since when the log knows what else ran, and by which clock: from when it began, was cleared, or last found the clock set. */
    private val since: Long = 0,
    /** Whether the clock had been set back by then, and what was before that bears times of now ([Namings]). */
    private val behind: Boolean = false,
) {
    /** An app, by the identity it runs as too: a second copy for another user of the phone has the same name. */
    private data class App(val uid: Int, val name: String)

    /** One access as it stays the same while it is over. */
    private data class Access(val uid: Int, val app: String, val state: Int, val flag: Int, val began: Long, val ended: Long)

    /** A stretch of a recording with sound, or without; and whether each end of it is its own, and not a call's. */
    private class Sound(val from: Long, val until: Long?, val silent: Boolean, val ownFrom: Boolean = true, val ownUntil: Boolean = true) {
        val own: Boolean get() = ownFrom && ownUntil
    }

    var open = open
        private set
    var end: Long? = null
        private set

    /** The stretches of a recording, the last [MOST_SOUNDS]. */
    private val sounds = ArrayList<Sound>().also { if (kind == SensorKind.MICROPHONE) it += Sound(open, null, silent) }

    /** What the record held already as this opened, and that was none of this use's; and whether it was read then. */
    private var past: Set<Access> = emptySet()
    private var before = false

    /**
     * The apps that may have opened it, by the reading as it opened, or as a recording first had sound ([begins]); and the one app that this shows to use
     * it, for where a later reading has only what that app did next.
     */
    private var begins = open
    private var first: Set<App>? = null
    private var opened: Reading? = null
    private var opener: App? = null

    /** The app named while it ran, which stays. */
    private var named: App? = null

    /** Whether the clock was set while it ran: then no time in the record is to be held against the use's own. */
    private var moved = false

    /** The phone's calls it ran in; the one it began in or beside, if any; whether it ended so; and whether one is forgotten that it lay across unnamed. */
    private val calls = ArrayList<Called>(0)
    private var beganIn: Called? = null
    var beganInCall = false
        private set
    var endedInCall = false
    private var veiled = false

    /** The answers, once it is over and [told]: by all that was; as if no call had been; and, of one that began in a call, by its end alone. */
    private var all: Recorded? = null
    private var away: Recorded? = null
    private var byEnd: Recorded? = null
    var told = false
        private set

    /** Whether the record can hold it: from Android 12 a recording of the phone's downlink alone stands under an operation of its own. */
    private val held: Boolean get() = !(kind == SensorKind.MICROPHONE && sdk >= SOUND_ONLY && source == VOICE_DOWNLINK)

    /** Whether a reading at its opening is of use, and one at its end. */
    val asksFirst: Boolean get() = held
    val asksLast: Boolean get() = held && (named == null || beganInCall) && !(sdk >= SOUND_ONLY && kind == SensorKind.MICROPHONE && sounds.all { it.silent })

    /** Whether a reading is of use as a recording that began in silence first has sound: from Android 12 its access begins only then. */
    val asksSound: Boolean get() = held && sdk >= SOUND_ONLY && first == null && waits

    /** Whether it is one of the short uses that are read ([Namings.A_MINUTE]). */
    var paid = false

    /** Whether the answer is still to come and may yet be a name. */
    val waits: Boolean get() = !told && named == null

    /** Whether the record was read for it. */
    val read: Boolean get() = named != null || all != null

    /** From when on it needs to know what else ran, by the time since the phone started; null where it does not. */
    val needs: Long? get() = open.takeIf { waits && it > 0 }

    /** What is told while "Now" tells of the calls, null where the record was not read; and what is once their hour is over, null where nothing is. */
    val now: Recorded? get() = named?.let(::one) ?: all
    val kept: Recorded?
        get() = when {
            beganInCall && endedInCall -> null
            beganInCall -> byEnd
            endedInCall -> named?.let(::one)
            else -> named?.let(::one) ?: away
        }

    /** What is told of it once the calls' hour is over may lack what a call hid: it began in one or was cut by one, or is not settled for one. */
    var touched = false
        get() = field || beganInCall || endedInCall && named == null
        private set

    fun ranIn(call: Called) {
        if (!told && call !in calls) calls += call
    }

    fun beganIn(call: Called) {
        beganInCall = true
        if (!told) beganIn = beganIn ?: call
    }

    /** The wall clock reads [wall] at [elapsed], heard while this ran. */
    fun clock(wall: Long, elapsed: Long) {
        if (moved || kotlin.math.abs(wall - elapsed - offset) <= MOVED_MS) return
        moved = true
        past = emptySet()
    }

    /** Android gives the recording silence from [at] on, or sound. */
    fun silence(at: Long, silent: Boolean) {
        val last = sounds.lastOrNull() ?: return
        sounds[sounds.lastIndex] = Sound(last.from, at, last.silent)
        sounds += Sound(at, null, silent)
        if (sounds.size > MOST_SOUNDS) sounds.removeAt(0)
    }

    fun ended(at: Long) {
        end = at
        val last = sounds.lastOrNull() ?: return
        sounds[sounds.lastIndex] = Sound(last.from, at, last.silent)
    }

    /**
     * The record as this opened, or soon after. An access that is over then, a recording's for more than [LATE_MS] before the opening,
     * is never this use's, whatever time it bears later: so nothing hangs on the clock having been right before. Where the clock is [behind] what it
     * was, one that seems just over may be this use's or one of long ago: then nothing is settled ([before]).
     */
    fun opened(reading: Reading) {
        clock(reading.wall(reading.elapsed), reading.elapsed)
        if (moved) return
        val over = reading.accesses.filter { !it.runs }
        val old = over.filter { kind == SensorKind.CAMERA || it.ended < reading.wall(open) - LATE_MS || ahead(it, reading) }
        past = old.mapTo(HashSet(), ::key)
        before = !behind || old.size == over.size
        sounds.firstOrNull()?.let { began(reading, it) }
    }

    /** The record as a recording first had sound. */
    fun sounded(reading: Reading) {
        clock(reading.wall(reading.elapsed), reading.elapsed)
        if (!moved && first == null) sounds.firstOrNull { !it.silent }?.let { began(reading, it) }
    }

    private fun began(reading: Reading, sound: Sound) {
        if (sound.silent && sdk >= SOUND_ONLY) return
        // On Android 10, where another app may be unlisted, one that is over by then may have lost its own with the app, that was removed.
        if (sdk < WHOLE_LIST && end != null) return
        opened = reading
        begins = sound.from
        first = kept(reading).filter { it.runs || it.ended > reading.wall(begins) - LATE_MS }.mapTo(HashSet(), ::app)
    }

    /**
     * [LATE_MS] after the reading at a recording's opening: names the one app that may have opened it, where its access began with it, goes on as long
     * as it has sound, and no other recording had sound since that access began, up to [now]. So the pieces of a recorder, which follow each other in some
     * hundredths of a second, each have their own access here; at a piece's end the next one's may stand in its place already.
     */
    fun settleOpening(now: Long, together: Together) {
        val reading = opened ?: return
        opened = null
        val one = first?.singleOrNull() ?: return
        // What began so soon after the log, or after the clock was set, may stand beside what it knows nothing of.
        if (moved || !held || !mine(one) || told || begins - since < LATE_MS) return
        // Of an access that was over by the reading this is none, unless its sound was over by then too.
        val over = sounds.firstOrNull { it.from == begins }?.until?.let(reading::wall)
        val began = kept(reading).filter {
            app(it) == one && it.began >= reading.wall(begins) - LATE_MS && !ahead(it, reading) && !it.noted && (it.runs || over != null && it.ended > reading.wall(begins) && lasts(it, over))
        }
        if (began.all { together.another(kind, number, reading.since(it.began), now) }) return
        opener = one
        // Sound that came later than the opening may have come with a call's end.
        if (sdk >= WHOLE_LIST && (begins == open || calls.isEmpty())) named = one
    }

    /** [LATE_MS] after a [reading] while a camera was still open: its app begins to use it with the stream, not at its opening. */
    fun settleRunning(reading: Reading, now: Long, together: Together) {
        clock(reading.wall(reading.elapsed), reading.elapsed)
        if (named != null || told || moved || behind && !before) return
        val told = camera(reading, null, now, together, emptyList())
        if (told.answer == Recorded.Answer.ONE) named = kept(reading).map(::app).first { mine(it) && it.name in told.apps }
    }

    /** It is over, and there is no reading of its end that tells more: silence, or [why]. */
    fun settle(why: Recorded = Recorded.UNSETTLED) {
        val answer = if (held && kind == SensorKind.MICROPHONE && sdk >= SOUND_ONLY && sounds.all { it.silent }) Recorded.SILENT else why
        tell(answer, answer, answer)
    }

    /** The mode was off: nothing is told, but for a name from before that. */
    fun off() = tell(null, null, null)

    /** [LATE_MS] after the [reading] at its end: the answer, by what else was in use up to [now]. */
    fun settleEnd(reading: Reading, now: Long, together: Together) {
        clock(reading.wall(reading.elapsed), reading.elapsed)
        if (!held || moved || behind && !before) return settle()
        val spans = calls.mapNotNull { it.span }
        if (kind == SensorKind.CAMERA) {
            tell(camera(reading, end, now, together, emptyList()), camera(reading, end, now, together, spans), Recorded.UNSETTLED)
        } else {
            tell(recording(reading, together, emptyList()), recording(reading, together, spans), byEnd(reading, together, spans))
        }
    }

    private fun tell(all: Recorded?, away: Recorded?, byEnd: Recorded?) {
        if (told) return
        told = true
        this.all = if (veiled && all != null) Recorded.UNSETTLED else all
        this.away = if (veiled && away != null) Recorded.UNSETTLED else away
        this.byEnd = byEnd
        touched = named == null && this.away == Recorded.UNSETTLED && (veiled || calls.isNotEmpty())
        dropTimes()
    }

    /** Holds no moment any more. */
    private fun dropTimes() {
        open = 0
        begins = 0
        sounds.clear()
        past = emptySet()
        first = null
        opened = null
        opener = null
        calls.clear()
        beganIn = null
    }

    /**
     * A call's hour is over: [span] is when it was, and [offset] the wall clock less the time since the phone started. What would date it goes. A use
     * that lay across it and has no name by then is not settled any more; one that began in it is told by its end alone.
     */
    fun forget(call: Called, span: CallSpan, offset: Long) {
        if (told) return
        past = past.filterNotTo(HashSet()) { it.began - offset in span || it.ended - offset in span }
        if (!calls.remove(call) && beganIn !== call) return
        // A name learned in a call goes with its hour: the end's own reading has it again.
        if (beganInCall) named = null
        if (named != null) return dropTimes()
        opened = null
        first = null
        opener = null
        begins = 0
        if (!beganInCall) veiled = true
        // Of one that began in it, or just after it, the beginning is the call's too.
        val until = maxOf(span.until ?: Long.MAX_VALUE, open)
        open = 0
        beganIn = null
        val since = sounds.filter { (it.until ?: Long.MAX_VALUE) > until }.map { if (it.from > until) it else Sound(0, it.until, it.silent) }
        sounds.clear()
        sounds += since
    }

    /**
     * [sounds] as they would be without the calls of [spans]: the time in one left out, and what lies on its two sides one stretch, where it is the
     * same on both. Else its ends there are the call's.
     */
    private fun outside(sounds: List<Sound>, spans: List<CallSpan>): List<Sound> {
        var all = sounds
        for (span in spans) {
            val until = span.until ?: Long.MAX_VALUE
            val before = all.filter { it.from < span.from }.map { if ((it.until ?: Long.MAX_VALUE) >= span.from) Sound(it.from, span.from, it.silent, it.ownFrom, ownUntil = false) else it }
            val after = all.filter { (it.until ?: Long.MAX_VALUE) > until }.map { if (it.from <= until) Sound(until, it.until, it.silent, ownFrom = false, it.ownUntil) else it }
            val (left, right) = before.lastOrNull() to after.firstOrNull()
            all = if (left != null && right != null && !left.ownUntil && !right.ownFrom && left.silent == right.silent) {
                before.dropLast(1) + Sound(left.from, right.until, left.silent, left.ownFrom, right.ownUntil) + after.drop(1)
            } else {
                before + after
            }
        }
        return all
    }

    /** The accesses that reach into a use since [from], or past it: with those that ended just before, since what they were beside may be listed only then. */
    private fun reach(accesses: List<RecordedAccess>, reading: Reading, from: Long) = accesses.filter { it.runs || it.ended >= reading.wall(from) - LATE_MS }

    /**
     * Android 10: no app is ruled out, since the list may lack its recording. Nothing is settled where the opening was not read while this ran, or had an app
     * that the record lacks by now, being removed from the phone. An app whose first word in the record is from within a call of [but] may have
     * recorded before it too, and is the call's own else: then nothing is settled.
     */
    private fun inTen(reading: Reading, together: Together, but: List<CallSpan>): Recorded {
        val until = end ?: return Recorded.UNSETTLED
        val accesses = kept(reading)
        val reach = reach(accesses, reading, open)
        val left = reach.mapTo(HashSet(), ::app)
        if (first?.all { one -> reading.accesses.any { app(it) == one } } != true || left.any { begunIn(it, accesses, reading, but) }) return Recorded.UNSETTLED
        return told(left, shown(accesses, reading, reading.wall(open), reading.wall(until)).apps(), near(reach, reading.wall(until)), together.another(kind, number, open, until, but))
    }

    /** The apps of those of [accesses] that began by [until] or just after it: the others used it only later, where the reading came late. */
    private fun near(accesses: List<RecordedAccess>, until: Long): Set<App> = accesses.filter { it.began <= until + LATE_MS }.mapTo(HashSet(), ::app)

    /**
     * Whether another recording than this had sound from [from] to [until], in a stretch that [began] then or before. **The app that is [shown] is looked for
     * as long as its access went on,** since that may be another's: from its beginning, where that was before a short stretch, as an access is over in the
     * record up to some tenths of a second late; and to just after the stretch, where it began only as that ended: from Android 11 on another app's
     * operation begins first, then this one is silenced, and only then, some hundredths of a second later, is the other in the list.
     */
    private fun beside(together: Together, shown: List<RecordedAccess>, reading: Reading, from: Long, until: Long, but: List<CallSpan> = emptyList(), began: Long = from): Boolean {
        if (sdk < WHOLE_LIST || shown.isEmpty()) return together.another(kind, number, from, until, but)
        val late = shown.all { it.began > reading.wall(until) - LATE_MS }
        // In a longer stretch an access that is as late as that still ran by the log's word, too.
        val since = shown.minOf { reading.since(it.began) }.takeIf { it < from - SOON_MS && until - began < 2 * LATE_MS } ?: from
        return together.another(kind, number, since, if (late) until + LATE_MS else until, but)
    }

    private fun recording(reading: Reading, together: Together, but: List<CallSpan>): Recorded {
        if (sdk < WHOLE_LIST) return inTen(reading, together, but)
        // The last stretch with sound; before Android 12 all of it, when the record had silence too.
        val stretches = outside(if (sdk >= SOUND_ONLY) sounds else listOf(Sound(open, end, silent = false)), but)
        val last = stretches.lastOrNull { !it.silent } ?: return if (stretches.all { it.own }) Recorded.SILENT else Recorded.UNSETTLED
        val until = last.until
        if (!last.own || until == null) return Recorded.UNSETTLED
        val (from, to) = reading.wall(last.from) to reading.wall(until)
        val accesses = kept(reading)
        // Its sound ended before a call: of an app that used it in that the record may have lost what it did before.
        if (but.any { until < it.from } && accesses.any { inCall(it.began, reading, but) }) return Recorded.UNSETTLED
        val reach = reach(accesses, reading, until)
        var left: Set<App> = reach.mapTo(HashSet(), ::app)
        val opened = first
        if (last.from == begins && opened != null) {
            val at = reading.wall(begins)
            val covers = accesses.filter { it.began <= at && (it.runs || it.ended >= at) }.mapTo(HashSet(), ::app)
            left = left.filterTo(HashSet()) { it in opened || it in covers }
        } else if (left.any { begunIn(it, accesses, reading, but) }) {
            return Recorded.UNSETTLED
        }
        val shown = shown(accesses, reading, from, to).filter { lasts(it, to) }
        return told(left, shown.apps(), near(reach, to), beside(together, shown, reading, last.from, until, but))
    }

    /** By its last moment alone, whatever a call did before it: whose sound it was then, if no other had any. */
    private fun byEnd(reading: Reading, together: Together, but: List<CallSpan>): Recorded {
        val last = (if (sdk >= SOUND_ONLY) sounds.lastOrNull { !it.silent } else Sound(open, end, silent = false)) ?: return Recorded.SILENT
        val until = last.until ?: return Recorded.UNSETTLED
        if (but.any { until in it }) return Recorded.UNSETTLED
        val from = maxOf(last.from, until - LATE_MS)
        val accesses = kept(reading)
        val reach = reach(accesses, reading, until)
        val left = reach.mapTo(HashSet(), ::app)
        // On Android 10 another app may have recorded before that, unlisted; which one is not said, since it may be the call's.
        if (sdk < WHOLE_LIST && left.size == 1 && reach(accesses, reading, last.from).any { app(it) !in left }) return Recorded.UNSETTLED
        val shown = shown(accesses, reading, reading.wall(from), reading.wall(until)).filter { sdk < WHOLE_LIST || lasts(it, reading.wall(until)) }
        return told(left, shown.apps(), near(reach, reading.wall(until)), beside(together, shown, reading, from, until, began = last.from))
    }

    /** The accesses that cover the end of a stretch [from] and [until], and lie in it. */
    private fun shown(accesses: List<RecordedAccess>, reading: Reading, from: Long, until: Long): List<RecordedAccess> =
        accesses.filter { it.began <= until && (it.runs || it.ended >= until - LATE_MS) && !ahead(it, reading) && within(it, from, until) }

    /**
     * Whether it went on to the end of the stretch that is over at [until], but for what the log is mostly behind, and began before that: from Android 12
     * on an app that begins in silence has a moment's access as well, and its recording had no sound by the list.
     */
    private fun lasts(it: RecordedAccess, until: Long) = (it.runs || it.ended >= until - SOON_MS) && it.began < until - SOON_MS

    private fun List<RecordedAccess>.apps(): Set<App> = mapTo(HashSet(), ::app)

    private fun camera(reading: Reading, end: Long?, now: Long, together: Together, but: List<CallSpan>): Recorded {
        val at = reading.wall(open)
        val until = reading.wall(end ?: reading.elapsed)
        val accesses = kept(reading)
        // An app's use of a camera in a call may stand in the place of one before it.
        if (accesses.any { inCall(it.began, reading, but) }) return Recorded.UNSETTLED
        // A use from before the log began may be of another camera, which it never saw.
        val since = accesses.filter { it.began >= maxOf(at - LATE_MS, reading.wall(since)) }
        val left = since.mapTo(HashSet(), ::app)
        val shown = since.filter { !ahead(it, reading) && within(it, if (end == null) it.began else at, until) }.mapTo(HashSet(), ::app)
        return told(left, shown, near(since, until), together.another(kind, number, open - LATE_MS, now, but))
    }

    /** The answer where the record leaves [left], [shown] are those of them it shows in this use, and [near] those that used it at about that time. */
    private fun told(left: Set<App>, shown: Set<App>, near: Set<App>, beside: Boolean): Recorded = when {
        // One of another user's is never listed, and never hinted at.
        left.isEmpty() || !left.all(::mine) -> Recorded.UNSETTLED
        !near.containsAll(left) -> Recorded.UNSETTLED
        left.size > 1 -> Recorded(Recorded.Answer.SEVERAL, left.map { it.name }.distinct().sorted())
        left.single() !in shown && left.single() != opener -> Recorded.UNSETTLED
        else -> Recorded(if (beside) Recorded.Answer.BESIDE else Recorded.Answer.ONE, listOf(left.single().name))
    }

    private fun one(app: App) = Recorded(Recorded.Answer.ONE, listOf(app.name))

    /** The accesses that can be this use's: not those of before it, nor one that is over and began after the reading, as after a clock was set back. */
    private fun kept(reading: Reading) = reading.accesses.filter { key(it) !in past && (it.runs || !ahead(it, reading)) }

    /** Whether the record's first word of [app] is from within a call: it may have used it before that too, or not. */
    private fun begunIn(app: App, accesses: List<RecordedAccess>, reading: Reading, but: List<CallSpan>) =
        but.isNotEmpty() && inCall(accesses.filter { app(it) == app }.minOf { it.began }, reading, but)

    private fun inCall(wall: Long, reading: Reading, but: List<CallSpan>) = but.any { wall - reading.wall(0) in it }

    /** Whether it began, by its own time, only after the [reading], or is over and ended only then: the clock was set back since. It names nobody. */
    private fun ahead(it: RecordedAccess, reading: Reading) = (if (it.runs) it.began else it.ended) > reading.wall(reading.elapsed) + AHEAD_MS

    /** Whether it was a use that went on, and not an app's word at one moment, within [from] and [until], and not only near them. */
    private fun within(it: RecordedAccess, from: Long, until: Long) = !it.noted && it.began < until && it.ended > from

    private fun mine(it: App) = it.uid / PER_USER == user
    private fun app(it: RecordedAccess) = App(it.uid, it.app)
    private fun key(it: RecordedAccess) = Access(it.uid, it.app, it.state, it.flag, it.began, it.ended)

    companion object {
        /**
         * How late the record or the log may be of the other: every recording with sound was in the record at its opening, an access
         * that ended was whole within 227 ms (443 on Android 10), and a camera's stream began 48 to 678 ms after its opening [lab:
         * docs/spikes/2026-12-bh3-ops-record.md].
         */
        const val LATE_MS = 1_000L

        /** How long after the record the log mostly hears of the same moment: 1 to 20 ms in most of the kept runs' words. A choice: where it is more, a name is lost. */
        private const val SOON_MS = 50L

        /** How far the clock may be set while a use runs, before its times are given up. */
        const val MOVED_MS = 500L

        /** How long after a reading an access may seem to begin, for what the clocks are read apart. */
        private const val AHEAD_MS = 100L

        /** The most stretches held: the last ones decide. */
        private const val MOST_SOUNDS = 32

        /** `MediaRecorder.AudioSource.VOICE_DOWNLINK`. */
        const val VOICE_DOWNLINK = 3

        /** Android 12: the record holds a recording only while it has sound. */
        const val SOUND_ONLY = 31

        /** Android 11: its list has every recording, as measured; Android 10's does not. */
        const val WHOLE_LIST = 30

        /** `UserHandle.PER_USER_RANGE`. */
        const val PER_USER = 100_000
    }
}
