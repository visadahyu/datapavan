package org.visadahyu.datapavan.network.lock

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.network.ui.Text
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.safety.WipeButton

/**
 * The gate at the root of every screen of the network part (W9, part 1, decision 6): while [AppLock] is not open, the
 * lock screen is composed in place of the screen's own, and nothing behind it is read. [guard] runs the screen's own
 * set-up ([opened]: its reads and its `setContent`) only once the lock is open, so that a screen started locked reads
 * no store at all until then; [Guarded] covers a screen that locks again while it lives. Each guarded screen counts
 * for the timeout ([LockCore.started], [LockCore.stopped]), worked out when it starts from `elapsedRealtime`; under
 * ADR 0047's profile the lock closes as soon as the last one leaves, and the network part's screens end, so that no
 * screen's saved state outlives the lock: every task of the app when the user left it, only this process's screens
 * when the user went back into the audit (W9, part 1, review N3). One leave alone ends nothing yet, though the lock closes
 * by it as by every other: for the screen of Android's on which the user chooses what the page asked for ([atLeave]).
 */
object LockGate {
    /** The guarded screens alive in this process, main thread only. */
    private val screens = java.util.Collections.newSetFromMap(java.util.WeakHashMap<ComponentActivity, Boolean>())

    /**
     * One guarded screen's count for the lock's timeout ([LockCore.started], [LockCore.stopped]): started once, and at
     * its stop either handed over, where the screen is made again at once (a rotation, a fold, a new font size or split
     * screen: the new one's start follows, W9 part 1's review N2), or counted as a leave. Every guarded screen counts
     * through it, onboarding's too, which counts only from the question's answer on (W9 part 2's review O2).
     */
    class Count(private val lock: LockCore) {
        var counting = false
            private set

        fun start(atOnce: Boolean) {
            if (counting) return
            counting = true
            lock.started(atOnce)
        }

        /** The screen stopped; whether the lock closed by it (only a leave, never a hand-over, closes it). */
        fun stop(changingConfigurations: Boolean, atOnce: Boolean): Boolean {
            if (!counting) return false
            counting = false
            if (changingConfigurations) {
                lock.handedOver()
                return false
            }
            return lock.stopped(atOnce)
        }

        /** Whether no guarded screen is on the screen any more. */
        val last: Boolean get() = lock.noneShown
    }

    /** Guards [activity]; [now] is "Now", which also waits for this screen-on's clear (ADR 0047, decision 6). */
    fun guard(activity: ComponentActivity, now: Boolean = false, opened: () -> Unit) {
        val lock = AppLock.of(activity)
        val count = Count(lock)
        track(activity)
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    count.start(atOnce = Profile.on(activity))
                    AppLock.refresh(activity)
                }

                // The switch may have changed while the screen stayed on top (a new intent pauses and resumes it).
                override fun onResume(owner: LifecycleOwner) = AppLock.refresh(activity)

