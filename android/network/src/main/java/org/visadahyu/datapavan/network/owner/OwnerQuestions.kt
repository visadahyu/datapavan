package org.visadahyu.datapavan.network.owner

import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * How many questions whose a connection is Android has taken from this app since the phone's system process started
 * ([OwnerLeak] says why they count on Android 10): kept across the network process's own restarts, so that a tunnel
 * turned off and on, or a process Android ended, does not start it at nothing.
 *
 * It is kept by the phone's boot count, which Android raises at each start of its system process, before any app runs
 * (AOSP's PowerManagerService): so a system process that started again alone, with none of the descriptors its last run
 * lost, starts the count anew too. What is kept is written ahead, by as many as this process asked and at most [STEP]: a
 * process that ends without a word leaves a count too high by that, never too low, and one that stops as it should
 * ([end]) leaves the count itself. One question costs one addition, and the writes grow rare as the questions grow many.
 *
 * It knows nothing of what was asked while this app did not count: by another VPN app, which Android lets no app see, or
 * by this one in a version before the count, or before its data went. What it can know is how long that was ([missedMs]),
 * and how much this phone asks in a day ([perDay]): [OwnerStages.missed] takes the one times the other.
 */
internal class OwnerQuestions(
    private val store: Store,
    /** Time since the phone started, its sleep with it. */
    private val clock: () -> Long = { 0 },
    /** The wall clock, by which the phone's own start is known again: Android's boot count tells only its system process's. */
    private val wall: () -> Long = { 0 },
    /** What a phone is taken to ask in a day while its own rate is not known ([OwnerStages.Bounds.usual]). */
    private val usual: () -> Long = { OwnerStages.Bounds().usual },
) {
    /**
     * What was kept: the [boot] it was counted in; how far the count may have come; when the counting began, moved on by
     * every pause of it; until when the count speaks, what was written ahead reckoned in; when the phone itself started, by
     * the wall clock; how long nobody counted; the phone's own rate, 0 until it is known; and what the user was told.
     */
    data class Kept(
        val boot: Int,
        val upTo: Long,
        val began: Long = 0,
        val until: Long = 0,
        val started: Long = 0,
        val missedMs: Long = 0,
        val perDay: Long = 0,
        val told: Int = 0,
    )

    interface Store {
        /** The phone's boot count, or -1 where it gives none. */
        val boot: Int

        /** What is kept, or null where nothing is; throws nothing. Null also through [opened] false. */
        fun read(): Kept?

        /** Whether what is kept can be read and written now. */
        val opened: Boolean

        fun write(kept: Kept)
    }

    /** What is known at the tunnel's start of the time before it ([begin]). */
    private class Start(val at: Long, val others: Boolean, val alwaysOn: Boolean, val installedMs: Long)

    private val here = AtomicLong()

    /** The flows of this run a question was due for, asked or not: the phone's own rate, whatever the stage leaves unasked. */
    private val met = AtomicLong()

    /** This process's own count up to which what is kept already speaks. */
    @Volatile
    private var ahead = 0L

    /** What this boot's earlier processes asked; null until the store was open once. */
    @Volatile
    private var before: Long? = null

    private var start: Start? = null

    @Volatile
    private var began = -1L
    private var until = 0L

    /** Since when this boot's Android nobody counted its questions, in all, up to this run's start. */
    @Volatile
    var missedMs = 0L
        private set

    /** The phone's own rate in a day, read once from the first whole day of one run; 0 until then. */
    @Volatile
    var perDay = 0L
        private set

    /** What the user was told in this boot: [NOTHING], [WARNED] or [STOPPED]. */
    @Volatile
    var told = NOTHING
        private set

    /** Whether nothing of this count is ever written or shown again: ADR 0047's wipe ran. */
    @Volatile
    var forgotten = false
        private set

    /**
     * The tunnel starts, and with it the counting. What nobody counted before it is reckoned with: since the last count, while
     * another VPN app, one of the [others] on the phone, may have run; and where nothing is known of this boot, as after an
     * update from a version that did not count or after the app's data went, since the phone's start, or since this app was
     * installed ([installedMs] ago) where no other VPN app is there to have asked. Android's always-on VPN ([alwaysOn]),
     * started by Android at its own start, had nobody before it.
     */
    @Synchronized
    fun begin(others: Boolean, alwaysOn: Boolean, installedMs: Long) {
        val now = clock()
        met.set(0)
        start = Start(now, others, alwaysOn, installedMs)
        if (before == null) {
            earlier()
        } else {
            pause(until, now, others)
        }
        write()
    }

    /** The tunnel stopped as it should: the count itself is kept, nothing ahead of it. */
    @Synchronized
    fun end() {
        ahead = here.get()
        until = clock()
        write()
    }

    /** ADR 0047's wipe: what is kept goes with every other setting, and nothing of this count comes back. */
    @Synchronized
    fun forget() {
        forgotten = true
    }

    /** The user was told [what]: kept until the next boot, so that nothing is said twice. */
    @Synchronized
    fun tell(what: Int) {
        told = maxOf(told, what)
        write()
    }

    /** A flow a question was due for. */
    fun met() {
        met.incrementAndGet()
    }

    /** One more question was put to Android. */
    fun asked() {
        if (here.incrementAndGet() > ahead) keep()
    }

    /** How many flows this run met, for [Owners] to look at the forecast now and then. */
    val flows: Long get() = met.get()

    /** This process's own questions. */
    val sinceProcess: Long get() = here.get()

    /** Every question since the system process started that was counted, or null where the earlier processes' cannot be read. */
    fun sinceStart(): Long? = (before ?: earlier())?.plus(here.get())

    /** The phone's own rate, once a whole day of this run was seen. Asked for now and then; it changes nothing after. */
    @Synchronized
    fun settle() {
        val from = start?.at ?: return
        val seen = clock() - from
        if (perDay > 0 || seen < OwnerStages.DAY_MS || earlier() == null) return
        perDay = (met.get() * OwnerStages.DAY_MS / seen).coerceAtLeast(1)
        write()
    }

    /** How long this boot's questions were counted, in all; null before the first. */
    fun countedMs(): Long? = began.takeIf { earlier() != null && it >= 0 }?.let { clock() - it }

    @Synchronized
    private fun keep() {
        val now = here.get()
        if (now <= ahead) return
        val known = store.opened && earlier() != null
        // Not to be read now: tried again soon, since what this process asks is not kept until then.
        ahead = now + if (known) now.coerceIn(FIRST, STEP) else RETRY
        if (known) write()
    }

    /** Writes what is known, where it may be: never after a wipe, and never over what cannot be read. */
    private fun write() {
        if (forgotten || !store.opened || store.boot < 0) return
        val earlier = earlier() ?: return
        val now = clock()
        val asked = here.get()
        val upTo = maxOf(ahead, asked)
        if (began < 0 && upTo > 0) began = now
        until = now + (upTo - asked) * OwnerStages.DAY_MS / rate(now).coerceAtLeast(1)
        store.write(Kept(store.boot, earlier + upTo, maxOf(began, 0), until, wall() - now, missedMs, perDay, told))
    }

    private fun rate(now: Long): Long {
        if (perDay > 0) return perDay
        val asked = (before ?: 0) + here.get()
        return began.takeIf { it >= 0 }?.let { OwnerStages.perDay(asked, now - it) } ?: usual()
    }

    /** From [from] to [to] this app did not count; whether somebody else may have asked meanwhile. */
    private fun pause(from: Long, to: Long, others: Boolean) {
        val ms = (to - from).coerceAtLeast(0)
        if (began >= 0) began += ms
        if (others) missedMs += ms
    }

    @Synchronized
    private fun earlier(): Long? {
        before?.let { return it }
        if (!store.opened) return null
        val kept = store.read()
        val now = clock()
        val since = start
        if (kept != null && store.boot >= 0 && kept.boot == store.boot) {
            // Kept at a start before the first question, it tells no beginning yet.
            began = if (kept.upTo > 0) kept.began else -1
            missedMs = kept.missedMs
            perDay = kept.perDay
            told = maxOf(told, kept.told)
            if (since != null) pause(kept.until, since.at, since.others)
            return kept.upTo.also { before = it }
        }
        if (since != null) {
            val from = when {
                kept == null || store.boot < 0 -> if (since.others) 0 else since.at - since.installedMs
                // Android's system process started again without the phone: what is uncounted began after the last count.
                abs(wall() - now - kept.started) < CLOCKS_APART_MS -> kept.until
                else -> 0
            }
            val somebody = kept == null || store.boot < 0 || (since.others && !since.alwaysOn)
            pause(from.coerceAtLeast(0), since.at, somebody)
        }
        return 0L.also { before = it }
    }

    companion object {
        /** The least and the most that is written ahead at once. */
        const val FIRST = 32L
        const val STEP = 1024L
        const val RETRY = 64L

        /** Two readings of the phone's own start by the wall clock this near are of one start: a clock is set by seconds. */
        const val CLOCKS_APART_MS = 5 * 60_000L

        const val NOTHING = 0
        const val WARNED = 1
        const val STOPPED = 2
    }
}
