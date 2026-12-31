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
        val holds = setOf(SpecialAccess.ACCESSIBILITY, SpecialAccess.NOTIFICATION_LISTENER, SpecialAccess.DEVICE_ADMIN)
        for (special in SpecialAccess.entries) for (system in listOf(true, false)) for (vpn in listOf(true, false)) {
            val app = app(setOf(special), system, vpn)
            val asks = special in holds && (vpn || !system)
            assertEquals("$special system=$system vpn=$vpn", asks, Rules.holdsControl(app))
            assertEquals("$special system=$system vpn=$vpn", asks, Rules.forApp(app).any { it in control })
        }
        assertFalse(Rules.holdsControl(app(emptySet(), system = false, vpn = true)))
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

    /** Each way to a page of Android's that changes what an app may do is known here, and each that is an app's own goes through the step. */
    @Test
    fun `no other way goes past the words`() {
        // Two files may share a name (audit/Usage.kt and ui/Usage.kt): both are read, or the disk's own order would choose which one is.
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.sorted().groupBy({ it.name }, { it.readText() }).mapValues { (_, texts) -> texts.joinToString("\n") }
        fun naming(what: String) = sources.mapValues { (_, text) -> Regex(what).findAll(text).count() }.filterValues { it > 0 }
        // Plan: where a maker left a page out; the plan's card has its own care. Usage: Datapavan's own page.
        assertEquals(mapOf("AuditScreens.kt" to 1, "Plan.kt" to 1, "Usage.kt" to 1), naming("""\bACTION_APPLICATION_DETAILS_SETTINGS\b""").toSortedMap().toMap())
        // Its definition, the step, and twice the assistant that listens for its name, which came with the phone.
        assertEquals(mapOf("AuditScreens.kt" to 1, "CareStep.kt" to 1, "StrictReview.kt" to 2), naming("""\bappSettings\(""").toSortedMap().toMap())
        // Every step has its words: a button without them would do nothing.
        assertEquals(mapOf("AuditScreens.kt" to 2, "Destinations.kt" to 1, "StrictReview.kt" to 1, "UnreadAccess.kt" to 2), (naming("""\brememberCareStep\(app,""") - "CareStep.kt").toSortedMap().toMap())
        assertEquals(mapOf("AuditScreens.kt" to 2, "Destinations.kt" to 1, "StrictReview.kt" to 1, "UnreadAccess.kt" to 2), (naming("""\bCareWords\(care\)""")).toSortedMap().toMap())
        // For an app alone; the lists of the phone's page name none.
        assertEquals(2, Regex("""rememberCareStep\(app, "un[a-z]+ \$\{screen\.name\}"\) \{ page\.left\(app, screen\); openScreen\(context, screen, app\.packageName\) \}""").findAll(sources.getValue("UnreadAccess.kt")).count())
        assertEquals(2, Regex("""openScreen\(context, screen, app\.packageName\)""").findAll(sources.getValue("UnreadAccess.kt")).count())
        // Read first: on the app's page before its card, on the plan's card before its advice.
        val page = sources.getValue("AuditScreens.kt")
        assertTrue(page.indexOf("if (Rules.holdsControl(app)) item { Text(stringResource(R.string.plan_care_control)") in 0 until page.indexOf("item { plain() }"))
        val card = sources.getValue("Plan.kt")
        assertTrue(card.indexOf("Text(stringResource(R.string.plan_care_control)") in 0 until card.indexOf("Text(bodyText(item, installed)"))
    }

    /** In each language: what is said of such an app advises no removal. */
    @Test
    fun `the two findings advise no removal in any language`() {
        val removal = mapOf(
            "" to listOf("revoke", "uninstall", "remove", "turn off"), "-fa" to listOf("حذف", "بردارید"), "-ar" to listOf("إلغاء", "ألغِ"), "-de" to listOf("deinstall", "entziehen"),
            "-es" to listOf("desinstal", "revoca"), "-fr" to listOf("désinstall", "retirez"), "-ru" to listOf("удалите", "отзовите"), "-zh-rCN" to listOf("卸载", "撤销"),
        )
        for ((language, advice) in removal) {
            val words = Regex("""<string name="finding_(?:vpn_)?remote_control_body">([^<]*)</string>""").findAll(File("src/main/res/values$language/strings.xml").readText()).map { it.groupValues[1].lowercase() }.toList()
            assertEquals(language, 2, words.size)
            for (text in words) for (word in advice) assertFalse("$language: $word", word in text)
        }
    }
}
