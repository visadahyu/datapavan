package org.visadahyu.datapavan.safety

import android.app.ActivityManager
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Both apps protect every screen (ADR 0040, decision 1), as Molly does for people at risk. Screenshots
 * and screen recordings show a black window and the app is blank in the recent apps, so what Datapavan
 * shows does not end up in a gallery, a cloud backup or someone else's recording. From Android 12 the
 * apps also hide other apps' overlays from their own windows, so that an app drawn over Datapavan
 * cannot dress its screens or read them.
 *
 * A person who needs a screenshot to ask for help lifts the protection for [LIFT_MS]. It comes back by
 * itself then, or as soon as the app starts to leave the screen, whichever comes first.
 *
 * With ADR 0047's profile on (decision 5; W9, part 1, decision 7), each time a screen comes to the front every task of
 * the app is marked excluded from Recents, at run time, and the mark is taken off again with the profile off: the
 * manifest's attribute would apply to every user. On Android 10 and 11, where no app can hide other apps' overlays, a
 * window under the profile also ignores touches while another app's window covers it.
 */
object ScreenProtection {
    /** How long screenshots stay allowed after the user allows them. */
    const val LIFT_MS = 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private val liftedFlow = MutableStateFlow(false)
    private var window: Window? = null
    private var neverProtect = false
    private val restore = Runnable { protect() }

    /** This process's screens' tasks, for a screen-off handed over late ([finishTasksAtScreenOff]). */
    private val tasks = ScreenTasks()

    /** This process's screens from their creation to their end, for the same ([ScreenOffEnd.OWN_SCREENS]). */
    private val screens = ArrayList<ComponentActivity>()

    /** Whether screenshots are allowed now, for the setting's text and button. */
    val lifted: StateFlow<Boolean> = liftedFlow.asStateFlow()

