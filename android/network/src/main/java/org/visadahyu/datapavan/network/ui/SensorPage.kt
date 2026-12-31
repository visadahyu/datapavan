package org.visadahyu.datapavan.network.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.activity.Told
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.HeldUse
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.safety.SayWrongLine

/** Which of the two pages is open: of [kind], for the uses with one of [only] in their list alone where that is asked for, of the last day or of one kept. */
internal data class SensorsAsked(
    val kind: SensorKind,
    val only: Set<String>? = null,
    /** The kept day shown, by its place among those the log keeps, today first; null for the last 24 hours. */
    val day: Int? = null,
    /** The newest use shown, by its number: one that begins while the page is open waits, so that no card moves under a finger. */
    val upTo: Long = Long.MAX_VALUE,
)

/** A day of the sealed history as the page shows it; [records] null while it is read ([reading]) and where the log is shut. */
internal data class SensorDay(val day: Long, val records: List<SensorRecord>? = null, val reading: Boolean = true)

/** What the section in "Now" and the two pages draw. Nothing of it says what an app sent (ADR 0061, decision 3a). */
internal data class SensorsView(
    /** The sensor log as last read; null while it is not, and while the VPN is off. */
    val now: SensorSnapshot? = null,
    /** Whether the VPN runs; null until the first reading, and after each clear: nothing is said of it then. */
    val running: Boolean? = null,
    val phone: SensorUses.Phone = SensorUses.Phone(emptyMap(), emptyMap(), 0, ZoneId.systemDefault()),
    /** ADR 0047's "Keep nothing on this phone". */
    val profile: Boolean = false,
    val sdk: Int = Build.VERSION.SDK_INT,
    val asked: SensorsAsked? = null,
    /** The days the connection log keeps, today first, and the one shown. */
    val days: List<Long> = emptyList(),
    val day: SensorDay? = null,
    /** How many of the uses counted for the notice "Now" had shown before it came to the screen ([SensorSnapshot.seen]). */
    val seen: Int = 0,
    /** Whether the notice of them is off and may be turned on. */
    val offersNotice: Boolean = false,
    /** Whether Android's own record is read, the optional mode being on (ADR 0060, decision 4). */
    val record: Boolean = false,
    /** Whether it can be read here at all: for the phone's first user alone, whom the computer's step reaches. */
    val recordable: Boolean = true,
    val actions: SensorActions = SensorActions(),
)

/** The taps: a page opened or changed, an app's history, and what the page's own buttons do ([Press]). */
internal class SensorActions(
    val onOpen: (SensorsAsked) -> Unit = {},
    val onApp: (packageName: String) -> Unit = {},
    val onPress: (Press) -> Unit = {},
    /** The section in "Now" stands on the screen, with as many uses counted ([SensorSnapshot.events]). */
    val onSeen: (events: Int) -> Unit = {},
)

/** The buttons of the two pages; [tag] names each for the emulator's checks. */
internal enum class Press(val tag: String) {
    BACK("sensor-back"), PRIVACY("sensor-privacy"), WHAT_TO_DO("sensor-what-to-do"), SHOW_ALL("sensor-show-all"), SHOW_NEW("sensor-show-new"),
    SEE_DAYS("sensor-see-days"), SEE_LAST_DAY("sensor-see-last-day"), EARLIER("sensor-earlier"), LATER("sensor-later"),
    WRONG("say-wrong"),
}

/** A part of a page, in the order it is drawn. */
internal sealed interface Part {
    data class Title(val say: Told) : Part
    data class Heading(val say: Told) : Part
    data class Line(val say: Told) : Part
    data class Button(val press: Press, val say: Say) : Part

    /** Said by a screen reader and not drawn. */
    data class Aloud(val say: Say) : Part
    data class Use(val card: SensorUses.Card) : Part
    data class NoTimes(val uses: SensorUses.Beside) : Part
}

/**
 * A page, "Microphone" or "Cameras", as its parts in order (ADR 0060, decisions 2, 3 and 6): a pure function, which the JVM tests hold.
 * **The safety words come first, open, for everybody alike, and above every button**: whoever is sent to the settings changes
 * several things at once, and someone else may have put an app on this phone. Then Android's own list, which may name the app;
 * what this page can tell and cannot; what one can do; and only then the uses.
 */
