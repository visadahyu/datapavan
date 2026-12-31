package org.visadahyu.datapavan.ui

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.PlanItem
import org.visadahyu.datapavan.audit.PlanReason
import org.visadahyu.datapavan.audit.Rules
import org.visadahyu.datapavan.audit.SpecialAccess
import java.io.File

/** Whoever finds an app that can watch them reads what changing it can set off before any way to change it (the audit of 2027-01-01, C2 and "unit 0"). */
class CareStepTest {
    private fun app(special: Set<SpecialAccess>, system: Boolean, vpn: Boolean) = AppFacts(
        packageName = "org.example.app", label = "Example", isSystem = system, enabled = true, installer = null, firstInstall = 0, lastUpdate = 0,
        grantedDangerous = emptyList(), sensors = emptySet(), special = special, isVpnApp = vpn, vpnAuthorised = false, uid = 10_123, unread = emptySet(), vpnUnread = false,
    )

    private val control = setOf(FindingKind.VPN_WITH_REMOTE_CONTROL, FindingKind.REMOTE_CONTROL)

    @Test
    fun `an app that can control the phone asks care, and no other`() {
        for (kind in FindingKind.entries) assertEquals("$kind", kind in control, bodyNote(kind) == R.string.plan_care_control)
        // The step stands exactly where one of the two findings does.
        for (special in listOf(emptySet()) + SpecialAccess.entries.map(::setOf)) for (system in listOf(true, false)) for (vpn in listOf(true, false)) {
            val app = app(special, system, vpn)
            val findings = Rules.forApp(app, trackers = null)
            assertEquals("$special system=$system vpn=$vpn", findings.any { it in control }, Rules.holdsControl(app))
        }
        assertTrue(Rules.holdsControl(app(setOf(SpecialAccess.ACCESSIBILITY), system = false, vpn = false)))
    }

    @Test
    fun `Android's page opens after the words, each time, and at once for another app`() {
        var opened = 0
        val step = CareStep(asks = true, mutableStateOf(false)) { opened++ }
        repeat(2) { times ->
            assertFalse(step.stands)
            step.tapped()
            step.tapped()
            assertTrue(step.stands)
            assertEquals(times, opened)
            step.understood()
            assertEquals(times + 1, opened)
        }
        val other = CareStep(asks = false, mutableStateOf(false)) { opened++ }
        other.tapped()
        assertEquals(false to 3, other.stands to opened)
    }

    @Test
    fun `the overview names no app that can control the phone`() {
        for (reason in PlanReason.entries) {
            assertEquals("$reason", reason != PlanReason.CONTROL_ACCESS, namedOnOverview(PlanItem(reason, app = null, screens = emptyList())))
            assertFalse("$reason", namedOnOverview(PlanItem(reason, app = null, screens = emptyList(), also = listOf(PlanReason.CONTROL_ACCESS))))
        }
    }

    /** One way alone leads to Android's page of an app, and no text of the two findings advises a change before the words of care. */
    @Test
    fun `no other way goes past the words`() {
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }
        // The third is the page of the assistant that listens for its name, one that came with the phone.
        assertEquals(setOf("AuditScreens.kt" to 1, "CareStep.kt" to 1, "StrictReview.kt" to 1), sources.mapValues { (_, text) -> Regex("""\bappSettings\(""").findAll(text).count() }.filterValues { it > 0 }.toList().toSet())
        assertTrue("internal fun appSettings(packageName: String)" in sources.getValue("AuditScreens.kt") && "else appSettings(packageName)" in sources.getValue("StrictReview.kt"))
        val words = Regex("""<string name="finding_(?:vpn_)?remote_control_body">([^<]*)</string>""").findAll(File("src/main/res/values/strings.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(2, words.size)
        for (text in words) for (advice in listOf("revoke", "uninstall", "remove", "turn off")) assertFalse(advice, advice in text.lowercase())
    }
}
