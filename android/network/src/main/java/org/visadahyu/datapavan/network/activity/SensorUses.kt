package org.visadahyu.datapavan.network.activity

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.visadahyu.datapavan.labels.OtherAppResources
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.Recorded
import org.visadahyu.datapavan.network.sensors.SeenUse
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.sensors.SensorUse.Silence

/** What a screen says, before its language: a sentence, or what stands in one. */
internal sealed interface Told {
    /** A time of day by the wall clock, on the phone's own clock of 12 or 24 hours. */
    data class Time(val wall: Long) : Told

    /** A local day (days since 1970), as a date. */
    data class Date(val day: Long) : Told

    /** A length of time, in milliseconds. */
    data class Length(val ms: Long) : Told

    /** An app's name on this phone, or what stands for it where it has none here. */
    data class App(val packageName: String) : Told

    /** A package's own name, which no app can choose as it likes once another has it. */
    data class Package(val name: String) : Told

    /** Datapavan's own number: Android's version, or how many. */
    data class Number(val of: Int) : Told
}

/** A sentence: its words, and what stands in them; [many], where the first of these is how many, by which the words go. */
internal data class Say(@StringRes val words: Int, val with: List<Told> = emptyList(), @PluralsRes val many: Int? = null) : Told {
    constructor(@StringRes words: Int, vararg with: Told) : this(words, with.toList())

    companion object {
        fun many(@PluralsRes words: Int, count: Int, vararg with: Told) = Say(0, listOf(Told.Number(count)) + with, words)
    }
}

/**
 * The uses of the microphone and the cameras as the two pages show them (ADR 0060, decisions 2, 3 and 6), from the log's
 * [SensorSnapshot] or from a kept day's [SensorRecord]s: pure functions, so that the JVM tests hold every word. **None of them takes
 * what an app sent** (ADR 0061, decision 3a), and none names an app outside a list that says what it is.
 */
internal object SensorUses {
    /** An app in a list: [why] it is there and how it came to the phone, which stand before its name. */
    data class Listed(val app: String, val lines: List<Say>)

    /**
     * The apps of one use, or of several told together, in two groups, so that none that is there at any time looks like the one that
     * did it: those [active] then, and those that can use the sensor [anyTime]. [before] says what the first is, [between] what the
     * second is; [after], what holds of both.
     */
    data class Apps(
        val before: List<Say>,
        val active: List<Listed>,
        val between: List<Say>,
        val anyTime: List<Listed>,
        val after: List<Say>,
        /** Of which moment the reasons of the first group are, once over them; null where none is told. */
        val asOf: Say?,
    ) {
        val count: Int get() = active.size + anyTime.size
    }

    /** One use: its heading, with [day] before it for a screen reader where it says none; its lines; what Android's own record has; and the log's own apps. */
    data class Card(val number: Long, val day: Told?, val heading: Say, val lines: List<Say>, val record: Named?, val apps: Apps)

    /**
     * What Android's own record tells of a use, with the optional mode on (ADR 0060, decision 4), which stands before the log's own list and never in it:
     * the sentence, the apps it is of, if any, and where that list lacks one of them.
     */
    data class Named(val lines: List<Say>, val apps: List<Listed>, val after: List<Say> = emptyList())

    /** Uses with no time, told together; [lines] say for how long, of a kept day. */
    data class Beside(val lines: List<Say>, val apps: Apps)

    /** The cards of one day under its heading. */
    data class DayCards(val day: Told, val cards: List<Card>)

    /**
     * What this phone says of an app now: how it is called, by which UID its history opens, and whether it came with the phone; and the packages of its
     * maker's that run under the same UID ([shares]), of which Android's record can have the use under this one's name.
     */
    data class OnPhone(val label: String?, val uid: Int, val withPhone: Boolean, val shares: List<String> = emptyList()) {
        companion object {
            /** By the name the app gives itself, made one short line: it could else write lines of the page, another app's package among them. */
            fun of(label: CharSequence, uid: Int, withPhone: Boolean, shares: List<String> = emptyList()) =
                OnPhone(OtherAppResources.clean(label.toString().replace(LINES, " ")).takeIf { it.isNotBlank() }, uid, withPhone, shares)

            /** The line and paragraph separators, which are no control characters. */
            private val LINES = Regex("[\u2028\u2029]")
        }
    }

    /** How a list calls [app], always with its package: an app can call itself "Phone". */
    fun name(app: String, phone: Phone): Told =
        if (phone.apps[app]?.label == null) Told.Package(app) else Say(R.string.sensor_app_named, Told.App(app), Told.Package(app))

