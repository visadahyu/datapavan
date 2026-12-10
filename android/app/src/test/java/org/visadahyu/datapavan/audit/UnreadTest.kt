package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.ui.AccessPart
import org.visadahyu.datapavan.ui.planHoldsLines

/**
 * What the audit says where Android on this phone refuses to show another app's access (ADR 0059): point 4's counts,
 * point 5's rules, point 7's unused apps, point 8's pages and point 9's kept cards. Point 1's mapping is OpReadsTest's,
 * point 2's test over every sentence AccessLinesTest's.
 */
class UnreadTest {
    private val day = UsageFacts.DAY
    private val now = 1_000 * day
    private val camera = "android.permission.CAMERA"
    private val overlay = SpecialAccess.OVERLAY
    private val usageAccess = SpecialAccess.USAGE_ACCESS
    private val install = SpecialAccess.INSTALL_UNKNOWN_APPS

    private fun app(
        packageName: String = "org.example.app",
        isSystem: Boolean = false,
        installer: String? = null,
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
        isSystem = isSystem,
        enabled = true,
        installer = installer,
        firstInstall = 0,
        lastUpdate = 0,
        grantedDangerous = granted,
        sensors = sensors,
        special = special,
        isVpnApp = isVpnApp,
        vpnAuthorised = vpnAuthorised,
        uid = 10_000 + packageName.hashCode().mod(10_000),
        launcherIcon = true,
        unread = unread,
        vpnUnread = vpnUnread,
    )

    private fun device() = DeviceFacts(usbDebugging = false, wirelessDebugging = false, userCertificateAuthorities = emptyList(), vpnActive = false, integrity = null)

    /** Every app last opened 120 days ago. */
    private fun usage(apps: List<AppFacts>) = UsageFacts(
        readAt = now,
        network = mapOf(30 to emptyMap<Int, NetworkUse>(), 7 to emptyMap()),
        lastUsed = apps.associate { it.packageName to now - 120 * day },
        recordsSince = 0,
    )

    private fun input(apps: List<AppFacts>, usage: UsageFacts?, device: List<FindingKind> = emptyList()) = PlanInput(
        device, apps.map { it to Rules.forApp(it) }, usage, trackers = null, trackerInfo = emptyMap(), floor = emptyMap(),
        ownPackage = "org.visadahyu.datapavan",
    )

