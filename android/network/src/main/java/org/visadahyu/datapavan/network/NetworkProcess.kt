package org.visadahyu.datapavan.network

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.visadahyu.datapavan.network.activity.AccessChanges
import org.visadahyu.datapavan.network.activity.BaselineStore
import org.visadahyu.datapavan.network.activity.DayMarks
import org.visadahyu.datapavan.network.activity.PastDays
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.dns.DnsSettings
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.proxy.ThroughProxy
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.summary.EventsNotice
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.qr.Capture
import org.visadahyu.datapavan.network.widget.Widget
import org.visadahyu.datapavan.safety.PanicPin
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.SensitiveCopy
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.SystemBroadcasts
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.setup.Setup
import org.visadahyu.datapavan.setup.SetupProgress

/**
 * The network process's side of ADR 0047's profile, its wipes and Advanced's own lock (W9, part 1, decisions 2 to 4
 * and 6). Every entry point of `:network` calls [ensure]: its screens, its service and its receiver.
 */
object NetworkProcess {
    /** Set once the start's [apply] has run, a pending wipe with it, so that no caller passes before (review C5's pattern). */
    @Volatile
    private var started = false

    /** Whether the start's work was asked of the worker, once. */
    private var scheduled = false

    /** Counted down when the start's work has run. */
    private val ready = CountDownLatch(1)

    @Volatile
    private var workerThread: Thread? = null

