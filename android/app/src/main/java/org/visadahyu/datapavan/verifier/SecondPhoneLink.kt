package org.visadahyu.datapavan.verifier

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * One isolated process of [SecondPhoneService], by the name of its [instance], bound at the first [call] and let go by [close], which
 * ends it. A process that dies is not bound again: what it held is lost with it, and the caller begins anew. Every call blocks, so
 * never on the main thread, and has an end: a process that a stranger's bytes took over could keep it for ever.
 */
internal class SecondPhoneLink(context: Context, private val instance: String) : AutoCloseable {
    private val context = context.applicationContext
    private val bound = CompletableFuture<ISecondPhone>()
    private val caller = Executors.newSingleThreadExecutor { Thread(it, "second-phone-$instance").apply { isDaemon = true } }
    private var begun = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            bound.complete(ISecondPhone.Stub.asInterface(service))
        }

        override fun onServiceDisconnected(name: ComponentName) = Unit

        override fun onBindingDied(name: ComponentName) {
            bound.completeExceptionally(RemoteException("the reader's process ended"))
        }

        override fun onNullBinding(name: ComponentName) {
            bound.completeExceptionally(RemoteException("the reader gave no binder"))
        }
    }

    /** What [work] gives in the process. Any failure of the process, its silence included, is a RemoteException. */
    fun <T> call(work: (ISecondPhone) -> T): T {
        val answer = CompletableFuture<T>()
        synchronized(this) {
            if (!begun) {
                begun = true
                val service = Intent(context, SecondPhoneService::class.java)
                if (!context.bindIsolatedService(service, Context.BIND_AUTO_CREATE, instance, { it.run() }, connection)) {
                    bound.completeExceptionally(RemoteException("the reader's service could not be bound"))
                }
            }
            try {
                caller.execute {
                    try {
                        answer.complete(work(bound.get(START_MS, TimeUnit.MILLISECONDS)))
                    } catch (error: Exception) {
                        answer.completeExceptionally(error)
                    }
                }
            } catch (_: RejectedExecutionException) {
                throw RemoteException("let go")
            }
        }
        return try {
            answer.get(START_MS + SecondPhoneService.TIME_LIMIT_MS + MARGIN_MS, TimeUnit.MILLISECONDS)
        } catch (error: ExecutionException) {
            throw RemoteException(error.cause?.toString())
        } catch (_: TimeoutException) {
            throw RemoteException("the reader's process did not answer")
        }
    }

    override fun close() = synchronized(this) {
        caller.shutdownNow()
        if (begun) {
            try {
                context.unbindService(connection)
            } catch (_: IllegalArgumentException) {
                // Not bound any more.
            }
        }
        begun = true
        bound.completeExceptionally(RemoteException("let go"))
        Unit
    }

    private companion object {
        /** Starting an isolated process takes well under a second; a slow phone gets far longer. */
        const val START_MS = 20_000L

        /** For the answer of a call that took its whole time to come back. */
        const val MARGIN_MS = 2_000L
    }
}
