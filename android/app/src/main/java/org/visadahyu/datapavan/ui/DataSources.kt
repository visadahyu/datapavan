package org.visadahyu.datapavan.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.datapack.DataPack
import org.visadahyu.datapavan.datapack.DataPackRules
import org.visadahyu.datapavan.core.NativePacks
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.datapack.ImportResult
import org.visadahyu.datapavan.datapack.PackRefusal
import org.visadahyu.datapavan.datapack.Pending
import org.visadahyu.datapavan.datapack.TrustChange
import org.visadahyu.datapavan.datapack.Verification
import org.visadahyu.datapavan.datapack.reflow

/**
 * The data the audit uses: each dataset with its date and licence, which the ODbL and the other
 * licences ask for wherever the data is used (ADR 0015), and the import of a newer signed pack.
 * [onImported] runs after a pack was imported, so that the audit can run again with the new data.
 */
@Composable
internal fun DataSources(insets: PaddingValues, onBack: () -> Unit, onImported: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember { DataPackStore.get(context, NativePacks) }
    var pack by remember { mutableStateOf(store.active) }
    var imported by remember { mutableStateOf(store.isImported) }
    var outcome by remember { mutableStateOf<ImportResult?>(null) }
    // A pack that changes what Datapavan trusts, shown before it is taken (the threat model's fixes, M10).
    var pending by remember { mutableStateOf<Pending?>(null) }
    var declined by remember { mutableStateOf(false) }
    // While a pack is written, "Use this pack" does nothing: a second tap would write it again and say "not newer"
    // (the fix round's review, O m8). Read and set on the main thread, before the write starts.
    var writing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun take(candidate: Pending) {
        if (writing) return
        writing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { store.write(candidate) }
                pending = (result as? ImportResult.Unconfirmed)?.pending
                outcome = result.takeUnless { it is ImportResult.Unconfirmed }
                if (result is ImportResult.Imported) {
                    pack = result.pack
                    imported = true
                    onImported()
                }
            } finally {
                writing = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                outcome = null
                pending = null
                declined = false
                when (val checked = withContext(Dispatchers.IO) { store.verify(uri) }) {
                    is Verification.Refused -> outcome = ImportResult.Refused(checked.reason)
                    is Verification.Ready -> if (checked.pending.changes.isEmpty()) take(checked.pending) else pending = checked.pending
                }
            }
        }
    }
    val canImport = store.trustedKeys.isNotEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.data_sources_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.data_sources_intro), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(
                    if (imported) R.string.data_pack_imported else R.string.data_pack_bundled,
                    pack.sequence,
                    isolateLtr(pack.date),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (DataPackRules.isStale(pack.date, LocalDate.now())) {
                Text(
                    stringResource(R.string.data_stale, isolateLtr(pack.date)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.data_fingerprint), style = MaterialTheme.typography.bodySmall)
            SelectionContainer {
                TextAsIs(
                    pack.fingerprint,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(pack.datasets) { dataset -> Dataset(pack, dataset) }
        item {
            Spacer(Modifier.height(8.dp))
            SectionTitle(R.string.data_import_title)
            Text(stringResource(R.string.data_import_body), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            if (canImport) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.data_import_button)) }
            } else {
                Text(stringResource(R.string.data_import_unavailable), style = MaterialTheme.typography.bodyMedium)
            }
            pending?.let { candidate ->
                TrustWarning(
                    candidate,
                    enabled = !writing,
                    onTake = { take(candidate) },
                    onKeep = {
                        pending = null
                        declined = true
                    },
                )
            }
            if (declined) Text(stringResource(R.string.data_trust_kept), style = MaterialTheme.typography.bodyMedium)
            when (val result = outcome) {
                is ImportResult.Imported -> Text(
                    stringResource(R.string.data_import_done, result.pack.sequence),
                    style = MaterialTheme.typography.bodyMedium,
                )
                is ImportResult.Refused -> Text(
                    stringResource(refusalText(result.reason)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                is ImportResult.Unconfirmed, null -> {}
            }
        }
    }
}

/**
 * A pack that changes what Datapavan trusts (the threat model's fixes, M10; the audit's J13): each change in words, and
 * the choice to take the pack or keep the data in use. Its signature is the project's key's, as for every pack; whether
 * the file came from the project, or from whoever else holds that key, only the user can tell from where they got it.
 */
@Composable
private fun TrustWarning(candidate: Pending, enabled: Boolean, onTake: () -> Unit, onKeep: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().testTag("data-trust-warning")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.data_trust_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            for (change in candidate.changes) Text(stringResource(trustChangeText(change)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.data_trust_where), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onTake, enabled = enabled) { Text(stringResource(R.string.data_trust_take)) }
            TextButton(onClick = onKeep, enabled = enabled) { Text(stringResource(R.string.data_trust_keep)) }
        }
    }
}