    /** Which way a camera looks, by its id: `CameraCharacteristics.LENS_FACING`. */
    enum class Facing { FRONT, BACK, OTHER }

    /** What the words need of the phone: its apps by package, those not on it any more left out, its cameras, and today. */
    class Phone(val apps: Map<String, OnPhone>, val cameras: Map<String, Facing>, val now: Long, val zone: ZoneId) {
        val today: Long = dayOf(now)

        fun dayOf(wall: Long): Long = Instant.ofEpochMilli(wall).atZone(zone).toLocalDate().toEpochDay()
        fun midnight(day: Long): Long = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Every app that a page may have to name. */
    fun apps(now: SensorSnapshot): Set<String> = (now.uses.map { it.inferred } + now.beside.map { it.inferred }).packages() + now.uses.flatMap { it.recorded?.apps.orEmpty() }

    fun apps(records: List<SensorRecord>): Set<String> = records.flatMap {
        when (it) {
            is SensorRecord.Session -> listOf(it.inferred)
            is SensorRecord.Day -> it.touched.map { one -> one.inferred } + it.running.map { one -> one.inferred }
        }
    }.packages() + records.mapNotNull { (it as? SensorRecord.Session)?.recorded }

    private fun List<Inferred>.packages() = flatMapTo(HashSet()) { all -> all.candidates.map { it.app } }

    private fun Inferred.has(only: Set<String>?) = only == null || candidates.any { it.app in only }

    /** Whether one of [only] is in the list of [use], or is an app that Android's record has for it. */
    fun has(use: SeenUse, only: Set<String>?) = use.inferred.has(only) || only != null && use.recorded?.apps.orEmpty().any { it in only }

    /** Whether [now], or the [records] of a day kept, has an app of [kind] by Android's own record. */
    fun named(now: SensorSnapshot?, records: List<SensorRecord>?, kind: SensorKind): Boolean =
        now != null && (now.uses.any { it.kind == kind && it.recorded?.apps.orEmpty().isNotEmpty() } || now.beside.any { it.kind == kind && it.recorded }) ||
            records.orEmpty().any {
                when (it) {
                    is SensorRecord.Session -> it.kind == kind && it.recorded != null
                    is SensorRecord.Day -> it.touched.any { one -> one.kind == kind && one.recorded } || it.running.any { one -> one.kind == kind && one.recorded }
                }
            }

    /**
     * Over the uses of [kind] on the page for which Android's record has one app: how many they are, and in how many of them the log's own list, made
     * without that record, had it too. It goes by the cards alone, never by what a call touched.
     */
    fun agree(now: SensorSnapshot, kind: SensorKind): Say? {
        val one = now.uses.filter { it.kind == kind && it.recorded?.answer == Recorded.Answer.ONE && it.inferred.basis == Basis.EVENTS }
        if (one.isEmpty()) return null
        return Say(R.string.sensor_recorded_agree, Told.Number(one.size), Told.Number(one.count { use -> use.inferred.candidates.any { it.app in use.recorded?.apps.orEmpty() } }))
    }

    /** The uses of [kind] that [now] tells of, by the day each lies in, the newest first; with one of [only] in their list, where that is asked for. */
    fun days(now: SensorSnapshot, kind: SensorKind, only: Set<String>?, phone: Phone): List<DayCards> =
        now.uses.filter { it.kind == kind && has(it, only) }.asReversed().map { use ->
            // The day it ended in, or today; of one with no end that is told, the day it began in.
            val day = phone.dayOf((if (use.running) null else use.end ?: use.start)?.wall ?: phone.now)
            day to card(use, day, phone)
        }.groupBy({ it.first }, { it.second }).toSortedMap(reverseOrder()).map { (day, cards) -> DayCards(dayAlone(day, phone), cards) }

    /** Those of [kind] with no time. */
    fun beside(now: SensorSnapshot, kind: SensorKind, only: Set<String>?, phone: Phone): List<Beside> =
        now.beside.filter { it.kind == kind && it.inferred.has(only) }.map { Beside(emptyList(), timeless(kind, it.inferred, it.recorded, phone, ofDay = false)) }

