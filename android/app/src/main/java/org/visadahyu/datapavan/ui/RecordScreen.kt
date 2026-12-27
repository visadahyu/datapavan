package org.visadahyu.datapavan.ui

import android.content.Context
import android.os.Build
import android.os.Process
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.DeviceCollector
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.record.RecordChoice
import org.visadahyu.datapavan.record.RecordedOp

/** What [RecordScreen] shows, read from the phone. */
private class Reading(val state: RecordChoice.State, val phone: GuidePhone)

/** The page's facts now: the permission, the yes, what the phone says of debugging; and whether it gives the record, asked for this copy's own use alone. */
private fun read(context: Context): Reading {
    val held = AndroidRecord.permitted(context)
    val choice = RecordChoice.now(context)
    val last = if (held && choice.answer == RecordChoice.Answer.YES) {
        AndroidRecord.of(context).of(context.packageName, Process.myUid(), RecordedOp.MICROPHONE)
    } else {
        null
    }
    return Reading(
        choice.state(held, last),
        GuidePhone(
            sdk = Build.VERSION.SDK_INT, maker = Build.MANUFACTURER, packageName = context.packageName, advanced = BuildConfig.ADVANCED,
            firstUser = Process.myUid() / PER_USER == 0, debugging = DeviceCollector(context).debugging(),
        ),
    )
}

/** `UserHandle.PER_USER_RANGE`. */
private const val PER_USER = 100_000

/**
 * "Android's record of last use" ([RecordGuide]), read again at each return to the page, as from Android's settings or from the computer. In no
 * build for Google Play, whose copy cannot have the permission.
 */
@Composable
internal fun RecordScreen(insets: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose { }
    }
    val reading by produceState<Reading?>(null, round) { value = withContext(Dispatchers.IO) { read(context.applicationContext) } }
    var steps by rememberSaveable { mutableStateOf(false) }
    var takingBack by rememberSaveable { mutableStateOf(false) }
    var trouble by rememberSaveable { mutableStateOf(false) }
    var leftOn by rememberSaveable { mutableStateOf(false) }
    var looked by rememberSaveable { mutableStateOf(false) }
    fun choose(show: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { RecordChoice.choose(context.applicationContext, show) }
            round++
        }
    }
    val act: (GuideAct) -> Unit = {
        when (it) {
            GuideAct.SHOW_STEPS -> steps = true
            GuideAct.SHOW_BACK -> takingBack = true
            GuideAct.SHOW_TROUBLE -> trouble = true
            GuideAct.CHECK -> round++
            GuideAct.LEAVE_ON -> leftOn = true
            GuideAct.LOOKED -> looked = true
            GuideAct.SHOW -> choose(true)
            GuideAct.STOP -> choose(false)
        }
    }
    val back: () -> Unit = {
        // Read once: from the next look on it is a permission that is not held.
        if (reading?.state == RecordChoice.State.GONE) RecordChoice.read(context.applicationContext)
        onBack()
    }
    androidx.activity.compose.BackHandler(onBack = back)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = back) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.record_page_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        val shown = reading ?: return@LazyColumn
        val page = RecordGuide.page(shown.state, shown.phone, RecordGuide.Asked(steps, trouble, leftOn, looked, takingBack))
        items(page) { Item(it, act) }
        // On a phone whose maker has not been seen to show these names, they are Android's (ADR 0054).
        item { AndroidLabelsNote(page.filterIsInstance<GuideItem.Line>().flatMap { it.labels }.distinct()) }
    }
}

@Composable
private fun Item(item: GuideItem, act: (GuideAct) -> Unit) {
    when (item) {
        is GuideItem.Heading -> Text(stringResource(item.words), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
        is GuideItem.Line -> {
            val values = item.text.map { isolateLtr(it) } + item.labels.map { quotedLabel(it) }
            Text(stringResource(item.words, *values.toTypedArray()), style = MaterialTheme.typography.bodyLarge)
        }
        is GuideItem.Command -> SelectionContainer {
            TextAsIs(item.line, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr))
        }
        is GuideItem.Button -> {
            val tag = Modifier.testTag("record-" + item.act.name.lowercase(java.util.Locale.ROOT).replace('_', '-'))
            if (item.main) Button(onClick = { act(item.act) }, modifier = tag) { Text(stringResource(item.words)) }
            else OutlinedButton(onClick = { act(item.act) }, modifier = tag) { Text(stringResource(item.words)) }
        }
    }
}
