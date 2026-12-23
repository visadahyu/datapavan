package org.visadahyu.datapavan.network

import android.app.ActivityManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger
import org.visadahyu.datapavan.setup.Setup

/**
 * The tunnel started again by itself after its process died or Advanced was updated (ADR 0034, amended by the maintainer on
 * 2026-12-22, «بله، روشن شود»). Android does neither: an always-on VPN is started when it is set, at a user's first unlock
 * and once its package was replaced, unless it still takes the old tunnel for connected then, never after its process died (AOSP's
 * `Vpn.startAlwaysOnVpn` and its callers, Android 10 to 16), and a VPN that is not always-on is started by nobody. Until then
 * every app goes out directly, the ones sent through a tool or a WireGuard configuration among them.
 *
 * - **After a death** Android makes a started, sticky service again, about a second later; but not one that it bound itself as a
 *   VPN's. As the tunnel's interface goes with the process, `Vpn` lets go of its binding before Android knows of the death, and
 *   Android then no longer counts the service as one that ran there (`ActiveServices.serviceProcessGoneLocked`; first traced in
 *   AOSP 12 and 15 by onixus/Rust-trustvpn, pull request 12, and read by us in Android 10 and 14; the tunnel's own was not made
 *   again on the emulators of 10, 12, 14 and 15, run 51065722188). So a second service is started beside it, in the same process
 *   and for as long, which nothing binds ([Keeper]): Android makes that one again, and it brings the tunnel back.
 * - **After an update** Android tells the app that it was replaced ([Replaced]).
 * - **Where neither came:** a job that Android holds while the tunnel runs is run some twenty minutes later ([CarriedJob]), in a
 *   process of its own, says that the tunnel is off, and has this one come back ([Untold]).
 *
 * Only where the tunnel was meant to run: it ran in this boot, neither the user nor another VPN ended it since, and after an
 * update Android still held its job, which a "Force stop" in Android's settings takes away, telling the app nothing
 * ([TunnelState.meantToRun]). Never before onboarding is done, but after a wipe while the tunnel ran ([next]), and never over
 * another VPN: `VpnService.prepare`, which could
 * take another's slot, is not called, and where another app holds it `establish` gives no tunnel, which ends the return as
 * [NetworkVpnService.onRevoke] would have. At most [MOST] times in a row; then the tunnel stays off, and one notification says so.
 *
 * **Whatever happens, a tunnel that was meant to run and is off is said.** That notification is shown as the first thing the new
 * process does, before it opens anything that could end it again, without a sound before the first return in a row; and it goes
 * only once the tunnel is back and [Keeper] runs beside it, so that something is there to say the next death.
 */
internal object Return {
    /**
     * What ended the tunnel: its process died, or Advanced was replaced by an update; or it is off and nothing said why, long
     * after, as where a maker's Android made no service again ([untold]).
     */
    enum class After(val words: String) {
        DEATH("its process died"),
        UPDATE("an update"),
        UNTOLD("nothing said that it is off"),
    }

    enum class Next { START, STAY_OFF, GIVE_UP }

    /** Starts in a row after which it stays off. Android makes [Keeper] again about a second after each death ([keep]). */
    const val MOST = 3

    /** A tunnel that ran for this long ended a row: the next death begins a new one. */
    const val SOUND_MS = 10 * 60 * 1_000L

    /** From the second return in a row on, the notice goes once the tunnel ran for this long; the first's goes as it is up. */
    const val UP_MS = 10_000L

    /** How many returns in a row came before the one under way, as [decide] read it. Main thread only. */
    private var before = 0

    /** Whether [start] holds a binding of the service. Main thread only. */
    private var bound = false

    /** Whether this process asked for [Keeper] itself: one made while it did not is Android's, after a death. Main thread only, as the next one. */
    private var asked = false

    /** Whether Android made this process's [Keeper], whose record still counts the crashes before ([keep]). */
    private var madeAgain = false

    /** How many ends of a [Keeper] are this process's own doing and not yet told ([Keeper.onDestroy]); from any thread, as [over]. */
    private val ending = AtomicInteger()

    /** Whether the one return a process makes after a death was begun, by whichever of [Keeper] and [untold] came first. Main thread only. */
    private var begun = false

    /** Whether the tunnel's end was told in this process since it was last up ([letGo]): what waits to decide then does nothing. */
    @Volatile
    private var over = false

    /** Whether this process showed the notice itself with none standing, so that it made no sound yet ([sayOff]). Main thread only. */
    private var shownQuietly = false

