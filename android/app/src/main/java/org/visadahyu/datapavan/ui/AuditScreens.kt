package org.visadahyu.datapavan.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppCollector
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AppTrackers
import org.visadahyu.datapavan.audit.AttestationTrust
import org.visadahyu.datapavan.audit.Capability
import org.visadahyu.datapavan.audit.DeviceCollector
import org.visadahyu.datapavan.audit.DeviceFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.Integrity
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.audit.FloorReason
import org.visadahyu.datapavan.audit.HealthAnswer
import org.visadahyu.datapavan.audit.InstallSource
import org.visadahyu.datapavan.audit.ItemState
import org.visadahyu.datapavan.audit.Journal
import org.visadahyu.datapavan.audit.JournalEntry
import org.visadahyu.datapavan.audit.JournalStore
import org.visadahyu.datapavan.audit.KeyFacts
import org.visadahyu.datapavan.audit.KnownCollectors
import org.visadahyu.datapavan.audit.ModelCheck
import org.visadahyu.datapavan.audit.Outcome
import org.visadahyu.datapavan.audit.OwnerNotes
import org.visadahyu.datapavan.audit.OpReads
import org.visadahyu.datapavan.audit.Owners
import org.visadahyu.datapavan.audit.PartitionBuild
import org.visadahyu.datapavan.audit.Plan
import org.visadahyu.datapavan.audit.PlanInput
import org.visadahyu.datapavan.audit.PlanItem
import org.visadahyu.datapavan.audit.PlanLevel
import org.visadahyu.datapavan.audit.Rules
import org.visadahyu.datapavan.audit.SafetyFloor
import org.visadahyu.datapavan.audit.Sdk
import org.visadahyu.datapavan.audit.SdkList
import org.visadahyu.datapavan.audit.ServiceNeeds
import org.visadahyu.datapavan.audit.ServiceState
import org.visadahyu.datapavan.audit.Severity
import org.visadahyu.datapavan.audit.SignatureVerdict
import org.visadahyu.datapavan.audit.SpecialAccess
import org.visadahyu.datapavan.audit.SystemKeys
import org.visadahyu.datapavan.audit.TrackerInfo
import org.visadahyu.datapavan.audit.TrackerScanner
import org.visadahyu.datapavan.audit.UnreadCounts
import org.visadahyu.datapavan.audit.UsageFacts
import org.visadahyu.datapavan.audit.UsageReader
import org.visadahyu.datapavan.audit.sameName
import org.visadahyu.datapavan.audit.shownValue
import org.visadahyu.datapavan.datapack.DataPackRules
import org.visadahyu.datapavan.core.NativePacks
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.text.inAppLanguage
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileQuestion
import org.visadahyu.datapavan.safety.Edition
import org.visadahyu.datapavan.safety.SayWrongLine
import org.visadahyu.datapavan.safety.SayWrongPage
import java.text.DateFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal typealias AppEntry = Pair<AppFacts, List<FindingKind>>

/** One complete audit of the phone. [trackers] is null until the tracker scan has finished. */
internal class AuditResult(
    val device: DeviceFacts,
    val deviceFindings: List<FindingKind>,
    val apps: List<AppEntry>,
    /** The date of the data pack in use. */
    val dataDate: String,
    /** Each app's signature judged against the list of official certificates (ADR 0018), by package. */
    val signatures: Map<String, SignatureVerdict>,
    val trackers: Map<String, AppTrackers>? = null,
    val trackerInfo: Map<Int, TrackerInfo> = emptyMap(),
    /** SDKs from `data/sdks` whose code each app contains (ADR 0019), by package. */
    val sdks: Map<String, List<Sdk>> = emptyMap(),
    /** Capabilities from `data/sdk-needs` that cannot work now, by package (ADR 0021). */
    val unavailable: Map<String, List<Capability>> = emptyMap(),
    /** The services those capabilities need, read when the scan finished, and when. */
    val services: ServiceStates? = null,
    /** Who runs the services of each app's SDKs, by package, where there is something to say (ADR 0020). */
    val owners: Map<String, OwnerNotes> = emptyMap(),
    /** What the phone's system key says about each app, by package (ADR 0023). */
    val keys: Map<String, KeyFacts> = emptyMap(),
    /** Why the remediation plan's safety floor leaves an app alone, by package (ADR 0026). */
    val floor: Map<String, FloorReason> = emptyMap(),
) {
    /**
     * The same audit with the scan's findings added. The scan matched εxodus trackers and the SDKs of
     * [sdkList] in one pass; they are told apart by id, and only SDK code the app contains counts.
     */
    fun withTrackers(
        found: Map<String, AppTrackers>, info: Map<Int, TrackerInfo>, sdkList: SdkList, needs: ServiceNeeds, services: ServiceStates, owners: Owners,
    ): AuditResult {
        val exodus = found.mapValues { (_, t) ->
            t.copy(embedded = t.embedded.filter { it < SdkList.FIRST_ID }, referencedOnly = t.referencedOnly.filter { it < SdkList.FIRST_ID })
        }
        val sdks = found.mapValues { (_, t) -> t.embedded.mapNotNull(sdkList::byId) }.filterValues { it.isNotEmpty() }
        val unavailable = found.mapValues { (_, t) ->
            t.embedded.mapNotNull(needs::byId).filter { needs.unavailable(it, services.states) }
        }.filterValues { it.isNotEmpty() }
        val notes = apps.mapNotNull { (app, _) ->
            val operators = found[app.packageName]?.embedded.orEmpty().mapNotNull(owners::byId)
            owners.notes(owners.publisher(app.packageName, app.signing), operators, dataDate)
                .takeIf { it.sameGroup.isNotEmpty() || it.shutDown.isNotEmpty() }?.let { app.packageName to it }
        }.toMap()
        val installed = Rules.installedBy(apps.map { it.first })
        val judged = apps.map { (app, _) ->
            val categories = sdks[app.packageName].orEmpty().map { it.category }.toSet()
            app to Rules.forApp(
                app, exodus[app.packageName], signatures[app.packageName], categories, keys[app.packageName], installed[app.packageName].orEmpty(),
            )
        }.sortedWith(Rules.byUrgency)
        return AuditResult(device, deviceFindings, judged, dataDate, signatures, exodus, info, sdks, unavailable, services, notes, keys, floor)
    }
}

/** The state of each system service (ADR 0021), as read at [checkedAt], with the services' names. */
internal class ServiceStates(val states: Map<String, ServiceState>, val names: Map<String, String>, val checkedAt: Long)

/**
 * Device and app checks run in parallel; the hardware key attestation alone can take a moment.
 * Only the apps with findings get their labels here, so the overview appears quickly.
 */
private suspend fun runAudit(context: Context): AuditResult = coroutineScope {
    val device = async(Dispatchers.IO) { DeviceCollector(context).collect() }
    val collector = AppCollector(context)
    val data = DataPackStore.get(context, NativePacks)
    val signers = AppSigners.parse(data.text(AppSigners.APPS_PATH).orEmpty(), data.text(AppSigners.SIGNERS_PATH).orEmpty())
    val fresh = !DataPackRules.isStale(data.active.date, LocalDate.now())
    val collected = collector.collect()
    // A debug build is this app's own test build: its debug key says nothing about a fake, and the
    // self-check calls it a test build (ADR 0024). A release build is judged like any other app.
    val testBuild = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    val signatures = collected
        .filterNot { testBuild && it.packageName == context.packageName }
        .mapNotNull { app -> signers.judge(app.packageName, app.signing, fresh)?.let { app.packageName to it } }
        .toMap()
    // The key that signs the package `android` is the phone's system key (ADR 0023).
    val systemKeys = SystemKeys.parse(data.text(SystemKeys.PATH).orEmpty())
    val platform = collected.firstOrNull { it.packageName == PLATFORM_PACKAGE }?.signing
    val keys = collected.associate { it.packageName to systemKeys.facts(it, platform, Build.MANUFACTURER.orEmpty()) }
    // The apps the phone records each app as the installer of, for install unknown apps where Android refuses to show it
    // (ADR 0059, point 5).
    val installed = Rules.installedBy(collected)
    val judged = collected.map {
        it to Rules.forApp(it, signature = signatures[it.packageName], keys = keys[it.packageName], installed = installed[it.packageName].orEmpty())
    }
    val labelled = collector.withLabels(judged.filter { (_, f) -> f.isNotEmpty() }.map { it.first }).associateBy { it.packageName }
    val apps = judged.map { (app, findings) -> (labelled[app.packageName] ?: app) to findings }.sortedWith(Rules.byUrgency)
    val now = Calendar.getInstance().let { it.get(Calendar.YEAR) * 100 + it.get(Calendar.MONTH) + 1 }
    // The safety floor: what the phone itself shows it needs, then the deny-list by function (ADR 0026).
    val denyList = SafetyFloor.parse(data.text(SafetyFloor.PATH).orEmpty())
    val computed = collector.protectedApps(collected)
    val floor = collected.mapNotNull { app ->
        (computed[app.packageName] ?: denyList.reason(app.packageName, Build.MANUFACTURER.orEmpty()))?.let { app.packageName to it }
    }.toMap()
    // What Android on this phone refused to show of the apps' access, counted for the phone's item (ADR 0059, point 4).
    val findings = Rules.forDevice(device.await(), now, systemKeys.untrusted(platform), UnreadCounts.of(collected))
    AuditResult(device.await(), findings, apps, data.active.date, signatures, keys = keys, floor = floor)
}

