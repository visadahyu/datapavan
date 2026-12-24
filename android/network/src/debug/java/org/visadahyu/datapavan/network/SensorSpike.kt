package org.visadahyu.datapavan.network

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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
import android.provider.Settings
import java.io.PrintWriter
import java.util.concurrent.Executor
import org.visadahyu.datapavan.network.sensors.Pieces
import org.visadahyu.datapavan.network.sensors.SensorPhone
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.sensorspike.AheadPhone
import org.visadahyu.datapavan.network.sensorspike.KeptPieces
import org.visadahyu.datapavan.network.sensorspike.MadeDay
import org.visadahyu.datapavan.network.sensorspike.Candidates
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.sensorspike.ProductDump
import org.visadahyu.datapavan.network.sensorspike.SensorFormat
import org.visadahyu.datapavan.network.sensorspike.SensorLog
import org.visadahyu.datapavan.network.sensorspike.UsageView
import org.visadahyu.datapavan.safety.SystemBroadcasts

/**
 * Debug builds only: BH2's feasibility spike of the sensor log (DESIGN §13.3, BH2; ADR 0060, decision 1), in the
 * network part's own process, which Android binds as a foreground service while the tunnel runs, so that the spike
 * measures the callbacks where the product will receive them. Release builds carry a no-op (src/release), and the
 * release APK check refuses its names. Driven through the service's dump by lab/sensor-log/run.sh:
 *
 * - `sensor-start`: registers, with no permission, Android's recording callback and the cameras' availability and
 *   torch callbacks, the audio mode's listener (Android 12 and later; before it the mode is read at each callback),
 *   and the screen's broadcasts, all on a thread of its own, and reads the recordings and cameras already in use; prints
 *   `sensor-started sdk=N redact=true|false named=...` and how each candidate source read (`sensor-sources`); with
 *   `named=a,b`, those packages are named on a phone too (the call apps of the Galaxy A56's session, run.sh --calls);
 * - `sensor-dump`: every session (`sensor-session`, [SensorFormat.session]) and the timeline (`sensor-mode`,
 *   `sensor-screen`, `sensor-torch`, `sensor-camera`, `sensor-recordings`);
 * - `sensor-clear`: forgets them; `sensor-stop`: unregisters everything; the service's end stops it too;
 * - `sensor-log`: the product's own log, which runs with the tunnel and needs no start ([SensorWatch]), in the same words
 *   ([ProductDump]), so that the lab's check holds it to the spike's criteria (lab/sensor-log/run.sh, `product/`);
 * - `sensor-history`: what that log has sealed into the history by then, read back;
 * - on an emulator alone, for the check of the product's screen (check_pages.py): `sensor-ahead=MS`, that log's clock set on
 *   ([AheadPhone]), and `sensor-made-day`, a made-up day sealed into the history ([MadeDay]);
 * - `sensor-ops-read`, and `sensor-start ops`: BH3's spike of Android's own record of use beside the log ([OpsSpike]).
 *
 * At each session's open and close it reads, once, the usage events since its last reading (usage access, which
 * Advanced holds), the screen, the lock and the mode, and ranks the candidates ([Candidates]). No timer and no wake.
 * On a phone (not an emulator) every package not the project's own, or not one `sensor-start named=` names, is shown as
 * `other`, so that a dump from the lab's phone names no other app (the A40's rules); on an emulator, which holds nothing
 * of anyone's, all are named.
 */
internal object SensorSpike {
    const val PREFIX = "sensor-"
    private const val AHEAD = "sensor-ahead="

    /** The observer while it runs; it holds the application's context only, which lives as long as the process. */
    @SuppressLint("StaticFieldLeak")
    private var running: Running? = null

    /** The pieces the product's log tells of, held for `sensor-log`: a new tunnel's log begins anew. */
    @Volatile
    private var kept = KeptPieces()

    /** The phone as the product's log asks it, whose clock the lab can set on (`sensor-ahead`). */
    @Volatile
    private var ahead: AheadPhone? = null

    fun phone(phone: SensorPhone): SensorPhone = AheadPhone(phone).also { ahead = it }

    /** Who hears the product's log piece by piece: in a release build nobody does. */
    fun pieces(): Pieces = KeptPieces().also { kept = it }

