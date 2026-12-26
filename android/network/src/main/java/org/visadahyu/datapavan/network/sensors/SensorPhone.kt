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
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import java.util.concurrent.Executor
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.record.RecordAnswer
import org.visadahyu.datapavan.record.RecordedOp
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.SystemBroadcasts

/** What Android tells [SensorWatch] of, each on the phone's own thread for it but the screen, on the main thread. */
internal interface SensorEvents {
    /** Every recording Android lists now; [already], as the watch begins. */
    fun recordings(listed: List<SensorLog.Recording>, already: Boolean)

    /** Camera [id] became unavailable ([inUse]) or available; [already], what was so as the watch begins. */
    fun camera(id: String, inUse: Boolean, already: Boolean)

    /** The audio mode is [mode] now (Android 12 and later). */
    fun mode(mode: Int)

    /** A call rings or runs ([any]), or none (Android 10 and 11). */
    fun calls(any: Boolean)

    fun screen(on: Boolean)

    /** The phone was unlocked. */
    fun unlocked()

    /** Whether Android took the watch of the recordings, and of the cameras. */
    fun sees(microphone: Boolean, cameras: Boolean)
}

/** Android, as [SensorWatch] asks it: [AndroidPhone] on the phone, one made up in the JVM tests. */
internal interface SensorPhone : Phone {
    /** Whether Android tells every change of the audio mode: from Android 12. */
    val toldEveryMode: Boolean

    fun moment(): Moment

    /** The times of [moment] alone, for which Android is asked nothing: the rest of it is not to be read. */
    fun times(): Moment = moment()

    /** The assistant, the apps with an accessibility service on and the keyboard, where Android lets an app read them. */
    fun named(): Named

    /** ADR 0047's switch, as the disk holds it. */
    fun profile(): Boolean

    /** The cameras there are now; null where Android does not say. */
    fun cameras(): Set<String>?

    /** Android's API level, and the phone's user that Datapavan runs for: what Android's record means goes by them ([Naming]). */
    val sdk: Int
    val user: Int

    /**
     * Reads Android's own record of the last uses of [kind]'s sensor by every app, once, and tells [then] what came of it, both on a thread of its own: a
     * reading took up to 0.2 s, and the next change's time would be late by it.
     */
    fun record(kind: SensorKind, then: (RecordRead) -> Unit)

    /** Tells [events] of each change from now on, what runs already first. Main thread. */
    fun watch(events: SensorEvents)

    /** Tells of nothing more. Main thread. */
    fun unwatch()

    /** Runs [work] in [ms] on the thread the changes are told on, if the watch still runs then. */
    fun later(ms: Long, work: () -> Unit)
}

/**
 * The phone itself, with no permission of the network part's own (ADR 0060, decision 1):
 * - Android's list of recordings, and each camera's "unavailable" and "available", which name no app;
 * - the audio mode's listener, from Android 12; on 10 and 11 the state of the phone's calls, which Android tells there
 *   with no permission [code: `TelephonyRegistry.checkListenerPermission`, android10- and android11-release]. The number that
 *   comes with it is empty without the call log's permission, which Advanced never asks for, and is never looked at;
 * - the screen's broadcasts.
 *
 * And with the optional mode on, Android's own record of the microphone's and the cameras' last uses ([record]; ADR 0060, decision 4).
 */
