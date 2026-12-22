package org.visadahyu.datapavan.network.sensors

import org.visadahyu.datapavan.network.activity.States
import org.visadahyu.datapavan.network.activity.UsageStates

/** A foreground service of [app], by its class; empty where Android named none. */
data class Service(val app: String, val className: String)

/** The apps around a moment, from Android's usage events: each with when it came on screen, started or left. */
data class Apps(
    val inUse: Map<String, Long> = emptyMap(),
    val services: Map<Service, Long> = emptyMap(),
    /** The apps not on screen then that left it within [Candidates.RECENT_MS] before. */
    val left: Map<String, Long> = emptyMap(),
)

/**
 * Which apps were on screen, ran a foreground service or had just left, at any moment of the last minutes, from the
 * readings of Android's usage events that ADR 0046's tracker makes for the engine
 * ([org.visadahyu.datapavan.network.activity.StateTracker]): one reading serves both, within that ADR's rates (ADR 0060,
 * decision 1). The events carry their times, so a session is told from the apps at its own start, however later the
 * reading came. The rules of "in use" are [UsageStates]' own, with no grace, by package rather than by UID, and a
 * service counts from its start; a tap on an app's notification is no use of it here.
 *
 * It keeps the last [Candidates.RECENT_MS], and more only while a session's question waits. Used on the tracker's
 * thread, but for [forget].
 */
internal class UsageTimeline {
    private var core = UsageStates(grace = 0)
    private var intervals = emptyList<UsageStates.Interval>()

    /** Each app's and service's number in [intervals], and back; a service is its package and class, joined by `/`. */
    private val numbers = HashMap<String, Int>()
    private val names = HashMap<Int, String>()
    private var next = 0

    /** Nothing left the screen before this is told ([forget]). */
    @Volatile
    private var forgotten = Long.MIN_VALUE

    /** How many intervals are held, for the tests of the bound. */
    val size: Int get() = intervals.size

    private fun number(name: String): Int = numbers.getOrPut(name) { next++.also { names[it] = name } }

    /**
     * One reading's [events], up to [until], as the tracker's own [UsageStates] takes them; [bootedAt] is the phone's start
     * by the wall clock and [screenNow] the screen as it is.
     */
    fun read(events: Collection<UsageStates.Event>, until: Long, bootedAt: Long, screenNow: Boolean) {
        val own = events.mapNotNull {
            when (it.kind) {
                UsageStates.Kind.SERVICE_START, UsageStates.Kind.SERVICE_STOP ->
                    it.copy(packageName = "${it.packageName}/${it.className.orEmpty()}")
                UsageStates.Kind.INTERACTION -> null
                else -> it
            }
        }
        val reading = core.read(
            own, until, ::number, keyboard = null, startedAt = Long.MIN_VALUE, bootedAt = bootedAt, screenNow = screenNow,
        )
        // A reading tells its span again whole: what was told of it before goes.
        val before = intervals.mapNotNull { if (it.from < reading.from) it.copy(until = minOf(it.until, reading.from)) else null }
        intervals = UsageStates.merged(before + reading.intervals)
        // Kept as long as the next reading may tell again, and an app that left before it is still a candidate.
        trim(until - UsageStates.LATE_MS)
    }

    /** Nothing is known any more: no usage access, or not unlocked yet. The next reading that knows rebuilds it. */
    fun unknown() {
        core = UsageStates(grace = 0)
        intervals = emptyList()
        numbers.clear()
        names.clear()
    }

    /** The wall clock was set back by [by] milliseconds, found at [at] on the new clock ([UsageStates.clockSetBack]). */
    fun setBack(at: Long, by: Long) {
        core.clockSetBack(at, by, ::number, keyboard = null)
        intervals = intervals.map { it.copy(from = shifted(it.from, by), until = shifted(it.until, by)) }
    }

    private fun shifted(time: Long, by: Long) = if (time == Long.MIN_VALUE) time else time - by

    /** The oldest moment a question still waits for, which [trim] keeps the apps of; null for none. */
    var oldest: Long? = null

    private fun trim(until: Long) {
        val from = minOf(until, oldest ?: until) - Candidates.RECENT_MS
        intervals = intervals.filter { it.until > from && (it.state != States.IN_USE || it.until > forgotten) }
        if (numbers.size > MOST_NAMES) {
            val used = intervals.mapTo(HashSet()) { it.uid }
            names.keys.retainAll(used)
            numbers.values.retainAll(used)
        }
    }

    /**
     * Under ADR 0047's profile, at each clear of the live view, at [at]: which apps left the screen before it is told no
     * more, and the next reading, which follows each screen-off and screen-on, drops them. The services running and the
     * apps on screen are the phone's present state, which it shows anyway.
     */
    fun forget(at: Long) {
        forgotten = at
    }

    /** The apps around [moment], the screen being [interactive] then; those that came within [Candidates.SETTLE_MS] too. */
    fun around(moment: Long, interactive: Boolean): Apps {
        val soon = moment + Candidates.SETTLE_MS
        val inUse = HashMap<String, Long>()
        val services = HashMap<Service, Long>()
        val left = HashMap<String, Long>()
        for (interval in intervals) {
            val name = names[interval.uid] ?: continue
            val running = interval.from <= soon && interval.until > moment
            when {
                interval.state == States.NOTIFICATION ->
                    if (running) services[Service(name.substringBefore('/'), name.substringAfter('/'))] = interval.from
                interactive && running -> inUse[name] = maxOf(interval.from, inUse[name] ?: Long.MIN_VALUE)
                interval.from <= moment -> {
                    val end = minOf(interval.until, moment)
                    if (end > maxOf(moment - Candidates.RECENT_MS, forgotten)) left[name] = maxOf(end, left[name] ?: Long.MIN_VALUE)
                }
            }
        }
        return Apps(inUse, services, left - inUse.keys)
    }

    private companion object {
        /** Past this many names, those no interval holds go. */
        const val MOST_NAMES = 1_024
    }
}
