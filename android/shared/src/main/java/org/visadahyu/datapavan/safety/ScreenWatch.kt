package org.visadahyu.datapavan.safety

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.RequiresApi
import java.util.function.Consumer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.shared.R

/**
 * ADR 0040 decision 1's notice of screenshots and screen recording (the threat model's fixes, M8; the audit's J11 and
 * m-g): from Android 14, Android tells an app whose screen was in a screenshot taken with the phone's keys or its
 * screenshot button (`DETECT_SCREEN_CAPTURE`); from Android 15, when its windows start or stop being visible in a
 * screen recording (`DETECT_SCREEN_RECORDING`). Each screen registers both while it is started ([ScreenProtection.attach],
 * so every screen of both processes notices), and the app says so calmly in a short message and on the audit's page
 * about its own copy, for the life of the process only. Nothing locks and nothing is sent.
 *
 * Android also shows its own line, "Datapavan detected this screenshot", in the screenshot's preview once an app
 * registered the callback. `adb shell screencap` and `screenrecord` reach neither callback.
 */
object ScreenWatch {
    private val recordingFlow = MutableStateFlow(false)
    private val screenshotsFlow = MutableStateFlow(0)

    /** Whether Android last said that this app's windows are visible in a screen recording. */
    val recording: StateFlow<Boolean> get() = recordingFlow.asStateFlow()

    /** How many screenshots Android said were taken of this process's screens since it started. */
    val screenshots: StateFlow<Int> get() = screenshotsFlow.asStateFlow()

    /** The screens of this process started now, on the main thread, as [start] and [stop] count them. */
    private var started = 0

    /** Registers [activity]'s callbacks while it is started; the observer calls [stop] at its stop. */
    fun start(activity: Activity, watchers: Watchers) {
        screenStarted()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Capture.register(activity, watchers)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) Recording.register(activity, watchers)
    }

    fun stop(activity: Activity, watchers: Watchers) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Capture.unregister(activity, watchers)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) Recording.unregister(activity, watchers)
        screenStopped()
    }

    internal fun screenStarted() {
        started += 1
    }

    /**
     * At the process's last screen stopped, nothing of it is on the screen, so nothing of it is recorded: the next
     * screen started says so again when a recording that began meanwhile shows it (the fix round's review, O m4).
     */
    internal fun screenStopped() {
        started = maxOf(0, started - 1)
        if (started == 0) recordingFlow.value = false
    }

    /** One screen's callbacks, made once with it, so that the same ones are taken off at its stop. */
    class Watchers internal constructor(internal val context: Context) {
        internal var capture: Any? = null
        internal var recording: Any? = null
    }

    fun watchers(context: Context) = Watchers(context.applicationContext)

    internal fun screenshot(context: Context) {
        screenshotsFlow.value += 1
        val text = if (ScreenProtection.lifted.value) R.string.screen_screenshot_lifted else R.string.screen_screenshot_protected
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    internal fun recorded(context: Context, visible: Boolean) {
        if (recordingNoticed(visible)) Toast.makeText(context, R.string.screen_recording_noticed, Toast.LENGTH_LONG).show()
    }

    /** Takes Android's word that this process's screens are [visible] in a recording; true when that is new. */
    internal fun recordingNoticed(visible: Boolean): Boolean {
        val was = recordingFlow.value
        recordingFlow.value = visible
        return visible && !was
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Capture {
        fun register(activity: Activity, watchers: Watchers) {
            val callback = watchers.capture as? Activity.ScreenCaptureCallback
                ?: Activity.ScreenCaptureCallback { screenshot(watchers.context) }.also { watchers.capture = it }
            activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
        }

        fun unregister(activity: Activity, watchers: Watchers) {
            (watchers.capture as? Activity.ScreenCaptureCallback)?.let(activity::unregisterScreenCaptureCallback)
        }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private object Recording {
        @Suppress("UNCHECKED_CAST")
        fun register(activity: Activity, watchers: Watchers) {
            val callback = watchers.recording as? Consumer<Int>
                ?: Consumer<Int> { state -> recorded(watchers.context, state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE) }
                    .also { watchers.recording = it }
            val state = activity.windowManager.addScreenRecordingCallback(activity.mainExecutor, callback)
            recorded(watchers.context, state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
        }

        @Suppress("UNCHECKED_CAST")
        fun unregister(activity: Activity, watchers: Watchers) {
            (watchers.recording as? Consumer<Int>)?.let(activity.windowManager::removeScreenRecordingCallback)
        }
    }
}
