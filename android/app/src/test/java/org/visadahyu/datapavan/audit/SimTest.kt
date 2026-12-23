package org.visadahyu.datapavan.audit

import android.telephony.TelephonyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What Android's answers about the SIM become (ADR 0050, decision 1; docs/YOUR-NUMBER.md, "What Android says of the SIM"). */
class SimTest {
    private fun facts(
        state: Int? = TelephonyManager.SIM_STATE_READY,
        mobile: Boolean = true,
        name: String? = "Example Mobile",
        carrier: String? = "Example",
        code: String? = "00101",
        country: String? = "nl",
        airplane: Boolean = false,
        privileges: Boolean? = false,
    ) = simFacts(mobile, state, name, carrier, code, country, airplane, privileges)

    @Test
    fun `a ready SIM gives its operator's names, codes and country`() {
        assertEquals(
            SimFacts(SimState.READY, "Example Mobile", "Example", "001", "01", "NL", airplaneMode = false, carrierPrivileges = false),
            facts(),
        )
        // A network code of three digits keeps its leading zero.
        assertEquals("310" to "012", facts(code = "310012").let { it.mcc to it.mnc })
    }

    @Test
    fun `no other state gives an operator, whatever the calls still answer`() {
        val states = mapOf(
            TelephonyManager.SIM_STATE_ABSENT to SimState.ABSENT,
            TelephonyManager.SIM_STATE_PIN_REQUIRED to SimState.LOCKED,
            TelephonyManager.SIM_STATE_PUK_REQUIRED to SimState.LOCKED,
            TelephonyManager.SIM_STATE_NETWORK_LOCKED to SimState.UNREADABLE,
            TelephonyManager.SIM_STATE_NOT_READY to SimState.UNREADABLE,
            TelephonyManager.SIM_STATE_PERM_DISABLED to SimState.UNREADABLE,
            TelephonyManager.SIM_STATE_CARD_IO_ERROR to SimState.UNREADABLE,
            TelephonyManager.SIM_STATE_CARD_RESTRICTED to SimState.UNREADABLE,
            TelephonyManager.SIM_STATE_UNKNOWN to SimState.UNREADABLE,
            99 to SimState.UNREADABLE,
            null to SimState.UNREADABLE,
        )
        for ((state, read) in states) {
            val facts = facts(state = state, airplane = true)
            assertEquals("$state", read, facts.state)
            assertEquals("$state", listOf(null, null, null, null, null), listOf(facts.operatorName, facts.carrierName, facts.mcc, facts.mnc, facts.country))
            assertEquals("$state", true, facts.airplaneMode)
        }
    }

    @Test
    fun `a device without a mobile radio is asked nothing more`() {
        assertEquals(SimFacts(SimState.NO_RADIO), facts(mobile = false, airplane = true, privileges = true))
    }

    @Test
    fun `an operator's code is five or six ASCII digits, and a country two letters`() {
        for (bad in listOf(null, "", "0010", "0010101", "00101 ", "0010a", "٠٠١٠١", "00101,00101")) {
            assertEquals(bad, null to null, facts(code = bad).let { it.mcc to it.mnc })
        }
        for (bad in listOf(null, "", "n", "nld", "n1", "نل")) assertNull(bad, facts(country = bad).country)
        // No locale changes the letters: in Turkish, i's capital is another letter.
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr"))
            assertEquals("IT", facts(country = "it").country)
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun `an operator's name cannot reorder or break the words around it, and an empty one is none`() {
        assertEquals("Example", facts(name = " Exa\u202Emple\u0000 ").operatorName)
        assertEquals("x".repeat(64), facts(carrier = "x".repeat(65)).carrierName)
        for (empty in listOf(null, "", "  ", "\u200F")) {
            assertNull(facts(name = empty).operatorName)
            assertNull(facts(carrier = empty).carrierName)
        }
    }

    @Test
    fun `no carrier privileges is said only of a SIM that is ready or absent, and privileges always`() {
        // Android answers no as well while the SIM's rules are not read (hasCarrierPrivileges).
        val told = listOf(TelephonyManager.SIM_STATE_READY, TelephonyManager.SIM_STATE_ABSENT)
        val untold = listOf(TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_NOT_READY, null)
        for (state in told) assertEquals("$state", false, facts(state = state).carrierPrivileges)
        for (state in untold) assertNull("$state", facts(state = state).carrierPrivileges)
        for (state in told + untold) {
            assertEquals("$state", true, facts(state = state, privileges = true).carrierPrivileges)
            assertNull("$state", facts(state = state, privileges = null).carrierPrivileges)
        }
    }
}
