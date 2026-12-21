package org.visadahyu.datapavan.network.sensorspike

/**
 * Debug builds only: BH2's feasibility spike of the sensor log (DESIGN §13.3, BH2; ADR 0060, decisions 1 and 2), as a
 * pure function of what Android told the network part, so that the JVM tests drive it with made-up sequences
 * ([org.visadahyu.datapavan.network.SensorSpike] feeds it on the phone). Nothing of it is in a release build.
 *
 * A **recording session** is one client of Android's recording list, by its audio session: it opens when the list first
 * holds it, and closes when the list no longer does; each change of its silenced state is kept with its time. A
 * **camera session** is a camera from its "unavailable" to its next "available". At each open and close the caller
 * gives the moment's [Moment]: the screen, the lock, the audio mode, and the ranked candidates ([Candidates]).
 * Kept in memory, at most [bound] sessions and [bound] timeline lines; the oldest go first.
 */
class SensorLog(private val bound: Int = 4000) {
    enum class Kind(val word: String) { MIC("mic"), CAMERA("camera") }

    /** One client of Android's recording list, as `AudioRecordingConfiguration` gives it with no app named. */
    data class Recording(val session: Int, val source: Int, val silenced: Boolean?)

    /** What held at a session's open or close. */
    data class Moment(
        val time: Long,
        val interactive: Boolean?,
        val locked: Boolean?,
        val mode: Int?,
        val candidates: List<Candidates.Candidate>,
    )

    class Session(val n: Int, val kind: Kind, val key: String, val source: Int?, val start: Moment, val atObserverStart: Boolean) {
        var end: Moment? = null
            internal set

        /** Each silenced state Android gave the client, with when it was seen; the first is the open's. */
        val silenced = mutableListOf<Pair<Long, Boolean?>>()
    }

    private val sessions = ArrayDeque<Session>()
    private val timeline = ArrayDeque<String>()
    private val openRecordings = HashMap<Int, Session>()
    private val openCameras = HashMap<String, Session>()
    private var next = 1

    /**
     * Android's list of recordings [now] at [time]: a client not open before opens, one open and no longer listed
     * closes, and a change of silence is kept. [moment] is asked once per open or close, for that session's kind.
     */
    fun recordings(time: Long, now: List<Recording>, atObserverStart: Boolean = false, moment: (Kind) -> Moment) {
        val listed = now.associateBy { it.session }
        for ((session, open) in openRecordings.entries.toList()) {
            if (session !in listed) {
                open.end = moment(Kind.MIC)
                openRecordings.remove(session)
            }
        }
        for (recording in now) {
            val open = openRecordings[recording.session]
            if (open == null) {
                val session = Session(next++, Kind.MIC, recording.session.toString(), recording.source, moment(Kind.MIC), atObserverStart)
                session.silenced += time to recording.silenced
                openRecordings[recording.session] = session
                keep(session)
            } else if (open.silenced.last().second != recording.silenced) {
                open.silenced += time to recording.silenced
            }
        }
    }

    /** A camera became unavailable: in use by some app, or by the system. */
    fun cameraUnavailable(id: String, atObserverStart: Boolean = false, moment: (Kind) -> Moment) {
        if (id in openCameras) return
        val session = Session(next++, Kind.CAMERA, id, null, moment(Kind.CAMERA), atObserverStart)
        openCameras[id] = session
        keep(session)
    }

    /** A camera became available again; one never seen unavailable opens nothing. */
    fun cameraAvailable(id: String, moment: (Kind) -> Moment) {
        val open = openCameras.remove(id) ?: return
        open.end = moment(Kind.CAMERA)
    }

    /** A line of the timeline: a mode, the screen, the torch, a raw list; kept as given, the oldest dropped. */
    fun note(line: String) {
        timeline.addLast(line)
        while (timeline.size > bound) timeline.removeFirst()
    }

    fun clear() {
        sessions.clear()
        timeline.clear()
        openRecordings.clear()
        openCameras.clear()
    }

    private fun keep(session: Session) {
        sessions.addLast(session)
        while (sessions.size > bound) sessions.removeFirst()
    }

    /**
     * The dump's lines: every session, then the timeline. [name] gives the name a package may be shown by (the
     * spike's redaction on a phone: [SensorFormat.redacted]).
     */
    fun lines(name: (String) -> String): List<String> =
        sessions.map { SensorFormat.session(it, name) } + timeline.toList()
}

