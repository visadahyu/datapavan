package org.visadahyu.datapavan.network.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.util.Log
import java.util.concurrent.Executor
import org.visadahyu.datapavan.network.activity.EventsFollower
import org.visadahyu.datapavan.network.activity.StateTracker
import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.activity.UsageStates
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.SystemBroadcasts

/**
 * What the network part observes for the sensor log (ADR 0060, decision 1), in its own process while its tunnel runs,
 * with no permission of its own; the rules are [SensorLog]'s, [PhoneCall]'s and [Candidates]', this only asks Android:
 *
 * - Android's list of recordings, and each camera's "unavailable" and "available", which name no app;
 * - the audio mode, for the phone's own call: its listener from Android 12; on 10 and 11 the mode at each of these
 *   events and, since a call begins and ends between them, at each change of the state of the phone's calls, which Android
 *   tells there with no permission [code: `TelephonyRegistry.checkListenerPermission`, android10- and android11-release].
 *   The number that comes with it is empty without the call log's permission, which Advanced never asks for, and is never
 *   looked at;
 * - the screen's broadcasts, and the lock at each event;
 * - the usage events, by the readings [StateTracker] makes for the engine: one is asked for after each session's start,
 *   and none at its end, since the app that records is the same throughout.
 *
 * Event-driven: no alarm, no wake, no timer that repeats. It lives as long as the tunnel, and the log with it.
 */
internal class SensorWatch(service: Context) : EventsFollower {
    /** The application's context only, which lives as long as the process: [current] keeps this while the tunnel runs. */
    private val context: Context = service.applicationContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    /**
     * A thread of its own, on which Android is asked and answers, so that nothing on the main thread delays the times taken
     * here, nor this the tunnel's start.
     */
    private val thread = HandlerThread("network-sensors")
    private val handler by lazy { Handler(thread.looper) }

