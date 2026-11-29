package org.visadahyu.datapavan.audit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.SensitiveCopy
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.Wipe

/**
 * What the audit keeps in memory alone while ADR 0047's profile is on (W9, part 1, decision 2): the plan's journal,
 * the strict sensor review and the tracker scan's results, each in place of its file. They are cleared when the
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

    private val cleared = MutableStateFlow(0)

    /** Moves each time the memory is cleared, for the screens that hold a copy. */
    val generation: StateFlow<Int> = cleared.asStateFlow()

    /** Forgets everything here (best effort: the JVM may keep copies until they are reused). */
    fun clear() {
        journal = Journal()
        reviews.clear()
        scan = null
        cleared.value++
    }
}

/**
 * The audit's process (both editions' main process): what it does once at its start and on the profile's and the
 * wipe's intents (W9, part 1, decisions 1 to 4). Its entry points call [ensure]: the main screen, the PanicKit
 * responder, the profile's receiver and the scan's service.
 */
object AuditProcess {
    @Volatile
    private var started = false

    fun ensure(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            val app = context.applicationContext
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (Profile.on(context)) SessionMemory.clear()
                    }
                },
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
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
            apply(app)
        }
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
        } else {
            SessionMemory.clear()
        }
    }

    /**
     * The audit's part of a wipe (layer 1), where its marker is there: each store through the store, its memory with
     * it; then, in Basic, the sweep; in Advanced the network part is told, which sweeps once its own part is done.
     */
    fun wipeIfPending(context: Context) {
        if (Wipe.pending(context, Stores.WIPE_AUDIT) != null) {
            SessionMemory.clear()
            JournalStore.deleteFile(context)
            ReviewStore(context).forgetDisk()
            TrackerScanner.deleteCache(context)
            SensitiveCopy.forget(context)
            Wipe.done(context, Stores.WIPE_AUDIT)
        }
        if (Profile.advanced(context)) {
            if (Wipe.pending(context, Stores.WIPE_SWEEP) != null) Profile.tell(context, Profile.NETWORK_RECEIVER, Wipe.ACTION)
        } else {
            Wipe.sweepDue(context)?.let { Wipe.sweep(context, it) }
        }
    }
}
