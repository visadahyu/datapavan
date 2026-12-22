package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.PhoneInstalls

/** What the cards say of an installer of record that is not believed. */
class StoreRecordWordsTest {
    private val play = "com.android.vending"

    private fun app(installer: String?, initiating: String?) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = false, enabled = true, installer = installer,
        firstInstall = 0, lastUpdate = 0, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, initiating = initiating,
    )

    @Test
    fun `an install by the shell names the record, and another app's names both`() {
        val kind = FindingKind.STORE_DID_NOT_INSTALL
        assertEquals(StoreRecordWords(R.string.finding_record_shell_body, listOf(play)), storeRecordWords(kind, app(play, PhoneInstalls.SHELL)))
        assertEquals(StoreRecordWords(R.string.finding_record_app_body, listOf(play, "com.example.files")), storeRecordWords(kind, app(play, "com.example.files")))
        assertNull(storeRecordWords(kind, app(play, null)))
    }

    @Test
    fun `a key whose store is not confirmed names that store, apart for an update`() {
        val app = app(play, null)
        assertEquals(StoreRecordWords(R.string.finding_key_unconfirmed_body, listOf(play)), storeRecordWords(FindingKind.KEY_STORE_UNCONFIRMED, app))
        assertEquals(StoreRecordWords(R.string.finding_key_unconfirmed_update_body, listOf(play)), storeRecordWords(FindingKind.KEY_STORE_UNCONFIRMED_UPDATE, app))
        assertNull(storeRecordWords(FindingKind.UNTRUSTED_SYSTEM_KEY, app))
        assertNull(storeRecordWords(FindingKind.STORE_DID_NOT_INSTALL, app(null, PhoneInstalls.SHELL)))
    }
}
