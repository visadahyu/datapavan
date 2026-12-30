package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.UsageStates.Event
import org.visadahyu.datapavan.network.activity.UsageStates.Kind

/** Who is in use at the moment it is asked (ADR 0067, decision 3), on a made-up phone whose record can come late. */
class InUseTest {
    private inner class Made : InUse.Phone {
        var now = START
        var clock = 0L
        var knows = true
        var screen = true
        var importance: Boolean? = false
        /** Each event with how long after its moment it can be read. */
        val record = mutableListOf<Pair<Event, Long>>()
        var readings = 0
        var waited = 0L

        override fun wall() = now + clock
        override fun elapsed() = now - START + 1_000_000
        override fun knows() = knows
        override fun events(from: Long): List<Event>? {
            readings++
            return record.filter { (event, late) -> event.time + late <= now }.map { (event, _) -> event.copy(time = event.time + clock) }.filter { it.time >= from }
        }
        override fun uidOf(packageName: String) = UIDS[packageName]
        override fun keyboard() = UIDS["keys"]
        override fun notifies(packageName: String) = true
        override fun screenOn() = screen
        override fun onScreen(uid: Int) = importance
        override fun pause(ms: Long) {
            now += ms
            waited += ms
        }
        fun at(kind: Kind, name: String = "a", late: Long = 0, className: String? = "Main") = record.add(Event(now, kind, name, className) to late)
    }

    private val phone = Made()
    private val inUse = InUse(phone)
    private val app = UIDS.getValue("a")

    @Test
    fun an_app_on_screen_may_go_on_for_thirty_seconds_and_is_asked_about_no_more_until_then() {
        phone.at(Kind.RESUMED)
        phone.now += 5
        assertEquals(30_000L, inUse.left(app, shown = false))
        assertEquals("nothing waited", 0L, phone.waited)
    }

    @Test
    fun what_it_may_use_after_the_user_left_is_the_rest_of_the_thirty_seconds() {
        phone.at(Kind.RESUMED)
        phone.now += 60_000
        phone.at(Kind.PAUSED)
        phone.at(Kind.STOPPED)
        phone.now += 12_000
        assertEquals(18_000L, inUse.left(app, shown = false))
        phone.now += 18_000
        assertEquals(0L, inUse.left(app, shown = false))
    }

    @Test
    fun an_app_never_opened_is_refused_after_a_short_wait() {
        assertEquals(0L, inUse.left(app, shown = false))
        assertTrue("${phone.waited}", phone.waited in InUse.WAIT_MS..InUse.WAIT_MS + InUse.AGAIN_MS)
    }

    @Test
    fun an_event_that_comes_late_is_waited_for_while_android_says_on_screen() {
        phone.importance = true
        phone.at(Kind.RESUMED, late = 2_000)
        assertEquals(30_000L, inUse.left(app, shown = false))
        assertTrue("${phone.waited}", phone.waited in 1_900..2_200)
    }

    /** Spike G0's latest event, 13.5 seconds after its moment, while the app goes on asking: the readings meanwhile do not leave it behind. */
    @Test
    fun an_event_that_comes_much_too_late_is_still_read() {
        phone.importance = true
        phone.at(Kind.RESUMED, late = 13_500)
        val opened = phone.now
        assertEquals(0L, inUse.left(app, shown = false))
        while (phone.now < opened + 13_000) {
            assertEquals(0L, inUse.left(app, shown = false))
            phone.now += 500
        }
        phone.now = opened + 13_600
        assertEquals("on the screen all the while", 30_000L, inUse.left(app, shown = false))
        // The user leaves it, and that comes as late: until then it counts as on the screen, and no longer.
        phone.now += 20_000
        val left = phone.now
        phone.at(Kind.PAUSED, late = 13_500)
        phone.at(Kind.STOPPED, late = 13_500)
        while (phone.now < left + 13_000) {
            assertEquals(30_000L, inUse.left(app, shown = false))
            phone.now += 500
        }
        phone.now = left + 14_000
        assertEquals("16 seconds are left of its 30", 16_000L, inUse.left(app, shown = false))
        phone.now = left + 30_000
        phone.importance = false
        assertEquals(0L, inUse.left(app, shown = false))
    }

    @Test
    fun an_app_only_bound_by_the_one_on_screen_is_refused_in_the_end() {
        phone.importance = true
        phone.at(Kind.RESUMED, name = "b")
        assertEquals(0L, inUse.left(app, shown = false))
        assertTrue("${phone.waited}", phone.waited in InUse.ON_SCREEN_WAIT_MS..InUse.ON_SCREEN_WAIT_MS + InUse.AGAIN_MS)
    }

    @Test
    fun where_the_importance_cannot_be_asked_it_waits_a_little_longer() {
        phone.importance = null
        phone.at(Kind.RESUMED, late = 500)
        assertEquals(30_000L, inUse.left(app, shown = false))
    }

    @Test
    fun with_the_screen_off_nothing_is_waited_for() {
        phone.screen = false
        phone.importance = true
        assertEquals(0L, inUse.left(app, shown = false))
        assertEquals(0L, phone.waited)
    }

    @Test
    fun a_notification_counts_only_where_the_user_said_so_and_with_the_screen_off_too() {
        phone.at(Kind.SERVICE_START)
        phone.now += 60_000
        phone.screen = false
        assertEquals(0L, inUse.left(app, shown = false))
        assertEquals(30_000L, inUse.left(app, shown = true))
    }

    @Test
    fun with_no_usage_access_nothing_is_allowed_and_nothing_waited_for() {
        phone.importance = true
        phone.at(Kind.RESUMED)
        phone.knows = false
        assertEquals(0L, inUse.left(app, shown = false))
        assertEquals(0L, phone.waited)
        assertEquals(0, phone.readings)
    }

    @Test
    fun all_who_ask_at_once_share_one_reading() {
        phone.at(Kind.RESUMED)
        repeat(30) { inUse.left(app, shown = false) }
        assertEquals(1, phone.readings)
    }

    @Test
    fun a_clock_set_back_or_on_gives_no_more_than_thirty_seconds() {
        phone.at(Kind.RESUMED)
        phone.now += 1_000
        phone.at(Kind.STOPPED)
        phone.now += 1_000
        assertEquals(29_000L, inUse.left(app, shown = false))
        phone.record.clear()
        phone.clock = -3_600_000
        phone.now += 1_000
        assertEquals(28_000L, inUse.left(app, shown = false))
        phone.clock = 3_600_000
        phone.now += 1_000
        assertEquals("a clock set on ends it early, never late", 0L, inUse.left(app, shown = false))
    }

    private companion object {
        const val START = 1_800_000_000_000L
        val UIDS = mapOf("a" to 10_100, "b" to 10_200, "keys" to 10_300)
    }
}