    private fun card(use: SeenUse, day: Long, phone: Phone): Card {
        val (start, end) = use.start to use.end
        fun at(side: SeenUse.Side) = within(side.wall, day, phone)
        val heading = when {
            start != null && end != null && start.by == Edge.LOG -> Say(R.string.sensor_already, at(start), at(end))
            start != null && end != null -> between(start.wall, end.wall, use.lengthMs ?: 0, phone)
            use.running -> when {
                start == null -> Say(R.string.sensor_running_since_call)
                start.by == Edge.LOG -> Say(R.string.sensor_already_running, at(start))
                else -> Say(R.string.sensor_running, at(start))
            }
            end != null -> Say(R.string.sensor_until, at(end))
            start != null -> Say(R.string.sensor_from, at(start))
            else -> Say(R.string.sensor_beside_title)
        }
        val lines = listOfNotNull(
            use.camera?.let { camera(it, phone) },
            // Of one that ran already how it began was not seen.
            start?.takeIf { it.by != Edge.LOG }?.let { screen(it.interactive, it.locked, end?.interactive) },
            use.pieces?.let { pieces(use.kind, it) },
            when (use.during) {
                SeenUse.During.NO -> null
                SeenUse.During.PARTLY -> Say(R.string.sensor_call_part)
                SeenUse.During.THROUGHOUT -> Say(R.string.sensor_call)
                SeenUse.During.MAYBE -> Say(R.string.sensor_call_maybe)
            },
            // How long is told once it is over: while it runs the number would change each second.
            silence(use.silence, use.silencedMs?.takeIf { !use.running }),
            source(use.source),
        )
        val front = use.camera != null && phone.cameras[use.camera] == Facing.FRONT && start?.locked == true
        val record = recorded(use.kind, use.recorded, use.recordWaits, use.inferred, phone)
        // Of one that lost an edge to a call the app that Android's record has stands alone.
        val alone = use.recorded?.answer == Recorded.Answer.ONE && (start == null || end == null && !use.running)
        val apps = if (alone) NONE else listed(use.kind, use.inferred, phone, front, moment(start?.by, use.pieces == 1), forgotten = start == null, named = record?.apps.orEmpty().isNotEmpty())
        return Card(use.number, dayAlone(day, phone).takeIf { heading.words !in SAYS_ITS_DAY }, heading, lines, record, apps)
    }

    /** No list at all. */
    private val NONE = Apps(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), asOf = null)

    private fun one(kind: SensorKind) = if (kind == SensorKind.MICROPHONE) R.string.sensor_recorded_one_microphone else R.string.sensor_recorded_one_camera

    /** Android's record in words; null where it was not read. [inferred], the log's own list, which stands below and may lack the app. */
    private fun recorded(kind: SensorKind, told: Recorded?, waits: Boolean, inferred: Inferred, phone: Phone): Named? {
        val later = Say(R.string.sensor_recorded_later)
        if (told == null) return if (waits) Named(listOf(later), emptyList()) else null
        val microphone = kind == SensorKind.MICROPHONE
        val words = when (told.answer) {
            Recorded.Answer.ONE -> one(kind)
            Recorded.Answer.PART -> R.string.sensor_recorded_part
            Recorded.Answer.SEVERAL -> if (microphone) R.string.sensor_recorded_several_microphone else R.string.sensor_recorded_several_camera
            Recorded.Answer.BESIDE -> if (microphone) R.string.sensor_recorded_beside_microphone else R.string.sensor_recorded_beside_camera
            Recorded.Answer.SILENT -> R.string.sensor_recorded_silent
            Recorded.Answer.UNSETTLED -> R.string.sensor_recorded_unsettled
        }
        val lacks = inferred.basis == Basis.EVENTS && told.apps.any { app -> inferred.candidates.none { it.app == app } }
        return Named(
            listOfNotNull(Say(words), later.takeIf { waits }), told.apps.map { app(Candidate(it, emptySet(), granted = true), kind, phone) },
            shared(told.apps, phone) + listOfNotNull(Say(if (told.apps.size == 1) R.string.sensor_recorded_not_listed else R.string.sensor_recorded_not_all_listed).takeIf { lacks }),
        )
    }

    /** That it can also have been one of those that share the identity of [apps]: Android books what names no app under the first of them. */
    private fun shared(apps: List<String>, phone: Phone): List<Say> =
        (apps.flatMap { phone.apps[it]?.shares.orEmpty() } - apps.toSet()).distinct().sorted().map { Say(R.string.sensor_recorded_shared, Told.Package(it)) }