    /**
     * What to do after [after]. [meant] is whether the tunnel was meant to run, null where the sealed settings cannot be
     * opened: after a death Android made the service again, which it does for a running tunnel alone, so it starts, and
     * holds every app until they open; and so where Android ran the job, which the tunnel's end takes away. After an update the
     * job alone tells that the tunnel [ran] until then: it stays off, and the notice says so.
     *
     * **After a wipe** the disk says nothing of the tunnel, and onboarding's start step is taken back ([setupDone] false; ADR
     * 0047, decision 7, amended on 2026-12-22). After a death Android's own start is then what says that it ran: it goes on as it
     * was where its frozen copy came back ([carried], [Carried]), and holds every app where not ([HeldStart]). After an update
     * it stays off.
     */
    fun next(after: After, meant: Boolean?, setupDone: Boolean, inARow: Int, carried: Boolean = false, ran: Boolean = false): Next = when {
        !setupDone && after == After.UPDATE -> Next.STAY_OFF
        setupDone && !carried && meant == false -> Next.STAY_OFF
        meant == null && after == After.UPDATE -> if (ran) Next.GIVE_UP else Next.STAY_OFF
        inARow >= MOST -> Next.GIVE_UP
        else -> Next.START
    }

    /** Whether the notice before a return sounds, after [inARow] others: not for one death alone, a second or two before it goes. */
    fun sounds(inARow: Int): Boolean = inARow >= 1

    /** How long the notice stays once the tunnel is back, after [inARow] others ([UP_MS]). */
    fun noticeStaysMs(inARow: Int): Long = if (inARow == 0) 0 else UP_MS

    /**
     * Whether the tunnel was meant to run, for [next]: what [stored] says, or null where the settings are not [open], or
     * were [lost], which leaves nothing that says it.
     */
    fun meant(open: Boolean, lost: Boolean, stored: () -> Boolean): Boolean? = if (open && !lost) stored() else null

    /**
     * Reads the settings once they opened, on the process's worker, since keeping the count asks the Keystore; decides, and
     * keeps the count before anything can die again; then [then] on the main thread, which shows the notice
     * ([begins], [gaveUp]) where nothing else decided meanwhile. The count is on the disk, or, after a wipe, which leaves
     * nothing there, and while the settings are not open, in the job of [Carried].
     */
    fun decide(context: Context, after: After, then: (Next) -> Unit) = NetworkProcess.later {
        val sealed = SealedSettings.of(context)
        sealed.afterOpen {
            val open = sealed.state == SealedSettings.State.OPEN
            val setupDone = Setup.done(context)
            val job = Carried.read(context)
            val kept = job.takeIf { after != After.UPDATE }
            val carried = kept?.copy != null
            val countInJob = carried || !setupDone || !open
            val row = if (countInJob) kept?.returns ?: 0 else TunnelState.returns(context)
            val meant = meant(open, sealed.lost) { TunnelState.meantToRun(context, after, job = job != null) }
            val next = next(after, meant, setupDone, inARow = row, carried, ran = job != null)
            Log.i(TAG, "After ${after.words}: $next, $row in a row before")
            when {
                next != Next.START -> Unit
                countInJob -> Carried.count(context, row + 1, kept?.copy)
                else -> TunnelState.returned(context, row + 1)
            }
            // For "Now": Android makes the service again for a running tunnel alone; an update ended one where it was meant to run.
            if (after == After.DEATH || next != Next.STAY_OFF) {
                Stretches.ended(if (after == After.UPDATE) Stretches.Why.UPDATE else Stretches.Why.ITSELF, Stretches.endedAt(context))
            }
            Handler(Looper.getMainLooper()).post {
                before = row
                copy = kept?.copy
                then(next)
                copy = null
            }
        }
    }

    /** The frozen copy that a wipe left for the return under way, while [decide] says so. Main thread only. */
    private var copy: Map<String, Map<String, Any>>? = null

    /**
     * A return begins: a wipe's frozen copy is back, so that the tunnel goes on as it was; and the notice is shown while the
     * tunnel is off, taken away by [back]. Main thread only, as the next four.
     */
    fun begins(context: Context) {
        copy?.let(Frozen::restore)
        sayOff(context, sounds(before))
    }

    /** Shows the notice, with its sound where it [sounds]: one that stands without having sounded would keep this one from it. */
    private fun sayOff(context: Context, sounds: Boolean) {
        if (goesFirst(sounds, before, shownQuietly)) Notices.show(context, Notices.Kind.STOPPED, false)
        Notices.show(context, Notices.Kind.STOPPED, true, quiet = !sounds)
        shownQuietly = !sounds
    }