    fun dump(context: Context, args: List<String>, writer: PrintWriter): Unit = synchronized(this) {
        if ("sensor-log" in args) {
            val named = SensorFormat.named(args)
            val name = { app: String -> if (emulator()) app else SensorFormat.redacted(app, named) }
            val watch = SensorWatch.current
            val now = watch?.snapshot()
            if (now == null) writer.println("sensor-not-running") else {
                val (pieces, dropped) = watch.still { kept.shown() to kept.dropped }
                ProductDump.lines(pieces, dropped, now, name).forEach(writer::println)
            }
        }
        args.firstOrNull { it.startsWith(AHEAD) }?.removePrefix(AHEAD)?.toLongOrNull()?.takeIf { it > 0 }?.let { ms ->
            // On an emulator alone: a phone's log keeps its own time.
            val clock = ahead.takeIf { emulator() }
            if (clock == null) writer.println("sensor-not-running") else {
                clock.ahead += ms
                writer.println("sensor-ahead ${clock.ahead}")
            }
        }
        if ("sensor-made-day" in args) {
            if (!emulator()) writer.println("sensor-refused why=not-an-emulator") else {
                val (day, rows) = MadeDay.seal(context.applicationContext)
                writer.println("sensor-made-day $day rows=$rows")
            }
        }
        if ("sensor-history" in args) history(context.applicationContext, args, writer)
        if ("sensor-ops-read" in args) OpsSpike.read(context.applicationContext, args, !emulator(), SensorFormat.named(args), writer)
        if ("sensor-start" in args) {
            if (running == null) {
                running = Running(context.applicationContext, SensorFormat.named(args), besideRecord = "ops" in args).also { it.start() }
            }
            running?.started(writer)
        }
        if ("sensor-dump" in args) {
            val now = running
            if (now == null) writer.println("sensor-not-running") else now.lines().forEach(writer::println)
        }
        if ("sensor-clear" in args) {
            running?.clear()
            writer.println("sensor-cleared")
        }
        if ("sensor-stop" in args) {
            stop()
            writer.println("sensor-stopped")
        }
    }