                override fun onStop(owner: LifecycleOwner) = stopped(activity, count)
            },
        )
        // The timeout first, before the screen decides whether it may read its stores, which it does before it starts
        // (review N11).
        lock.expire(atOnce = Profile.on(activity))
        if (AppLock.isOpen(activity) && (!now || cleared(activity))) {
            opened()
            return
        }
        var done = false
        activity.setContent {
            NetworkTheme {
                ProtectedContent {
                    val gate by AppLock.gate.collectAsState()
                    val screen by NetworkProcess.screen.collectAsState()
                    val open = gate == AppLock.Gate.OPEN && (!now || screenCleared(activity, screen))
                    LaunchedEffect(open) {
                        if (open && !done) {
                            done = true
                            opened()
                        }
                    }
                    if (!open) GateScreens(gate)
                }
            }
        }
    }

    /**
     * Runs [action], what an intent asked of a guarded screen already open (the tile's start or stop), now while the lock is
     * open; while it is closed, once it opens, and under ADR 0047's profile never. What Android's own screens give back (a
     * document, a picture, a photo) waits by a rule of its own ([Asked]).
     */
    fun afterUnlock(activity: ComponentActivity, action: () -> Unit) {
        if (AppLock.isOpen(activity)) {
            action()
            return
        }
        if (Profile.on(activity)) return
        activity.lifecycleScope.launch {
            AppLock.gate.first { it == AppLock.Gate.OPEN }
            action()
        }
    }

    private fun cleared(activity: ComponentActivity): Boolean = screenCleared(activity, NetworkProcess.screen.value)

    /**
     * Whether "Now" may show the engine's live view (W9, part 3, review N6): the phone interactive, the screen-on
     * broadcast arrived, and this screen-on's clear run ([NetworkProcess.Screen.clearedNow]). A "Now" opened in the
     * moment before Android's `ACTION_SCREEN_ON` reaches the process would otherwise show what came while the screen
     * was off.
     */
    internal fun screenCleared(context: android.content.Context, screen: NetworkProcess.Screen): Boolean =
        screen.clearedNow && context.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false

    /** Counts [activity] among this process's guarded screens, which end together as the profile closes the lock. */
    fun track(activity: ComponentActivity) {
        screens += activity
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    screens -= activity
                }
            },
        )
    }

    /**
     * A guarded screen stopped ([leave]): the lock closes under ADR 0047's profile as the last one leaves, and then ends,
     * back into the audit, which the network screens open over in its own task, only they, not the task the user is returning
     * to (W9 part 1's review N3); else every task of the app, unless the screen left for the screen of Android's it asked
     * for, which stands in the same task and would end with it.
     */
    fun stopped(activity: ComponentActivity, count: Count) {
        var read: Place? = null
        val ends = leave(
            count,
            asked = (activity as? AsksAndroid)?.asked,
            others = pages().map { it.asked },
            changingConfigurations = activity.isChangingConfigurations,
            profile = Profile.on(activity),
            closed = { AppLock.refresh(activity) },
        ) { place(activity).also { read = it } }
        // Debug builds only, for the emulator checks: what ended by a leave, and as what it was read.
        if (read != null && activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.util.Log.i(LAB_TAG, "${activity.javaClass.simpleName} $ends $read")
        }
        when (ends) {
            AtLeave.NOTHING, AtLeave.PUT_OFF -> Unit
            AtLeave.SCREENS -> finishScreens()
            AtLeave.TASKS -> ScreenProtection.finishTasks(activity)
        }
    }

    /** Where [activity] stands now, as Android says it. */
    private fun place(activity: ComponentActivity): Place {
        val tasks = appTasks(activity).map { it.second }
        val own = tasks.firstOrNull { it.taskId == activity.taskId }
        return Place(
            covered = own != null && covered(own.topActivity?.packageName, activity.packageName, activity.isFinishing),
            shown = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) own?.isVisible else null,
            interactive = activity.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false,
            backInApp = backInApp(
                tasks.map { task -> task.topActivity?.let { it.packageName to it.className } },
                activity.packageName,
                android.app.Application.getProcessName(),
            ) { processOf(activity, it) },
        )
    }

    /** This process's screens that ask Android for what the user chooses on a screen of its own. */
    private fun pages(): List<AsksAndroid> = screens.filterIsInstance<AsksAndroid>()

    /**
     * The screen turned off, a PanicKit trigger came or ADR 0047's profile was turned on: what was asked and chosen before is
     * forgotten, by the pages alive and for one that Android ended and may make anew.
     */
    fun forgetAsked() {
        Asked.forgotten()
        pages().forEach { it.forgetAsked() }
    }

    /**
     * ADR 0047's profile was turned on: what a screen asked Android for before that is forgotten and the screen ends, with
     * its task where Android's screen is still on top there. What stands beneath the screen the switch was turned on in goes
     * as the user leaves that one.
     */
    fun profileOn(context: android.content.Context) {
        val asking = screens.filter { (it as? AsksAndroid)?.asked?.open == true }
        NetworkProcess.forgetAsked(context)
        for (screen in asking) {
            val task = appTasks(context).firstOrNull { (_, info) -> info.taskId == screen.taskId }
            val top = task?.second?.topActivity
            if (top == null || top.packageName == context.packageName) {
                screen.finish()
                continue
            }
            try {
                task.first.finishAndRemoveTask()
            } catch (e: IllegalArgumentException) {
                // The task ended meanwhile.
            }
        }
    }

    /** Ends every guarded screen of this process, the audit's left as they are. */
    private fun finishScreens() {
        for (screen in screens.toList()) screen.finish()
    }

    /** The app's tasks, each with what Android says of it. */
    private fun appTasks(context: android.content.Context): List<Pair<android.app.ActivityManager.AppTask, android.app.ActivityManager.RecentTaskInfo>> =
        context.getSystemService(android.app.ActivityManager::class.java)?.appTasks.orEmpty().mapNotNull { task ->
            try {
                task.taskInfo?.let { task to it }
            } catch (e: IllegalArgumentException) {
                // The task ended meanwhile.
                null
            }
        }

    /** The process that the app's activity [className] runs in, or null where there is none of that name. */
    private fun processOf(context: android.content.Context, className: String): String? = try {
        context.packageManager.getActivityInfo(android.content.ComponentName(context.packageName, className), 0).processName
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Whether a screen of the app outside this process (the audit's) is on top of one of the app's tasks now: the user
     * went back into the app from the network part, rather than leaving it. One of [tops] (each task's top activity that is
     * not finishing, by package and class) is then an activity of [ownPackage] that runs in a process other than
     * [thisProcess], by [processOf].
     */
    internal fun backInApp(tops: List<Pair<String, String>?>, ownPackage: String, thisProcess: String, processOf: (String) -> String?): Boolean =
        tops.any { top -> top != null && top.first == ownPackage && processOf(top.second).let { it != null && it != thisProcess } }

    /** The debug builds' tag of [stopped]'s line. */
    private const val LAB_TAG = "DatapavanLeave"
}

/**
 * The screen's own content while the lock is open, or while the screen is not [guarded]; the lock's screens in its place
 * otherwise. The content stays at one place of the composition whether or not it is guarded, so that a screen that
 * becomes guarded while the lock is open (onboarding, as its question's answer is stored) keeps its state. For "Now"
 * ([now]), at every composition, also only while this screen-on's clear has run ([LockGate.screenCleared]; review N6),
 * not only at its first open.
 *
 * While a wipe's frozen copy runs the tunnel ([Frozen.shown]), every screen behind this shows only one neutral line, to
 * turn the VPN off to see its settings, which says nothing of a wipe (K J-2), and the button that stops it (W9, the threat
 * model's fixes, M2; its audit's J7): a code set after "Forgot the code" opens nothing of the chain, its password, the apps
 * or "Now".
 */
@Composable
fun Guarded(guarded: Boolean = true, now: Boolean = false, content: @Composable () -> Unit) {
    val gate by AppLock.gate.collectAsState()
    val screen by NetworkProcess.screen.collectAsState()
    val frozen by org.visadahyu.datapavan.network.Frozen.shown.collectAsState()
    val context = LocalContext.current
    val open = !guarded || (gate == AppLock.Gate.OPEN && (!now || LockGate.screenCleared(context, screen)))
    when {
        !open -> GateScreens(gate)
        frozen -> FrozenScreen()
        else -> content()
    }
}

/** What every network screen shows while a wipe's frozen copy runs the tunnel ([Guarded]): one line and the stop. */
@Composable
private fun FrozenScreen() {
    val context = LocalContext.current
    val running by org.visadahyu.datapavan.network.NetworkVpnService.running.collectAsState()
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp).testTag("frozen"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.frozen_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.frozen_body), style = MaterialTheme.typography.bodyMedium)
            if (running) {
                OutlinedButton(
                    onClick = {
                        context.startService(
                            android.content.Intent(context, org.visadahyu.datapavan.network.NetworkVpnService::class.java)
                                .setAction(org.visadahyu.datapavan.network.NetworkVpnService.ACTION_STOP),
                        )
                    },
                    modifier = Modifier.testTag("frozen-stop"),
                ) { Text(stringResource(R.string.turn_off)) }
            }
        }
    }
}

