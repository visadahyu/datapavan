package org.visadahyu.datapavan.safety

import android.app.ActivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
                override fun onStart(owner: LifecycleOwner) = ScreenWatch.start(activity, watchers)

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
