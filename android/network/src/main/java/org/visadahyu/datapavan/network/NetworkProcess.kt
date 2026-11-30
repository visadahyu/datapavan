package org.visadahyu.datapavan.network

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.dns.DnsSettings
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.proxy.ThroughProxy
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.safety.PanicPin
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.SensitiveCopy
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.Wipe

/**
 * The network process's side of ADR 0047's profile, its wipes and Advanced's own lock (W9, part 1, decisions 2 to 4
 * and 6). Every entry point of `:network` calls [ensure]: its screens, its service and its receiver.
 */
object NetworkProcess {
    @Volatile
    private var started = false

    /** One thread for the stores' work, off the main thread and in order. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "network-profile") }

    /**
     * The screen as this process was last told, and how many times it came on and how many of those the profile's clear
     * has run for ([Screen.cleared]): "Now" opens only once the clear of this screen-on has run (decision 6 of ADR 0047).
     */
    data class Screen(val on: Boolean, val ons: Int, val cleared: Int)

    private val screenFlow = MutableStateFlow(Screen(on = true, ons = 0, cleared = 0))
    val screen: StateFlow<Screen> = screenFlow.asStateFlow()

    fun ensure(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            val app = context.applicationContext
            val interactive = app.getSystemService(PowerManager::class.java)?.isInteractive != false
            screenFlow.value = Screen(interactive, 0, 0)
            AppLock.of(app)
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            // System broadcasts only, which reach a receiver other apps cannot.
            ContextCompat.registerReceiver(app, ScreenWatch(), filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            later { apply(app) }
        }
    }

