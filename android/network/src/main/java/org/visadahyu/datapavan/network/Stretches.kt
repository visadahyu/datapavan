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

    /**
     * One stretch: why, when it began by the phone's clock, and its length in ms, each null where nothing says it. [moved] is what
     * Android counted of the apps' traffic in it ([org.visadahyu.datapavan.network.outside.Outside]): null where nothing is said of
     * it, as while it is not known yet, and of a setup again, which is too short to be counted at both ends. A setup again in which no
     * stretch was seen, and one could have been missed, has no length, and in [most] how long it can have been at the most.
     */
    data class Stretch(val why: Why, val at: Long?, val lasted: Long?, val moved: Moved? = null, val most: Long? = null)

    /** What all the apps that the tunnel carries moved in a stretch, together, at the least; [ways] is null where it is not known. */
    internal data class Moved(val ways: org.visadahyu.datapavan.network.outside.Ways?)

    /** The stretches, the newest first, and how many older ones are no longer kept. */
    data class Told(val stretches: List<Stretch> = emptyList(), val dropped: Int = 0) {
        fun plus(one: Stretch): Told {
            val all = listOf(one) + stretches
            return Told(all.take(KEPT), dropped + (all.size - KEPT).coerceAtLeast(0))
        }
    }

    private val flow = MutableStateFlow(Told())
    val told: StateFlow<Told> get() = flow.asStateFlow()

    /** A stretch that began and has not ended. */
    private class Open(val why: Why, val at: Long?, val since: Long?)

    private var open: Open? = null

    /**
     * The tunnel ended at [at] by the phone's clock, null where nothing says it, and at [since] by the time since the phone started,
     * where it ended in this process. The first of several, with no tunnel between, is the one that began the stretch.
     */
    @Synchronized
    fun ended(why: Why, at: Long?, since: Long? = null) {
        if (open == null) open = Open(why, at, since)
    }

    /**
     * The tunnel is up at [now] by the phone's clock, [boot] by the time since the phone started: an open stretch has its length, which it
     * gives back. By the time since the start where the stretch began in this process, so that a clock set meanwhile changes
     * nothing in it; else by the clock, and a clock set back gives none.
     */
    @Synchronized
    fun began(now: Long, boot: Long? = null): Stretch? {
        val was = open ?: return null
        open = null
        val lasted = if (was.since != null && boot != null) boot - was.since else was.at?.let { now - it }
        return Stretch(was.why, was.at, lasted?.takeIf { it >= 0 }).also(::add)
    }

    /** What moved in [stretch], as [began] gave it, is known now; nothing where it is no longer kept. */
    @Synchronized
    fun moved(stretch: Stretch, moved: Moved) {
        val now = flow.value
        flow.value = now.copy(stretches = now.stretches.map { if (it === stretch) it.copy(moved = moved) else it })
    }

    /** A setup again let apps out for [lasted] ms from [at] on; nothing where none could be seen. */
    @Synchronized
    fun gap(why: Why, at: Long, lasted: Long) {
        if (lasted > 0) add(Stretch(why, at, lasted))
    }

    /** A setup again was not looked at for [most] ms from [at] on: apps may have been out for as long as that, or not at all. */
    @Synchronized
    fun unseen(why: Why, at: Long, most: Long) = add(Stretch(why, at, null, most = most))

    private fun add(one: Stretch) {
        flow.value = flow.value.plus(one)
    }

    /** A wipe, or the profile's screen-off. A stretch still open goes on, since nothing of it was told. */
    @Synchronized
    fun forget() {
        flow.value = Told()
    }

    /** The profile's screen-on: a stretch while the screen was off stays, and what moved in it goes, as all that was counted then does. */
    @Synchronized
    fun forgetMoved() {
        val now = flow.value
        flow.value = now.copy(stretches = now.stretches.map { if (it.moved != null) it.copy(moved = Moved(null)) else it })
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
 * tunnel's address, looked at every few milliseconds until the tunnel held for [SETTLED_MS].
 *
 * On a busy phone two looks can lie far apart, and a gap between them is not seen (docs/ci-flakes.md, runs 51631735082 and 52238563112:
 * 27 ms of one). So it is kept how long the longest time was in which one could have been missed ([blind]); and a gap that is seen counts from the
 * last look that still found the tunnel, so that its length is what it was at the most, some milliseconds too long on a phone at rest.
 */
internal class GapWatch(private val settledMs: Long = SETTLED_MS, private val mostMs: Long = MOST_MS) {
    /**
     * A moment by two clocks: how long the phone was [awake], by which lengths are told, since no app sends while it sleeps and no look is made
     * then; and the time since boot, [at], by which it is said when something began. Neither changes with a clock set anew.
     */
    data class Moment(val awake: Long, val at: Long)

    private var began: Long? = null
    private var last = 0L
    private var wasInside = true
    private var insideSince = 0L

    /** When the last look that found the tunnel began. */
    private var found: Moment? = null

    /** How long apps were outside so far, at the most, and since when. */
    var outside = 0L
        private set
    var since: Long? = null
        private set

    /** The longest time in which a gap could have been missed, and since when: up to the end of a look that found the tunnel as the one before did. */
    var blind = 0L
        private set
    var blindSince = 0L
        private set

    /**
     * One look, [from] when it began until the phone was awake for [now]: whether the watch is over, the setup being [done] and the tunnel back
     * for long enough. [asking] is the moment before Android was asked for the new tunnel, null until then: before it the old one stands.
     */
    fun look(from: Moment, now: Long, inside: Boolean, done: Boolean, asking: Moment?): Boolean {
        val start = began ?: now.also {
            began = it
            insideSince = it
        }
        val before = found
        // From here on a gap can have begun, as far as the looks tell.
        val open = if (before == null || asking != null && asking.awake > before.awake) asking else before
        if (!wasInside) {
            outside += now - last
        } else if (!inside) {
            val left = open ?: from
            outside += now - left.awake
            if (since == null) since = left.at
        } else if (asking != null && open != null && now - open.awake > blind) {
            blind = now - open.awake
            blindSince = open.at
        }
        if (inside && !wasInside) insideSince = now
        if (inside) found = from
        wasInside = inside
        last = now
        return now - start >= mostMs || (done && inside && now - insideSince >= settledMs)
    }

    companion object {
        /** The old tunnel may still answer as the setup returns, and go a moment after. */
        const val SETTLED_MS = 1_500L
        const val MOST_MS = 30_000L

        /** From here on a time without a look is told, as lab/handover asks for the gaps that are seen (check.py, TOLD_FROM). */
        const val BLIND_MS = 20L
    }
}

/**
 * [GapWatch] on a thread of its own, from before a setup again ([begin]) until some time after it ([made]): [inside] says
 * whether a new socket gets the tunnel now, and [told] is given why, since when by the time since boot, and for how long, where
 * apps were outside at all; [missed] is given the same where none was seen, and one of up to that length could have been missed since Android was
 * asked for the new tunnel ([asking]). A setup that begins while the one before is still watched is watched with it, as one stretch; and
 * a tunnel that ended meanwhile ([cancel]) is no gap, but a stretch of its own ([Stretches.ended]).
 */
internal class GapThread(
    private val inside: () -> Boolean,
    private val clock: () -> GapWatch.Moment,
    private val missed: (why: Stretches.Why, since: Long, most: Long) -> Unit = { _, _, _ -> },
    private val told: (why: Stretches.Why, since: Long, lasted: Long) -> Unit,
) {
    private var making = 0
    private var watching: Any? = null
    private var asked: GapWatch.Moment? = null

    /** Whether a setup again is still looked at: what it comes to is told once it is over, and one that begins until then is told with it. */
    @get:Synchronized
    val watched: Boolean get() = watching != null

    @Synchronized
    fun begin(why: Stretches.Why) {
        making++
        if (watching != null) return
        val mine = Any()
        watching = mine
        asked = null
        Thread { watch(why, mine) }.apply {
            name = "network-gap"
            isDaemon = true
            // Its looks are some milliseconds apart, and a gap can be as short as ten. It runs for a second or two at each setup.
            priority = Thread.MAX_PRIORITY
        }.start()
    }

    /** Android is asked for the new tunnel next: from now on there can be a gap, also before the first look of a thread that is held up. */
    @Synchronized
    fun asking() {
        if (watching != null && asked == null) asked = clock()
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
            val from = clock()
            val now = inside()
            synchronized(this) {
                if (watching !== mine) return
                if (watch.look(from, clock().awake, now, done = making == 0, asked)) {
                    watching = null
                    val since = watch.since
                    if (since != null) told(why, since, watch.outside) else if (watch.blind >= GapWatch.BLIND_MS) missed(why, watch.blindSince, watch.blind)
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