internal class AndroidPhone(service: Context) : SensorPhone {
    /** The application's context only, which lives as long as the process. */
    private val context: Context = service.applicationContext
    private val audio = context.getSystemService(AudioManager::class.java)
    private val cameraService = context.getSystemService(CameraManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    /**
     * A thread of its own, on which Android is asked and answers, so that nothing on the main thread delays the times taken
     * here, nor this the tunnel's start.
     */
    private val thread = HandlerThread("network-sensors")
    private val handler by lazy { Handler(thread.looper) }

    /** The thread Android's record is read on, begun with the first reading. */
    private val recordThread = lazy { HandlerThread("network-record").apply { start() } }
    private val recordHandler by lazy { Handler(recordThread.value.looper) }
    private val androidRecord by lazy { AndroidRecord.of(context) }

    override val sdk: Int get() = Build.VERSION.SDK_INT
    override val user: Int get() = Process.myUid() / Naming.PER_USER

    override fun record(kind: SensorKind, then: (RecordRead) -> Unit) {
        recordHandler.post {
            val answer = androidRecord.all(if (kind == SensorKind.MICROPHONE) RecordedOp.MICROPHONE else RecordedOp.CAMERA)
            then(
                when (answer) {
                    is RecordAnswer.Read -> Reading(answer.accesses, System.currentTimeMillis(), SystemClock.elapsedRealtime())
                    RecordAnswer.Failed -> RecordRead.Failed
                    RecordAnswer.NotHeld, RecordAnswer.Refused, RecordAnswer.Unknown -> RecordRead.Off
                },
            )
        }
    }

    override val own: String get() = context.packageName
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    override val toldEveryMode: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** What [watch] registered, for [unwatch]; the handler's thread only, but the receivers of the screen and of the unlock. */
    private var recordings: AudioManager.AudioRecordingCallback? = null
    private var availability: CameraManager.AvailabilityCallback? = null
    private var screen: BroadcastReceiver? = null
    private var unlock: BroadcastReceiver? = null

    /** The mode's listener, Android 12 and later: held as Any, since its type is missing before. */
    private var modes: Any? = null

    @Suppress("DEPRECATION")
    private var calls: PhoneStateListener? = null

    /** Set behind Android's first answers of the cameras. The handler's thread only. */
    private var camerasTold = false

    override fun moment() = Moment(
        wall = System.currentTimeMillis(),
        elapsed = SystemClock.elapsedRealtime(),
        interactive = power.isInteractive,
        locked = keyguard.isKeyguardLocked,
        mode = audio.mode,
    )

    override fun times() = Moment(System.currentTimeMillis(), SystemClock.elapsedRealtime(), interactive = true, locked = false, mode = PhoneCall.NORMAL)

    override fun named() = Named(
        assistant = packages("assistant").firstOrNull() ?: packages("voice_interaction_service").firstOrNull(),
        accessibility = packages(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).toSet(),
        keyboard = packages(Settings.Secure.DEFAULT_INPUT_METHOD).firstOrNull(),
        record = AndroidRecord.on(context),
    )

    /** The packages of a secure setting that names components, `package/class:package/class`. */
    private fun packages(setting: String): List<String> = try {
        Settings.Secure.getString(context.contentResolver, setting)
    } catch (e: SecurityException) {
        null
    }.orEmpty().split(':').map { it.substringBefore('/') }.filter { it.isNotBlank() }

    override fun profile(): Boolean = Profile.on(context)

    override fun cameras(): Set<String>? = try {
        cameraService.cameraIdList.toSet()
    } catch (e: CameraAccessException) {
        null
    }

    override fun granted(app: String, kind: SensorKind): Boolean {
        val permission = if (kind == SensorKind.MICROPHONE) Manifest.permission.RECORD_AUDIO else Manifest.permission.CAMERA
        return context.packageManager.checkPermission(permission, app) == PackageManager.PERMISSION_GRANTED
    }

    override fun types(service: Service): Int = try {
        context.packageManager.getServiceInfo(ComponentName(service.app, service.className), PackageManager.MATCH_DISABLED_COMPONENTS)
            .foregroundServiceType
    } catch (e: PackageManager.NameNotFoundException) {
        0
    }

    override fun later(ms: Long, work: () -> Unit) {
        handler.postDelayed(work, ms)
    }

    override fun watch(events: SensorEvents) {
        // The screen first: one that turns off from here on is told.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = events.screen(on = intent.action == Intent.ACTION_SCREEN_ON)
        }
        SystemBroadcasts.register(context, receiver, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        screen = receiver
        // SystemUI sends this one, from its own process ([SystemBroadcasts.register]).
        val present = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = events.unlocked()
        }
        SystemBroadcasts.register(context, present, IntentFilter(Intent.ACTION_USER_PRESENT), exported = true)
        unlock = present
        thread.start()
        handler.post { register(events) }
    }

    /**
     * Has Android tell of the call, the recordings and the cameras, on [handler]'s thread, where it then tells them: so
     * what is read here once each is registered comes before any change of it.
     */
    private fun register(events: SensorEvents) {
        registerCalls(events)
        val microphone = took("the recordings") {
            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>?) = events.recordings(listed(configs), already = false)
            }
            audio.registerAudioRecordingCallback(callback, handler)
            recordings = callback
            events.recordings(listed(audio.activeRecordingConfigurations), already = true)
        }
        val cameras = took("the cameras") {
            val callback = object : CameraManager.AvailabilityCallback() {
                override fun onCameraAvailable(cameraId: String) = events.camera(cameraId, inUse = false, already = !camerasTold)
                override fun onCameraUnavailable(cameraId: String) = events.camera(cameraId, inUse = true, already = !camerasTold)
            }
            // Android answers with every camera's state at once: what it says ahead of the mark was in use before.
            cameraService.registerAvailabilityCallback(callback, handler)
            availability = callback
            handler.post { camerasTold = true }
        }
        events.sees(microphone, cameras)
    }

    private fun listed(configs: List<AudioRecordingConfiguration>?) =
        configs.orEmpty().map { SensorLog.Recording(it.clientAudioSessionId, it.clientAudioSource, it.isClientSilenced) }

    /** Android tells of [what] from now on: false where it refused, which the screens say as "not seen". */
    private fun took(what: String, register: () -> Unit): Boolean = try {
        register()
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Android does not tell of $what", e)
        false
    }

    // The state needs READ_PHONE_STATE from Android 12 on, where it is not asked: before, no permission (the class's note).
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private fun registerCalls(events: SensorEvents) {
        val executor = Executor { handler.post(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { events.mode(it) }
            if (took("the audio mode") { audio.addOnModeChangedListener(executor, listener) }) modes = listener
            // A change since the log began and before the listener.
            events.mode(audio.mode)
        } else {
            val listener = object : PhoneStateListener(executor) {
                override fun onCallStateChanged(state: Int, phoneNumber: String?) = events.calls(any = state != TelephonyManager.CALL_STATE_IDLE)
            }
            val phone = context.getSystemService(TelephonyManager::class.java) ?: return
            if (took("the phone's calls") { phone.listen(listener, PhoneStateListener.LISTEN_CALL_STATE) }) calls = listener
        }
    }

    override fun unwatch() {
        listOfNotNull(screen, unlock).forEach { context.unregisterReceiver(it) }
        screen = null
        unlock = null
        handler.post(::unregister)
        // What is posted already, the line above last, still runs.
        thread.quitSafely()
        if (recordThread.isInitialized()) recordThread.value.quitSafely()
    }

    /** Undoes [register], on the same thread. */
    @Suppress("DEPRECATION")
    private fun unregister() {
        recordings?.let { audio.unregisterAudioRecordingCallback(it) }
        availability?.let { cameraService.unregisterAvailabilityCallback(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modes as? AudioManager.OnModeChangedListener)?.let { audio.removeOnModeChangedListener(it) }
        }
        calls?.let { context.getSystemService(TelephonyManager::class.java)?.listen(it, PhoneStateListener.LISTEN_NONE) }
    }

    private companion object {
        const val TAG = "NetworkSensors"
    }
}