    /**
     * Runs [task] on the process's worker, after any change of the stores already asked for. A store that fails there
     * is logged, never the end of the process, which carries the tunnel.
     */
    fun later(task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: RuntimeException) {
            android.util.Log.w(TAG, "A store did not follow the switch or the wipe", e)
        }
    }

    /**
     * At each screen-off and screen-on (ADR 0047, decision 6): the lock closes at screen-off, and under the profile the
     * engine forgets the live view's memory (`Engine.nativeClearActivity`), so that a phone handed over after it was
     * locked shows nothing earlier, and "Now" drops its copy; at screen-off the apps chosen to be logged one by one go
     * too, as the profile's screen says (`LoggedApps.clearSession`, review K3).
     */
    private class ScreenWatch : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val on = intent.action == Intent.ACTION_SCREEN_ON
            val profile = Profile.on(context)
            if (!on) {
                AppLock.lock(context)
                if (profile && AppLock.of(context).hasCode) ScreenProtection.finishTasks(context)
                // On the worker, behind any change of the switch: under the profile it keeps the choices in memory alone.
                if (profile) later { LoggedApps.of(context).clearSession() }
            }
            if (profile) Engine.nativeClearActivity()
            val before = screenFlow.value
            val ons = before.ons + if (on) 1 else 0
            screenFlow.value = Screen(on, ons, ons)
            // The summary is read again at screen-on (W9, part 2).
            org.visadahyu.datapavan.network.summary.SummaryNotice.current?.again()
        }
    }

    /**
     * Brings the network part's stores into line with the switch (decision 3), at the process's start and at each
     * change, after any wipe whose marker is there: with the profile on, the log keeps nothing and what it held goes,
     * the tool, its host and port leave the disk for memory, the choice of apps' proxies goes to memory and the
     * configurations to key B; with it off, nothing is restored and nothing written back. Each store writes only where
     * it changes.
     */
    fun apply(context: Context) {
        wipeIfPending(context)
        val on = Profile.on(context)
        val log = ConnectionLog.of(context)
        if (on) {
            if (log.storedRetentionDays != 0) log.retentionDays = 0 else log.expire()
            // Turning the profile off later asks the retention again (W9, part 2; ADR 0047, decision 4).
            log.forgetAsked()
            // The tool moves into memory (Frozen.tool) before it leaves the disk.
            ChainSettings.of(context).forgetTool()
        }
        // Turned off, the tool found in this process stays in memory until it is found again and written: nothing is
        // written back, and the chosen apps are not held meanwhile (review N4).
        LoggedApps.of(context).setProfile(on)
        try {
            TunnelStore.of(context).setProfile(on)
        } catch (e: java.security.GeneralSecurityException) {
            // The state cannot be opened now (a locked phone) or ever (its key lost): the service holds the apps and
            // says so, and the next start or change moves the configurations.
            android.util.Log.w(TAG, "The configurations could not follow the switch now", e)
        } catch (e: java.io.IOException) {
            android.util.Log.w(TAG, "The configurations could not follow the switch now", e)
        }
        AppLock.refresh(context)
        // The summary follows the switch at once (W9, part 2). One that a process's end left behind is taken back at the
        // next start, where no tunnel runs, and wherever the profile is on (review T3): only a running tunnel posts it.
        if (on || !NetworkVpnService.running.value) org.visadahyu.datapavan.network.summary.SummaryNotice.cancel(context)
        org.visadahyu.datapavan.network.summary.SummaryNotice.current?.again()
    }

    /**
     * The network part's share of a wipe (layer 1), where its marker is there: the running tunnel's chain and routes
     * frozen first, then each store through the store, so that no copy in memory writes it back; then the sweep, once
     * the audit's share is done too.
     */
    fun wipeIfPending(context: Context) {
        val kind = Wipe.claim(context, Stores.WIPE_NETWORK)
        if (kind != null) {
            if (NetworkVpnService.running.value) Frozen.freeze(context)
            ScreenProtection.finishTasks(context)
            val log = ConnectionLog.of(context)
            val gone = CountDownLatch(1)
            log.wipe { gone.countDown() }
            gone.await(LOG_WAIT_S, TimeUnit.SECONDS)
            log.forgetSettings()
            // The frozen copy keeps the running tunnel's chain; the disk's goes.
            ChainSettings.wipeDisk(context)
            try {
                TunnelStore.of(context).wipe()
            } catch (e: java.security.GeneralSecurityException) {
                android.util.Log.w(TAG, "A key of the configurations could not be deleted; the sweep deletes every key", e)
            }
            LoggedApps.of(context).wipe()
            // The frozen copies keep the running tunnel's proxy choices and blocking; the disk's go.
            BlockingSettings.wipeDisk(context)
            LeftOut.wipeDisk(context)
            ThroughProxy.wipeDisk(context)
            DnsSettings.of(context).wipe()
            NowActivity.wipe(context)
            if (kind.deletesLock) AppLock.of(context).wipe()
            if (kind.deletesPin) PanicPin.write(context, null)
            Engine.nativeClearActivity()
            context.getSystemService(NotificationManager::class.java)?.cancelAll()
            SensitiveCopy.forget(context)
            AppLock.lock(context)
            Wipe.done(context, Stores.WIPE_NETWORK)
        }
        if (Wipe.pending(context, Stores.WIPE_AUDIT) != null) {
            // The audit's share first, in its own process, which tells this one when it is done.
            Profile.tell(context, Profile.AUDIT_RECEIVER, Wipe.ACTION)
            return
        }
        Wipe.sweepDue(context)?.let { Wipe.sweep(context, it) }
        AppLock.refresh(context)
    }

    private const val LOG_WAIT_S = 10L
    private const val TAG = "NetworkProfile"
}

/** The network part's receiver of ADR 0047's switch, its wipes and the lock (W9, part 1), in `:network`. */
class ProfileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        NetworkProcess.ensure(app)
        val action = intent.action
        if (action == Profile.ACTION_LOCK) {
            // Any PanicKit trigger: lock, and clear nothing (ADR 0047, decision 7 as amended on 2026-11-24).
            AppLock.lock(app)
            if (Profile.on(app) && AppLock.of(app).hasCode) ScreenProtection.finishTasks(app)
            return
        }
        val pending = goAsync()
        NetworkProcess.later {
            try {
                when (action) {
                    Profile.ACTION_APPLY -> NetworkProcess.apply(app)
                    Wipe.ACTION -> NetworkProcess.wipeIfPending(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