    /**
     * Protects [activity]'s window from now on, and ends any lift when it leaves the screen. Call it
     * from onCreate. [screenshotsForTests] keeps the window unprotected: debug builds only, for the
     * scripts that take the store's and the accessibility check's screenshots (scripts/screenshots.sh).
     */
    fun attach(activity: ComponentActivity, screenshotsForTests: Boolean) {
        window = activity.window
        neverProtect = screenshotsForTests
        tasks.shown(activity.taskId)
        screens += activity
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.window.setHideOverlayWindows(true)
        }
        protect()
        // The switch turned on or off while the screen is shown: Recents follows at once, not at the next resume.
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                Profile.state.collect { on -> excludeFromRecents(activity, on) }
            }
        }
        // ADR 0040 decision 1: screenshots (Android 14) and screen recording (Android 15) noticed on every screen of both
        // processes, while it is started, and said calmly (ScreenWatch; the threat model's fixes, M8).
        val watchers = ScreenWatch.watchers(activity)
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    tasks.started(activity.taskId)
                    ScreenWatch.start(activity, watchers)
                }

                // The window on screen is the one the setting acts on: a process with two screens, as the network
                // part's with "Now", takes back the first's when it comes back (review c1 of W5's third part, screens,
                // m1: the second's end left the setting acting on no window).
                override fun onResume(owner: LifecycleOwner) {
                    window = activity.window
                    neverProtect = screenshotsForTests
                    val profile = Profile.on(activity)
                    excludeFromRecents(activity, profile)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) activity.window.decorView.filterTouchesWhenObscured = profile
                }

                // From the first moment the app starts to leave the screen: before Android takes the
                // recent apps' thumbnail, and also when the app comes back before it was stopped.
                override fun onPause(owner: LifecycleOwner) = protect()

                override fun onStop(owner: LifecycleOwner) {
                    protect()
                    ScreenWatch.stop(activity, watchers)
                    tasks.stopped(activity.isChangingConfigurations)
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    if (window === activity.window) window = null
                    screens -= activity
                }
            },
        )
    }

    /** Marks every task of the app excluded from Recents ([on]), or no longer. */
    fun excludeFromRecents(activity: ComponentActivity, on: Boolean) {
        activity.getSystemService(ActivityManager::class.java)?.appTasks?.forEach { task ->
            try {
                task.setExcludeFromRecents(on)
            } catch (e: IllegalArgumentException) {
                // The task ended meanwhile.
            }
        }
    }

    /** Ends every task of the app, as a wipe and a lock under the profile do (W9, part 1, the audit's minors). */
    fun finishTasks(context: android.content.Context) {
        context.getSystemService(ActivityManager::class.java)?.appTasks?.forEach { task ->
            try {
                task.finishAndRemoveTask()
            } catch (e: IllegalArgumentException) {
                // The task ended meanwhile.
            }
        }
    }

    /**
     * Ends the tasks a screen-off ends under ADR 0047's profile (decision 3, the row on Advanced's own lock), from the
     * receiver of `ACTION_SCREEN_OFF` in the process [what] names, on the main thread; debug builds log what it did under
     * [LAB_TAG] for the profile's check (scripts/verify-profile.sh).
     *
     * While the screen is still off, every task of the app, as [finishTasks]. Android may hand the broadcast over late,
     * once the screen is on again: from Android 14 on it holds the screen's broadcasts for a cached process until the
     * process is active again (its power manager's notifier sends them with `DEFERRAL_POLICY_UNTIL_ACTIVE`). On
     * 2026-12-12 CI's emulator handed one to the audit's frozen process as a network screen opened after the screen came
     * on again was starting, and the receiver ended that screen with every task (docs/ci-flakes.md; BH1 of DESIGN §13.3).
     * Such a screen-off ends every task of before, of either process, and never a screen opened since ([screenOffEnds]):
     * the task in front, while a screen of the app is in front, is the one being opened or brought back now, since that
     * is what hands the held broadcast over; any other task is of before. In the task in front, only this process's own
     * screens of before end ([ScreenTasks]), so that a network screen started with `FLAG_ACTIVITY_NEW_TASK`, which
     * Android puts on a task of the same affinity, stays when that task is the audit's of before (BH1, review 2).
     *
     * Two limits, stated in ADR 0047 (decisions 3 and 6, 2026-12-13): until the broadcast lands, a process Android holds
     * keeps its memory and its stopped screens of before, so that a screen of before brought back may draw before its
     * process ends it; and a receiver that runs once the screen is on again while the screen in front was not yet
     * stopped (a screen-off and screen-on within moments, the process in front, so nothing was held) keeps that screen.
     */
    fun finishTasksAtScreenOff(context: android.content.Context, what: String) {
        val late = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        val manager = context.getSystemService(ActivityManager::class.java) ?: return
        val inFront = manager.runningAppProcesses.orEmpty()
            .any { it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
        // Android lists the app's tasks most recent first: the one in front, while the app is, comes first.
        val listed = manager.appTasks.mapNotNull { task ->
            try {
                task to task.taskInfo?.taskId
            } catch (e: IllegalArgumentException) {
                null // The task ended meanwhile.
            }
        }
        val ends = screenOffEnds(late, inFront, listed.map { (_, id) -> if (id == null) TaskPlace.NEVER else tasks.place(id) })
        var ended = 0
        var trimmed = 0
        var kept = 0
        listed.forEachIndexed { index, (task, id) ->
            when (ends[index]) {
                ScreenOffEnd.TASK -> try {
                    task.finishAndRemoveTask()
                    ended++
                } catch (e: IllegalArgumentException) {
                    // The task ended meanwhile.
                }
                ScreenOffEnd.OWN_SCREENS -> {
                    screens.filter { it.taskId == id && !it.isFinishing }.forEach { it.finish() }
                    trimmed++
                }
                ScreenOffEnd.KEEP -> kept++
            }
            if (id != null && ends[index] != ScreenOffEnd.KEEP) tasks.forget(id)
        }
        if (!late) tasks.forgetAll()
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.i(LAB_TAG, "$what late=$late front=$inFront ended=$ended trimmed=$trimmed kept=$kept")
        }
    }

    /** The debug builds' tag of [finishTasksAtScreenOff]'s line. */
    const val LAB_TAG = "DatapavanScreenOff"

    /** Allows screenshots for [LIFT_MS], or until the app leaves the screen. */
    fun lift() {
        handler.removeCallbacks(restore)
        liftedFlow.value = true
        window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        handler.postDelayed(restore, LIFT_MS)
    }

    /** Protects the screen again, now. */
    fun protect() {
        handler.removeCallbacks(restore)
        liftedFlow.value = false
        val window = window ?: return
        if (neverProtect) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

/**
 * The app's tasks this process has had a screen in, for a screen-off Android handed over late
 * ([ScreenProtection.finishTasksAtScreenOff]; BH1): each task with the number of times the process had no screen started,
 * as it was when the process first had a screen in that task. A task first entered before the process last had none
 * started is from before then. Android holds a screen-off only for a process with no screen started, so one it hands over
 * late reaches the process after such a time, and a task entered since was opened after the screen came on again. A
 * screen stopped while its configuration changes (a rotation, a language) comes back at once, and is not such a time.
 * Each process has one, counted on the main thread from [ScreenProtection.attach]'s callbacks.
 */
internal class ScreenTasks {
    private var started = 0
    private var rests = 0
    private val seen = HashMap<Int, Int>()

    /** A screen of this process created in the task [task]. */
    fun shown(task: Int) {
        seen.putIfAbsent(task, rests)
    }

    /** A screen of this process started, in the task [task]. */
    fun started(task: Int) {
        shown(task)
        started++
    }

    /** A screen of this process stopped; [changing] while its configuration changes. */
    fun stopped(changing: Boolean) {
        started = maxOf(0, started - 1)
        if (started == 0 && !changing) rests++
    }

    /**
     * How this process stands to the task [task]: it had a screen there before it last had none started, only since, or
     * never. Never also holds a task of this process's own that Android restored after an earlier process ended: it holds
     * no state of before, since the audit's saved state is kept under `SessionMemory.session` (W9, part 3, the audit's
     * major 4), so a change to that key reaches this too.
     */
    fun place(task: Int): TaskPlace = when (val count = seen[task]) {
        null -> TaskPlace.NEVER
        else -> if (count < rests) TaskPlace.BEFORE else TaskPlace.SINCE
    }

    /** Forgets [task], ended or left with no screen of this process in it. */
    fun forget(task: Int) {
        seen.remove(task)
    }

    /** Forgets every task, all ended. */
    fun forgetAll() = seen.clear()
}

/** How a process stands to a task of the app ([ScreenTasks.place]). */
internal enum class TaskPlace { NEVER, BEFORE, SINCE }

/** What a screen-off does to one task of the app ([screenOffEnds]). */
internal enum class ScreenOffEnd {
    /** The task stays. */
    KEEP,

    /** The task ends, every screen in it. */
    TASK,

    /** Only this process's own screens in it end; another process's screen opened since stays. */
    OWN_SCREENS,
}

/**
 * What a screen-off does to each of the app's tasks, given as [places] in Android's order, most recent first (BH1). On
 * time ([late] false), every task ends. Once the screen is on again: a task this process first had a screen in since
 * stays; the first task stays while a screen of the app is in front ([inFront]), as the one being opened or brought back,
 * except this process's own screens of before in it; every other task is of before, of either process, and ends.
 */
internal fun screenOffEnds(late: Boolean, inFront: Boolean, places: List<TaskPlace>): List<ScreenOffEnd> =
    places.mapIndexed { index, place ->
        when {
            !late -> ScreenOffEnd.TASK
            place == TaskPlace.SINCE -> ScreenOffEnd.KEEP
            index == 0 && inFront -> if (place == TaskPlace.BEFORE) ScreenOffEnd.OWN_SCREENS else ScreenOffEnd.KEEP
            else -> ScreenOffEnd.TASK
        }
    }
