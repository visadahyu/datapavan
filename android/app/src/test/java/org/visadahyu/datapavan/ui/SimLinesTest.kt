package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.SimFacts
import org.visadahyu.datapavan.audit.SimState

/** What the list of the apps that the phone's software installed says of the SIM (ADR 0050, decision 1). */
class SimLinesTest {
    private fun lines(sim: SimFacts) = simLines(sim) { if (it == "NL") "Netherlands" else it }

    private fun texts(sim: SimFacts) = lines(sim).map { it.text }

    private val ready = SimFacts(SimState.READY, "Example Mobile", "Example", "204", "99", "NL", carrierPrivileges = false)

    @Test
    fun `a ready SIM shows its operator, Android's name for it, the codes and the country, each isolated`() {
        assertEquals(
            listOf(
                SimLine(R.string.sim_operator, listOf(isolate("Example Mobile"))),
                SimLine(R.string.sim_carrier, listOf(isolate("Example"))),
                SimLine(R.string.sim_codes, listOf(isolateLtr("204"), isolateLtr("99"))),
                SimLine(R.string.sim_country, listOf(isolate("Netherlands"))),
                SimLine(R.string.sim_privileges_none),
                SimLine(R.string.sim_limits),
            ),
            lines(ready),
        )
    }

    @Test
    fun `what Android did not give has no line, and a SIM with nothing says so`() {
        assertEquals(
            listOf(R.string.sim_codes, R.string.sim_privileges_none, R.string.sim_limits),
            texts(ready.copy(operatorName = null, carrierName = null, country = null)),
        )
        assertEquals(listOf(R.string.sim_no_operator, R.string.sim_limits), texts(SimFacts(SimState.READY)))
    }

    @Test
    fun `each other state has its own line, and airplane mode is named only where the SIM cannot be read`() {
        assertEquals(listOf(R.string.sim_absent, R.string.sim_privileges_none, R.string.sim_limits), texts(SimFacts(SimState.ABSENT, carrierPrivileges = false)))
        assertEquals(listOf(R.string.sim_locked, R.string.sim_limits), texts(SimFacts(SimState.LOCKED, airplaneMode = true)))
        assertEquals(listOf(R.string.sim_unreadable, R.string.sim_limits), texts(SimFacts(SimState.UNREADABLE)))
        assertEquals(listOf(R.string.sim_unreadable_airplane, R.string.sim_limits), texts(SimFacts(SimState.UNREADABLE, airplaneMode = true)))
        assertFalse(R.string.sim_unreadable_airplane in texts(ready.copy(airplaneMode = true)))
        assertEquals(listOf(R.string.sim_no_radio), texts(SimFacts(SimState.NO_RADIO)))
    }

    @Test
    fun `carrier privileges held are said in every state, and nothing where Android cannot tell`() {
        for (state in SimState.entries - SimState.NO_RADIO) {
            val told = texts(SimFacts(state, carrierPrivileges = true))
            assertTrue("$state", R.string.sim_privileges_held in told)
            assertFalse("$state", R.string.sim_privileges_none in told)
            val untold = texts(SimFacts(state))
            assertFalse("$state", R.string.sim_privileges_held in untold || R.string.sim_privileges_none in untold)
        }
    }
}