    /** One thread for the stores' work, off the main thread and in order. */
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "network-profile").also { workerThread = it } }

    /**
     * The screen as this process was last told, and how many times it came on and how many of those the profile's clear
     * has run for ([Screen.cleared]): "Now" opens only while the screen is on and the clear of this screen-on has run
     * (decision 6 of ADR 0047; W9 part 3, review N6), which is raised once the choice of apps and tools was handed again
     * and the engine cleared, both on the main thread, behind the worker's work.
     */
    data class Screen(val on: Boolean, val ons: Int, val cleared: Int) {
        /** Whether "Now" may show the engine's live view: the screen on, and this screen-on's clear done. */
        val clearedNow: Boolean get() = on && cleared == ons
    }

    private val screenFlow = MutableStateFlow(Screen(on = true, ons = 0, cleared = 0))
    val screen: StateFlow<Screen> = screenFlow.asStateFlow()

    /**
     * Brings the process into line once, before any entry point reads a store: the switch applied and a pending wipe
     * done on the worker, which every caller waits for (W9, part 3, the fixer's note on review C5's pattern: `started`
     * was set before the worker's apply and wipe had run). The worker's own calls pass at once.
     */
    fun ensure(context: Context) {
        if (started || Thread.currentThread() === workerThread) return
        synchronized(this) {
            if (!scheduled) {
                scheduled = true
                // Before the engine and the screens take their memory (docs/network-memory.md, "Huge pages").
                SmallPages.ask()
                val app = context.applicationContext
                val interactive = app.getSystemService(PowerManager::class.java)?.isInteractive != false
                screenFlow.value = Screen(interactive, 0, 0)
                AppLock.of(app)
                // System broadcasts only, which reach a receiver other apps cannot. One receiver per action (E1): Android
                // cancels a waiting broadcast of the same delivery group only for the receivers the newer one also
                // reaches (AOSP main's BroadcastQueueModernImpl), so that a screen-on no longer cancels the screen-off.
                // Each action named where it is registered, as scripts/check-receivers.py reads them (ADR 0049).
                SystemBroadcasts.register(app, ScreenWatch(), IntentFilter(Intent.ACTION_SCREEN_OFF))
                SystemBroadcasts.register(app, ScreenWatch(), IntentFilter(Intent.ACTION_SCREEN_ON))
                // Once the network part's screens have closed, what they freed goes back to the system (the maintainer's
                // decision of 2026-12-19). Watched from here, the process's first component, before any screen's start.
                (app as? android.app.Application)?.let(FreedPages::watch)
                worker.execute {
                    try {
                        apply(app)
                    } catch (e: RuntimeException) {
                        android.util.Log.w(TAG, "A store did not follow the switch or the wipe at the start", e)
                    } finally {
                        started = true
                        ready.countDown()
                    }
                }
            }
        }
        // Bounded: a wipe's log waits at most LOG_WAIT_S; past this, the caller goes on, as before.
        if (!ready.await(ENSURE_WAIT_S, TimeUnit.SECONDS)) android.util.Log.w(TAG, "The start's work is still running")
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
     * engine forgets the live view's memory and the counters of the kinds of app behaviour (`Engine.nativeClearActivity`),
     * and the sensor log its sessions ([SensorWatch.clear]), so that a phone handed over after it was locked shows
     * nothing earlier, and "Now" drops its copy; at screen-off the apps and tools chosen one by one go first, as the
     * profile's screen says (`LoggedApps.clearSession`, review K3), and the running engine is handed the choice without
     * them ([clearScreen]).
     *
     * A screen-off can be missed (W9 parts 3 and 3b's review, E1): from Android 14 on, Android sends both broadcasts in
     * one delivery group, the most recent kept, and defers them to a cached process until it is active again, so that
     * with the tunnel off a later screen-on cancelled the screen-off still waiting for `:network`'s one receiver of both.
     * Each action now has its own receiver, which AOSP's main branch no longer cancels; where an Android release still
     * does, a screen-on that follows no screen-off this process saw ([offMissed]) does the screen-off's work first,
     * before its own: the lock closes, and under the profile the session's choices go. The newest of the two always
     * arrives, at the latest when the process is active again.
     */
    private class ScreenWatch : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val on = intent.action == Intent.ACTION_SCREEN_ON
            val off = offMissed(on, screenFlow.value.on) || !on
            val profile = Profile.on(context)
            if (off) {
                AppLock.lock(context)
                // What a page asked Android for, and what was chosen for it, goes with the screen, before the tasks end: an
                // answer that comes after is refused (lock/Asked.kt).
                if (profile) forgetAsked(context)
                // Once the screen is on again (a screen-off held or missed), the tasks of before end, the audit's among
                // them, never a screen opened since (BH1; ScreenProtection.finishTasksAtScreenOff).
                if (profile && AppLock.of(context).hasCode) ScreenProtection.finishTasksAtScreenOff(context, "network")
            }
            val ons = screenFlow.value.ons + if (on) 1 else 0
            if (!on) NetworkVpnService.screenWentOff()
            // Whatever is chosen: a locked phone opens no earlier day to anyone (ADR 0037), so none that was opened stays (ADR 0061).
            if (off) PastDays.current.forget()
            // What each app sent since the baseline was last written, while the phone can still open it.
            if (off) BaselineStore.of(context).screenOff()
            // This screen-on's clear is raised only once it has run: "Now" waits meanwhile (review N6).
            screenFlow.value = screenFlow.value.copy(on = on, ons = ons)
            NetworkVpnService.screenTurned()
            if (profile) clearScreen(context, off, on, ons) else raiseCleared(ons)
            // The summary is read again at screen-on (W9, part 2).
            org.visadahyu.datapavan.network.summary.SummaryNotice.current?.again()
            if (on) Widget.again(context)
        }
    }

    /**
     * What a page asked Android for and what was chosen for it is forgotten (lock/Asked.kt), under ADR 0047's profile; with it every photo of
     * a QR code left, also where Android ended the page that waited for it. Main thread.
     */
    internal fun forgetAsked(context: Context) {
        LockGate.forgetAsked()
        MainActivity.pendingCapture = null
        Capture.deleteLeftovers(context)
    }

    /**
     * Whether a screen-on ([on]) comes with no screen-off since the screen was last known on ([wasOn]): the screen-off was
     * missed (E1), and its work is done at this screen-on. The first broadcast after the process's start counts against
     * the screen as Android said it was then.
     */
    internal fun offMissed(on: Boolean, wasOn: Boolean): Boolean = on && wasOn

    /**
     * The profile's clear of one screen-off or screen-on (W9, part 3, decision 1): on the worker, behind any change of
     * the switch, the session's choices of apps and tools go at a screen-off ([off]: also one missed and found at the
     * screen-on after it, E1); then on the main thread, in that order, the running service hands the engine the choice
     * without them ([NetworkVpnService.handChoice]), the engine forgets the live view, and only then [Screen.cleared]
     * reaches [ons], so that "Now" opens only once the engine holds no earlier choice and no earlier view. A screen-on's
     * clear queues behind a screen-off's. [on] is whether the screen is on now, as it also is where its going off was missed.
     */
    private fun clearScreen(context: Context, off: Boolean, on: Boolean, ons: Int) {
        later {
            clearSequence(
                off,
                clearSession = { LoggedApps.of(context).clearSession(handOver = false) },
                handOver = { after -> NetworkVpnService.handChoice(after) },
                endPause = { Engine.nativePauseOnlyOdoh(false) },
                clear = {
                    // Before the stretches: a reading under way tells none of them an amount after it.
                    forgetLive(context, goesOn = on)
                    // What the user did before the screen went off; a stretch while it was off is the phone's own, and stays.
                    if (off) Stretches.forget() else Stretches.forgetMoved()
                },
                raise = { raiseCleared(ons) },
            )
        }
    }

    /**
     * Forgets what this process's memory holds for "Now", all of it here, so that no clear leaves a part: the engine's live
     * view, with what Android counted of the apps outside the tunnel, which is compared with it and [goesOn] being counted while the
     * screen is on (BH4); what apps tried in vain, which stands beside it (ADR 0073); the sensor log, of which nothing is kept across a clear (ADR 0060, decision 5); what the days' marks wait to
     * have written, what waits for the baseline, and what was read of the log's days (ADR 0061, decision 4); what Android 10 told of changed access (ADR 0059); and the chain section's line of a stranger on the tool's port (E9), which is the session's as
     * the view is. Done when it returns.
     */
    internal fun forgetLive(context: Context, goesOn: Boolean) {
        org.visadahyu.datapavan.network.outside.Outside.clear(context, goesOn) { Engine.nativeClearActivity() }
        org.visadahyu.datapavan.network.activity.TriedPlaces.current.forget()
        SensorWatch.current?.clear()
        DayMarks.current.forget()
        BaselineStore.of(context).clear()
        NoticeMarks.of(context).clear()
        PastDays.current.forget()
        AccessChanges.current.clear()
        NetworkVpnService.forgetStranger()
        forgetsFlow.update { it + 1 }
    }

    private val forgetsFlow = MutableStateFlow(0)

    /** Rises once this process's memory forgot what "Now" shows ([forgetLive]): a screen drops its own copy then, also one that is paused. */
    internal val forgets: StateFlow<Int> = forgetsFlow.asStateFlow()

    /**
     * [clearScreen]'s order, as a function the JVM tests hold: at a screen-off ([off], one missed included) the session's
     * choices go first; then the hand-over, which runs what follows once it ran: at a screen-off the end of a pause of "Only
     * Oblivious DoH", which would tell whoever takes the phone then what was tapped before; the engine's clear, then the raise of
     * [Screen.cleared]. A wipe leaves such a pause to its end: one cut at that moment would be a sign of it (decision 7).
     */
    internal fun clearSequence(
        off: Boolean,
        clearSession: () -> Unit,
        handOver: (after: () -> Unit) -> Unit,
        endPause: () -> Unit,
        clear: () -> Unit,
        raise: () -> Unit,
    ) {
        if (off) clearSession()
        handOver {
            if (off) endPause()
            clear()
            raise()
        }
    }

    /** Raises [Screen.cleared] to [ons], never back. */
    private fun raiseCleared(ons: Int) {
        val now = screenFlow.value
        if (now.cleared < ons) screenFlow.value = now.copy(cleared = ons)
    }

    /**
     * Brings the network part's stores into line with the switch (decision 3), at the process's start and at each
     * change, after any wipe whose marker is there: with the profile on, the log keeps nothing and what it held goes,
     * the tool, its host and port leave the disk for memory, the choice of apps' proxies goes to memory and the
     * configurations to key B; with it off, nothing is restored and nothing written back. Each store writes only where
     * it changes.
     */
    fun apply(context: Context) {
        // The sealed settings are opened here, on the worker, before any entry point reads them (W9, part 3b): one unwrap
        // under key A, a plain file of an earlier build migrated, a loss found and told. From then on they are read from
        // memory alone.
        SealedSettings.of(context).open()
        wipeIfPending(context)
        val on = Profile.on(context)
        logFollows(ConnectionLog.of(context), on)
        if (on) {
            // A QR code's photo that no page waits for, as where Android ended this process while the camera had it.
            Capture.deleteLeftovers(context, keep = MainActivity.pendingCapture)
            val chain = ChainSettings.of(context)
            // The tool moves into memory (Frozen.tool) before it leaves the disk.
            chain.forgetTool()
            // The log switch goes off as retention does (W9, part 3; decision 4: turning the profile off restores
            // nothing); its effective value is off under the profile whatever is stored.
            if (chain.logDestinations) chain.logDestinations = false
            // Nor any yes on what shows of the sensors and of marks outside the app: turned off again, nothing shows that was not asked for anew.
            Setup.read(context).let { if (it != it.underProfile()) Setup.update(context, SetupProgress::underProfile) }
        }
        // The running engine is handed the switch's effective value at once, the chain otherwise as it was (the audit's
        // critical 1): not only at the next hand-over of the chain or the routes.
        NetworkVpnService.handLogSwitch()
        // Turned off, the tool found in this process stays in memory until it is found again and written: nothing is
        // written back, and the chosen apps are not held meanwhile (review N4).
        LoggedApps.of(context).setProfile(on)
        // So does the list of the apps that were there, by which a new one is known (ADR 0070, decision 9).
        NetworkVpnService.newAppsAnew(context)
        // The sensor log likewise: what it held before the profile was turned on goes at once (ADR 0060, decision 5).
        SensorWatch.current?.follow(on)
        // And the hours and returns that wait for the log (ADR 0061, decision 4): none of before the switch is written after it.
        DayMarks.current.forget()
        // And when an access changed, which only this process's memory has (ADR 0059).
        AccessChanges.current.clear()
        // The days on which the opt-in notice spoke of marks, whose yes went above, and else those too old for it; made before the baseline, whose days it is told of as they end.
        NoticeMarks.of(context).let { if (on) it.forget() else it.expire() }
        // Nor is the baseline kept there, and turned off again, nothing is kept that was not asked for anew: it is on where its file is.
        BaselineStore.of(context).let { if (on) it.wipe() else it.settle() }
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
        // What the names' notifications say of "Only Oblivious DoH" goes with the profile too (OnlyOdoh.says).
        NetworkVpnService.noticeNames()
        org.visadahyu.datapavan.network.summary.SummaryNotice.current?.again()
        // And so does the notice of the sensors' uses, with its channel.
        EventsNotice.follow(context)
        if (!NetworkVpnService.running.value) EventsNotice.cancel(context)
        // Offered without the profile alone; one that is placed shows the app's mark under it.
        Widget.follow(context)
    }

    /**
     * The log's share of [apply]: with the profile on, retention 0 stored and what is left gone, and the retention to
     * be asked again once it is turned off (W9, part 2; ADR 0047, decision 4); with it off, nothing restored, and what
     * an earlier deletion could not remove (a failing Keystore) deleted now by expiry. ADR 0037's model runs this same
     * sequence on its own log (W9, part 3, review K10).
     */
    internal fun logFollows(log: ConnectionLog, on: Boolean) {
        if (!on) {
            log.expire()
            return
        }
        if (log.storedRetentionDays != 0) log.retentionDays = 0 else log.expire()
        log.forgetAsked()
    }

    /**
     * The log's share of a wipe: its records and keys, waited for at most [LOG_WAIT_S], [done] told whether all went,
     * then its settings, the retention back to none. ADR 0037's model runs this same sequence (review K10).
     */
    internal fun wipeLog(log: ConnectionLog, done: (Boolean) -> Unit = {}) {
        val gone = CountDownLatch(1)
        log.wipe {
            done(it)
            gone.countDown()
        }
        gone.await(LOG_WAIT_S, TimeUnit.SECONDS)
        log.forgetSettings()
    }

    /**
     * The network part's share of a wipe (layer 1), where its marker is there: the running tunnel's chain and routes
     * frozen first, then onboarding's start step taken back, then each store through the store, so that no copy in memory
     * writes it back; then the sweep, once the audit's share is done too.
     */
    fun wipeIfPending(context: Context) {
        val kind = Wipe.claim(context, Stores.WIPE_NETWORK)
        if (kind != null) {
            if (NetworkVpnService.running.value) Frozen.freeze(context)
            // Every kind, before any store goes (N5; W9 parts 3 and 3b's review, E2): the next start the user did not make
            // holds every app until onboarding's start step is passed again, also after a forgotten code without the
            // profile, which keeps onboarding's file, and after a whole wipe cut short before its sweep. A share cut short
            // runs again at the next start, before that start decides, since its marker stays until the end.
            Setup.wiped(context)
            ScreenProtection.finishTasks(context)
            wipeLog(ConnectionLog.of(context))
            BaselineStore.of(context).wipe()
            NoticeMarks.of(context).forget()
            // The sealed settings whole first (W9, part 3b), before key A goes with the configurations: each store's own
            // wipe below then finds its section empty, and nothing is sealed again under a key made anew. Every change
            // is refused until key A is gone, so that no write between seals under the key the wipe deletes (W9 parts 3
            // and 3b's review, S's minor 4).
            val sealed = SealedSettings.of(context)
            // What was asked of Android 10 in this boot goes with them, in memory too, and is not written back (ADR 0066).
            org.visadahyu.datapavan.network.owner.Owners.wiped()
            sealed.wipe()
            try {
                // The frozen copy keeps the running tunnel's chain; the disk's goes.
                ChainSettings.wipeDisk(context)
                try {
                    TunnelStore.of(context).wipe()
                } catch (e: java.security.GeneralSecurityException) {
                    android.util.Log.w(TAG, "A key of the configurations could not be deleted; the sweep deletes every key", e)
                }
            } finally {
                sealed.wipeEnded()
            }
            LoggedApps.of(context).wipe()
            org.visadahyu.datapavan.network.internet.InternetSettings.forgetThere()
            NetworkVpnService.newAppsAnew(context)
            // The frozen copies keep the running tunnel's proxy choices, blocking and the names' setting; the disk's go.
            BlockingSettings.wipeDisk(context)
            // The scan's copy in memory too (W9, part 3); the frozen one keeps the running tunnel's grades.
            org.visadahyu.datapavan.network.blocking.ScanMemory.wipe()
            LeftOut.wipeDisk(context)
            ThroughProxy.wipeDisk(context)
            DnsSettings.wipeDisk(context)
            NowActivity.wipe(context)
            if (kind.deletesLock) AppLock.of(context).wipe()
            if (kind.deletesPin) PanicPin.write(context, null)
            forgetLive(context, goesOn = false)
            Stretches.forget()
            context.getSystemService(NotificationManager::class.java)?.cancelAll()
            // Its counts were of what went.
            Widget.draw(context)
            SensitiveCopy.forget(context)
            AppLock.lock(context)
            Wipe.done(context, Stores.WIPE_NETWORK)
        }
        if (Wipe.pending(context, Stores.WIPE_AUDIT) != null) {
            // The audit's share first, in its own process, which tells this one when it is done.
            Profile.tell(context, Profile.AUDIT_RECEIVER, Wipe.ACTION)
            return
        }
        Wipe.sweepDue(context)?.let {
            Wipe.sweep(context, it)
            // The yes to it went with the sweep, and with that the channel's name in Android's settings.
            EventsNotice.follow(context)
        }
        AppLock.refresh(context)
    }

    private const val LOG_WAIT_S = 10L

    /** How long an entry point waits for the start's work: a wipe's log wait, and a little more. */
    private const val ENSURE_WAIT_S = 12L
    private const val TAG = "NetworkProfile"
}

