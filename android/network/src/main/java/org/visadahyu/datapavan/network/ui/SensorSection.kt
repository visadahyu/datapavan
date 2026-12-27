package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.activity.Told
import org.visadahyu.datapavan.network.sensors.HeldUse
import org.visadahyu.datapavan.network.sensors.ScreenOffLine
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.summary.SensorLine
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/** What the section says: of each sensor its lines, under the button that opens its page, and then the time while the screen was off. */
internal data class SensorRows(val title: Say, val rows: List<Pair<SensorKind, List<Say>>>, val lines: List<Say>)

/**
 * The section "Microphone and cameras" of "Now" (ADR 0060, decision 3), as a pure function the JVM tests hold. **No app is named in
 * it**: a name beside "Microphone" in a short line is read as the answer. The number counts the uses that have a card on the page.
 * With "Now" opened for one app ([only]) it has the way to the uses with that app in their list, and no number, which would read as that app's.
 */
internal fun sensorRows(view: SensorsView, only: Set<String>?): SensorRows {
    if (only != null) return SensorRows(Say(R.string.sensors_of_app), SensorKind.entries.map { it to emptyList() }, emptyList())
    val now = view.now?.takeIf { view.running == true }
    val rows = SensorKind.entries.map { kind -> kind to now?.let { sensorLines(it, kind, view.phone) }.orEmpty() }
    val new = now?.let { it.events - view.seen }?.takeIf { it > 0 }?.let { Say.many(R.plurals.sensors_new, it) }
    val notice = Say(R.string.sensors_notice).takeIf { now != null && view.offersNotice }
    return SensorRows(
        Say(R.string.sensors_title), rows,
        listOfNotNull(Say(R.string.sensors_vpn_off).takeIf { view.running == false }, new) + now?.let(::whileOff).orEmpty() + listOfNotNull(notice),
    )
}

/**
 * The time while the screen was off. Begun within the last fifty minutes ([SensorSnapshot.exact]), to the minute, with what phone calls had apart. Else, or where the screen was off more
 * than once since the last unlock, as the summary says it ([SensorLine]), the same for every such time whether a call was in it or not; and
 * Android's silence in a sentence of its own, which is why a notice can come with no such line.
 */
private fun whileOff(now: SensorSnapshot): List<Say> {
    val off = now.screenOff?.takeIf { now.exact && it.until != null } ?: return now.line?.let(::whileOff).orEmpty()
    val length = Told.Length(checkNotNull(off.until) - off.from)
    fun told(words: Int, ms: Long, vararg before: Told) = Say(words, *before, Told.Length(ms)).takeIf { ms > 0 }
    val used = listOfNotNull(told(R.string.sensors_off_microphone, off.microphoneMs, length), told(R.string.sensors_off_camera, off.cameraMs, length))
    val calls = listOfNotNull(told(R.string.sensors_off_calls_microphone, off.callMicrophoneMs), told(R.string.sensors_off_calls_camera, off.callCameraMs))
    val silent = told(if (used.isEmpty() && calls.isEmpty()) R.string.sensors_off_silent_alone else R.string.sensors_off_silent, off.silencedMs)
    val all = used + calls + listOfNotNull(silent)
    // "In that time" says which only after a line that does.
    return if (used.isEmpty() && all.isNotEmpty()) listOf(Say(R.string.sensors_off, length)) + all else all
}

private fun whileOff(line: ScreenOffLine): List<Say> {
    val used = SensorLine.of(line)
    val silent = Say(R.string.sensors_off_silent_up_to, SensorLine.span(line.silent)).takeIf { line.silent > 0 }
    if (used == null && silent == null) return emptyList()
    // Not the words that the summary has here, which send the reader to "Now".
    return listOfNotNull(used ?: Say(R.string.sensors_off, SensorLine.span(line.minutes)), silent, Say(R.string.now_sensors_calls))
}

