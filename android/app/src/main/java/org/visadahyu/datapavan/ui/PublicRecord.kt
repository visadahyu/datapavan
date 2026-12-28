package org.visadahyu.datapavan.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.ProofRefusal
import org.visadahyu.datapavan.audit.RecordEdition
import org.visadahyu.datapavan.audit.RecordReader
import org.visadahyu.datapavan.audit.RecordReading
import org.visadahyu.datapavan.audit.RecordState

/**
 * Whether the files on this phone are in the public record of releases (ADR 0062): this copy, as a sign alone, since it
 * checks itself; the other edition, seen from outside; and the imported data pack. No colour of alarm, no notification and
 * nothing on the overview: what a state asks of the user stands in its words. Read when the page opens and at each return to it:
 * the page itself sends the user away, to a proof or to the other edition. Until that reading is done, what was read before ([held]) stands.
 */
@Composable
internal fun RecordSection(held: Held) {
    val context = LocalContext.current.applicationContext
    val reader = remember { RecordReader(context) }
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round += 1
        onPauseOrDispose { }
    }
    val reading by produceState(held.record, round) {
        // The page's first showing is a return too, and the reading is that one's.
        if (round > 0) {
            value = withContext(Dispatchers.IO) { reader.read() }
            held.record = value
        }
    }
    // By its name, so that it is still there after a look at "If Datapavan is wrong", which asks for what Datapavan said, or a rotation.
    var outcome by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            outcome = null
            scope.launch {
                try {
                    val refusal = withContext(Dispatchers.IO) { reader.import(uri) }
                    outcome = refusal?.name ?: IMPORTED
                    if (refusal == null) round += 1
                } finally {
                    importing = false
                }
            }
        }
    }
    Column(Modifier.testTag("record"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(R.string.record_title)
        Text(stringResource(R.string.record_intro), style = MaterialTheme.typography.bodyMedium)
        when (val now = reading) {
            null -> Text(stringResource(R.string.record_reading), style = MaterialTheme.typography.bodyMedium)
            else -> {
                Part(stringResource(R.string.record_own), "record-own", ownLines(now.own, now.ownEdition))
                for ((edition, state) in now.others) Part(edition.label, "record-other", otherLines(state, edition))
                now.pack?.let { (number, state) -> Part(stringResource(R.string.record_pack), "record-pack", packLines(number, state)) }
            }
        }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !importing, modifier = Modifier.testTag("record-import")) {
            Text(stringResource(R.string.record_import))
        }
        outcome?.let(::proofOutcomeText)?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("record-outcome")) }
    }
}

