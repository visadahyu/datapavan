package org.visadahyu.datapavan.network.sensors

import java.util.EnumSet

/** What a session's candidates rest on. */
enum class Basis {
    /** No reading of the usage events covers the session's start yet: one comes within seconds, a minute with the screen off. */
    NOT_YET,

    /** Android's usage events around the session's start. */
    EVENTS,

    /** Datapavan has no usage access, so it cannot tell which apps were in use or ran a service. */
    NO_ACCESS,

    /** The phone was not unlocked yet since it started, and Android gives no usage events before that. */
    LOCKED,

    /** Android refused to give its usage events, though Datapavan has the access. */
    REFUSED,

    /** The history's word for what no reading had told yet as the log ended, or which would tell of a call. */
    NOT_TOLD,
}

/** What a screen says of a session's app; the words themselves are strings of their own (ADR 0060, decisions 2 and 6). */
enum class Said {
    /** The candidates come in a moment. */
    NOT_YET,

    /** That it may be one of these; the pages claim no order of them. */
    ONE_OF_THESE,

    /** The apps there were, none of which holds the sensor's permission: it was none of them, or Android let one without. */
    NONE_MAY,

    /**
     * "No candidate: the system or an app Android lets record without these", never "no app". It may be an app of another profile
     * too, as for the two above: the pages say so on every phone alike, since a line that shows only where there is one would tell of a
     * hidden space.
     */
    NO_CANDIDATE,

    /** That the apps cannot be told without usage access, with the way to give it; never "no candidate". */
    NO_USAGE_ACCESS,

    /** That Android tells no app's use before the phone's first unlock. */
    BEFORE_UNLOCK,

    /** That it was not told which apps were in use; never that usage access is missing. */
    NOT_ANSWERED,
}

/** Why an app is a candidate, in the order of the tiers; reasons of one [tier] are equal, with no order between them. */
enum class Reason(val tier: Int) {
    /** It runs a foreground service that declares the session's sensor as its type. */
    SERVICE_OF_SENSOR(1),

    /** It is on screen: ADR 0046's "in use", without its grace. */
    IN_USE(2),

    /** It runs another foreground service. */
    SERVICE(3),

    /** It left the screen within [Candidates.RECENT_MS]: Android may still let it start a recording. */
    JUST_LEFT(Candidates.EQUAL_TIER),

    /** It has an accessibility service on, which Android lets record in the background. */
    ACCESSIBILITY(Candidates.EQUAL_TIER),

    /** It is the phone's assistant. */
    ASSISTANT(5),

    /** It is the keyboard in use, which can type by voice. */
    KEYBOARD(6);

    companion object {
        /**
         * What the phone was set to, not what the app did: by these an app can use a sensor at any time, so they do not say when
         * a use was, and the day's record may keep them (ADR 0060, decision 3). The others say that the app was active as a use
         * began, and the connections beside them when that was.
         */
        val AT_ANY_TIME: Set<Reason> = setOf(ACCESSIBILITY, ASSISTANT, KEYBOARD)
    }
}

/**
 * An app that may have used the sensor: its package, every reason that names it, and whether it holds the permission. In a
 * day's record, which has no times, only those of [Reason.AT_ANY_TIME]: that it was active as well is not kept, so none may be
 * read as "only these".
 */
data class Candidate(val app: String, val reasons: Set<Reason>, val granted: Boolean) {
    /** Its best reason's tier, of those kept, 0 where none is; members of [Candidates.EQUAL_TIER] with the same [granted] are shown as equal. */
    val tier: Int get() = reasons.minOfOrNull { it.tier } ?: 0
}

/**
 * Which apps may have used the sensor, ranked, and what the ranking rests on. **Never one named as known** (ADR 0060,
 * decision 2): a list of one is still inferred. Without usage events there is no candidate at all, as decision 8 has it,
 * since the apps that would come first are the ones not known.
 */
data class Inferred(
    val basis: Basis,
    /** Most likely first. */
    val candidates: List<Candidate> = emptyList(),
    /** How many less likely ones the bound left out ([Candidates.MOST]). */
    val more: Int = 0,
) {
    val said: Said
        get() = when (basis) {
            Basis.NOT_YET -> Said.NOT_YET
            Basis.NO_ACCESS -> Said.NO_USAGE_ACCESS
            Basis.LOCKED -> Said.BEFORE_UNLOCK
            Basis.REFUSED, Basis.NOT_TOLD -> Said.NOT_ANSWERED
            Basis.EVENTS -> when {
                candidates.isEmpty() -> Said.NO_CANDIDATE
                candidates.none { it.granted } -> Said.NONE_MAY
                else -> Said.ONE_OF_THESE
            }
        }
}

/** [app] in place of all of these, being the one that Android's own record had: with why the log has it in its list too, if it has. */
internal fun Inferred.only(app: String) = Inferred(Basis.EVENTS, listOf(candidates.find { it.app == app } ?: Candidate(app, emptySet(), granted = true)))

