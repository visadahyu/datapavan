package org.visadahyu.datapavan.safety

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The audit's tracker scan, served from the main process's memory to Advanced's network part while ADR 0047's profile
 * is on (W9, part 1, the audit's settled question 5): the scan's file then never exists, and tracker blocking's
 * code-dependent grades read it this way instead. The audit's service is not exported, and answers only this app's
 * own UID; the network part binds without creating it, so that it never starts the audit: without the main process
 * running, no scan is in memory, and blocking keeps every code-dependent row as it does without a scan.
 */
object ScanShare {
    /** The audit's service, in the main process. */
    const val SERVICE = "org.visadahyu.datapavan.audit.ScanService"

    /**
     * The one call, one way: the asker's binder, which the audit answers with [ANSWER], one way too. Never a synchronous
     * call: the audit's process may be frozen by Android's freezer while it sits in the background, and from Android 12,
     * where the freezer runs, Android ends a frozen process that a synchronous call reached (at its next thaw, "Sync
     * transaction while in frozen state"; from Android 14's later releases on also while it is still frozen, "Sync
     * transaction while frozen"), so a synchronous read took the audit's memory and its held screen-off with it
     * (BH1, unit 3: seen on the Android 17 emulator, the network part's call code 1 into the frozen audit). A one-way
     * call waits in the frozen process's queue and is answered once it runs again; the read gives up before that.
     */
    const val ASK = IBinder.FIRST_CALL_TRANSACTION + 1

    /** The audit's answer to [ASK]: the scan's text, as the file would hold it, or null for none. */
    const val ANSWER = IBinder.FIRST_CALL_TRANSACTION

    /**
     * The scan's text from the audit's memory, waiting at most [waitMs] for the audit's service and as long again for its
     * answer; null where none is there or none came in time (an audit frozen in the background answers only once it runs
     * again, too late for this read). Never the main thread.
     */
    fun read(context: Context, waitMs: Long = 500): String? {
        check(Looper.myLooper() != Looper.getMainLooper()) { "The scan is read off the main thread" }
        val ready = CountDownLatch(1)
        var binder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                binder = service
                ready.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val intent = Intent().setClassName(context, SERVICE)
        // No BIND_AUTO_CREATE: connected only while the audit's process holds the service.
        if (!context.bindService(intent, connection, 0)) {
            // Android holds the connection even where it refuses the binding: released all the same (review C10).
            try {
                context.unbindService(connection)
            } catch (e: IllegalArgumentException) {
                // Not registered after all.
            }
            return null
        }
        return try {
            if (!ready.await(waitMs, TimeUnit.MILLISECONDS)) return null
            val answer = Answer()
            val data = Parcel.obtain()
            try {
                data.writeStrongBinder(answer)
                if (binder?.transact(ASK, data, null, IBinder.FLAG_ONEWAY) != true) return null
            } catch (e: RemoteException) {
                return null
            } finally {
                data.recycle()
            }
            answer.await(waitMs)
        } finally {
            context.unbindService(connection)
        }
    }

    /**
     * The audit's side of [ASK], on its service's binder thread: answers the asker the call [data] holds with [scan], one
     * way. A call from another UID is refused by the service before this.
     */
    fun answer(data: Parcel, scan: String?) {
        val asker = data.readStrongBinder() ?: return
        val out = Parcel.obtain()
        try {
            out.writeString(scan)
            asker.transact(ANSWER, out, null, IBinder.FLAG_ONEWAY)
        } catch (e: RemoteException) {
            // The asker has gone: it no longer waits.
        } finally {
            out.recycle()
        }
    }

    /** The asker's binder: takes the one answer, only from this app's own UID. */
    private class Answer : Binder() {
        private val done = CountDownLatch(1)

        @Volatile
        private var text: String? = null

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != ANSWER) return super.onTransact(code, data, reply, flags)
            if (getCallingUid() != Process.myUid()) return false
            text = data.readString()
            done.countDown()
            return true
        }

        fun await(waitMs: Long): String? = if (done.await(waitMs, TimeUnit.MILLISECONDS)) text else null
    }
}
