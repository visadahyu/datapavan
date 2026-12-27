package org.visadahyu.datapavan.network.summary

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.SealedFile
import org.visadahyu.datapavan.network.activity.Baseline
import org.visadahyu.datapavan.network.activity.BaselineStore
import org.visadahyu.datapavan.network.activity.PastDays
import org.visadahyu.datapavan.network.activity.PastReader
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.network.tunnel.KeystoreWrap
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.Wrap
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.setup.Setup

/**
 * The marks that the opt-in notice counts ([EventsNotice.number]), by a yes of their own, within the bound that each phone holds for itself
 * ([NoticeDays]). They are looked for as the phone is unlocked, by the history that marks an app's days in "Now" too, the log of 30 days or the
 * baseline ([PastReader.forNotice]), and at most once in [EVERY_MS], since the log's days are opened for it.
 *
 * What is told is what "Now" can show then: the marks of today, and with the log those of yesterday, each once. What waits to be looked at is in
 * memory alone. The days that the bound needs are in a file of their own, sealed under a key that works only on an unlocked phone; neither the log
 * nor the baseline holds them: a mark of 28 days ago was told by the 29 days before it, which the log has no more, and the baseline knows no day.
 * They go with the yes, with what the days were told by, at a wipe, and under ADR 0047's profile; and each once it is older than the bound looks,
 * also while the VPN does not run ([expire]).
 */
