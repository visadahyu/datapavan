package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.ChangeKind
import org.visadahyu.datapavan.audit.ItemState
import org.visadahyu.datapavan.audit.Journal
import org.visadahyu.datapavan.audit.JournalCodec
import org.visadahyu.datapavan.audit.JournalEntry
import org.visadahyu.datapavan.audit.OpReads
import org.visadahyu.datapavan.audit.OpState
import org.visadahyu.datapavan.audit.Outcome
import org.visadahyu.datapavan.audit.Plan
import org.visadahyu.datapavan.audit.PlanInput
import org.visadahyu.datapavan.audit.PlanLevel
import org.visadahyu.datapavan.audit.PlanReason
import org.visadahyu.datapavan.audit.Rules
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.SpecialAccess

/**
 * What a plan card, its session's summary and the journal say of how it ended where Android on this phone does not show
 * all an app holds (ADR 0059, point 8, and its review's M1, M2 and m1): never that nothing changed where Datapavan
 * cannot see.
 */
class PlanOutcomesTest {
    private fun app(
        packageName: String = "org.example.vpn",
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
        grantedDangerous = emptyList(),
        sensors = emptySet(),
        special = special,
        isVpnApp = isVpnApp,
        vpnAuthorised = vpnAuthorised,
        uid = 10_123,
        unread = unread,
        vpnUnread = vpnUnread,
    )

    private fun entry(outcome: Outcome, opened: List<Screen>, before: ItemState = ItemState(), after: ItemState = before, packageName: String? = "org.example.vpn") =
        JournalEntry(1, 2, PlanReason.CONTROL_ACCESS, packageName, opened, before, after, outcome)

