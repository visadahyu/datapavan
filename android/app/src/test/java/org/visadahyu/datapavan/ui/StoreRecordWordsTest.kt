package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.PhoneInstalls

/** What the cards say of an install's record. */
class StoreRecordWordsTest {
    private val play = "com.android.vending"
    private val shell = PhoneInstalls.SHELL

    private fun app(installer: String?, initiating: String?) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = false, enabled = true, installer = installer,
        firstInstall = 0, lastUpdate = 0, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, initiating = initiating,
    )

    private fun words(kind: FindingKind, installer: String?, initiating: String? = null, sdk: Int = 34) = storeRecordWords(kind, app(installer, initiating), sdk)

    @Test
    fun `an install by the shell is told as that, with or without a name on record`() {
        assertEquals(StoreRecordWords(R.string.finding_record_shell_body, listOf(play)), words(FindingKind.RECORD_OVER_ADB, play, shell))
        assertEquals(StoreRecordWords(R.string.finding_shell_body), words(FindingKind.UNKNOWN_SOURCE, null, shell))
        // Any other unknown source keeps its text.
        assertNull(words(FindingKind.UNKNOWN_SOURCE, null))
        assertNull(words(FindingKind.UNKNOWN_SOURCE, "com.example.files", "com.example.files"))
    }

    @Test
    fun `another app that ran the install is named, and none where Android names none`() {
        assertEquals(StoreRecordWords(R.string.finding_record_app_body, listOf(play, "com.example.files")), words(FindingKind.RECORD_ANOTHER_APP, play, "com.example.files"))
        assertEquals(StoreRecordWords(R.string.finding_record_refuted_body, listOf(play)), words(FindingKind.RECORD_REFUTED, play))
        assertEquals(StoreRecordWords(R.string.finding_record_dates_body, listOf(play)), words(FindingKind.RECORD_REFUTED_BY_DATES, play))
        assertEquals(StoreRecordWords(R.string.finding_store_not_proven_body, listOf("org.fdroid.fdroid")), words(FindingKind.STORE_NOT_PROVEN, "org.fdroid.fdroid", "org.fdroid.fdroid"))
    }

    @Test
    fun `a key that nothing confirms says what is on record, and the step that settles it only where it does`() {
        val step = R.string.finding_key_step
        for (kind in listOf(FindingKind.KEY_UNCONFIRMED, FindingKind.KEY_UNCONFIRMED_OWN)) {
            assertEquals(StoreRecordWords(R.string.finding_key_unconfirmed_body, listOf(play), step), words(kind, play, sdk = 30))
            assertEquals(StoreRecordWords(R.string.finding_key_nothing_body, emptyList(), step), words(kind, null, sdk = 30))
            // Android 10 would not name the store after an update either.
            assertEquals(StoreRecordWords(R.string.finding_key_unconfirmed_body, listOf(play)), words(kind, play, sdk = 29))
        }
        val update = FindingKind.KEY_UNCONFIRMED_UPDATE
        assertEquals(StoreRecordWords(R.string.finding_key_unconfirmed_update_body, listOf(play), step), words(update, play))
        assertEquals(StoreRecordWords(R.string.finding_key_nothing_update_body, emptyList(), step), words(update, null))
        assertNull(words(FindingKind.UNTRUSTED_SYSTEM_KEY, play))
    }
}
