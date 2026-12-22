package org.visadahyu.datapavan.network

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * The network part's screens started in its process: the last one's stop is when they have closed (the maintainer's
 * decision of 2026-12-19; docs/network-memory.md, "Freed pages given back"). A screen stopped for a configuration
 * change starts again at once, which cancels what its stop asked for.
 */
internal class OpenScreens {
    private val started: MutableSet<Any> = Collections.newSetFromMap(IdentityHashMap())

    /** [screen] started. */
    fun started(screen: Any) {
        started += screen
    }

    /** [screen] stopped: true when no screen of this process is started now. */
    fun stopped(screen: Any): Boolean {
        started -= screen
        return started.isEmpty()
    }
}

/**
 * When the network part's screens have closed, as a user closes them, the memory they freed goes back to the system:
 * the Java objects they left by a collection, and what those held natively with them, then the native allocator's free
 * pages by its own purge ([Engine.nativePurgeMemory]). The maintainer's decision of 2026-12-19 (docs/network-memory.md):
 * the footprint after the screen closes is the network part's lasting memory, which read over the 36 MB budget on Android
 * 10 with the same live memory (CI run 50458609334), and the budget stays. What Android 10's kernel holds beyond what the
 * allocator could give back is [SmallPages]'s.
 *
 * Asked [AFTER_MS] after the last screen stopped, once the screens' own ends have run, and dropped if a screen starts
 * again before; also at Android's `TRIM_MEMORY_UI_HIDDEN` and above ([NetworkVpnService.onTrimMemory]), which Android
 * sends where no foreground service holds the process: while the tunnel runs its service does, so the screens' stop is
 * what tells (docs/network-memory.md, "The forced trim"). On a thread of its own, at the lowest priority, never on a path
 * that carries traffic, and one at a time.
 */
internal object FreedPages {
    /** After the last screen stopped: its activity's destruction and Compose's disposal come after the stop. */
    const val AFTER_MS = 5_000L

    private const val TAG = "Network"
    private val running = AtomicBoolean(false)
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** How many times the pages were given back in this process, and the native purge's last answer; debug builds' dump. */
    val given = AtomicInteger(0)
    val lastPurge = AtomicInteger(-1)

    /** Watches the screens of this process from now on; called once, at the process's first component (NetworkProcess). */
    fun watch(app: Application) {
        app.registerActivityLifecycleCallbacks(Watch(app))
    }

    /** Gives back now what was freed, unless a give-back already runs. [why] goes into debug builds' log. */
    fun giveBack(context: Context, why: String) {
        if (!running.compareAndSet(false, true)) return
        val app = context.applicationContext
        thread(name = "network-freed-pages", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            try {
                // The screens' objects, and through their cleaners and finalizers the native memory they held.
                Runtime.getRuntime().gc()
                System.runFinalization()
                val purge = Engine.nativePurgeMemory()
                lastPurge.set(purge)
                given.incrementAndGet()
                if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    Log.i(TAG, "Freed pages given back ($why): the allocator's purge $purge")
                }
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "The native allocator's purge is not in this build", e)
            } finally {
                running.set(false)
            }
        }
    }

    private class Watch(private val app: Application) : Application.ActivityLifecycleCallbacks {
        private val screens = OpenScreens()
        private val ask = Runnable { giveBack(app, "screens closed") }

        override fun onActivityStarted(activity: Activity) {
            screens.started(activity)
            main.removeCallbacks(ask)
        }

        override fun onActivityStopped(activity: Activity) {
            if (screens.stopped(activity)) {
                main.removeCallbacks(ask)
                main.postDelayed(ask, AFTER_MS)
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