    @Test
    fun `the journal says Datapavan cannot see where a page opened was of a kind Android does not show`() {
        val tool = app(special = setOf(SpecialAccess.ACCESSIBILITY), unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS))
        val opened = listOf(Screen.ACCESSIBILITY, Screen.INSTALL_UNKNOWN_APPS)
        assertTrue(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, opened), tool))
        assertEquals(R.string.journal_cannot_see, journalOutcomeText(entry(Outcome.NOTHING_CHANGED, opened), cannotSee = true))
        // Only pages of kinds Android shows were opened, or Android now shows them all: as before.
        assertFalse(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, listOf(Screen.ACCESSIBILITY)), tool))
        assertFalse(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, opened), tool.copy(unread = emptySet())))
        assertEquals(R.string.journal_nothing_changed, journalOutcomeText(entry(Outcome.NOTHING_CHANGED, opened), cannotSee = false))
        // The other outcomes say what they said.
        assertFalse(Journal.cannotSee(entry(Outcome.KEPT, opened), tool))
        assertEquals(R.string.plan_changed, journalOutcomeText(entry(Outcome.CHANGED, opened), cannotSee = false))
        assertEquals(R.string.journal_kept, journalOutcomeText(entry(Outcome.KEPT, opened), cannotSee = false))
        assertEquals(R.string.journal_skipped, journalOutcomeText(entry(Outcome.SKIPPED, emptyList()), cannotSee = false))
        // The words are chosen when shown; the outcome is stored as before.
        val journal = Journal().withEntry(entry(Outcome.NOTHING_CHANGED, opened))
        assertEquals(journal, JournalCodec.decode(JournalCodec.encode(journal)))
    }

    @Test
    fun `a lost always-on setting is no VPN permission removed, and the card cannot see whether it changed`() {
        // Before: Android 10 refuses the op, and the app is the always-on VPN app, so it is allowed.
        val always = OpReads.vpn(OpState.UNREAD, isVpnApp = true, inUse = true)
        // After: still refused, and no longer in use; Android 10 does not take the consent back for that.
        val lost = OpReads.vpn(OpState.UNREAD, isVpnApp = true, inUse = false)
        val tool = app(isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), vpnAuthorised = always.authorised, vpnUnread = always.unread)
        val reread = tool.copy(vpnAuthorised = lost.authorised, vpnUnread = lost.unread)
        val before = ItemState.of(tool)
        assertTrue(before.vpn)
        val after = Journal.reread(before, ItemState.of(reread), reread)
        assertTrue(Journal.changes(before, after).none { it.kind == ChangeKind.VPN_REMOVED })
        assertTrue(Journal.changes(before, after).isEmpty())
        assertTrue(Journal.vpnUnseen(before, reread))
        // The card says it cannot see whether anything changed.
        val input = PlanInput(emptyList(), listOf(tool to Rules.forApp(tool)), null, null, emptyMap(), emptyMap(), "org.visadahyu.datapavan")
        val card = Plan.items(input, PlanLevel.LIGHT).items.single()
        assertEquals(PlanReason.CONTROL_ACCESS, card.reason)
        assertEquals(R.string.plan_cannot_see, outcomeText(unchanged = true, item = card, vpnUnseen = true))
        // So does the journal, from what it records and the app as the next audit reads it.
        val recorded = JournalEntry(1, 2, card.reason, tool.packageName, listOf(Screen.ACCESSIBILITY), before, after, Outcome.NOTHING_CHANGED)
        assertTrue(Journal.cannotSee(recorded, reread))
        // A VPN permission read as removed on a phone that shows it is still a change.
        val shown = tool.copy(vpnAuthorised = false, vpnUnread = false)
        assertEquals(listOf(ChangeKind.VPN_REMOVED), Journal.changes(before, Journal.reread(before, ItemState.of(shown), shown)).map { it.kind })
        assertFalse(Journal.vpnUnseen(before, shown))
    }

    @Test
    fun `a kept card does not come back because the always-on setting that showed its VPN permission is gone`() {
        val tool = app(isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), vpnAuthorised = true)
        val input = { app: AppFacts -> PlanInput(emptyList(), listOf(app to Rules.forApp(app)), null, null, emptyMap(), emptyMap(), "org.visadahyu.datapavan") }
        val card = Plan.items(input(tool), PlanLevel.LIGHT).items.single()
        val journal = Journal().withEntry(JournalEntry(1, 2, card.reason, tool.packageName, emptyList(), ItemState.of(tool), ItemState.of(tool), Outcome.KEPT))
        // The next audit: always-on is gone, and Android refuses the op.
        val lost = tool.copy(vpnAuthorised = false, vpnUnread = true)
        assertTrue(Plan.session(Plan.items(input(lost), PlanLevel.LIGHT).items, journal.kept()) { ItemState.of(it.app) }.isEmpty())
        // On a phone that shows the permission as not allowed, the kept card comes back.
        val shown = tool.copy(vpnAuthorised = false)
        assertEquals(listOf(card.key), Plan.session(Plan.items(input(shown), PlanLevel.LIGHT).items, journal.kept()) { ItemState.of(it.app) }.map { it.key })
    }

    @Test
    fun `a session's summary says nothing changed only where Datapavan could see every page`() {
        val apps = mapOf("a" to app("a", unread = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS)), "b" to app("b"))
        val cannotSee = { entry: JournalEntry -> Journal.cannotSee(entry, entry.packageName?.let(apps::get)) }
        val unseen = entry(Outcome.NOTHING_CHANGED, listOf(Screen.INSTALL_UNKNOWN_APPS), packageName = "a")
        val nothing = entry(Outcome.NOTHING_CHANGED, listOf(Screen.ACCESSIBILITY), packageName = "b")
        val skipped = entry(Outcome.SKIPPED, emptyList(), packageName = "c")
        val kept = entry(Outcome.KEPT, emptyList(), packageName = "d")
        val changed = entry(Outcome.CHANGED, listOf(Screen.APP_INFO), before = ItemState(), after = ItemState.UNINSTALLED, packageName = "e")
        val summary = sessionSummary(listOf(unseen, nothing, skipped, kept), cannotSee)
        assertEquals(listOf(unseen), summary.cannotSee)
        // Not left for later, and the session does not say that nothing changed.
        assertEquals(listOf(nothing, skipped), summary.later)
        assertEquals(listOf(kept), summary.kept)
        assertFalse(summary.nothingChanged)
        // Where Datapavan saw every page it opened, nothing changed, as before.
        val seen = sessionSummary(listOf(nothing, skipped, kept), cannotSee)
        assertTrue(seen.cannotSee.isEmpty())
        assertTrue(seen.nothingChanged)
        assertFalse(sessionSummary(listOf(nothing, changed), cannotSee).nothingChanged)
        assertEquals(listOf(changed), sessionSummary(listOf(nothing, changed), cannotSee).changed)
    }

    @Test
    fun `an app gone says cannot see where the page opened was of an app-op kind and Android refused one here`() {
        val opened = listOf(Screen.APP_INFO, Screen.OVERLAY)
        val gone = entry(Outcome.NOTHING_CHANGED, opened)
        assertTrue(Journal.cannotSee(gone, app = null, refusedHere = true))
        // No refusal seen on this phone, or no page of an app-op kind opened: as before.
        assertFalse(Journal.cannotSee(gone, app = null, refusedHere = false))
        assertFalse(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, listOf(Screen.APP_INFO, Screen.ACCESSIBILITY)), app = null, refusedHere = true))
        // The phone's own cards open no app's page.
        assertFalse(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, listOf(Screen.DEVELOPER_OPTIONS), packageName = null), app = null, refusedHere = true))
        // The VPN permission's page is of an app-op kind too.
        assertTrue(Journal.cannotSee(entry(Outcome.NOTHING_CHANGED, listOf(Screen.VPN)), app = null, refusedHere = true))
        assertEquals(setOf(Screen.OVERLAY, Screen.USAGE_ACCESS, Screen.INSTALL_UNKNOWN_APPS, Screen.ALL_FILES, Screen.VPN), Plan.APP_OP_SCREENS)
        // A refusal seen on this phone: any app's, a system app's included.
        assertTrue(OpReads.refusedHere(listOf(app(), app("system", unread = setOf(SpecialAccess.OVERLAY)))))
        assertTrue(OpReads.refusedHere(listOf(app(isVpnApp = true, vpnUnread = true))))
        assertFalse(OpReads.refusedHere(listOf(app(special = setOf(SpecialAccess.OVERLAY)))))
    }
}