internal fun sensorPage(view: SensorsView, asked: SensorsAsked, open: Boolean, back: Int = R.string.history_back): List<Part> = buildList {
    val microphone = asked.kind == SensorKind.MICROPHONE
    fun line(words: Int, vararg with: Told) = add(Part.Line(Say(words, *with)))
    val android = Told.Number(androidVersion(view.sdk))
    add(Part.Title(Say(if (microphone) R.string.sensors_microphone else R.string.sensors_cameras)))
    line(R.string.sensor_safety)
    line(R.string.sensor_safety_other_ways)
    // Whether it is in use now stands right under them, where it is looked for (the maintainer, 2026-12-27): "Now"'s own line, which
    // names nobody. Not on the page of one app, where it would read as that app's, nor on a day kept.
    if (asked.only == null && asked.day == null && view.running == true) view.now?.let { inUseNow(it, asked.kind) }?.let { add(Part.Line(it)) }
    add(Part.Button(Press.BACK, Say(back)))
    // Names that were learned stay on their uses once the record is not read any more: then too the page does not say that Datapavan cannot tell.
    val named = view.record || SensorUses.named(view.now?.takeIf { asked.day == null }, view.day?.records.orEmpty().takeIf { asked.day != null }, asked.kind)
    if (view.sdk >= Build.VERSION_CODES.S) line(if (named) R.string.sensor_recorded_android_list else R.string.sensor_android_list) else line(R.string.sensor_android_no_list, android)
    add(Part.Button(Press.PRIVACY, Say(R.string.sensor_open_privacy)))
    line(if (named) R.string.sensor_recorded_which else R.string.sensor_which_app)
    if (!view.record && view.recordable) line(R.string.sensor_recorded_offer)
    line(if (microphone) R.string.sensor_not_on_screen_microphone else R.string.sensor_not_on_screen_camera)
    line(if (microphone) R.string.sensor_sent_microphone else R.string.sensor_sent_camera)
    add(Part.Button(Press.WHAT_TO_DO, Say(R.string.sensor_what_to_do)))
    if (open) {
        line(if (microphone) R.string.sensor_remember_microphone else R.string.sensor_remember_camera)
        line(R.string.sensor_look_installed_later)
        line(R.string.sensor_take_away)
    }
    asked.only?.let { only ->
        line(if (microphone) R.string.sensor_only_microphone else R.string.sensor_only_camera, Told.App(only.first()))
        add(Part.Button(Press.SHOW_ALL, Say(R.string.sensor_show_all)))
    }
    if (asked.day == null) lastDay(view, asked) else keptDay(view, asked, asked.day)
    limits(view)
    // After the limits: what the page cannot see is not a mistake, and whoever reads on knows it.
    add(Part.Button(Press.WRONG, Say(org.visadahyu.datapavan.shared.R.string.say_wrong_line)))
}

