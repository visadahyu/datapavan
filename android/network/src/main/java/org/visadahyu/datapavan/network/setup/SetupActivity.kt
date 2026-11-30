package org.visadahyu.datapavan.network.setup

import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.GuideActivity
import org.visadahyu.datapavan.network.MainActivity
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.chain.ToolSearch
import org.visadahyu.datapavan.network.chain.Tools
import org.visadahyu.datapavan.network.guides.GuideLink
import org.visadahyu.datapavan.network.guides.Guides
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.summary.SummaryNotice
import org.visadahyu.datapavan.network.tiles.NetworkTile
import org.visadahyu.datapavan.network.tiles.PauseTile
import org.visadahyu.datapavan.network.tiles.Tiles
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileAnswer
import org.visadahyu.datapavan.safety.ProfileValue
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.setup.Setup
import org.visadahyu.datapavan.setup.SetupProgress
import org.visadahyu.datapavan.setup.SetupStep
import org.visadahyu.datapavan.setup.SummaryChoice

/**
 * Advanced's onboarding and its setup checklist (W9, part 2), in the network process. It opens at Advanced's first
 * start, before the network screen (the audit's launcher and the network screen open it while [Setup.done] is false),
 * again from Settings ("Set up again", [Setup.EXTRA_AGAIN]), and as the checklist alone from Settings and the network
 * screen ([Setup.EXTRA_CHECKLIST]). A step left unfinished resumes where it was ([Steps.next]). Not exported.
 *
 * While ADR 0047's switch is still unasked, onboarding's first two steps are not behind Advanced's own lock: nothing is
 * kept then (unasked reads as the profile in Advanced), and the question must come before any code. Once the question is
 * answered, and as the checklist always ([Steps.guarded]), it is guarded as every other screen of the network part is:
 * the gate composed in place of its content, and its time on screen counted for the lock's timeout ([counting]). "Yes"
 * and "I'm not sure" ask for the code first, where none is set, before the switch turns on (ADR 0047, decision 6).
 */
class SetupActivity : ComponentActivity() {
    private var progress by mutableStateOf(SetupProgress.NEW)

    /** What the screen shows: a step, or the checklist. */
    private var showing by mutableStateOf<SetupStep?>(null)
    private var checklist by mutableStateOf(false)

    /** Whether the question was answered when the screen last looked: the lock guards the screen from then on. */
    private var asked by mutableStateOf(false)

    /** Whether the lock guards the screen now: from the question's answer on, and the checklist always (review K1). */
    private val guarded: Boolean get() = Steps.guarded(asked, checklist)

    private var retentionAsked by mutableStateOf(false)
    private var retentionDays by mutableIntStateOf(0)
    private var search by mutableStateOf<ToolSearch?>(null)
    private var guides by mutableStateOf<List<GuideLink>>(emptyList())
    private var facts by mutableStateOf<Checklist.Facts?>(null)
    private var battery by mutableStateOf<List<BatteryGuides.Step>>(emptyList())
    private var start by mutableStateOf(StartView())