    /** Guards itself, [call] and [running]; what is asked of Android is asked outside it. */
    private val log = SensorLog()
    private val call = PhoneCall(toldEveryMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
    private var running = false

    /** The apps by the usage events, the tracker's thread's own. */
    private val timeline = UsageTimeline()

    @Volatile
    private var tracker: StateTracker? = null

    @Volatile
    private var seesMicrophone = false

    @Volatile
    private var seesCameras = false

    /** Set behind Android's first answers of the cameras ([watch]). This and the listeners: the handler's thread only. */
    private var camerasTold = false

    private val recordings = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>?) = recordings(configs.orEmpty(), already = false)
    }

    private val availability = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) = camera(cameraId, inUse = false)
        override fun onCameraUnavailable(cameraId: String) = camera(cameraId, inUse = true)
    }

    /** The mode's listener, Android 12 and later: held as Any, since its type is missing before. */
    private var modes: Any? = null

    /** The listener of the phone's calls, Android 10 and 11 only. */
    @Suppress("DEPRECATION")
    private var calls: PhoneStateListener? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val at = moment()
            synchronized(log) { if (running) log.screen(at, on = intent.action == Intent.ACTION_SCREEN_ON) }
        }
    }

    /** Begins with [tracker]'s readings. Main thread. */
    fun start(tracker: StateTracker) {
        this.tracker = tracker
        // Before the switch is read, so that a change of it from here on reaches this ([follow]).
        current = this
        val at = moment()
        val profile = Profile.on(context)
        synchronized(log) {
            log.begin(at, profile, call.mode(at.mode, at.elapsed))
            running = true
        }
        // The screen first: one that turns off from here on is told.
        SystemBroadcasts.register(context, screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        thread.start()
        handler.post(::watch)
    }

    /**
     * Has Android tell of the call, the recordings and the cameras, on [handler]'s thread, where it then tells them: so
     * what is read here once each is registered comes before any change of it.
     */
    private fun watch() {
        watchCalls()
        seesMicrophone = watched("the recordings") {
            audio.registerAudioRecordingCallback(recordings, handler)
            recordings(audio.activeRecordingConfigurations.orEmpty(), already = true)
        }
        seesCameras = watched("the cameras") {
            // Android answers with every camera's state at once: what it says ahead of the mark was in use before.
            cameras.registerAvailabilityCallback(availability, handler)
            handler.post { camerasTold = true }
        }
    }

    /** Android tells of [what] from now on: false where it refused, which the screens say as "not seen". */
    private fun watched(what: String, register: () -> Unit): Boolean = try {
        register()
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Android does not tell of $what", e)
        false
    }

    /** The phone's own call: the mode's listener, or before Android 12 the state of the phone's calls. */
    // The state needs READ_PHONE_STATE from Android 12 on, where it is not asked: before, no permission (the class's note).
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private fun watchCalls() {
        val executor = Executor { handler.post(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { mode(it) }
            if (watched("the audio mode") { audio.addOnModeChangedListener(executor, listener) }) modes = listener
            // A change since the log began and before the listener.
            mode(audio.mode)
        } else {
            val listener = object : PhoneStateListener(executor) {
                override fun onCallStateChanged(state: Int, phoneNumber: String?) = callState(state != TelephonyManager.CALL_STATE_IDLE)
            }
            val phone = context.getSystemService(TelephonyManager::class.java) ?: return
            if (watched("the phone's calls") { phone.listen(listener, PhoneStateListener.LISTEN_CALL_STATE) }) calls = listener
        }
    }

    /** Ends with the tunnel: nothing more is told, and what was held goes with this. Main thread. */
    fun stop() {
        synchronized(log) {
            if (!running) return
            running = false
        }
        if (current === this) current = null
        tracker = null
        context.unregisterReceiver(screen)
        handler.post(::unwatch)
        // What is posted already, the line above last, still runs.
        thread.quitSafely()
    }

    /** Undoes [watch], on the same thread. */
    @Suppress("DEPRECATION")
    private fun unwatch() {
        audio.unregisterAudioRecordingCallback(recordings)
        cameras.unregisterAvailabilityCallback(availability)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modes as? AudioManager.OnModeChangedListener)?.let { audio.removeOnModeChangedListener(it) }
        }
        calls?.let { context.getSystemService(TelephonyManager::class.java)?.listen(it, PhoneStateListener.LISTEN_NONE) }
    }

    /**
     * Forgets the log, with the engine's live view: at each screen-off and screen-on under ADR 0047's profile, and at a
     * wipe ([org.visadahyu.datapavan.network.NetworkProcess]). Done when it returns, so that "Now" opens on nothing earlier.
     */
    fun clear() {
        val at = moment()
        val named = named()
        synchronized(log) {
            if (!running) return
            timeline.forget(at.wall)
            log.clear(at, named)
        }
        ask()
    }

    /** ADR 0047's switch is [profile] now: turned on, what was held goes at once. */
    fun follow(profile: Boolean) {
        val at = moment()
        val named = named()
        synchronized(log) {
            if (!running) return
            if (profile && !log.profile) timeline.forget(at.wall)
            log.follow(at, profile, named)
        }
        ask()
    }

    /** The log now, for the network part's screens and its summary, from any thread; null once the tunnel stopped. */
    fun snapshot(): SensorSnapshot? {
        val at = moment()
        return synchronized(log) { if (running) log.snapshot(at, seesMicrophone, seesCameras) else null }
    }

    private fun recordings(configs: List<AudioRecordingConfiguration>, already: Boolean) {
        val at = moment()
        val named = named()
        val listed = configs.map { SensorLog.Recording(it.clientAudioSessionId, it.clientAudioSource, it.isClientSilenced) }
        synchronized(log) {
            if (!running) return
            log.call(at, call.mode(at.mode, at.elapsed))
            log.recordings(at, listed, named, already)
        }
        ask()
    }

    private fun camera(id: String, inUse: Boolean) {
        val at = moment()
        val named = named()
        synchronized(log) {
            if (!running) return
            log.call(at, call.mode(at.mode, at.elapsed))
            log.camera(at, id, inUse, named, already = !camerasTold)
        }
        ask()
    }

    private fun mode(mode: Int) {
        val at = moment()
        synchronized(log) { if (running) log.call(at, call.mode(mode, at.elapsed)) }
    }

    /**
     * Android 10 and 11: a call of the phone's rings or runs ([any]), or none. Android tells this a moment before it sets
     * the mode, so the mode is read once more after that moment.
     */
    private fun callState(any: Boolean) {
        val at = moment()
        synchronized(log) {
            if (!running) return
            call.state(any, at.elapsed)
            log.call(at, call.mode(at.mode, at.elapsed))
        }
        if (any) handler.postDelayed({ mode(audio.mode) }, MODE_AFTER_STATE_MS)
    }

    private fun moment() = Moment(
        wall = System.currentTimeMillis(),
        elapsed = SystemClock.elapsedRealtime(),
        interactive = power.isInteractive,
        locked = keyguard.isKeyguardLocked,
        mode = audio.mode,
    )

    /** The assistant, the apps with an accessibility service on and the keyboard, where Android lets an app read them. */
    private fun named() = Named(
        assistant = packages("assistant").firstOrNull() ?: packages("voice_interaction_service").firstOrNull(),
        accessibility = packages(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).toSet(),
        keyboard = packages(Settings.Secure.DEFAULT_INPUT_METHOD).firstOrNull(),
    )

    /** The packages of a secure setting that names components, `package/class:package/class`. */
    private fun packages(setting: String): List<String> = try {
        Settings.Secure.getString(context.contentResolver, setting)
    } catch (e: SecurityException) {
        null
    }.orEmpty().split(':').map { it.substringBefore('/') }.filter { it.isNotBlank() }

    /** Asks the tracker for the reading the next question waits for, if one does. Any thread. */
    private fun ask() {
        val next = synchronized(log) { if (running) log.nextQuestion() else null } ?: return
        tracker?.wantedFor(next)
    }

    override fun read(events: List<UsageStates.Event>, until: Long, bootedAt: Long, screenOn: Boolean) = followed {
        timeline.oldest = synchronized(log) { log.oldestQuestion() }
        timeline.read(events, until, bootedAt, screenOn)
        val phone = Granted(context)
        log.answer(until, locked = { synchronized(log) { it() } }) { question -> Candidates.infer(question, timeline::around, phone) }
        ask()
    }

    override fun unknown(why: Int) = followed {
        timeline.unknown()
        synchronized(log) { log.unknown(if (why == States.LOCKED) Basis.LOCKED else Basis.NO_ACCESS) }
    }

    override fun clockSetBack(at: Long, by: Long) = followed {
        timeline.setBack(at, by)
        val now = moment()
        synchronized(log) { log.setBack(now) }
    }

    /** On the tracker's thread, while this runs: a failure here is logged and never takes the engine's reading with it. */
    private fun followed(work: () -> Unit) {
        if (!synchronized(log) { running }) return
        try {
            work()
        } catch (e: RuntimeException) {
            Log.w(TAG, "A reading did not reach the sensor log", e)
        }
    }

    /** What the ranking asks of Android, each once a reading. */
    private class Granted(private val context: Context) : Phone {
        private val grants = HashMap<Pair<String, SensorKind>, Boolean>()
        private val declared = HashMap<Service, Int>()

        override val own: String get() = context.packageName

        override fun granted(app: String, kind: SensorKind): Boolean = grants.getOrPut(app to kind) {
            val permission = if (kind == SensorKind.MICROPHONE) Manifest.permission.RECORD_AUDIO else Manifest.permission.CAMERA
            context.packageManager.checkPermission(permission, app) == PackageManager.PERMISSION_GRANTED
        }

        override fun types(service: Service): Int = declared.getOrPut(service) {
            try {
                context.packageManager.getServiceInfo(ComponentName(service.app, service.className), PackageManager.MATCH_DISABLED_COMPONENTS)
                    .foregroundServiceType
            } catch (e: PackageManager.NameNotFoundException) {
                0
            }
        }
    }

    companion object {
        private const val TAG = "NetworkSensors"

        /** How long after the state of the phone's calls changed the mode is read again, Android 10 and 11 only. */
        private const val MODE_AFTER_STATE_MS = 1_000L

        /** The running tunnel's watch, for the profile's clears and the screens; null while none runs. */
        // It holds the application's context alone, which outlives no process.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        var current: SensorWatch? = null
            private set
    }
}