/** The uses of the last 24 hours, from the log in memory. */
private fun MutableList<Part>.lastDay(view: SensorsView, asked: SensorsAsked) {
    val microphone = asked.kind == SensorKind.MICROPHONE
    fun line(words: Int, vararg with: Told) = add(Part.Line(Say(words, *with)))
    if (view.running == false) line(R.string.sensors_vpn_off)
    val now = view.now
    if (now != null && view.running == true) {
        val since = SensorUses.time(sinceOf(now), view.phone)
        val sees = if (microphone) now.seesMicrophone else now.seesCameras
        val days = SensorUses.days(now.copy(uses = now.uses.filter { it.number <= asked.upTo }), asked.kind, asked.only, view.phone)
        val beside = SensorUses.beside(now, asked.kind, asked.only, view.phone)
        val waiting = waiting(now, asked)
        val begins = now.heldMs < HeldUse.DAY_MS
        if (!sees) line(R.string.sensors_not_told)
        // Over uses alone: with none to come it would promise some.
        if (days.isNotEmpty()) line(if (microphone) R.string.sensor_since_microphone else R.string.sensor_since_camera, since)
        if (begins) line(R.string.sensor_begins, since)
        if (days.isEmpty() && beside.isEmpty() && waiting == 0 && sees) {
            // A younger page leaves out what a call touched, so it does not say that nothing was seen; nor by that that something was.
            val all = now.showsAll(asked.kind)
            when {
                asked.only != null -> line(if (all) R.string.sensor_only_none else R.string.sensor_only_none_shown)
                // The line above gives the time.
                begins -> line(if (all) R.string.sensors_none_since_then else R.string.sensors_none_shown_then)
                else -> line(if (all) R.string.sensors_none_since else R.string.sensors_none_shown, since)
            }
            line(R.string.sensors_none_means)
        }
        if (!view.profile) line(R.string.sensor_holds)
        line(R.string.sensor_holds_call)
        if (!now.wide) line(R.string.sensor_six_hours)
        if (view.profile) line(R.string.sensor_profile)
        if (waiting > 0) {
            add(Part.Aloud(Say.many(R.plurals.sensor_new_waiting, waiting)))
            add(Part.Button(Press.SHOW_NEW, Say.many(R.plurals.sensor_show_new, waiting)))
        }
        if (asked.only == null) SensorUses.agree(now, asked.kind)?.let { add(Part.Line(it)) }
        for ((day, cards) in days) {
            add(Part.Heading(day))
            addAll(cards.map { Part.Use(it) })
        }
        if (beside.isNotEmpty()) {
            add(Part.Heading(Say(R.string.sensor_beside_title)))
            line(R.string.sensor_hour)
            line(R.string.sensor_beside_more)
            line(R.string.sensor_beside_history)
            addAll(beside.map { Part.NoTimes(it) })
        }
        now.dropped[asked.kind]?.let { add(Part.Line(Say.many(R.plurals.sensor_dropped, it))) }
    }
    if (view.days.isNotEmpty()) add(Part.Button(Press.SEE_DAYS, Say(R.string.sensor_see_days)))
}

/** How many uses of the page began since it was opened, or since they were last asked for: they wait for a tap. */
private fun waiting(now: SensorSnapshot, asked: SensorsAsked) =
    now.uses.count { it.kind == asked.kind && it.number > asked.upTo && SensorUses.has(it, asked.only) }

/** The newest use of [now] by its number, up to which a page that opens shows them. */
internal fun newest(now: SensorSnapshot): Long = now.uses.maxOfOrNull { it.number } ?: 0

/** Since when the uses shown can be: no longer than a day ago, by the wall clock. */
internal fun sinceOf(now: SensorSnapshot): Long = now.taken - now.heldMs.coerceAtMost(HeldUse.DAY_MS)

/** One day of the sealed history. */
private fun MutableList<Part>.keptDay(view: SensorsView, asked: SensorsAsked, index: Int) {
    val microphone = asked.kind == SensorKind.MICROPHONE
    fun line(words: Int, vararg with: Told) = add(Part.Line(Say(words, *with)))
    val day = view.days.getOrNull(index)
    if (day != null) add(Part.Heading(Say(if (microphone) R.string.sensor_day_microphone else R.string.sensor_day_camera, Told.Date(day))))
    if (index + 1 < view.days.size) add(Part.Button(Press.EARLIER, Say(R.string.history_earlier)))
    if (index > 0) add(Part.Button(Press.LATER, Say(R.string.history_later)))
    add(Part.Button(Press.SEE_LAST_DAY, Say(R.string.sensor_see_last_day)))
    if (view.days.size == 1) line(R.string.log_one_day_calls)
    val shown = view.day?.takeIf { it.day == day } ?: return
    val records = shown.records
    if (records == null) {
        line(if (shown.reading) R.string.history_reading else R.string.history_closed)
        return
    }
    val record = records.filterIsInstance<SensorRecord.Day>().firstOrNull()?.let { SensorUses.record(it, asked.kind, asked.only, view.phone) }
    when {
        // With one day kept its record is never written, which the line above says.
        index == 0 && view.days.size > 1 -> line(R.string.sensor_day_today)
        record == null && index > 0 -> line(R.string.sensor_day_no_record)
    }
    if (record != null && (record.counted != null || record.lists.isNotEmpty())) {
        add(Part.Heading(Say(R.string.sensor_beside_title)))
        line(R.string.sensor_day_no_times)
        record.counted?.let { add(Part.Line(it)) }
        if (record.lists.isNotEmpty()) {
            line(R.string.sensor_day_lists)
            line(R.string.sensor_beside_history)
        }
        addAll(record.lists.map { Part.NoTimes(it) })
    }
    if (record != null && record.running.isNotEmpty()) {
        add(Part.Heading(Say(R.string.sensor_day_running)))
        addAll(record.running.map { Part.NoTimes(it) })
    }
    record?.leftOut?.let { add(Part.Line(it)) }
    val cards = SensorUses.cards(records, shown.day, asked.kind, asked.only, view.phone)
    if (cards.isEmpty()) {
        line(if (asked.only == null) R.string.sensor_day_none else R.string.sensor_only_none)
        line(R.string.sensors_none_means)
    }
    addAll(cards.map { Part.Use(it) })
}