    /** Whether this screen counts for the lock's timeout now: from its start once the question is answered. */
    private var counting = false

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) startTunnel() else start = start.copy(refused = true, starting = false, anyway = false)
    }

    /**
     * Android 13 and later: notifications, asked in the start's context; the start goes on whatever the answer, but only
     * a start the user asked for on the start step, checked again for another VPN ([Steps.next]; review O1).
     */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        SummaryNotice.current?.again()
        goOn()
    }

    /** The checklist's own ask for notifications: its answer only changes what the checklist reads (review O1). */
    private val askChecklistNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        SummaryNotice.current?.again()
        readFacts()
    }

    private val askLocal = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (NetworkVpnService.running.value) {
            try {
                startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_PROXIES))
            } catch (e: IllegalStateException) {
                // The next settle reads it.
            }
        }
        readFacts()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        setTitle(R.string.setup_window_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        val testBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        ScreenProtection.attach(this, screenshotsForTests = testBuild && intent.getBooleanExtra(EXTRA_SCREENSHOTS, false))
        if (savedInstanceState == null && intent.getBooleanExtra(Setup.EXTRA_AGAIN, false)) Setup.update(this, Steps::again)
        start = StartView.restore(savedInstanceState)
        checklist = intent.getBooleanExtra(Setup.EXTRA_CHECKLIST, false)
        asked = Profile.value(this) != ProfileValue.UNASKED
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = startCounting()

                override fun onStop(owner: LifecycleOwner) {
                    if (isChangingConfigurations || !counting) return
                    counting = false
                    val lock = AppLock.of(this@SetupActivity)
                    if (lock.stopped(atOnce = Profile.on(this@SetupActivity))) {
                        AppLock.refresh(this@SetupActivity)
                        ScreenProtection.finishTasks(this@SetupActivity)
                    }
                }
            },
        )
        readProgress()
        setContent {
            NetworkTheme {
                ProtectedContent {
                    if (guarded) Guarded { Screen() } else Screen()
                }
            }
        }
    }

    /** The lock counts this screen once it is guarded, as it counts every guarded screen. */
    private fun startCounting() {
        if (counting || !guarded) return
        counting = true
        AppLock.of(this).started(atOnce = Profile.on(this))
        AppLock.refresh(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        start.save(outState)
    }

    override fun onResume() {
        super.onResume()
        AppLock.refresh(this)
        readProgress()
        if (checklist || showing == null) readFacts()
    }

    @androidx.compose.runtime.Composable
    private fun Screen() {
        val step = showing
        if (checklist || step == null) {
            ChecklistScreen(facts, battery, retentionDays, checklistActions)
            return
        }
        when (step) {
            SetupStep.WHAT -> WhatScreen(onNext = { pass(SetupStep.WHAT) })
            SetupStep.PROFILE -> ProfileScreen(
                beforeStore = ::beforeStore,
                onDone = ::profileAnswered,
            )
            SetupStep.RETENTION -> RetentionScreen(onChosen = { days ->
                ConnectionLog.of(this).choose(days)
                pass(SetupStep.RETENTION)
            })
            SetupStep.TOOL -> ToolScreen(search, guides, onSearch = ::searchTool, onGuide = ::openGuide, onNext = { pass(SetupStep.TOOL) })
            SetupStep.START -> StartScreen(start, guides, startActions)
        }
    }

    /** Reads where onboarding stands, and which screen shows. */
    private fun readProgress() {
        progress = Setup.read(this)
        val log = ConnectionLog.of(this)
        retentionAsked = log.retentionAsked
        retentionDays = log.retentionDays
        asked = Profile.value(this) != ProfileValue.UNASKED
        if (guarded) startCounting()
        showing = Steps.next(progress, Profile.value(this), retentionAsked)
        if (showing == SetupStep.TOOL || showing == SetupStep.START) {
            if (search == null) searchTool()
            if (showing == SetupStep.START) start = start.copy(otherVpn = TunnelState.otherVpnUp(this))
        }
    }

    private fun pass(step: SetupStep) {
        Setup.update(this) { Steps.passed(it, step) }
        readProgress()
        if (showing == null) readFacts()
    }

    /** "Yes" and "I'm not sure" with no code yet: the code first, in the same flow, then the switch (decision 6). */
    private var pendingStore by mutableStateOf<(() -> Unit)?>(null)

    private fun beforeStore(answer: ProfileAnswer, store: () -> Unit) {
        if (answer != ProfileAnswer.NO && !AppLock.of(this).hasCode) pendingStore = store else store()
    }

    /**
     * The question answered, and the summary with it ([wanted], what its switch showed): with the profile on it is off
     * (ADR 0047's table). The running summary reads the answer again at once.
     */
    private fun profileAnswered(@Suppress("UNUSED_PARAMETER") answer: ProfileAnswer, wanted: Boolean) {
        val on = Profile.on(this)
        Setup.update(this) { Steps.passed(it, SetupStep.PROFILE).copy(summary = Steps.summary(on, wanted)) }
        asked = true
        startCounting()
        SummaryNotice.current?.again()
        readProgress()
    }

    @androidx.compose.runtime.Composable
    private fun ProfileScreen(beforeStore: (ProfileAnswer, () -> Unit) -> Unit, onDone: (ProfileAnswer, Boolean) -> Unit) {
        val storing = pendingStore
        // The question stays composed under the code's screen, so that the answer it holds is stored once the code is
        // set; hidden from a screen reader meanwhile, and the code's screen takes every touch.
        androidx.compose.foundation.layout.Box {
            androidx.compose.foundation.layout.Box(
                if (storing != null) androidx.compose.ui.Modifier.clearAndSetSemantics { } else androidx.compose.ui.Modifier,
            ) { ProfileStep(beforeStore, onDone) }
            if (storing != null) {
                org.visadahyu.datapavan.network.lock.SetCodeScreen(
                    onSet = {
                        pendingStore = null
                        storing()
                    },
                    onCancel = { pendingStore = null },
                )
            }
        }
    }

    private fun searchTool() {
        search = null
        lifecycleScope.launch {
            val (found, links) = withContext(Dispatchers.IO) {
                val result = Tools.search(this@SetupActivity, "setup")
                val table = Tools.table(this@SetupActivity)
                result to Guides.installed(Guides.book(this@SetupActivity), table, ::installed)
            }
            search = found
            guides = links
            if (checklist || showing == null) readFacts()
        }
    }

    @Suppress("DEPRECATION")
    private fun installed(app: String): Boolean = try {
        packageManager.getApplicationInfo(app, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun openGuide(link: GuideLink) = startActivity(GuideActivity.intent(this, link.guide, link.packageName))

    private val startActions = StartActions(
        onStart = { anyway ->
            start = start.copy(confirming = false, refused = false, starting = true, anyway = anyway)
            // Read again at the tap: a VPN that came up since the step showed is named before its slot is taken.
            if (Steps.next(starting = true, otherVpn = TunnelState.otherVpnUp(this), anyway = anyway) == Steps.Next.CONFIRM) {
                confirmOtherVpn()
            } else {
                askNotificationsThenConsent()
            }
        },
        onCancelConfirm = { start = start.copy(confirming = false, starting = false, anyway = false) },
        onSkip = { pass(SetupStep.START) },
        onGuide = ::openGuide,
    )

    private fun confirmOtherVpn() {
        start = start.copy(otherVpn = true, confirming = true, starting = false, anyway = false)
    }

    private fun askNotificationsThenConsent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !PhoneFacts.notificationsAllowed(this)) {
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            goOn()
        }
    }

    /**
     * After the notifications' answer, or at once: Android's consent only for the start step's own start, and another VPN
     * that came up meanwhile named first ([Steps.next]; review O1 and its minor).
     */
    private fun goOn() {
        when (Steps.next(start.starting, TunnelState.otherVpnUp(this), start.anyway)) {
            Steps.Next.FACTS -> readFacts()
            Steps.Next.CONFIRM -> confirmOtherVpn()
            Steps.Next.CONSENT -> askConsent()
        }
    }

    /** Android's VPN consent, as the network screen asks it; a refusal is said, and can be tried again. */
    private fun askConsent() {
        val ask = VpnService.prepare(this) ?: return startTunnel()
        try {
            consent.launch(ask)
        } catch (e: ActivityNotFoundException) {
            start = start.copy(refused = true, starting = false, anyway = false)
        }
    }

    private fun startTunnel() {
        startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_START))
        start = start.copy(starting = false, refused = false, anyway = false)
        pass(SetupStep.START)
    }

    /** The checklist's facts, read off the main thread, with the maker's battery guide. */
    private fun readFacts() {
        lifecycleScope.launch {
            val read = withContext(Dispatchers.IO) { PhoneFacts.read(this@SetupActivity, search) }
            val steps = withContext(Dispatchers.IO) { batteryGuide() }
            facts = read
            battery = steps
            retentionDays = ConnectionLog.of(this@SetupActivity).retentionDays
        }
    }

    private fun batteryGuide(): List<BatteryGuides.Step> = try {
        val text = assets.open(BatteryGuides.ASSET).bufferedReader().use { it.readText() }
        BatteryGuides.of(BatteryGuides.parse(text), Build.MANUFACTURER, Build.VERSION.SDK_INT)
    } catch (e: java.io.IOException) {
        emptyList()
    }

    private val checklistActions = ChecklistActions(
        onRetention = { days ->
            ConnectionLog.of(this).choose(days)
            readFacts()
        },
        onNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) {
                askChecklistNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                PhoneFacts.open(this, PhoneFacts.notificationSettings(this))
            }
        },
        onSummary = { on ->
            Setup.update(this) { it.copy(summary = if (on && !Profile.on(this)) SummaryChoice.ON else SummaryChoice.OFF) }
            SummaryNotice.current?.again()
            readFacts()
        },
        onLocalNetwork = {
            // Android asks again after one refusal, and says so by its rationale; after a second it answers at once, so
            // its own page opens instead. "Now" shares whether Android was asked once, so the user is never asked twice.
            if (!NowActivity.askedLocal(this) || shouldShowRequestPermissionRationale(NetworkVpnService.LOCAL_NETWORK)) {
                NowActivity.markAskedLocal(this)
                askLocal.launch(NetworkVpnService.LOCAL_NETWORK)
            } else {
                PhoneFacts.open(this, PhoneFacts.appPage(this))
            }
        },
        onPrivateDns = { PhoneFacts.open(this, PhoneFacts.privateDnsSettings()) },
        onVpnSettings = { PhoneFacts.open(this, PhoneFacts.vpnSettings()) },
        onBatteryList = { PhoneFacts.open(this, PhoneFacts.batteryList()) },
        onAppPage = { PhoneFacts.open(this, PhoneFacts.appPage(this)) },
        onPauseIfUnused = {
            // Android 10 has no such switch, and the checklist offers none there.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PhoneFacts.open(this, PhoneFacts.pauseIfUnused(this))
        },
        onAddTile = ::addTile,
        onNetworkScreen = {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        },
    )

    /** Android 13 and later: Android's own dialog that adds a tile to Quick Settings. */
    private fun addTile(which: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val (service, label) = when (which) {
            Tiles.PAUSE -> PauseTile::class.java to R.string.tile_pause_label
            else -> NetworkTile::class.java to R.string.tile_network_label
        }
        val bar = getSystemService(StatusBarManager::class.java) ?: return
        bar.requestAddTileService(
            ComponentName(this, service),
            getString(label),
            Icon.createWithResource(this, if (which == Tiles.PAUSE) R.drawable.ic_tile_pause else R.drawable.ic_tile_datapavan),
            mainExecutor,
        ) { result ->
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                TunnelState.tile(this, which, added = true)
            }
            readFacts()
        }
    }

    companion object {
        /** Debug builds: keep the screen unprotected, for screenshots taken by a script. */
        const val EXTRA_SCREENSHOTS = "screenshots_for_tests"
    }
}
