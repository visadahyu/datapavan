package org.visadahyu.datapavan.audit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.SensitiveCopy
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.SystemBroadcasts
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.verifier.Pictures
import org.visadahyu.datapavan.verifier.RememberedPhone
import org.visadahyu.datapavan.verifier.RememberedPhones
import org.visadahyu.datapavan.verifier.SecondPhoneKept
import org.visadahyu.datapavan.verifier.SecondPhoneStart
import org.visadahyu.datapavan.verifier.SessionPhones

/**
 * What the audit keeps in memory alone while ADR 0047's profile is on (W9, part 1, decision 2): the plan's journal,
 * the strict sensor review, the tracker scan's results and the phones remembered from a check, each in place of its file. They are cleared when the
 * screen turns off (a receiver while the main process runs) and when the process ends; leaving the app for a
 * Settings screen of the plan keeps them, so the plan still works within a session. The screens that show them
 * read them again when [generation] moves.
 */
object SessionMemory {
    @Volatile
    var journal: Journal = Journal()

    val reviews = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The scan cache's lines as `ScanCache` writes them, with its data version first; null for none. */
    @Volatile
    var scan: String? = null

    /** The other phones that this one remembers from a check, until the screen turns off (ADR 0071, decision 8); through `RememberedPhones` alone. */
    @Volatile
    internal var phones: List<RememberedPhone> = emptyList()

    private val cleared = MutableStateFlow(0)

    /** Moves each time the memory is cleared, for the screens that hold a copy. */
    val generation: StateFlow<Int> = cleared.asStateFlow()

    /** A number of this process alone, never written, so that a session's id differs in the next process. */
    private val process = java.util.UUID.randomUUID().toString()

    /**
     * The id of this memory's session, [generation] in this process (W9, part 3, the audit's major 4): under the profile
     * the audit's saved screen state is kept under it, so that state Android restores after the process ended, or a
     * clear the screen-off receiver missed, finds no state of its own and starts on the summary.
     */
    fun session(generation: Int): String = "$process-$generation"

    /**
     * Forgets everything here (best effort: the JVM may keep copies until they are reused), moving [ScanEpoch] so that
     * a scan still running cannot write its results back.
     */
    fun clear() {
        ScanEpoch.forget {
            journal = Journal()
            reviews.clear()
            scan = null
        }
        RememberedPhones.forgetIn(SessionPhones)
        cleared.value++
    }
}

/**
 * The tracker scan's epoch (W9, part 1, review C1): a number for this process that everything forgetting the scan's
 * results moves under one lock (the scan's file deleted, [SessionMemory.clear], and so the switch and every wipe). A
 * scan reads it at its start and writes its results, to the disk or to [SessionMemory.scan], only under the same lock
 * while it is unchanged, so that a scan still running when the results are forgotten cannot write them back: not the
 * whole cache of before a wipe, uninstalled apps included, nor a file once the switch is on.
 */
internal object ScanEpoch {
    private val lock = Any()
    private var value = 0L

    /** The epoch now, for a scan starting. */
    fun now(): Long = synchronized(lock) { value }

    /** Moves the epoch and runs [forget] under the same lock: no write of an earlier scan lands after it. */
    fun <T> forget(forget: () -> T): T = synchronized(lock) {
        value++
        forget()
    }

    /** Runs [write] under the lock only while the epoch is still [seen] and [still] holds; whether it ran. */
    fun write(seen: Long, still: () -> Boolean, write: () -> Unit): Boolean = synchronized(lock) {
        if (value != seen || !still()) return false
        write()
        true
    }
}

/**
 * The audit's process (both editions' main process): what it does once at its start and on the profile's and the
 * wipe's intents (W9, part 1, decisions 1 to 4). Its entry points call [ensure]: the main screen, the PanicKit
 * responder, the profile's receiver and the scan's service.
 */
object AuditProcess {
    /** Set once the start's work is done, so that no caller passes while a pending wipe or the switch is applied. */
    @Volatile
    private var started = false

    /** Whether the receiver and the scan's binding were made, once, whatever the start's work did. */
    private var registered = false

    /** Set on the thread doing the start's work, which may reach an entry point again (review C5). */
    private val starting = ThreadLocal<Boolean>()

    /**
     * Brings the process into line once, before any entry point reads a store: a second caller waits for the first
     * caller's [apply] to end, rather than passing as soon as it began (W9, part 1, review C5); the thread doing it is
     * let through, so that its own calls do not start it again.
     */
    fun ensure(context: Context) {
        if (started || starting.get() == true) return
        synchronized(this) {
            if (started) return
            starting.set(true)
            try {
                start(context.applicationContext)
                started = true
            } finally {
                starting.remove()
            }
        }
    }

