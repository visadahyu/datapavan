package org.visadahyu.datapavan.ui

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.audit.Stores

/** What a card says of an install's record: its text, the packages the text names, and the step that follows it, if any. */
internal data class StoreRecordWords(@StringRes val text: Int, val packages: List<String> = emptyList(), @StringRes val step: Int? = null)

/**
 * The words of the findings that rest on [app]'s record ([org.visadahyu.datapavan.audit.StoreRecord]), or null for the
 * others. The shell is told as Android's debugging, not as a computer: an app that was given the same rights installs in
 * its name too. An update from a store settles an open key from Android 11 on, where [sdk] then names the store.
 */
internal fun storeRecordWords(kind: FindingKind, app: AppFacts, sdk: Int): StoreRecordWords? {
    val onRecord = listOfNotNull(app.installer)
    val step = R.string.finding_key_step.takeIf { sdk >= Build.VERSION_CODES.R }
    return when (kind) {
        FindingKind.UNKNOWN_SOURCE -> StoreRecordWords(R.string.finding_shell_body).takeIf { app.initiating == PhoneInstalls.SHELL }
        FindingKind.RECORD_OVER_ADB -> StoreRecordWords(R.string.finding_record_shell_body, onRecord)
        FindingKind.RECORD_REFUTED -> StoreRecordWords(R.string.finding_record_refuted_body, onRecord)
        FindingKind.RECORD_REFUTED_BY_DATES -> StoreRecordWords(R.string.finding_record_dates_body, onRecord)
        FindingKind.RECORD_ANOTHER_APP -> app.initiating?.let { StoreRecordWords(R.string.finding_record_app_body, onRecord + it) }
        FindingKind.STORE_NOT_PROVEN -> app.initiating?.let { StoreRecordWords(R.string.finding_store_not_proven_body, listOf(it)) }
        FindingKind.KEY_UNCONFIRMED, FindingKind.KEY_UNCONFIRMED_OWN ->
            StoreRecordWords(if (onRecord.isEmpty()) R.string.finding_key_nothing_body else R.string.finding_key_unconfirmed_body, onRecord, step)
        FindingKind.KEY_UNCONFIRMED_UPDATE ->
            StoreRecordWords(if (onRecord.isEmpty()) R.string.finding_key_nothing_update_body else R.string.finding_key_unconfirmed_update_body, onRecord, step)
        else -> null
    }
}

/**
 * [storeRecordWords] as the card shows them: an installer on record by the name people know a store by, and an app that ran
 * an install by its own ([labels]), since only its key shows that it is the store.
 */
@Composable
internal fun storeRecordText(words: StoreRecordWords, app: AppFacts, labels: (String) -> String?): String {
    val names = words.packages.map { name -> installerNamed(name, Stores.names[name].takeIf { name == app.installer && name != app.initiating } ?: labels(name)) }
    return listOfNotNull(stringResource(words.text, *names.toTypedArray()), words.step?.let { stringResource(it) }).joinToString(" ")
}