@Composable
private fun Part(title: String, tag: String, lines: List<String>) {
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for (line in lines) Text(line, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A line of the section: its text and what fills it, resolved by the caller. [count] picks a plural's form. */
internal data class RecordLine(val text: Int, val arguments: List<Any> = emptyList(), val count: Int? = null)

/** What is said of this copy, which checks itself here. */
internal fun ownRecordLines(state: RecordState, edition: RecordEdition): List<RecordLine> = when (state) {
    RecordState.TestBuild -> listOf(RecordLine(R.string.record_own_test))
    RecordState.OtherKey -> listOf(RecordLine(R.string.record_own_key))
    RecordState.FromPlay -> listOf(RecordLine(R.string.record_own_play))
    RecordState.Parts -> listOf(RecordLine(R.string.record_own_parts))
    is RecordState.Confirmed -> listOf(
        seen(state, R.plurals.record_own_seen, R.plurals.record_own_seen_undated),
        RecordLine(R.string.record_limit),
        RecordLine(R.string.record_own_limit),
    )
    is RecordState.OtherBytes -> listOf(RecordLine(R.string.record_own_other_bytes, listOf(isolateLtr(state.version.toString()))))
    RecordState.StrangeVersion -> listOf(RecordLine(R.string.record_own_strange))
    is RecordState.NoProof -> listOf(RecordLine(R.string.record_own_none, listOf(proofFile(edition, state))))
    // Its own page is open, so it is here.
    RecordState.NotHere, RecordState.Unreadable -> listOf(RecordLine(R.string.record_unreadable))
    RecordState.TooOld -> listOf(RecordLine(R.string.record_old))
    is RecordState.NotListed -> listOf(notListed(state, edition))
    RecordState.NoAnswer -> listOf(RecordLine(R.string.record_no_answer))
}

/** What is said of the other edition, seen from outside. */
internal fun otherRecordLines(state: RecordState, edition: RecordEdition): List<RecordLine> {
    val name = edition.label
    return when (state) {
        RecordState.NotHere -> listOf(RecordLine(R.string.record_other_absent, listOf(name)))
        RecordState.Unreadable -> listOf(RecordLine(R.string.record_unreadable))
        RecordState.TestBuild, RecordState.OtherKey -> listOf(RecordLine(R.string.record_other_key, listOf(name)))
        RecordState.FromPlay -> listOf(RecordLine(R.string.record_other_play))
        RecordState.Parts -> listOf(RecordLine(R.string.record_other_parts, listOf(name)))
        is RecordState.Confirmed -> listOf(
            seen(state, R.plurals.record_other_seen, R.plurals.record_other_seen_undated, name),
            RecordLine(R.string.record_limit),
        )
        is RecordState.OtherBytes -> listOf(RecordLine(R.string.record_other_other_bytes, listOf(name, isolateLtr(state.version.toString()))))
        RecordState.StrangeVersion -> listOf(RecordLine(R.string.record_other_strange, listOf(name)))
        RecordState.TooOld -> listOf(RecordLine(R.string.record_old))
        is RecordState.NotListed -> listOf(notListed(state, edition))
        RecordState.NoAnswer -> listOf(RecordLine(R.string.record_no_answer))
        is RecordState.NoProof -> listOf(RecordLine(R.string.record_other_none, listOf(name, proofFile(edition, state), isolateLtr(state.version.toString()))))
    }
}

/** What is said of the imported pack [number]. */
internal fun packRecordLines(number: Int, state: RecordState?): List<RecordLine> = when (state) {
    is RecordState.Confirmed -> listOf(seen(state, R.plurals.record_pack_seen, R.plurals.record_pack_seen_undated, number), RecordLine(R.string.record_limit))
    RecordState.NoAnswer -> listOf(RecordLine(R.string.record_no_answer))
    else -> listOf(RecordLine(R.string.record_pack_none, listOf(number, isolateLtr("datapavan-data-$number.pack.proof"))))
}

private fun seen(state: RecordState.Confirmed, dated: Int, undated: Int, vararg first: Any): RecordLine =
    if (state.day == null) RecordLine(undated, listOf(*first, state.witnesses), state.witnesses)
    else RecordLine(dated, listOf(*first, state.witnesses, isolateLtr(state.day.toString())), state.witnesses)

private fun notListed(state: RecordState.NotListed, edition: RecordEdition) = RecordLine(
    R.string.record_not_listed,
    listOf(edition.label, isolateLtr(state.old.toString()), isolateLtr(state.new.toString()), isolateLtr(state.version.toString())),
)

private fun proofFile(edition: RecordEdition, state: RecordState.NoProof) = isolateLtr("${edition.listed(state.version.toString())}.proof")

@Composable
private fun ownLines(state: RecordState, edition: RecordEdition) = ownRecordLines(state, edition).map { it.resolve() }

@Composable
private fun otherLines(state: RecordState, edition: RecordEdition) = otherRecordLines(state, edition).map { it.resolve() }

@Composable
private fun packLines(number: Int, state: RecordState?) = packRecordLines(number, state).map { it.resolve() }

@Composable
private fun RecordLine.resolve(): String =
    if (count == null) stringResource(text, *arguments.toTypedArray()) else pluralStringResource(text, count, *arguments.toTypedArray())

/** The outcome of an import that kept the file, beside the names of [ProofRefusal]. */
internal const val IMPORTED = "IMPORTED"

/** What is said of an import by its [outcome]'s name; nothing of a name that this version does not know, as one kept from before an update. */
@StringRes
internal fun proofOutcomeText(outcome: String): Int? =
    if (outcome == IMPORTED) R.string.record_import_done else ProofRefusal.entries.firstOrNull { it.name == outcome }?.let(::proofRefusalText)

/** What is said of a file that was picked and shows nothing (tested: PublicRecordTest). */
@StringRes
internal fun proofRefusalText(reason: ProofRefusal): Int = when (reason) {
    ProofRefusal.DAMAGED -> R.string.record_refused_damaged
    ProofRefusal.NEWER_FORM -> R.string.record_refused_newer
    ProofRefusal.UNKNOWN_KEY -> R.string.record_refused_key
    ProofRefusal.OTHER_FILE -> R.string.record_refused_other_file
    ProofRefusal.UNKNOWN_RECORD -> R.string.record_refused_record
    ProofRefusal.BROKEN -> R.string.record_refused_broken
    ProofRefusal.FEW_WITNESSES -> R.string.record_refused_witnesses
    ProofRefusal.ENDED_POLICY -> R.string.record_refused_ended_policy
    ProofRefusal.ENDED_KEY -> R.string.record_refused_ended_key
    ProofRefusal.UNREADABLE -> R.string.record_refused_unreadable
}
