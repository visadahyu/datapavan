package org.visadahyu.datapavan.network.activity

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.visadahyu.datapavan.network.log.DayRecord
import org.visadahyu.datapavan.network.log.SoFar

/**
 * What the log's days add up to, as it was read for the comparison of days (ADR 0061, decision 4), held so that a tap on another
 * app or day does not open them all again. It is what each app sent on each of up to 30 days, by kind, so it stays no longer than
 * the screen that shows it can: [forget] takes it at each screen-off, whatever is chosen, since a locked phone opens no earlier day
 * to anyone (ADR 0037); at a wipe, at each choice of a retention and under ADR 0047's profile; and it goes as another day begins.
 *
 * A day that is over is read once. The last two are read anew when they were read more than [FRESH_MS] ago: today grows, and what
 * an open connection sent before midnight is written after it. Of these two it also holds how far they were counted ([goingOn]), so that only
 * what was written since is opened; that goes with the rest.
 */
internal class PastDays(private val clock: () -> Long) {
    /** What a reading came to. */
    sealed interface Reading {
        /** Every day kept, today the last. */
        data class Days(val today: Long, val days: Map<Long, HeldDay>) : Reading

        /** A day could not be opened now: a locked phone, or a failure. */
        data object Closed : Reading

        /** What was read went meanwhile, or nobody waits for it any more: nothing of it is shown. */
        data object Gone : Reading
    }

    private class Held(val day: HeldDay, val readAt: Long)

    private val held = HashMap<Long, Held>()

    /** How far the last two days were counted, but for one that is being counted now. */
    private val soFar = HashMap<Long, SoFar>()

    /** The day that was today, and the lists by which kinds were told, when the days held were read. */
    private var today = Long.MIN_VALUE
    private var lists = ""

    /** One more whenever all that was held went: a reading that began before is of no use any more. */
    private var epoch = 0

    private val clearsFlow = MutableStateFlow(0)

    /** Rises at each [forget]: a screen drops what it shows of the days then. */
    val clears: StateFlow<Int> = clearsFlow.asStateFlow()

    /** What was read goes, and what a reading under way still brings is not kept nor given to anyone. */
    @Synchronized
    fun forget() {
        held.clear()
        soFar.clear()
        epoch++
        clearsFlow.update { it + 1 }
    }

    /** How many days are held. */
    val size: Int @Synchronized get() = held.size

    /** Of which days it is held how far they were counted. */
    val growing: Set<Long> @Synchronized get() = soFar.keys.toSet()

    /**
     * Every day from [today] back that a retention of [retentionDays] keeps, those not held read by [sums], the newest first;
     * [lists] are the ones the sums are made by. [wanted] is asked before each day.
     *
     * Where more than one day that is over is not held, [together] is asked first, once, for what is kept of such days: it costs as much as one of
     * them by itself. [done] is told once every day was read after it was asked.
     */
    fun read(
        today: Long, retentionDays: Int, lists: String, wanted: () -> Boolean,
        together: () -> Map<Long, DayRecord.Sums> = { emptyMap() }, done: () -> Unit = {}, sums: (Long) -> DayRecord.Sums?,
    ): Reading {
        val began = begin(today, lists)
        val days = HashMap<Long, HeldDay>()
        val asked = (today - retentionDays + 1 until today).count { kept(began, it) == null } > 1
        if (asked && !wanted()) return Reading.Gone
        val atOnce = if (asked) together() else emptyMap()
        for (day in today downTo today - retentionDays + 1) {
            if (!wanted()) return Reading.Gone
            days[day] = kept(began, day) ?: run {
                val read = atOnce[day] ?: sums(day) ?: return if (stands(began)) Reading.Closed else Reading.Gone
                HeldDay(day, read).also { if (!keep(began, it)) return Reading.Gone }
            }
        }
        if (!stands(began)) return Reading.Gone
        if (asked) done()
        return Reading.Days(today, days)
    }

    @Synchronized
    private fun begin(today: Long, lists: String): Int {
        if (today != this.today || lists != this.lists) {
            held.clear()
            soFar.clear()
            epoch++
        }
        this.today = today
        this.lists = lists
        return epoch
    }

    /**
     * What [sums] makes of [day], given how far it was counted before: that is taken from here meanwhile, so that no two readings go on from the same,
     * and held again where nothing went since and the day may still grow.
     */
    fun goingOn(day: Long, sums: (SoFar) -> DayRecord.Sums?): DayRecord.Sums? {
        val (began, from) = synchronized(this) { epoch to (soFar.remove(day) ?: SoFar()) }
        val read = sums(from) ?: return null
        synchronized(this) { if (epoch == began && day >= today - 1) soFar[day] = from }
        return read
    }

    /** Whether nothing went since the reading that [began]. */
    @Synchronized
    private fun stands(began: Int): Boolean = epoch == began

    @Synchronized
    private fun kept(began: Int, day: Long): HeldDay? =
        held[day]?.takeIf { epoch == began && (day < today - 1 || clock() - it.readAt in 0 until FRESH_MS) }?.day

    /** Holds [day] where nothing went since the reading that [began]; says whether that is so. */
    @Synchronized
    private fun keep(began: Int, day: HeldDay): Boolean {
        if (epoch != began) return false
        held[day.day] = Held(day, clock())
        return true
    }

    companion object {
        const val FRESH_MS = 60_000L

        /** The process's own. */
        val current = PastDays(android.os.SystemClock::elapsedRealtime)
    }
}
