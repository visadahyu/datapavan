package org.visadahyu.datapavan.network.owner

import java.util.concurrent.atomic.AtomicLong

/**
 * How many questions whose a connection is Android has taken from this app since the phone's system process started
 * ([OwnerLeak] says why they count on Android 10): kept across the network process's own restarts, so that a tunnel
 * turned off and on, or a process Android ended, does not start it at nothing.
 *
 * It is kept by the phone's boot count, which Android raises at each start of its system process, before any app runs
 * (AOSP's PowerManagerService): so a system process that started again alone, with none of the descriptors its last run
 * lost, starts the count anew too. What is kept is written ahead: [STEP] more than was asked, so that a process that ends
 * without a word leaves a count too high by at most that, never too low. One question costs one addition; one in [STEP]
 * writes. It says nothing of what was asked before by another VPN app, which Android lets no app see.
 */
internal class OwnerQuestions(private val store: Store, private val clock: () -> Long = { 0 }) {
    /**
     * What was kept: the boot it was counted in, how far the count may have come, when it began (time since the phone
     * started), whether another VPN app may have asked before ([OwnerStages.unseen]), and what the user was told of it.
     */
    data class Kept(val boot: Int, val upTo: Long, val began: Long = 0, val unseen: Boolean = false, val told: Int = 0)

    interface Store {
        /** The phone's boot count, or -1 where it gives none. */
        val boot: Int

        /** What is kept, or null where nothing is; throws nothing. Null also through [opened] false. */
        fun read(): Kept?

        /** Whether what is kept can be read and written now. */
        val opened: Boolean

        fun write(kept: Kept)
    }

    private val here = AtomicLong()

    /** This process's own count up to which what is kept already speaks. */
    @Volatile
    private var ahead = 0L

    /** What this boot's earlier processes asked; null until the store was open once. */
    @Volatile
    private var before: Long? = null

    @Volatile
    private var began = -1L

    /** Whether another VPN app may have asked before since the system process started. */
    @Volatile
    var unseen = false
        private set

    /** What the user was told in this boot: [NOTHING], [WARNED] or [STOPPED]. */
    @Volatile
    var told = NOTHING
        private set

    /** Whether something was counted in this boot before this process; null where that cannot be read. */
    @Synchronized
    fun counted(): Boolean? = if (earlier() == null) null else store.read()?.boot == store.boot

    /** Another VPN app may have asked: kept until the next boot. */
    @Synchronized
    fun mayHaveMissed() {
        unseen = true
        write()
    }

    /** The user was told [what]: kept until the next boot, so that nothing is said twice. */
    @Synchronized
    fun tell(what: Int) {
        told = maxOf(told, what)
        write()
    }

    /** Since when this boot's questions are counted, in time since the phone started; null before the first. */
    fun since(): Long? = began.takeIf { earlier() != null && it >= 0 }

    private fun write() {
        val earlier = earlier() ?: return
        store.write(Kept(store.boot, earlier + maxOf(ahead, here.get()), maxOf(began, 0), unseen, told))
    }

    /** One more question was put to Android. */
    fun asked() {
        if (here.incrementAndGet() > ahead) keep()
    }

    /** This process's own questions. */
    val sinceProcess: Long get() = here.get()

    /** Every question since the system process started, or null where the earlier processes' cannot be read. */
    fun sinceStart(): Long? = earlier()?.plus(here.get())

    @Synchronized
    private fun keep() {
        val now = here.get()
        if (now <= ahead) return
        val earlier = earlier()
        // Not to be read now: tried again soon, since what this process asks is not kept until then.
        ahead = now + if (earlier == null) RETRY else STEP
        if (earlier != null) {
            if (began < 0) began = clock()
            store.write(Kept(store.boot, earlier + ahead, began, unseen, told))
        }
    }

    @Synchronized
    private fun earlier(): Long? {
        before?.let { return it }
        if (!store.opened) return null
        val boot = store.boot
        if (boot < 0) return null
        val kept = store.read()?.takeIf { it.boot == boot }
        if (kept != null) {
            began = kept.began
            unseen = unseen || kept.unseen
            told = maxOf(told, kept.told)
        }
        return (kept?.upTo ?: 0L).also { before = it }
    }

    companion object {
        const val STEP = 1024L
        const val RETRY = 64L

        const val NOTHING = 0
        const val WARNED = 1
        const val STOPPED = 2
    }
}