/**
 * The candidates of several uses told of as one: every app that was one of any of them, first the one in most of them, then
 * the one ranked higher where it was; an app without the permission after all that have it, as ever. Of one use alone it is
 * that use's own list.
 */
internal class Names() {
    private class Place(val granted: Boolean, var uses: Int = 0, var ranks: Int = 0, val reasons: EnumSet<Reason> = EnumSet.noneOf(Reason::class.java))

    private val places = LinkedHashMap<String, Place>()
    private var basis: Basis? = null
    private var more = 0

    constructor(of: Names) : this() {
        add(of)
    }

    /** One more use's. */
    fun add(inferred: Inferred): Names {
        inferred.candidates.forEachIndexed { rank, one -> add(one.app, one.granted, 1, rank, one.reasons) }
        return known(inferred.basis, inferred.more)
    }

    fun add(other: Names): Names {
        for ((app, place) in other.places) add(app, place.granted, place.uses, place.ranks, place.reasons)
        return other.basis?.let { known(it, other.more) } ?: this
    }

    private fun add(app: String, granted: Boolean, uses: Int, ranks: Int, reasons: Set<Reason>) {
        val place = places.getOrPut(app) { Place(granted) }
        place.uses += uses
        place.ranks += ranks
        place.reasons += reasons
    }

    /** The apps of one use known are the apps of all: where those of others are not, they are not told apart. */
    private fun known(basis: Basis, more: Int): Names {
        val now = this.basis
        if (now == null || now == Basis.NOT_YET || basis == Basis.EVENTS) this.basis = basis
        this.more = maxOf(this.more, more)
        return this
    }

    fun inferred(): Inferred {
        val ranked = places.entries.sortedWith(
            compareBy<Map.Entry<String, Place>> { !it.value.granted }.thenByDescending { it.value.uses }
                .thenBy { it.value.ranks.toDouble() / it.value.uses }.thenBy { it.key },
        ).map { (app, place) -> Candidate(app, place.reasons, place.granted) }
        return Inferred(basis ?: Basis.NOT_TOLD, ranked.take(Candidates.MOST), more + (ranked.size - Candidates.MOST).coerceAtLeast(0))
    }
}

/** What an app's settings name at a session's start besides its usage events, by package; null or empty where not read. */
data class Named(
    val assistant: String? = null,
    val accessibility: Set<String> = emptySet(),
    val keyboard: String? = null,
    /** Whether Android's own record may be read: its permission is held and the person said yes in the app (ADR 0060, decision 4). */
    val record: Boolean = false,
)

/**
 * A moment, by the wall clock and by the time since the phone started, when two recordings ran at once and Android gave
 * one of them sound and the other silence; [silenced], which of the two the session is.
 */
data class Contest(val wall: Long, val elapsed: Long, val interactive: Boolean, val silenced: Boolean)

/** What the ranking asks of the phone. */
internal interface Phone {
    /** Datapavan's own package, never a candidate: it holds neither permission (ADR 0045, decision 3). */
    val own: String

    /** Whether [app] holds the permission [kind] needs. */
    fun granted(app: String, kind: SensorKind): Boolean

    /** The foreground service types [service] declares in its manifest (`ServiceInfo`), 0 for none. */
    fun types(service: Service): Int
}

/** A session's question, which app: asked once for a recording or a camera in use, at its start. */
internal data class Question(
    val kind: SensorKind,
    val wall: Long,
    val interactive: Boolean,
    val named: Named,
    /** What was answered already, where only [contests] came since. */
    val ranked: Inferred,
    val contests: List<Contest>,
)

/** The answer to a [Question]: the apps of its start, ranked, and for each of its contests the app Android favoured then. */
internal data class Answer(val ranked: Inferred, val favoured: List<String?>)

/**
 * The candidates of a session and their order (ADR 0060, decision 2), pure functions the JVM tests hold. The order is
 * the one BH2's spike measured (docs/spikes/2026-12-bh2-sensor-log.md): the tiers of [Reason], in each the latest first,
 * and an app that does not hold the sensor's permission below every one that does, still listed. An app just left and an
 * accessibility service share a tier and are equal, listed by package: which comes first waits for a lab app with an
 * accessibility service.
 */
internal object Candidates {
    /** `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` and `_CAMERA` (API 30). */
    const val TYPE_MICROPHONE = 128
    const val TYPE_CAMERA = 64

    /** The tier whose members are equal. */
    const val EQUAL_TIER = 4

    /** How long after an app left the screen it stays a candidate. */
    const val RECENT_MS = 120_000L

    /**
     * How long after a session's start an app that comes on screen or starts a service is still its candidate: an activity
     * that records as it is created does so before Android has it on screen (the spike's `act-mic` on Android 11).
     */
    const val SETTLE_MS = 2_000L

