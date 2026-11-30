package org.visadahyu.datapavan.safety

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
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

    /** The one call: the scan's text, as the file would hold it, or null for none. */
    const val READ = IBinder.FIRST_CALL_TRANSACTION

    /** The scan's text from the audit's memory, waiting at most [waitMs]; null where none is there. Never the main thread. */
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
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                if (binder?.transact(READ, data, reply, 0) != true) null else reply.readString()
            } catch (e: RemoteException) {
                null
            } finally {
                data.recycle()
                reply.recycle()
            }
        } finally {
            context.unbindService(connection)
        }
    }
}