/** What the pages cannot see, the same on both and on every phone of one version of Android alike. */
private fun MutableList<Part>.limits(view: SensorsView) {
    add(Part.Heading(Say(R.string.sensor_limits_title)))
    if (view.profile) {
        add(
            Part.Line(
                if (view.sdk >= Build.VERSION_CODES.S) Say(org.visadahyu.datapavan.shared.R.string.profile_limit_sensors)
                else Say(org.visadahyu.datapavan.shared.R.string.profile_limit_sensors_no_list, Told.Number(androidVersion(view.sdk))),
            ),
        )
    }
    val before12 = view.sdk < Build.VERSION_CODES.S
    for (words in listOfNotNull(
        R.string.sensor_limit_inferred, R.string.sensor_limit_vpn, R.string.sensor_limit_other_users, R.string.sensor_limit_control,
        R.string.sensor_limit_installed_later, R.string.sensor_limit_phone_call, R.string.sensor_limit_call_state.takeIf { before12 },
        R.string.sensor_limit_app_call, R.string.sensor_limit_wake_word, R.string.sensor_limit_playback, R.string.sensor_limit_headset,
        R.string.sensor_limit_face_unlock, R.string.sensor_limit_android_10.takeIf { view.sdk < Build.VERSION_CODES.R },
        R.string.sensor_limit_recorded_through.takeIf { view.record }, R.string.sensor_limit_recorded_added.takeIf { view.record },
        R.string.sensor_limit_recorded_system.takeIf { view.record }, R.string.sensor_limit_recorded_makers.takeIf { view.record },
    )) add(Part.Line(Say(words)))
}

/** Android's version as people know it, for the two that keep no list of their own. */
private fun androidVersion(sdk: Int): Int = if (sdk <= Build.VERSION_CODES.Q) 10 else 11

/** How many apps of a use's first group show before the user asks for the others; those of the second always do. */
internal const val FIRST_APPS = 5

/** In place of a kept day's index, for the last 24 hours. */
private const val LAST_DAY = -1

/** Where the uses begin among [parts], below what the top of the page always says: where a tap for another day leads. */
internal fun usesFrom(parts: List<Part>): Int = parts.indexOfFirst { it is Part.Button && it.press == Press.WHAT_TO_DO } + 1

/** Whether [view] has what the page [asked] for shows, or knows that there is none: the first reading since it came to the screen, or its day. */
internal fun settled(view: SensorsView, asked: SensorsAsked): Boolean = if (asked.day == null) view.running != null else view.day?.reading == false

