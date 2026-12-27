package org.visadahyu.datapavan.network.activity

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.SealedFile
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.log.LogRecord
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.proxy.ProxyContext
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.network.tunnel.KeystoreWrap
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.Wrap
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * Keeps the opt-in [Baseline] (ADR 0046, decision 4; ADR 0061, decision 4): off by default, and **on where its file is there**, so that
 * the choice goes with what it keeps: at each wipe, and under ADR 0047's profile, which turned off again restores nothing. Its numbers
 * come from the records that the engine makes for the connection log, which the log itself drops where it keeps nothing.
 *
 * **On a locked phone nothing of it can be read:** the file is sealed under a key that works only on an unlocked one, and opened for each
 * reading and each writing alone. What came since it was written waits in this process's memory ([seen]) and joins it at the next writing
 * that opens it: with a batch of the log's records, a quarter of an hour after the last, as the screen goes off, and as the tunnel stops.
 * A death of the process loses what waits: a day then counts for less than it was, never for more.
 *
 * One for the process ([of]), with a thread of its own.
 */
internal class BaselineStore(
    private val file: SealedFile,
    private val clock: LogClock,
    private val phone: Phone,
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "network-baseline") },
) {
    /** What the baseline asks of the phone. */
    interface Phone {
        /** The list of trackers; null while none was read. */
        fun trackers(): Kinds.Trackers?

        /** The company group of the app that holds a UID, and when it was installed; null where none does. */
        fun groupOf(uid: Int): String?
        fun installedAt(uid: Int): Long?

        /** Whether the app is a circumvention tool or Android's own proxy, whose bytes are other apps' too: nothing is kept of it. */
        fun carries(uid: Int): Boolean

        /** ADR 0047's switch. */
        fun profile(): Boolean

        /** Milliseconds since the phone started. */
        fun elapsed(): Long

        /** What a screen shows of the days goes, and what the opt-in notice knows of them. */
        fun forgetShown()
    }

    /** What waits, by its local day; guards itself, [epoch] and nothing else. */
    private val seen = HashMap<Long, Baseline.Seen>()

    /** One more whenever all that waits went: what a task under way brings from before is of no use any more. */
    private var epoch = 0

    /** When the file was last written, by [Phone.elapsed]. */
    private var writtenAt: Long? = null

    /** Told on this store's thread of each day that ends, before it joins the most and before that is written. */
    @Volatile
    var ends: (Baseline) -> Unit = {}

    /** Whether the user turned it on, and ADR 0047's profile is off. */
    val on: Boolean get() = file.exists && !phone.profile()

    private fun today(): Long = clock.dayOf(clock.now())

    /** Takes a batch of the log's records, as the engine makes it. Any thread. */
    fun take(batch: ByteArray): Unit = take { LogRecord.batch(batch).map { it.first } }

    internal fun take(records: () -> List<LogRecord>) {
        if (on) later {
            count(records())
            if (writtenAt?.let { phone.elapsed() - it >= EVERY_MS } != false) write(ending = true)
        }
    }

    private fun count(records: List<LogRecord>) {
        val began = synchronized(seen) { epoch }
        val zone = clock.zone()
        val days = records.groupBy { clock.dayOf(it.start, zone) }
        val trackers = phone.trackers()
        val counted = if (trackers == null) emptyMap() else days.mapValues { (_, records) ->
            DayCounter(trackers, phone::groupOf, phone::installedAt).also { it.take(records) }.apps()
                .filterKeys { uid -> uid != null && Split.hasStates(uid) && !phone.carries(uid) }
        }
        synchronized(seen) {
            if (epoch != began) return
            for (day in days.keys) if (trackers == null) of(day).missed = true
            for ((day, apps) in counted) for ((uid, app) in apps) of(day).take(checkNotNull(uid), app)
        }
    }

    private fun of(day: Long): Baseline.Seen = seen.getOrPut(day) { Baseline.Seen(day) }

    /** What waits, as it is now: hours and returns come from other threads while it is read. */
    private fun waiting(): List<Baseline.Seen> = synchronized(seen) { seen.values.map { it.copy() } }

    /** A whole hour of [day] in which the network part ran and could tell the apps' states ([DayMarks]). Any thread. */
    fun hour(day: Long) {
        if (on) synchronized(seen) { of(day).hours++ }
    }

    /** The apps [uids] came back into the VPN on [day]. Any thread. */
    fun returned(day: Long, uids: Set<Int>) {
        if (on) synchronized(seen) { for (uid in uids) of(day).app(uid).returned = true }
    }

    /** What a reading came to. */
    sealed interface Reading {
        /** It is off. */
        data object Off : Reading

        /** It cannot be opened now, as on a locked phone. */
        data object Closed : Reading

        /** As it stands now; and the days that [ended] since it was written, each as it was before it joined the most. */
        data class Kept(val baseline: Baseline, val ended: List<Baseline> = emptyList()) : Reading
    }

    /** The baseline as it stands now, with what waits. Off the main thread. */
    fun read(): Reading = await(Reading.Closed) {
        val ended = ArrayList<Baseline>()
        if (!on) Reading.Off else whole(kept(), waiting(), ended::add)?.let { Reading.Kept(it, ended) } ?: Reading.Closed
    }

    /** The file's baseline; one that can never be opened again, its key gone or the file damaged, begins anew. Null where it cannot be opened now. */
    private fun kept(): Baseline? = when (val opened = file.read()) {
        is Opened.Plain -> Baseline.parse(opened.bytes).also { opened.bytes.fill(0) } ?: begun()
        Opened.Lost -> begun()
        null, Opened.Locked, Opened.Unavailable -> null
    }

    private fun begun(): Baseline? = phone.trackers()?.let { Baseline.begin(today(), it.byPlace) }

    /** [kept] with what [waits], and without the apps since removed: another one can have come to hold the number of one of them. */
    private fun whole(kept: Baseline?, waits: List<Baseline.Seen>, ends: (Baseline) -> Unit): Baseline? {
        if (kept == null) return null
        fun removed(uid: Int) = ProxyChoice.application(uid) && phone.installedAt(uid) == null
        return kept.without { uid -> removed(uid) || phone.installedAt(uid)?.let { clock.dayOf(it) > kept.today } == true }
            .with(waits, today(), phone.trackers()?.byPlace, ends).without(::removed)
    }

    /**
     * Writes the baseline with what waits, where it can be opened now. A day ends in the file only with [ending], and a quarter of an
     * hour after its midnight, once the last of its records came.
     */
    private fun write(ending: Boolean) {
        val began = synchronized(seen) { epoch }
        if (!on) return
        val kept = kept() ?: return
        val over = ArrayList<Baseline>()
        val waits = waiting()
        val next = whole(kept, waits, over::add) ?: return
        if (next == kept || next.today != kept.today && !(ending && clock.now() - midnight() >= SETTLED_MS)) return
        over.forEach(ends)
        synchronized(seen) { if (epoch != began) return }
        if (!file.write(next.bytes())) return
        writtenAt = phone.elapsed()
        synchronized(seen) {
            if (epoch != began) return
            for (day in waits) written(day, goesOn = day.day == next.today)
        }
    }

    /**
     * The file has what waited of a [day]: it is not added again. An hour or a return that came since stays, and of a day that [goesOn] what its
     * holds add up from, until it ends. Under the lock.
     */
    private fun written(day: Baseline.Seen, goesOn: Boolean) {
        if (!goesOn) seen.remove(day.day)
        val live = seen[day.day] ?: return
        live.hours -= day.hours
        for (app in live.apps.values) {
            app.background = Baseline.NOTHING
            app.maybe = Baseline.NOTHING
        }
    }

    private fun midnight(): Long = LocalDate.ofEpochDay(today()).atStartOfDay(clock.zone()).toInstant().toEpochMilli()

    /** The screen went off: what waits is written while the phone can still open the file. */
    fun screenOff() {
        if (on) later { write(ending = false) }
    }

    /** The tunnel stopped, with the engine's last batch: the process may end now. And an app was removed, or the process began. */
    fun settle() {
        if (on) later { write(ending = true) }
    }

    /** Turns it on, [done] told whether the phone took it, or off, with all that it kept; on where it is on already changes nothing. */
    fun turn(on: Boolean, done: (Boolean) -> Unit = {}) = later {
        done(if (!on) gone() else if (file.exists) true else begin())
    }

    /** "Start again", and the log's "Delete the log now": all of it goes, its key too, and where it was on it begins anew. */
    fun startAgain(done: (Boolean) -> Unit = {}) = later {
        val was = on
        done(gone() && (!was || begin()))
    }

    /** Deletes it, its key and what waits, and waits for that, at most [seconds]: a wipe's share, and the profile's as it is turned on. */
    fun wipe(seconds: Long = 10): Boolean = await(false, seconds) { gone() }

    /** Begins one now, where a list was read; it has to open again at once, or this phone's Keystore does not keep it, and it stays off. */
    private fun begin(): Boolean {
        val first = begun() ?: return false
        if (!phone.profile() && file.write(first.bytes()) && (file.read() as? Opened.Plain)?.let { Baseline.parse(it.bytes) } == first) return true
        gone()
        return false
    }

    private fun gone(): Boolean {
        clear()
        writtenAt = null
        phone.forgetShown()
        return file.delete()
    }

    /** What waits goes, with the engine's live view: under the profile at each screen-off and screen-on, and at a wipe. Done when it returns. */
    fun clear() {
        synchronized(seen) {
            seen.clear()
            epoch++
        }
    }

    private fun later(task: () -> Unit) = worker.execute {
        try {
            task()
        } catch (e: RuntimeException) {
            // The kind of error alone.
            Log.w(TAG, "The baseline was not brought up to date: ${e.javaClass.name}")
        }
    }

    private fun <T> await(fallback: T, seconds: Long = 30, task: () -> T): T = try {
        worker.submit<T> { task() }.get(seconds, TimeUnit.SECONDS)
    } catch (e: TimeoutException) {
        fallback
    } catch (e: ExecutionException) {
        Log.w(TAG, "The baseline was not read: ${e.cause?.javaClass?.name}")
        fallback
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        fallback
    }

    /** Android, and what the network part knows of the apps in this process. */
    private class Android(private val context: Context) : Phone {
        private val packages = context.packageManager

        override fun trackers(): Kinds.Trackers? = NowActivity.trackerList()

        override fun groupOf(uid: Int): String? = NowActivity.groupOf(packages, packages.getPackagesForUid(uid).orEmpty().toList())

        override fun installedAt(uid: Int): Long? = packages.getPackagesForUid(uid).orEmpty().mapNotNull { name ->
            try {
                packages.getPackageInfo(name, 0).firstInstallTime
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }.minOrNull()

        override fun carries(uid: Int): Boolean = ProxyContext.state.value.let { uid in it.carriers || uid == it.pacHandler }

        override fun profile(): Boolean = Profile.on(context)

        override fun elapsed(): Long = SystemClock.elapsedRealtime()

        override fun forgetShown() {
            PastDays.current.forget()
            // Nor does the notice go on counting by what is not there any more.
            NoticeMarks.of(context).forget()
        }
    }

    companion object {
        private const val TAG = "NetworkBaseline"

        /** How long after a writing the next batch is written with. */
        const val EVERY_MS = 15 * 60_000L

        /** How long after its midnight a day ends in the file, as the sensor log's day does (ADR 0037, decision 7). */
        const val SETTLED_MS = 15 * 60_000L

        // Holds only the application's context, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: BaselineStore? = null

        /** The process's one. */
        fun of(context: Context): BaselineStore = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val wrap = KeystoreWrap(Stores.BASELINE_KEY.name, unlockedOnly = true)
                BaselineStore(SealedFile(File(app.noBackupFilesDir, Stores.BASELINE.name), wrap, Wrap.Part.BASELINE), LogClock.Phone, Android(app)).also {
                    instance = it
                    DayMarks.current.baseline = it
                }
            }
        }
    }
}