/** What the warning says of each change of trust (tested: DataSourcesTest). */
@StringRes
internal fun trustChangeText(change: TrustChange): Int = when (change) {
    TrustChange.ODOH -> R.string.data_trust_odoh
    TrustChange.DNS_PRESETS -> R.string.data_trust_dns
    TrustChange.ROOTS -> R.string.data_trust_roots
    TrustChange.REVOCATIONS_REMOVED -> R.string.data_trust_revocations
    TrustChange.SYSTEM_KEYS_REMOVED -> R.string.data_trust_system_keys
    TrustChange.RECORD_POLICIES -> R.string.data_trust_record
    TrustChange.SIGNING_KEY -> R.string.data_trust_key
}

/** On the overview, when the data is more than six months old: the date and the way to newer data. */
@Composable
internal fun StaleDataCard(date: String, onOpen: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.data_stale, isolateLtr(date)), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onOpen) { Text(stringResource(R.string.data_sources_title)) }
        }
    }
}

/** One dataset: its name, when it was retrieved, and its licence notice as the repository has it. */
@Composable
private fun Dataset(pack: DataPack, dataset: String) {
    val name = datasetName(dataset)?.let { stringResource(it) } ?: dataset
    val retrieved = pack.retrieved(dataset)?.toString()
    Spacer(Modifier.height(8.dp))
    Text(name, style = MaterialTheme.typography.titleMedium)
    if (retrieved != null) {
        Text(stringResource(R.string.dataset_retrieved, isolateLtr(retrieved)), style = MaterialTheme.typography.bodyMedium)
    }
    pack.text("$dataset/LICENSE")?.let { licence ->
        // Legal text stays in English, as the licences themselves are.
        SelectionContainer {
            Text(
                reflow(licence),
                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Datasets the app knows by name; a new one in a newer pack shows its folder name instead. */
@StringRes
private fun datasetName(dataset: String): Int? = when (dataset) {
    "attestation" -> R.string.dataset_attestation
    "exodus" -> R.string.dataset_exodus
    "app-signers" -> R.string.dataset_app_signers
    "sdks" -> R.string.dataset_sdks
    "sdk-needs" -> R.string.dataset_sdk_needs
    "owners" -> R.string.dataset_owners
    "system-keys" -> R.string.dataset_system_keys
    "remediation" -> R.string.dataset_remediation
    "transparency" -> R.string.dataset_transparency
    else -> null
}

/** What the data sources screen says of a refused pack (tested: DataSourcesTest). */
@StringRes
internal fun refusalText(reason: PackRefusal): Int = when (reason) {
    PackRefusal.NOT_SIGNED -> R.string.data_refused_not_signed
    PackRefusal.UNKNOWN_KEY -> R.string.data_refused_unknown_key
    PackRefusal.BAD_SIGNATURE -> R.string.data_refused_bad_signature
    PackRefusal.UNSUPPORTED_VERSION -> R.string.data_refused_unsupported
    PackRefusal.NOT_PACK, PackRefusal.INVALID_HEADER, PackRefusal.INVALID_KEY -> R.string.data_refused_invalid
    PackRefusal.UNDATED_DATASET -> R.string.data_refused_undated
    PackRefusal.DATED_AFTER_PACK -> R.string.data_refused_list_after_pack
    PackRefusal.TOO_LARGE -> R.string.data_refused_too_large
    PackRefusal.NOT_NEWER -> R.string.data_refused_not_newer
    PackRefusal.NO_TRUSTED_KEYS -> R.string.data_import_unavailable
    PackRefusal.UNREADABLE -> R.string.data_refused_unreadable
}