@Composable
private fun GateScreens(gate: AppLock.Gate) {
    val view = LocalView.current
    // Android 10 and 11 cannot hide other apps' overlays: the code is not typed through a window that covers it. Set on the
    // window's root, since Compose's own view hands a touch on without asking for the filter, so that set there it did nothing.
    // At each resume, after ScreenProtection's own, which gives the root the profile's value; that one comes back as the code's
    // page goes.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        LifecycleResumeEffect(view) {
            view.rootView.filterTouchesWhenObscured = true
            onPauseOrDispose { view.rootView.filterTouchesWhenObscured = Profile.on(view.context) }
        }
    }
    // Test tags as resource ids, for the emulator check (scripts/verify-profile.sh), as the audit's screens have them.
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (gate) {
                AppLock.Gate.LOCKED -> LockScreen()
                AppLock.Gate.SET_CODE -> {
                    SetCode(onSet = {})
                    // Why a code first: the profile holds, unasked included in Advanced (review K1).
                    Text(stringResource(R.string.lock_profile_needs), style = MaterialTheme.typography.bodyMedium)
                }
                AppLock.Gate.KEY_LOST -> KeyLost()
                AppLock.Gate.OPEN -> Unit
            }
        }
    }
}

@Composable
private fun LockScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var letters by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Said?>(null) }
    var trying by remember { mutableStateOf(false) }
    Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    CodeField(code, letters, stringResource(R.string.lock_code), "lock-code") { code = it }
    LettersBox(letters) { letters = it }
    Button(
        enabled = !trying && code.isNotEmpty(),
        onClick = {
            val chars = code.toCharArray()
            code = ""
            trying = true
            scope.launch {
                val tried = withContext(Dispatchers.Default) { AppLock.of(context).unlock(chars) }
                trying = false
                said = when (tried) {
                    LockCore.Tried.Opened, LockCore.Tried.Relocked -> null
                    is LockCore.Tried.Wrong -> Said(wrong = true, waitSeconds = (tried.waitMs / 1000).toInt())
                    is LockCore.Tried.Waiting -> Said(wrong = false, waitSeconds = ((tried.leftMs + 999) / 1000).toInt())
                    LockCore.Tried.KeyLost -> null.also { AppLock.lost(context) }
                    LockCore.Tried.Unavailable -> Said(wrong = false, waitSeconds = 0, busy = true)
                }
                AppLock.refresh(context)
            }
        },
        modifier = Modifier.testTag("lock-open"),
    ) { Text(stringResource(R.string.lock_open)) }
    said?.let { what ->
        val text = listOfNotNull(
            stringResource(R.string.lock_wrong).takeIf { what.wrong },
            pluralStringResource(R.plurals.lock_wait, what.waitSeconds, what.waitSeconds).takeIf { what.waitSeconds > 0 },
            stringResource(R.string.lock_busy).takeIf { what.busy },
        ).joinToString(" ")
        Text(text, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("lock-said"))
    }
    Forgot()
    if (Profile.on(context)) WipeButton(advanced = true) { Wipe.start(context, Wipe.Kind.FULL) }
}