/**
 * The candidates of a session (ADR 0060, decision 2), ranked, never one named as known, in tiers: a foreground service
 * whose declared type is the session's sensor; the app in use (only while the screen is interactive); any other
 * foreground service; **one tier, its members equal,** an app whose screen was left within [RECENT_MS] and an app with an
 * accessibility service on; the assistant; and the keyboard in use (only while the screen is interactive). An app just
 * left comes before the assistant (BH2's spike, 2026-12-21: on Android 12 to 16 every recording from the background with
 * no service was the app just left, and the assistant's own background listening uses the wake-word source, which
 * Android never lists). An app just left and an accessibility service, which Android lets record in the background, are
 * equal until a fixture of the project's with an accessibility service is measured (the spike's review, finding 5): no
 * order is implied between them, and they are listed by package. Within the other tiers the latest first. An app that
 * Android says does not hold the sensor's permission goes below every one that does, still listed.
 */
object Candidates {
    /** The declared foreground service types (`ServiceInfo`) of the microphone and the camera. */
    const val TYPE_MICROPHONE = 128
    const val TYPE_CAMERA = 64

    /** How long after an app's screen was left it stays a candidate, in its tier. */
    const val RECENT_MS = 120_000L

    /** The reasons, by their tier: reasons of one tier are equal. */
    enum class Reason(val word: String, val tier: Int) {
        SERVICE_TYPED("fgs-typed", 1),
        IN_USE("in-use", 2),
        SERVICE("fgs", 3),
        RECENT("recently-used", EQUAL_TIER),
        ACCESSIBILITY("accessibility", EQUAL_TIER),
        ASSISTANT("assistant", 5),
        KEYBOARD("keyboard", 6),
    }

    /** The tier whose members are shown as equal. */
    const val EQUAL_TIER = 4

    /** A candidate: its package, every reason that names it, best first, and whether it holds the permission. */
    data class Candidate(val app: String, val reasons: List<Reason>, val granted: Boolean?) {
        /** Its tier: its best reason's. */
        val tier: Int get() = reasons.first().tier
    }

    /** What the ranking reads at one moment. */
    data class Input(
        val kind: SensorLog.Kind,
        val interactive: Boolean,
        /** Each package with an activity resumed and not stopped, with its latest resume. */
        val inUse: Map<String, Long>,
        /** Each package whose activity stopped within [RECENT_MS] of the moment, with when. */
        val recent: Map<String, Long> = emptyMap(),
        /** Each package with a foreground service running, its latest start and its services' declared types. */
        val services: Map<String, Pair<Long, Int>>,
        val assistant: String?,
        val accessibility: Set<String>,
        val keyboard: String?,
        /** Whether the package holds the session's permission (RECORD_AUDIO or CAMERA); null where not known. */
        val granted: (String) -> Boolean?,
        /** Packages that are never a candidate: Datapavan itself, which holds neither permission (ADR 0045, decision 3). */
        val never: Set<String> = emptySet(),
    )

    fun rank(input: Input): List<Candidate> {
        val typed = if (input.kind == SensorLog.Kind.MIC) TYPE_MICROPHONE else TYPE_CAMERA
        val found = LinkedHashMap<String, MutableSet<Reason>>()
        val latest = HashMap<String, Long>()
        fun add(app: String?, reason: Reason, time: Long = 0) {
            if (app.isNullOrEmpty() || app in input.never) return
            found.getOrPut(app) { sortedSetOf() } += reason
            latest[app] = maxOf(latest[app] ?: Long.MIN_VALUE, time)
        }
        for ((app, service) in input.services) {
            add(app, if (service.second and typed != 0) Reason.SERVICE_TYPED else Reason.SERVICE, service.first)
        }
        if (input.interactive) for ((app, resumed) in input.inUse) add(app, Reason.IN_USE, resumed)
        add(input.assistant, Reason.ASSISTANT)
        for (app in input.accessibility) add(app, Reason.ACCESSIBILITY)
        if (input.interactive) add(input.keyboard, Reason.KEYBOARD)
        for ((app, left) in input.recent) add(app, Reason.RECENT, left)
        return found.map { (app, reasons) -> Candidate(app, reasons.sortedWith(compareBy({ it.tier }, { it.ordinal })), input.granted(app)) }
            .sortedWith(
                compareBy<Candidate> { if (it.granted == false) 1 else 0 }
                    .thenBy { it.tier }
                    .thenByDescending { if (it.tier == EQUAL_TIER) 0L else latest[it.app] ?: Long.MIN_VALUE }
                    .thenBy { it.app },
            )
    }
}

/**
 * The apps in use and the foreground services from Android's usage events, read incrementally: each event applied
 * once, in order. An activity is in use from its `ACTIVITY_RESUMED` (1) to its `ACTIVITY_STOPPED` (23); a service runs
 * from its `FOREGROUND_SERVICE_START` (19) to its `FOREGROUND_SERVICE_STOP` (20); `DEVICE_SHUTDOWN` (26) and
 * `DEVICE_STARTUP` (27) end both. Simpler than ADR 0046's tracker (`UsageStates`), which the spike does not change.
 */
class UsageView {
    data class Event(val time: Long, val type: Int, val app: String, val className: String?)

    private val resumed = HashMap<Pair<String, String?>, Long>()
    private val services = HashMap<Pair<String, String?>, Long>()
    private val left = HashMap<String, Long>()

