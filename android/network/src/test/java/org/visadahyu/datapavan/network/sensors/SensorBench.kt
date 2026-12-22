package org.visadahyu.datapavan.network.sensors

import java.time.ZoneId
import org.visadahyu.datapavan.network.activity.ReadingRules
import org.visadahyu.datapavan.network.activity.UsageStates
import org.visadahyu.datapavan.network.activity.UsageStates.Event
import org.visadahyu.datapavan.network.activity.UsageStates.Kind
import org.visadahyu.datapavan.network.log.LogClock

/**
 * A phone for the sensor log's JVM tests: what Android tells [SensorWatch], in the order and at the times it tells it, with
 * the usage events read when ADR 0046's rates allow ([ReadingRules]) and not before. [SensorWatch] itself is Android calls
 * only; this does with the pure parts what it does.
 */
internal class SensorBench(
    /** Android 12 and later tell every change of the audio mode. */
    private val toldEveryMode: Boolean = true,
    profile: Boolean = false,
    start: Long = START,
    val zone: ZoneId = ZoneId.of("UTC"),
    interactive: Boolean = true,
    /** Whether the reading knows the events, or why not. */
    var basis: Basis = Basis.EVENTS,
) : Phone {
    var wall = start
        private set
    var elapsed = 1_000_000L
        private set
    var interactive = interactive
        private set
    var locked = !interactive
    var mode = 0
        private set

    /** The days handed over, and how many readings were made. */
    val days = mutableListOf<CallDay>()
    var readings = 0
        private set

    private val clock = object : LogClock {
        override fun now() = wall
        override fun zone() = zone
    }
    val log = SensorLog(clock) { days += it }
    val timeline = UsageTimeline()
    private val call = PhoneCall(toldEveryMode)
    private val events = mutableListOf<Event>()
    private val booted = start - 1_000_000L
    private var lastRead = Long.MIN_VALUE / 2
    private var due: Long? = null

    val denied = mutableSetOf<String>()
    val types = mutableMapOf<Service, Int>()
    var named = Named()
    override val own = "org.visadahyu.datapavan.advanced"
    override fun granted(app: String, kind: SensorKind) = app !in denied
    override fun types(service: Service) = types[service] ?: 0

    init {
        events += Event(booted, Kind.STARTUP, "android")
        if (!interactive) events += Event(wall - 60_000, Kind.SCREEN_OFF, "android")
        log.begin(moment(), profile, call.mode(mode, elapsed))
    }

    fun moment() = Moment(wall, elapsed, interactive, locked, mode)

    /** The time goes on by [ms], with the readings that fall due on the way. */
    fun pass(ms: Long) {
        val end = elapsed + ms
        while (true) {
            val at = due ?: break
            if (at > end) break
            wall += at - elapsed
            elapsed = at
            due = null
            read()
        }
        wall += end - elapsed
        elapsed = end
    }

    private fun ask() {
        val next = log.nextQuestion() ?: return
        due = elapsed + ReadingRules.waitFor(next, wall, elapsed, lastRead, interactive).coerceAtLeast(0)
    }

    /** One reading of the events, as the tracker makes it, for the log or for the engine. */
    fun read() {
        readings++
        lastRead = elapsed
        val until = wall - UsageStates.MARGIN_MS
        if (basis == Basis.EVENTS) {
            timeline.oldest = log.oldestQuestion()
            timeline.read(events.filter { it.time < until }, until, booted, interactive)
            log.answer(until) { Candidates.infer(it, timeline::around, this) }
            ask()
        } else {
            timeline.unknown()
            log.unknown(basis)
        }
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

    /** The screen goes off, stopping [shown], or comes on. */
    fun screen(on: Boolean, shown: String? = null) {
        interactive = on
        if (!on) locked = true
        event(if (on) Kind.SCREEN_ON else Kind.SCREEN_OFF, "android")
        if (!on) {
            event(Kind.KEYGUARD_SHOWN, "android")
            if (shown != null) event(Kind.STOPPED, shown, "$shown.Main", time = wall + 100)
        }
        log.screen(moment(), on)
    }

    fun unlock() {
        locked = false
        event(Kind.KEYGUARD_HIDDEN, "android")
    }

    /** ADR 0047's clear, as the network process runs it at each screen-off and screen-on under the profile. */
    fun clear() {
        timeline.forget(wall)
        log.clear(moment(), named)
        ask()
    }

    fun recordings(vararg listed: SensorLog.Recording, already: Boolean = false) {
        log.call(moment(), call.mode(mode, elapsed))
        log.recordings(moment(), listed.toList(), named, already)
        ask()
    }

    fun camera(id: String, inUse: Boolean, already: Boolean = false) {
        log.call(moment(), call.mode(mode, elapsed))
        log.camera(moment(), id, inUse, named, already)
        ask()
    }

    /** The audio mode changes; before Android 12 nothing tells of it. */
    fun mode(mode: Int) {
        this.mode = mode
        if (toldEveryMode) log.call(moment(), call.mode(mode, elapsed))
    }

    /** Android 10 and 11: the state of the phone's calls, and the mode read again a second later, as [SensorWatch] does. */
    fun callState(any: Boolean) {
        call.state(any, elapsed)
        log.call(moment(), call.mode(mode, elapsed))
    }

    fun modeReadAgain() = log.call(moment(), call.mode(mode, elapsed))

    /** The wall clock is set back by [by], and the tracker finds it at once, told by Android's broadcast. */
    fun setBack(by: Long) {
        setClock(wall - by)
        clockFoundSetBack(by)
    }

    fun setClock(to: Long) {
        wall = to
    }

    fun clockFoundSetBack(by: Long) {
        timeline.setBack(wall, by)
        log.setBack(moment())
    }

    fun snapshot() = log.snapshot(moment(), seesMicrophone = true, seesCameras = true)
    fun sessions() = snapshot().sessions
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
        const val ASSISTANT = "com.example.assistant"
        const val KEYS = "com.example.keyboard"

        fun sound(session: Int, source: Int = MIC) = SensorLog.Recording(session, source, silenced = false)
        fun silence(session: Int, source: Int = MIC) = SensorLog.Recording(session, source, silenced = true)
    }
}