    /**
     * Of which moment what the apps did is: the lists of a use's pieces are one, so an app that came on the screen at the last of them is
     * not said to have been there as the first began; and of one in use already ([by] the log) Datapavan did not see how it began.
     */
    private fun moment(by: Edge?, onePiece: Boolean) = when {
        by == Edge.LOG -> R.string.sensor_as_first_seen
        onePiece -> R.string.sensor_as_it_began
        else -> R.string.sensor_as_it_began_or_later
    }

    /** The headings that begin with their own day. */
    private val SAYS_ITS_DAY = setOf(R.string.sensor_when, R.string.sensor_when_days)

    /** The uses of [kind] with their times in the [records] of the kept [day], the newest first. */
    fun cards(records: List<SensorRecord>, day: Long, kind: SensorKind, only: Set<String>?, phone: Phone): List<Card> =
        records.filterIsInstance<SensorRecord.Session>().filter { it.kind == kind && it.inferred.has(only) }.sortedByDescending { it.start.wall }.mapIndexed { i, use ->
            val (start, end) = use.start to use.end
            val heading = if (start.by == Edge.LOG) {
                Say(R.string.sensor_already, Told.Time(start.wall), Told.Time(end.wall))
            } else {
                Say(R.string.sensor_when, Told.Date(day), Told.Time(start.wall), Told.Time(end.wall), Told.Length(end.wall - start.wall))
            }
            val lines = listOfNotNull(
                Say(R.string.sensor_before_midnight).takeIf { start.by == null },
                Say(R.string.sensor_after_midnight).takeIf { end.by == null },
                use.camera?.let { camera(it, phone) },
                start.interactive?.takeIf { start.by != Edge.LOG }?.let { on -> screen(on, start.locked == true, end.interactive) },
                silence(use.silence, null),
                source(use.source),
                Say(R.string.sensor_vpn_stopped).takeIf { end.by == Edge.LOG },
            )
            val front = use.camera != null && phone.cameras[use.camera] == Facing.FRONT && start.locked == true
            // The log does not say of how many pieces a use is.
            val moment = moment(start.by, onePiece = false)
            val record = recorded(kind, use.recorded?.let { Recorded(Recorded.Answer.ONE, listOf(it)) }, waits = false, use.inferred, phone)
            Card(i.toLong(), Told.Date(day).takeIf { start.by == Edge.LOG }, heading, lines, record, listed(kind, use.inferred, phone, front, moment, forgotten = false, named = record != null))
        }

    /** What a kept day's record says of [kind] beside the uses with times. */
    data class DayRecord(val counted: Say?, val lists: List<Beside>, val running: List<Beside>, val leftOut: Say?)

    fun record(day: SensorRecord.Day, kind: SensorKind, only: Set<String>?, phone: Phone): DayRecord {
        val (uses, minutes) = if (kind == SensorKind.MICROPHONE) day.recordings to day.microphoneMinutes else day.cameras to day.cameraMinutes
        fun length(minutes: Int) = Told.Length(minutes * 60_000L)
        fun told(@StringRes words: Int, minutes: Int) = Say(words, length(minutes)).takeIf { minutes > 0 }
        return DayRecord(
            Say.many(R.plurals.sensor_day_calls, uses, length(minutes)).takeIf { uses > 0 && only == null },
            day.touched.filter { it.kind == kind && it.inferred.has(only) }.map {
                Beside(
                    listOfNotNull(
                        told(R.string.sensor_day_outside, it.outsideMinutes), told(R.string.sensor_day_maybe, it.maybeMinutes),
                        told(R.string.sensor_day_silent, it.silencedMinutes),
                    ),
                    timeless(kind, it.inferred, it.recorded, phone, ofDay = true),
                )
            },
            day.running.filter { it.kind == kind && it.inferred.has(only) }.map { Beside(emptyList(), timeless(kind, it.inferred, it.recorded, phone, ofDay = true)) },
            Say.many(R.plurals.sensor_day_left_out, day.leftOut).takeIf { day.leftOut > 0 },
        )
    }

    /**
     * The apps of uses that have no time, of which only what the phone was set to is kept: **the one place that decides which of them a
     * page lists.** Every app that was a candidate is; but where Android's own record has one ([recorded]) that app stands alone (the maintainer,
     * 2026-12-26).
     */
    private fun timeless(kind: SensorKind, inferred: Inferred, recorded: Boolean, phone: Phone, ofDay: Boolean): Apps =
        if (recorded) Apps(listOf(Say(one(kind))), inferred.candidates.map { app(it, kind, phone) }, emptyList(), emptyList(), shared(inferred.candidates.map { it.app }, phone), asOf = null)
        else listed(kind, inferred, phone, front = false, moment = null, forgotten = true, ofDay = ofDay)