private const val PLATFORM_PACKAGE = "android"

/** The remediation plan's input from one audit and, when granted, usage access (ADR 0026). */
private fun planInput(audit: AuditResult, usage: UsageState, ownPackage: String) = PlanInput(
    audit.deviceFindings, audit.apps, (usage as? UsageState.Ready)?.facts, audit.trackers, audit.trackerInfo, audit.floor, ownPackage,
)

/** What a plan item, or a journal entry, concerned when the audit ran. */
private fun AuditResult.stateOf(packageName: String?): ItemState =
    if (packageName == null) ItemState.of(device) else ItemState.of(apps.firstOrNull { it.first.packageName == packageName }?.first)

private fun AuditResult.stateOf(item: PlanItem): ItemState = stateOf(item.app?.packageName)

private fun AuditResult.stateOf(entry: JournalEntry): ItemState = stateOf(entry.packageName)

/** Whether something the user changed through the plan has come back, judged on each item's latest entry. */
private fun AuditResult.cameBack(journal: Journal): Boolean =
    journal.entries.groupBy { it.key }.values.map { list -> list.maxBy { it.at } }.filter { it.outcome == Outcome.CHANGED }
        .any { entry -> entry.changes.any { Journal.cameBack(it, entry.after, stateOf(entry)) } }

/** Second pass: the labels of all remaining apps, for the full list. */
private suspend fun AuditResult.withAllLabels(context: Context): AuditResult {
    val missing = apps.filter { it.first.label == null }.map { it.first }
    val labelled = AppCollector(context).withLabels(missing).associateBy { it.packageName }
    val all = apps.map { (app, findings) -> (labelled[app.packageName] ?: app) to findings }.sortedWith(Rules.byUrgency)
    return AuditResult(device, deviceFindings, all, dataDate, signatures, trackers, trackerInfo, sdks, unavailable, services, owners, keys, floor)
}

/**
 * Root of the v0.1 UI (ADR 0027): four destinations in a navigation bar, each app's page, the plan,
 * the reviews and checks, and the settings with their pages. [theme] and [onTheme] are the settings'
 * appearance, which the activity applies.
 *
 * Basic's own question first (ADR 0047, decision 1; W9, part 3): in both Basic flavours, while the switch was never
 * answered, the question is composed in place of everything else and no audit starts, so that no scan file is written
 * for a user about to answer Yes. Read off the main thread; Back leaves the app with it unanswered, and it comes again at
 * the next open. Nothing reads the location, the SIM or the language for it. Advanced asks it in its onboarding.
 *
 * Under the profile the audit's saved screen state lives under this memory's session ([SessionMemory.session]), so that
 * state Android restores after the main process ended, or after a clear the screen-off receiver missed, is dropped and
 * the audit runs again (the audit's major 4): no page of an app looked at before comes back.
 */
@Composable
internal fun DatapavanApp(
    engineVersion: String,
    usageUntil: Long? = null,
    usageDays: Int? = null,
    theme: ThemeMode = ThemeMode.SYSTEM,
    onTheme: (ThemeMode) -> Unit = {},
    launch: LaunchTarget? = null,
    onLaunched: () -> Unit = {},
    testScreen: String? = null,
) {
    val context = LocalContext.current.applicationContext
    val first by produceState<FirstRun?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            val asks = org.visadahyu.datapavan.audit.AuditProcess.asks(context)
            FirstRun(asks, keeps = asks && org.visadahyu.datapavan.audit.AuditProcess.keepsAnything(context))
        }
    }
    var answered by rememberSaveable { mutableStateOf(false) }
    // Debug builds only (MainActivity.EXTRA_TEST_SCREEN): the question on its own, whatever the switch holds, for
    // scripts/talkback-walk.sh and scripts/screenshots.sh; answering it there stores the answer as it does at a first run.
    if (testScreen == "question" && !answered) {
        BasicQuestion(keeps = false) { answered = true }
        return
    }
    val run = first
    if (run == null) {
        Scaffold(modifier = Modifier.fillMaxSize()) { insets -> Loading(insets) }
        return
    }
    if (run.asks && !answered) {
        BasicQuestion(keeps = run.keeps) { answered = true }
        return
    }
    remember { Profile.on(context) }
    val profile by Profile.state.collectAsState()
    val generation by org.visadahyu.datapavan.audit.SessionMemory.generation.collectAsState()
    key(if (profile) org.visadahyu.datapavan.audit.SessionMemory.session(generation) else NO_SESSION) {
        AuditApp(engineVersion, usageUntil, usageDays, theme, onTheme, launch, onLaunched, testScreen)
    }
}

/** What the first open of the app asks (W9, part 3): whether Basic's question comes first, and whether a store would go. */
private data class FirstRun(val asks: Boolean, val keeps: Boolean)

/** The key of the audit's saved state without the profile: one for every process, as before W9. */
private const val NO_SESSION = "kept"

/**
 * Basic's question, alone on the screen (W9, part 3): part 2's [ProfileQuestion] with Basic's limits; after "I'm not
 * sure", part 1's screen of what it costs; then [onDone]. Where 0.1.x kept a journal, a review or a scan ([keeps]), an
 * answer that turns the switch on first says what it deletes.
 */