    fun apply(event: Event) {
        val key = event.app to event.className
        when (event.type) {
            RESUMED -> resumed[key] = event.time
            STOPPED -> {
                resumed.remove(key)
                left[event.app] = event.time
            }
            SERVICE_START -> services[key] = event.time
            SERVICE_STOP -> services.remove(key)
            SHUTDOWN, STARTUP -> {
                resumed.clear()
                services.clear()
            }
        }
    }

    /** Each package with an activity in use, and its latest resume. */
    fun inUse(): Map<String, Long> = resumed.entries.groupBy({ it.key.first }, { it.value }).mapValues { it.value.max() }

    /** Each running foreground service, by package and class, and when it started. */
    fun services(): Map<Pair<String, String?>, Long> = HashMap(services)

    /** Each package not in use whose screen was left within [within] before [now], and when. */
    fun recent(now: Long, within: Long): Map<String, Long> {
        val inUse = inUse().keys
        return left.filter { (app, time) -> app !in inUse && time in (now - within)..now }
    }

    companion object {
        const val RESUMED = 1
        const val STOPPED = 23
        const val SERVICE_START = 19
        const val SERVICE_STOP = 20
        const val SHUTDOWN = 26
        const val STARTUP = 27
    }
}

/** The dump's words (lab/sensor-log/check.py reads them). */
object SensorFormat {
    /** The project's own packages are named; every other package shows as `other` where redaction is on. */
    fun redacted(app: String): String = redacted(app, emptySet())

    /**
     * The same, with the packages a run names besides ([named]: on the maintainer's Galaxy A56, the call apps whose
     * calls the session measures, `sensor-start named=...`).
     */
    fun redacted(app: String, named: Set<String>): String = if (app.startsWith("org.visadahyu.") || app in named) app else "other"

    /** The packages of `named=a,b` among the dump's arguments, each a package name; others are ignored. */
    fun named(args: List<String>): Set<String> =
        args.filter { it.startsWith("named=") }
            .flatMap { it.removePrefix("named=").split(',') }
            .filter { PACKAGE.matches(it) }
            .toSet()

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun mode(mode: Int?): String = when (mode) {
        null -> "-"
        0 -> "NORMAL"
        1 -> "RINGTONE"
        2 -> "IN_CALL"
        3 -> "IN_COMMUNICATION"
        4 -> "CALL_SCREENING"
        5 -> "CALL_REDIRECT"
        6 -> "COMMUNICATION_REDIRECT"
        else -> "MODE_$mode"
    }

    fun source(source: Int?): String = when (source) {
        null -> "-"
        0 -> "DEFAULT"
        1 -> "MIC"
        5 -> "CAMCORDER"
        6 -> "VOICE_RECOGNITION"
        7 -> "VOICE_COMMUNICATION"
        9 -> "UNPROCESSED"
        10 -> "VOICE_PERFORMANCE"
        else -> "SOURCE_$source"
    }

    private fun flag(value: Boolean?, yes: String, no: String) = when (value) {
        null -> "-"
        true -> yes
        false -> no
    }

    /**
     * Candidates as `app/reason+reason/granted|denied|-/tier`, best first, `;` between; `-` for none. Candidates of one
     * tier with the same grant are equal where the tier is [Candidates.EQUAL_TIER].
     */
    fun candidates(candidates: List<Candidates.Candidate>, name: (String) -> String): String =
        candidates.joinToString(";") { c ->
            name(c.app) + "/" + c.reasons.joinToString("+") { it.word } + "/" +
                flag(c.granted, "granted", "denied") + "/" + c.tier
        }.ifEmpty { "-" }

    fun session(s: SensorLog.Session, name: (String) -> String): String {
        val end = s.end
        return buildString {
            append("sensor-session n=${s.n} kind=${s.kind.word} key=${s.key}")
            if (s.kind == SensorLog.Kind.MIC) append(" source=${source(s.source)}")
            append(" start=${s.start.time} end=${end?.time ?: "open"}")
            if (s.kind == SensorLog.Kind.MIC) {
                append(" silenced=" + s.silenced.joinToString("|") { "${it.first}:${it.second ?: "-"}" })
            }
            append(" screen_start=${flag(s.start.interactive, "on", "off")} lock_start=${flag(s.start.locked, "locked", "unlocked")}")
            append(" mode_start=${mode(s.start.mode)}")
            if (end != null) {
                append(" screen_end=${flag(end.interactive, "on", "off")} lock_end=${flag(end.locked, "locked", "unlocked")}")
                append(" mode_end=${mode(end.mode)}")
            }
            if (s.atObserverStart) append(" at_observer_start=true")
            append(" candidates=${candidates(s.start.candidates, name)}")
            if (end != null) append(" candidates_end=${candidates(end.candidates, name)}")
        }
    }
}
