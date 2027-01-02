package org.visadahyu.datapavan.network

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import android.os.CancellationSignal
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.visadahyu.datapavan.network.activity.DayMarks
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.lock.Asked
import org.visadahyu.datapavan.network.lock.AsksAndroid
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.SensitiveCopy
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.network.tunnel.Changes
import org.visadahyu.datapavan.network.tunnel.DocumentRead
import org.visadahyu.datapavan.network.tunnel.Import
import org.visadahyu.datapavan.network.tunnel.PickedDocument
import org.visadahyu.datapavan.network.tunnel.PickedFile
import org.visadahyu.datapavan.network.tunnel.Refusals
import org.visadahyu.datapavan.network.tunnel.Routes
import org.visadahyu.datapavan.network.tunnel.TunnelStates
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.qr.Capture
import org.visadahyu.datapavan.network.tunnel.qr.QrClient
import org.visadahyu.datapavan.network.tunnel.qr.QrDecode
import org.visadahyu.datapavan.network.ui.ConfigurationView
import org.visadahyu.datapavan.network.ui.FileQuestion
import org.visadahyu.datapavan.network.ui.FileSaid
import org.visadahyu.datapavan.network.ui.PendingView
import org.visadahyu.datapavan.network.ui.Source
import org.visadahyu.datapavan.network.ui.TunnelActions
import org.visadahyu.datapavan.network.ui.TunnelsView
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.chain.ToolKeys
import org.visadahyu.datapavan.network.chain.ToolSearch
import org.visadahyu.datapavan.network.chain.Tools
import org.visadahyu.datapavan.network.guides.Guides
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.ui.AppChoice
import org.visadahyu.datapavan.network.ui.ChainActions
import org.visadahyu.datapavan.network.ui.ChainView
import org.visadahyu.datapavan.network.ui.LogSwitch
import org.visadahyu.datapavan.network.ui.NetworkScreen
import org.visadahyu.datapavan.network.ui.NetworkTheme

class MainActivity : ComponentActivity(), AsksAndroid {
    /** Android refused the VPN consent the last time the network part asked. */
    private val refused = mutableStateOf(false)

    /**
     * Another VPN is up as the user asks to start (W9, part 2; the audit's critical 1): the screen says what starting does
     * and starts only on a second, explicit tap.
     */
    private val otherVpnAsk = mutableStateOf(false)

    /** No other VPN is seen, but Android took the slot from the last run (review T2): the dialog says it may be one. */
    private val otherVpnMaybe = mutableStateOf(false)

    /** Under Android's lockdown, a stop asked: the screen says that the phone then has no traffic, and stops on a tap. */
    private val lockdownAsk = mutableStateOf(false)

    /** How many items of the setup checklist need attention (W9, part 2), read each time the screen opens. */
    private val setupAttention = mutableIntStateOf(0)

    /** How long the connection log keeps its records, and whether the user just deleted it. */
    private val retention = mutableIntStateOf(0)
    private val deleted = mutableStateOf(false)

    /** A shorter retention that would delete days of the log: the screen says how many, and takes it on a second tap ([RetentionTaps]). */
    private val shorter = mutableStateOf<org.visadahyu.datapavan.network.log.ShorterLog?>(null)
    private val retentionTaps by lazy {
        org.visadahyu.datapavan.network.log.RetentionTaps.of(
            this,
            choose = { days ->
                ConnectionLog.of(this).choose(days)
                retention.intValue = days
                deleted.value = false
            },
            ask = { shorter.value = it },
        )
    }

    /** Whether the phone has a screen lock (a PIN, pattern or password), read again each time the screen opens. */
    private val screenLock = mutableStateOf(false)

    /** The user's circumvention tool and the chain through it (W6). */
    private val chain = mutableStateOf(
        ChainView(null, on = false, allApps = true, apps = emptySet(), logDestinations = false, udp = false, user = null, password = null, choices = emptyList()),
    )

    /** The names of apps that go directly (W8, part 1): the user's setting, the way now, the data pack's ways. */
    private val dns = mutableStateOf(
        org.visadahyu.datapavan.network.ui.DnsView(
            running = false, status = null, choice = org.visadahyu.datapavan.network.dns.DnsSettings.Choice.Odoh,
            strict = false, only = false, notify = false, notifyRefused = false, pairs = "", catalogue = null, probe = null,
        ),
    )