/** What the lock screen says after a try: a wrong code, the wait before the next, or a Keystore busy now. */
private data class Said(val wrong: Boolean, val waitSeconds: Int, val busy: Boolean = false)

/** The code's field: a password field, digits by default, letters once the user asks for them. */
@Composable
internal fun CodeField(value: String, letters: Boolean, label: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (letters) KeyboardType.Password else KeyboardType.NumberPassword, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
internal fun LettersBox(letters: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.toggleable(value = letters, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = letters, onCheckedChange = null)
        Text(stringResource(R.string.lock_letters), modifier = Modifier.padding(start = 8.dp))
    }
}

/** "Forgot the code": no recovery, hint, question or account; only the forgotten-code wipe, after one confirmation. */
@Composable
private fun Forgot() {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    TextButton(onClick = { asking = true }, modifier = Modifier.testTag("lock-forgot")) { Text(stringResource(R.string.lock_forgot)) }
    if (asking) {
        val profile = Profile.on(context)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.lock_forgot_title), Modifier.semantics { heading() }) },
            text = { Text(stringResource(if (profile) R.string.lock_forgot_body_profile else R.string.lock_forgot_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        Wipe.start(context, if (profile) Wipe.Kind.FORGOT_FULL else Wipe.Kind.FORGOT_NETWORK)
                    },
                    modifier = Modifier.testTag("lock-forgot-confirm"),
                ) { Text(stringResource(R.string.lock_forgot_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) } },
        )
    }
}

