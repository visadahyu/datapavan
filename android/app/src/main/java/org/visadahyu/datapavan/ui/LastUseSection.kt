package org.visadahyu.datapavan.ui

import android.content.Context
import android.content.pm.PackageManager
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Process
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.LastUse
import org.visadahyu.datapavan.audit.LastUseReader
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.record.RecordChoice
import org.visadahyu.datapavan.record.RecordedOp

/** What an app's page has of Android's record: its sentences; or, where the mode is not on, one line and the way to the page about it. */
internal sealed interface LastUseShown {
    data class Lines(val lines: List<LastUse.Line>) : LastUseShown
    data object NotHere : LastUseShown
    data object Offer : LastUseShown
    data object Nothing : LastUseShown
}

private fun read(context: Context, app: AppFacts, shares: List<String>): LastUseShown = when {
    Process.myUid() / 100_000 != 0 -> LastUseShown.Nothing
    RecordChoice.now(context).state(AndroidRecord.permitted(context)) != RecordChoice.State.ON -> LastUseShown.Offer
    else -> LastUseReader(context).read(app, shares)?.let(LastUseShown::Lines) ?: LastUseShown.NotHere
}

/**
 * The card "Last use of the microphone, cameras and clipboard" on an app's page (ADR 0060, decision 4), read each time the page shows it and
 * at each return to it, and gone with it. In no build for Google Play. [shares], the other apps with this one's identity; [held], what the card said
 * when another page opened over this one; [onHow] opens the page about the record.
 */
@Composable
internal fun LastUseSection(app: AppFacts, shares: List<String>, held: Held, onHow: () -> Unit) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose { }
    }
    val shown by produceState(held.lastUse, app.packageName, round) {
        value = withContext(Dispatchers.IO) { read(context.applicationContext, app, shares) }
        held.lastUse = value
    }
    val now = shown
    if (now == null || now == LastUseShown.Nothing) return
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("last-use")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.last_title), style = MaterialTheme.typography.titleSmall)
            when (now) {
                is LastUseShown.Lines -> now.lines.forEach { Text(words(it), style = MaterialTheme.typography.bodyMedium) }
                LastUseShown.NotHere -> Text(stringResource(R.string.record_not_here), style = MaterialTheme.typography.bodyMedium)
                LastUseShown.Offer -> Text(stringResource(R.string.last_offer), style = MaterialTheme.typography.bodyMedium)
                LastUseShown.Nothing -> Unit
            }
            if (now !is LastUseShown.Lines) TextButton(onClick = onHow, modifier = Modifier.testTag("last-use-how")) { Text(stringResource(R.string.last_see_how)) }
        }
    }
}

@Composable
private fun words(line: LastUse.Line): String {
    val locale = LocalConfiguration.current.locales[0]
    val values = buildList {
        line.of?.let { add(stringResource(sensor(it))) }
        line.at?.let { add(if (line.form == LastUse.Form.DAY) dayText(it, locale) else timeText(it, locale)) }
        line.forMs?.let { add(lengthText(it, locale)) }
        if (line.names.isNotEmpty()) add(line.names.map { isolate(it) }.joinedForUser())
        line.android?.let { add(isolateLtr(it)) }
    }
    return stringResource(line.words, *values.toTypedArray())
}

@StringRes
private fun sensor(op: RecordedOp) = when (op) {
    RecordedOp.MICROPHONE -> R.string.last_microphone
    RecordedOp.CAMERA -> R.string.last_cameras
    RecordedOp.CLIPBOARD -> R.string.last_clipboard_name
}

private fun dayText(at: Long, locale: Locale) = DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(at))
private fun timeText(at: Long, locale: Locale) = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, locale).format(Date(at))

/** A length in hours and minutes, or in seconds where it is under a minute, rounded down: it lasted that at the least. */
private fun lengthText(ms: Long, locale: Locale): String {
    val (hours, minutes) = ms / 3_600_000 to ms / 60_000 % 60
    val measures = when {
        ms < 60_000 -> listOf(Measure(ms / 1_000, MeasureUnit.SECOND))
        hours == 0L -> listOf(Measure(minutes, MeasureUnit.MINUTE))
        minutes == 0L -> listOf(Measure(hours, MeasureUnit.HOUR))
        else -> listOf(Measure(hours, MeasureUnit.HOUR), Measure(minutes, MeasureUnit.MINUTE))
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).formatMeasures(*measures.toTypedArray())
}

internal const val ADVANCED_PACKAGE = "org.visadahyu.datapavan.advanced"

/** On Datapavan Advanced's page in Datapavan Basic, where its key is genuine: whether it has the permission, as a fact (ADR 0045, decision 2). */
@Composable
internal fun AdvancedRecordLine(packageName: String) {
    val context = LocalContext.current
    val has = remember(packageName) { context.packageManager.checkPermission(AndroidRecord.PERMISSION, packageName) == PackageManager.PERMISSION_GRANTED }
    Text(stringResource(if (has) R.string.last_advanced_has else R.string.last_advanced_has_not), style = MaterialTheme.typography.bodyMedium)
}