    /** What the product's log has sealed into the history by now, today's and yesterday's rows read back. */
    private fun history(context: Context, args: List<String>, writer: PrintWriter) {
        val named = SensorFormat.named(args)
        val log = ConnectionLog.of(context)
        // An empty batch, with which what is due goes, whether or not an app was online meanwhile.
        log.write(ByteArray(0))
        val read = listOf(log.today() - 1, log.today()).map { it to log.sensors(it) }
        // The local day now, and how far it is from UTC, so that the check can tell a row's day and whether it is over.
        val offset = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())
        writer.println("sensor-history ${if (read.any { it.second == null }) "locked" else "open"} today=${log.today()} offset_ms=$offset")
        for ((day, rows) in read) rows.orEmpty().forEach { row ->
            ProductDump.row(day, row) { app -> if (emulator()) app else SensorFormat.redacted(app, named) }.forEach(writer::println)
        }
    }

    /** Ends the spike's observer, if it runs: at `sensor-stop`, and when the network part's service ends. */
    fun stop(): Unit = synchronized(this) {
        running?.stop()
        running = null
    }

    private class Running(private val app: Context, private val named: Set<String>, besideRecord: Boolean) {
        private val thread = HandlerThread("sensor-spike").apply { start() }
        private val handler = Handler(thread.looper)
        private val executor = Executor { handler.post(it) }
        private val audio = app.getSystemService(AudioManager::class.java)
        private val cameras = app.getSystemService(CameraManager::class.java)
        private val power = app.getSystemService(PowerManager::class.java)
        private val keyguard = app.getSystemService(KeyguardManager::class.java)
        private val usage = app.getSystemService(UsageStatsManager::class.java)
        private val log = SensorLog()
        private val view = UsageView()
        private val redact = !emulator()
        private var readUntil = 0L
        private val seenAtEdge = HashSet<UsageView.Event>()
        private var usageState = "unread"

        /** BH3's spike: Android's own record read beside the sessions, where `sensor-start ops` asked for it. */
        private val record: OpsSpike.Beside? = if (besideRecord) OpsSpike.Beside(app, redact, named, ::note) else null

        private val recordings = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>?) =
                recordingsNow(configs.orEmpty(), atStart = false)
        }

        private val availability = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) = camera(cameraId, available = true)
            override fun onCameraUnavailable(cameraId: String) = camera(cameraId, available = false)
        }

        private val torch = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) =
                note("sensor-torch at=${System.currentTimeMillis()} camera=$cameraId state=${if (enabled) "on" else "off"}")

            override fun onTorchModeUnavailable(cameraId: String) =
                note("sensor-torch at=${System.currentTimeMillis()} camera=$cameraId state=unavailable")
        }

        /** The mode's listener, Android 12 and later only: held as Any, since its type is missing before. */
        private var modes: Any? = null

        private val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val event = when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> "on"
                    Intent.ACTION_SCREEN_OFF -> "off"
                    Intent.ACTION_USER_PRESENT -> "present"
                    else -> return
                }
                note("sensor-screen at=${System.currentTimeMillis()} event=$event")
            }
        }
        private val present = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = screen.onReceive(context, intent)
        }
        private var started = false

        /** Whether the cameras' callback has been registered a moment: the first answers say what was in use before. */
        @Volatile
        private var registered = false

        fun start() {
            handler.post {
                synchronized(log) {
                    readUsage(System.currentTimeMillis() - INITIAL_READ_MS)
                    note("sensor-mode at=${System.currentTimeMillis()} mode=${SensorFormat.mode(audio.mode)} by=start")
                }
                recordingsNow(audio.activeRecordingConfigurations, atStart = true)
            }
            audio.registerAudioRecordingCallback(recordings, handler)
            cameras.registerAvailabilityCallback(availability, handler)
            // Android answers a new availability callback at once with every camera's state, on the handler's thread:
            // what it says before this mark was in use before the observer started.
            handler.post { registered = true }
            cameras.registerTorchCallback(torch, handler)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = AudioManager.OnModeChangedListener { mode ->
                    note("sensor-mode at=${System.currentTimeMillis()} mode=${SensorFormat.mode(mode)} by=listener")
                }
                audio.addOnModeChangedListener(executor, listener)
                modes = listener
            }
            SystemBroadcasts.register(app, screen, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
            // SystemUI sends USER_PRESENT from its own process (SystemBroadcasts.register).
            SystemBroadcasts.register(app, present, IntentFilter(Intent.ACTION_USER_PRESENT), exported = true)
            started = true
            record?.start()
        }

        fun started(writer: PrintWriter) {
            writer.println("sensor-started sdk=${Build.VERSION.SDK_INT} redact=$redact named=${named.sorted().joinToString(",").ifEmpty { "-" }}")
            val assistant = secure("assistant")
            val voice = secure("voice_interaction_service")
            val keyboard = secure(Settings.Secure.DEFAULT_INPUT_METHOD)
            val accessibility = secure(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            writer.println(
                "sensor-sources assistant=${read(assistant)} voice_interaction=${read(voice)} keyboard=${read(keyboard)} " +
                    "accessibility=${read(accessibility)} usage=$usageState",
            )
        }

        fun stop() {
            record?.stop()
            audio.unregisterAudioRecordingCallback(recordings)
            cameras.unregisterAvailabilityCallback(availability)
            cameras.unregisterTorchCallback(torch)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (modes as? AudioManager.OnModeChangedListener)?.let { audio.removeOnModeChangedListener(it) }
            }
            if (started) {
                app.unregisterReceiver(screen)
                app.unregisterReceiver(present)
            }
            thread.quitSafely()
        }

        fun clear() = synchronized(log) { log.clear() }

        fun lines(): List<String> {
            // Asked before the log is held: the record's thread notes its lines in the log.
            val readings = record?.lines().orEmpty()
            return synchronized(log) { log.lines(::name) } + readings
        }

        private fun name(app: String) = if (redact) SensorFormat.redacted(app, named) else app

        private fun note(line: String) = synchronized(log) { log.note(line) }

        private fun recordingsNow(configs: List<AudioRecordingConfiguration>, atStart: Boolean) {
            val time = System.currentTimeMillis()
            val now = configs.map { SensorLog.Recording(it.clientAudioSessionId, it.clientAudioSource, it.isClientSilenced) }
            synchronized(log) {
                log.note(
                    "sensor-recordings at=$time list=" +
                        now.joinToString(",") { "${it.session}:${SensorFormat.source(it.source)}:${it.silenced}" }.ifEmpty { "-" },
                )
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    log.note("sensor-mode at=$time mode=${SensorFormat.mode(audio.mode)} by=read")
                }
                log.recordings(time, now, atStart, ::moment)
            }
        }

        private fun camera(id: String, available: Boolean) {
            val time = System.currentTimeMillis()
            synchronized(log) {
                log.note("sensor-camera at=$time camera=$id available=$available")
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    log.note("sensor-mode at=$time mode=${SensorFormat.mode(audio.mode)} by=read")
                }
                if (available) log.cameraAvailable(id, ::moment) else log.cameraUnavailable(id, !registered, ::moment)
            }
        }

        /** The moment of a session's open or close: one reading of the usage events, the screen, lock and mode. */
        private fun moment(kind: SensorLog.Kind): SensorLog.Moment {
            val time = System.currentTimeMillis()
            record?.edge(kind, time)
            readUsage(readUntil)
            val interactive = power.isInteractive
            val services = HashMap<String, Pair<Long, Int>>()
            for ((service, since) in view.services()) {
                val declared = serviceTypes(service.first, service.second)
                val before = services[service.first]
                services[service.first] = maxOf(since, before?.first ?: Long.MIN_VALUE) to ((before?.second ?: 0) or declared)
            }
            val permission = if (kind == SensorLog.Kind.MIC) Manifest.permission.RECORD_AUDIO else Manifest.permission.CAMERA
            val input = Candidates.Input(
                kind = kind,
                interactive = interactive,
                inUse = view.inUse(),
                recent = view.recent(time, Candidates.RECENT_MS),
                services = services,
                assistant = component(secure("assistant").first) ?: component(secure("voice_interaction_service").first),
                accessibility = secure(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).first.orEmpty().split(':')
                    .mapNotNull { component(it) }.toSet(),
                keyboard = component(secure(Settings.Secure.DEFAULT_INPUT_METHOD).first),
                granted = { granted(it, permission) },
                never = setOf(app.packageName),
            )
            return SensorLog.Moment(time, interactive, keyguard.isKeyguardLocked, audio.mode, Candidates.rank(input))
        }

        /**
         * The usage events from [from] to now, each applied once: those at the edge of the last reading, read again
         * within [EDGE_MS], are known by their fields and skipped. Usage access is the package's, declared by the audit's
         * manifest (`:app`, ADR 0022) and shared by the network process, as StateTracker reads it; where the run has not
         * granted it, Android refuses the read and the observer says so (`usage=refused`).
         */
        @SuppressLint("MissingPermission")
        private fun readUsage(from: Long) {
            val until = System.currentTimeMillis()
            val events = try {
                usage.queryEvents(maxOf(0, from - EDGE_MS), until)
            } catch (e: RuntimeException) {
                usageState = "refused"
                return
            }
            if (events == null) {
                usageState = "none"
                return
            }
            val event = UsageEvents.Event()
            val edge = HashSet<UsageView.Event>()
            var count = 0
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val read = UsageView.Event(event.timeStamp, event.eventType, event.packageName, event.className)
                if (read in seenAtEdge) continue
                view.apply(read)
                count++
                if (read.time >= until - EDGE_MS) edge += read
            }
            seenAtEdge.clear()
            seenAtEdge += edge
            readUntil = until
            usageState = "read:$count"
        }

        /** The foreground service types [pkg]'s service [className] declares in its manifest, or 0. */
        private fun serviceTypes(pkg: String, className: String?): Int = try {
            if (className == null) {
                0
            } else {
                app.packageManager.getServiceInfo(ComponentName(pkg, className), PackageManager.MATCH_DISABLED_COMPONENTS)
                    .foregroundServiceType
            }
        } catch (e: PackageManager.NameNotFoundException) {
            0
        }

        private fun granted(pkg: String, permission: String): Boolean? = try {
            app.packageManager.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED
        } catch (e: RuntimeException) {
            null
        }

        /** A secure setting's value and whether it read, or why not (`refused`: Android's rule for hidden settings). */
        private fun secure(name: String): Pair<String?, String> = try {
            Settings.Secure.getString(app.contentResolver, name) to "ok"
        } catch (e: SecurityException) {
            null to "refused"
        } catch (e: RuntimeException) {
            null to "failed"
        }

        private fun read(setting: Pair<String?, String>): String = when {
            setting.second != "ok" -> setting.second
            setting.first.isNullOrEmpty() -> "empty"
            redact -> "set"
            else -> "set:" + setting.first!!.split(':').mapNotNull { component(it) }.joinToString(",")
        }

        /** The package of a flattened component ("package/class"), or of a bare package. */
        private fun component(flat: String?): String? =
            flat?.takeIf { it.isNotBlank() }?.let { ComponentName.unflattenFromString(it)?.packageName ?: it.substringBefore('/') }
    }

    /** The emulator's own properties: on a phone every other app's package is shown as `other`. */
    private fun emulator(): Boolean = Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish"

    /** How far back the first reading of usage events goes, for services started before the observer. */
    private const val INITIAL_READ_MS = 6 * 60 * 60 * 1000L

    /** A reading's overlap with the one before, for events Android wrote a moment late. */
    private const val EDGE_MS = 5_000L
}
