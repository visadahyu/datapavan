package org.visadahyu.datapavan.network

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import org.visadahyu.datapavan.setup.Setup

/**
 * The tunnel started again by itself after its process died or Advanced was updated (ADR 0034, amended by the maintainer on
 * 2026-12-22, «بله، روشن شود»). Android does neither: an always-on VPN is started when it is set, at a user's first unlock
 * and once its package was replaced, never after its process died (AOSP's `Vpn.startAlwaysOnVpn` and its callers, Android 10
 * to 16), and a VPN that is not always-on is started by nobody. Until then every app goes out directly, the ones sent through
 * a tool or a WireGuard configuration among them.
 *
 * - **After a death** Android makes a started, sticky service again, about a second later, with no intent. The tunnel's own was
 *   not made again on the emulators of Android 10, 12, 14 and 15 (run 51065722188). So a second service is started beside it, in
 *   the same process and for as long, which nothing binds ([Keeper]): Android makes that one again, and it brings the tunnel back
 *   as after an update.
 * - **After an update** Android tells the app that it was replaced ([Replaced]).
 *
 * Only where the tunnel was meant to run: it ran in this boot, neither the user nor another VPN ended it since, and after an
 * update the user had not seen it off either, as after a "Force stop" in Android's settings, which tells the app nothing
 * ([TunnelState.meantToRun]). Never before onboarding is done, but after a wipe while the tunnel ran ([next]), and never over
 * another VPN: `VpnService.prepare`, which could
 * take another's slot, is not called, and where another app holds it `establish` gives no tunnel, which ends the return as
 * [NetworkVpnService.onRevoke] would have. At most [MOST] times in a row; then the tunnel stays off, and one notification says so.
 *
 * That notification is shown before each return, without a sound before the first in a row, and goes once the tunnel is back:
 * where the process crashes again before that, within a minute or two, Android gives the app up (AOSP's `AppErrors`, Android
 * 10 to 16), nothing of the network part's runs any more to say so, and the notification stands. A crash later on Android
 * tries again, since it holds the process of a VPN that is up; not while a screen of the network part is open, where Android's
 * own dialog says that the app stopped.
 */
internal object Return {
    /** What ended the tunnel: its process died, or Advanced was replaced by an update. */
    enum class After { DEATH, UPDATE }

    enum class Next { START, STAY_OFF, GIVE_UP }

    /** Starts in a row after which it stays off. Android waits longer before each one: 1 s, then 4, 16 and 64. */
    const val MOST = 3

    /** A tunnel that ran for this long ended a row: the next death begins a new one. */
    const val SOUND_MS = 10 * 60 * 1_000L

    /** From the second return in a row on, the notice goes once the tunnel ran for this long; the first's goes as it is up. */
    const val UP_MS = 10_000L

    /** How many returns in a row came before the one under way, as [decide] read it. Main thread only. */
    private var before = 0

    /** Whether [start] holds a binding of the service. Main thread only. */
    private var bound = false

