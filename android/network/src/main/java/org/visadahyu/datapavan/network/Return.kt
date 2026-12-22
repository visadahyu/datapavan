package org.visadahyu.datapavan.network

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
 * - **After a death** Android makes the service again, about a second later, with no intent: the service is sticky while the
 *   tunnel is meant to run ([NetworkVpnService.onStartCommand]).
 * - **After an update** Android tells the app that it was replaced ([Replaced]).
 *
 * Only where the tunnel was meant to run: it ran in this boot, and neither the user nor another VPN ended it since
 * ([TunnelState.meantToRun]). Never before onboarding is done, and never over another VPN: `VpnService.prepare`, which could
 * take another's slot, is not called, and where another app holds it `establish` gives no tunnel, which ends the return as
 * [NetworkVpnService.onRevoke] would have. At most [MOST] times in a row; then the tunnel stays off, and one notification says so.
 */
internal object Return {
    /** What ended the tunnel: its process died, or Advanced was replaced by an update. */
    enum class After { DEATH, UPDATE }

    enum class Next { START, STAY_OFF, GIVE_UP }

    /** Starts in a row after which it stays off. Android waits longer before each one: 1 s, then 4, 16 and 64. */
    const val MOST = 3

    /** A tunnel that ran for this long ended a row: the next death begins a new one. */
    const val SOUND_MS = 10 * 60 * 1_000L

    /** The notice made ready before a second start in a row goes once the tunnel ran for this long. */
    const val UP_MS = 10_000L

    /**
     * What to do after [after]. [meant] is whether the tunnel was meant to run, null where the sealed settings cannot be
     * opened: after a death Android made the service again, which it does for a running tunnel alone, so it starts, and
     * holds every app until they open; after an update nothing tells it, and it stays off.
     */
    fun next(after: After, meant: Boolean?, setupDone: Boolean, inARow: Int): Next = when {
        !setupDone -> Next.STAY_OFF
        meant == false || (meant == null && after == After.UPDATE) -> Next.STAY_OFF
        inARow >= MOST -> Next.GIVE_UP
        else -> Next.START
    }

    /**
     * Whether the notice that the tunnel is off is shown before this start, the [inARow]th after another: from the second on.
     * Where the process dies again before the tunnel is up, Android itself may give the app up (a second crash within a
     * minute), and nothing of the network part's runs any more to say so: the notice then stands.
     */
    fun noticeFirst(inARow: Int): Boolean = inARow >= 1

    /**
     * Reads the settings once they opened, off the main thread, decides, and keeps the count on the disk before anything can
     * die again; then [then] on the main thread.
     */
    fun decide(context: Context, after: After, then: (Next) -> Unit) {
        val sealed = SealedSettings.of(context)
        sealed.afterOpen {
            val open = sealed.state == SealedSettings.State.OPEN
            val row = if (open) TunnelState.returns(context) else 0
            val next = next(
                after,
                meant = if (open) TunnelState.meantToRun(context) else null,
                setupDone = Setup.done(context),
                inARow = row,
            )
            Log.i(TAG, "After ${if (after == After.DEATH) "its process died" else "an update"}: $next, $row in a row before")
            when (next) {
                Next.START -> {
                    if (open) TunnelState.returned(context, row + 1)
                    if (noticeFirst(row)) Notices.show(context, Notices.Kind.STOPPED, true)
                }
                Next.GIVE_UP -> {
                    TunnelState.stopped(context)
                    Notices.show(context, Notices.Kind.STOPPED, true)
                }
                Next.STAY_OFF -> Unit
            }
            Handler(Looper.getMainLooper()).post { then(next) }
        }
    }

    /**
     * Starts the service for a return after an update. Android 12 and later let an app start a service as they tell it that it
     * was replaced; 10 and 11 refuse one in the background, but not that the app binds its own, which makes the service too: it
     * then sets the tunnel up, Android binds it as a VPN's, and it starts itself ([NetworkVpnService.onBind]).
     */
    fun start(context: Context) {
        val app = context.applicationContext
        val intent = Intent(app, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_RETURN)
        try {
            app.startService(intent)
        } catch (e: IllegalStateException) {
            Log.i(TAG, "Android starts no service from the background here: it is bound first", e)
            if (!app.bindService(intent, Holding, Context.BIND_AUTO_CREATE)) release(app)
        }
    }

    /** Lets go of the binding of [start], once the service was started itself, or could not set the tunnel up. */
    fun release(context: Context) = try {
        context.applicationContext.unbindService(Holding)
    } catch (e: IllegalArgumentException) {
        // Never bound: Android let the service start.
        Log.d(TAG, "No binding to let go of", e)
        Unit
    }

    private object Holding : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
        override fun onServiceDisconnected(name: ComponentName?) = Unit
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
                if (next == Next.START && !NetworkVpnService.running.value) start(context)
                pending.finish()
            }
        }
    }

    private const val TAG = "DatapavanReturn"
}
