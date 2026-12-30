package org.visadahyu.datapavan.network.activity

import android.content.Context
import android.content.pm.PackageManager
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.LeftOut
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.blocking.BlockingFacts
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.blocking.BlockingState
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.SumsKeys
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.proxy.ProxyContext
import org.visadahyu.datapavan.network.summary.NoticeDays
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.network.ui.BlockingView
import org.visadahyu.datapavan.network.ui.blockedNow
import org.visadahyu.datapavan.safety.Profile

/**
 * Reads the log's days for their comparison (ADR 0061, decision 4) on a thread of its own, since the first look at 30 long days can
 * take a while on an old phone: "Now" goes on meanwhile, and so do the log's writes ([ConnectionLog.sums]). What Android and the log
 * say is gathered here; what follows from it is in [Compared], and how long it is held in [PastDays].
 *
 * **Which history speaks:** the log, once it has as many days that count as a comparison needs; until then, and where it is kept for less than
 * 30 days or not at all, the baseline, where the user turned it on ([BaselineStore]). The baseline knows today alone.
 */
internal class PastReader(
    private val context: Context,
    /** The list of trackers, null while none was read. */
    private val list: () -> Kinds.Trackers?,
    /** The company group of an app's packages, by their signing. */
    private val groupOf: (List<String>) -> String?,
    private val held: PastDays = PastDays.current,
) : AutoCloseable {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "network-days") }.asCoroutineDispatcher()
    private val baseline = BaselineStore.of(context)

    /** Why the app's days cannot be compared at all, or that they are being read. */
    fun before(): PastView = if (baseline.on) PastView.READING else hindrance() ?: PastView.READING

    private fun hindrance(): PastView? = PastView.hindrance(Profile.on(context), ConnectionLog.of(context).retentionDays, list() != null)

    /**
     * The [day] of the app [uid] beside the ones before it, null for today where the log keeps no day; [carries] whether the app is a
     * circumvention tool or Android's own proxy; [blocking] as the screen has it. Null where what was read went meanwhile, or the day
     * is not kept any more.
     */
    suspend fun compared(uid: Int, day: Long?, carries: Boolean, blocking: BlockingView): PastView? = withContext(thread) {
        val log = ConnectionLog.of(context)
        val today = day == null || day == log.today()
        val stands = hindrance()
        // Of today a log of fewer days says less than the baseline does.
        if (stands == null && day != null && !(today && baseline.on && log.retentionDays < ConnectionLog.KEPT_TO_COMPARE)) {
            when (val read = keptDays { isActive }) {
                PastDays.Reading.Gone -> return@withContext null
                PastDays.Reading.Closed -> return@withContext PastView.Not(R.string.past_closed)
                is PastDays.Reading.Days -> {
                    if (day !in read.days) return@withContext null
                    if (!today || !baseline.on || speaks(read)) {
                        return@withContext PastView.Read(Compared.of(day, read.today, read.days, app(uid, carries, blocking)), read.days.size)
                    }
                }
            }
        }
        if (today) byBaseline { PastView.Read(it.compared(app(uid, carries, blocking)), log.retentionDays) } ?: stands else stands
    }

    /** Whether the log has enough days that count to compare today with. */
    private fun speaks(read: PastDays.Reading.Days): Boolean = Compared.counted(read.today, read.days) >= SendMarks.DAYS_TO_COMPARE

    /** What [say] makes of the baseline, or why it says nothing; null where it is off. */
    private fun byBaseline(say: (Baseline) -> PastView): PastView? = when (val read = baseline.read()) {
        BaselineStore.Reading.Off -> null
        BaselineStore.Reading.Closed -> PastView.Not(if (list() == null) R.string.split_no_list else R.string.past_closed)
        is BaselineStore.Reading.Kept -> say(read.baseline)
    }

    /** The [apps] marked, or that the other days cannot be opened now ([closed]), by which none is. */
    class Marks(val apps: List<Compared.Marked>, val closed: Boolean = false)

    /**
     * The apps marked today or yesterday, by the history that speaks, the baseline's of today alone; none where neither can tell. Null
     * where what was read went meanwhile.
     */
    suspend fun marked(carries: (Int) -> Boolean, blocking: BlockingView): Marks? = withContext(thread) {
        fun app(uid: Int): Compared.App = app(uid, carries(uid), blocking)
        if (hindrance() == null && ConnectionLog.of(context).retentionDays >= ConnectionLog.KEPT_TO_COMPARE) {
            when (val read = keptDays { isActive }) {
                PastDays.Reading.Gone -> return@withContext null
                PastDays.Reading.Closed -> return@withContext Marks(emptyList(), closed = true)
                is PastDays.Reading.Days -> if (!baseline.on || speaks(read)) return@withContext Marks(Compared.marked(read.today, read.days, ::app))
            }
        }
        when (val read = baseline.read()) {
            BaselineStore.Reading.Off -> Marks(emptyList())
            // With no list of trackers the rows say so already.
            BaselineStore.Reading.Closed -> Marks(emptyList(), closed = list() != null)
            is BaselineStore.Reading.Kept -> Marks(read.baseline.marked(::app).map { Compared.Marked(it.key, it.value, null) })
        }
    }

    /**
     * The last seven days that are over (ADR 0069), by the log alone, and only where it keeps 30: with fewer it does not know in which hours Datapavan saw anything.
     * Null where what was read went meanwhile.
     */
    suspend fun week(carries: (Int) -> Boolean, blocking: BlockingView): WeekView? = withContext(thread) {
        val log = ConnectionLog.of(context)
        when {
            Profile.on(context) -> return@withContext WeekView.Not(R.string.past_keep_nothing)
            log.retentionDays < ConnectionLog.KEPT_TO_COMPARE -> return@withContext WeekView.Not(R.string.week_needs_30, log = true)
            list() == null -> return@withContext WeekView.Not(R.string.split_no_list)
        }
        when (val read = keptDays { isActive }) {
            PastDays.Reading.Gone -> null
            PastDays.Reading.Closed -> WeekView.Not(R.string.past_closed)
            is PastDays.Reading.Days -> {
                val browsers = BlockingFacts.browsers(context.packageManager)
                val known = HashMap<Int, Installed>()
                fun known(uid: Int) = known.getOrPut(uid) { installed(uid) }
                val week = Week.of(read.today, read.days, Week.hoursOf(read.today, ZoneId.systemDefault()), { app(it, carries(it), blocking, known(it)) }) { uid -> known(uid).packages.any { it in browsers } }
                // Datapavan itself puts the user's tool outside, where that has to reach the network by itself.
                val tool = known(Owners.toolOut).packages
                val outside = ((NetworkVpnService.leftOutNow.value?.apps ?: LeftOut.of(context).apps) + tool).mapNotNull { AppNames.label(context.packageManager, it) }
                WeekView.Read(week, outside.distinct().sortedWith(java.text.Collator.getInstance()), off = !NetworkVpnService.running.value)
            }
        }
    }

    /**
     * The days after [after] as the opt-in notice counts their marks ([SendMarks.S3]), by the history that speaks in "Now" too: with the log each
     * day up to today, no further back than the notice's bound looks, and at the first look yesterday and today; with the baseline those that ended
     * since it was written, and today. On the calling thread, and only while the screen is on; nothing that was read is held after it.
     */
    fun forNotice(after: Long): NoticeMarks.Look {
        val log = ConnectionLog.of(context)
        val long = log.retentionDays >= ConnectionLog.KEPT_TO_COMPARE
        if (Profile.on(context) || !long && !baseline.on) return NoticeMarks.Look.None
        if (list() == null) return NoticeMarks.Look.Closed
        if (long) {
            val read = keptDays { NetworkProcess.screen.value.on }
            held.forget()
            if (read !is PastDays.Reading.Days) return NoticeMarks.Look.Closed
            if (!baseline.on || speaks(read)) {
                val first = if (after == Long.MIN_VALUE) read.today - 1 else maxOf(after + 1, read.today - NoticeDays.DAYS)
                val days = (first..read.today).map { day -> NoticeMarks.Day(day, read.days[day]?.counts == true, Compared.markedOn(day, read.today, read.days, SendMarks.S3, ::app)) }
                return NoticeMarks.Look.Days(read.today, days, yesterday = true, before = Compared.counted(first, read.days))
            }
        }
        return when (val read = baseline.read()) {
            BaselineStore.Reading.Off -> NoticeMarks.Look.None
            BaselineStore.Reading.Closed -> NoticeMarks.Look.Closed
            is BaselineStore.Reading.Kept -> {
                val days = (read.ended + read.baseline).map { NoticeMarks.Day(it.today, it.counts, markedForNotice(it), it.learned) }
                NoticeMarks.Look.Days(read.baseline.today, days, yesterday = false, before = 0)
            }
        }
    }

    /** The apps marked by the notice's amounts on the day of a baseline. */
    fun markedForNotice(of: Baseline): Set<Int> = of.marked(::app, SendMarks.S3).keys

    /** An app by what the network part knows of tools and of blocking itself, where no screen has read it. */
    private fun app(uid: Int): Compared.App {
        val settings = BlockingSettings.of(context)
        val now = System.currentTimeMillis()
        val blocking = BlockingView(settings.on, BlockingState.facts.value, emptyList(), settings.appsAllowed(now), settings.entriesAllowed(), settings.pausedUntil(now))
        return app(uid, ProxyContext.state.value.let { uid in it.carriers || uid == it.pacHandler }, blocking)
    }

    private fun keptDays(wanted: () -> Boolean): PastDays.Reading {
        val trackers = list() ?: return PastDays.Reading.Gone
        val log = ConnectionLog.of(context)
        val met = SumsKeys.Met()
        try {
            return held.read(log.today(), log.retentionDays, trackers.lists, wanted, { log.keptSums(trackers.lists, met) }, { log.keepKeys(met) }) { day ->
                held.goingOn(day) { soFar -> log.sums(day, trackers.lists, met, soFar) { DayCounter(trackers, { groupOf(installed(it).packages) }, { installed(it).first }) } }
            }
        } finally {
            met.forget()
        }
    }

    /** What Android says of the packages that hold a UID now: when the first was installed, and when one was last updated since. */
    private class Installed(val packages: List<String>, val first: Long?, val updated: Long?)

    private fun installed(uid: Int): Installed {
        val names = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        val infos = names.mapNotNull { name ->
            try {
                context.packageManager.getPackageInfo(name, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }
        }
        return Installed(names, infos.minOfOrNull { it.firstInstallTime }, infos.filter { it.lastUpdateTime > it.firstInstallTime }.maxOfOrNull { it.lastUpdateTime })
    }

    private fun app(uid: Int, carries: Boolean, blocking: BlockingView, installed: Installed = installed(uid)): Compared.App {
        val log = ConnectionLog.of(context)
        val out = LeftOut.holds(context, uid, installed.packages)
        return Compared.App(uid, installed.first?.let(log::dayOf), installed.updated?.let(log::dayOf), carries, out, blockedNow(blocking, uid, installed.packages))
    }

    override fun close() = thread.close()
}
