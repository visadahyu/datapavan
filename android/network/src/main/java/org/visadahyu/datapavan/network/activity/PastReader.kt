package org.visadahyu.datapavan.network.activity

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.ui.BlockingView
import org.visadahyu.datapavan.network.ui.blockedNow
import org.visadahyu.datapavan.safety.Profile

/**
 * Reads the log's days for their comparison (ADR 0061, decision 4) on a thread of its own, since the first look at 30 long days can
 * take a while on an old phone: "Now" goes on meanwhile, and so do the log's writes ([ConnectionLog.sums]). What Android and the log
 * say is gathered here; what follows from it is in [Compared], and how long it is held in [PastDays].
 */
internal class PastReader(
    private val context: Context,
    /** The list of trackers, null while none was read. */
    private val list: () -> Kinds.Trackers?,
    /** The company group of an app's packages, by their signing. */
    private val groupOf: (List<String>) -> String?,
) : AutoCloseable {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "network-days") }.asCoroutineDispatcher()
    private val held = PastDays.current

    /** Why the app's days cannot be compared at all, or that they are being read. */
    fun before(): PastView = hindrance() ?: PastView.READING

    private fun hindrance(): PastView? = PastView.hindrance(Profile.on(context), ConnectionLog.of(context).retentionDays, list() != null)

    /**
     * The [day] of the app [uid] beside the ones before it; [carries] whether the app is a circumvention tool or Android's own
     * proxy; [blocking] as the screen has it. Null where what was read went meanwhile, or the day is not kept any more.
     */
    suspend fun compared(uid: Int, day: Long, carries: Boolean, blocking: BlockingView): PastView? = withContext(thread) {
        hindrance()?.let { return@withContext it }
        when (val read = keptDays { isActive }) {
            PastDays.Reading.Gone -> null
            PastDays.Reading.Closed -> PastView.Not(R.string.past_closed)
            is PastDays.Reading.Days ->
                if (day in read.days) PastView.Read(Compared.of(day, read.today, read.days, app(uid, carries, blocking)), read.days.size) else null
        }
    }

    /**
     * The apps marked today or yesterday; none where the log does not keep its records long enough, or cannot be opened now. Null
     * where what was read went meanwhile.
     */
    suspend fun marked(carries: (Int) -> Boolean, blocking: BlockingView): List<Compared.Marked>? = withContext(thread) {
        if (hindrance() != null || ConnectionLog.of(context).retentionDays < ConnectionLog.KEPT_TO_COMPARE) return@withContext emptyList()
        when (val read = keptDays { isActive }) {
            PastDays.Reading.Gone -> null
            PastDays.Reading.Closed -> emptyList()
            is PastDays.Reading.Days -> Compared.marked(read.today, read.days) { app(it, carries(it), blocking) }
        }
    }

    private fun keptDays(wanted: () -> Boolean): PastDays.Reading {
        val trackers = list() ?: return PastDays.Reading.Gone
        val log = ConnectionLog.of(context)
        return held.read(log.today(), log.retentionDays, trackers.lists, wanted) { day ->
            log.sums(day, trackers.lists) { DayCounter(trackers, { groupOf(installed(it).packages) }, { installed(it).first }) }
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

    private fun app(uid: Int, carries: Boolean, blocking: BlockingView): Compared.App {
        val installed = installed(uid)
        val log = ConnectionLog.of(context)
        return Compared.App(uid, installed.first?.let(log::dayOf), installed.updated?.let(log::dayOf), carries, blockedNow(blocking, uid, installed.packages))
    }

    override fun close() = thread.close()
}