    /**
     * Whether a standing notice is taken away before one that [sounds] is shown: the one the first return in a row left is quiet,
     * and so is this process's own ([shownQuietly]); one after more than one return before ([inARow]) has sounded already.
     */
    fun goesFirst(sounds: Boolean, inARow: Int, shownQuietly: Boolean): Boolean = sounds && (inARow <= 1 || shownQuietly)

    /** The first thing a process does that Android made again after a death: the tunnel is off, whatever comes now. */
    private fun saysFirst(context: Context) {
        if (Notices.shown(context, Notices.Kind.STOPPED)) return
        Notices.show(context, Notices.Kind.STOPPED, true, quiet = true)
        shownQuietly = true
    }

    /** The tunnel is back: how long the notice stays ([noticeStaysMs]). */
    fun back(): Long = noticeStaysMs(before)

    /** Whether a start that failed is told by the notice: its return's, and Android's always-on VPN's; the user sees his own. */
    fun tellsFailure(returning: Boolean, byUser: Boolean): Boolean = returning || !byUser

    /** The tunnel stays off until the user starts it, and the notice says so. */
    fun gaveUp(context: Context) {
        TunnelState.stopped(context)
        sayOff(context, sounds = true)
    }

    /**
     * A return whose tunnel could not be set up, or a running tunnel that could not be set up again: another VPN took the slot
     * while nothing of the network part ran, or the user took the consent back ([slotGone]), which Android then told nobody
     * ([NetworkVpnService.onRevoke]); or Android or the engine failed, which the notice says.
     */
    fun failed(context: Context, slotGone: Boolean) {
        if (!slotGone) return gaveUp(context)
        TunnelState.revoked(context)
        Notices.show(context, Notices.Kind.STOPPED, false)
    }

    /**
     * Starts the tunnel's service for a return. Android 12 and later let an app start a service as they tell it that it was
     * replaced; 10 and 11 refuse one in the background, as every version may after a death, but not that the app binds its own,
     * which makes the service too: it then sets the tunnel up, and Android binds it as a VPN's ([NetworkVpnService.onBind]).
     */
    fun start(context: Context) {
        val app = context.applicationContext
        val intent = Intent(app, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_RETURN)
        try {
            app.startService(intent)
        } catch (e: IllegalStateException) {
            Log.i(TAG, "Android starts no service from the background here: it is bound first", e)
            bound = true
            if (!app.bindService(intent, Holding, Context.BIND_AUTO_CREATE)) release(app)
        }
    }

    /**
     * Lets go of the binding of [start], if any: once Android bound the service as a VPN's, or the user or Android started it, or
     * it could not set the tunnel up. Held any longer, it would keep the service after the user's stop.
     */
    fun release(context: Context) {
        if (!bound) return
        bound = false
        context.applicationContext.unbindService(Holding)
    }

    private object Holding : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
        override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