    @Test
    fun `the phone's item counts the apps that are not system apps, and the VPN apps for the VPN permission`() {
        val apps = listOf(
            app("a", unread = setOf(install, overlay)),
            app("b", unread = setOf(overlay)),
            // A kind only system apps ask for is left out.
            app("system.ui", isSystem = true, unread = setOf(overlay, usageAccess)),
            app("vpn", isVpnApp = true, vpnUnread = true),
            app("system.vpn", isSystem = true, isVpnApp = true, vpnUnread = true),
            app("read", special = setOf(overlay)),
        )
        val counts = UnreadCounts.of(apps)
        assertEquals(listOf(overlay to 2, install to 1), counts.special.toList())
        assertEquals(1, counts.vpn)
        // Where only system apps' access was refused, every count is 0: no item.
        val system = UnreadCounts.of(listOf(app("system.ui", isSystem = true, unread = setOf(overlay)), app("system.vpn", isSystem = true, isVpnApp = true, vpnUnread = true)))
        assertEquals(UnreadCounts(), system)
        assertFalse(FindingKind.ACCESS_UNREAD in Rules.forDevice(device(), nowYearMonth = 202_612, unread = system))
        assertTrue(FindingKind.ACCESS_UNREAD in Rules.forDevice(device(), nowYearMonth = 202_612, unread = counts))
        assertEquals(Severity.INFO, FindingKind.ACCESS_UNREAD.severity)
        // Where every app's access was read: no item.
        val read = UnreadCounts.of(listOf(app("read", special = setOf(overlay), isVpnApp = true, vpnAuthorised = true)))
        assertFalse(read.any)
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(device(), nowYearMonth = 202_612, unread = read))
        // Information among the phone's own: no plan item.
        assertTrue(Plan.items(input(emptyList(), usage = null, device = listOf(FindingKind.ACCESS_UNREAD)), PlanLevel.STRICT).items.isEmpty())
    }

    @Test
    fun `install unknown apps unread is a finding only where the phone records the app as an installer`() {
        val store = app("org.example.store", unread = setOf(install))
        val others = listOf(app("org.example.one", installer = "org.example.store"), app("org.example.two", installer = "org.example.store"))
        val installed = Rules.installedBy(listOf(store) + others)
        assertEquals(mapOf("org.example.store" to listOf("org.example.one", "org.example.two")), installed)
        // It has installed apps: a finding at INSTALLS_APPS' severity, which is never given, since it claims the grant.
        val findings = Rules.forApp(store, installed = installed.getValue(store.packageName))
        assertTrue(FindingKind.INSTALLED_APPS in findings)
        assertFalse(FindingKind.INSTALLS_APPS in findings)
        assertEquals(FindingKind.INSTALLS_APPS.severity, FindingKind.INSTALLED_APPS.severity)
        // It installed nothing the phone records: information on its page, never among the apps with findings.
        val alone = Rules.forApp(store)
        assertEquals(listOf(FindingKind.UNKNOWN_SOURCE), alone)
        assertFalse(AppQuery.matches(AppFilter.WITH_FINDINGS, ListedApp(store, alone), null))
        assertTrue(AppQuery.matches(AppFilter.WITH_FINDINGS, ListedApp(store, findings), null))
        // A system app gets neither; a grant Android showed is INSTALLS_APPS, as before.
        assertEquals(emptyList<FindingKind>(), Rules.forApp(store.copy(isSystem = true), installed = listOf("org.example.one")))
        val shown = Rules.forApp(app(special = setOf(install)), installed = listOf("org.example.one"))
        assertTrue(FindingKind.INSTALLS_APPS in shown)
        assertFalse(FindingKind.INSTALLED_APPS in shown)
        // Unread access of another kind with installs recorded is no finding either.
        assertFalse(FindingKind.INSTALLED_APPS in Rules.forApp(app(unread = setOf(overlay)), installed = listOf("org.example.one")))
        // An app the phone names as its own installer installed nothing.
        assertTrue(Rules.installedBy(listOf(app("self", installer = "self"))).isEmpty())
        // A plan card of its own (the coordinator's decision, 2026-12-10), with the app's install page, at the medium
        // level as INSTALLS_APPS; none for an app that installed nothing the phone records.
        val withInstalls = input(emptyList(), usage = null).copy(apps = listOf(store to findings))
        val card = Plan.items(withInstalls, PlanLevel.MEDIUM).items.single()
        assertEquals(PlanReason.INSTALLED_APPS, card.reason)
        assertEquals(PlanClass.B, card.reason.planClass)
        assertEquals(listOf(Screen.INSTALL_UNKNOWN_APPS), card.screens)
        assertTrue(Plan.items(withInstalls, PlanLevel.LIGHT).items.isEmpty())
        assertTrue(Plan.items(input(listOf(store), usage = null), PlanLevel.STRICT).items.isEmpty())
    }

    @Test
    fun `an unused app that may still hold unread access is listed, and makes no plan item of its own`() {
        val apps = listOf(
            app("only.unread", unread = setOf(install)),
            app("only.vpn", isVpnApp = true, vpnUnread = true),
            app("camera.and.overlay", granted = listOf(camera), sensors = setOf(Sensor.CAMERA), unread = setOf(overlay)),
            app("nothing"),
        )
        val dormant = Dormancy.dormant(apps, usage(apps), "org.visadahyu.datapavan").associate { it.app.packageName to it.holds }
        assertEquals(setOf("only.unread", "only.vpn", "camera.and.overlay"), dormant.keys)
        assertEquals(setOf(StillHolds.MAY_SPECIAL_ACCESS), dormant["only.unread"])
        assertEquals(setOf(StillHolds.MAY_VPN_PERMISSION), dormant["only.vpn"])
        assertEquals(setOf(StillHolds.SENSITIVE_PERMISSION, StillHolds.MAY_SPECIAL_ACCESS), dormant["camera.and.overlay"])
        assertEquals(setOf(StillHolds.MAY_SPECIAL_ACCESS, StillHolds.MAY_VPN_PERMISSION), StillHolds.entries.filter { it.may }.toSet())
        // The plan: no card for what may be held alone; the camera's card takes the overlay's page after its own.
        val items = Plan.items(input(apps, usage(apps)), PlanLevel.STRICT).items
        assertEquals(listOf("camera.and.overlay"), items.map { it.app?.packageName })
        assertEquals(PlanReason.NOT_OPENED_SENSITIVE, items.single().reason)
        assertEquals(listOf(Screen.APP_INFO, Screen.UNUSED_APP_SETTING, Screen.OVERLAY), items.single().screens)
    }

    @Test
    fun `a card takes the pages of what its app may also hold, the VPN settings for a VPN app`() {
        val tool = app("vpn.tool", isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), unread = setOf(install, overlay), vpnUnread = true)
        assertEquals(listOf(Screen.OVERLAY, Screen.INSTALL_UNKNOWN_APPS, Screen.VPN), Plan.unreadScreens(tool))
        val item = Plan.items(input(listOf(tool), usage = null), PlanLevel.LIGHT).items.single()
        assertEquals(PlanReason.CONTROL_ACCESS, item.reason)
        assertEquals(listOf(Screen.ACCESSIBILITY, Screen.OVERLAY, Screen.INSTALL_UNKNOWN_APPS, Screen.VPN), item.screens)
        assertEquals(Screen.USAGE_ACCESS, Plan.screenOf(usageAccess))
    }

    @Test
    fun `a card kept on Android 10 comes back once after an update shows what Android refused, and its holds line names it`() {
        // Android 10: a VPN app with accessibility, whose install unknown apps and VPN permission Android refuses to show.
        val on10 = app("vpn.tool", isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), unread = setOf(install), vpnUnread = true)
        // The same app after the update to Android 11, which shows both, granted.
        val on11 = on10.copy(special = setOf(SpecialAccess.ACCESSIBILITY, install), unread = emptySet(), vpnAuthorised = true, vpnUnread = false)
        val session = { app: AppFacts, journal: Journal ->
            Plan.session(Plan.items(input(listOf(app), usage = null), PlanLevel.LIGHT).items, journal.kept()) { ItemState.of(it.app) }
        }
        // The user keeps the card on Android 10, as the plan's screen records it, in the journal's file.
        val card = session(on10, Journal()).single()
        val kept = Journal().withSession(JournalSession(1, PlanLevel.LIGHT))
            .withEntry(JournalEntry(1, 2, card.reason, on10.packageName, emptyList(), ItemState.of(on10), ItemState.of(on10), Outcome.KEPT))
        val file = JournalCodec.encode(kept)
        // The kept state holds what Android showed alone: the file names no kind Android refused to show.
        assertFalse(SpecialAccess.INSTALL_UNKNOWN_APPS.name in file)
        val journal = JournalCodec.decode(file)
        assertEquals(kept, journal)
        // Still on Android 10, the card stays kept.
        assertTrue(session(on10, journal).isEmpty())
        // After the update the user kept it without knowing what it held: it comes back, and its holds line names what
        // Android now shows, with nothing said to be unread.
        val back = session(on11, journal).single()
        assertEquals(card.key, back.key)
        val lines = planHoldsLines(back.app!!)
        assertEquals(listOf(R.string.plan_holds), lines.map { it.text })
        assertTrue(AccessPart.Special(install) in lines.single().read)
        assertTrue(AccessPart.Vpn in lines.single().read)
        assertTrue(lines.single().unread.isEmpty())
        // Kept again as it now is, it stays kept: it came back once.
        val keptAgain = journal.withEntry(JournalEntry(2, 3, back.reason, on11.packageName, emptyList(), ItemState.of(on11), ItemState.of(on11), Outcome.KEPT))
        assertTrue(session(on11, JournalCodec.decode(JournalCodec.encode(keptAgain))).isEmpty())
        // Shown on Android 11 as not granted, nothing differs from what was kept: it stays kept.
        assertTrue(session(on10.copy(unread = emptySet(), vpnUnread = false), journal).isEmpty())
    }
}