internal class NoticeMarks(
    private val file: SealedFile,
    /** The days after the given one, as the notice counts their marks. */
    private val history: (after: Long) -> Look,
    private val wanted: () -> Boolean,
    private val elapsed: () -> Long,
    private val clock: LogClock,
    /** Whether the app that held a UID was removed: its days go with it. */
    private val gone: (Int) -> Boolean = { false },
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "network-marks") },
) {
    /** What the history said. */
    sealed interface Look {
        /** Nothing marks an app's days: neither a log of 30 days nor the baseline. */
        data object None : Look

        /** It cannot be opened now, or went meanwhile. */
        data object Closed : Look

        /**
         * The [days] after the one asked for, in their order, [today] the last of them, and with [yesterday] whether "Now" shows the marks of the
         * day before too. [before] is how many days that count the history knew before the first of [days].
         */
        data class Days(val today: Long, val days: List<Day>, val yesterday: Boolean, val before: Int) : Look
    }

    /** One day: whether it counts, how many before it did where the history knows that itself, and the apps marked on it by the notice's amounts. */
    data class Day(val day: Long, val counts: Boolean, val marked: Set<Int>, val learned: Int? = null)

    /** An app marked on a day. */
    private data class Event(val uid: Int, val day: Long)

    private val lock = Any()
    private var waiting = emptySet<Event>()

    /** One more at each [clear]: what a look under way brings from before is of no use any more. */
    private var epoch = 0
    private var lookedAt: Long? = null

    /** How many marks there are to look at. */
    val new: Int get() = synchronized(lock) { waiting.size }

    /** The phone was unlocked: looks at the days, where it is time, and then calls [looked], with whether there is more to look at than before. */
    fun unlocked(looked: (more: Boolean) -> Unit) {
        if (!wanted()) return
        val now = elapsed()
        synchronized(lock) {
            if (lookedAt?.let { now - it < EVERY_MS } == true) return
            lookedAt = now
        }
        later {
            looked(look())
        }
    }

    /** "Now" showed the marks. */
    fun looked() = synchronized(lock) { waiting = emptySet() }

    /** A day of the baseline ended, with all it had and the apps [marked] on it ([BaselineStore.ends]). */
    fun ended(day: Baseline, marked: Set<Int>) {
        // As it is told, not as its turn comes: what went between is not brought back.
        val began = now()
        later { take(listOf(Day(day.today, day.counts, marked, day.learned)), null, began) }
    }

    /**
     * Whether this phone keeps what the bound needs, asked as the user says yes: a file written and opened again at once, which goes then. Where
     * it does not, no mark would ever be told, and nothing would say so.
     */
    fun keeps(done: (Boolean) -> Unit) = later {
        val probe = NoticeDays(until = today())
        done(
            if (file.exists) {
                kept() != null
            } else {
                (file.write(probe.bytes()) && (file.read() as? Opened.Plain)?.let { NoticeDays.parse(it.bytes) } == probe).also { file.delete() }
            },
        )
    }

    /**
     * What is older than the bound looks goes, at the process's start and by the log's job every six hours or so, since no look comes while the
     * VPN does not run; then [done]. On a locked phone the file is not opened: it goes whole once it was last written longer ago than that.
     */
    fun expire(done: () -> Unit = {}) = later {
        try {
            val first = today() - NoticeDays.DAYS
            val began = now()
            when (file.read()) {
                is Opened.Plain, Opened.Lost -> {
                    val changed = file.changed
                    val was = kept()
                    val left = was?.since(first)
                    if (left == null) {
                        file.delete()
                    } else if (left != was && file.write(left.bytes())) {
                        // By that time a locked phone tells how old its days are, and none came with this writing.
                        if (now() == began) file.changed = changed else file.delete()
                    }
                }
                Opened.Locked, Opened.Unavailable -> if (clock.dayOf(file.changed) < first) file.delete()
                null -> Unit
            }
        } finally {
            done()
        }
    }

    private fun now(): Int = synchronized(lock) { epoch }

    private fun today(): Long = clock.dayOf(clock.now())

    /** Whether a mark came that was not told yet: not by their number, which can stay as it is while an older one goes. */
    private fun look(): Boolean {
        val began = now()
        val kept = kept()
        return when (val look = history(kept?.until ?: Long.MIN_VALUE)) {
            Look.None -> false.also { forget() }
            Look.Closed -> false
            is Look.Days -> take(look.days, look, began)
        }
    }

    /** Takes the [days] into the bound; [look] is what they came from, whose last one goes on, or null for days that are over; nothing where all went since it [began]. Whether there is a new one to tell. */
    private fun take(days: List<Day>, look: Look.Days?, began: Int): Boolean {
        val first = days.firstOrNull() ?: return false
        val was = kept()
        if (was == null && file.exists) return false
        var of = was ?: NoticeDays(until = first.day - 1, learned = look?.before ?: 0)
        val told = HashSet<Event>()
        for (day in days.filter { it.day > of.until }) {
            val known = of.marked
            val (next, counted) = of.with(day.day, day.marked, day.learned ?: of.learned)
            of = next
            // Once each: what the bound knows of the day already was told as it came.
            if (look != null && (day.day == look.today || look.yesterday && day.day == look.today - 1)) {
                counted.filter { day.day !in known[it].orEmpty() }.mapTo(told) { Event(it, day.day) }
            }
            if (day.day != look?.today) of = of.copy(until = day.day, learned = minOf((day.learned ?: of.learned) + if (day.counts) 1 else 0, NoticeDays.LEARNED))
        }
        of = of.without(gone)
        if (now() != began || of != was && !file.write(of.bytes())) return false
        val stands = synchronized(lock) {
            // What "Now" shows no more is not to be looked at.
            if (epoch == began) waiting = waiting.filterTo(HashSet()) { look == null || it.day >= look.today - (if (look.yesterday) 1 else 0) } + told
            epoch == began
        }
        if (!stands) file.delete()
        return stands && told.isNotEmpty()
    }

    /**
     * The file's days, or null where there are none, or they cannot be opened now; one that can never be opened again begins anew, and so does
     * one that looked at a day after today, as by a clock that was ahead: each day until then would be looked at already.
     */
    private fun kept(): NoticeDays? = when (val opened = file.read()) {
        is Opened.Plain -> NoticeDays.parse(opened.bytes)?.takeIf { it.until <= today() } ?: null.also { file.delete() }
        Opened.Lost -> null.also { file.delete() }
        null, Opened.Locked, Opened.Unavailable -> null
    }

    /** Whether the notice counts no marks on [today], too many having come: read on the calling thread, never the main one, since a look can take a while. */
    fun stopped(today: Long): Boolean = (file.read() as? Opened.Plain)?.let { NoticeDays.parse(it.bytes) }?.stopped(today) == true

    /** All of it goes, its key too: the yes was taken back, what marked the days went, the profile was turned on, or a wipe. Done when it returns; a file still being written goes as it is. */
    fun forget() {
        clear()
        if (file.exists) file.delete()
    }

    /** What waits to be looked at goes, with the live view. */
    fun clear() {
        synchronized(lock) {
            waiting = emptySet()
            epoch++
            lookedAt = null
        }
    }

    private fun later(task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: RuntimeException) {
            Log.w("NetworkMarks", "The marks were not looked at: ${e.javaClass.name}")
        }
    }

    companion object {
        /** The days are looked at once in this time at most. */
        const val EVERY_MS = 60 * 60_000L

        // Holds only the application's context, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: NoticeMarks? = null

        /** The process's one. */
        fun of(context: Context): NoticeMarks = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val file = SealedFile(File(app.noBackupFilesDir, Stores.NOTICE_DAYS.name), KeystoreWrap(Stores.NOTICE_DAYS_KEY.name, unlockedOnly = true), Wrap.Part.NOTICE_DAYS)
                // Days of its own, which are held for no longer than a look takes.
                val reader = PastReader(app, { NowActivity.trackerList() }, { NowActivity.groupOf(app.packageManager, it) }, PastDays(SystemClock::elapsedRealtime))
                val wanted = { Steps.marksShown(Setup.read(app), Profile.value(app)) }
                val gone = { uid: Int -> ProxyChoice.application(uid) && app.packageManager.getPackagesForUid(uid) == null }
                NoticeMarks(file, reader::forNotice, wanted, SystemClock::elapsedRealtime, LogClock.Phone, gone).also { marks ->
                    BaselineStore.of(app).ends = { day -> if (wanted()) marks.ended(day, reader.markedForNotice(day)) }
                    instance = marks
                }
            }
        }
    }
}
