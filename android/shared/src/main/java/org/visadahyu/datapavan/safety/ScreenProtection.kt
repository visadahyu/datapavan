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
     * Such a screen-off ends only the tasks this process had a screen in before it last had none started ([ScreenTasks]):
     * those of before the screen went off, since a process Android held the broadcast for showed nothing then. A task it
     * first had a screen in since was opened after the screen came on again, and stays. A task it never had a screen in
     * is the other process's, whose own receiver ends it as its own screen-off reaches it (`NetworkProcess.ScreenWatch`,
     * a missed one at the screen-on after it included).
     */
    fun finishTasksAtScreenOff(context: android.content.Context, what: String) {
        val late = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        val before = tasks.before()
        var ended = 0
        var kept = 0
        context.getSystemService(ActivityManager::class.java)?.appTasks?.forEach { task ->
            try {
                if (!late || task.taskInfo?.taskId in before) {
                    task.finishAndRemoveTask()
                    ended++
                } else {
                    kept++
                }
            } catch (e: IllegalArgumentException) {
                // The task ended meanwhile.
            }
        }
        if (late) tasks.forget(before) else tasks.forgetAll()
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Log.i(LAB_TAG, "$what late=$late ended=$ended kept=$kept")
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

    /** The tasks this process had a screen in before it last had none started. */
    fun before(): Set<Int> = seen.filterValues { it < rests }.keys.toSet()

    /** Forgets [tasks], ended. */
    fun forget(tasks: Set<Int>) {
        seen.keys.removeAll(tasks)
    }

    /** Forgets every task, all ended. */
    fun forgetAll() = seen.clear()
}
