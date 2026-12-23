package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.PhoneInstall

/** What the card of an app that the phone's own software installed says (ADR 0050, decision 1). */
class PhoneInstallWordsTest {
    private val agent = "com.example.agent"

    private fun app(phoneInstall: PhoneInstall?, installer: String? = agent, lastUpdate: Long = 1_000) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = false, enabled = true, installer = installer,
        firstInstall = 1_000, lastUpdate = lastUpdate, grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(),
        isVpnApp = false, vpnAuthorised = false, phoneInstall = phoneInstall,
    )

    @Test
    fun `an app never updated was installed on its first date by that installer`() {
        assertEquals(
            PhoneInstallWords(R.string.finding_phone_install_body, agent, listOf(1_000), why = true),
            phoneInstallWords(app(PhoneInstall.Ran(agent))),
        )
    }

    @Test
    fun `an updated app names the installer for the present version alone, with both dates`() {
        assertEquals(
            PhoneInstallWords(R.string.finding_phone_update_body, agent, listOf(9_000, 1_000), why = true),
            phoneInstallWords(app(PhoneInstall.Ran(agent), lastUpdate = 9_000)),
        )
    }

    @Test
    fun `another installer on the record is named, and none where the record is empty or the same`() {
        assertEquals("com.android.vending", phoneInstallWords(app(PhoneInstall.Ran(agent), installer = "com.android.vending"))?.onRecord)
        assertNull(phoneInstallWords(app(PhoneInstall.Ran(agent)))?.onRecord)
        assertNull(phoneInstallWords(app(PhoneInstall.Ran(agent), installer = null))?.onRecord)
    }

    @Test
    fun `Android's work set-up has words of its own, by the date of what is there now`() {
        val setup = org.visadahyu.datapavan.audit.PhoneInstalls.WORK_SETUP
        val words = PhoneInstallWords(R.string.finding_work_setup_body, setup, listOf(9_000))
        assertEquals(words, phoneInstallWords(app(PhoneInstall.Ran(setup), installer = setup, lastUpdate = 9_000)))
    }

    @Test
    fun `where Android does not say who ran the install, the card gives no date and no such claim`() {
        assertEquals(
            PhoneInstallWords(R.string.finding_phone_on_record_body, agent),
            phoneInstallWords(app(PhoneInstall.OnRecord(agent), lastUpdate = 9_000)),
        )
        assertNull(phoneInstallWords(app(null)))
    }
}
