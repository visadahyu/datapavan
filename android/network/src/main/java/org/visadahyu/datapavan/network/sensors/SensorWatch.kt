package org.visadahyu.datapavan.network.sensors

import android.util.Log
import org.visadahyu.datapavan.network.activity.EventsFollower
import org.visadahyu.datapavan.network.activity.EventsSource
import org.visadahyu.datapavan.network.activity.ReadingRules
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.activity.UsageStates
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.HeldRows
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.summary.Summary

/**
 * What the network part observes for the sensor log (ADR 0060, decision 1), in its own process while its tunnel runs:
 * [phone] is Android, and the rules are [SensorLog]'s, [PhoneCall]'s and [Candidates]'. At each word of Android's it takes
 * the moment first, with the screen, the lock and the audio mode, and then tells the log. The usage events come by the
 * readings [EventsSource], the engine's tracker, makes anyway: one is asked for after each session's start, and one where
 * Android first gives one of two recordings sound and the other silence; none at a session's end, since the app that
 * records is the same throughout.
 *
 * Event-driven: no alarm, no wake, no timer that repeats. It lives as long as the tunnel, and the log with it.
 */
internal class SensorWatch(
    private val phone: SensorPhone,
    clock: LogClock = LogClock.Phone,
    private val history: SensorHistory = SensorHistory(clock),
    /** Hears each piece, in debug builds alone. */
    private val pieces: Pieces? = null,
    /**
     * Shows outside the app what the log says there, called once the log has worked it out at an unlock, so that nobody asks for it before
     * ([line], [new]); told whether there is more to look at than before. On the main thread.
     */
    private val outside: (more: Boolean) -> Unit = {},
) : EventsFollower, SensorEvents {
    /** Guards itself, [history], [pieces] and what follows it here; Android is asked outside it. */
    private val log = SensorLog(clock, phone.toldEveryMode, history, pieces, Namings(phone.sdk, phone.user))
    private var running = false

    /** When the log is to be woken for what Android's record tells, by the time since the phone started, where that is asked of the phone already. */
    private var woken: Long? = null

    /** Up to when the usage events were last read, or Android said that they cannot be. */
    private var readUntil = Long.MIN_VALUE
    private var seesMicrophone = false
    private var seesCameras = false

    /** Every camera there has been: one that is told unavailable and is not there any more was taken out. */
    private val camerasSeen = HashSet<String>()

    /** Whether the last clear came with the screen off: the past is then forgotten up to its coming on. */
    private var forgetting = false

    /** The apps by the usage events, the tracker's thread's own. */
    internal val timeline = UsageTimeline()

    @Volatile
    private var tracker: EventsSource? = null

    /** Begins with [tracker]'s readings. Main thread. */
    fun start(tracker: EventsSource) {
        this.tracker = tracker
        current = this
        val at = phone.moment()
        val profile = phone.profile()
        synchronized(log) {
            log.begin(at, profile)
            running = true
        }
        // The switch again: a change told between the reading above and here found nothing running to follow it.
        follow(phone.profile())
        phone.watch(this)
    }

    /**
     * What the sealed history gets, for the connection log ([org.visadahyu.datapavan.network.log.ConnectionLog.beside]), which
     * asks before each of its writes, on its own thread: Android's word of a change only queues here, and never waits for a
     * disk or a key. Once this has stopped, what is asked for last ([org.visadahyu.datapavan.network.log.ConnectionLog.last]).
     */
    val rows = object : HeldRows {
        override fun due(): List<HeldRow> {
            val at = phone.moment()
            return synchronized(log) {
                if (running) log.event(at)
                history.due(at.wall, readUntil, closing = !running)
            }
        }

        override fun written() = synchronized(log) { history.written() }

        override fun forget() {
            val at = phone.moment()
            synchronized(log) { if (running) log.beginHistory(at) else history.forget() }
        }
    }

    /**
     * Ends with the tunnel, once its tracker has read a last time, so that the app of a recording that runs is told: nothing
     * more is told, and what was held goes with this, but for [rows]. Main thread.
     */
    fun stop() {
        val at = phone.moment()
        synchronized(log) {
            if (!running) return
            log.close(at)
            running = false
        }
        if (current === this) current = null
        tracker = null
        phone.unwatch()
    }

    /** Runs [work] on the log at this moment, while the watch runs, and asks for the reading its questions wait for. */
    private fun told(work: (at: Moment, named: Named) -> Unit) {
        val at = phone.moment()
        val named = phone.named()
        val next = synchronized(log) {
            if (!running) return
            work(at, named)
            log.nextQuestion()
        }
        if (next != null) tracker?.wantedFor(next)
        askRecord()
    }

    /**
     * Asks Android's record what the log needs of it now, on the phone's own thread for it, and has the log woken when an answer falls due: each once,
     * and nothing where the mode is off.
     */
    private fun askRecord() {
        val at = phone.times().elapsed
        val (asks, wake) = synchronized(log) {
            if (!running) return
            val next = log.recordNext()
            val wake = next?.takeIf { woken.let { set -> set == null || it < set } }
            if (wake != null) woken = wake
            log.recordAsks() to wake
        }
        for (ask in asks) phone.record(ask.kind) { read ->
            val now = phone.times()
            synchronized(log) { if (running) log.recorded(now, ask, read) }
            askRecord()
        }
        if (wake != null) phone.later((wake - at).coerceAtLeast(0) + 1) {
            val now = phone.times()
            synchronized(log) {
                woken = null
                if (running) log.event(now)
            }
            askRecord()
        }
    }

    override fun recordings(listed: List<SensorLog.Recording>, already: Boolean) = told { at, named -> log.recordings(at, listed, named, already) }

    override fun camera(id: String, inUse: Boolean, already: Boolean) {
        val there = phone.cameras()
        told { at, named ->
            val gone = takenOut(id, there)
            log.camera(at, id, inUse && !gone, named, already)
        }
    }

    /**
     * Whether [id] is no longer among the cameras [there] are: Android tells "unavailable" of such a one too, and nothing
     * more of one taken out while in use [code: `CameraManager.onStatusChangedLocked`, android10- to android14-release]. One
     * never seen there is in use: a maker may tell of a camera that it does not list.
     */
    private fun takenOut(id: String, there: Set<String>?): Boolean {
        if (there == null) return false
        camerasSeen += there
        return id in camerasSeen && id !in there
    }

    /** Ends the use of the cameras taken out since: looked at when the screen changes and when the log is shown. */
    private fun endTakenOut(at: Moment, there: Set<String>?) {
        for (id in log.cameras()) if (takenOut(id, there)) log.camera(at, id, inUse = false, Named())
    }

    override fun mode(mode: Int) = told { at, _ -> log.mode(at, mode) }

    /**
     * Android tells of a call a moment before it sets the audio mode, and the mode of a carrier's call may be the phone's
     * for a second only (the Galaxy A56), so it is read a few times over the two seconds after; and once more when the mode
     * of an ended call can no longer be read, so that nothing is held of when it ended.
     */
    override fun calls(any: Boolean) {
        told { at, _ -> log.state(at, any) }
        for (ms in if (any) MODE_AFTER_CALL_MS else listOf(PhoneCall.MODE_LAG_MS + 100)) {
            phone.later(ms) { told { at, _ -> log.mode(at, at.mode) } }
        }
    }

    override fun screen(on: Boolean) {
        val there = phone.cameras()
        atUnlock { unlocked ->
            told { at, _ ->
                if (log.screen(at, on)) unlocked()
                endTakenOut(at, there)
                if (on && forgetting) forget(at, interactive = true)
            }
        }
    }

    override fun unlocked() {
        val at = phone.moment()
        atUnlock { unlocked -> synchronized(log) { if (running && log.unlocked(at)) unlocked() } }
    }

    /** Runs [work], and where the log worked out at an unlock what shows outside the app, has it shown. */
    private fun atUnlock(work: (unlocked: () -> Unit) -> Unit) {
        val before = new()
        var came = false
        work { came = true }
        if (came) outside(new() > before)
    }

    /** What the summary says of the time with the screen off, for the first minutes after an unlock ([SHOWN_MS]). Android is asked nothing for it. */
    fun line(): ScreenOffLine? {
        val now = phone.times().elapsed
        return synchronized(log) { log.line?.takeIf { running && it.tells && now - it.at < SHOWN_MS } }
    }

    /** How many uses while the screen was off there are to look at: the notice's number, and the one place where more would come in. */
    fun new(): Int = synchronized(log) { if (running) log.new else 0 }

    /** "Now" showed them, up to the [upTo]th ([SensorSnapshot.events]). */
    fun looked(upTo: Int) = synchronized(log) { log.looked(upTo) }

    override fun sees(microphone: Boolean, cameras: Boolean) = synchronized(log) {
        seesMicrophone = microphone
        seesCameras = cameras
        log.changed()
    }

    /**
     * Forgets the log, with the engine's live view: at each screen-off and screen-on under ADR 0047's profile, and at a
     * wipe ([org.visadahyu.datapavan.network.NetworkProcess.forgetLive]). Done when it returns, so that "Now" opens on
     * nothing earlier; what the tracker holds of the usage events goes behind the reading under way, if one is.
     */
    fun clear() = told { at, named ->
        log.clear(at, named)
        forget(at)
    }

    /** ADR 0047's switch is [profile] now: turned on, what was held goes at once. */
    fun follow(profile: Boolean) = told { at, named ->
        val turnedOn = profile && !log.profile
        log.follow(at, profile, named)
        if (turnedOn) forget(at)
    }

    /** With the screen off, up to its coming on: what leaves the screen as it goes off is of before the clear too. */
    private fun forget(at: Moment, interactive: Boolean = at.interactive) {
        forgetting = !interactive
        tracker?.forget(if (forgetting) Long.MAX_VALUE else at.wall)
    }

    /**
     * A look of an open page, each second: the log is brought up to now, so that what a day or a call's hour ends goes while the page is
     * open, and the number given rises with each change of what [snapshot] would show, which the page asks for only then. Android is
     * asked nothing for it. Null once the tunnel stopped.
     */
    fun look(): Long? {
        val at = phone.times()
        return synchronized(log) {
            if (!running) return null
            log.event(at)
            log.changes
        }
    }

    /** As [look], for a view that keeps its copy, being paused: how many times a call's hour ended, after which no copy of before is to be shown. */
    fun forgotten(): Int? {
        val at = phone.times()
        return synchronized(log) {
            if (!running) return null
            log.event(at)
            log.forgotten
        }
    }

    /** The log now, for the network part's screens and its summary, from any thread; null once the tunnel stopped. */
    fun snapshot(): SensorSnapshot? {
        val at = phone.moment()
        val there = phone.cameras()
        return synchronized(log) {
            if (!running) return null
            endTakenOut(at, there)
            log.snapshot(at).copy(seesMicrophone = seesMicrophone, seesCameras = seesCameras)
        }
    }

    /** [read]s what [pieces] heard, while nothing changes it. */
    fun <T> still(read: () -> T): T = synchronized(log) { read() }

    override fun read(events: List<UsageStates.Event>, until: Long, bootedAt: Long, screenOn: Boolean) = followed {
        timeline.oldest = synchronized(log) { log.oldestQuestion() }
        timeline.read(events, until, bootedAt, screenOn)
        val once = Once(phone)
        log.answer(until, locked = { synchronized(log) { it() } }) { question -> Candidates.infer(question, timeline::around, once) }
        synchronized(log) {
            readUntil = until
            log.nextQuestion()
        }?.let { tracker?.wantedFor(it) }
    }

    override fun unknown(why: Int) = followed {
        timeline.unknown()
        val basis = when (why) {
            States.LOCKED -> Basis.LOCKED
            ReadingRules.REFUSED -> Basis.REFUSED
            else -> Basis.NO_ACCESS
        }
        val until = phone.moment().wall
        synchronized(log) {
            log.unknown(basis)
            readUntil = until
        }
    }

    override fun clockSet(at: Long, step: Long) = followed {
        timeline.clockSet(at, step)
        val now = phone.moment()
        synchronized(log) { log.clockSet(now) }
    }

    override fun forget(at: Long) = followed { timeline.forget(at) }

    /** On the tracker's thread, while this runs: a failure here is logged and never takes the engine's reading with it. */
    private fun followed(work: () -> Unit) {
        if (!synchronized(log) { running }) return
        try {
            work()
        } catch (e: RuntimeException) {
            Log.w(TAG, "A reading did not reach the sensor log", e)
        }
    }

    /** What a reading asks of [phone], each once. */
    private class Once(private val phone: Phone) : Phone {
        private val grants = HashMap<Pair<String, SensorKind>, Boolean>()
        private val declared = HashMap<Service, Int>()

        override val own: String get() = phone.own
        override fun granted(app: String, kind: SensorKind) = grants.getOrPut(app to kind) { phone.granted(app, kind) }
        override fun types(service: Service) = declared.getOrPut(service) { phone.types(service) }
    }

    companion object {
        private const val TAG = "NetworkSensors"

        /** How long after an unlock the summary has its line on the sensors. */
        const val SHOWN_MS = Summary.WHILE_OFF_SHOWN_MS

        /** When the audio mode is read after Android told of a call, Android 10 and 11 only. */
        internal val MODE_AFTER_CALL_MS = listOf(100L, 300L, 600L, 1_000L, 2_000L)

        /** The running tunnel's watch, for the profile's clears and the screens; null while none runs. */
        @Volatile
        var current: SensorWatch? = null
            private set
    }
}