    /**
     * What to do after [after]. [meant] is whether the tunnel was meant to run, null where the sealed settings cannot be
     * opened: after a death Android made the service again, which it does for a running tunnel alone, so it starts, and
     * holds every app until they open; after an update nothing tells it, and it stays off.
     *
     * **After a wipe** the disk says nothing of the tunnel, and onboarding's start step is taken back ([setupDone] false; ADR
     * 0047, decision 7, amended on 2026-12-22). After a death Android's own start is then what says that it ran: it goes on as it
     * was where its frozen copy came back ([carried], [Carried]), and holds every app where not ([HeldStart]). After an update
     * it stays off.
     */
    fun next(after: After, meant: Boolean?, setupDone: Boolean, inARow: Int, carried: Boolean = false): Next = when {
        !setupDone && after == After.UPDATE -> Next.STAY_OFF
        setupDone && !carried && (meant == false || (meant == null && after == After.UPDATE)) -> Next.STAY_OFF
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
     * keeps the count on the disk before anything can die again; then [then] on the main thread, which shows the notice
     * ([begins], [gaveUp]) where nothing else decided meanwhile. While the settings are not open no count is kept, and only
     * Android's own growing waits bound a row.
     */
    fun decide(context: Context, after: After, then: (Next) -> Unit) = NetworkProcess.later {
        val sealed = SealedSettings.of(context)
        sealed.afterOpen {
            val open = sealed.state == SealedSettings.State.OPEN
            val setupDone = Setup.done(context)
            val kept = if (after == After.DEATH) Carried.read(context) else null
            val carried = kept?.copy != null
            // After a wipe nothing is written to the disk: the count is the job's, or none, and Android's waits then bound a row.
            val wiped = carried || !setupDone
            val row = if (wiped) kept?.returns ?: 0 else if (open) TunnelState.returns(context) else 0
            val next = next(after, meant(open, sealed.lost) { TunnelState.meantToRun(context, after) }, setupDone, inARow = row, carried)
            Log.i(TAG, "After ${if (after == After.DEATH) "its process died" else "an update"}: $next, $row in a row before")
            if (next == Next.START && wiped) {
                Carried.count(context, row + 1, kept?.copy)
            } else if (next == Next.START && open) {
                TunnelState.returned(context, row + 1)
            }
            // For "Now": Android makes the service again for a running tunnel alone; an update ended one where it was meant to run.
            if (after == After.DEATH || next != Next.STAY_OFF) {
                Stretches.ended(if (after == After.DEATH) Stretches.Why.ITSELF else Stretches.Why.UPDATE, Stretches.endedAt(context))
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
     * tunnel is off, taken away by [back]. Main thread only, as the next three.
     */
    fun begins(context: Context) {
        copy?.let(Frozen::restore)
        // One left standing by the return before would keep this one from sounding.
        if (before == 1) Notices.show(context, Notices.Kind.STOPPED, false)
        Notices.show(context, Notices.Kind.STOPPED, true, quiet = !sounds(before))
    }

    /** The tunnel is back: how long the notice stays ([noticeStaysMs]). */
    fun back(): Long = noticeStaysMs(before)

    /** The tunnel stays off until the user starts it, and the notice says so. */
    fun gaveUp(context: Context) {
        TunnelState.stopped(context)
        Notices.show(context, Notices.Kind.STOPPED, true)
    }

    /**
     * A return whose tunnel could not be set up: another VPN took the slot while nothing of the network part ran, or the
     * user took the consent back ([slotGone]), which Android then told nobody ([NetworkVpnService.onRevoke]); or Android or
     * the engine failed, which the notice says.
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
     */
    fun keep(context: Context): Boolean = try {
        context.startService(Intent(context, Keeper::class.java).setAction(KEEP)) != null
    } catch (e: IllegalStateException) {
        Log.w(TAG, "The service beside the tunnel's was not started", e)
        false
    }

    /** The tunnel ended while its process lives: a death of it from now on is none of the tunnel's. */
    fun letGo(context: Context) {
        context.stopService(Intent(context, Keeper::class.java))
    }

    /**
     * The started service beside the tunnel's, which Android makes again after their process died. It holds nothing and does
     * nothing while the tunnel runs; made again with no intent, it decides ([decide]) and starts the tunnel's service as after an
     * update ([start]), or ends.
     */
    class Keeper : Service() {
        private var ended = false

        override fun onCreate() {
            super.onCreate()
            NetworkProcess.ensure(this)
        }

        override fun onBind(intent: Intent?): IBinder? = null

        override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
            if (intent == null) comeBack()
            return START_STICKY
        }

        private fun comeBack() = decide(this, After.DEATH) { next ->
            // A start, by the user or Android's always-on VPN, or a stop that came meanwhile decides.
            if (ended || NetworkVpnService.meantNow) return@decide
            when (next) {
                Next.START -> {
                    begins(this)
                    start(this)
                }
                Next.GIVE_UP -> {
                    gaveUp(this)
                    staysOff()
                }
                Next.STAY_OFF -> staysOff()
            }
        }

        private fun staysOff() {
            Carried.end(this)
            stopSelf()
        }

        override fun onDestroy() {
            ended = true
            super.onDestroy()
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
