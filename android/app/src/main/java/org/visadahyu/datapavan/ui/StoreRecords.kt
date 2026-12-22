package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.audit.Stores

/** What a card says of an installer of record that is not believed: its text, and the packages the text names. */
internal data class StoreRecordWords(@StringRes val text: Int, val packages: List<String>)

/**
 * The words of the findings that rest on [app]'s record ([org.visadahyu.datapavan.audit.StoreRecord]), or null for the
 * others. The shell is told as Android's debugging, not as a computer: an app that was given the same rights installs in
 * its name too.
 */
internal fun storeRecordWords(kind: FindingKind, app: AppFacts): StoreRecordWords? {
    val onRecord = app.installer ?: return null
    return when (kind) {
        FindingKind.STORE_DID_NOT_INSTALL -> when (val ran = app.initiating) {
            null -> null
            PhoneInstalls.SHELL -> StoreRecordWords(R.string.finding_record_shell_body, listOf(onRecord))
            else -> StoreRecordWords(R.string.finding_record_app_body, listOf(onRecord, ran))
        }
        FindingKind.KEY_STORE_UNCONFIRMED -> StoreRecordWords(R.string.finding_key_unconfirmed_body, listOf(onRecord))
        FindingKind.KEY_STORE_UNCONFIRMED_UPDATE -> StoreRecordWords(R.string.finding_key_unconfirmed_update_body, listOf(onRecord))
        else -> null
    }
}

/** [storeRecordWords] as the card shows them: a store by the name people know it by, another app by its own ([labels]). */
@Composable
internal fun storeRecordText(words: StoreRecordWords, labels: (String) -> String?): String =
    stringResource(words.text, *words.packages.map { installerNamed(it, Stores.names[it] ?: labels(it)) }.toTypedArray())