    /**
     * The two groups of [inferred]. [front]: a front camera that began with the phone locked; [moment]: the words for when the apps did what
     * is told of them; [forgotten]: what they did as it began is not told, since that was in a call; [named]: Android's record stands above it with an
     * app, so that it says only what it is, and no more who it may have been.
     */
    private fun listed(
        kind: SensorKind, inferred: Inferred, phone: Phone, front: Boolean, @StringRes moment: Int?, forgotten: Boolean, ofDay: Boolean = false, named: Boolean = false,
    ): Apps {
        val why = when (inferred.basis) {
            Basis.EVENTS -> null
            Basis.NOT_YET -> R.string.sensor_not_yet
            Basis.NO_ACCESS -> R.string.sensor_no_access
            Basis.LOCKED -> R.string.sensor_before_unlock
            Basis.REFUSED, Basis.NOT_TOLD -> R.string.sensor_not_learned
        }
        val android = Say(R.string.sensor_face_unlock).takeIf { front && !named }
        if (why != null) return Apps(listOf(Say(why)), emptyList(), emptyList(), emptyList(), listOfNotNull(android), asOf = null)
        val microphone = kind == SensorKind.MICROPHONE
        val (any, active) = inferred.candidates.partition(::atAnyTime)
        // Of those that can at any time none comes first: in the order of their names, which ranks nothing.
        val inOrder = any.sortedWith(compareBy({ (phone.apps[it.app]?.label ?: it.app).lowercase() }, { it.app }))
        val before = when {
            named -> listOf(if (active.isEmpty()) R.string.sensor_own_list_none else R.string.sensor_own_list)
            // Where what they did is not kept, one of the others may have been active too.
            active.isEmpty() -> if (forgotten && any.isNotEmpty()) emptyList() else listOf(R.string.sensor_none_active)
            active.none { it.granted } -> listOf(if (microphone) R.string.sensor_none_may_microphone else R.string.sensor_none_may_camera)
            active.size + inferred.more == 1 -> listOf(if (ofDay) R.string.sensor_may_be_one_day else R.string.sensor_may_be_one)
            else -> listOf(if (ofDay) R.string.sensor_may_be_day else R.string.sensor_may_be)
        }
        val between = when {
            any.isEmpty() -> emptyList()
            else -> listOfNotNull(
                when {
                    ofDay -> if (microphone) R.string.sensor_any_time_day_microphone else R.string.sensor_any_time_day_camera
                    active.isEmpty() || named -> if (microphone) R.string.sensor_any_time_alone_microphone else R.string.sensor_any_time_alone_camera
                    else -> if (microphone) R.string.sensor_any_time_microphone else R.string.sensor_any_time_camera
                },
                R.string.sensor_any_time_permission.takeIf { any.any { !it.granted } },
                // Else an app that was active then would look as if it were there for its setting alone (ADR 0060, amended on 2026-12-25).
                R.string.sensor_active_too.takeIf { forgotten },
            )
        }
        return Apps(
            before.map { Say(it) }, active.map { app(it, kind, phone) }, between.map { Say(it) }, inOrder.map { app(it, kind, phone) },
            listOfNotNull(
                android, Say(R.string.sensor_or_android).takeIf { !named && forgotten && active.isEmpty() && any.isNotEmpty() },
                Say.many(R.plurals.sensor_more_apps, inferred.more).takeIf { inferred.more > 0 },
            ),
            asOf = moment?.takeIf { active.any { it.reasons.isNotEmpty() } }?.let { Say(it) },
        )
    }

    /** Whether [app] is there for what the phone was set to alone, and not for anything it did then: the second group. */
    fun atAnyTime(app: Candidate): Boolean = app.reasons.isNotEmpty() && Reason.AT_ANY_TIME.containsAll(app.reasons)