    /**
     * Android 13 and later: the fallback's notification shows only once the user allows the network part's
     * notifications, so "Notify me" asks for that when it is turned on; refused, it stays off and the screen says why
     * (W8's fix round, review R-M3).
     */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        when {
            !granted -> dns.value = dns.value.copy(notify = false, notifyRefused = true)
            // Not the user's own word on "Notify me", which would stay when the switch goes off (DnsSettings.turnOnlyOdoh).
            askedByOnlyOdoh -> {
                dns.value = dns.value.copy(notifyRefused = false)
                readDns()
            }
            else -> setNotify(true)
        }
        askedByOnlyOdoh = false
    }

    /** Whether Android was asked for its leave to notify since "Only Oblivious DoH" turned "Notify me" on. */
    private var askedByOnlyOdoh = false

    /** Whether Android lets the network part post notifications. */
    private fun notificationsAllowed(): Boolean = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /**
     * "Notify me": kept, and the notification shown or taken away at once. It is no part of the engine's setting, so
     * the engine is not told, and keeps what it learned (review R-m1).
     */
    private fun setNotify(on: Boolean) {
        org.visadahyu.datapavan.network.dns.DnsSettings.of(this).notify = on
        dns.value = dns.value.copy(notify = on, notifyRefused = false)
        NetworkVpnService.noticeNames()
    }

    /** The apps the user left out of the tunnel (ADR 0041). */
    private val leftOut = mutableStateOf(emptySet<String>())

    /** The chain's tool while the chain is on, never left out of the tunnel (C1, the audit's J2). */
    private val chainTool = mutableStateOf<String?>(null)

    /** Whether the sealed settings were lost and the user has not read so yet (W9, part 3b; [SealedSettings.lost]). */
    private val settingsLost = mutableStateOf(false)

    /** Whether the sealed settings cannot be opened now (W9, part 3b; [SealedSettings.State.CLOSED]). */
    private val settingsClosed = mutableStateOf(false)

    /** Whether the sealed settings were open at this screen's last read of them; on the main thread only. */
    private var storesOpen = false

    /** Tracker blocking's settings and its global pause (W8, part 3a; ADR 0053), read again each second while shown. */
    private val blocking = mutableStateOf(org.visadahyu.datapavan.network.ui.BlockingSettingsView())

    /** The apps whose internet the user limited, with the names the phone gives them (ADR 0067, decision 5 (b)). */
    private val internet = mutableStateOf(org.visadahyu.datapavan.network.internet.InternetView())
    private val internetNames = mutableStateOf(emptyMap<String, String>())
    private val newWithNoScreen = mutableStateOf(emptySet<String>())
    private var newRead = emptySet<String>()

    /** A tap on the new apps (ADR 0070), kept, handed to the running tunnel and read again. */
    private fun changeInternet(change: (org.visadahyu.datapavan.network.internet.InternetSettings) -> Unit) {
        org.visadahyu.datapavan.network.internet.InternetChange.change(this, change)
        readBlocking()
    }

    private val newAppsActions = org.visadahyu.datapavan.network.ui.NewAppsActions(
        onChoose = { use -> changeInternet { it.forNew = use } },
        onAllow = { changeInternet { it.allowNew() } },
        onKeep = { changeInternet { it.looked(it.newcomers().keys) } },
    )

    /** Reads blocking's settings, the pause's end (an ended one forgotten), whether the user's tool carries the apps, and each app's internet. */
    private fun readBlocking() {
        val limited = org.visadahyu.datapavan.network.internet.InternetView.read(this, System.currentTimeMillis(), tries = null)
        internet.value = limited
        // Asked of Android only as the new ones change: this is read again each second.
        if (limited.newcomers.keys != newRead) {
            newRead = limited.newcomers.keys
            newWithNoScreen.value = newRead.filterTo(HashSet()) { org.visadahyu.datapavan.network.internet.NewAppsPhone.noScreen(packageManager, it) }
        }
        internetNames.value = (limited.choices.keys + limited.newcomers.keys).mapNotNull { name ->
            try {
                @Suppress("DEPRECATION")
                name to packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }.toMap()
        val settings = org.visadahyu.datapavan.network.blocking.BlockingSettings.of(this)
        val chain = ChainSettings.of(this)
        blocking.value = org.visadahyu.datapavan.network.ui.BlockingSettingsView(
            on = settings.on,
            browsers = settings.browsers,
            toolDns = settings.toolDns,
            toolChained = chain.on && chain.lastTool != null,
            pausedUntil = settings.pausedUntil(System.currentTimeMillis()),
            // As the engine was last handed them; with the tunnel off, while this process holds no copy of the scan.
            gradesWait = org.visadahyu.datapavan.network.blocking.BlockingState.facts.value?.gradesWait
                ?: (org.visadahyu.datapavan.safety.Profile.on(this) && !org.visadahyu.datapavan.network.blocking.ScanMemory.has()),
        )
    }

    /**
     * A change of blocking, kept and handed to the running tunnel: [full] for a setting that changes what is covered,
     * which has the service read the apps again; not for the pause, which it hands at once.
     */
    private fun changeBlocking(full: Boolean, change: (org.visadahyu.datapavan.network.blocking.BlockingSettings) -> Unit) {
        // The same handover as the "Pause blocking" tile's (W9, part 2).
        org.visadahyu.datapavan.network.blocking.BlockingChange.change(this, full, change)
        readBlocking()
    }

    private val blockingActions = org.visadahyu.datapavan.network.ui.BlockingSettingsActions(
        onOn = { on -> changeBlocking(full = true) { it.on = on } },
        onBrowsers = { on -> changeBlocking(full = true) { it.browsers = on } },
        onToolDns = { on -> changeBlocking(full = false) { it.toolDns = on } },
        onPause = { changeBlocking(full = false) { it.pause(System.currentTimeMillis()) } },
        onResume = { changeBlocking(full = false) { it.resume() } },
    )

    /**
     * What the screen knows for the switch "Log where apps connect ..." (LogSwitch): whether an app's own proxy was
     * seen since the engine started, read with the configurations' states, and whether a row linked to it.
     */
    private val logSwitch = mutableStateOf(LogSwitch.View())

    /** [NetworkProcess.Screen.cleared] when the switch's sticky value was last read: it restarts when that moves. */
    private var seenCleared = NetworkProcess.screen.value.cleared

    /** Debug builds: the only apps the end-to-end test sends through the tunnel, comma-separated. */
    private var onlyApps: String? = null

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) startTunnel() else refused.value = true
    }

    /**
     * The WireGuard configurations and the import (W7, part 2), kept across the screen's recreation, the confirmation
     * among them (fix round, screens review M1).
     */
    private val model: TunnelModel by lazy { ViewModelProvider(this)[TunnelModel::class.java] }
    private val tunnels get() = model.tunnels

    /** Where the store and the Keystore are used: off the main thread, one thing at a time, never a document's read. */
    private val worker get() = TunnelModel.worker

    /** The slot the import under way replaces, or null for a new configuration. Not secret: kept across a restart. */
    private var replacing: Int?
        get() = model.replacing
        set(value) {
            model.replacing = value
        }

    /** The camera's photo under way, and its URI, while the camera has it. */
    private var capture: File? = null

    /** Whether [opened] has run: the code was right, or none is asked. */
    private var ready = false

    /** What this screen asked Android for, and the answer that waits for the code (lock/Asked.kt). */
    override val asked: Asked<*> get() = model.asked

    override fun forgetAsked() {
        model.asked.forget()
        model.files.forget()
        tunnels.value = tunnels.value.copy(question = null, fileSaid = null)
        letGoOfPhoto()
    }

    /** A configuration's file, from the documents screen: no storage permission. */
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        answered(uri?.let(TunnelModel.Choice::Document))
    }

    /** A picture of a QR code, from the photo picker (the documents screen where there is none): no permission. */
    private val pickPicture = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        answered(uri?.let(TunnelModel.Choice::Picture))
    }

    /** A photo of a QR code, taken by the phone's own camera for the network part, which never holds CAMERA. */
    private val takePhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // The camera's leave to write the file ends with its answer, whenever the code comes.
        capture?.let { Capture.revoke(this, Capture.uri(this, it)) }
        answered(TunnelModel.Choice.Photo.takeIf { result.resultCode == RESULT_OK })
    }

    /**
     * Asks Android for what the user chooses on its own screen, which [launch] opens; the page's leave for it ends no task.
     * One request at a time: a second tap before Android's screen came does nothing, since of two answers one would be lost.
     */
    private fun askAndroid(launch: () -> Unit) {
        if (model.asked.out) return
        model.asked.ask()
        try {
            launch()
        } catch (e: RuntimeException) {
            model.asked.failed()
            throw e
        }
    }

    /**
     * Whether this screen is the one in front. Not read from `onResume`, which also runs for a moment where the screen is made
     * anew beneath the photo picker's sheet (a rotation, dark mode), with Android's answer still to come.
     */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        model.asked.front(isTopResumedActivity)
    }

    /** The documents screen, for a configuration's file, in place of the one in [slot] or as a new one. */
    private fun askForFile(slot: Int? = null) = askAndroid {
        replacing = slot
        openFile.launch(arrayOf("*/*"))
    }

    /**
     * Android's answer: taken at once where the lock is open; while it is closed, as it always is under ADR 0047's profile once
     * Android's screen covered this one, it waits for the right code, and nothing says so before.
     */
    private fun answered(choice: TunnelModel.Choice?) {
        // A photo with nothing to read it for (none taken, or an answer refused) goes now; not one that waits for the code.
        if (!model.asked.answered(choice, org.visadahyu.datapavan.safety.Profile.on(this)) && !model.asked.open) letGoOfPhoto()
        takeAnswer()
    }

    /** Takes what the user chose, once the lock is open and this screen is set up ([opened]). */
    private fun takeAnswer() {
        if (!ready) return
        val open = AppLock.isOpen(this)
        if (model.asked.tellLost(open)) say(getString(R.string.import_not_kept))
        when (val choice = model.asked.take(open)) {
            is TunnelModel.Choice.Document -> importFile(choice.uri)
            is TunnelModel.Choice.Picture -> importPicture(choice.uri)
            TunnelModel.Choice.Photo -> readPhoto()
            null -> Unit
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        // The window's title is what a screen reader says as the screen opens (the accessibility unit, part 2).
        setTitle(R.string.network_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        // Every screen is protected (ADR 0040). Debug builds may keep it off for screenshots taken by a
        // script, never release builds.
        val testBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        ScreenProtection.attach(this, screenshotsForTests = testBuild && intent.getBooleanExtra(EXTRA_SCREENSHOTS, false))
        // Debug builds only: scripts/verify-network.sh and the other checks start the tunnel for their own apps from adb,
        // since the VPN service itself is not exported; starting it reads and shows nothing, so it does not wait for the
        // lock, which a check on a locked phone under ADR 0047's profile could not open (scripts/verify-wireguard-import.sh).
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && savedInstanceState == null && intent.getBooleanExtra(EXTRA_START, false)) {
            onlyApps = intent.getStringExtra(NetworkVpnService.EXTRA_ONLY_APPS)
            requestStart(anyway = true)
        }
        // Not a screen made again after its process died, whose old ask Android keeps with it.
        if (debuggable && savedInstanceState == null && intent.getBooleanExtra(EXTRA_STOP, false)) stopTunnel()
        // Onboarding first, until it has run to its end (W9, part 2): before the lock, since its question comes before
        // any code.
        if (savedInstanceState == null && !org.visadahyu.datapavan.setup.Setup.done(this)) {
            startActivity(Intent(this, org.visadahyu.datapavan.network.setup.SetupActivity::class.java))
            finish()
            return
        }
        // What was under way as this screen was made anew, before the lock: Android's answer can come before the code, and the
        // photo's file goes with the screen also where no code is given. The import's slot comes back with it; a pending
        // configuration's bytes stay in this process alone (TunnelModel), never in the saved state.
        savedInstanceState?.getInt(SAVED_REPLACING, 0)?.takeIf { it > 0 }?.let { if (replacing == null) replacing = it }
        capture = savedInstanceState?.getString(SAVED_CAPTURE)?.let { File(it) }
        capture?.let { pendingCapture = it.name }
        model.asked.restore(savedInstanceState?.getString(SAVED_ASKED))
        // Behind Advanced's own lock (W9, part 1, decision 6): nothing below is read until it is open.
        LockGate.guard(this) { opened(savedInstanceState) }
    }

    /** The screen's set-up, once Advanced's own lock is open: its reads, its loop and its content. */
    private fun opened(savedInstanceState: Bundle?) {
        readAtEachStart()
        val log = ConnectionLog.of(this)
        retention.intValue = log.retentionDays
        // Before the stores' first read here: where they are not open yet, the loop below reads them again once they are.
        storesOpen = SealedSettings.of(this).state == SealedSettings.State.OPEN
        leftOut.value = LeftOut.of(this).apps
        readBlocking()
        // The switch as stored, before the tool's search shows the rest of the chain: every place draws this one.
        chain.value = chain.value.copy(logDestinations = ChainSettings.of(this).logDestinationsInEffect)
        // A row of "Now" or the history linked to the switch: drawn, and brought into view once; drawn still after a
        // rotation.
        val asked = savedInstanceState?.getBoolean(SAVED_LOG_SWITCH) ?: intent.getBooleanExtra(EXTRA_LOG_SWITCH, false)
        if (asked) logSwitch.value = logSwitch.value.copy(asked = true, asks = if (savedInstanceState == null) 1 else 0)
        // A camera's photo this screen asked for before it was recreated is read when the camera answers; any other
        // left is deleted (W7, part 2).
        pendingCapture = capture?.name
        Capture.deleteLeftovers(this, keep = capture?.name)
        refreshTunnels()
        // A confirmation open before the screen was made anew comes back with it; its apps are read again.
        if (tunnels.value.pending != null && model.held.now == null) tunnels.value = tunnels.value.copy(pending = null)
        if (tunnels.value.pending?.replacing == null && tunnels.value.pending != null) loadChoices()
        // Each configuration's state, fresh while the screen is shown, not read while it is not.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    // Nothing read while the lock is closed (W9, part 1), by the gate's state alone: no Keystore call and
                    // no file read a second on the main thread (review N11).
                    if (org.visadahyu.datapavan.network.lock.AppLock.gate.value != org.visadahyu.datapavan.network.lock.AppLock.Gate.OPEN) {
                        delay(STATES_EVERY_MS)
                        continue
                    }
                    readStates()
                    readDns()
                    // The pause ends by itself: the screen says so within a second.
                    readBlocking()
                    // Flags in memory, the store opened at the process's start.
                    val sealed = SealedSettings.of(this@MainActivity)
                    settingsLost.value = sealed.lost
                    settingsClosed.value = sealed.state == SealedSettings.State.CLOSED
                    // What this screen read while the stores were not open is their empty view, not the user's settings
                    // (a late open, or a first read here on the main thread, which only asks the writer's thread to
                    // open them): read again once they open.
                    val open = sealed.state == SealedSettings.State.OPEN
                    if (open && !storesOpen) readStores()
                    storesOpen = open
                    delay(STATES_EVERY_MS)
                }
            }
        }
        setContent {
            val running by NetworkVpnService.running.collectAsState()
            val privateDns by NetworkVpnService.privateDns.collectAsState()
            val logLock by log.lock.collectAsState()
            val profile by org.visadahyu.datapavan.safety.Profile.state.collectAsState()
            val held by NetworkVpnService.held.collectAsState()
            val portStranger by NetworkVpnService.portStranger.collectAsState()
            val leftOutNow by NetworkVpnService.leftOutNow.collectAsState()
            // The tunnel took a list: an app newly left out left the chain with it.
            LaunchedEffect(leftOutNow?.apps) { if (leftOutNow != null) showSettings() }
            NetworkTheme {
                ProtectedContent {
                Guarded {
                NetworkScreen(
                    running = running,
                    privateDns = privateDns,
                    refused = refused.value,
                    retentionDays = retention.intValue,
                    deleted = deleted.value,
                    logLock = logLock,
                    screenLock = screenLock.value,
                    // An app left out does not pass through the network part, so it cannot be chained either.
                    chain = chain.value.copy(choices = chain.value.choices.filter { it.packageName !in leftOut.value }),
                    chainActions = chainActions,
                    tunnels = tunnels.value,
                    tunnelActions = tunnelActions,
                    onStart = { requestStart() },
                    onStop = ::askStop,
                    onRetention = retentionTaps::tapped,
                    onDelete = {
                        retentionTaps.cancelled()
                        log.wipe { gone -> runOnUiThread { deleted.value = gone } }
                        // The numbers learned of the same connections go with it, and begin anew where they are kept.
                        days.startAgain { showBaseline() }
                    },
                    baseline = baseline.value,
                    onBaseline = { on -> days.turn(on) { done -> showBaseline(refused = on && !done) } },
                    onBaselineAgain = { days.startAgain { done -> showBaseline(refused = !done, again = done) } },
                    leftOut = leftOut.value,
                    leftOutNow = leftOutNow,
                    onLeftOutTurn = ::takeLeftOut,
                    onLeftOutListLeft = ::leaveLeftOutList,
                    choices = chain.value.choices,
                    onLoadApps = { if (chain.value.choices.isEmpty()) loadChoices() },
                    onLeaveOut = ::leaveOut,
                    onNow = { startActivity(NowActivity.intent(this)) },
                    dns = dns.value,
                    dnsActions = dnsActions,
                    logSwitch = logSwitch.value,
                    onLogSwitchShown = { logSwitch.value = logSwitch.value.copy(asks = 0) },
                    blocking = blocking.value,
                    blockingActions = blockingActions,
                    internet = internet.value,
                    internetNames = internetNames.value,
                    onInternetApp = { startActivity(NowActivity.intent(this, it)) },
                    onInternetUnnamed = { let -> changeInternet { it.unnamedLet = let } },
                    newApps = newAppsActions,
                    newWithNoScreen = newWithNoScreen.value,
                    noticesReach = Notices.newAppsReach(this),
                    profile = profile,
                    codeSet = org.visadahyu.datapavan.network.lock.AppLock.of(this).hasCode,
                    onLock = {
                        org.visadahyu.datapavan.network.lock.AppLock.lock(this)
                        if (org.visadahyu.datapavan.safety.Profile.on(this)) ScreenProtection.finishTasks(this)
                    },
                    onProfile = { startActivity(android.content.Intent(this, ProfileActivity::class.java)) },
                    onWipe = { org.visadahyu.datapavan.safety.Wipe.start(this, org.visadahyu.datapavan.safety.Wipe.Kind.FULL) },
                    setupAttention = setupAttention.intValue,
                    onSetup = {
                        startActivity(
                            Intent(this, org.visadahyu.datapavan.network.setup.SetupActivity::class.java)
                                .putExtra(org.visadahyu.datapavan.setup.Setup.EXTRA_CHECKLIST, true),
                        )
                    },
                    held = held,
                    settingsLost = settingsLost.value,
                    onSettingsSeen = ::settingsSeen,
                    settingsClosed = settingsClosed.value,
                    chainTool = chainTool.value,
                    portStranger = portStranger && running,
                )
                if (otherVpnAsk.value) {
                    org.visadahyu.datapavan.network.setup.OtherVpnDialog(
                        onYes = { requestStart(anyway = true) },
                        onNo = { otherVpnAsk.value = false },
                        maybe = otherVpnMaybe.value,
                    )
                }
                if (lockdownAsk.value) {
                    org.visadahyu.datapavan.network.setup.LockdownStopDialog(onYes = ::stopTunnel, onNo = { lockdownAsk.value = false })
                }
                // Under ADR 0047's profile no retention can be chosen, so none is taken from a question left open before it.
                shorter.value?.takeIf { !profile }?.let {
                    org.visadahyu.datapavan.network.ui.ShorterLogDialog(it, onYes = { retentionTaps.confirmed(it) }, onNo = retentionTaps::cancelled)
                }
                }
                }
            }
        }
        if (savedInstanceState == null) askedFromTile(intent)
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable) openNow(intent)
        // What the user chose on Android's screen, each time the lock opens: now, where it came before this screen was set up.
        ready = true
        lifecycleScope.launch { AppLock.gate.collect { if (it == AppLock.Gate.OPEN) takeAnswer() } }
    }

    /**
     * The "Datapavan" tile's way in (W9, part 2): [EXTRA_ASK_START] where Android's consent is missing or another VPN is
     * up, [EXTRA_ASK_STOP] under lockdown. Each only asks, as the screen's own buttons do; nothing else of the intent is
     * read. Reopened from Recents, Android gives the task's first intent again, the tile's: it is not acted on (review
     * T4).
     */
    private fun askedFromTile(intent: Intent) {
        if (!org.visadahyu.datapavan.network.tiles.TileModel.asksFromTile(intent.flags)) return
        if (intent.getBooleanExtra(EXTRA_ASK_START, false)) requestStart()
        if (intent.getBooleanExtra(EXTRA_ASK_STOP, false)) askStop()
    }

    /**
     * Debug builds only: the emulator checks open "Now" through this screen, which debug builds export, with
     * `now` true and, for one app, `now_package`; the screenshot switch goes along.
     */
    private fun openNow(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_NOW, false)) return
        startActivity(
            NowActivity.intent(this, intent.getStringExtra(EXTRA_NOW_PACKAGE))
                .putExtra(NowActivity.EXTRA_SCREENSHOTS, intent.getBooleanExtra(EXTRA_SCREENSHOTS, false)),
        )
    }

    /** The screen opens: the log deletes what retention no longer keeps, whether or not traffic flows. */
    /**
     * At each start, once Advanced's own lock is open (review N11: never while the lock screen is shown in its place):
     * what may have changed while this screen was away.
     */
    private fun readAtEachStart() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                org.visadahyu.datapavan.network.lock.AppLock.gate.first { it == org.visadahyu.datapavan.network.lock.AppLock.Gate.OPEN }
                ConnectionLog.of(this@MainActivity).expire()
                // A question left open may name days that went since, or were added.
                retentionTaps.cancelled()
                // Chosen in the checklist, or set to none by ADR 0047's switch, while this screen was away.
                retention.intValue = ConnectionLog.of(this@MainActivity).retentionDays
                // The screen lock is set in Settings, so it can only have changed while this screen was away.
                screenLock.value = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
                // The tool may have been started, stopped or installed while this screen was away.
                searchTool()
                countChosen()
                worker.execute { showBaseline() }
                // The setup checklist's items that need attention (W9, part 2).
                readSetupAttention()
            }
        }
    }

    /**
     * How many apps and tools the user chose to log one by one (the proxy record's units C and D), for the switch's note,
     * one count, read off the main thread by the rule the hand-over uses: a choice made in "Now" while this screen was
     * away shows when it comes back. The tools as the service published them or, while it published none, as this screen
     * reads them, as "Now" does, so that the count and the rows agree while the tunnel is off (review C-rest 14).
     */
    private fun countChosen() {
        worker.execute {
            val published = org.visadahyu.datapavan.network.proxy.ProxyContext.state.value
            val store = org.visadahyu.datapavan.network.proxy.LoggedApps.of(this)
            val packages = org.visadahyu.datapavan.network.proxy.LoggedApps.packages(packageManager)
            val tools = published.carriers.keys.ifEmpty { org.visadahyu.datapavan.network.chain.Tools.read(this).carriers.keys }
            val count = store.chosenCount(
                packages,
                tools,
                published.pacHandler ?: org.visadahyu.datapavan.network.proxy.PacHandler.uid(packageManager),
                ready = !NetworkVpnService.running.value || published.handReady,
            )
            runOnUiThread { if (count != logSwitch.value.chosen) logSwitch.value = logSwitch.value.copy(chosen = count) }
        }
    }

    /** Each app's largest days (ADR 0061, decision 4), and how they stand on the screen. */
    private val days by lazy { org.visadahyu.datapavan.network.activity.BaselineStore.of(this) }
    private val baseline = mutableStateOf(org.visadahyu.datapavan.network.ui.BaselineView())

    /** Shows whether they are kept, and what came of a tap. Any thread. */
    private fun showBaseline(refused: Boolean = false, again: Boolean = false) {
        val on = days.on
        runOnUiThread { baseline.value = org.visadahyu.datapavan.network.ui.BaselineView(on, refused, again) }
    }

    /** The setup checklist's items that need attention (W9, part 2), off the main thread. */
    private fun readSetupAttention() {
        if (!org.visadahyu.datapavan.network.lock.AppLock.isOpen(this)) return
        worker.execute {
            val count = org.visadahyu.datapavan.network.setup.Checklist.attention(
                org.visadahyu.datapavan.network.setup.PhoneFacts.read(this, chain.value.search),
            )
            runOnUiThread { setupAttention.intValue = count }
        }
    }

    private val chainActions = ChainActions(
        onSearch = ::searchTool,
        onOn = { on -> changeChain { settings -> settings.on = on } },
        onAllApps = { all ->
            changeChain { settings -> settings.allApps = all }
            if (!all && chain.value.choices.isEmpty()) loadChoices()
        },
        onApp = { packageName, chosen ->
            changeChain { settings -> settings.apps = if (chosen) settings.apps + packageName else settings.apps - packageName }
        },
        onLogDestinations = { on -> changeChain { settings -> settings.logDestinations = on } },
        onUdp = { on -> changeChain { settings -> settings.udp = on } },
        onCopyPassword = ::copyPassword,
        onPrivateDnsSettings = ::openPrivateDnsSettings,
        onGuide = { link -> startActivity(GuideActivity.intent(this, link.guide, link.packageName)) },
    )

    /**
     * Opens the network settings, where Android keeps Private DNS. Android's own Settings app marks the
     * Private DNS row when asked by its key; other makers' Settings apps ignore the request, and the
     * screen tells the user where to look. A phone without that page gets the main settings.
     */
    private fun openPrivateDnsSettings() {
        val row = "private_dns_settings"
        val network = Intent(Settings.ACTION_WIRELESS_SETTINGS)
            .putExtra(":settings:fragment_args_key", row)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", row) })
        try {
            startActivity(network)
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /** Looks for the user's tool off the main thread, and shows what it found. */
    private fun searchTool() {
        chain.value = chain.value.copy(search = null)
        Thread {
            val search = Tools.search(this, "screen")
            val settings = ChainSettings.of(this)
            // While the tunnel runs, only a tool whose port's owner Android named is found, and remembered (C1, the
            // audit's J3); without it, one found is remembered unconfirmed, and the next start confirms it first.
            val found = org.visadahyu.datapavan.network.chain.ChainStart.usable((search as? ToolSearch.Answering)?.found, NetworkVpnService.running.value)
            found?.let(settings::remember)
            // A tool that takes a password gets the network part's; one that cannot is not offered one.
            val password = found?.takeIf { it.tool.auth != "none" }?.let { settings.password() }
            val key = found?.let { ToolKeys.verdict(this, it.tool.packageName) }
            // Whether the tool found is one whose own connections follow R10 (unit D), for what its open proxy lets other
            // apps keep out of the log (audit-D M4): as the service published the tools, or as this screen reads them.
            val counted = found != null && found.uid in org.visadahyu.datapavan.network.proxy.ProxyContext.state.value.carriers.keys
                .ifEmpty { Tools.read(this).carriers.keys }
            // The tool the chain went through last names the switch that turns the chain off while
            // that tool does not answer, or is no longer installed.
            val table = Tools.table(this)
            val chainedName = settings.lastTool?.packageName?.let { chained ->
                table.firstOrNull { it.packageName == chained }?.name ?: chained
            }
            // Every installed tool's guide (W8, part 3b): which one runs as a VPN is not Android's to tell.
            val guides = Guides.installed(Guides.book(this), table, ::installed)
            // The tools of the table installed here that the chain can go through, in the table's order (K J-3): where the
            // chain's tool is not known, as under ADR 0047's profile, they decide what "left out" means.
            val tools = table.filter { it.proxyMode && it.socksListeners.isNotEmpty() && installed(it.packageName) }
                .associate { it.packageName to it.name }
            runOnUiThread {
                chain.value = chain.value.copy(
                    search = search,
                    key = key,
                    counted = counted,
                    user = password?.let { settings.user(found.tool.packageName) },
                    password = password,
                    chainedName = chainedName,
                    guides = guides,
                    tools = tools,
                )
                showSettings()
                if (found != null) applyChain()
            }
        }.apply { name = "network-tool" }.start()
    }

    /** Shows the chain's settings as stored. */
    private fun showSettings() {
        val settings = ChainSettings.of(this)
        chainTool.value = settings.lastTool?.packageName?.takeIf { settings.on }
        chain.value = chain.value.copy(
            on = settings.on,
            allApps = settings.allApps,
            apps = settings.apps,
            logDestinations = settings.logDestinationsInEffect,
            udp = settings.udp,
        )
        if (!settings.allApps && chain.value.choices.isEmpty()) loadChoices()
    }

    /**
     * Leaves an app out of the tunnel, or takes it back (ADR 0041). An app left out leaves the chain too, since it no longer
     * passes through the network part. A tunnel that is up takes the change later, with every other of this visit to the list
     * ([leaveLeftOutList]), and the app leaves the chain then.
     */
    private fun leaveOut(packageName: String, out: Boolean) {
        // The chain's tool stays in: Android names its port's owner only inside the VPN (C1, the audit's J2); and every
        // installed tool the chain can go through, where its tool is not known (K J-3).
        val settings = ChainSettings.of(this)
        val tools = chain.value.tools.keys
        if (out && !org.visadahyu.datapavan.network.chain.ChainStart.mayLeaveOut(packageName, settings.on, settings.lastTool?.packageName, tools)) return
        val store = LeftOut.of(this)
        store.apps = if (out) store.apps + packageName else store.apps - packageName
        leftOut.value = store.apps
        if (NetworkVpnService.running.value) {
            NetworkVpnService.leftOutChanged()
        } else if (!out) {
            // No tunnel has the list: the next one does, and the log is told now ([DayMarks]).
            val uid = try {
                packageManager.getPackageUid(packageName, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
            DayMarks.current.returned(listOfNotNull(uid))
            ConnectionLog.of(this).last(DayMarks.current)
        } else if (packageName in ChainSettings.of(this).apps) {
            changeChain { it.apps = it.apps - packageName }
        }
    }

    /** Has the running tunnel take the changed list at [turn] ([LeftOutTurn]). */
    private fun takeLeftOut(turn: LeftOutTurn) {
        if (!NetworkVpnService.running.value) return
        startService(
            Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_LEFT_OUT)
                .putExtra(NetworkVpnService.EXTRA_TURN, turn.word),
        )
    }

    /** The list is left, by its button or with the screen: what was changed in it is taken together, where nothing else was asked. */
    private fun leaveLeftOutList() {
        val now = NetworkVpnService.leftOutNow.value ?: return
        if (now.apps != leftOut.value && now.turn == LeftOutTurn.NONE) takeLeftOut(LeftOutTurn.QUIET)
    }

    override fun onStop() {
        if (!isChangingConfigurations) leaveLeftOutList()
        super.onStop()
    }

    private fun changeChain(change: (ChainSettings) -> Unit) {
        change(ChainSettings.of(this))
        showSettings()
        applyChain()
    }

    /** Hands the chain to the running tunnel; one that starts later reads it itself. */
    private fun applyChain() {
        if (NetworkVpnService.running.value) {
            startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_CHAIN))
        }
    }

    /** The apps the user can open, by name, but the network part and the tool: the ones the user may chain. */
    private fun loadChoices() {
        Thread {
            val tool = ChainSettings.of(this).lastTool?.packageName
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            val choices = packageManager.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != packageName && it.packageName != tool }
                .map { AppChoice(it.packageName, packageManager.getApplicationLabel(it).toString()) }
                .sortedBy { it.label.lowercase() }
            runOnUiThread {
                chain.value = chain.value.copy(choices = choices)
                // A configuration waiting for the apps it proposes gets them now, the name and switch the user
                // changed meanwhile kept (fix round, screens review m3).
                proposeApps()
            }
        }.apply { name = "network-apps" }.start()
    }

    /** Copies the network part's password for the tool, marked sensitive so that Android does not show it. */
    private fun copyPassword() {
        val password = chain.value.password ?: return
        SensitiveCopy.copy(this, getString(R.string.chain_copy), password, secret = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        replacing?.let { outState.putInt(SAVED_REPLACING, it) }
        capture?.let { outState.putString(SAVED_CAPTURE, it.path) }
        outState.putBoolean(SAVED_LOG_SWITCH, logSwitch.value.asked)
        model.asked.by?.let { outState.putString(SAVED_ASKED, it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        // A configuration not yet saved stays in the model for the screen that comes back, which zeroes it when the
        // screen finishes (TunnelModel.onCleared). A photo the camera never answered for goes now, its write grant
        // taken back first, so that the camera cannot write it again (fix round, security review m7).
        if (isFinishing) letGoOfPhoto()
    }

    /**
     * Deletes the photo's file, the camera's leave to write it taken back first. A second screen opened above "Now" by a row's
     * link (LogSwitch.LINK_FLAGS) may finish while the first still waits for the camera: only the screen whose photo it is
     * lets go of it.
     */
    private fun letGoOfPhoto() {
        val file = capture ?: return
        capture = null
        if (pendingCapture == file.name) pendingCapture = null
        Capture.abandon(file) { Capture.revoke(this, Capture.uri(this, file)) }
    }

    private val tunnelActions = TunnelActions(
        onAddFile = { askForFile() },
        onAddCamera = ::takeQrPhoto,
        onMessageShown = { tunnels.value = tunnels.value.copy(messageNew = false) },
        onAddPicture = {
            askAndroid {
                replacing = null
                pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        },
        onReplace = ::askForFile,
        onDefault = { slot -> changeTunnels { it.setDefault(slot) } },
        onRename = { slot, name -> changeTunnels { it.rename(slot, name) } },
        onRemove = { slot, wait -> changeTunnels { it.remove(slot, appsWait = wait) } },
        onFile = ::askAboutFile,
        onFileAnswer = ::answerAboutFile,
        onLocal = { slot, on -> changeTunnels { it.setLocal(slot, on) } },
        onLogDestinations = { on ->
            changeChain { settings -> settings.logDestinations = on }
            changeTunnels { }
        },
        onPendingName = { name -> tunnels.value.pending?.let { tunnels.value = tunnels.value.copy(pending = it.copy(name = name)) } },
        onPendingApp = { app, chosen ->
            tunnels.value.pending?.let {
                tunnels.value = tunnels.value.copy(pending = it.copy(chosen = if (chosen) it.chosen + app else it.chosen - app))
            }
        },
        onPendingLocal = { on -> tunnels.value.pending?.let { tunnels.value = tunnels.value.copy(pending = it.copy(local = on)) } },
        onSave = ::savePending,
        onCancel = {
            dropPending()
            tunnels.value = tunnels.value.copy(pending = null)
        },
        onRoute = ::route,
        onLoadApps = { if (chain.value.choices.isEmpty()) loadChoices() },
        onLostChoice = ::chooseAfterLoss,
    )

    /**
     * What the user chose once what the network part kept could no longer be opened: the store forgets it all, marker
     * and wraps, the apps go their way, and with [again] the documents screen opens for a configuration (the
     * maintainer's word of 2026-11-20).
     */
    private fun chooseAfterLoss(again: Boolean) {
        worker.execute {
            val failed = Changes.run { TunnelStore.of(this).forget() }
            runOnUiThread {
                refreshTunnels()
                applyTunnels()
                if (failed != null) {
                    say(Refusals.words(resources, failed))
                } else if (again) {
                    askForFile()
                }
            }
        }
    }

    /**
     * The user read that the sealed settings were lost (W9, part 3b): the marker goes, the running service hands every
     * app's route from the stores, now empty, and the screen reads them again.
     */
    private fun settingsSeen() {
        worker.execute {
            SealedSettings.of(this).seen()
            runOnUiThread {
                settingsLost.value = false
                readStores()
            }
        }
    }

    /** The six sealed stores read again into the screen: once their loss was read, and once they open late. */
    private fun readStores() {
        leftOut.value = LeftOut.of(this).apps
        chain.value = chain.value.copy(logDestinations = ChainSettings.of(this).logDestinationsInEffect)
        searchTool()
        countChosen()
        refreshTunnels()
        readBlocking()
        readDns()
    }

    /** Reads the configurations and their names off the main thread, and shows them. */
    private fun refreshTunnels() {
        worker.execute {
            val store = TunnelStore.of(this)
            val read = try {
                val state = store.state()
                val slots = (state.order + state.routes.values).distinct()
                Triple(state, slots.associateWith { store.name(it) }, if (state.order.isEmpty()) null else store.home())
            } catch (e: java.io.IOException) {
                // The state could not be read now: the screen keeps what it showed, and the next change reads again.
                null
            } catch (e: TunnelStore.StateLost) {
                // Lost for good: the screen asks the user what the apps do, which every app waits for meanwhile.
                runOnUiThread {
                    model.files.only(emptyList())
                    tunnels.value = tunnels.value.copy(lost = true, configurations = emptyList(), routes = emptyMap(), pending = null, question = null)
                }
                null
            } catch (e: java.security.GeneralSecurityException) {
                null
            } ?: return@execute
            val (state, names, home) = read
            runOnUiThread {
                model.files.only(state.order)
                val shown = names.mapValues { (_, name) -> nameFor(name) }
                tunnels.value = tunnels.value.copy(
                    lost = false,
                    configurations = state.order.map { slot ->
                        ConfigurationView(
                            slot = slot,
                            name = names[slot] ?: TunnelStore.Name.Removed,
                            local = slot in state.local,
                            apps = state.routes.count { (app, s) -> s == slot && app !in leftOut.value },
                            shown = TunnelStates.shown(NetworkVpnService.running.value, names[slot], null),
                            plainDns = false,
                        )
                    },
                    home = home,
                    full = state.full,
                    routes = state.routes,
                    names = shown,
                    logDestinations = ChainSettings.of(this).logDestinationsInEffect,
                )
                readStates()
            }
        }
    }

    /** A configuration's name for a sentence. */
    private fun nameFor(name: TunnelStore.Name): String = when (name) {
        is TunnelStore.Name.Known -> isolate(name.name)
        TunnelStore.Name.Locked, TunnelStore.Name.Unavailable, TunnelStore.Name.Lost -> getString(R.string.tunnel_closed_name)
        TunnelStore.Name.Removed -> getString(R.string.tunnel_removed_name)
    }

    /** Each configuration's state from the engine, while the screen is shown (W7, part 2). */
    /** The user's DNS setting and, while the tunnel runs, the way names go now; the ways themselves once, off this thread. */
    private fun readDns() {
        val settings = org.visadahyu.datapavan.network.dns.DnsSettings.of(this)
        val running = NetworkVpnService.running.value
        val status = if (running) org.visadahyu.datapavan.network.dns.DnsStatus.parse(Engine.nativeDnsStatus()) else null
        // A permission taken back in Android's settings turns "Notify me" off on the screen, and says why.
        val allowed = notificationsAllowed()
        val now = System.currentTimeMillis()
        val view = dns.value.copy(
            // The switch as the engine has it, which the setting is ahead of for a moment, and stays so if a hand-over failed.
            onlyOdoh = status?.onlyOdoh ?: settings.onlyOdoh,
            says = org.visadahyu.datapavan.network.dns.OnlyOdoh.says(
                status, NetworkVpnService.privateDns.value is PrivateDns.Strict, NetworkVpnService.held.value, NetworkVpnService.beneath.value,
                notify = settings.notify, profile = org.visadahyu.datapavan.safety.Profile.state.value, wiped = Frozen.on,
            ),
            pausedUntil = org.visadahyu.datapavan.network.dns.OnlyOdoh.until(now, status?.pausedSeconds, dns.value.pausedUntil),
            running = running, status = status, choice = settings.choice, strict = settings.strict, only = settings.only,
            notify = settings.notify && allowed, notifyRefused = dns.value.notifyRefused || (settings.notify && !allowed),
            pairs = settings.pairs, network = NetworkVpnService.beneath.value,
        )
        if (view != dns.value) dns.value = view
        if (view.catalogue == null && !catalogueAsked) {
            catalogueAsked = true
            worker.execute {
                val catalogue = org.visadahyu.datapavan.network.dns.DnsSettings.catalogue(this)
                runOnUiThread { dns.value = dns.value.copy(catalogue = catalogue) }
            }
        }
    }

    private var catalogueAsked = false

    /** A change of the DNS setting: kept, then handed to the engines, off this thread, since it reads the data pack. */
    private fun changeDns(change: (org.visadahyu.datapavan.network.dns.DnsSettings) -> Unit) {
        change(org.visadahyu.datapavan.network.dns.DnsSettings.of(this))
        readDns()
        worker.execute {
            NetworkVpnService.handNames(this)
            // The switch's row is drawn as the engine has it.
            runOnUiThread(::readDns)
        }
    }

    /** The user's choice of resolver, kept and handed; one of their own turns "Only Oblivious DoH" off, which the screen says. */
    private fun chooseResolver(choice: org.visadahyu.datapavan.network.dns.DnsSettings.Choice) {
        val wasOnly = org.visadahyu.datapavan.network.dns.DnsSettings.of(this).onlyOdoh
        val own = choice != org.visadahyu.datapavan.network.dns.DnsSettings.Choice.Odoh
        dns.value = dns.value.copy(onlyOdohWentOff = own && (wasOnly || dns.value.onlyOdohWentOff))
        changeDns { it.choice = choice }
    }

    /**
     * "Only Oblivious DoH" (ADR 0042): on, "Notify me" goes on with it, but not under ADR 0047's profile, and Android is asked for
     * its leave where it was not given.
     */
    private fun turnOnlyOdoh(on: Boolean) {
        val profile = org.visadahyu.datapavan.safety.Profile.on(this)
        changeDns { it.turnOnlyOdoh(on, notifies = !profile) }
        NetworkVpnService.noticeNames()
        if (on && !profile && !notificationsAllowed()) {
            askedByOnlyOdoh = true
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** The user pauses "Only Oblivious DoH", or ends its pause: the engine's alone, kept nowhere. */
    private fun pauseOnlyOdoh(on: Boolean) = worker.execute {
        Engine.nativePauseOnlyOdoh(on)
        runOnUiThread(::readDns)
    }

    private val dnsActions = org.visadahyu.datapavan.network.ui.DnsActions(
        onOnlyOdoh = ::turnOnlyOdoh,
        onPause = ::pauseOnlyOdoh,
        onChoice = { choice ->
            dns.value = dns.value.copy(probe = null)
            chooseResolver(choice)
        },
        onCustom = { choice ->
            // Tested with one query before it is saved; saved only if it answers (W8's fix round, review R-M1).
            dns.value = dns.value.copy(probe = org.visadahyu.datapavan.network.ui.DnsView.Probe.Asking)
            org.visadahyu.datapavan.network.dns.DnsProbe.check(choice) { ms, outcome ->
                runOnUiThread {
                    if (ms != null) {
                        dns.value = dns.value.copy(probe = org.visadahyu.datapavan.network.ui.DnsView.Probe.Answered(ms))
                        chooseResolver(choice)
                    } else {
                        val tampered = outcome == org.visadahyu.datapavan.network.dns.Exchanger.TAMPERED
                        dns.value = dns.value.copy(probe = org.visadahyu.datapavan.network.ui.DnsView.Probe.Failed(tampered))
                    }
                }
            }
        },
        onStrict = { on -> changeDns { it.strict = on } },
        onOnly = { on -> changeDns { it.only = on } },
        onNotify = { on ->
            when {
                !on -> setNotify(false)
                notificationsAllowed() -> setNotify(true)
                else -> askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onPairs = { pairs -> changeDns { it.pairs = pairs } },
    )

    private fun readStates() {
        val running = NetworkVpnService.running.value
        val lines = if (running) TunnelStates.read(Engine.nativeTunnelStates()) else emptyMap()
        val now = SystemClock.elapsedRealtime()
        val store = TunnelStore.of(this)
        val view = tunnels.value
        val configurations = view.configurations.map { c ->
            val line = lines[c.slot]
            model.files.saw(c.slot, NetworkVpnService.tunnelsTaken[c.slot], line?.handshakeMs, now)
            c.copy(
                shown = TunnelStates.shown(running, c.name, line),
                plainDns = line?.plainDns == true,
                deletesFile = model.files.standing(c.slot, store.mark(c.slot)) != null,
            )
        }
        // A question about a file goes with that file's button: one saved for the same configuration since has a button of its own.
        val question = view.question?.takeIf { asked -> model.files.standing(asked.slot, store.mark(asked.slot)) === asked.file }
        if (configurations != view.configurations || question != view.question) tunnels.value = view.copy(configurations = configurations, question = question)
        // An app's own proxy seen since the engine started draws the switch that its rows name (LogSwitch).
        // Restarted from the counters at each screen-on clear of the profile, which sets them back (W9, part 3).
        val cleared = NetworkProcess.screen.value.cleared
        val seen = LogSwitch.seen(logSwitch.value.proxiesSeen, running, sameSession = cleared == seenCleared) { Engine.nativeCounters() }
        seenCleared = cleared
        if (seen != logSwitch.value.proxiesSeen) logSwitch.value = logSwitch.value.copy(proxiesSeen = seen)
    }

    /**
     * Changes the store off the main thread, then shows it and hands it to the running tunnel, and then runs [after]
     * on the main thread, once the change is on its way to the engine. A change that fails, a full disk, a Keystore
     * error or a slot removed meanwhile, ends alone, the store as it was, and the screen says it was not saved (fix
     * round, security review M3); [after] does not run then.
     */
    private fun changeTunnels(after: () -> Unit = {}, change: (TunnelStore) -> Unit) {
        worker.execute {
            val failed = Changes.run { change(TunnelStore.of(this)) }
            runOnUiThread {
                refreshTunnels()
                applyTunnels()
                if (failed == null) after() else say(Refusals.words(resources, failed))
            }
        }
    }

    /** Hands the configurations and routes to the running tunnel; one that starts later reads them itself. */
    private fun applyTunnels() {
        if (NetworkVpnService.running.value) {
            startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_TUNNELS))
        }
    }

    /**
     * Gives [app] the way [route]: the chain's list and the app's tunnel change together, one way per app, in the
     * order that never sends it directly in between (fix round, security review M2): a tunnel's route first, and the
     * chain's list only once that change is on its way to the engine, behind it; the chain first when the app leaves
     * its tunnel.
     */
    private fun route(app: String, route: Routes.Route) {
        val settings = ChainSettings.of(this)
        val change = Routes.choose(app, route, routesChain())
        val chained = { if (change.chainApps != ChainSettings.of(this).apps) changeChain { it.apps = change.chainApps } }
        if (change.tunnelFirst) {
            changeTunnels(after = chained) { it.route(app, change.tunnel) }
        } else {
            if (change.chainApps != settings.apps) chained()
            changeTunnels { it.route(app, change.tunnel) }
        }
    }

    /** The chain as the routes read it. */
    private fun routesChain(): Routes.Chain {
        val settings = ChainSettings.of(this)
        return Routes.Chain(settings.on, settings.allApps, settings.apps, settings.lastTool?.packageName)
    }

    /**
     * A configuration's file: its name, and at most [Import.MAX_TEXT] bytes of it, read on a thread of its own within
     * [DocumentRead.LIMIT_MS], never on the store's worker, which a slow provider would hold (fix round, security
     * review M2); then read by the engine's parser on the worker.
     */
    private fun importFile(uri: android.net.Uri) {
        tunnels.value = tunnels.value.copy(message = null, photoDeleted = false, fileSaid = null)
        val era = model.files.era
        reading {
            val name = try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            } catch (e: RuntimeException) {
                null
            }
            when (val got = PickedDocument.read(this, uri)) {
                is DocumentRead.Result.Bytes -> {
                    // Remembered only where it can be deleted later; anywhere else the sentence under the ways to add one stands alone.
                    val file = if (PickedDocument.mayDelete(this, uri)) PickedFile.of(uri.toString(), name, got.bytes, era) else null
                    worker.execute { read(got.bytes, Source.File(name), file) }
                }
                DocumentRead.Result.TooLong -> say(Refusals.words(resources, Import.Refused("too-long")))
                DocumentRead.Result.TooSlow -> say(getString(R.string.import_too_slow))
                DocumentRead.Result.Unreadable -> say(getString(R.string.import_unreadable))
            }
        }
    }

    /** Runs [task] on a thread of its own: a document's or a picture's read, which may wait on its provider. */
    private fun reading(task: () -> Unit) {
        Thread(task, "network-import").apply { isDaemon = true }.start()
    }

    /**
     * A picture from the photo picker: opened within [DocumentRead.LIMIT_MS], its QR code read in the decoder's
     * isolated process within that one's own limit, on a thread of its own.
     */
    private fun importPicture(uri: android.net.Uri) {
        tunnels.value = tunnels.value.copy(message = null, reading = true, photoDeleted = false, fileSaid = null)
        reading {
            val cancel = CancellationSignal()
            val opening = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
            val late = opening.schedule(cancel::cancel, DocumentRead.LIMIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            val result = try {
                contentResolver.openFileDescriptor(uri, "r", cancel)?.let { QrClient.decode(this, it) }
            } catch (e: java.io.IOException) {
                null
            } catch (e: SecurityException) {
                null
            } catch (e: android.os.OperationCanceledException) {
                QrDecode.Result.Failed(QrDecode.Failure.TOO_SLOW)
            } catch (e: RuntimeException) {
                // A provider that no longer has the picture, or refuses it otherwise.
                null
            } finally {
                late.cancel(false)
                opening.shutdown()
            } ?: QrDecode.Result.Failed(QrDecode.Failure.NOT_A_PICTURE)
            readPicture(result, photo = false)
        }
    }

    /** Asks the phone's own camera for a photo of a QR code, written to a file of the network part's own. */
    private fun takeQrPhoto() {
        // Before a new file takes the place of the one the camera has (askAndroid).
        if (model.asked.out) return
        replacing = null
        tunnels.value = tunnels.value.copy(message = null, photoDeleted = false, fileSaid = null)
        val file = Capture.newFile(this)
        val uri = Capture.uri(this, file)
        val intent = Capture.intent(this, uri)
        if (intent == null) {
            file.delete()
            say(getString(R.string.qr_no_camera))
            return
        }
        capture = file
        pendingCapture = file.name
        try {
            askAndroid { takePhoto.launch(intent) }
        } catch (e: ActivityNotFoundException) {
            Capture.revoke(this, uri)
            file.delete()
            capture = null
            pendingCapture = null
            say(getString(R.string.qr_no_camera))
        }
    }

    /** The camera took the photo, and its leave to write was taken back: the photo is read, and deleted on every path. */
    private fun readPhoto() {
        val file = capture ?: return
        capture = null
        tunnels.value = tunnels.value.copy(reading = true)
        reading {
            val result = Capture.finish(file, taken = true) {
                android.os.ParcelFileDescriptor.open(it, android.os.ParcelFileDescriptor.MODE_READ_ONLY).let { picture -> QrClient.decode(this, picture) }
            }
            if (pendingCapture == file.name) pendingCapture = null
            if (result == null) {
                runOnUiThread { tunnels.value = tunnels.value.copy(reading = false, photoDeleted = true) }
            } else {
                readPicture(result, photo = true)
            }
        }
    }

    /** What the decoder gave: the configuration's text, read as a file's on the store's worker, or why not. */
    private fun readPicture(result: QrDecode.Result, photo: Boolean) {
        runOnUiThread { tunnels.value = tunnels.value.copy(reading = false, photoDeleted = photo) }
        when (result) {
            is QrDecode.Result.Text -> worker.execute { read(result.bytes, Source.Code) }
            is QrDecode.Result.Failed -> say(getString(Refusals.of(result.why)))
        }
    }

    /**
     * Reads [text] with the engine's parser: a refusal in words, or the confirmation, which holds the bytes until
     * the user saves or cancels; refused, they are zeroed at once. [file] is what they were read from, where that one
     * may be deleted later. Worker thread.
     */
    private fun read(text: ByteArray, source: Source, file: PickedFile? = null) {
        val reading = try {
            Import.read(Engine.nativeTunnelParse(text))
        } catch (e: RuntimeException) {
            null
        }
        if (reading !is Import.Described) {
            text.fill(0)
            say((reading as? Import.Refused)?.let { Refusals.words(resources, it) } ?: getString(R.string.refused_unknown))
            return
        }
        val opened = try {
            val store = TunnelStore.of(this)
            val state = store.state()
            val slot = replacing?.takeIf { it in state.order }
            Triple(
                state,
                slot,
                state.order.associateWith { store.name(it) },
            )
        } catch (e: java.io.IOException) {
            null
        } catch (e: java.security.GeneralSecurityException) {
            null
        }
        if (opened == null) {
            text.fill(0)
            say(Refusals.words(resources, Changes.NotSaved.STORAGE))
            return
        }
        val (state, slot, names) = opened
        if (slot == null && state.full) {
            text.fill(0)
            say(Refusals.words(resources, Import.Refused("too-many")))
            return
        }
        val taken = names.values.mapNotNull { (it as? TunnelStore.Name.Known)?.name }
        val replacedName = slot?.let { (names[it] as? TunnelStore.Name.Known)?.name }
        val name = replacedName ?: Import.defaultName((source as? Source.File)?.name, { getString(R.string.tunnels_default_name, it) }, taken)
        runOnUiThread {
            model.held.hold(Import.Pending(text, reading, name, file))
            // The screen went for good while this was read: its bytes are zeroed, and nothing is shown.
            if (model.held.now == null) return@runOnUiThread
            tunnels.value = tunnels.value.copy(
                message = null,
                pending = PendingView(reading, name, slot, replacedName?.let(::isolate), chosen = emptySet(), local = false, source = source),
            )
            if (slot == null) {
                if (chain.value.choices.isEmpty()) loadChoices() else proposeApps()
            }
        }
    }

    /**
     * Reads, once the apps the user can choose are loaded, the apps the pending configuration proposes and how each
     * goes now; the ticks only the first time, so that the user's own changes, its name and switch with them, stay
     * (fix round, screens review M2, m2 and m3). Nothing is said of the apps while they load.
     */
    private fun proposeApps() {
        val view = tunnels.value.pending ?: return
        if (view.replacing != null || chain.value.choices.isEmpty()) return
        val ways = routesChain()
        val slots = tunnels.value.configurations.map { it.slot }
        val routes = tunnels.value.routes
        val proposal = Import.propose(
            view.described,
            chain.value.choices.map { it.packageName },
            packageName,
            leftOut.value,
            installed = ::installed,
            goesDirectly = { app -> Routes.of(app, ways, routes, slots, leftOut.value) == Routes.Route.Direct },
        )
        tunnels.value = tunnels.value.copy(pending = view.with(proposal))
    }

    /** Whether Android has the package installed, whether or not it has an icon to open it. */
    private fun installed(app: String): Boolean = try {
        @Suppress("DEPRECATION")
        packageManager.getApplicationInfo(app, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Saves the confirmed configuration, with its name, its apps and its switch, in one change, then zeroes its bytes;
     * a change that fails leaves the store as it was and says so (fix round, security review M3). The new route goes
     * to the engine before a chained app leaves the chain's list, so that it never goes directly in between (M2).
     */
    private fun savePending() {
        val view = tunnels.value.pending ?: return
        val pending = model.held.take() ?: return
        tunnels.value = tunnels.value.copy(pending = null)
        val apps = view.chosen
        worker.execute {
            val store = TunnelStore.of(this)
            val saved = Changes.save(store, pending, view.name, view.replacing, view.local, apps)
            val slot = when (saved) {
                is Changes.Saved.Added -> saved.slot
                is Changes.Saved.Replaced -> saved.slot
                is Changes.Saved.Not -> null
            }
            // This saving's own: another screen's comes by this same thread, after it.
            val mark = slot?.let(store::mark)
            runOnUiThread {
                replacing = null
                if (slot != null) model.files.saved(slot, pending.file, mark)
                refreshTunnels()
                applyTunnels()
                when (saved) {
                    // One way per app: a chained app chosen for the tunnel leaves the chain's list, behind its route.
                    is Changes.Saved.Added -> if ((ChainSettings.of(this).apps intersect apps).isNotEmpty()) changeChain { it.apps = it.apps - apps }
                    is Changes.Saved.Replaced -> Unit
                    is Changes.Saved.Not -> say(Refusals.words(resources, saved.why))
                }
            }
        }
    }

    /** The button for the file that the configuration in [slot] was added from: it asks, and deletes nothing. */
    private fun askAboutFile(slot: Int) {
        val file = model.files.standing(slot, TunnelStore.of(this).mark(slot)) ?: return
        tunnels.value = tunnels.value.copy(question = FileQuestion(slot, file), fileSaid = null)
    }

    /** The question's answer: yes deletes, and nothing else does. */
    private fun answerAboutFile(delete: Boolean) {
        val question = tunnels.value.question ?: return
        tunnels.value = tunnels.value.copy(question = null)
        if (delete) deleteFile(question)
    }

    /**
     * Deletes the file that the user just confirmed, that one alone (ADR 0072, decision 1): on a thread of its own, since its
     * bytes are read once more first. What came of it is said beside the configuration.
     */
    private fun deleteFile(asked: FileQuestion) {
        val file = model.files.take(asked.slot, TunnelStore.of(this).mark(asked.slot), asked.file) ?: return
        readStates()
        reading {
            val said = PickedDocument.delete(this, file)
            runOnUiThread { tunnels.value = tunnels.value.copy(fileSaid = FileSaid(asked.slot, said)) }
        }
    }

    /** Zeroes a configuration not saved. */
    private fun dropPending() {
        model.held.drop()
    }

    /** Shows why an import gave no configuration. Any thread. */
    private fun say(words: String) {
        runOnUiThread { tunnels.value = tunnels.value.copy(message = words, messageNew = true, reading = false) }
    }

    /**
     * The activity is single-top: a row's link to the switch (LogSwitch), and a debug start or stop sent while it is
     * open, come here.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LOG_SWITCH, false)) {
            logSwitch.value = logSwitch.value.copy(asked = true, asks = logSwitch.value.asks + 1)
        }
        LockGate.afterUnlock(this) { askedFromTile(intent) }
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable) return
        if (intent.getBooleanExtra(EXTRA_START, false)) {
            onlyApps = intent.getStringExtra(NetworkVpnService.EXTRA_ONLY_APPS)
            requestStart(anyway = true)
        }
        if (intent.getBooleanExtra(EXTRA_STOP, false)) stopTunnel()
        openNow(intent)
    }

    /**
     * Asks for Android's VPN consent the first time, then starts the tunnel. With another VPN up it first says what
     * starting does, and starts only once the user confirms ([anyway]): `VpnService.prepare` hands an app that holds
     * consent the slot with no dialog, stopping a tool's VPN mode, whose apps would then go out directly (W9, part 2;
     * the audit's critical 1), so it is called only after that check. The same where Android took the slot from the
     * network part's last run and the user has not started or stopped it since (review T2): a tool still connecting has
     * no VPN network to be seen yet. The debug builds' start from adb is the checks' own and confirms itself.
     */
    private fun requestStart(anyway: Boolean = false) {
        refused.value = false
        if (!anyway) {
            val up = TunnelState.otherVpnUp(this)
            if (up || (!NetworkVpnService.running.value && TunnelState.slotTaken(this))) {
                otherVpnMaybe.value = !up
                otherVpnAsk.value = true
                return
            }
        }
        otherVpnAsk.value = false
        val ask = VpnService.prepare(this) ?: return startTunnel()
        try {
            consent.launch(ask)
        } catch (e: ActivityNotFoundException) {
            // Some builds of Android have no consent screen; the network part cannot become the VPN there.
            refused.value = true
        }
    }

    private fun startTunnel() {
        val start = Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_START)
        onlyApps?.let { start.putExtra(NetworkVpnService.EXTRA_ONLY_APPS, it) }
        startService(start)
    }

    private fun stopTunnel() {
        lockdownAsk.value = false
        startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_STOP))
    }

    /**
     * The screen's stop: under Android's lockdown, first what stopping does (no traffic for any app until the network
     * part starts again, since Android does not start an always-on VPN that its own app stopped; VPN.md).
     */
    private fun askStop() {
        if (!NetworkVpnService.running.value) return
        // Read again from the running tunnel: the user may have turned lockdown on since it started (review T1).
        if (TunnelState.lockdownNow(this)) lockdownAsk.value = true else stopTunnel()
    }

    companion object {
        /** The name of the camera's photo under way, which a start of the service must not delete. */
        @Volatile
        var pendingCapture: String? = null

        /** How often the configurations' states are read while the screen is shown. */
        private const val STATES_EVERY_MS = 1_000L
        private const val SAVED_REPLACING = "tunnel_replacing"
        private const val SAVED_CAPTURE = "tunnel_capture"
        private const val SAVED_LOG_SWITCH = "log_switch"

        /** The session in which Android was asked for a file, a picture or a photo, while the answer is out ([Asked.by]). */
        private const val SAVED_ASKED = "asked"

        /** A row of "Now" or the history that the switch "Log where apps connect ..." leaves out links to it. */
        private const val EXTRA_LOG_SWITCH = "log_switch"

        /**
         * The network screen at the switch "Log where apps connect ...", for a row of "Now" or the history that links
         * to it: opened above "Now", which stays beneath it as it was, so that Back brings the user to the same app's
         * row or its history (the brief's point 11 of W8 part 3a: the link used `CLEAR_TOP`, which closed "Now"). Its
         * flags are [LogSwitch.LINK_FLAGS], which LogSwitchTest holds.
         */
        internal fun logSwitchIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_LOG_SWITCH, true)
                .addFlags(LogSwitch.LINK_FLAGS)

        /**
         * The "Datapavan" tile's asks (W9, part 2): the start, where Android's consent is missing or another VPN is up,
         * and the stop under lockdown, each shown as the screen's own button would. Not exported: only this app's own
         * intents reach the screen.
         */
        const val EXTRA_ASK_START = "ask_start"
        const val EXTRA_ASK_STOP = "ask_stop"

        /** Debug builds: start the tunnel at once (scripts/verify-network.sh). */
        private const val EXTRA_START = "start"

        /** Debug builds: keep the screen unprotected, for screenshots taken by a script. */
        private const val EXTRA_SCREENSHOTS = "screenshots_for_tests"

        /** Debug builds: stop the tunnel, so that the engine hands its last records to the log (scripts/verify-log.sh). */
        private const val EXTRA_STOP = "stop"

        /** Debug builds: open "Now" (scripts/verify-activity.sh), for the app [EXTRA_NOW_PACKAGE] names if given. */
        private const val EXTRA_NOW = "now"
        private const val EXTRA_NOW_PACKAGE = "now_package"
    }
}
