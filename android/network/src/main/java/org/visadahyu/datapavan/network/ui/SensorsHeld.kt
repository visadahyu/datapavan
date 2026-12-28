package org.visadahyu.datapavan.network.ui

import androidx.compose.runtime.mutableStateOf
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.SensorSnapshot

/**
 * What "Now" holds of the sensor log for its section and its two pages, apart from Android, so that the JVM tests drive it: the copy of the
 * log, the page asked for and the kept day it shows. The activity reads off the main thread and hands in what came; everything here is
 * on the main thread.
 *
 * - **A copy is taken only when the log changed** ([wants]), or another day began, by whose name the times are told.
 * - **A clear empties it at once** ([drop]), a paused view's too; and what was being read then, a copy or a day, is thrown away as it
 *   comes: each reading carries the number of clears before it ([clears]).
 *
 * [recordable]: whether Android's own record can be read by this copy at all ([SensorsView.recordable]).
 */
internal class SensorsHeld(actions: SensorActions, recordable: Boolean = true) {
    val state = mutableStateOf(SensorsView(actions = actions, recordable = recordable))
    val view: SensorsView get() = state.value

    /** How often this was emptied: a reading begun before the last time is of what is forgotten. */
    var clears = 0
        private set

    /** The log's number of changes at the last copy ([org.visadahyu.datapavan.network.sensors.SensorWatch.look]); null while the VPN is off. */
    private var changes: Long? = null

    /** Whether something is wanted that no copy has: the first one, and what the phone says of an app anew. */
    private var stale = true

    /** Whether the log is to be copied, its number being [changes] at [now]. */
    fun wants(changes: Long?, now: Long): Boolean = stale || changes != this.changes || view.phone.let { it.dayOf(now) != it.today }

    /** A copy came, asked for after [clears] clears: [now] with its number [changes], both null while the VPN is off. */
    fun took(clears: Int, changes: Long?, now: SensorSnapshot?, phone: SensorUses.Phone, profile: Boolean, noticeOn: Boolean = true, record: Boolean = false) {
        if (clears != this.clears) return
        this.changes = changes
        stale = false
        // The first copy a page gets says which uses it shows; one that begins from here on waits for a tap.
        val asked = view.asked?.let { if (now != null && it.upTo == Long.MAX_VALUE) it.copy(upTo = newest(now)) else it }
        // How many are new is told by the first copy since the view came to the screen, though that is a look at them too.
        val seen = if (view.now == null) now?.seen ?: 0 else view.seen
        state.value = view.copy(now = now, running = changes != null, phone = with(phone), profile = profile, record = record, asked = asked, seen = seen, offersNotice = !noticeOn && !profile)
    }

    /** What a reading said of the phone, beside the apps that only another named. */
    private fun with(phone: SensorUses.Phone) =
        SensorUses.Phone(view.phone.apps.filterKeys { it !in phone.apps } + phone.apps, phone.cameras, phone.now, phone.zone)

    /** The log was cleared, or the view left the screen: what is held goes, but for which page is asked for. */
    fun drop() {
        clears++
        changes = null
        stale = true
        state.value = SensorsView(asked = view.asked?.copy(upTo = Long.MAX_VALUE), days = view.days, recordable = view.recordable, actions = view.actions)
    }

    /** An app was installed, updated or removed: what the phone says of the apps is asked for again. */
    fun appsChanged() {
        stale = true
    }

    /** The page [asked] for opens, or closes; an app it is asked for may be in no list, and its name not read yet. */
    fun open(asked: SensorsAsked?) {
        if (asked?.only.orEmpty().any { it !in view.phone.apps }) stale = true
        state.value = view.copy(asked = asked, day = null)
    }

    /** The days the log keeps, today first. Over midnight, or with another retention, the one shown has another place among them, or none. */
    fun days(days: List<Long>) {
        val place = view.day?.let { days.indexOf(it.day) } ?: return run { state.value = view.copy(days = days) }
        state.value = view.copy(days = days, asked = view.asked?.copy(day = place.takeIf { it >= 0 }), day = view.day.takeIf { place >= 0 })
    }

    /** Whether the copy a paused view keeps holds past its hour what a call touched or what is told to the minute, that having ended [forgotten] times by now ([org.visadahyu.datapavan.network.sensors.SensorWatch.forgotten]). */
    fun outlives(forgotten: Int?): Boolean = view.now?.let { it.forgotten != forgotten } == true

    /** The kept day at [index] is asked for: the day to read, or null where the log keeps none there, which leads back to the last 24 hours. */
    fun askDay(index: Int): Long? {
        val asked = view.asked ?: return null
        val day = view.days.getOrNull(index)
        state.value = view.copy(asked = asked.copy(day = index.takeIf { day != null }), day = day?.let { SensorDay(it) })
        return day
    }

    /** The day that the page asks for and has not: after a clear, and as the view comes back. */
    fun missingDay(): Int? = view.asked?.day?.takeIf { view.day == null && view.days.isNotEmpty() }

    /** [day] came, asked for after [clears] clears; [records] null where the log could not be opened. */
    fun tookDay(clears: Int, day: Long, records: List<SensorRecord>?, phone: SensorUses.Phone) {
        if (clears != this.clears || view.day?.day != day) return
        // The time of the last copy stays: a day read says nothing of the log.
        val now = view.phone.now
        state.value = view.copy(day = SensorDay(day, records, reading = false), phone = with(SensorUses.Phone(phone.apps, phone.cameras, now, phone.zone)))
    }

    /** One of the page's own buttons that changes the page alone; the kept day to show next, by its place, where it asks for one. */
    fun press(press: Press): Int? {
        val asked = view.asked ?: return null
        when (press) {
            Press.BACK -> open(null)
            Press.SHOW_ALL -> state.value = view.copy(asked = asked.copy(only = null))
            Press.SHOW_NEW -> state.value = view.copy(asked = asked.copy(upTo = view.now?.let(::newest) ?: asked.upTo))
            Press.SEE_LAST_DAY -> open(asked.copy(day = null))
            Press.SEE_DAYS -> return 0
            Press.EARLIER -> return (asked.day ?: 0) + 1
            Press.LATER -> return (asked.day ?: 1) - 1
            Press.PRIVACY, Press.WHAT_TO_DO, Press.WRONG -> Unit
        }
        return null
    }
}