@Composable
private fun BasicQuestion(keeps: Boolean, onDone: () -> Unit) {
    Scaffold(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { insets ->
        Column(
            modifier = Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(24.dp).testTag("profile-question"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Basic's at a first run; the edition's own where a debug build's walk opens it in Advanced.
            ProfileQuestion(advanced = Profile.advanced(LocalContext.current), onDone = { onDone() }, keeps = keeps)
        }
    }
}

@Composable
private fun AuditApp(
    engineVersion: String,
    usageUntil: Long?,
    usageDays: Int?,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    launch: LaunchTarget?,
    onLaunched: () -> Unit,
    testScreen: String?,
) {
    val context = LocalContext.current.applicationContext
    // The scan reports progress from background threads; a StateFlow carries it safely to the UI.
    val scanProgressFlow = remember { MutableStateFlow<Pair<Int, Int>?>(null) }
    val scanProgress by scanProgressFlow.collectAsState()
    // Raised after a data pack is imported, which runs the audit again with the new data.
    var dataVersion by remember { mutableIntStateOf(0) }
    val result by produceState<AuditResult?>(initialValue = null, dataVersion) {
        val first = withContext(Dispatchers.Default) { runAudit(context) }
        value = first
        val labelled = withContext(Dispatchers.Default) { first.withAllLabels(context) }
        value = labelled
        val scanner = TrackerScanner(context)
        scanProgressFlow.value = 0 to labelled.apps.size
        val found = withContext(Dispatchers.Default) {
            scanner.scan(labelled.apps.map { it.first }) { done, total -> scanProgressFlow.value = done to total }
        }
        // Read right after the scan, so that each label says when its service was checked.
        val states = withContext(Dispatchers.Default) {
            ServiceStates(scanner.needs.read(context), scanner.needs.services.mapValues { it.value.name }, System.currentTimeMillis())
        }
        value = labelled.withTrackers(found, scanner.trackers, scanner.sdkList, scanner.needs, states, scanner.owners)
        scanProgressFlow.value = null
    }
    // The app being checked (ADR 0025); while a check runs, nothing else may query Android's counts.
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    // Usage access is granted in Settings, so it is read again whenever the user comes back (ADR 0022).
    var usageVersion by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        if (checking == null) usageVersion++
        onPauseOrDispose { }
    }
    val usage by produceState<UsageState>(initialValue = UsageState.Reading, usageVersion) {
        val periods = (listOfNotNull(usageDays) + UsageFacts.PERIODS).distinct()
        value = withContext(Dispatchers.IO) { UsageReader(context).read(usageUntil ?: System.currentTimeMillis(), periods) }
            ?.let(UsageState::Ready) ?: UsageState.NoAccess
    }
    var days by rememberSaveable { mutableIntStateOf(usageDays ?: UsageFacts.PERIODS.first()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var identityOpen by rememberSaveable { mutableStateOf(false) }
    var numberOpen by rememberSaveable { mutableStateOf(false) }
    // The check from a second phone: which of the two this one is.
    var second by rememberSaveable { mutableStateOf<SecondRole?>(null) }
    val check = secondPhoneModel()
    GivesCameraBack(second)
    // The page on Android's record, opened from an app's page, to which it leads back.
    var recordOpen by rememberSaveable { mutableStateOf(false) }
    // The page "If Datapavan is wrong", over whichever page its line was tapped on, whose place and state wait beneath it: back from it, a session of
    // the plan goes on at its card.
    var wrongOpen by rememberSaveable { mutableStateOf(false) }
    val onWrong = { wrongOpen = true }
    // Asked by a page as it goes: whether that page took its place, so that it is waited for.
    val isCovered = { wrongOpen }
    val beneath = rememberSaveableStateHolder()
    var tab by rememberSaveable { mutableStateOf(Destination.SUMMARY) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val held = remember(selected, settingsPage) { Held() }
    var planning by rememberSaveable { mutableStateOf(false) }
    var journaling by rememberSaveable { mutableStateOf(false) }
    // The remediation plan's journal (ADR 0026), small enough to read and write in one go.
    val journalStore = remember { JournalStore(context) }
    // Under ADR 0047's profile the journal lives in memory alone, which the screen-off clears: the copy here goes too.
    val memory by org.visadahyu.datapavan.audit.SessionMemory.generation.collectAsState()
    var journal by remember(memory) { mutableStateOf(journalStore.load()) }
    val saveJournal: (Journal) -> Unit = {
        journal = it
        journalStore.save(it)
    }
    // A launcher shortcut opens its screen in place of whatever was open; back then leads to the
    // summary, as from the plan's own entry. The plan shows once the audit has loaded.
    LaunchedEffect(launch) {
        val target = launch ?: return@LaunchedEffect
        if (checking != null) usageVersion++
        checking = null
        selected = null
        reviewing = false
        identityOpen = false
        numberOpen = false
        second = null
        journaling = false
        recordOpen = false
        // What waited beneath it is left, as any page that a shortcut leaves; and a check too, which no page of its own ends there.
        if (wrongOpen) {
            beneath.removeState(BENEATH)
            check.end()
        }
        wrongOpen = false
        settingsOpen = false
        settingsPage = null
        planning = target == LaunchTarget.PLAN
        tab = when (target) {
            LaunchTarget.PLAN -> Destination.SUMMARY
            LaunchTarget.APPS -> Destination.APPS
            LaunchTarget.NETWORK -> Destination.NETWORK
        }
        onLaunched()
    }
    val audit = result
    // Debug builds only (MainActivity.EXTRA_TEST_SCREEN): the screen scripts/talkback-walk.sh asks for, once the audit
    // has loaded, as if the user had gone there.
    LaunchedEffect(testScreen, audit != null) {
        val screen = testScreen ?: return@LaunchedEffect
        if (audit == null) return@LaunchedEffect
        val argument = screen.substringAfter(':', "")
        when (screen.substringBefore(':')) {
            "settings" -> {
                settingsOpen = true
                settingsPage = SettingsPage.entries.firstOrNull { it.name.equals(argument, ignoreCase = true) }
            }
            "review" -> reviewing = true
            "identity" -> identityOpen = true
            "number" -> numberOpen = true
            "second" -> second = SecondRole.entries.firstOrNull { it.name.equals(argument, ignoreCase = true) }
            "journal" -> journaling = true
            "wrong" -> wrongOpen = true
            "record" -> recordOpen = true
            "app" -> selected = argument
            "check" -> checking = argument
        }
    }
    val entry = audit?.apps?.firstOrNull { it.first.packageName == selected }
    val checked = audit?.apps?.firstOrNull { it.first.packageName == checking }?.first
    val topLevel = audit != null && checked == null && entry == null && !recordOpen && !reviewing && !identityOpen && !numberOpen && second == null && !planning && !journaling &&
        !settingsOpen && settingsPage == null

    // The page "If Datapavan is wrong" takes the place of the whole screen, the navigation bar too, and not of a page within its Scaffold. A Scaffold
    // that stays gives its body the room of its last measure: back from the page, a list was measured once without the bar, cut at its end to what fits
    // then, and stood the bar's height too high once the bar was there, its line beneath it (CI run 52332129635).
    if (wrongOpen) {
        val back: () -> Unit = { wrongOpen = false }
        BackHandler(onBack = back)
        Scaffold(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { insets ->
            Pane(stringResource(org.visadahyu.datapavan.shared.R.string.say_wrong_title)) {
                SayWrongPage(
                    when {
                        BuildConfig.ADVANCED -> Edition.ADVANCED
                        BuildConfig.PLAY -> Edition.PLAY
                        else -> Edition.BASIC
                    },
                    list = { DataPackStore.get(context, NativePacks).active.sequence },
                    onBack = back, modifier = Modifier.padding(insets),
                )
            }
        }
        return
    }
    beneath.SaveableStateProvider(BENEATH) { Scaffold(
        // Stable names for the emulator scripts, which cannot read labels in every language.
        modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
        bottomBar = { if (topLevel) NavigationBar(tab) { tab = it } },
    ) { insets ->
        when {
            // Before the audit is there: Android may have closed the app while the camera had the screen, and the photo comes back to this page.
            second != null -> second?.let { SecondPhonePage(it, insets, onLeave = { second = null }, onWrong = onWrong, isCovered = isCovered) }
            audit == null -> Loading(insets)
            checked != null -> {
                val close: () -> Unit = {
                    checking = null
                    usageVersion++
                }
                BackHandler(onBack = close)
                Pane(stringResource(R.string.check_title, isolate(checked.label ?: checked.packageName))) {
                    GuidedCheckScreen(
                        checked,
                        carriesOthers = checked.packageName in audit.signatures,
                        sharedUid = audit.apps.any { it.first.uid == checked.uid && it.first.packageName != checked.packageName },
                        insets = insets,
                        onBack = close,
                    )
                }
            }
            recordOpen && !BuildConfig.PLAY -> {
                val back: () -> Unit = { recordOpen = false }
                BackHandler(onBack = back)
                Pane(stringResource(R.string.record_page_title)) { RecordScreen(insets, back) }
            }
            entry != null -> {
                BackHandler { selected = null }
                val app = entry.first
                val sharedWith = audit.apps.map { it.first }.filter { it.uid == app.uid && it.packageName != app.packageName }
                    .map { it.label ?: it.packageName }
                val inPlan = Plan.items(planInput(audit, usage, context.packageName), PlanLevel.STRICT).items.any { it.app?.packageName == app.packageName }
                Pane(app.label ?: app.packageName) {
                    AppDetail(
                        entry, audit.trackers?.get(app.packageName), audit.trackerInfo, audit.signatures[app.packageName],
                        audit.sdks[app.packageName].orEmpty(), audit.unavailable[app.packageName].orEmpty(),
                        audit.services, audit.owners[app.packageName], audit.keys[app.packageName],
                        labels = { name -> audit.apps.firstOrNull { it.first.packageName == name }?.first?.label },
                        installed = audit.apps.map { it.first }.filter { it.installer == app.packageName && it.packageName != app.packageName }
                            .map { it.label ?: it.packageName },
                        insets = insets, onBack = { selected = null },
                        plain = {
                            PlainCard(app, audit.trackers?.get(app.packageName), audit.trackerInfo, usage, onPlan = if (inPlan) ({ selected = null; planning = true }) else null)
                        },
                        usage = {
                            AppUsageSection(
                                app, usage, days, sharedWith, app.isVpnApp || app.packageName in audit.signatures,
                                onDays = { days = it }, onCheck = { checking = app.packageName },
                            )
                        },
                        lastUse = {
                            if (!BuildConfig.PLAY) LastUseSection(app, sharedWith, held, onHow = { recordOpen = true })
                            // Datapavan Basic, Google Play's too, on the page of Advanced, by its key and not its name alone.
                            if (!BuildConfig.ADVANCED && app.packageName == ADVANCED_PACKAGE && audit.signatures[app.packageName] is SignatureVerdict.Genuine) AdvancedRecordLine(app.packageName)
                        },
                        onWrong = onWrong,
                    )
                }
            }
            identityOpen -> {
                BackHandler { identityOpen = false }
                Pane(stringResource(R.string.identity_title)) { IdentityScreen(insets, onBack = { identityOpen = false }) }
            }
            numberOpen -> {
                BackHandler { numberOpen = false }
                Pane(stringResource(R.string.number_title)) { NumberScreen(insets, onBack = { numberOpen = false }) }
            }
            reviewing -> {
                BackHandler { reviewing = false }
                Pane(stringResource(R.string.strict_title)) { StrictReview(audit.apps.map { it.first }, insets, onBack = { reviewing = false }) }
            }
            planning -> {
                // Done runs the audit again, so that the overview shows what changed.
                val done: () -> Unit = {
                    planning = false
                    dataVersion++
                }
                BackHandler { planning = false }
                Pane(stringResource(R.string.plan_title)) {
                    PlanScreen(
                        planInput(audit, usage, context.packageName), usage == UsageState.NoAccess, journal, audit::stateOf, insets,
                        onJournal = saveJournal, onBack = { planning = false }, onDone = done, onWrong = onWrong,
                    )
                }
            }
            journaling -> {
                BackHandler { journaling = false }
                Pane(stringResource(R.string.journal_title)) {
                    JournalScreen(
                        journal, audit.apps.associate { (app, _) -> app.packageName to (app.label ?: app.packageName) }, audit::stateOf,
                        app = { entry -> audit.apps.firstOrNull { it.first.packageName == entry.packageName }?.first },
                        refusedHere = OpReads.refusedHere(audit.apps.map { it.first }),
                        insets = insets,
                        onBack = { journaling = false },
                        onDelete = {
                            journalStore.delete()
                            journal = Journal()
                        },
                    )
                }
            }
            settingsPage != null -> {
                val back: () -> Unit = { settingsPage = null }
                BackHandler(onBack = back)
                val pageTitle = when (settingsPage) {
                    SettingsPage.DATA_SOURCES -> R.string.data_sources_title
                    SettingsPage.RECORD -> R.string.record_page_title
                    SettingsPage.OWN_COPY -> R.string.own_title
                    SettingsPage.PRIVACY -> R.string.privacy_title
                    SettingsPage.LICENCES -> R.string.licences_title
                    SettingsPage.ABOUT, null -> R.string.about_title
                }
                Pane(stringResource(pageTitle)) {
                    when (settingsPage) {
                        SettingsPage.DATA_SOURCES -> DataSources(insets, onBack = back, onImported = { dataVersion++ })
                        SettingsPage.RECORD -> if (!BuildConfig.PLAY) RecordScreen(insets, back)
                        SettingsPage.OWN_COPY -> {
                            val own = audit.apps.firstOrNull { it.first.packageName == context.packageName }?.first
                            OwnCopyScreen(own?.signing, audit.signatures[context.packageName], insets, held, onBack = back, onWrong = onWrong)
                        }
                        SettingsPage.PRIVACY -> TextPage(R.string.privacy_title, privacyParagraphs(), insets, back)
                        SettingsPage.LICENCES -> LicencesScreen(insets, back)
                        SettingsPage.ABOUT, null -> AboutPage(engineVersion, insets, back)
                    }
                }
            }
            settingsOpen -> {
                BackHandler { settingsOpen = false }
                Pane(stringResource(R.string.settings_title)) {
                    SettingsScreen(theme, insets, onTheme, onPage = { settingsPage = it }, onSecond = { second = it }, onBack = { settingsOpen = false })
                }
            }
            else -> Destinations(
                tab, audit, scanProgress, usage, insets,
                onTab = { tab = it }, onOpen = { selected = it }, onReview = { reviewing = true }, onIdentity = { identityOpen = true },
                onNumber = { numberOpen = true }, onSecond = { second = it },
                onData = { settingsPage = SettingsPage.DATA_SOURCES }, onAbout = { settingsPage = SettingsPage.ABOUT },
                onSettings = { settingsOpen = true }, onWrong = onWrong,
                network = { UsageOverview(usage, days, audit.apps.map { it.first }, onDays = { days = it }, onOpen = { selected = it }) },
                plan = {
                    val input = planInput(audit, usage, context.packageName)
                    val level = journal.sessions.lastOrNull()?.level ?: PlanLevel.LIGHT
                    val first = remember(input, journal) { Plan.session(Plan.items(input, level).items, journal.kept(), audit::stateOf).firstOrNull() }
                    PlanEntry(
                        first, journal.healthCheckDue(System.currentTimeMillis()), audit.cameBack(journal), journal.entries.isNotEmpty(),
                        onStart = { planning = true },
                        onJournal = { journaling = true },
                        onAnswer = { answer ->
                            val due = journal.healthCheckDue(System.currentTimeMillis()) ?: return@PlanEntry
                            saveJournal(journal.answered(due.start, answer))
                            if (answer == HealthAnswer.SOMETHING_WRONG) journaling = true
                        },
                    )
                },
            )
        }
    } }
}

/**
 * A screen the audit shows in place of another, named for screen readers, which say its name when it opens (WCAG 2.4.2,
 * the accessibility unit's part 2); the screens' own titles are headings for moving within them.
 */
@Composable
internal fun Pane(title: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) { content() }
}

@Composable
private fun Loading(insets: PaddingValues) {
    Column(
        modifier = Modifier.fillMaxSize().padding(insets).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.audit_loading), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Where an app came from, in one line (audit/StoreRecord.kt); names and package names are isolated. */
@Composable
internal fun installLine(source: InstallSource): String = when (source) {
    InstallSource.Preinstalled -> stringResource(R.string.detail_system_app)
    is InstallSource.PreinstalledUpdated -> stringResource(R.string.detail_system_update, installLine(source.update))
    is InstallSource.FromStore -> stringResource(R.string.detail_installed_from, isolateLtr(source.store))
    InstallSource.ByDebugging -> stringResource(R.string.detail_by_debugging)
    is InstallSource.OnRecord ->
        stringResource(R.string.detail_on_record, source.store?.let(::isolateLtr) ?: installerNamed(source.packageName, source.label))
    is InstallSource.ByApp -> source.label?.let { stringResource(R.string.detail_installed_by_app, isolate(it), isolateLtr(source.packageName)) }
        ?: stringResource(R.string.detail_installer, isolateLtr(source.packageName))
    InstallSource.Unknown -> stringResource(R.string.detail_installer_unknown)
}

/** The items of a list joined as the user's language writes them, for example with "،" in Persian. */
@Composable
internal fun List<String>.joinedForUser(): String = joinToString(stringResource(R.string.list_separator))

@Composable
internal fun SectionTitle(@StringRes title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
internal fun IntegrityLine(device: DeviceFacts) {
    Column(Modifier.padding(vertical = 4.dp)) {
        for ((text, argument) in integrityLines(device, LocalDate.now())) {
            val line = if (argument == null) stringResource(text) else stringResource(text, isolateLtr(argument))
            Text(line, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Past this age, the revocation list that confirms the check is called old, and a newer data pack asked for. */
internal const val REVOCATION_LIST_DAYS = 90L

/**
 * What the hardware check's lines say on the phone's page, on [today]: each a string and its argument, if it has
 * one. A value is shown as the hardware's only when Google's root confirms a hardware attestation; otherwise as the
 * system's word, and not at all when the attestation is forged or anyone could have made it.
 */
internal fun integrityLines(device: DeviceFacts, today: LocalDate): List<Pair<Int, String?>> {
    val integrity = device.integrity ?: return when (device.integrityFailure) {
        IntegrityFailure.FAILED -> listOf(R.string.device_integrity_failed to null)
        IntegrityFailure.KEYS_UNAVAILABLE -> listOf(R.string.device_integrity_waiting to null)
        IntegrityFailure.UPDATE_REQUIRED -> listOf(R.string.device_integrity_update to null)
        IntegrityFailure.KEYS_REFUSED -> listOf(R.string.device_integrity_refused to null)
        null -> emptyList()
    }
    val hardware = integrity.securityLevel > 0
    val anyone = integrity.trust == AttestationTrust.SOFTWARE_ROOT || integrity.trust == AttestationTrust.TEST_ROOT
    if (integrity.trust == AttestationTrust.FORGED || (hardware && anyone)) {
        return emptyList()
    }
    val confirmed = hardware && integrity.trust == AttestationTrust.GOOGLE_ROOT
    val lines = mutableListOf<Pair<Int, String?>>()
    if (confirmed && integrity.deviceLocked == true && integrity.verifiedBoot == 0) {
        lines += R.string.device_integrity_ok to null
    }
    integrity.osPatchLevel?.let {
        lines += (if (confirmed) R.string.device_patch else R.string.device_patch_system) to yearMonth(it)
    }
    // The vendor's patch level, where the hardware states it and it lags behind the system's.
    integrity.vendorPatchLevel?.takeIf { confirmed && (integrity.osPatchLevel == null || it < integrity.osPatchLevel) }
        ?.let { lines += R.string.device_vendor_patch to yearMonth(it) }
    // The key that verified a system of the owner's own, to compare with the one its project publishes; only where
    // the hardware states it, since a forger could show any key.
    integrity.verifiedBootKey?.takeIf { confirmed && integrity.verifiedBoot == 1 }
        ?.let { lines += R.string.device_boot_key to it }
    if (confirmed) lines += identityLines(device, integrity)
    // Every value above was confirmed against the revocation list as of its date, so its line stands under them all.
    if (confirmed && lines.isNotEmpty()) lines += revocationListLine(integrity.revocationListDate, integrity.osPatchLevel, today)
    return lines
}

/** A patch level (`YYYYMM`) as it is shown, such as 2026-12. */
internal fun yearMonth(level: Int): String = String.format(Locale.ROOT, "%04d-%02d", level / 100, level % 100)

/**
 * The line on the revocation list of [date] that a hardware's answer was held against, on [today]: a key revoked since then
 * would pass, and a list of unknown date cannot be called fresh. This phone's date is set by its system, so a clock set back
 * could make an old list look fresh; a system whose patch level Google's key confirms ([osPatchLevel], this phone's or that of a
 * phone it checks) cannot run long before that month, so the list's age is counted at the least from the first day of the month
 * before it, since makers ship a month's patch up to a few weeks early (ADR 0040).
 */
internal fun revocationListLine(date: LocalDate?, osPatchLevel: Int?, today: LocalDate): Pair<Int, String?> {
    val patched = osPatchLevel?.takeIf { it % 100 in 1..12 }?.let { LocalDate.of(it / 100, it % 100, 1).minusMonths(1) }
    val now = if (patched != null && patched.isAfter(today)) patched else today
    return when {
        date == null -> R.string.device_revocation_list_undated to null
        ChronoUnit.DAYS.between(date, now) > REVOCATION_LIST_DAYS -> R.string.device_revocation_list_old to date.toString()
        else -> R.string.device_revocation_list to date.toString()
    }
}

/**
 * The identity unit's lines (ADR 0056), where Google's root confirms a hardware answer: what the secure hardware says
 * of the maker and model; and, where it confirms a locked, verified boot ([Rules.bootOpen] false), the system's names
 * and security patch where they differ from the hardware's, shown and not judged, since there a difference is the
 * maker's own. Where the boot is open, the findings' cards say it.
 */
private fun identityLines(device: DeviceFacts, integrity: Integrity): List<Pair<Int, String?>> = buildList {
    val open = Rules.bootOpen(integrity)
    when (val model = device.model) {
        is ModelCheck.Confirmed -> {
            add(R.string.device_model_confirmed to "${shownValue(model.manufacturer)} ${shownValue(model.model)}")
            val alike = sameName(model.manufacturer, device.systemManufacturer) && sameName(model.model, device.systemModel)
            if (!open && !alike) add(R.string.device_model_system_names to "${shownValue(device.systemManufacturer)} ${shownValue(device.systemModel)}")
        }
        ModelCheck.NotConfirmed -> add(R.string.device_model_not_confirmed to null)
        ModelCheck.Unavailable -> add(R.string.device_model_unavailable to null)
        ModelCheck.NotRun -> Unit
    }
    val stated = device.securityPatch
    if (!open && stated != null && integrity.osPatchLevel != null && stated != integrity.osPatchLevel) {
        add(R.string.device_patch_system_states to String.format(Locale.ROOT, "%04d-%02d", stated / 100, stated % 100))
    }
}

/** One app of the list; [installedBy] is the line of the filter that shows who installed each (ADR 0050, decision 1). */
@Composable
internal fun AppRow(app: AppFacts, findings: List<FindingKind>, installedBy: String? = null, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().testTag("app-row").clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            TextAsIs(app.label ?: app.packageName, style = MaterialTheme.typography.titleMedium)
            Text(isolateLtr(app.packageName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            installedBy?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            findings.firstOrNull()?.let { first ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SeverityDot(first.severity)
                    Spacer(Modifier.size(8.dp))
                    val more = findings.size - 1
                    Text(
                        if (more > 0) stringResource(R.string.finding_and_more, stringResource(title(first)), more) else stringResource(title(first)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * One app's page (ADR 0027, point 2): the plain-language card, then sections that open and close, the
 * findings open. [plain] is the card, [usage] the network section with the guided check. [installed] are the names of
 * the apps the phone records this app as the installer of, [labels] an installed app's name by its package.
 */
@Composable
private fun AppDetail(entry: AppEntry, trackers: AppTrackers?, trackerInfo: Map<Int, TrackerInfo>, signature: SignatureVerdict?,
    sdks: List<Sdk>, unavailable: List<Capability>, services: ServiceStates?, owners: OwnerNotes?, keys: KeyFacts?, labels: (String) -> String?,
    installed: List<String>, insets: PaddingValues, onBack: () -> Unit, plain: @Composable () -> Unit, usage: @Composable () -> Unit, lastUse: @Composable () -> Unit,
    onWrong: () -> Unit) {
    val (app, findings) = entry
    val context = LocalContext.current
    val collector = remember { AppCollector(context) }
    val date = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    var open by rememberSaveable { mutableStateOf(listOf(DetailGroup.FINDINGS.name)) }
    val toggle: (DetailGroup) -> Unit = { group -> open = if (group.name in open) open - group.name else open + group.name }
    val showKeys = keys != null && (keys.systemKey || keys.runsAsSystem || keys.untrusted != null)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            TextAsIs(app.label ?: app.packageName, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(isolateLtr(app.packageName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(installLine(InstallSource.of(app, labels)), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(if (app.enabled) R.string.detail_state_enabled else R.string.detail_state_disabled), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.detail_dates, date.format(Date(app.firstInstall)), date.format(Date(app.lastUpdate))),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // Before everything that a finding or a button of this page advises: who put such an app on the phone can notice a change.
        if (Rules.holdsControl(app)) item { Text(stringResource(R.string.plan_care_control), style = MaterialTheme.typography.bodyMedium) }
        item { plain() }
        item { GroupHeader(DetailGroup.FINDINGS, DetailGroup.FINDINGS.name in open, toggle) }
        if (DetailGroup.FINDINGS.name in open) {
            if (findings.isEmpty()) item { Text(stringResource(R.string.detail_no_findings), style = MaterialTheme.typography.bodyMedium) }
            items(findings) { kind ->
                // An app the phone records as the installer of others names them (ADR 0059, point 5).
                val named = if (kind == FindingKind.INSTALLED_APPS) installedNames(installed) else KnownCollectors.companyOf(app.packageName)
                // What the phone's own software installed: by which app and when, and Android's page to uninstall it (ADR 0050).
                val byPhone = kind == FindingKind.INSTALLED_BY_PHONE || kind == FindingKind.INSTALLED_BY_WORK_SETUP
                val words = if (byPhone || kind == FindingKind.PHONE_ON_RECORD) phoneInstallWords(app) else null
                // Whose record names an installer that did not run the install, or a store that nothing confirms.
                val record = storeRecordWords(kind, app, Build.VERSION.SDK_INT)
                val care = rememberCareStep(app, kind.name)
                FindingCard(
                    kind, company = named,
                    action = if (byPhone) {
                        stringResource(R.string.open_app_settings) to care::tapped
                    } else {
                        null
                    },
                    ownText = words?.let { phoneInstallText(it, labels) } ?: record?.let { storeRecordText(it, app, labels) },
                    more = { CareWords(care) },
                )
            }
            if (FindingKind.PREINSTALLED_COLLECTOR in findings) item { DisableGuide(app.packageName) }
        }
        item { GroupHeader(DetailGroup.ACCESS, DetailGroup.ACCESS.name in open, toggle) }
        if (DetailGroup.ACCESS.name in open) {
            item {
                SectionTitle(R.string.detail_special)
                // What Android showed, one kind a line, "None" only where nothing is unread either; then each kind Android
                // on this phone refused to show, with its page (ADR 0059, points 2 and 3).
                val special = specialLine(app)
                if (special.text != null || special.read.isNotEmpty()) {
                    Text(
                        special.text?.let { stringResource(it) } ?: special.read.map { accessName(it) }.joinToString("\n"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                UnreadRows(app)
                Spacer(Modifier.height(8.dp))
                SectionTitle(R.string.detail_permissions)
                Text(
                    app.grantedDangerous.map { collector.permissionLabel(it) }.distinct().ifEmpty { listOf(stringResource(R.string.detail_none)) }.joinToString("\n"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                val care = rememberCareStep(app, "access")
                CareButton(care, R.string.open_app_settings)
                CareWords(care)
            }
            item { lastUse() }
        }
        item { GroupHeader(DetailGroup.TRACKERS, DetailGroup.TRACKERS.name in open, toggle) }
        if (DetailGroup.TRACKERS.name in open) {
            if (sdks.isNotEmpty()) item { SdkSection(sdks, accessibilityOn = SpecialAccess.ACCESSIBILITY in app.special) }
            item { TrackerSection(trackers, trackerInfo) }
            if (owners != null) item { OwnerSection(owners) }
            if (unavailable.isNotEmpty() && services != null) {
                item { ServiceNeedsSection(unavailable, services.states, services.names, services.checkedAt) }
            }
        }
        item { GroupHeader(DetailGroup.NETWORK, DetailGroup.NETWORK.name in open, toggle) }
        if (DetailGroup.NETWORK.name in open) {
            item { usage() }
            item { PushSection(app) }
            // Datapavan Advanced: what this app sends now, and whether the user was using it (ADR 0046).
            if (BuildConfig.ADVANCED) item { NetworkNowEntry(app.packageName) }
        }
        if (signature != null || showKeys) {
            item { GroupHeader(DetailGroup.SIGNATURE, DetailGroup.SIGNATURE.name in open, toggle) }
            if (DetailGroup.SIGNATURE.name in open) {
                if (signature != null) item { SignatureSection(signature) }
                if (showKeys && keys != null) item { SystemKeySection(keys, Build.MANUFACTURER.orEmpty()) }
            }
        }
        item { SayWrongLine(onWrong) }
    }
}

/** The sections of an app's page. */
private enum class DetailGroup(@StringRes val title: Int) {
    FINDINGS(R.string.detail_findings),
    ACCESS(R.string.detail_group_access),
    TRACKERS(R.string.detail_group_trackers),
    NETWORK(R.string.detail_group_network),
    SIGNATURE(R.string.detail_group_signature),
}

/**
 * A section's header, which opens and closes it. Screen readers hear it as a heading that is expanded or collapsed, in
 * their own words and language, from the expand and collapse actions (the accessibility unit).
 */
@Composable
private fun GroupHeader(group: DetailGroup, open: Boolean, onToggle: (DetailGroup) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button) { onToggle(group) }
            .semantics {
                heading()
                if (open) collapse { onToggle(group); true } else expand { onToggle(group); true }
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(group.title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Icon(painterResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more), contentDescription = null)
    }
}

internal fun appSettings(packageName: String) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

/**
 * The apps an app installed, as its finding and its plan card name them: the first few by name, then how many more
 * (ADR 0059, point 5).
 */
@Composable
internal fun installedNames(names: List<String>): String {
    val shown = names.sortedBy { it.lowercase(Locale.ROOT) }.take(INSTALLED_NAMED).map(::isolate).joinedForUser()
    val more = names.size - INSTALLED_NAMED
    return if (more > 0) stringResource(R.string.finding_and_more, shown, more) else shown
}

private const val INSTALLED_NAMED = 3

/** Under which [AuditApp] keeps the place and the state of the page beneath "If Datapavan is wrong". */
private const val BENEATH = "beneath"

/**
 * A finding card: its title, its body with [arguments] (the phone's own values, [deviceArguments]) or [company] (for an
 * app that installed others, their names), or [ownText] in the body's place, [more] below the body where a card has lines
 * and buttons of its own (the phone's item of ADR 0059, point 4), and its action, if any. Where other cards' buttons share the action's words,
 * [spokenAction] (a string whose %1$s is the card's title) is what TalkBack says of the button, its visible words first
 * (WCAG 2.4.4 and 2.5.3; [spokenAction]).
 */
@Composable
internal fun FindingCard(
    kind: FindingKind,
    company: String?,
    action: Pair<String, () -> Unit>?,
    arguments: List<String> = emptyList(),
    @StringRes spokenAction: Int? = null,
    ownText: String? = null,
    more: (@Composable () -> Unit)? = null,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeverityDot(kind.severity)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(title(kind)), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(4.dp))
            val values = arguments.map(::isolateLtr).ifEmpty { listOf(company.orEmpty()) }
            val note = bodyNote(kind)?.let { " " + stringResource(it) }.orEmpty()
            Text(ownText ?: (stringResource(body(kind), *values.toTypedArray()) + note), style = MaterialTheme.typography.bodyMedium)
            more?.invoke()
            action?.let { (label, onClick) ->
                val spoken = spokenAction?.let { stringResource(it, stringResource(title(kind))) }
                val language = stringResource(R.string.text_language)
                TextButton(
                    onClick = onClick,
                    modifier = if (spoken == null) Modifier else Modifier.semantics { text = inAppLanguage(spoken, language) },
                ) { Text(label, modifier = if (spoken == null) Modifier else Modifier.clearAndSetSemantics {}) }
            }
        }
    }
}

/**
 * How to turn off a preinstalled data collector. Disabling is enough when the maker allows it;
 * otherwise a computer can remove the app for the current user, which a factory reset or the
 * restore command undoes.
 */
@Composable
private fun DisableGuide(packageName: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            // The button is named as Android names it on the app's page (ADR 0054).
            Text(stringResource(R.string.guide_steps_quoted, quotedLabel("disable")), style = MaterialTheme.typography.bodyMedium)
            AndroidLabelsNote(listOf("disable"))
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Column {
                    Text(stringResource(R.string.guide_remove), style = MaterialTheme.typography.labelMedium)
                    Text(isolateLtr("adb shell pm uninstall -k --user 0 $packageName"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.guide_restore), style = MaterialTheme.typography.labelMedium)
                    Text(isolateLtr("adb shell cmd package install-existing $packageName"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Colour is never the only signal: the severity is also spoken and written next to the dot. */
@Composable
private fun SeverityDot(severity: Severity) {
    val color = when (severity) {
        Severity.HIGH -> MaterialTheme.colorScheme.error
        Severity.MEDIUM -> MaterialTheme.colorScheme.tertiary
        Severity.LOW -> MaterialTheme.colorScheme.primary
        Severity.INFO -> MaterialTheme.colorScheme.outline
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.size(6.dp))
        Text(stringResource(severityName(severity)), style = MaterialTheme.typography.labelMedium, color = if (severity == Severity.INFO) Color.Unspecified else color)
    }
}

/**
 * A phone finding's button: the page it opens, named by Android's own label where the page has one Datapavan can read
 * ([Labelled], ADR 0054), else by Datapavan's words ([Worded]): Android does not tell an app whether its security
 * settings open as "Security", "Security & privacy" or a maker's own page.
 */
internal sealed interface DeviceAction {
    val intent: Intent

    data class Labelled(val key: String, override val intent: Intent) : DeviceAction

    data class Worded(@StringRes val words: Int, override val intent: Intent) : DeviceAction
}

/**
 * The values a phone finding's body names, as the phone gives them and passed through [shownValue]: the system's and
 * the hardware's maker and model, the two security patches as `YYYY-MM`, or the two builds as `ID/incremental`.
 * Empty for the other kinds. Held to each body's placeholders by a test, in every language.
 */
internal fun deviceArguments(kind: FindingKind, device: DeviceFacts): List<String> {
    val build = { build: PartitionBuild? -> build?.let { shownValue("${it.id}/${it.incremental}") }.orEmpty() }
    return when (kind) {
        FindingKind.MODEL_NOT_AS_ATTESTED -> (device.model as? ModelCheck.Confirmed).let { model ->
            listOf(device.systemManufacturer, device.systemModel, model?.manufacturer.orEmpty(), model?.model.orEmpty()).map(::shownValue)
        }
        FindingKind.PATCH_NOT_AS_ATTESTED -> listOf(device.securityPatch, device.integrity?.osPatchLevel).map { it?.let(::yearMonth).orEmpty() }
        FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD -> listOf(build(device.systemBuild), build(device.vendorBuild))
        // Android's version by its API level, from 13 on.
        FindingKind.DEBUGGING_UNTOLD -> listOf(shownValue((device.sdk - 20).toString()))
        else -> emptyList()
    }
}

/**
 * Sentences appended to a finding's body, in a string of their own so that the body's translations stay (the
 * identity unit, the audit's m8): what leaves a phone with an unlocked bootloader or a boot not verified.
 */
@StringRes
internal fun bodyNote(kind: FindingKind): Int? = when (kind) {
    FindingKind.BOOTLOADER_UNLOCKED, FindingKind.BOOT_NOT_VERIFIED -> R.string.finding_boot_identity_note
    // Whom it installed is read from the installer on record, which is only a name.
    FindingKind.INSTALLED_APPS -> R.string.installer_record_note
    else -> null
}

/**
 * Whether a phone finding's button opens "The phone's identity" in the app, rather than a system screen
 * ([deviceAction]): the unlocked bootloader, the boot not verified and the three contradictions (the identity unit).
 */
internal fun opensIdentity(kind: FindingKind): Boolean = kind in IDENTITY_KINDS

/**
 * What TalkBack says of a phone finding's button, with the card's title, where up to five buttons on the phone's page
 * say "About the phone's identity" (the identity unit's review, n8); null where the button's words are its own.
 */
@StringRes
internal fun spokenAction(kind: FindingKind): Int? = if (opensIdentity(kind)) R.string.identity_open_named else null

private val IDENTITY_KINDS = setOf(
    FindingKind.BOOTLOADER_UNLOCKED, FindingKind.BOOT_NOT_VERIFIED, FindingKind.MODEL_NOT_AS_ATTESTED,
    FindingKind.PATCH_NOT_AS_ATTESTED, FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD,
)

internal fun deviceAction(kind: FindingKind): DeviceAction? = when (kind) {
    FindingKind.USB_DEBUGGING, FindingKind.WIRELESS_DEBUGGING, FindingKind.DEVELOPER_OPTIONS, FindingKind.DEBUGGING_UNTOLD ->
        DeviceAction.Labelled("developer_options", Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    FindingKind.USER_CERTIFICATE_AUTHORITY -> DeviceAction.Worded(R.string.action_security_settings, Intent(Settings.ACTION_SECURITY_SETTINGS))
    else -> null
}

@StringRes
private fun severityName(severity: Severity) = when (severity) {
    Severity.HIGH -> R.string.severity_high
    Severity.MEDIUM -> R.string.severity_medium
    Severity.LOW -> R.string.severity_low
    Severity.INFO -> R.string.severity_info
}

/**
 * Datapavan's own name of a kind of special access, where Android's words do not name it; null for the others, which
 * are Android's labels, read from the phone ([specialText], ADR 0054).
 */
@StringRes
internal fun specialName(access: SpecialAccess): Int? = when (access) {
    SpecialAccess.ACCESSIBILITY -> R.string.special_accessibility
    SpecialAccess.NOTIFICATION_LISTENER -> R.string.special_notification_listener
    SpecialAccess.DEVICE_ADMIN -> R.string.special_device_admin
    SpecialAccess.BATTERY_EXEMPT -> R.string.special_battery_exempt
    SpecialAccess.OVERLAY, SpecialAccess.USAGE_ACCESS, SpecialAccess.INSTALL_UNKNOWN_APPS, SpecialAccess.ALL_FILES -> null
}

@StringRes
private fun title(kind: FindingKind) = when (kind) {
    FindingKind.VPN_WITH_REMOTE_CONTROL -> R.string.finding_vpn_remote_control_title
    FindingKind.REMOTE_CONTROL -> R.string.finding_remote_control_title
    FindingKind.PREINSTALLED_COLLECTOR -> R.string.finding_preinstalled_collector_title
    FindingKind.INSTALLS_APPS -> R.string.finding_installs_apps_title
    FindingKind.INSTALLED_APPS -> R.string.finding_installed_apps_title
    FindingKind.SENSORS -> R.string.finding_sensors_title
    FindingKind.TRACKERS -> R.string.finding_trackers_title
    FindingKind.UNKNOWN_SOURCE, FindingKind.PHONE_ON_RECORD, FindingKind.STORE_NOT_PROVEN -> R.string.finding_unknown_source_title
    FindingKind.INSTALLED_BY_WORK_SETUP -> R.string.finding_work_setup_title
    FindingKind.INSTALLED_BY_PHONE -> R.string.finding_phone_install_title
    FindingKind.RECORD_OVER_ADB, FindingKind.RECORD_REFUTED, FindingKind.RECORD_REFUTED_BY_DATES, FindingKind.RECORD_ANOTHER_APP ->
        R.string.finding_record_title
    FindingKind.MODIFIED_APP -> R.string.finding_modified_app_title
    FindingKind.TRAFFIC_SHARING -> R.string.finding_traffic_sharing_title
    FindingKind.REMOTE_SUPPORT -> R.string.finding_remote_support_title
    FindingKind.SCREEN_RECORDING -> R.string.finding_screen_recording_title
    FindingKind.SIGNER_UNKNOWN -> R.string.finding_signer_unknown_title
    FindingKind.SIGNER_COMPROMISED, FindingKind.SIGNER_COMPROMISED_OTHER_NAME -> R.string.finding_signer_compromised_title
    FindingKind.USER_CERTIFICATE_AUTHORITY -> R.string.finding_user_ca_title
    FindingKind.WIRELESS_DEBUGGING -> R.string.finding_wireless_debugging_title
    FindingKind.BOOTLOADER_UNLOCKED -> R.string.finding_bootloader_unlocked_title
    FindingKind.BOOT_NOT_VERIFIED -> R.string.finding_boot_not_verified_title
    FindingKind.MODEL_NOT_AS_ATTESTED -> R.string.finding_model_not_as_attested_title
    FindingKind.PATCH_NOT_AS_ATTESTED -> R.string.finding_patch_not_as_attested_title
    FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD -> R.string.finding_system_not_from_vendor_build_title
    FindingKind.DEVELOPER_OPTIONS -> R.string.finding_developer_options_title
    FindingKind.USB_DEBUGGING -> R.string.finding_usb_debugging_title
    FindingKind.OLD_SECURITY_PATCH -> R.string.finding_old_patch_title
    FindingKind.ATTESTATION_FAILED -> R.string.finding_attestation_failed_title
    FindingKind.SYSTEM_OWN_KEY -> R.string.finding_system_own_key_title
    FindingKind.INTEGRITY_SOFTWARE_ONLY -> R.string.finding_software_only_title
    FindingKind.INTEGRITY_EMULATOR -> R.string.finding_integrity_emulator_title
    FindingKind.ATTESTATION_REVOKED -> R.string.finding_attestation_revoked_title
    FindingKind.ATTESTATION_FORGED -> R.string.finding_attestation_forged_title
    FindingKind.ATTESTATION_KEYS_UNAVAILABLE -> R.string.finding_attestation_keys_unavailable_title
    FindingKind.ATTESTATION_UPDATE_REQUIRED -> R.string.finding_attestation_update_required_title
    FindingKind.ATTESTATION_KEYS_REFUSED -> R.string.finding_attestation_keys_refused_title
    FindingKind.ATTESTATION_SOFTWARE_ANDROID_12 -> R.string.finding_attestation_software_android12_title
    FindingKind.ATTESTATION_BROKEN -> R.string.finding_attestation_broken_title
    FindingKind.ATTESTATION_PUBLIC_ROOT -> R.string.finding_attestation_public_root_title
    FindingKind.ATTESTATION_TEST_ROOT, FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12 -> R.string.finding_attestation_test_root_title
    FindingKind.ATTESTATION_SOFTWARE_ANSWER -> R.string.finding_attestation_software_answer_title
    FindingKind.ATTESTATION_OUT_OF_DATE -> R.string.finding_attestation_out_of_date_title
    FindingKind.ATTESTATION_UNCONFIRMED -> R.string.finding_attestation_unconfirmed_title
    FindingKind.ATTESTATION_INCOMPLETE -> R.string.finding_attestation_incomplete_title
    FindingKind.VPN_ACTIVE -> R.string.finding_vpn_active_title
    FindingKind.UNTRUSTED_SYSTEM_KEY, FindingKind.KEY_UNCONFIRMED, FindingKind.KEY_UNCONFIRMED_OWN, FindingKind.KEY_UNCONFIRMED_UPDATE ->
        R.string.finding_untrusted_system_key_title
    FindingKind.LEAKED_KEY_FROM_STORE -> R.string.finding_leaked_key_from_store_title
    FindingKind.SYSTEM_KEY_PUBLIC -> R.string.finding_system_key_public_title
    FindingKind.SYSTEM_KEY_LEAKED -> R.string.finding_system_key_leaked_title
    FindingKind.SYSTEM_KEY_DEVELOPMENT -> R.string.finding_system_key_development_title
    FindingKind.ACCESS_UNREAD -> R.string.finding_access_unread_title
    FindingKind.DEBUGGING_UNTOLD -> R.string.finding_debugging_untold_title
}

@StringRes
private fun body(kind: FindingKind) = when (kind) {
    FindingKind.VPN_WITH_REMOTE_CONTROL -> R.string.finding_vpn_remote_control_body
    FindingKind.REMOTE_CONTROL -> R.string.finding_remote_control_body
    FindingKind.PREINSTALLED_COLLECTOR -> R.string.finding_preinstalled_collector_body
    FindingKind.INSTALLS_APPS -> R.string.finding_installs_apps_body
    FindingKind.INSTALLED_APPS -> R.string.finding_installed_apps_body
    FindingKind.SENSORS -> R.string.finding_sensors_body
    FindingKind.TRACKERS -> R.string.finding_trackers_body
    FindingKind.UNKNOWN_SOURCE -> R.string.finding_unknown_source_body
    FindingKind.INSTALLED_BY_PHONE -> R.string.finding_phone_install_body
    FindingKind.PHONE_ON_RECORD -> R.string.finding_phone_on_record_body
    FindingKind.INSTALLED_BY_WORK_SETUP -> R.string.finding_work_setup_body
    FindingKind.STORE_NOT_PROVEN -> R.string.finding_store_not_proven_body
    FindingKind.RECORD_OVER_ADB -> R.string.finding_record_shell_body
    FindingKind.RECORD_REFUTED -> R.string.finding_record_refuted_body
    FindingKind.RECORD_REFUTED_BY_DATES -> R.string.finding_record_dates_body
    FindingKind.RECORD_ANOTHER_APP -> R.string.finding_record_app_body
    FindingKind.MODIFIED_APP -> R.string.finding_modified_app_body
    FindingKind.TRAFFIC_SHARING -> R.string.finding_traffic_sharing_body
    FindingKind.REMOTE_SUPPORT -> R.string.finding_remote_support_body
    FindingKind.SCREEN_RECORDING -> R.string.finding_screen_recording_body
    FindingKind.SIGNER_UNKNOWN -> R.string.finding_signer_unknown_body
    FindingKind.SIGNER_COMPROMISED -> R.string.finding_signer_compromised_body
    FindingKind.SIGNER_COMPROMISED_OTHER_NAME -> R.string.finding_signer_compromised_other_name_body
    FindingKind.USER_CERTIFICATE_AUTHORITY -> R.string.finding_user_ca_body
    FindingKind.WIRELESS_DEBUGGING -> R.string.finding_wireless_debugging_body
    FindingKind.BOOTLOADER_UNLOCKED -> R.string.finding_bootloader_unlocked_body
    FindingKind.BOOT_NOT_VERIFIED -> R.string.finding_boot_not_verified_body
    FindingKind.MODEL_NOT_AS_ATTESTED -> R.string.finding_model_not_as_attested_body
    FindingKind.PATCH_NOT_AS_ATTESTED -> R.string.finding_patch_not_as_attested_body
    FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD -> R.string.finding_system_not_from_vendor_build_body
    FindingKind.DEVELOPER_OPTIONS -> R.string.finding_developer_options_body
    FindingKind.USB_DEBUGGING -> R.string.finding_usb_debugging_body
    FindingKind.OLD_SECURITY_PATCH -> R.string.finding_old_patch_body
    FindingKind.ATTESTATION_FAILED -> R.string.finding_attestation_failed_body
    FindingKind.SYSTEM_OWN_KEY -> R.string.finding_system_own_key_body
    FindingKind.INTEGRITY_SOFTWARE_ONLY -> R.string.finding_software_only_body
    FindingKind.INTEGRITY_EMULATOR -> R.string.finding_integrity_emulator_body
    FindingKind.ATTESTATION_REVOKED -> R.string.finding_attestation_revoked_body
    FindingKind.ATTESTATION_FORGED -> R.string.finding_attestation_forged_body
    FindingKind.ATTESTATION_KEYS_UNAVAILABLE -> R.string.finding_attestation_keys_unavailable_body
    FindingKind.ATTESTATION_UPDATE_REQUIRED -> R.string.finding_attestation_update_required_body
    FindingKind.ATTESTATION_KEYS_REFUSED -> R.string.finding_attestation_keys_refused_body
    FindingKind.ATTESTATION_SOFTWARE_ANDROID_12 -> R.string.finding_attestation_software_android12_body
    FindingKind.ATTESTATION_BROKEN -> R.string.finding_attestation_broken_body
    FindingKind.ATTESTATION_PUBLIC_ROOT -> R.string.finding_attestation_public_root_body
    FindingKind.ATTESTATION_TEST_ROOT -> R.string.finding_attestation_test_root_body
    FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12 -> R.string.finding_attestation_test_root_before_12_body
    FindingKind.ATTESTATION_SOFTWARE_ANSWER -> R.string.finding_attestation_software_answer_body
    FindingKind.ATTESTATION_OUT_OF_DATE -> R.string.finding_attestation_out_of_date_body
    FindingKind.ATTESTATION_UNCONFIRMED -> R.string.finding_attestation_unconfirmed_body
    FindingKind.ATTESTATION_INCOMPLETE -> R.string.finding_attestation_incomplete_body
    FindingKind.VPN_ACTIVE -> R.string.finding_vpn_active_body
    FindingKind.UNTRUSTED_SYSTEM_KEY -> R.string.finding_untrusted_system_key_body
    FindingKind.KEY_UNCONFIRMED, FindingKind.KEY_UNCONFIRMED_OWN -> R.string.finding_key_unconfirmed_body
    FindingKind.KEY_UNCONFIRMED_UPDATE -> R.string.finding_key_unconfirmed_update_body
    FindingKind.LEAKED_KEY_FROM_STORE -> R.string.finding_leaked_key_from_store_body
    FindingKind.SYSTEM_KEY_PUBLIC -> R.string.finding_system_key_public_body
    FindingKind.SYSTEM_KEY_LEAKED -> R.string.finding_system_key_leaked_body
    FindingKind.SYSTEM_KEY_DEVELOPMENT -> R.string.finding_system_key_development_body
    FindingKind.ACCESS_UNREAD -> R.string.finding_access_unread_body
    FindingKind.DEBUGGING_UNTOLD -> R.string.finding_debugging_untold_body
}