    private fun start(app: Context) {
        if (!registered) {
            registered = true
            SystemBroadcasts.register(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (!Profile.on(context)) return
                        val before = SessionMemory.generation.value
                        SessionMemory.clear()
                        // The result on screen, the opened app's page and the saved state go with the memory, in both
                        // editions, with or without Advanced's code (W9, part 3, part 1's loose end 2). A screen-off
                        // Android held for this process until the screen was on again still clears the memory, and ends
                        // the tasks of before, never a screen opened since, Advanced's network screen among them (BH1;
                        // docs/ci-flakes.md, 2026-12-12). Debug builds' line names the memory's generation around the
                        // clear, one more after it.
                        ScreenProtection.finishTasksAtScreenOff(context, "audit memory=$before->${SessionMemory.generation.value}")
                    }
                },
                IntentFilter(Intent.ACTION_SCREEN_OFF),
            )
            // Advanced: the scan's service lives as long as this process, for the network part's binding (ScanShare).
            if (Profile.advanced(app)) {
                app.bindService(
                    Intent(app, ScanService::class.java),
                    object : android.content.ServiceConnection {
                        override fun onServiceConnected(name: android.content.ComponentName?, service: android.os.IBinder?) = Unit

                        override fun onServiceDisconnected(name: android.content.ComponentName?) = Unit
                    },
                    Context.BIND_AUTO_CREATE,
                )
            }
        }
        apply(app)
        SecondPhoneStart.begin(app)
    }

    /**
     * Brings the audit's stores into line with the switch, at the process's start and at each change: with the
     * profile on, the journal, the review and the scan's results leave the disk (decision 3); with it off, nothing is
     * restored and nothing written back. A wipe whose marker is there is done first.
     */
    fun apply(context: Context) {
        wipeIfPending(context)
        val on = Profile.on(context)
        if (on) {
            JournalStore.deleteFile(context)
            ReviewStore(context).forgetDisk()
            TrackerScanner.deleteCache(context)
            // No page comes back to a photo of a code that the camera took for a process before this one: what Android kept for it is another session's.
            Pictures.photos.deleteLeftovers(context)
            // Last, since it may wait for a key that is being made. At the process's start on a thread of its own, for the same reason (SecondPhoneStart).
            if (started) SecondPhoneKept.forget(context)
        } else {
            SessionMemory.clear()
        }
    }

    /**
     * Whether Basic asks ADR 0047's question before anything else (W9, part 3): in both Basic flavours, while the switch
     * was never answered. Advanced asks it in its onboarding. Off the main thread.
     */
    fun asks(context: Context): Boolean = asks(Profile.advanced(context), Profile.value(context))

    /** [asks] as a pure function the JVM tests hold. */
    fun asks(advanced: Boolean, value: org.visadahyu.datapavan.safety.ProfileValue): Boolean =
        !advanced && value == org.visadahyu.datapavan.safety.ProfileValue.UNASKED

    /**
     * Whether this phone keeps what the profile deletes, as 0.1.x kept it before the question was asked (W9, part 3): a
     * journal, a sensor review or the scan's file, so that an answer turning the switch on first says what goes. Off the
     * main thread.
     */
    fun keepsAnything(context: Context): Boolean =
        java.io.File(context.filesDir, Stores.JOURNAL.name).let { it.isFile || java.io.File(it.path + ".bak").isFile } ||
            java.io.File(context.dataDir, "shared_prefs/${Stores.SENSOR_REVIEW.name}.xml").isFile ||
            java.io.File(context.noBackupFilesDir, Stores.TRACKER_SCAN.name).isFile

    /**
     * The audit's part of a wipe (layer 1), where its marker is there: each store through the store, its memory with
     * it; then, in Basic, the sweep; in Advanced the network part is told, which sweeps once its own part is done.
     */
    fun wipeIfPending(context: Context) {
        if (Wipe.claim(context, Stores.WIPE_AUDIT) != null) {
            SessionMemory.clear()
            JournalStore.deleteFile(context)
            ReviewStore(context).forgetDisk()
            TrackerScanner.deleteCache(context)
            SensitiveCopy.forget(context)
            // Last, since it may wait for a key that is being made: nothing else waits with it but the sweep, which takes what is left.
            SecondPhoneKept.forget(context)
            Wipe.done(context, Stores.WIPE_AUDIT)
        }
        if (Profile.advanced(context)) {
            if (Wipe.pending(context, Stores.WIPE_SWEEP) != null) Profile.tell(context, Profile.NETWORK_RECEIVER, Wipe.ACTION)
        } else {
            Wipe.sweepDue(context)?.let { Wipe.sweep(context, it) }
        }
    }
}
