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
 * It keeps the last [Candidates.RECENT_MS], and more only while a session's question waits; the name of an app or a
 * service only as long as one of these intervals is its. Used on the tracker's thread alone.
 */
internal class UsageTimeline {
    private val core = UsageStates(grace = 0)
    private var intervals = emptyList<UsageStates.Interval>()

    /**
     * Each app's and service's number in [intervals], by its package, or its package and class joined by `/`; and what each
     * number is, an app's with no class.
     */
    private val numbers = HashMap<String, Int>()
    private val names = HashMap<Int, Service>()
    private var next = 0

    /** Nothing that ended before this is held, and so nothing of it told ([forget]). */
    private var forgotten = Long.MIN_VALUE

    /** Up to when the last reading told: an interval that ends there runs on. */
    private var toldUntil = Long.MIN_VALUE

    /** The oldest moment a question still waits for, which the next reading keeps the apps of; null for none. */
    var oldest: Long? = null

    /** How many intervals are held, and every app named, for the tests of the bound and of what a clear leaves. */
    val size: Int get() = intervals.size
    fun held(): Set<String> = names.values.mapTo(HashSet()) { it.app } + numbers.keys.map { it.substringBefore('/') } +
        core.held().map { it.substringBefore('/') } - "android"

    private fun number(name: String): Int = numbers.getOrPut(name) {
        next++.also { names[it] = Service(name.substringBefore('/'), name.substringAfter('/', "")) }
    }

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
        toldUntil = until
        // Kept as long as the next reading may tell again, and an app that left before it is still a candidate.
        val from = until - UsageStates.LATE_MS
        keep(UsageStates.merged(before + reading.intervals), since = minOf(from, oldest ?: from) - Candidates.RECENT_MS)
    }

    /** Holds of [all] what runs on, and what ended after [since] and is not forgotten; and no name but theirs. */
    private fun keep(all: List<UsageStates.Interval>, since: Long) {
        intervals = all.filter { it.until >= toldUntil || it.until > maxOf(since, forgotten) }
        val used = intervals.mapTo(HashSet()) { it.uid }
        names.keys.retainAll(used)
        numbers.values.retainAll(used)
    }

    /**
     * Nothing is known any more: no usage access, a query refused, or not unlocked yet. The next reading that knows
     * rebuilds it whole, from the phone's start, or from what was open when a clock was set back.
     */
    fun unknown() {
        core.untold(null)
        keep(emptyList(), since = Long.MIN_VALUE)
    }

    /**
     * The wall clock was set by [step] milliseconds, back where negative, found at [at] on it: what was told moves with it,
     * as Android moves the events it keeps, by the same step either way [code: `UserUsageStatsService.onTimeChanged`,
     * android10- to android14-release]. Set ahead, the next reading begins where the last left off by the old clock, and so
     * tells of every event since again, at its new time.
     */
    fun clockSet(at: Long, step: Long) {
        if (step < 0) core.clockSetBack(at, -step, ::number, keyboard = null)
        fun moved(time: Long) = if (time == Long.MIN_VALUE || time == Long.MAX_VALUE) time else time + step
        forgotten = moved(forgotten)
        toldUntil = moved(toldUntil)
        intervals = intervals.map { it.copy(from = moved(it.from), until = moved(it.until)) }
    }

    /**
     * At a clear of the live view, under ADR 0047's profile and at a wipe: which apps left the screen or ended a service
     * before [at] is held no more, nor told; with [Long.MAX_VALUE], from now until the next call, as while the screen is off.
     * The services running and the apps on screen are the phone's present state, which it shows anyway.
     */
    fun forget(at: Long) {
        forgotten = at
        core.forget(at, ::number, keyboard = null)
        keep(intervals, since = Long.MIN_VALUE)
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
                interval.state == States.NOTIFICATION -> if (running) services[name] = interval.from
                interactive && running -> inUse[name.app] = maxOf(interval.from, inUse[name.app] ?: Long.MIN_VALUE)
                interval.from <= moment -> {
                    val end = minOf(interval.until, moment)
                    if (end > moment - Candidates.RECENT_MS) left[name.app] = maxOf(end, left[name.app] ?: Long.MIN_VALUE)
                }
            }
        }
        return Apps(inUse, services, left - inUse.keys)
    }
}
