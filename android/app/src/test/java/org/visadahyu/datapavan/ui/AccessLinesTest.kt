package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Dormancy
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.ItemState
import org.visadahyu.datapavan.audit.Journal
import org.visadahyu.datapavan.audit.JournalCodec
import org.visadahyu.datapavan.audit.JournalEntry
import org.visadahyu.datapavan.audit.NetworkUse
import org.visadahyu.datapavan.audit.Outcome
import org.visadahyu.datapavan.audit.PlanItem
import org.visadahyu.datapavan.audit.PlanReason
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.Sensor
import org.visadahyu.datapavan.audit.SpecialAccess
import org.visadahyu.datapavan.audit.StillHolds
import org.visadahyu.datapavan.audit.UnreadCounts
import org.visadahyu.datapavan.audit.UsageFacts

/**
 * The sentences that say what an app holds (ADR 0059, point 2): what was read, then apart what cannot be read on this
 * phone, and "none" only where nothing is unread either; the overview's phone line, the phone's item and the plan's
 * outcome (points 4 and 8).
 */
class AccessLinesTest {
    private val day = UsageFacts.DAY
    private val now = 1_000 * day

    private fun app(
        packageName: String = "org.example.app",
        granted: List<String> = emptyList(),
        sensors: Set<Sensor> = emptySet(),
        special: Set<SpecialAccess> = emptySet(),
        unread: Set<SpecialAccess> = emptySet(),
        isVpnApp: Boolean = false,
        vpnAuthorised: Boolean = false,
        vpnUnread: Boolean = false,
    ) = AppFacts(
        packageName = packageName,
        label = packageName,
        isSystem = false,
        enabled = true,
        installer = null,
        firstInstall = 0,
        lastUpdate = 0,
        grantedDangerous = granted,
        sensors = sensors,
        special = special,
        isVpnApp = isVpnApp,
        vpnAuthorised = vpnAuthorised,
        uid = 10_123,
        launcherIcon = true,
        unread = unread,
        vpnUnread = vpnUnread,
    )

    /** The app last opened 120 days ago. */
    private fun usage(app: AppFacts) =
        UsageFacts(readAt = now, network = mapOf(30 to emptyMap<Int, NetworkUse>(), 7 to emptyMap()), lastUsed = mapOf(app.packageName to now - 120 * day), recordsSince = 0)

    /** The strings that say an app holds nothing. */
    private val none = setOf(R.string.plain_reach_none, R.string.detail_none, R.plurals.dormant_none)