/** The network part's receiver of ADR 0047's switch, its wipes and the lock (W9, part 1), in `:network`. */
class ProfileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action
        if (action == Profile.ACTION_COUNTED) {
            if (isOrderedBroadcast) resultData = org.visadahyu.datapavan.network.outside.Outside.lastAsked?.toString()
            return
        }
        NetworkProcess.ensure(app)
        if (action == Profile.ACTION_LOCK) {
            // Any PanicKit trigger: lock, and clear nothing (ADR 0047, decision 7 as amended on 2026-11-24).
            AppLock.lock(app)
            if (Profile.on(app)) NetworkProcess.forgetAsked(app)
            if (Profile.on(app) && AppLock.of(app).hasCode) ScreenProtection.finishTasks(app)
            return
        }
        // Turned on while a screen of Android's that a page asked for stands: both end (lock/Asked.kt).
        if (action == Profile.ACTION_APPLY && Profile.on(app)) LockGate.profileOn(app)
        val pending = goAsync()
        NetworkProcess.later {
            try {
                when (action) {
                    Profile.ACTION_APPLY -> NetworkProcess.apply(app)
                    Wipe.ACTION -> NetworkProcess.wipeIfPending(app)
                    // The audit's scan is in its memory (W9, part 3): read into this process's copy, and blocking's
                    // grades handed again from it.
                    Profile.ACTION_SCAN -> {
                        org.visadahyu.datapavan.network.blocking.BlockingFacts.readScan(app)
                        NetworkVpnService.handBlocking()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
