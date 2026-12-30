package org.visadahyu.datapavan.network.internet

import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.activity.UsageStates

/**
 * Whether an app is in use at the moment it opens a connection (ADR 0067, decision 3), for the apps whose choice is "Internet only while you use
 * it". It means by "in use" what "Now" means (ADR 0046, decision 1), by the same rules ([UsageStates]), read up to the present moment and not to two
 * seconds before it. One reader for the whole phone: whoever asks while it reads waits for that reading and is answered by it.
 *
 * Android's record can come late on a busy phone (spike G0: 3 ms at the median, 2 and 13 seconds at the worst), while its word on the app's importance
 * was in time; and the importance alone calls an app on screen that is only bound by one. So the record decides, and the importance says how long to wait for it.
 */
internal class InUse(private val phone: Phone) {
    /** What it asks of Android: the phone's own ([AndroidPhone]), or a test's. */
    interface Phone {
        /** Milliseconds since 1970, and since the phone started, sleep included. */
        fun wall(): Long
        fun elapsed(): Long

        /** Whether usage access is there and the phone was unlocked since its start: else nothing is known. */
        fun knows(): Boolean

        /** The usage events from [from] to now, null when Android refuses them. */
        fun events(from: Long): List<UsageStates.Event>?

        fun uidOf(packageName: String): Int?
        fun keyboard(): Int?
        fun notifies(packageName: String): Boolean
        fun screenOn(): Boolean

        /** Android's word on the importance of [uid]: whether it says "on screen"; null where it cannot be asked. */
        fun onScreen(uid: Int): Boolean?

        /** Waits [ms] on the thread that asks, never on the engine's. */
        fun pause(ms: Long)
    }

    /** How long the app of [uid] may go on now, in milliseconds: the rest of the 30 seconds since it was last in use; 0 when it may not. [shown]: also while it shows a notification. */
    fun left(uid: Int, shown: Boolean): Long {
        val began = phone.elapsed()
        // With the screen off nothing can come on screen: what is left of the 30 seconds, or its notification, and no waiting.
        val waits = phone.screenOn()
        while (true) {
            val left = known(uid, shown)
            if (left > 0) return left
            if (!waits || left == UNKNOWN) return 0
            val bound = when (phone.onScreen(uid)) {
                true -> ON_SCREEN_WAIT_MS
                false -> WAIT_MS
                null -> BLIND_WAIT_MS
            }
            if (phone.elapsed() - began >= bound) return 0
            phone.pause(AGAIN_MS)
        }
    }

    /** The states carried from reading to reading, with no grace: what is wanted is the last moment itself. */
    private val states = UsageStates(grace = 0, overlap = OVERLAP_MS)

    /** The last reading: when it was made, and each app's last moment in use and with its notification, by the wall clock. Guarded by `this`. */
    private var readAt = Long.MIN_VALUE / 2
    private var wallAt = 0L
    private val used = HashMap<Int, Long>()
    private val notified = HashMap<Int, Long>()

    /** What is left by a reading at most [FRESH_MS] old, or by a new one. */
    @Synchronized
    private fun known(uid: Int, shown: Boolean): Long {
        if (!phone.knows()) return UNKNOWN
        val elapsed = phone.elapsed()
        if (elapsed - readAt >= FRESH_MS && !read(elapsed)) return UNKNOWN
        val now = phone.wall()
        val last = maxOf(used[uid] ?: Long.MIN_VALUE / 2, if (shown) notified[uid] ?: Long.MIN_VALUE / 2 else Long.MIN_VALUE / 2)
        // Never more than the 30 seconds, whatever the wall clock was set to since.
        return (last + UsageStates.GRACE_MS - now).coerceIn(0, UsageStates.GRACE_MS)
    }

    private fun read(elapsed: Long): Boolean {
        val now = phone.wall()
        val by = wallAt + (elapsed - readAt) - now
        // A clock set back by a second or more: what is open is carried onto the new clock, as the live view does it.
        if (wallAt != 0L && by >= SET_BACK_MS) {
            states.clockSetBack(now, by, phone::uidOf, phone.keyboard())
            for (kept in listOf(used, notified)) kept.replaceAll { _, at -> at - by }
        }
        val booted = now - elapsed
        val events = phone.events(states.queryFrom(now, booted)) ?: return false
        // One millisecond past now: an event of this very moment is wanted here.
        val reading = states.read(events, now + 1, phone::uidOf, phone.keyboard(), startedAt = booted, bootedAt = booted, notifies = phone::notifies, screenNow = phone.screenOn())
        // What this reading covers is told anew: an app that was taken for in use, since the event of its end came late, was so no longer than that event says.
        for (kept in listOf(used, notified)) kept.replaceAll { _, at -> minOf(at, reading.from) }
        for (interval in reading.intervals) {
            val kept = when (interval.state) {
                States.IN_USE -> used
                States.NOTIFICATION -> notified
                else -> continue
            }
            kept[interval.uid] = maxOf(kept[interval.uid] ?: 0, minOf(interval.until, now))
        }
        readAt = elapsed
        wallAt = now
        return true
    }

    companion object {
        /** A reading serves whoever asks within this time: at most ten readings a second for all apps (ADR 0067, decision 3 (c)). */
        const val FRESH_MS = 100L

        /** Between two looks while a connection waits. */
        const val AGAIN_MS = 100L

        /**
         * Each reading reads again so much of the last: an event reached Android's record 13.5 seconds after its moment (spike G0, Android 13 just after its start),
         * and one never read would leave the app on the screen refused, or one the user left in use, until it is opened again.
         */
        const val OVERLAP_MS = 60_000L

        /** How long one waits for the record: while the importance says "on screen", where it says it is not, and where it cannot be asked. */
        const val ON_SCREEN_WAIT_MS = 3_000L
        const val WAIT_MS = 150L
        const val BLIND_WAIT_MS = 600L

        private const val SET_BACK_MS = 1_000L

        /** Nothing is known, so nothing is allowed: no usage access, or no unlock since the phone started. */
        private const val UNKNOWN = -1L
    }
}