/** That the microphone or a camera is in use now; null where it is not, or where Android does not tell it. */
internal fun inUseNow(now: SensorSnapshot, kind: SensorKind): Say? {
    val (sees, inUse) = if (kind == SensorKind.MICROPHONE) now.seesMicrophone to now.microphone else now.seesCameras to now.cameras
    return when (inUse.takeIf { sees }) {
        SensorSnapshot.InUse.SILENCED -> Say(R.string.sensors_now_silenced)
        SensorSnapshot.InUse.YES -> Say(R.string.sensors_now)
        SensorSnapshot.InUse.NO, null -> null
    }
}

private fun sensorLines(now: SensorSnapshot, kind: SensorKind, phone: SensorUses.Phone): List<Say> {
    val (sees, inUse) = if (kind == SensorKind.MICROPHONE) now.seesMicrophone to now.microphone else now.seesCameras to now.cameras
    if (!sees) return listOf(Say(R.string.sensors_not_told))
    val since = SensorUses.time(sinceOf(now), phone)
    val count = now.uses.count { it.kind == kind }
    // A use without its times is in no count, and a younger log may leave one out: then nothing says that none was seen.
    val none = if (now.showsAll(kind) && now.beside.none { it.kind == kind }) R.string.sensors_none_since else R.string.sensors_none_shown
    return listOfNotNull(
        inUseNow(now, kind),
        when {
            // One that runs and is not counted yet, having begun in a call, is told by the line above.
            count == 0 -> Say(none, since).takeIf { inUse == SensorSnapshot.InUse.NO }
            now.heldMs >= HeldUse.DAY_MS -> Say.many(R.plurals.sensors_uses_day, count)
            else -> Say.many(R.plurals.sensors_uses_since, count, since)
        },
        Say(R.string.sensors_none_means).takeIf { count == 0 && inUse == SensorSnapshot.InUse.NO },
    )
}

/** The section, in "Now" and in an app's history, where [only] are the app's packages. */
@Composable
internal fun SensorSection(view: SensorsView, only: Set<String>?) {
    val section = sensorRows(view, only)
    // Looked at once a part of it stands on the screen. That it was placed says nothing of that: a list makes a row ready before it comes
    // there, and in "Now" the section is a part of the first row, which can be longer than the screen: names without an answer
    // stand above it.
    var stood by remember { mutableStateOf(false) }
    if (only == null && stood) view.now?.let { now -> LaunchedEffect(now.events, view.seen) { view.actions.onSeen(now.events) } }
    Column(Modifier.testTag("now-sensors").onGloballyPositioned { if (!stood) stood = it.boundsInWindow().height > 0 }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringOf(section.title, view), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for ((kind, lines) in section.rows) {
            val microphone = kind == SensorKind.MICROPHONE
            OutlinedButton(
                onClick = { view.actions.onOpen(SensorsAsked(kind, only, upTo = view.now?.let(::newest) ?: Long.MAX_VALUE)) },
                modifier = Modifier.testTag(if (microphone) "now-microphone" else "now-cameras"),
            ) { Text(stringOf(Say(if (microphone) R.string.sensors_microphone else R.string.sensors_cameras), view)) }
            for (say in lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
        }
        for (say in section.lines) Text(stringOf(say, view), style = MaterialTheme.typography.bodyMedium)
    }
}

/** What [told] is in the app's language: times by the phone's own clock, each value isolated from the sentence around it. */
@Composable
internal fun stringOf(told: Told, view: SensorsView): String = when (told) {
    is Say -> {
        // The values of a sentence are few and always as many: each is asked for in its order.
        val with = told.with.map<Told, Any> { if (it is Told.Number) it.of else stringOf(it, view) }.toTypedArray()
        val many = told.many
        if (many == null) stringResource(told.words, *with) else pluralStringResource(many, with.first() as Int, *with)
    }
    is Told.Time -> isolate(android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(Date(told.wall)))
    is Told.Date -> isolate(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(view.phone.midnight(told.day))))
    is Told.Length -> isolate(duration(told.ms))
    is Told.App -> view.phone.apps[told.packageName]?.label?.let(::isolate) ?: isolateLtr(told.packageName)
    is Told.Package -> isolateLtr(told.name)
    is Told.Number -> told.of.toString()
}
