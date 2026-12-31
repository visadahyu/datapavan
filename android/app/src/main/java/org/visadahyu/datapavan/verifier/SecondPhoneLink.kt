package org.visadahyu.datapavan.verifier

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The isolated process that reads another phone's codes or answer ended, could not be started, or did not answer. */
internal class ReaderStopped(message: String?) : IOException(message)

/**
 * One isolated process of [SecondPhoneService], by the name of its [instance], bound at the first [call] and let go by [close], which
 * ends it. A process that dies is not bound again: what it held is lost with it, and the caller begins anew. Every call has an end,
 * since a process that a stranger's bytes took over could keep it for ever.
 */
internal class SecondPhoneLink(context: Context, private val instance: String) : ReaderProcess {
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
            bound.completeExceptionally(ReaderStopped("the reader's process ended"))
        }

        override fun onNullBinding(name: ComponentName) {
            bound.completeExceptionally(ReaderStopped("the reader gave no binder"))
        }
    }

    override fun <T> call(work: (ISecondPhone) -> T): T {
        val answer = CompletableFuture<T>()
        synchronized(this) {
            if (!begun) {
                begun = true
                val service = Intent(context, SecondPhoneService::class.java)
                if (!context.bindIsolatedService(service, Context.BIND_AUTO_CREATE, instance, { it.run() }, connection)) {
                    bound.completeExceptionally(ReaderStopped("the reader's service could not be bound"))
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
                throw ReaderStopped("let go")
            }
        }
        return try {
            answer.get(START_MS + SecondPhoneService.TIME_LIMIT_MS + MARGIN_MS, TimeUnit.MILLISECONDS)
        } catch (error: ExecutionException) {
            throw ReaderStopped(error.cause?.toString())
        } catch (_: TimeoutException) {
            throw ReaderStopped("the reader's process did not answer")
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
        bound.completeExceptionally(ReaderStopped("let go"))
        Unit
    }

    private companion object {
        /** Starting an isolated process takes well under a second; a slow phone gets far longer. */
        const val START_MS = 20_000L

        /** For the answer of a call that took its whole time to come back. */
        const val MARGIN_MS = 2_000L
    }
}