    @Test
    fun `no sentence that says what an app holds says none over an unread kind`() {
        val onlyUnread = listOf(
            app(unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS)),
            app(isVpnApp = true, vpnUnread = true),
            app(unread = setOf(SpecialAccess.OVERLAY, SpecialAccess.USAGE_ACCESS), isVpnApp = true, vpnUnread = true),
        )
        for (only in onlyUnread) {
            val parts = unreadParts(only)
            assertTrue("$only", parts.isNotEmpty())
            // The plain card's reach line, the Access section's special access and the plan's lines.
            val lines = listOf(reachLine(only), specialLine(only)) + planHoldsLines(only)
            assertTrue("$only", planHoldsLines(only).isNotEmpty())
            for (line in lines) {
                assertFalse("$only: $line", line.text in none)
                assertEquals("$only: $line", parts, line.unread)
            }
            // The unused apps' section.
            val dormant = Dormancy.dormant(listOf(only), usage(only), "org.visadahyu.datapavan")
            assertFalse("$only", dormantIntro(dormant) in none)
            assertEquals("$only", parts, dormantLine(dormant.single()).may)
        }
        // With nothing read and nothing unread, each says "none" as before, and the plan says nothing.
        val nothing = app()
        assertEquals(R.string.plain_reach_none, reachLine(nothing).text)
        assertEquals(R.string.detail_none, specialLine(nothing).text)
        assertEquals(emptyList<AccessLine>(), planHoldsLines(nothing))
        assertEquals(R.plurals.dormant_none, dormantIntro(Dormancy.dormant(listOf(nothing), usage(nothing), "org.visadahyu.datapavan")))
    }

    @Test
    fun `each line says what was read, then apart what cannot be read on this phone`() {
        val camera = "android.permission.CAMERA"
        val both = app(
            granted = listOf(camera), sensors = setOf(Sensor.CAMERA), special = setOf(SpecialAccess.ACCESSIBILITY),
            unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS), isVpnApp = true, vpnUnread = true,
        )
        val unread = listOf(AccessPart.Special(SpecialAccess.INSTALL_UNKNOWN_APPS), AccessPart.Vpn)
        assertEquals(
            AccessLine(R.string.plain_reach_unread, listOf(AccessPart.OfSensor(Sensor.CAMERA), AccessPart.Special(SpecialAccess.ACCESSIBILITY)), unread),
            reachLine(both),
        )
        assertEquals(AccessLine(R.string.plain_reach_unread_only, emptyList(), unread), reachLine(app(unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS), isVpnApp = true, vpnUnread = true)))
        // Read alone: the list stands alone, as before.
        assertEquals(null, reachLine(app(vpnAuthorised = true)).text)
        assertEquals(listOf(AccessPart.Vpn), reachLine(app(vpnAuthorised = true)).read)
        assertEquals(AccessLine(null, listOf(AccessPart.Special(SpecialAccess.ACCESSIBILITY)), unread), specialLine(both))
        assertEquals(
            listOf(
                AccessLine(R.string.plan_holds, listOf(AccessPart.OfSensor(Sensor.CAMERA), AccessPart.Special(SpecialAccess.ACCESSIBILITY)), emptyList()),
                AccessLine(R.string.plan_may_also_hold, emptyList(), unread),
            ),
            planHoldsLines(both),
        )
        assertEquals(
            listOf(AccessLine(R.string.plan_may_hold, emptyList(), listOf(AccessPart.Vpn))),
            planHoldsLines(app(isVpnApp = true, vpnUnread = true)),
        )
        // An unused app's line: what it still holds, then what it may.
        val dormant = Dormancy.dormant(listOf(both), usage(both), "org.visadahyu.datapavan").single()
        assertEquals(DormantLine(R.plurals.dormant_line_may, listOf(StillHolds.SENSITIVE_PERMISSION, StillHolds.SPECIAL_ACCESS), unread), dormantLine(dormant))
        assertEquals(R.plurals.dormant_intro_may, dormantIntro(listOf(dormant)))
        val vpnOnly = app(isVpnApp = true, vpnUnread = true)
        assertEquals(R.plurals.dormant_line_may_only, dormantLine(Dormancy.dormant(listOf(vpnOnly), usage(vpnOnly), "own").single()).text)
        val read = app(special = setOf(SpecialAccess.OVERLAY))
        val readDormant = Dormancy.dormant(listOf(read), usage(read), "own")
        assertEquals(DormantLine(R.plurals.dormant_line, listOf(StillHolds.SPECIAL_ACCESS), emptyList()), dormantLine(readDormant.single()))
        assertEquals(R.plurals.dormant_intro, dormantIntro(readDormant))
    }

    @Test
    fun `the overview's phone line never says no risks alone while the phone's item shows`() {
        assertEquals(listOf(R.string.device_all_clear), phoneLine(emptyList()))
        assertEquals(listOf(R.string.device_all_clear), phoneLine(listOf(FindingKind.VPN_ACTIVE)))
        assertEquals(listOf(R.string.device_all_clear, R.string.summary_phone_unread), phoneLine(listOf(FindingKind.ACCESS_UNREAD)))
        assertEquals(
            listOf(R.string.summary_phone_look, R.string.summary_phone_unread),
            phoneLine(listOf(FindingKind.USB_DEBUGGING, FindingKind.ACCESS_UNREAD)),
        )
    }

    @Test
    fun `the phone's item names each kind with its count and Android's list, the VPN apps last`() {
        val counts = UnreadCounts(mapOf(SpecialAccess.OVERLAY to 3, SpecialAccess.USAGE_ACCESS to 4, SpecialAccess.INSTALL_UNKNOWN_APPS to 1), vpn = 2)
        assertEquals(
            listOf(Screen.OVERLAY to 3, Screen.USAGE_ACCESS to 4, Screen.INSTALL_UNKNOWN_APPS to 1, Screen.VPN to 2),
            unreadKinds(counts),
        )
        // Each has Android's label, for its line and its button (ADR 0054).
        for ((screen, _) in unreadKinds(counts)) assertTrue("$screen", screenLabel(screen) in AndroidLabels.keys)
        assertEquals(emptyList<Pair<Screen, Int>>(), unreadKinds(UnreadCounts()))
    }

    @Test
    fun `a card whose pages include an unread kind never says nothing has changed`() {
        val tool = app(isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS))
        val card = PlanItem(PlanReason.CONTROL_ACCESS, tool, listOf(Screen.ACCESSIBILITY, Screen.INSTALL_UNKNOWN_APPS))
        assertEquals(R.string.plan_cannot_see, outcomeText(unchanged = true, item = card))
        assertEquals(R.string.plan_changed, outcomeText(unchanged = false, item = card))
        // Every page read: as before.
        val read = tool.copy(unread = emptySet())
        assertEquals(R.string.plan_nothing_yet, outcomeText(unchanged = true, item = card.copy(app = read)))
        // The phone's own cards.
        assertEquals(R.string.plan_nothing_yet, outcomeText(unchanged = true, item = PlanItem(PlanReason.USB_DEBUGGING, null, listOf(Screen.DEVELOPER_OPTIONS))))
    }

    @Test
    fun `the journal says Datapavan cannot see where a page opened was of a kind Android does not show`() {
        fun entry(outcome: Outcome, opened: List<Screen>) =
            JournalEntry(1, 2, PlanReason.CONTROL_ACCESS, "org.example.app", opened, ItemState(), ItemState(), outcome)
        val opened = listOf(Screen.ACCESSIBILITY, Screen.INSTALL_UNKNOWN_APPS)
        val unread = listOf(Screen.INSTALL_UNKNOWN_APPS)
        assertEquals(R.string.journal_cannot_see, journalOutcomeText(entry(Outcome.NOTHING_CHANGED, opened), unread))
        // Only pages of kinds Android shows were opened, or Android now shows them all: as before.
        assertEquals(R.string.journal_nothing_changed, journalOutcomeText(entry(Outcome.NOTHING_CHANGED, listOf(Screen.ACCESSIBILITY)), unread))
        assertEquals(R.string.journal_nothing_changed, journalOutcomeText(entry(Outcome.NOTHING_CHANGED, opened), emptyList()))
        assertEquals(R.string.plan_changed, journalOutcomeText(entry(Outcome.CHANGED, opened), unread))
        assertEquals(R.string.journal_kept, journalOutcomeText(entry(Outcome.KEPT, opened), unread))
        assertEquals(R.string.journal_skipped, journalOutcomeText(entry(Outcome.SKIPPED, emptyList()), unread))
        // The words are chosen when shown; the outcome is stored as before.
        val journal = Journal().withEntry(entry(Outcome.NOTHING_CHANGED, opened))
        assertEquals(journal, JournalCodec.decode(JournalCodec.encode(journal)))
    }
}
