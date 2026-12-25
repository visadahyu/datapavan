package org.visadahyu.datapavan.network

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Each stretch in which apps were without the tunnel, for "Now" to say with its length (the maintainer, 2026-12-22; ADR 0044,
 * amended that day): while it was set up again, after its process died, after an update of Advanced, after the user's stop
 * and while another VPN had its place. In that time every app goes out directly, the ones sent through a tool or a WireGuard
 * configuration among them, unless Android blocks connections without a VPN, and the network part sees nothing of it.
 *
 * In this process's memory alone, no app and no destination among it, at most [KEPT]; it goes with the process, with a wipe,
 * and under ADR 0047's profile at each screen-off. What happened before the process began is known from Android, which keeps
 * when and why an app's process ended ([endedAt], Android 11 and later).
 */
internal object Stretches {
    enum class Why {
        /** Set up again for another list of apps left out. */
        LIST,

        /** Set up again since a network uses its addresses (ADR 0041). */
        ADDRESSES,

        /** Set up again for anything else, as at the end of a hold. */
        SET_UP,

        /** Its process died, or it could not go on. */
        ITSELF,

        /** Advanced was updated. */
        UPDATE,

        /** The user turned it off in Datapavan. */
        USER,

        /** Another VPN took the slot, or the user ended it in Android's settings: Android does not say which. */
        TAKEN,
    }

    /** One stretch: why, when it began by the phone's clock, and its length in ms, each null where nothing says it. */
    data class Stretch(val why: Why, val at: Long?, val lasted: Long?)

    /** The stretches, the newest first, and how many older ones are no longer kept. */
    data class Told(val stretches: List<Stretch> = emptyList(), val dropped: Int = 0) {
        fun plus(one: Stretch): Told {
            val all = listOf(one) + stretches
            return Told(all.take(KEPT), dropped + (all.size - KEPT).coerceAtLeast(0))
        }
    }

    private val flow = MutableStateFlow(Told())
    val told: StateFlow<Told> get() = flow.asStateFlow()

    /** The stretch that began and has not ended: why, and when, null where nothing says it. */
    private var open: Pair<Why, Long?>? = null

    /** The tunnel ended at [at]. The first of several, with no tunnel between, is the one that began the stretch. */
    @Synchronized
    fun ended(why: Why, at: Long?) {
        if (open == null) open = why to at
    }

    /** The tunnel is up at [now]: an open stretch has its length. A clock set back meanwhile gives none. */
    @Synchronized
    fun began(now: Long) {
        val (why, at) = open ?: return
        open = null
        add(Stretch(why, at, at?.let { now - it }?.takeIf { it >= 0 }))
    }

    /** A setup again let apps out for [lasted] ms from [at] on; nothing where none could be seen. */
    @Synchronized
    fun gap(why: Why, at: Long, lasted: Long) {
        if (lasted > 0) add(Stretch(why, at, lasted))
    }

    private fun add(one: Stretch) {
        flow.value = flow.value.plus(one)
    }

    /** A wipe, or the profile's screen-off. A stretch still open goes on, since nothing of it was told. */
    @Synchronized
    fun forget() {
        flow.value = Told()
    }

    const val KEPT = 20

    /**
     * When Android says the network process last ended before this one, by the phone's clock; null on Android 10, which keeps no
     * such record. Asked of Android, so never on the main thread.
     */
    fun endedAt(context: Context): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val process = "${context.packageName}:network"
        return context.getSystemService(ActivityManager::class.java)
            ?.getHistoricalProcessExitReasons(context.packageName, 0, 0)
            ?.filter { it.processName == process }?.maxOfOrNull { it.timestamp }
    }
}

/**
 * How long apps are without the tunnel while it is set up again, seen as an app sees it: by whether a new socket gets the
 * tunnel's address, looked at every few milliseconds until the tunnel held for [SETTLED_MS]. [look] is given the time since
 * boot, so that a clock set anew changes no length.
 */
internal class GapWatch(private val settledMs: Long = SETTLED_MS, private val mostMs: Long = MOST_MS) {
    private var began: Long? = null
    private var last = 0L
    private var wasInside = true
    private var insideSince = 0L

    /** How long apps were outside so far, and when that first began, by the time since boot. */
    var outside = 0L
        private set
    var since: Long? = null
        private set

    /** One look at [now]: whether the watch is over, the setup being [done] and the tunnel back for long enough. */
    fun look(now: Long, inside: Boolean, done: Boolean): Boolean {
        val start = began ?: now.also {
            began = it
            insideSince = it
            last = it
        }
        // The time since the last look counts by how it was then.
        if (!wasInside) outside += now - last
        if (!inside && since == null) since = now
        if (inside && !wasInside) insideSince = now
        wasInside = inside
        last = now
        return now - start >= mostMs || (done && inside && now - insideSince >= settledMs)
    }

    companion object {
        /** The old tunnel may still answer as the setup returns, and go a moment after. */
        const val SETTLED_MS = 1_500L
        const val MOST_MS = 30_000L
    }
}

/**
 * [GapWatch] on a thread of its own, from before a setup again ([begin]) until some time after it ([made]): [inside] says
 * whether a new socket gets the tunnel now, and [told] is given why, when by the time since boot, and for how long, where
 * apps were outside at all. A setup that begins while the one before is still watched is watched with it, as one stretch; and
 * a tunnel that ended meanwhile ([cancel]) is no gap, but a stretch of its own ([Stretches.ended]).
 */
internal class GapThread(
    private val inside: () -> Boolean,
    private val clock: () -> Long,
    private val told: (why: Stretches.Why, since: Long, lasted: Long) -> Unit,
) {
    private var making = 0
    private var watching: Any? = null

    /** Whether a setup again is still looked at: what it comes to is told once it is over, and one that begins until then is told with it. */
    @get:Synchronized
    val watched: Boolean get() = watching != null

    @Synchronized
    fun begin(why: Stretches.Why) {
        making++
        if (watching != null) return
        val mine = Any()
        watching = mine
        Thread { watch(why, mine) }.apply {
            name = "network-gap"
            isDaemon = true
        }.start()
    }

    @Synchronized
    fun made() {
        making--
    }

    @Synchronized
    fun cancel() {
        watching = null
    }

    private fun watch(why: Stretches.Why, mine: Any) {
        val watch = GapWatch()
        while (true) {
            val now = inside()
            synchronized(this) {
                if (watching !== mine) return
                if (watch.look(clock(), now, done = making == 0)) {
                    watching = null
                    watch.since?.let { told(why, it, watch.outside) }
                    return
                }
            }
            Thread.sleep(EVERY_MS)
        }
    }

    private companion object {
        const val EVERY_MS = 2L
    }
}