    /** Each line is of the time of the use: a service may have been turned off since, or its app be gone. */
    private fun app(one: Candidate, kind: SensorKind, phone: Phone): Listed {
        val microphone = kind == SensorKind.MICROPHONE
        val shown = Reason.IN_USE in one.reasons
        val service = Reason.SERVICE_OF_SENSOR in one.reasons
        val why = one.reasons.sorted().map { reason ->
            when (reason) {
                Reason.IN_USE -> R.string.sensor_why_screen
                Reason.SERVICE_OF_SENSOR -> if (shown) {
                    if (microphone) R.string.sensor_why_ran_microphone else R.string.sensor_why_ran_camera
                } else {
                    if (microphone) R.string.sensor_why_service_microphone else R.string.sensor_why_service_camera
                }
                Reason.SERVICE -> if (shown || service) R.string.sensor_why_ran else R.string.sensor_why_service
                Reason.JUST_LEFT -> R.string.sensor_why_left
                Reason.ACCESSIBILITY -> R.string.sensor_why_accessibility
                Reason.ASSISTANT -> R.string.sensor_why_assistant
                Reason.KEYBOARD -> R.string.sensor_why_keyboard
            }
        }
        // Its lack clears nobody: Android takes a permission given once back as soon as the app is gone.
        val permission = (if (microphone) R.string.sensor_no_permission_microphone else R.string.sensor_no_permission_camera).takeIf { !one.granted }
        val came = phone.apps[one.app]?.let { if (it.withPhone) R.string.sensor_came_with_phone else R.string.sensor_installed_later }
        return Listed(one.app, (why + listOfNotNull(permission, came)).map { Say(it) })
    }

    private fun camera(id: String, phone: Phone) = Say(
        when (phone.cameras[id]) {
            Facing.FRONT -> R.string.sensor_camera_front
            Facing.BACK -> R.string.sensor_camera_back
            else -> R.string.sensor_camera_other
        },
    )

    private fun screen(on: Boolean, locked: Boolean, onAtEnd: Boolean?) = Say(
        when {
            !on -> if (onAtEnd == false) R.string.sensor_screen_off_both else R.string.sensor_screen_off
            onAtEnd == false -> R.string.sensor_screen_off_end
            locked -> R.string.sensor_screen_locked
            else -> R.string.sensor_screen_on
        },
    )

    private fun pieces(kind: SensorKind, count: Int) =
        Say.many(if (kind == SensorKind.MICROPHONE) R.plurals.sensor_pieces_microphone else R.plurals.sensor_pieces_camera, count).takeIf { count > 1 }

    private fun silence(silence: Silence?, ms: Long?) = when (silence) {
        null, Silence.NEVER -> null
        Silence.THROUGHOUT -> Say(R.string.sensor_silence_all)
        Silence.PARTLY -> if (ms != null && ms > 0) Say(R.string.sensor_silence_for, Told.Length(ms)) else Say(R.string.sensor_silence_part)
    }

    /** `MediaRecorder.AudioSource.VOICE_COMMUNICATION` and `VOICE_RECOGNITION`, which any app can ask for. */
    private fun source(source: Int?) = when (source) {
        VOICE_COMMUNICATION -> Say(R.string.sensor_source_call)
        VOICE_RECOGNITION -> Say(R.string.sensor_source_speech)
        else -> null
    }

    /** "Today, 10:05 to 10:20 (15 min)", or over midnight with both days. */
    private fun between(from: Long, until: Long, length: Long, phone: Phone): Say {
        val (first, last) = phone.dayOf(from) to phone.dayOf(until)
        if (first == last) return Say(R.string.sensor_when, dayAlone(first, phone), Told.Time(from), Told.Time(until), Told.Length(length))
        return Say(R.string.sensor_when_days, dayAlone(first, phone), Told.Time(from), dayWithin(last, phone), Told.Time(until), Told.Length(length))
    }

    /** A time in a sentence of the day [of]: with its own day, where that is another. */
    private fun within(wall: Long, of: Long, phone: Phone): Told {
        val day = phone.dayOf(wall)
        return if (day == of) Told.Time(wall) else Say(R.string.sensor_day_time, dayWithin(day, phone), Told.Time(wall))
    }

    /** A time beside no day: with its own, unless it is today's. */
    fun time(wall: Long, phone: Phone): Told = within(wall, phone.today, phone)

    private fun dayAlone(day: Long, phone: Phone): Told = when (day) {
        phone.today -> Say(R.string.sensor_today)
        phone.today - 1 -> Say(R.string.sensor_yesterday)
        else -> Told.Date(day)
    }

    private fun dayWithin(day: Long, phone: Phone): Told = when (day) {
        phone.today -> Say(R.string.sensor_today_within)
        phone.today - 1 -> Say(R.string.sensor_yesterday_within)
        else -> Told.Date(day)
    }

    private const val VOICE_RECOGNITION = 6
    private const val VOICE_COMMUNICATION = 7
}
