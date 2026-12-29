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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import org.visadahyu.datapavan.network.summary.EventsNotice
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
 * the gate composed in place of its content, its stores read only once the lock is open (W9 part 1's review N11), and
 * its time on screen counted for the lock's timeout ([count]), a rotation handed over as on every guarded screen
 * (review O2). A code set while the switch is unasked guards the question too (review O3), and an answer stored guards
 * the screen at once, "I'm not sure"'s screen of costs included (review O4). "Yes" and "I'm not sure" ask for the code
 * first, where none is set, before the switch turns on (ADR 0047, decision 6).
 */
class SetupActivity : ComponentActivity() {
    private var progress by mutableStateOf(SetupProgress.NEW)

    /** What the screen shows: a step, or the checklist. */
    private var showing by mutableStateOf<SetupStep?>(null)
    private var checklist by mutableStateOf(false)

    /** Whether the question was answered when the screen last looked: the lock guards the screen from then on. */
    private var asked by mutableStateOf(false)

    /** Whether Advanced's own code is set: with one, the lock guards the question too (review O3). */
    private var hasCode by mutableStateOf(false)

    /**
     * Whether the lock guards the screen now: from the question's answer on, the checklist always (W9 part 1's review
     * K1), and wherever a code is set (review O3).
     */
    private val guarded: Boolean get() = Steps.guarded(asked, checklist, hasCode)

    /** "Set up again" asked: its steps are started again once the lock is passed, never before (review, its minor). */
    private var again = false

    /** Whether the stores were read since the screen was made: nothing of them is drawn before. */
    private var progressRead by mutableStateOf(false)

    private var retentionAsked by mutableStateOf(false)
    private var retentionDays by mutableIntStateOf(0)

    /** "Set up again" asks for the retention of a log that has days: a shorter one that would delete some is taken on a second tap. */
    private var shorter by mutableStateOf<org.visadahyu.datapavan.network.log.ShorterLog?>(null)
    private val retentionTaps by lazy {
        org.visadahyu.datapavan.network.log.RetentionTaps.of(
            this,
            choose = { days ->
                ConnectionLog.of(this).choose(days)
                pass(SetupStep.RETENTION)
            },
            ask = { shorter = it },
        )
    }
    private var search by mutableStateOf<ToolSearch?>(null)
    private var guides by mutableStateOf<List<GuideLink>>(emptyList())
    private var facts by mutableStateOf<Checklist.Facts?>(null)

    /** Whether this phone could not keep what the marks in the notice need, as the user last turned them on. */
    private var marksRefused = false
    private var battery by mutableStateOf<List<BatteryGuides.Step>>(emptyList())
    private var start by mutableStateOf(StartView())

    /** The screen's count for the lock's timeout: from its start once it is guarded, a rotation handed over (review O2). */
    private val count by lazy { org.visadahyu.datapavan.network.lock.LockGate.Count(AppLock.of(this)) }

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
        again = savedInstanceState?.getBoolean(SAVED_AGAIN) ?: intent.getBooleanExtra(Setup.EXTRA_AGAIN, false)
        start = StartView.restore(savedInstanceState)
        checklist = intent.getBooleanExtra(Setup.EXTRA_CHECKLIST, false)
        // The timeout first, before the screen decides whether it may read its stores (W9 part 1's review N11).
        AppLock.of(this).expire(atOnce = Profile.on(this))
        AppLock.refresh(this)
        readGuard()
        org.visadahyu.datapavan.network.lock.LockGate.track(this)
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    startCounting()
                    // A question left open may name days that went since, or were added.
                    retentionTaps.cancelled()
                }

                override fun onStop(owner: LifecycleOwner) {
                    // A rotation hands over; a leave under the profile closes the lock, and back into the audit only the
                    // network part's screens end (W9 part 1's review N3).
                    if (count.stop(isChangingConfigurations, atOnce = Profile.on(this@SetupActivity))) {
                        org.visadahyu.datapavan.network.lock.LockGate.closed(this@SetupActivity)
                    }
                }
            },
        )
        // Behind the lock, the stores are read each time the screen starts with the lock open, and as it opens.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppLock.gate.collect { gate -> if (guarded && gate == AppLock.Gate.OPEN) readAll() }
            }
        }
        setContent {
            NetworkTheme {
                ProtectedContent {
                    // One place in the composition, guarded or not: the answer stored keeps its screen (review O4).
                    Guarded(guarded) { Screen() }
                }
            }
        }
    }

    /** The lock counts this screen once it is guarded, as it counts every guarded screen; only while it is started. */
    private fun startCounting() {
        if (!guarded || count.counting || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        count.start(atOnce = Profile.on(this))
        AppLock.refresh(this)
    }

    /** What decides the guard, which the lock reads too: whether the question is answered, and whether a code is set. */
    private fun readGuard() {
        asked = Profile.value(this) != ProfileValue.UNASKED
        hasCode = AppLock.of(this).hasCode
    }

    /** Whether the screen may read its stores now: outside the lock, or with it open (W9 part 1's review N11). */
    private fun mayRead(): Boolean = !guarded || AppLock.isOpen(this)

    private fun readAll() {
        readProgress()
        if (checklist || showing == null) readFacts()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        start.save(outState)
        outState.putBoolean(SAVED_AGAIN, again)
    }

    override fun onResume() {
        super.onResume()
        AppLock.refresh(this)
        readGuard()
        startCounting()
        // Behind the lock, the gate's watch reads them as the screen starts.
        if (!guarded) readAll()
    }

    @androidx.compose.runtime.Composable
    private fun Screen() {
        if (!progressRead) return
        // N5 (ADR 0047, decision 7): every page's first line says that every app is held, only behind the code.
        val held by NetworkVpnService.held.collectAsState()
        androidx.compose.runtime.CompositionLocalProvider(LocalHeld provides (held && guarded)) { StepScreen() }
    }

    @androidx.compose.runtime.Composable
    private fun StepScreen() {
        val step = showing
        if (checklist || step == null) {
            ChecklistScreen(facts, battery, retentionDays, checklistActions)
            return
        }
        when (step) {
            SetupStep.WHAT -> WhatScreen(onNext = { pass(SetupStep.WHAT) })
            SetupStep.PROFILE -> ProfileStep(
                gated = { answer -> answer != ProfileAnswer.NO && !AppLock.of(this).hasCode },
                gate = { proceed, cancel -> org.visadahyu.datapavan.network.lock.SetCodeGate(onSet = proceed, onCancel = cancel) },
                onStored = { answerStored() },
                onDone = ::profileAnswered,
            )
            SetupStep.RETENTION -> RetentionScreen(
                present = retentionDays.takeIf { retentionAsked }, shorter = shorter, onYes = retentionTaps::confirmed, onNo = retentionTaps::cancelled,
                onChosen = retentionTaps::tapped,
            )
            SetupStep.TOOL -> ToolScreen(search, guides, onSearch = ::searchTool, onGuide = ::openGuide, onNext = { pass(SetupStep.TOOL) })
            SetupStep.START -> StartScreen(start, guides, startActions)
        }
    }

    /**
     * Reads where onboarding stands, and which screen shows; behind a closed lock, nothing (W9 part 1's review N11).
     * "Set up again" starts the steps again here, once the lock is passed. The tool is searched for its step, the start
     * and the checklist, whose Private DNS item reads whether a tool answers in proxy mode (the review's minor).
     */
    private fun readProgress() {
        readGuard()
        if (!mayRead()) return
        if (again) {
            again = false
            Setup.update(this, Steps::again)
        }
        progress = Setup.read(this)
        val log = ConnectionLog.of(this)
        retentionAsked = log.retentionAsked
        retentionDays = log.retentionDays
        startCounting()
        showing = Steps.next(progress, Profile.value(this), retentionAsked)
        progressRead = true
        if (checklist || showing == null || showing == SetupStep.TOOL || showing == SetupStep.START) {
            if (search == null) searchTool()
            if (!checklist && showing == SetupStep.START) start = start.copy(otherVpn = TunnelState.otherVpnUp(this))
        }
    }

    private fun pass(step: SetupStep) {
        Setup.update(this) { Steps.passed(it, step) }
        // N5, the maintainer's decision of 2026-11-30 (ADR 0047, decision 7): the start step passed, by "Start" or "Not
        // now", ends a hold of every app that a start without the user began, once the file says so.
        if (step == SetupStep.START) NetworkVpnService.handSetupDone()
        readProgress()
        if (showing == null) readFacts()
    }

    /**
     * An answer stored: the screen is guarded from now on, "I'm not sure"'s screen of costs and its switch included, and
     * counted for the lock, so that leaving it closes the lock under the profile (review O4).
     */
    private fun answerStored() {
        readGuard()
        startCounting()
    }

    /**
     * The question answered, and the summary with it ([wanted], what its switch showed), and whether it tells of the microphone and the cameras
     * ([sensors], likewise): with the profile on both are off (ADR 0047's table). The running summary reads the answer again at once.
     */
    private fun profileAnswered(@Suppress("UNUSED_PARAMETER") answer: ProfileAnswer, wanted: Boolean, sensors: Boolean) {
        val summary = Steps.summary(Profile.on(this), wanted)
        Setup.update(this) { Steps.passed(it, SetupStep.PROFILE).copy(summary = summary, sensors = sensors && summary == SummaryChoice.ON) }
        answerStored()
        SummaryNotice.current?.again()
        readProgress()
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

    /** The checklist's facts, read off the main thread, with the maker's battery guide; behind a closed lock, nothing. */
    private fun readFacts() {
        if (!mayRead()) return
        lifecycleScope.launch {
            val read = withContext(Dispatchers.IO) { PhoneFacts.read(this@SetupActivity, search) }
            val steps = withContext(Dispatchers.IO) { batteryGuide() }
            facts = read.copy(marksRefused = marksRefused)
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
        onSensors = { on ->
            Setup.update(this) { it.copy(sensors = on && !Profile.on(this)) }
            SummaryNotice.current?.again()
            readFacts()
        },
        onEvents = { on ->
            Setup.update(this) { it.copy(events = on && !Profile.on(this)) }
            EventsNotice.follow(this)
            readFacts()
        },
        onMarks = { on ->
            val marks = org.visadahyu.datapavan.network.summary.NoticeMarks.of(this)
            fun take(yes: Boolean) {
                marksRefused = on && !yes
                Setup.update(this) { it.copy(marks = yes && !Profile.on(this)) }
                // Each yes begins with nothing kept of a one before.
                if (!yes) marks.forget()
                EventsNotice.follow(this)
                readFacts()
            }
            if (on) marks.keeps { kept -> runOnUiThread { take(kept) } } else take(false)
        },
        onEventsSettings = {
            val channel = EventsNotice.reach(this) == Checklist.Reach.CHANNEL_OFF
            PhoneFacts.open(this, if (channel) PhoneFacts.eventsSettings(this) else PhoneFacts.notificationSettings(this))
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
            // The checklist offers it from Android 12 (PhoneFacts.battery).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PhoneFacts.open(this, PhoneFacts.pauseIfUnused(this))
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

        private const val SAVED_AGAIN = "setup_again"
    }
}
