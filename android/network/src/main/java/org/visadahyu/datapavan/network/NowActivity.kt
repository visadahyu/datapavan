package org.visadahyu.datapavan.network

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.audit.Owners
import org.visadahyu.datapavan.audit.ServiceNeeds
import org.visadahyu.datapavan.audit.appSigning
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.Companies
import org.visadahyu.datapavan.network.activity.Compared
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.Kinds
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.PastDays
import org.visadahyu.datapavan.network.activity.PastReader
import org.visadahyu.datapavan.network.activity.PushApp
import org.visadahyu.datapavan.network.activity.PushApps
import org.visadahyu.datapavan.network.activity.SendingRows
import org.visadahyu.datapavan.network.activity.SendingSay
import org.visadahyu.datapavan.network.activity.SensorFacts
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.Split
import org.visadahyu.datapavan.network.activity.TrackerMarks
import org.visadahyu.datapavan.network.activity.WeekView
import org.visadahyu.datapavan.network.blocking.BlockingFacts
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.blocking.BlockingState
import org.visadahyu.datapavan.network.blocking.Tallies
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.ui.BlockingActions
import org.visadahyu.datapavan.network.ui.BlockingView
import org.visadahyu.datapavan.network.ui.HistoryView
import org.visadahyu.datapavan.network.ui.NowScreen
import org.visadahyu.datapavan.network.ui.NowView
import org.visadahyu.datapavan.network.ui.RowNames
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.network.ui.ProxyChoiceActions
import org.visadahyu.datapavan.network.ui.ProxyChoices
import org.visadahyu.datapavan.network.ui.Press
import org.visadahyu.datapavan.network.ui.SensorActions
import org.visadahyu.datapavan.network.ui.SensorsAsked
import org.visadahyu.datapavan.network.ui.SensorsHeld
import org.visadahyu.datapavan.network.ui.opensAsTool
import org.visadahyu.datapavan.network.ui.rowOf
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.summary.EventsNotice
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.setup.Setup

/**
 * The network part's view "Now" and each app's history (ADR 0046, decision 2 (d)), in the network process, opened by a
 * non-exported intent as the network screen is: from the network screen, and in Advanced from the audit's page of an
 * app, with [EXTRA_PACKAGE], a package name and nothing else, to show that app. The summary and the tile
 * (W9) open it the same way. It goes behind the network part's own lock when W9 brings it (ADR 0040).
 *
 * The engine's snapshot is read once a second while "Now" is on screen, and not at all otherwise (the call costs about a
 * millisecond); while an app's history shows, only for whether that app kept sending; names, the tables of trackers and companies,
 * and the log are read off the main thread. The window, the rows' order and the history shown are kept
 * across the history and a rotation (review c1 of W5's third part, screens, M2); what the view holds of the
 * engine's memory and of the log is dropped when it leaves the screen, and read again when it comes back
 * (m9), so that a clear of the live memory leaves no copy here; only the page "If Datapavan is wrong" over it leaves it, as long as that is on
 * the screen and ADR 0047's profile is off ([beneathWrong]).
 *
 * Tracker blocking (W8, part 3a; ADR 0053) is read with each snapshot: what the engine counted in memory, the facts the
 * service handed it, and the user's allowances. The one-tap undo writes the allowance and has the running service hand
 * the setting again at once; it takes effect within seconds, since apps keep a failed lookup for a moment. A row's link
 * to "Log where apps connect ..." opens the network screen above this one, which stays where the user was beneath it,
 * the same app's row or its history ([MainActivity.logSwitchIntent]; the brief's point 11).
 *
 * The sensor log's section, and over the list its two pages, "Microphone" and "Cameras" (BH2; ADR 0060): looked at each second and
 * copied only when the log changed ([SensorsHeld]), and gone from here at each clear; a kept day is read off the main thread as a
 * history's is. A rotation keeps which page, which day and which app was asked for, and no use.
 *
 * The user's choice for one app, "Log where APP connects through a proxy" (the proxy record's unit C, R3), is read with
 * each snapshot and when a history opens ([readChoices]): its rows' links and its page's switch write the store
 * ([LoggedApps]) off the main thread, which has the running service hand it to the engine at once.
 */
class NowActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "network-now") }.asCoroutineDispatcher()
    private val snapshot = mutableStateOf<Snapshot?>(null)

    /** What each app of [snapshot] sent, by the kinds of its destinations, for each window ([Split.now]); null with no list of trackers. */
    private val splits = mutableStateOf<Map<Int?, List<Split>>?>(emptyMap())

    /** Reads the log's days for their comparison, on a thread of its own ([PastReader]). */
    private val pastReader by lazy { PastReader(this, { trackerList() }, ::groupOfPackages) }

    /** Reads what "This app does not work" says that Datapavan saw (ADR 0073). */
    private val accounts by lazy { org.visadahyu.datapavan.network.activity.AccountReader(this) }

    /** The apps marked today or yesterday, by UID ([refreshMarks]), when they were read, and the reading under way. */
    private val marked = mutableStateOf<Map<Int, Compared.Marked>>(emptyMap())
    private var markedAt: Long? = null

    /** Whether the days by which apps are marked could not be opened then. */
    private val marksClosed = mutableStateOf(false)
    private var marking: Job? = null

    /** The page of the last seven days, null while it is closed (ADR 0069), and its reading under way. */
    private val week = mutableStateOf<WeekView?>(null)
    private var weekRead: Job? = null
    private val weekActions = org.visadahyu.datapavan.network.ui.WeekActions(
        onOpen = {
            week.value = WeekView.Reading
            readWeek()
        },
        onClose = ::closeWeek,
        onDay = { uid, day -> openHistory(uid, (LocalDate.now().toEpochDay() - day).coerceAtLeast(0).toInt(), tool = false) },
        onLog = { startActivity(Intent(this, MainActivity::class.java)) },
    )

    /** Whether the network's own proxy asked the engine for a password, read with each snapshot (S2). */
    private val beneathPassword = mutableStateOf(false)

    /** What is said of "Only Oblivious DoH", and when its pause ends, on the wall clock. */
    private val onlyOdoh = mutableStateOf(org.visadahyu.datapavan.network.dns.OnlyOdoh.Says())
    private val namesPausedUntil = mutableStateOf<Long?>(null)

    /**
     * The network's own proxy's taps (the proxy record's unit S2): the choice "Send apps through this proxy", which the
     * service hands the engine at once; the local-network grant, asked of Android, with Android's own page where it no
     * longer asks; and the network screen, whose chain sends apps through a tool (decision 3).
     */
    private val networkProxy by lazy {
        org.visadahyu.datapavan.network.ui.NetworkProxyActions(
            onThrough = { key, on -> org.visadahyu.datapavan.network.proxy.ThroughProxy.of(this).set(key, on) },
            onAllowLocal = {
                // Android asks again after one refusal, and says so by its rationale; after a second refusal it answers at
                // once with no dialog, so its own page for Datapavan opens instead. Whether Android was asked once is
                // kept beyond this screen, which a rotation or a new "Now" makes again (S2's review, m8).
                if (!nowPrefs.getBoolean(ASKED_LOCAL, false) || shouldShowRequestPermissionRationale(NetworkVpnService.LOCAL_NETWORK)) {
                    nowPrefs.edit { putBoolean(ASKED_LOCAL, true) }
                    askLocal.launch(NetworkVpnService.LOCAL_NETWORK)
                } else {
                    startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)),
                    )
                }
            },
            onChain = { startActivity(Intent(this, MainActivity::class.java).addFlags(org.visadahyu.datapavan.network.ui.LogSwitch.LINK_FLAGS)) },
        )
    }

    /** The screen's own preferences (S2, m8). */
    private val nowPrefs by lazy { getSharedPreferences(org.visadahyu.datapavan.safety.Stores.NOW_SCREEN.name, MODE_PRIVATE) }

    /** The grant's answer: the service settles the proxy again, which reads the grant at each settle. */
    private val askLocal = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        settleProxyAgain()
    }

    /** Has the running service settle the network's proxy again (S2), as after the grant may have changed. */
    private fun settleProxyAgain() {
        if (!NetworkVpnService.running.value) return
        try {
            startService(Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_PROXIES))
        } catch (e: IllegalStateException) {
            // The next settle reads it.
        }
    }
    private val names = mutableStateMapOf<Int?, AppNames.Named>()
    private val groups = mutableStateMapOf<Int?, String?>()
    private val trackers = mutableStateMapOf<String, List<TrackerMarks.Match>>()

    /**
     * The WireGuard configurations' names by tunnel number, read off the main thread with each snapshot (W7, part 2),
     * so that a rename, or a name that could not be read a moment ago, shows within a second (fix round, screens
     * review, nit); the store keeps each name it opened until it changes, so a read costs no Keystore.
     */
    private val tunnelNames = mutableStateMapOf<Long, String>()
    private val history = mutableStateOf<HistoryView?>(null)

    /**
     * What [openHistory] is reading for, until its page stands: a screen that Android makes anew twice in a row, as at two quick rotations, would else save no page the second time,
     * and come back to "Now".
     */
    private var historyAsked: HistoryAsked? = null

    private class HistoryAsked(val uid: Int?, val day: Int, val tool: Boolean)

    private val only = mutableStateOf<String?>(null)
    private val window = mutableIntStateOf(Snapshot.TEN_MINUTES)
    private val order = NowRows.Order()

    /** Tracker blocking as last read ([readBlocking]). */
    private val blocking = mutableStateOf(BlockingView())

    /** The facts this screen read itself, where the service handed none in this process; worker only. */
    private var ownFacts: BlockingFacts? = null

    /** The undo: each tap writes the allowance, and the running service hands the setting again. */
    private val blockingActions = BlockingActions(
        onAllowApp = { packages -> changeBlocking { settings, now -> packages.forEach { settings.allowApp(it, now) } } },
        onBlockAppAgain = { packages -> changeBlocking { settings, _ -> packages.forEach(settings::blockAppAgain) } },
        onAllowEntries = { packages, hosts -> changeBlocking { settings, _ -> packages.forEach { settings.allowEntries(it, hosts) } } },
        onBlockEntriesAgain = { packages, hosts -> changeBlocking { settings, _ -> packages.forEach { settings.blockEntriesAgain(it, hosts) } } },
        internet = org.visadahyu.datapavan.network.ui.InternetActions(
            onChoose = { packages, choice -> changeInternet { it.choose(packages, choice) } },
            onAllow = { packages -> changeInternet { it.allow(packages, System.currentTimeMillis()) } },
            onAgain = { packages -> changeInternet { it.again(packages) } },
            onUnnamed = { let -> changeInternet { it.unnamedLet = let } },
        ),
    )

    /** The user's choice for one app as last read ([readChoices]; unit C). */
    private val choices = mutableStateOf(ProxyChoices())

    /** The apps whose choice the user ended on this screen, by app UID, for the note of what stays (audit-C 8). Main thread. */
    @Volatile
    private var stopped: Set<Int> = emptySet()

    /** The circumvention tools' UIDs this screen read itself, while the service published none; worker only. */
    private var ownTools: Set<Int>? = null

    /** Whether the SDK Runtime is on, read once; worker only. */
    private val sdkRuntime by lazy { org.visadahyu.datapavan.network.ui.sdkRuntimeOn() }

    /** The choice's taps: a yes of the confirmation, or a stop, for the app's UID. */
    private val proxyActions = ProxyChoiceActions(
        onLog = { app, named -> changeChoice(app, stop = false, named) },
        onStop = { changeChoice(it, stop = true) },
    )

    /** The tools whose choice the user ended on this screen, by UID, for the note of what stays (unit D). Main thread. */
    @Volatile
    private var toolsStopped: Set<Int> = emptySet()

    /** The choice for one tool's taps (unit D, D7): a yes of the confirmation, or a stop, for the tool's UID. */
    private val toolActions = org.visadahyu.datapavan.network.ui.ToolChoiceActions(
        onLog = { tool, named -> changeToolChoice(tool, stop = false, named) },
        onStop = { changeToolChoice(it, stop = true) },
    )

    /** The sensor log's section and its two pages (BH2), with the page that is open and the day it shows. */
    private val sensors = SensorsHeld(
        SensorActions(onOpen = ::openSensors, onApp = ::openHistoryOf, onPress = ::pressed, onSeen = ::sawSensors),
        recordable = android.os.Process.myUid() / ProxyChoice.PER_USER_RANGE == 0,
    )

    /** What the phone says of the apps in their lists; worker only. */
    private val sensorFacts by lazy { SensorFacts(this) }

    /** Bumped when the rows are to sort anew, so that the view reads the order again. */
    private val sorts = mutableIntStateOf(0)

    /**
     * Whether the user stopped the counts' updates (WCAG 2.2.2, the accessibility unit): the view then reads nothing new
     * until the user resumes, so that a screen reader or a slow reader is not overtaken by numbers changing each second.
     */
    private val paused = mutableStateOf(false)
    private lateinit var appNames: AppNames

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        // The window's title is what a screen reader says as the screen opens (the accessibility unit, part 2).
        setTitle(R.string.now_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        // Every screen is protected (ADR 0040); debug builds may keep it off for screenshots taken by a script.
        val testBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        ScreenProtection.attach(this, screenshotsForTests = testBuild && intent.getBooleanExtra(EXTRA_SCREENSHOTS, false))
        // Behind Advanced's own lock, and once this screen-on's clear has run under ADR 0047's profile (W9, part 1,
        // decision 2): nothing below is read until then.
        org.visadahyu.datapavan.network.lock.LockGate.guard(this, now = true) { opened(savedInstanceState) }
    }

    /** The screen's set-up, once the lock is open. */
    private fun opened(savedInstanceState: Bundle?) {
        appNames = AppNames.of(packageManager, packageName)
        // Only a package name crosses from the audit's page; anything else in the intent is not read.
        only.value = if (savedInstanceState != null) {
            savedInstanceState.getString(SAVED_ONLY)
        } else {
            intent.getStringExtra(EXTRA_PACKAGE)?.takeIf { it.isNotBlank() }
        }
        savedInstanceState?.let { saved ->
            window.intValue = saved.getInt(SAVED_WINDOW, Snapshot.TEN_MINUTES)
            paused.value = saved.getBoolean(SAVED_PAUSED)
            // That the page was open, and nothing of it.
            if (saved.getBoolean(SAVED_WEEK)) week.value = WeekView.Reading
            NowRows.Order.restore(order, saved.getIntArray(SAVED_ORDER))
            // Which page, which day and which app: no use of it.
            saved.getString(SAVED_SENSOR)?.let { kind ->
                openSensors(
                    SensorsAsked(
                        SensorKind.valueOf(kind), saved.getStringArray(SAVED_SENSOR_ONLY)?.toSet(), saved.getInt(SAVED_SENSOR_DAY, -1).takeIf { it >= 0 },
                    ),
                )
            }
            if (saved.getBoolean(SAVED_HISTORY)) {
                val uid = saved.getInt(SAVED_HISTORY_UID).takeIf { !saved.getBoolean(SAVED_HISTORY_NO_APP) }
                openHistory(uid, saved.getInt(SAVED_HISTORY_DAY), saved.getBoolean(SAVED_HISTORY_TOOL))
            }
        }
        setContent {
            val running by NetworkVpnService.running.collectAsState()
            val proxies by org.visadahyu.datapavan.network.proxy.ProxyContext.state.collectAsState()
            val stretches by Stretches.told.collectAsState()
            val profile by Profile.state.collectAsState()
            val outside by org.visadahyu.datapavan.network.outside.Outside.told.collectAsState()
            NetworkTheme {
                org.visadahyu.datapavan.safety.ProtectedContent {
                org.visadahyu.datapavan.network.lock.Guarded(now = true) {
                NowScreen(
                    view = NowView(
                        snapshot = snapshot.value,
                        running = running,
                        names = names,
                        groups = groups,
                        trackers = trackers,
                        companies = companies,
                        push = push,
                        marked = marked.value,
                        marksClosed = marksClosed.value,
                        week = week.value,
                        weekActions = weekActions,
                        weekOffered = !profile,
                        splits = splits.value,
                        only = only.value,
                        window = window.intValue,
                        order = order,
                        sorts = sorts.intValue,
                        tunnelNames = tunnelNames,
                        blocking = blocking.value,
                        paused = paused.value,
                        proxies = proxies,
                        choices = choices.value,
                        beneathPassword = beneathPassword.value,
                        onlyOdoh = onlyOdoh.value,
                        pausedUntil = namesPausedUntil.value,
                        onPauseNames = ::pauseNames,
                        stretches = stretches,
                        outside = outside,
                        outsideUntil = NetworkVpnService.outsideUntil,
                        networkProxy = networkProxy,
                        sensors = sensors.state.value,
                    ),
                    history = history.value,
                    onPause = { paused.value = !paused.value },
                    onWindow = {
                        window.intValue = it
                        sort()
                    },
                    onSort = ::sort,
                    onAll = {
                        only.value = null
                        sort()
                    },
                    onHistory = { uid, tool -> openHistory(uid, 0, tool) },
                    onMarked = { uid, index -> openHistory(uid, index, tool = false) },
                    onDay = ::showDay,
                    onCloseHistory = { history.value = null },
                    onAllowAccess = { org.visadahyu.datapavan.audit.openUsageAccess(this) },
                    // A row the switch "Log where apps connect ..." leaves out opens the network screen at it, above
                    // this one.
                    onLogSwitch = { startActivity(MainActivity.logSwitchIntent(this)) },
                    onNetwork = { startActivity(Intent(this, MainActivity::class.java)) },
                    onAsk = { uid -> uid?.let { startActivity(AskMakerActivity.intent(this, it)) } },
                    onLook = ::look,
                    blockingActions = blockingActions,
                    proxyActions = proxyActions,
                    toolActions = toolActions,
                    onOnly = {
                        closeWeek()
                        only.value = it
                        history.value = null
                        sensors.open(null)
                        sort()
                    },
                )
                }
                }
            }
        }
        // Under ADR 0047's profile, at each screen-off and screen-on the engine's live memory is cleared, and this screen
        // drops its copy with it (decision 6).
        lifecycleScope.launch {
            NetworkProcess.screen.collect { screen ->
                if (screen.ons > 0 || !screen.on) dropCopy()
            }
        }
        // And at a wipe, whenever it comes: the log's copy here goes with what it was copied from, a paused view's too.
        lifecycleScope.launch {
            NetworkProcess.forgets.drop(1).collect { if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) dropSensors() else dropCopy() }
        }
        // What was read of an app once, and would stand ("This app does not work"), goes with any of it, and is read anew.
        lifecycleScope.launch {
            NetworkProcess.forgets.drop(1).collect { history.value = history.value?.copy(account = null) }
        }
        // What was kept beneath the page "If Datapavan is wrong" goes as that page leaves the screen for anything but this one, at Home and at a
        // screen-off, and as the profile turns on.
        lifecycleScope.launch {
            combine(SayWrongActivity.shown, Profile.state) { shown, on -> shown && !on }.drop(1).collect { keeps ->
                if (!keeps && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) dropCopy()
            }
        }
        // What was read of the log's other days goes with what the process held of them, whatever took it.
        lifecycleScope.launch {
            PastDays.current.clears.drop(1).collect { dropPast() }
        }
        lifecycleScope.launch {
            withContext(worker) { loadTables(this@NowActivity) }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Nothing read while the lock screen is shown in this screen's place (review N11).
                org.visadahyu.datapavan.network.lock.AppLock.gate.first { it == org.visadahyu.datapavan.network.lock.AppLock.Gate.OPEN }
                // Back from Android's page for Datapavan, where the local-network grant may have been given (S2).
                if (nowPrefs.getBoolean(ASKED_LOCAL, false)) settleProxyAgain()
                launch { followPackages() }
                launch { followLeftOut() }
                // What changed while the view was off the screen, once the first rows are drawn: nothing on the first start.
                var renew = names.isNotEmpty() || history.value != null
                // A history shown when the view left the screen is read again as it comes back.
                history.value?.takeIf { it.day == null && !it.reading }?.let { showDay(it.index) }
                while (true) {
                    // While paused, the view reads once more only when it has nothing to show: after a rotation, or on
                    // coming back to the screen, which drops what it held (onStop). Otherwise it would show no app at all.
                    // Nor before this screen-on's clear has run (review N6): the engine may still hold what came while it was off.
                    val open = org.visadahyu.datapavan.network.lock.AppLock.gate.value == org.visadahyu.datapavan.network.lock.AppLock.Gate.OPEN &&
                        org.visadahyu.datapavan.network.lock.LockGate.screenCleared(this@NowActivity, NetworkProcess.screen.value)
                    val page = sensors.view.asked != null || week.value != null
                    // What was read of the week went while its page stayed, as at a screen-off.
                    if (open && week.value == WeekView.Reading && weekRead?.isActive != true) readWeek()
                    if (open) turnDay()
                    // What was read of the other days went while the history stayed: a retention chosen beside it, on a divided screen.
                    if (open) history.value?.let { if (it.past == null && (it.day != null || it.days.isEmpty())) readPast(it.app.uid, it.days.getOrNull(it.index), it.tool) }
                    if (open && history.value == null && !page && (!paused.value || snapshot.value == null)) refresh()
                    if (open && history.value == null && !page && (!paused.value || markedAt == null)) refreshMarks()
                    if (open && history.value?.let { !paused.value || it.sending == null } == true) refreshSending()
                    // Not each second: once it was asked for and is not there, as after a screen-off; and gone with the VPN.
                    if (!NetworkVpnService.running.value) history.value = history.value?.copy(account = null)
                    if (open && history.value?.let { it.looks && it.account == null } == true) refreshLook()
                    if (open && history.value == null && (page || !paused.value || sensors.view.now == null)) refreshSensors() else if (open) forgetSensors()
                    // Also while the counts are stopped: it says why nothing connects.
                    if (open) readOnlyOdoh()
                    if (renew) renewNames(names.keys + setOfNotNull(history.value?.app).map { it.uid })
                    renew = false
                    delay(REFRESH_MS)
                }
            }
        }
    }

    /** The rows sort anew: the user asked, changed the window, or asked for every app again. */
    private fun sort() {
        order.sort()
        sorts.intValue++
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SAVED_WINDOW, window.intValue)
        outState.putBoolean(SAVED_PAUSED, paused.value)
        outState.putIntArray(SAVED_ORDER, NowRows.Order.save(order))
        outState.putString(SAVED_ONLY, only.value)
        outState.putBoolean(SAVED_WEEK, week.value != null)
        (history.value?.let { HistoryAsked(it.app.uid, it.index, it.tool) } ?: historyAsked)?.let {
            outState.putBoolean(SAVED_HISTORY, true)
            outState.putBoolean(SAVED_HISTORY_NO_APP, it.uid == null)
            outState.putInt(SAVED_HISTORY_UID, it.uid ?: 0)
            outState.putInt(SAVED_HISTORY_DAY, it.day)
            outState.putBoolean(SAVED_HISTORY_TOOL, it.tool)
        }
        sensors.view.asked?.let {
            outState.putString(SAVED_SENSOR, it.kind.name)
            outState.putStringArray(SAVED_SENSOR_ONLY, it.only?.toTypedArray())
            outState.putInt(SAVED_SENSOR_DAY, it.day ?: -1)
        }
    }

    /**
     * Off the screen, the view keeps no copy of what the engine or the log hold: the snapshot, the trackers
     * by destination and the day read are dropped, and read again when it comes back (review c1, screens, m9). Except beneath
     * the page "If Datapavan is wrong" ([beneathWrong]), until that one goes too.
     */
    override fun onStop() {
        super.onStop()
        if (!beneathWrong()) dropCopy()
    }

    /**
     * Whether the page "If Datapavan is wrong" is on the screen in this one's place, without ADR 0047's profile: it asks for what Datapavan said, and
     * whoever goes back to read it finds the numbers they stopped, and the line where they tapped it.
     */
    private fun beneathWrong(): Boolean = SayWrongActivity.shown.value && !Profile.on(this)

    /** What the view holds of the engine's memory and of the log goes; it is read again when it comes back. */
    private fun dropCopy() {
        snapshot.value = null
        splits.value = emptyMap()
        trackers.clear()
        history.value = history.value?.copy(day = null, split = null, past = null, sending = null, account = null, reading = false, closed = false)
        dropMarks()
        blocking.value = blocking.value.copy(tallies = emptyList())
        dropSensors()
    }

    /** What the view holds of the comparison with the log's other days goes. */
    private fun dropPast() {
        history.value = history.value?.copy(past = null)
        dropMarks()
    }

    private fun closeWeek() {
        weekRead?.cancel()
        week.value = null
    }

    /** Reads the last seven days for their page ([PastReader.week]), with the names of the apps that it speaks of. */
    private fun readWeek() {
        weekRead?.cancel()
        val clears = PastDays.current.clears.value
        weekRead = lifecycleScope.launch {
            val (choice, blocked) = withContext(worker) { readChoices() to readBlocking() }
            val read = pastReader.week({ choice.isTool(it) || it == choice.pacHandler }, blocked) ?: return@launch
            val of = (read as? WeekView.Read)?.week
            val uids = of?.let { (it.apps + it.browsers).map { app -> app.uid } + it.marked.map { app -> app.uid } + it.installed.map { app -> app.uid } + it.tools + it.notKept }.orEmpty().distinct()
            val known = names.keys.toSet()
            val named = withContext(worker) { uids.filter { it !in known }.associateWith(appNames::of) }
            // Never into a page whose days went meanwhile, or that was closed or left the screen.
            if (PastDays.current.clears.value != clears || week.value == null || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            names.putAll(named)
            week.value = read
        }
    }

    private fun dropMarks() {
        weekRead?.cancel()
        if (week.value != null) week.value = WeekView.Reading
        marking?.cancel()
        marked.value = emptyMap()
        marksClosed.value = false
        markedAt = null
    }

    /**
     * The apps marked today or yesterday, read every [MARKS_MS] while the rows show, since the log itself takes in what an open
     * connection sent only every quarter of an hour. The first reading of many days can take a while, and the rows go on meanwhile.
     */
    private fun refreshMarks() {
        val now = SystemClock.elapsedRealtime()
        if (marking?.isActive == true || markedAt?.let { now - it < MARKS_MS } == true) return
        val (choice, blocked, clears) = Triple(choices.value, blocking.value, PastDays.current.clears.value)
        val known = names.keys.toSet()
        marking = lifecycleScope.launch {
            val read = pastReader.marked({ choice.isTool(it) || it == choice.pacHandler }, blocked) ?: return@launch
            val (named, grouped) = withContext(worker) {
                val named = read.apps.map { it.uid }.filter { it !in known }.associateWith(appNames::of)
                named to named.mapValues { (_, app) -> groupOf(app) }
            }
            // Never into a view whose days went meanwhile, or that left the screen.
            if (PastDays.current.clears.value != clears || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            names.putAll(named)
            groups.putAll(grouped)
            marked.value = read.apps.associateBy { it.uid }
            marksClosed.value = read.closed
            markedAt = SystemClock.elapsedRealtime()
            // The rows say them now, or the names below the rows: the notice of them goes.
            if (history.value == null && !read.closed) {
                NoticeMarks.of(this@NowActivity).looked()
                EventsNotice.current?.looked()
            }
        }
    }

    /** The day it was as the view was last looked at. */
    private var dayShown = LocalDate.now().toEpochDay()

    /**
     * Another day began under the open view, or another time zone: the days kept are others, and nothing read of them is held over
     * midnight. A history stays at the day it shows.
     */
    private fun turnDay() {
        val today = LocalDate.now().toEpochDay()
        val before = dayShown
        if (today == before) return
        dayShown = today
        PastDays.current.forget()
        history.value?.let { openHistory(it.app.uid, (it.index + today - before).coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), it.tool) }
    }

    /** What this screen holds of the sensor log and of a kept day goes ([SensorsHeld.drop]). */
    private fun dropSensors() {
        sensors.drop()
        lifecycleScope.launch { withContext(worker) { sensorFacts.forget() } }
    }

    /**
     * The sensor log each second: a look, which costs no question of Android's, and a copy of it only where something of it changed or
     * another day began ([SensorWatch.look]).
     */
    private suspend fun refreshSensors() {
        val clears = sensors.clears
        val watch = SensorWatch.current
        val changes = withContext(worker) { watch?.look() }
        if (sensors.wants(changes, System.currentTimeMillis())) {
            val records = sensors.view.day?.records
            val only = sensors.view.asked?.only.orEmpty()
            val noticeOn = withContext(worker) { Setup.read(this@NowActivity).events }
            val record = withContext(worker) { AndroidRecord.on(applicationContext) }
            val (now, phone, profile) = withContext(worker) {
                val now = if (changes == null) null else watch?.snapshot()
                Triple(now, sensorFacts.of(now?.let(SensorUses::apps).orEmpty() + records?.let(SensorUses::apps).orEmpty() + only), Profile.on(this@NowActivity))
            }
            sensors.took(clears, changes.takeIf { now != null }, now, phone, profile, noticeOn, record)
            // A page left open over midnight: the days kept are others.
            if (sensors.view.asked != null) sensors.days(sensorDays())
        }
        sensors.missingDay()?.let(::showSensorDay)
    }

    /** The section stood on the screen with [events] uses counted: the notice of them goes, unless there are more by now. */
    private fun sawSensors(events: Int) {
        val watch = SensorWatch.current ?: return
        watch.looked(events)
        EventsNotice.current?.looked()
    }

    /** A paused view keeps its copy, and so does one beneath a history; but not what a phone call touched, once that is an hour past. */
    private suspend fun forgetSensors() {
        if (sensors.view.now != null && sensors.outlives(withContext(worker) { SensorWatch.current?.forgotten() })) refreshSensors()
    }

    private suspend fun sensorDays(): List<Long> = withContext(worker) { ConnectionLog.of(this@NowActivity).let { History.days(it.today(), it.retentionDays) } }

    /** Opens the page [asked] for, over "Now" and over the history it was asked for from. */
    private fun openSensors(asked: SensorsAsked) {
        history.value = null
        sensors.open(asked)
        lifecycleScope.launch {
            sensors.days(sensorDays())
            asked.day?.let(::showSensorDay)
        }
    }

    /** The page's own buttons. */
    private fun pressed(press: Press) {
        when (press) {
            Press.PRIVACY -> openPrivacySettings()
            Press.WRONG -> org.visadahyu.datapavan.network.ui.openSayWrong(this)
            else -> sensors.press(press)?.let(::showSensorDay)
        }
    }

    /** Reads the kept day at [index] for the page, off the main thread. */
    private fun showSensorDay(index: Int) {
        val day = sensors.askDay(index) ?: return
        val clears = sensors.clears
        lifecycleScope.launch {
            val (records, phone) = withContext(worker) {
                val records = ConnectionLog.of(this@NowActivity).sensors(day)
                records to sensorFacts.of(records?.let(SensorUses::apps).orEmpty())
            }
            sensors.tookDay(clears, day, records, phone)
        }
    }

    /** Android's privacy settings; where a maker took that page out, its settings. */
    private fun openPrivacySettings() {
        for (action in listOf(android.provider.Settings.ACTION_PRIVACY_SETTINGS, android.provider.Settings.ACTION_SETTINGS)) {
            try {
                return startActivity(Intent(action))
            } catch (e: android.content.ActivityNotFoundException) {
                continue
            }
        }
    }

    /** Opens the history of an app in a list, the same as a tap on it anywhere else opens. */
    private fun openHistoryOf(packageName: String) {
        val uid = sensors.view.phone.apps[packageName]?.uid ?: return
        lifecycleScope.launch {
            val tool = withContext(worker) { readChoices().isTool(uid) }
            openHistory(uid, 0, tool)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.close()
        pastReader.close()
        // Turned, the screen comes back at once and goes on with what was read; closed, nobody looks at it any more.
        if (!isChangingConfigurations) PastDays.current.forget()
    }

    /**
     * The apps of [uids] shown here that were updated or removed since they were read, the history's too: an update can come
     * from another app than the one a mark speaks of (ADR 0050, decision 4).
     */
    private suspend fun renewNames(uids: Collection<Int?>) {
        val read = withContext(worker) { appNames.renewed(uids) }
        names.putAll(read.filterKeys { it in names })
        history.value = history.value?.let { it.copy(app = read[it.app.uid] ?: it.app) }
    }

    /** An app installed, updated or removed while the view is on the screen: its row says at once what holds of it now. */
    private val packages = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // The first half of an update, whose other half follows.
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            val uid = intent.getIntExtra(Intent.EXTRA_UID, -1)
            lifecycleScope.launch {
                renewNames(listOf(uid))
                withContext(worker) { sensorFacts.forget() }
                sensors.appsChanged()
            }
        }
    }

    /** Takes the packages' changes in [packages] until it is cancelled, as the view leaves the screen. */
    private suspend fun followPackages() {
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        org.visadahyu.datapavan.safety.SystemBroadcasts.register(this, packages, filter)
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            unregisterReceiver(packages)
        }
    }

    /** What the engine has of "Only Oblivious DoH" now, off the main thread. */
    private suspend fun readOnlyOdoh() {
        val status = withContext(worker) {
            if (NetworkVpnService.running.value) org.visadahyu.datapavan.network.dns.DnsStatus.parse(Engine.nativeDnsStatus()) else null
        }
        onlyOdoh.value = org.visadahyu.datapavan.network.dns.OnlyOdoh.says(
            status, NetworkVpnService.privateDns.value is PrivateDns.Strict, NetworkVpnService.held.value, NetworkVpnService.beneath.value,
            notify = false, profile = false, wiped = Frozen.on,
        )
        namesPausedUntil.value =
            org.visadahyu.datapavan.network.dns.OnlyOdoh.until(System.currentTimeMillis(), status?.pausedSeconds, namesPausedUntil.value)
    }

    /** The user pauses "Only Oblivious DoH", or ends its pause, from the line above the apps. */
    private fun pauseNames(on: Boolean) {
        lifecycleScope.launch {
            withContext(worker) { Engine.nativePauseOnlyOdoh(on) }
            readOnlyOdoh()
        }
    }

    /**
     * One second's snapshot, the names and companies of new UIDs, the trackers of new destinations and what each app sent by their
     * kinds, off the main thread.
     */
    private suspend fun refresh() {
        // The apps left out are read again while they show, once a minute (BH4).
        org.visadahyu.datapavan.network.outside.Outside.looked(this)
        val known = names.keys.toSet()
        val seen = trackers.toMap()
        val companiesOf = groups.toMap()
        val screen = NetworkProcess.screen.value
        val read = withContext(worker) {
            val read = Snapshot.parse(Engine.nativeActivity())
            val password = (Engine.nativeBeneathState().toIntOrNull() ?: 0) and 4 != 0
            // An SDK Runtime UID's app too, whose name its choice's confirmation shows (unit C).
            val uids = (
                read?.apps.orEmpty().map { it.uid } + read?.keptOff.orEmpty().map { it.uid } +
                    org.visadahyu.datapavan.network.outside.Outside.told.value.lines.map { it.uid }
                ).distinct()
            val named = (uids + uids.map { it?.let(ProxyChoice::appOf) }).distinct().filter { it !in known }.associateWith(appNames::of)
            val grouped = named.mapValues { (_, app) -> groupOf(app) }
            val blocked = readBlocking()
            // The rows blocking counted, at port 443, for the marks that group a company's trackers under one allow.
            val rows = blocked.tallies.mapNotNull { blocked.facts?.table?.row(it.host) }.map(RowNames::host)
            val places = read?.apps.orEmpty().flatMap { it.destinations }
            val hosts = (places.flatMap(::hostsOf) + places.flatMap { Split.hostsOf(it) } + rows).distinct().filter { it !in seen }
            val list = trackerList()
            // Of every host, however many: one with no answer would count as a place that is not on the list.
            val found = list?.matching?.invoke(hosts).orEmpty()
            val matches = if (found.isEmpty()) seen else seen + found
            val splits = list?.let { trackers ->
                read?.let { now ->
                    now.apps.associate { app ->
                        val group = if (app.uid in grouped) grouped[app.uid] else companiesOf[app.uid]
                        app.uid to WINDOWS.map { window -> Split.now(app, now.known, window, group, matches, trackers) }
                    }
                }.orEmpty()
            }
            Fetched(read, named, grouped, found, namesOf(tunnelsOf(read)), blocked, readChoices(), password, splits)
        }
        if (cleared(screen)) return
        tunnelNames.putAll(read.tunnels)
        names.putAll(read.named)
        groups.putAll(read.grouped)
        keep(read.trackers)
        blocking.value = read.blocking
        choices.value = read.choices
        snapshot.value = read.snapshot
        splits.value = read.splits
        beneathPassword.value = read.password
    }

    /**
     * Whether the screen went off or came on since it was as [before]: under ADR 0047's profile the engine's live memory is cleared
     * then, and this screen has dropped what it held, so that what was read meanwhile is not taken.
     */
    private fun cleared(before: NetworkProcess.Screen): Boolean = NetworkProcess.screen.value.let { it.on != before.on || it.ons != before.ons }

    /**
     * Whether the app whose history is open kept sending (ADR 0061, decision 3), read from the engine each second as the rows are,
     * for the window they show.
     */
    private suspend fun refreshSending() {
        val uid = (history.value ?: return).app.uid
        val screen = NetworkProcess.screen.value
        val app = withContext(worker) { Snapshot.parse(Engine.nativeActivity())?.apps?.find { it.uid == uid } }
        if (cleared(screen)) return
        history.value = history.value?.takeIf { it.app.uid == uid }?.copy(sending = sendingOf(app)) ?: return
    }

    /** "This app does not work" stands open, or "Look again" was tapped there. */
    private fun look() {
        history.value = history.value?.copy(looks = true) ?: return
        lifecycleScope.launch { refreshLook() }
    }

    /**
     * What Datapavan saw of the app whose page is open (ADR 0073), made once: it stands there until it is asked again. The settings it is read beside are read with it, since
     * the user may have been on the network screen meanwhile. Nothing is read, or taken, where "Now" would not be: behind the lock, before this screen-on's clear has run, and
     * over a clear.
     */
    private suspend fun refreshLook() {
        val shown = history.value ?: return
        val screen = NetworkProcess.screen.value
        val forgets = NetworkProcess.forgets.value
        if (org.visadahyu.datapavan.network.lock.AppLock.gate.value != org.visadahyu.datapavan.network.lock.AppLock.Gate.OPEN ||
            !org.visadahyu.datapavan.network.lock.LockGate.screenCleared(this, screen)
        ) {
            return
        }
        val (way, blocked, account) = withContext(worker) {
            val way = wayOf(shown.app.packages)
            val blocked = readBlocking()
            Triple(way, blocked, accounts.read(shown.app, shown.tool, way, blocked))
        }
        if (cleared(screen) || NetworkProcess.forgets.value != forgets || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val now = history.value?.takeIf { it.app.uid == shown.app.uid } ?: return
        blocking.value = blocked
        history.value = now.copy(way = way, namesHeld = namesHeld(way), account = account)
    }

    /** What the page of [app] says of it, if it kept sending; empty for an app that is not in "Now". */
    private fun sendingOf(app: Snapshot.App?): List<SendingSay> =
        app?.let { SendingRows.page(it, window.intValue, opensAsTool(it, choices.value), snapshot.value?.let { now -> SendingRows.lasts(now, window.intValue) }) }.orEmpty()

    /**
     * The user's choice for one app as it stands, off the main thread (unit C): the app UIDs the hand-over gives the
     * engine now, by the same rule ([LoggedApps.chosen]), why any ended in this run, the switch of every app, and the
     * circumvention tools whose own connections follow R10 and Android's PAC handler, as the service published them or,
     * while it published none, as this screen reads them itself, once. With it, the user's choice for one tool (unit D):
     * the tools' UIDs the hand-over gives now ([LoggedApps.toolsChosen]).
     */
    private fun readChoices(): ProxyChoices {
        val published = org.visadahyu.datapavan.network.proxy.ProxyContext.state.value
        val tools = published.carriers.keys.ifEmpty {
            ownTools ?: org.visadahyu.datapavan.network.chain.Tools.read(this).carriers.keys.also { ownTools = it }
        }
        val pacHandler = published.pacHandler ?: org.visadahyu.datapavan.network.proxy.PacHandler.uid(packageManager)
        val store = LoggedApps.of(this)
        val packages = LoggedApps.packages(packageManager)
        return ProxyChoices(
            switchOn = org.visadahyu.datapavan.network.chain.ChainSettings.of(this).logDestinationsInEffect,
            chosen = store.chosen(packages, tools, pacHandler),
            ended = store.ended(),
            stopped = stopped,
            tools = tools,
            pacHandler = pacHandler,
            user = android.os.Process.myUid() / ProxyChoice.PER_USER_RANGE,
            sdkRuntime = sdkRuntime,
            // As the engine has them: none while the running service's hand-over could hand none (review D-rest n8).
            toolsChosen = store.toolsChosen(packages, tools, ready = !NetworkVpnService.running.value || published.handReady),
            toolsStopped = toolsStopped,
        )
    }

    /**
     * A choice for the tool [tool] turned on, once its confirmation said yes having named the packages [named], or off
     * ([stop]), as [changeChoice] does for an app, with the tool's kind (unit D, D7): written off the main thread, which
     * has the running service hand it to the engine at once, and the view read again.
     */
    private fun changeToolChoice(tool: Int, stop: Boolean, named: List<String> = emptyList()) {
        toolsStopped = if (stop) toolsStopped + tool else toolsStopped - tool
        lifecycleScope.launch {
            choices.value = withContext(worker) {
                val store = LoggedApps.of(this@NowActivity)
                val packages = LoggedApps.packages(packageManager)
                if (stop) {
                    store.stop(packages.packagesOf(tool), LoggedApps.Kind.TOOL)
                } else {
                    store.choose(LoggedApps.entriesNamed(packages, tool, named), LoggedApps.Kind.TOOL)
                }
                readChoices()
            }
        }
    }

    /**
     * A choice for the app [app] turned on, once its confirmation said yes having named the packages [named], or off
     * ([stop]): the packages of its UID it named, each with its first install time ([LoggedApps.entriesNamed]), or
     * every package of it, written off the main thread, which has the running service hand it to the engine at once,
     * and the view read again.
     */
    private fun changeChoice(app: Int, stop: Boolean, named: List<String> = emptyList()) {
        stopped = if (stop) stopped + app else stopped - app
        lifecycleScope.launch {
            choices.value = withContext(worker) {
                val store = LoggedApps.of(this@NowActivity)
                val packages = LoggedApps.packages(packageManager)
                if (stop) store.stop(packages.packagesOf(app)) else store.choose(LoggedApps.entriesNamed(packages, app, named))
                readChoices()
            }
        }
    }

    /**
     * Tracker blocking as it stands, off the main thread: the facts the service last handed the engine (or this screen's
     * own reading, where it handed none in this process), what the engine counted in memory, and the user's allowances
     * and pause, ended ones forgotten.
     */
    private fun readBlocking(): BlockingView {
        val settings = BlockingSettings.of(this)
        val now = System.currentTimeMillis()
        val facts = BlockingState.facts.value ?: ownFacts
            ?: BlockingFacts.read(this, settings.browsers, covering = settings.on, hand = null).also { ownFacts = it }
        val tallies = if (NetworkVpnService.running.value) Tallies.parse(Engine.nativeBlocked()) else emptyList()
        val tries = if (NetworkVpnService.running.value) org.visadahyu.datapavan.network.internet.InternetTries.parse(Engine.nativeInternetTries()) else null
        return BlockingView(
            settings.on, facts, tallies, settings.appsAllowed(now), settings.entriesAllowed(), settings.pausedUntil(now),
            org.visadahyu.datapavan.network.internet.InternetView.read(this, now, tries),
        )
    }

    /** A tap of the undo: the allowance written, handed to the running service at once, and the view read again. */
    private fun changeBlocking(change: (BlockingSettings, Long) -> Unit) {
        change(BlockingSettings.of(this), System.currentTimeMillis())
        if (NetworkVpnService.running.value) {
            startService(
                Intent(this, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_BLOCKING)
                    .putExtra(NetworkVpnService.EXTRA_FULL, false),
            )
        }
        lifecycleScope.launch { blocking.value = withContext(worker) { readBlocking() } }
    }

    /**
     * The running tunnel took another list of apps left out: whether the app shown is outside, and what holds of its internet, are read again (ADR 0067, decision 6). At once for an app's
     * page that comes back to the screen; "Now" itself reads them each second.
     */
    private suspend fun followLeftOut() = NetworkVpnService.leftOutNow.map { it?.apps }.distinctUntilChanged().drop(if (history.value == null) 1 else 0).collect {
        val app = history.value?.app
        val (blocked, out) = withContext(worker) { readBlocking() to (app != null && LeftOut.holds(this@NowActivity, app.uid, app.packages)) }
        blocking.value = blocked
        history.value = history.value?.let { if (it.app.uid == app?.uid) it.copy(leftOut = out) else it }
    }

    /** A choice of an app's internet, or its hour: kept, handed to the running service, and read again (ADR 0067). */
    private fun changeInternet(change: (org.visadahyu.datapavan.network.internet.InternetSettings) -> Unit) {
        org.visadahyu.datapavan.network.internet.InternetChange.change(this, change)
        lifecycleScope.launch { blocking.value = withContext(worker) { readBlocking() } }
    }

    /**
     * Whether "Log where apps connect ..." leaves the destinations of the app of [packages] out ([tool] whether it is the
     * user's tool): the switch off, and the app the tool, chained to it, or sent through a WireGuard configuration. A
     * state of the configurations that cannot be read now counts as sent through one, so that no host is named on a
     * guess.
     */
    private fun hidesHosts(packages: List<String>, tool: Boolean): Boolean {
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        if (chain.logDestinationsInEffect) return false
        if (tool) return true
        val chained = chain.on && chain.lastTool != null && (chain.allApps || packages.any { it in chain.apps })
        val tunnelled = try {
            org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this).state().routes.keys.any { it in packages }
        } catch (e: java.io.IOException) {
            true
        } catch (e: java.security.GeneralSecurityException) {
            true
        }
        return chained || tunnelled
    }

    /** The way the user sends the app of [packages], a configuration before the tool, as the engine decides it (W7). */
    private fun wayOf(packages: List<String>): org.visadahyu.datapavan.network.ui.AppWay {
        val chain = org.visadahyu.datapavan.network.chain.ChainSettings.of(this)
        val store = org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
        val slot = try {
            store.state().routes.entries.firstOrNull { it.key in packages }?.value
        } catch (e: java.io.IOException) {
            return org.visadahyu.datapavan.network.ui.AppWay.Tunnel(null)
        } catch (e: java.security.GeneralSecurityException) {
            return org.visadahyu.datapavan.network.ui.AppWay.Tunnel(null)
        }
        return when {
            slot != null -> org.visadahyu.datapavan.network.ui.AppWay.Tunnel(
                (store.name(slot) as? org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Known)?.name?.let { org.visadahyu.datapavan.ui.isolate(it) }, slot,
            )
            chain.on && chain.lastTool?.packageName !in packages && (chain.allApps || packages.any { it in chain.apps }) -> org.visadahyu.datapavan.network.ui.AppWay.Tool
            else -> org.visadahyu.datapavan.network.ui.AppWay.Direct
        }
    }

    /** Whether a name that an app which goes [way] looks up can get no answer, as the user set it. */
    private fun namesHeld(way: org.visadahyu.datapavan.network.ui.AppWay): Boolean = org.visadahyu.datapavan.network.ui.namesHeld(
        org.visadahyu.datapavan.network.dns.DnsSettings.of(this).let { it.strict || it.onlyOdoh || it.only }, way, provider = NetworkVpnService.privateDns.value is PrivateDns.Strict,
    )

    private class Fetched(
        val snapshot: Snapshot?,
        val named: Map<Int?, AppNames.Named>,
        val grouped: Map<Int?, String?>,
        val trackers: Map<String, List<TrackerMarks.Match>>,
        val tunnels: Map<Long, String>,
        val blocking: BlockingView,
        val choices: ProxyChoices,
        /** Whether the network's own proxy asked for a password (S2). */
        val password: Boolean,
        /** What each app sent by the kinds of its destinations, for each window; null with no list of trackers. */
        val splits: Map<Int?, List<Split>>?,
    )

    /** The tunnels a snapshot names, by number. */
    private fun tunnelsOf(snapshot: Snapshot?): Set<Long> = snapshot?.apps.orEmpty()
        .flatMap { app -> listOf(app.throughTunnel) + app.destinations.map { it.tunnel } + app.keptAlone.map { it.tunnel } }
        .plus(snapshot?.keptOff.orEmpty().map { it.route.tunnel })
        .filter { it != 0L }.toSet()

    /**
     * The names of the tunnels [ids], from the store (worker): a configuration's own, isolated so that it keeps its
     * direction, or a plain phrase for one since removed or that cannot be opened now.
     */
    private fun namesOf(ids: Collection<Long>): Map<Long, String> {
        val store = org.visadahyu.datapavan.network.tunnel.TunnelStore.of(this)
        return ids.filter { it <= Int.MAX_VALUE }.associateWith { id ->
            when (val name = store.name(id.toInt())) {
                is org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Known -> org.visadahyu.datapavan.ui.isolate(name.name)
                org.visadahyu.datapavan.network.tunnel.TunnelStore.Name.Removed -> getString(R.string.tunnel_removed_name)
                else -> getString(R.string.tunnel_closed_name)
            }
        }
    }

    /** The company group of an app's packages, by their signing, where the owners' table knows it (worker). */
    private fun groupOf(app: AppNames.Named): String? = groupOfPackages(app.packages)

    /** The same of the packages alone (any thread but the main one). */
    private fun groupOfPackages(packages: List<String>): String? = groupOf(packageManager, packages)

    /**
     * The company group for the kinds of an app's destinations: for an SDK Runtime's number, whose package is Android's own, that
     * of the app whose code it runs (worker).
     */
    private fun groupOfRunning(app: AppNames.Named): String? {
        val uid = app.uid ?: return null
        val runs = ProxyChoice.appOf(uid)
        return groupOf(if (runs == uid) app else appNames.of(runs))
    }

    /** Keeps the trackers found, at most [TRACKERS_KEPT] hosts' at a time. */
    private fun keep(found: Map<String, List<TrackerMarks.Match>>) {
        if (trackers.size + found.size > TRACKERS_KEPT) trackers.clear()
        trackers.putAll(found)
    }

    /**
     * Opens the history of the app [uid] at the day [index], [tool] whether it is a circumvention tool whose own
     * connections follow R10, the chain's or another (unit D): its name,
     * the log's retention and lock, and the phone's screen lock, all read off the main thread (review c1,
     * screens, nit 11: the Keystore was asked on it).
     */
    private fun openHistory(uid: Int?, index: Int, tool: Boolean) {
        val asked = HistoryAsked(uid, index, tool)
        historyAsked = asked
        lifecycleScope.launch {
            val shown = withContext(worker) {
                val named = names[uid] ?: appNames.of(uid)
                val log = ConnectionLog.of(this@NowActivity)
                val days = History.days(log.today(), log.retentionDays)
                val secure = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
                // A proxy of the app in "Now" draws its switch for the choice (unit C; audit-C 25).
                val seen = snapshot.value?.apps.orEmpty().any { it.uid == uid && it.destinations.any { place -> place.proxy != null } }
                val chosen = readChoices()
                val way = wayOf(named.packages)
                Triple(
                    HistoryView(
                        named, log.retentionDays, log.lockNow(), secure, days, 0, null, reading = false, tool = tool,
                        // A tool the user chose keeps its own hosts in the log (unit D): blocking may name them.
                        hideHosts = hidesHosts(
                            named.packages,
                            org.visadahyu.datapavan.network.ui.toolHostsHidden(tool, chosen.toolChosen(uid), chosen.switchOn),
                        ),
                        proxiesSeen = seen,
                        leftOut = LeftOut.holds(this@NowActivity, uid, named.packages),
                        way = way,
                        namesHeld = namesHeld(way),
                        past = if (Split.hasStates(uid)) pastReader.before() else null,
                        asks = org.visadahyu.datapavan.network.ask.MakerLetter.offered(
                            uid, named.packages, packageName, carrier = tool || chosen.isTool(uid) || browses(named.packages), profile = Profile.on(this@NowActivity),
                        ),
                    ),
                    readBlocking(),
                    chosen,
                )
            }.let { (view, blocked, chosen) ->
                blocking.value = blocked
                choices.value = chosen
                view
            }
            // What the page says already, or what the rows did: the same app opened again at midnight, and a view whose updates are paused.
            val before = history.value?.takeIf { it.app.uid == uid }
            val sending = before?.sending ?: snapshot.value?.let { now -> sendingOf(now.apps.find { it.uid == uid }) }
            history.value = shown.copy(sending = sending, looks = before?.looks == true, account = before?.account)
            // With no day kept, today beside the baseline, where there is one.
            if (shown.days.isNotEmpty()) showDay(index.coerceIn(0, shown.days.size - 1)) else readPast(uid, null, tool)
            if (historyAsked === asked) historyAsked = null
        }
    }

    /** Whether one of [packages] is a browser, by the same question as tracker blocking asks (off the main thread). */
    private fun browses(packages: List<String>): Boolean = org.visadahyu.datapavan.network.blocking.BlockingFacts.browsers(packageManager).any { it in packages }

    /** Reads the day at [index] of the history shown, off the main thread: the log opens only when it can. */
    private fun showDay(index: Int) {
        val shown = history.value ?: return
        val day = shown.days.getOrNull(index) ?: return
        history.value = shown.copy(index = index, day = null, split = null, past = null, reading = true, closed = false)
        readPast(shown.app.uid, day, shown.tool)
        val seen = trackers.keys.toSet()
        lifecycleScope.launch {
            val (read, split) = withContext(worker) {
                val records = ConnectionLog.of(this@NowActivity).read(day)
                val read = records?.let { History.day(day, it, shown.app.uid, shown.app.installedAt) }
                read to read?.let { of -> trackerList()?.let { Split.of(of.entries, shown.app.uid, shown.tool, groupOfRunning(shown.app), it) } }
            }
            val tunnels = read?.entries.orEmpty().map { it.tunnel }.filter { it != 0L }
            tunnelNames.putAll(withContext(worker) { namesOf(tunnels) })
            // An entry the log keeps no destination of is no host to match (review c1, screens, M3).
            // The rows of tracker blocking the day's segments reached, at port 443, for the marks that group a company's
            // trackers under one allow (W8, part 3a).
            val table = blocking.value.facts?.table
            val rows = if (table == null) emptyList() else (
                read?.entries.orEmpty().flatMap { entry ->
                    listOfNotNull(rowOf(entry, table)) + if (entry.blocked) table.ofSdk(entry.blockedSdk) else emptyList()
                } + blocking.value.tallies.mapNotNull { table.row(it.host) }
                ).map(RowNames::host)
            val hosts = (
                read?.entries.orEmpty().filter { !it.unlogged }
                    .flatMap { listOf(it.name to it.port, it.dnsName to it.port, it.address to it.port) }
                    .filter { it.first.isNotEmpty() }.map { "${it.first}\t${it.second}" } + rows
                ).distinct().filter { it !in seen }
            keep(withContext(worker) { matchTrackers(hosts) })
            val now = history.value
            if (now != null && now.index == index && now.app.uid == shown.app.uid) {
                // Once any day read holds a proxy record of the app, its switch for the choice stays (audit-C 25).
                val seen = now.proxiesSeen || read?.entries.orEmpty().any { it.proxy != null }
                history.value = now.copy(day = read, split = split, reading = false, closed = read == null, proxiesSeen = seen)
            }
        }
    }

    /**
     * Reads the days before [day] for the history of the app [uid] ([tool]: whether it is a circumvention tool), which can take a
     * while the first time: the day itself shows meanwhile. Null for today where the log keeps no day.
     */
    private fun readPast(uid: Int?, day: Long?, tool: Boolean) {
        if (uid == null || !Split.hasStates(uid)) return
        val clears = PastDays.current.clears.value
        lifecycleScope.launch {
            fun shows() = history.value?.takeIf { it.app.uid == uid && it.days.getOrNull(it.index) == day }
            val before = withContext(worker) { pastReader.before() }
            history.value = shows()?.copy(past = before) ?: return@launch
            val read = pastReader.compared(uid, day, tool || uid == choices.value.pacHandler, blocking.value) ?: return@launch
            // Never into a view whose days went meanwhile, or that left the screen, and dropped what it held.
            if (PastDays.current.clears.value != clears || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            history.value = shows()?.copy(past = read) ?: return@launch
        }
    }

    companion object {
        /**
         * The network part's "Now" screen, for the intents that open it (the network screen, the audit, and W9's
         * summary and tile).
         */
        const val CLASS_NAME = "org.visadahyu.datapavan.network.NowActivity"

        /** The one app to show, by package name: the only thing that crosses from the audit's page. */
        const val EXTRA_PACKAGE = "package"

        /** The screen's own preferences: whether Android was asked for the local-network grant once (S2, m8). */
        private const val ASKED_LOCAL = "asked_local_network"

        /**
         * Whether Android was asked once for the local-network grant, here or by the setup checklist (W9, part 2), which
         * shares it, so that the user is never asked twice.
         */
        internal fun askedLocal(context: Context): Boolean =
            context.getSharedPreferences(org.visadahyu.datapavan.safety.Stores.NOW_SCREEN.name, Context.MODE_PRIVATE).getBoolean(ASKED_LOCAL, false)

        internal fun markAskedLocal(context: Context) =
            context.getSharedPreferences(org.visadahyu.datapavan.safety.Stores.NOW_SCREEN.name, Context.MODE_PRIVATE)
                .edit { putBoolean(ASKED_LOCAL, true) }

        /** ADR 0047's wipe (decision 7): the screen's own preferences, through the preferences. */
        fun wipe(context: Context) {
            val prefs = context.getSharedPreferences(org.visadahyu.datapavan.safety.Stores.NOW_SCREEN.name, Context.MODE_PRIVATE)
            if (prefs.all.isNotEmpty()) prefs.edit(commit = true) { clear() }
        }

        /** Debug builds: keep the screen unprotected, for screenshots taken by a script. */
        const val EXTRA_SCREENSHOTS = "screenshots_for_tests"

        private const val REFRESH_MS = 1_000L
        private const val MARKS_MS = 5 * 60_000L

        /** The windows that "Now" can show, in the order of their numbers. */
        private val WINDOWS = listOf(Snapshot.TEN_MINUTES, Snapshot.HOUR, Snapshot.SINCE_SCREEN_ON)

        /** At most this many hosts' trackers are kept for the view; past it they are looked up anew. */
        internal const val TRACKERS_KEPT = 4_096

        private const val SAVED_WINDOW = "window"
        private const val SAVED_PAUSED = "paused"
        private const val SAVED_ORDER = "order"
        private const val SAVED_ONLY = "only"
        private const val SAVED_WEEK = "week"
        private const val SAVED_HISTORY = "history"
        private const val SAVED_HISTORY_UID = "history_uid"
        private const val SAVED_HISTORY_NO_APP = "history_no_app"
        private const val SAVED_HISTORY_DAY = "history_day"
        private const val SAVED_HISTORY_TOOL = "history_tool"
        private const val SAVED_SENSOR = "sensor"
        private const val SAVED_SENSOR_ONLY = "sensor_only"
        private const val SAVED_SENSOR_DAY = "sensor_day"

        @Volatile
        private var trackersLoaded = false

        /** The companies of `data/owners`, from the same pack, for [TrackerMarks]; null where the pack holds none. */
        @Volatile
        internal var companies: Companies? = null
            private set

        /** The apps that are push services, by package ([PushApps]), as they were when this screen opened. */
        @Volatile
        internal var push: Map<String, PushApp> = emptyMap()
            private set

        /**
         * Hands the engine's library the network signatures of `exodus/trackers.tsv` in the data pack the audit
         * verifies, the current one, and reads the owners' tables (ADR 0020) and which apps are push services ([PushApps])
         * from the same pack, once each time this screen opens; no copy of the pack is kept. The network process only
         * reads the pack's files: it never deletes them, which the audit's process does for a pack that no longer applies
         * (review c1, engine, m5). Returns what the library read: how many trackers have a network signature, how many alternatives
         * it read and how many it refused; empty for none.
         */
        internal fun loadTables(context: Context): IntArray {
            val store = try {
                DataPackStore.read(context, NetworkPacks)
            } catch (e: RuntimeException) {
                return IntArray(0)
            }
            val text = { path: String -> store.text(path) }
            companies = try {
                val owners = Owners.parse(text(Owners.ENTITIES_PATH).orEmpty(), "", text(Owners.PUBLISHERS_PATH).orEmpty())
                Companies(owners, text(PUBLISHER_SOURCES).orEmpty(), LocalDate.now().toString(), text(ASNS).orEmpty())
            } catch (e: RuntimeException) {
                null
            }
            push = try {
                PushApps.read(context, ServiceNeeds.parse(text(ServiceNeeds.SERVICES_PATH).orEmpty(), "", text(ServiceNeeds.SIGNERS_PATH).orEmpty()))
            } catch (e: RuntimeException) {
                emptyMap()
            }
            val table = store.file(TRACKERS) ?: return IntArray(0)
            val list = String(table, Charsets.UTF_8)
            trackersById = TrackerMarks.byId(list)
            kindsById = Kinds.byId(list)
            val owned = listOf(Owners.ENTITIES_PATH, Owners.PUBLISHERS_PATH, PUBLISHER_SOURCES).map { text(it).orEmpty().toByteArray() }
            val byPlace = Kinds.byPlace(list, owned)
            // The lists' own numbers last: a day counted meanwhile is told by the older ones, and made anew, never the other way round.
            return Engine.nativeTrackers(table).also {
                listsNow = Kinds.lists(listOf(table) + owned)
                byPlaceNow = byPlace
                trackersLoaded = it.isNotEmpty()
            }
        }

        /** The company group of the app of [packages], by their signing, where the owners' table knows it (any thread but the main one). */
        internal fun groupOf(manager: PackageManager, packages: List<String>): String? {
            val table = companies ?: return null
            return table.groupOfApp(
                packages.map { name ->
                    name to try {
                        appSigning(manager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES))
                    } catch (e: PackageManager.NameNotFoundException) {
                        null
                    }
                },
            )
        }

        /** Each tracker of the same table by its εxodus id, for the marks the engine kept of a proxied flow (ADR 0052). */
        @Volatile
        private var trackersById: Map<Int, TrackerMarks.Match> = emptyMap()

        /** The kinds the same table states of each tracker (ADR 0061, decision 2). */
        @Volatile
        private var kindsById: Map<Int, Set<Kinds.Kind>> = emptyMap()

        /** Which tables were read last: the trackers' and those that tell a company's ([Kinds.lists]). */
        @Volatile
        private var listsNow = ""

        /** The same of each kind that is compared ([Kinds.byPlace]). */
        @Volatile
        private var byPlaceNow: List<Long> = emptyList()

        /**
         * The list by which destinations are told apart by kind ([Kinds]), or null while none was read: then nothing is said of
         * kinds, since every destination would look as if it were not on the list. It answers for any number of hosts.
         */
        internal fun trackerList(): Kinds.Trackers? {
            if (!trackersLoaded) return null
            val (byId, kinds, owners) = Triple(trackersById, kindsById, companies)
            return Kinds.Trackers(
                matching = { hosts -> hosts.chunked(TRACKERS_KEPT).fold(emptyMap()) { all, part -> all + matchTrackers(part) } },
                byId = byId::get,
                kindsOf = { kinds[it].orEmpty() },
                groupOf = { owners?.groupOfWebsite(it.website) },
                lists = listsNow,
                byPlace = byPlaceNow,
            )
        }

        /** The trackers the engine matched on a proxied flow's names before it left them out, by their ids ([LogRecord.Proxy.trackers]). */
        internal fun trackersOf(ids: List<Int>): List<TrackerMarks.Match> = ids.mapNotNull { trackersById[it] }

        /** The text the engine's library matches for a destination: its name, the DNS name and its address, at its port. */
        internal fun hostsOf(destination: Snapshot.Destination): List<String> =
            listOf(destination.name, destination.dnsName, destination.address.hostAddress.orEmpty())
                .filter { it.isNotEmpty() }.distinct().map { "$it\t${destination.port}" }

        /** The matches of each host (`host<TAB>port`), from the engine's library; none before the table loads. */
        internal fun matchTrackers(hosts: List<String>): Map<String, List<TrackerMarks.Match>> {
            if (hosts.isEmpty() || !trackersLoaded) return emptyMap()
            val asked = hosts.take(TRACKERS_KEPT)
            val lines = Engine.nativeTrackersOf(asked.joinToString("\n")).split('\n')
            return asked.withIndex().associate { (i, host) -> host to TrackerMarks.parse(lines.getOrNull(i).orEmpty(), host.substringBefore('\t')) }
        }

        private const val TRACKERS = "exodus/trackers.tsv"
        private const val PUBLISHER_SOURCES = "owners/publisher-sources.tsv"
        private const val ASNS = "owners/asns.tsv"

        /** The intent that opens "Now", for [packageName] alone if given. */
        fun intent(context: Context, packageName: String? = null): Intent =
            Intent().setClassName(context, CLASS_NAME).apply { packageName?.let { putExtra(EXTRA_PACKAGE, it) } }
    }
}
