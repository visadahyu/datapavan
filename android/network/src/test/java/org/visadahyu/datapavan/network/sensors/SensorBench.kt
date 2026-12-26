package org.visadahyu.datapavan.network.sensors

import java.time.ZoneId
import org.visadahyu.datapavan.network.activity.EventsSource
import org.visadahyu.datapavan.network.activity.ReadingRules
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.activity.Turns
import org.visadahyu.datapavan.network.activity.UsageStates
import org.visadahyu.datapavan.network.activity.UsageStates.Event
import org.visadahyu.datapavan.network.activity.UsageStates.Kind
import org.visadahyu.datapavan.network.log.LogClock

/**
 * A made-up phone that drives the real [SensorWatch] in the JVM tests: it is [SensorPhone], Android as the watch asks it,
 * and the tracker that reads the usage events, by the same rules of when ([ReadingRules], [Turns]). It tells the watch what
 * Android tells, in the order and at the times it does; the watch, the log and the rules are the product's own.
 */
internal class SensorBench(
    /** Android 12 and later tell every change of the audio mode. */
    override val toldEveryMode: Boolean = true,
    profile: Boolean = false,
    start: Long = START,
    val zone: ZoneId = ZoneId.of("UTC"),
    interactive: Boolean = true,
    mode: Int = NORMAL,
    /** Whether the tracker's reading knows the events, or why not: a code of [States] or [ReadingRules.REFUSED]. */
    var knows: Int = States.KNOWN,
    /** What the switch reads from the second time on, for a change as the tunnel starts. */
    profileNext: Boolean = profile,
    /** Whether one hears each piece, as in a debug build alone; without it [sessions] has none. */
    heard: Boolean = true,
    /** Android's version, which the log takes as it is made. */
    override val sdk: Int = 34,
) : SensorPhone, EventsSource {
    var wall = start
        private set
    var elapsed = 1_000_000L
        private set
    var interactive = interactive
    var locked = !interactive
    var mode = mode
        private set

    /** What the log handed over, the days that began among them, and how many readings of the usage events were made. */
    val days = mutableListOf<Long>()
    val uses = mutableListOf<SensorUse>()
    var readings = 0
        private set

    private val clock = object : LogClock {
        override fun now() = wall
        override fun zone() = this@SensorBench.zone
    }
    private var events = mutableListOf<Event>()
    private var booted = start - 1_000_000L
    private var lastRead = Long.MIN_VALUE / 2
    private val turns = Turns()
    private var stepped = 0L
    private val waiting = mutableListOf<Pair<Long, () -> Unit>>()

    val denied = mutableSetOf<String>()
    val types = mutableMapOf<Service, Int>()
    var there: Set<String>? = setOf("0", "1")
    var namedNow = Named()
    private val switches = ArrayDeque(listOf(profile, profileNext))

    /** Runs once, the next time a ranking asks for a permission: what comes while an answer is being made. */
    var whileAnswering: (() -> Unit)? = null

    /** The moment the next word is of, for one that comes behind a later one. */
    private var late: Moment? = null

    /** Android's record as the log is to read it, [RecordRead.Off] where the mode is; each reading is asked for here and comes at once. */
    var recorded: (SensorKind) -> RecordRead = { RecordRead.Off }
    val asked = mutableListOf<SensorKind>()
    override val user = 0
    override fun record(kind: SensorKind, then: (RecordRead) -> Unit) {
        asked += kind
        if (behind > 0) return Unit.also { waiting += (elapsed + behind) to { then(recorded(kind)) } }
        val read = recorded(kind)
        if (slow == 0L) then(read) else waiting += (elapsed + slow) to { then(read) }
    }

    /** How long an answer of Android's record takes to come. */
    var slow = 0L

    /** How long after it was asked Android reads it, in place of [slow]: the record goes on meanwhile. */
    var behind = 0L

    override val own = "org.visadahyu.datapavan.advanced"
    override fun granted(app: String, kind: SensorKind): Boolean {
        whileAnswering?.also { whileAnswering = null }?.invoke()
        return app !in denied
    }
    override fun types(service: Service) = types[service] ?: 0
    override fun moment() = late ?: Moment(wall, elapsed, interactive, locked, mode)
    override fun named() = namedNow
    override fun profile() = switches.removeFirstOrNull() ?: false
    override fun cameras() = there
    override fun watch(events: SensorEvents) = events.sees(microphone = true, cameras = true)
    override fun unwatch() = Unit
    override fun later(ms: Long, work: () -> Unit) {
        waiting += (elapsed + ms) to work
    }

    /** The product's own queue for the sealed history, which notes here what the log hands it. */
    private val history = object : SensorHistory(clock) {
        override fun turn(day: Long) {
            days += day
            super.turn(day)
        }

        override fun use(use: SensorUse) {
            uses += use
            super.use(use)
        }
    }

    /** What was to be shown outside the app, at each unlock: whether there was more to look at, the summary's line, and the notice's number. */
    val outside = mutableListOf<Outside>()

    data class Outside(val at: Long, val more: Boolean, val line: ScreenOffLine?, val new: Int)

    /** Each piece as Android told of it, since the last clear: what a debug build's `sensor-log` prints. */
    private val pieces = mutableListOf<() -> SensorSession>()

    val watch = SensorWatch(
        this, clock, history,
        object : Pieces {
            override fun began(piece: () -> SensorSession) {
                pieces += piece
            }

            override fun cleared() = pieces.clear()
        }.takeIf { heard },
        ::shown,
    )

    private fun shown(more: Boolean) {
        outside += Outside(elapsed, more, watch.line(), watch.new())
    }

    init {
        events += Event(booted, Kind.STARTUP, "android")
        if (!interactive) events += Event(wall - 60_000, Kind.SCREEN_OFF, "android")
        watch.start(this)
    }

    /** The time goes on by [ms], with what falls due on the way; [asleep], only once the phone wakes at the end. */
    fun pass(ms: Long, asleep: Boolean = false) {
        val end = elapsed + ms
        while (!asleep) {
            val at = listOfNotNull(turns.due, waiting.minOfOrNull { it.first }).minOrNull() ?: break
            if (at > end) break
            go(at)
            due()
        }
        go(end)
        if (asleep) due()
    }

    /** The phone slept for [ms] and is just awake: what fell due meanwhile comes next. */
    fun sleep(ms: Long) = go(elapsed + ms)

    private fun go(to: Long) {
        wall += (to - elapsed).coerceAtLeast(0)
        elapsed = maxOf(to, elapsed)
    }

    /** What is due now: the works posted for later, then a reading. */
    private fun due() {
        waiting.filter { it.first <= elapsed }.forEach {
            waiting.remove(it)
            it.second()
        }
        if (turns.due?.let { it <= elapsed } == true) read()
    }

    override fun wantedFor(moment: Long) {
        val wait = ReadingRules.waitFor(moment, wall, elapsed, lastRead, interactive)
        if (turns.ask(elapsed, maxOf(wait, 1)) == null) return
    }

    override fun forget(at: Long) = watch.forget(at)

    /** One reading of the events, as the tracker makes it, for the log or for the engine. */
    fun read() {
        readings++
        turns.read()
        lastRead = elapsed
        if (stepped != 0L) watch.clockSet(wall, stepped)
        stepped = 0
        val until = wall - UsageStates.MARGIN_MS
        if (knows == States.KNOWN) watch.read(events.filter { it.time < until }, until, booted, interactive) else watch.unknown(knows)
    }

    fun event(kind: Kind, app: String, name: String? = null, time: Long = wall) {
        events += Event(time, kind, app, name)
    }

    /** [app]'s screen comes to the front, [from]'s, if any, stopping a moment after. */
    fun front(app: String, from: String? = null) {
        if (from != null) event(Kind.PAUSED, from, "$from.Main")
        event(Kind.RESUMED, app, "$app.Main")
        if (from != null) event(Kind.STOPPED, from, "$from.Main", time = wall + 300)
    }

    /** A foreground service of [app] starts, of [type]. */
    fun service(app: String, type: Int, name: String = "$app.Recorder") {
        types[Service(app, name)] = type
        event(Kind.SERVICE_START, app, name)
    }

    fun serviceStops(app: String, name: String = "$app.Recorder") = event(Kind.SERVICE_STOP, app, name)

    /** The screen goes off, stopping [shown], or comes on; Android writes its event [logged] ms after it says so. */
    fun screen(on: Boolean, shown: String? = null, logged: Long = 0) {
        interactive = on
        if (!on) locked = true
        event(if (on) Kind.SCREEN_ON else Kind.SCREEN_OFF, "android", time = wall + logged)
        if (!on) {
            event(Kind.KEYGUARD_SHOWN, "android", time = wall + logged)
            if (shown != null) event(Kind.STOPPED, shown, "$shown.Main", time = wall + logged + 100)
        }
        watch.screen(on)
    }

    /** The user unlocks the phone, whose screen is on. */
    fun unlock() {
        locked = false
        event(Kind.KEYGUARD_HIDDEN, "android")
        watch.unlocked()
    }

    /** ADR 0047's clear, as the network process runs it at each screen-off and screen-on under the profile, and a wipe. */
    fun clear() = watch.clear()

    fun recordings(vararg listed: SensorLog.Recording, already: Boolean = false) = watch.recordings(listed.toList(), already)

    fun camera(id: String, inUse: Boolean, already: Boolean = false) {
        if (inUse) cameras += id else cameras -= id
        watch.camera(id, inUse, already)
    }

    private val cameras = mutableSetOf<String>()

    /** The cameras in use now, as `camera:ID`. */
    fun running(): Set<String> = cameras.map { "camera:$it" }.toSet()

    /** The audio mode changes; before Android 12 nothing tells of it. */
    fun mode(mode: Int) {
        this.mode = mode
        if (toldEveryMode) watch.mode(mode)
    }

    /** Android 10 and 11: a call of any app that manages one rings or runs, or none does. */
    fun calls(any: Boolean) = watch.calls(any)

    /** Runs [word], which is of the moment [at] and comes only now, as from another thread. */
    fun late(at: Moment, word: () -> Unit) {
        late = at
        word()
        late = null
    }

    /** The wall clock is set by [by], back where negative, and Android moves its events with it; the tracker finds it so far or not. */
    fun setClock(by: Long, found: Boolean = true) {
        wall += by
        booted += by
        events = events.mapTo(mutableListOf()) { it.copy(time = it.time + by) }
        stepped += by
        if (found) read()
    }

    /** The log as the screens get it ([now]), with the pieces as Android told of them ([sessions]). */
    class Shown(val now: SensorSnapshot, val sessions: List<SensorSession>) {
        val screenOff = now.screenOff
        val calls = now.calls
        val seesMicrophone = now.seesMicrophone
        val seesCameras = now.seesCameras
    }

    fun snapshot() = checkNotNull(watch.snapshot()).let { Shown(it, pieces.map { piece -> piece() }) }
    fun sessions() = snapshot().sessions
    fun now() = snapshot().now
    fun names(session: SensorSession) = session.inferred.candidates.map { it.app }

    companion object {
        /** 2026-12-22 10:00 UTC. */
        const val START = 1_797_933_600_000L
        const val NORMAL = 0
        const val RINGTONE = 1
        const val IN_CALL = 2
        const val IN_COMMUNICATION = 3
        const val CALL_SCREENING = 4
        const val MIC = 1
        const val CAMCORDER = 5
        const val VOICE_COMMUNICATION = 7
        const val FIXTURE = "org.visadahyu.lab.sensorfixture"
        const val SECOND = "org.visadahyu.lab.sensorfixture.second"
        const val LAUNCHER = "com.example.launcher"
        const val DIALER = "com.example.incallui"
        const val ASSISTANT = "com.example.assistant"
        const val KEYS = "com.example.keyboard"
        const val HELPER = "com.example.helper"

        fun sound(session: Int, source: Int = MIC) = SensorLog.Recording(session, source, silenced = false)
        fun silence(session: Int, source: Int = MIC) = SensorLog.Recording(session, source, silenced = true)
    }
}