/** The page [asked] for, over "Now" as an app's history is. */
@Composable
internal fun SensorPage(view: SensorsView, asked: SensorsAsked, back: Int = R.string.history_back) {
    var open by rememberSaveable { mutableStateOf(false) }
    val parts = remember(view, asked, open, back) { sensorPage(view, asked, open, back) }
    val title = stringOf(Say(if (asked.kind == SensorKind.MICROPHONE) R.string.sensors_microphone else R.string.sensors_cameras), view)
    // The days' buttons stand under and above uses of any number, so each leads to the day it asks for, not to wherever the last one ended.
    val list = rememberLazyListState()
    // The line is the last of the page, and may be in no row that is drawn once the uses are back above it.
    val leave = backAtTheLine(settled(view, asked)) { list.scrollToItem(parts.lastIndex) }
    var day by rememberSaveable { mutableStateOf(asked.day ?: LAST_DAY) }
    LaunchedEffect(asked.day) {
        if (day != (asked.day ?: LAST_DAY)) {
            day = asked.day ?: LAST_DAY
            list.scrollToItem(usesFrom(parts))
        }
    }
    LazyColumn(
        state = list,
        modifier = Modifier.safeDrawingPadding().testTag("sensor-page").semantics { paneTitle = title },
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(parts, key = { i, part -> if (part is Part.Use) "use ${part.card.number}" else "part $i" }) { _, part ->
            when (part) {
                is Part.Title -> Text(
                    stringOf(part.say, view), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                is Part.Heading -> Text(
                    stringOf(part.say, view), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
                is Part.Line -> Text(stringOf(part.say, view), style = MaterialTheme.typography.bodyMedium)
                is Part.Button -> PageButton(part, view) {
                    if (part.press == Press.WRONG) leave()
                    if (part.press == Press.WHAT_TO_DO) open = !open else view.actions.onPress(part.press)
                }
                is Part.Aloud -> Aloud(stringOf(part.say, view))
                is Part.Use -> UseCard(part.card, view)
                is Part.NoTimes -> Card(Modifier.fillMaxWidth().testTag("sensor-beside")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (say in part.uses.lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
                        Apps(part.uses.apps, view)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageButton(part: Part.Button, view: SensorsView, onClick: () -> Unit) {
    if (part.press == Press.WRONG) return SayWrongLine(onClick)
    val modifier = Modifier.testTag(part.press.tag)
    if (part.press == Press.BACK) TextButton(onClick, modifier) { Text(stringOf(part.say, view)) } else OutlinedButton(onClick, modifier) { Text(stringOf(part.say, view)) }
}

/** [text] is said once, politely, as this first stands on the page, and is not drawn: a use begins, and no card moves. */
@Composable
private fun Aloud(text: String) {
    val first = remember { text }
    Box(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = first
        },
    )
}

@Composable
private fun UseCard(card: SensorUses.Card, view: SensorsView) {
    val heading = stringOf(card.heading, view)
    // A screen reader goes from heading to heading, past the day's own.
    val withDay = card.day?.let { "${stringOf(it, view)}. $heading" }
    Card(Modifier.fillMaxWidth().testTag("sensor-card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                heading, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics {
                    heading()
                    if (withDay != null) contentDescription = withDay
                },
            )
            for (say in card.lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
            card.record?.let { record ->
                for (say in record.lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
                for (app in record.apps) AppLine(app, null, view)
                for (say in record.after) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
            }
            Apps(card.apps, view)
        }
    }
}

/** The two groups: of the first the rest shows when it is asked for, of the second every app has its own line. */
@Composable
private fun Apps(apps: SensorUses.Apps, view: SensorsView) {
    var all by rememberSaveable { mutableStateOf(false) }
    for (say in apps.before) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
    if (apps.asOf != null) Text(stringOf(apps.asOf, view), style = MaterialTheme.typography.bodySmall)
    val shown = if (all) apps.active else apps.active.take(FIRST_APPS)
    for (app in shown) AppLine(app, apps.count, view)
    if (shown.size < apps.active.size) {
        TextButton({ all = true }, Modifier.testTag("sensor-more-apps")) {
            Text(stringOf(Say.many(R.plurals.sensor_show_apps, apps.active.size - shown.size), view))
        }
    }
    for (say in apps.between) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
    for (app in apps.anyTime) AppLine(app, apps.count, view)
    for (say in apps.after) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
}

/**
 * One app of a list: why it is there and how it came first, its name and package after, all in one size, with no number, colour or
 * icon. A tap opens its own history, the same as anywhere else. One that is not on the phone any more has its package's name alone.
 * [of]: how many possible apps the list has, for a screen reader; null for an app by Android's record, of which the sentence above it tells.
 */
@Composable
private fun AppLine(app: SensorUses.Listed, of: Int?, view: SensorsView) {
    val onPhone = view.phone.apps[app.app]
    val oneOf = of?.let { stringOf(Say.many(R.plurals.sensor_one_of, it), view) }
    val opens = if (onPhone == null) Modifier else Modifier.clickable(role = Role.Button) { view.actions.onApp(app.app) }
    Box(
        Modifier.fillMaxWidth().then(opens).semantics(mergeDescendants = true) { if (oneOf != null) stateDescription = oneOf }.heightIn(min = 48.dp).padding(vertical = 4.dp).testTag("sensor-app"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column {
            for (say in app.lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
            Text(stringOf(SensorUses.name(app.app, view.phone), view), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