    /**
     * Has Android make the network part's process again if it dies, from now until [letGo]: whether [Keeper] was started. Android
     * lets the app start it while its VPN is up, or while the user is in the app; where it does not, the service asks again.
     *
     * One that Android made again is ended and started anew: Android keeps count of a service's crashes with its record, and after
     * the second in a row within a minute it waits half an hour before it makes the service again, an hour after the third
     * (`ActiveServices.scheduleServiceRestartLocked`, Android 10 to 16; run 51076539201 on 14 and 15). A new record begins at one
     * second again, and [MOST] is what bounds a row.
     */
    fun keep(context: Context): Boolean {
        val intent = Intent(context, Keeper::class.java).setAction(KEEP)
        asked = true
        over = false
        return try {
            started(madeAgain, { context.startService(intent) != null }, { if (context.stopService(intent)) ending.incrementAndGet() })
                .also { if (it) madeAgain = false }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "The service beside the tunnel's was not started", e)
            false
        }
    }

    /** [keep]'s order: [start]ed first, so that where Android allows no start, the one that runs is not ended ([stop]) for it. */
    fun started(madeAgain: Boolean, start: () -> Boolean, stop: () -> Unit): Boolean {
        if (!start()) return false
        if (!madeAgain) return true
        stop()
        return start()
    }

    /** The tunnel ended while its process lives: a death of it from now on is none of the tunnel's. */
    fun letGo(context: Context) {
        over = true
        if (context.stopService(Intent(context, Keeper::class.java))) ending.incrementAndGet()
    }

    /** Debug builds, for lab/handover: [Keeper] ended, and not started again, as this process counts the end as its own. */
    fun endKeeper(context: Context): Boolean =
        context.stopService(Intent(context, Keeper::class.java)).also { if (it) ending.incrementAndGet() }

    /**
     * Whether the tunnel's service runs, from any process of Advanced's: Android gives an app its own services alone
     * (`getRunningServices`, for this kept since Android 8). One that waits to be made again has no process.
     */
    fun tunnelRuns(context: Context): Boolean {
        @Suppress("DEPRECATION")
        val services = context.getSystemService(ActivityManager::class.java)?.getRunningServices(Int.MAX_VALUE).orEmpty()
        return services.any { it.service.className == NetworkVpnService::class.java.name && it.pid != 0 }
    }

    /** After a death, once in a process: decides, and starts the tunnel's service as after an update ([start]), or ends. */
    private fun comeBack(context: Context, after: After) {
        // A start, by the user or Android's always-on VPN, or the user's stop that came meanwhile decides.
        fun decided() = over || NetworkVpnService.meantNow
        if (begun || decided()) return
        begun = true
        decide(context, after) { next ->
            if (!decided()) {
                when (next) {
                    Next.START -> {
                        begins(context)
                        start(context)
                    }
                    Next.GIVE_UP -> gaveUp(context)
                    Next.STAY_OFF -> Notices.show(context, Notices.Kind.STOPPED, false)
                }
                if (next != Next.START) {
                    Carried.end(context)
                    letGo(context)
                }
            }
        }
    }

    /**
     * Bound by [CarriedJob] from its own process, where the tunnel is off and nothing said so: this process died, and no [Keeper]
     * was made again. It decides as after a death; what it decides takes the job away or makes it anew, which tells the job.
     */
    class Untold : Service() {
        override fun onCreate() {
            super.onCreate()
            NetworkProcess.ensure(this)
            // The job's notice stands, without a sound.
            shownQuietly = true
            comeBack(applicationContext, After.UNTOLD)
        }

        override fun onBind(intent: Intent?): IBinder = Binder()
    }

    /**
     * The started service beside the tunnel's, which Android makes again after their process died. It holds nothing and does
     * nothing while the tunnel runs; made again, it brings the tunnel back ([comeBack]).
     *
     * **From [onCreate], not at a start with no intent:** where the process that died was the app's only one, as it is unless a
     * screen of the audit's was open of late, Android 10 to 13 take the app as idle the moment the new process begins, and end its
     * started services at once, before that start is told (`OomAdjuster`, `ActiveServices.stopInBackgroundLocked`;
     * from 14 on not one "just started"). The service is made all the same, and the process stays (run 51076539201: "Stopping
     * service due to app idle" on 10 and 12, 20 ms after the process began).
     */
    class Keeper : Service() {
        override fun onCreate() {
            super.onCreate()
            val afterDeath = !asked
            if (afterDeath) saysFirst(this)
            NetworkProcess.ensure(this)
            if (afterDeath) {
                madeAgain = true
                comeBack(applicationContext, After.DEATH)
            }
        }

        override fun onBind(intent: Intent?): IBinder? = null

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

        override fun onDestroy() {
            super.onDestroy()
            // Ended by Android, or by a maker's battery saver, while the tunnel runs: nothing would bring the tunnel back.
            if (ending.get() > 0) ending.decrementAndGet() else if (!over) NetworkVpnService.keepAgain()
        }
    }

    /** Android tells Advanced that an update replaced it. Not exported: only the system sends it. */
    class Replaced : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
            NetworkProcess.ensure(context)
            val pending = goAsync()
            // With Android's always-on VPN set for it, Android starts the network part itself: whichever comes second finds the
            // tunnel up, or its start under way.
            decide(context, After.UPDATE) { next ->
                if (!NetworkVpnService.meantNow) {
                    // An update keeps the job of the run before; what it holds is not for this one.
                    if (next != Next.START) Carried.end(context)
                    when (next) {
                        Next.START -> {
                            begins(context)
                            start(context)
                        }
                        Next.GIVE_UP -> gaveUp(context)
                        Next.STAY_OFF -> Unit
                    }
                }
                pending.finish()
            }
        }
    }

    private const val KEEP = "org.visadahyu.datapavan.network.KEEP"
    private const val TAG = "DatapavanReturn"
}