    /** The reasons by which an app may go on using a sensor, from one use of it to the next. */
    private val LASTING = setOf(Reason.SERVICE_OF_SENSOR, Reason.IN_USE, Reason.SERVICE, Reason.ACCESSIBILITY)

    /**
     * Whether one app may have made two uses that follow each other at once, by the candidates of each: the same comes first
     * of those that hold the permission, or one was there both times for the same reason; [anyReason] will do for a use begun
     * in or near the phone's own call, which takes the screen from whatever had it. The assistant and the keyboard are among
     * the candidates of nearly every use, so they say nothing. Where the apps of either are not known, it may.
     */
    fun mayBeOneApp(one: Inferred, next: Inferred, anyReason: Boolean): Boolean {
        if (one.basis != Basis.EVENTS || next.basis != Basis.EVENTS) return true
        val able = one.candidates.filter { it.granted }
        val then = next.candidates.filter { it.granted }.associateBy { it.app }
        if (able.isEmpty() && then.isEmpty()) return true
        if (able.isNotEmpty() && able.first().app == then.keys.firstOrNull()) return true
        return able.any { app ->
            val later = then[app.app]?.reasons ?: return@any false
            if (anyReason) app.reasons.any { it in LASTING } && later.any { it in LASTING || it == Reason.JUST_LEFT } else app.reasons.any { it in LASTING && it in later }
        }
    }

    /** The most candidates kept for a session. */
    const val MOST = 32

    /** [question] answered from the apps [around] a moment: its candidates ranked, and for each contest who had the sound. */
    fun infer(question: Question, around: (Long, Boolean) -> Apps, phone: Phone): Answer {
        val ranked = question.ranked.takeIf { it.basis == Basis.EVENTS }
            ?: rank(question.kind, question.interactive, around(question.wall, question.interactive), question.named, phone)
        return Answer(ranked, question.contests.map { favoured(ranked.candidates, it.interactive, around(it.wall, it.interactive), phone) })
    }

    fun rank(kind: SensorKind, interactive: Boolean, apps: Apps, named: Named, phone: Phone): Inferred {
        val sensor = if (kind == SensorKind.MICROPHONE) TYPE_MICROPHONE else TYPE_CAMERA
        val found = HashMap<String, EnumSet<Reason>>()
        val latest = HashMap<String, Long>()
        fun add(app: String?, reason: Reason, time: Long = Long.MIN_VALUE) {
            if (app.isNullOrEmpty() || app == phone.own) return
            found.getOrPut(app) { EnumSet.noneOf(Reason::class.java) } += reason
            latest[app] = maxOf(latest[app] ?: Long.MIN_VALUE, time)
        }
        for ((service, since) in apps.services) {
            add(service.app, if (phone.types(service) and sensor != 0) Reason.SERVICE_OF_SENSOR else Reason.SERVICE, since)
        }
        if (interactive) for ((app, since) in apps.inUse) add(app, Reason.IN_USE, since)
        for ((app, left) in apps.left) add(app, Reason.JUST_LEFT, left)
        for (app in named.accessibility) add(app, Reason.ACCESSIBILITY)
        add(named.assistant, Reason.ASSISTANT)
        if (interactive) add(named.keyboard, Reason.KEYBOARD)
        val ranked = found.map { (app, reasons) -> Candidate(app, reasons, phone.granted(app, kind)) }.sortedWith(
            compareBy<Candidate> { !it.granted }
                .thenBy { it.tier }
                .thenByDescending { if (it.tier == EQUAL_TIER) 0L else latest.getValue(it.app) }
                .thenBy { it.app },
        )
        return Inferred(Basis.EVENTS, ranked.take(MOST), (ranked.size - MOST).coerceAtLeast(0))
    }

    /**
     * Of [candidates], the app Android gives sound to when two record at once: the one on screen, or with none there the
     * one whose foreground service started last, one of the microphone's type before another [doc: "Sharing audio
     * input"]. Null where none of them is either.
     */
    fun favoured(candidates: List<Candidate>, interactive: Boolean, apps: Apps, phone: Phone): String? {
        val able = candidates.filter { it.granted }.map { it.app }.toSet()
        if (interactive) apps.inUse.filterKeys { it in able }.maxByOrNull { it.value }?.let { return it.key }
        return apps.services.filterKeys { it.app in able }
            .maxWithOrNull(compareBy({ phone.types(it.key) and TYPE_MICROPHONE }, { it.value }))?.key?.app
    }

    /**
     * Two sessions at once have the same candidates, so one of them would name the wrong app first: the one Android gave
     * sound ranks [favoured] first, and the one it silenced ranks the others before it (the spike, "Two apps at once").
     */
    fun contested(candidates: List<Candidate>, favoured: String?, silenced: Boolean): List<Candidate> {
        val app = candidates.firstOrNull { it.app == favoured } ?: return candidates
        val others = candidates - app
        if (!silenced) return listOf(app) + others
        val (able, not) = others.partition { it.granted }
        return able + app + not
    }
}