@Composable
private fun KeyLost() {
    Text(stringResource(R.string.lock_lost_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Text(stringResource(R.string.lock_lost_body), style = MaterialTheme.typography.bodyLarge)
    Forgot()
}

/**
 * Setting a code, twice: on the gate where the profile needs one, on the profile's screen as it is turned on, and to
 * change it. [onSet] runs once it is set.
 */
@Composable
internal fun SetCode(onSet: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var letters by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Int?>(null) }
    var setting by remember { mutableStateOf(false) }
    Text(stringResource(R.string.lock_set_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Text(stringResource(R.string.lock_set_body), style = MaterialTheme.typography.bodyLarge)
    CodeField(first, letters, stringResource(R.string.lock_code), "lock-set-code") { first = it }
    CodeField(second, letters, stringResource(R.string.lock_set_again), "lock-set-again") { second = it }
    LettersBox(letters) { letters = it }
    Button(
        enabled = !setting,
        onClick = {
            val a = first.toCharArray()
            val b = second.toCharArray()
            said = when {
                !LockCore.acceptable(a) -> R.string.lock_set_short
                !a.contentEquals(b) -> R.string.lock_set_differ
                else -> null
            }
            b.fill('\u0000')
            if (said != null) {
                a.fill('\u0000')
                return@Button
            }
            first = ""
            second = ""
            setting = true
            scope.launch {
                val set = withContext(Dispatchers.Default) { AppLock.trySet(context, a) }
                setting = false
                if (set) onSet() else said = R.string.lock_not_saved
            }
        },
        modifier = Modifier.testTag("lock-set-save"),
    ) { Text(stringResource(R.string.lock_set_save)) }
    said?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
}

/**
 * A code for the profile in a screen's own place, inside its scroll: onboarding's question, where "Yes" and "I'm not
 * sure" ask for it before the switch turns on (ADR 0047, decision 6), with a way back to the question.
 */
@Composable
internal fun SetCodeGate(onSet: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SetCode(onSet)
        OutlinedButton(onClick = onCancel) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) }
    }
}

/** A code-change or a code for the profile, as a full screen with a way back. */
@Composable
internal fun SetCodeScreen(onSet: () -> Unit, onCancel: () -> Unit) {
    // Named for screen readers, which say it as it takes the page's place: without a name TalkBack went on reading where
    // the page before it had been (the walk of 2026-12-30).
    val paneName = stringResource(R.string.lock_set_title)
    Surface(
        modifier = Modifier.fillMaxSize().semantics {
            testTagsAsResourceId = true
            paneTitle = paneName
        },
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SetCode(onSet)
            OutlinedButton(onClick = onCancel) { Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_cancel)) }
        }
    }
}
