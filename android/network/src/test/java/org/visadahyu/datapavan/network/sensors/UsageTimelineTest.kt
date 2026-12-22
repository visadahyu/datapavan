package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.UsageStates.Event
import org.visadahyu.datapavan.network.activity.UsageStates.Kind

/** The apps around a moment, told from the readings of the usage events after it. */
class UsageTimelineTest {
    private val timeline = UsageTimeline()
    private val events = mutableListOf<Event>()

    private fun event(time: Long, kind: Kind, app: String, name: String? = "$app.A") {
        events += Event(time, kind, app, name)
    }

    /** A reading up to [until], of every event before it, as one of the tracker's that overlaps the last. */
    private fun read(until: Long, screen: Boolean = true) = timeline.read(events.filter { it.time < until }, until, bootedAt = 0, screenNow = screen)

    @Test
    fun theAppsAtAMomentAreTheOnesOfThenNotOfTheReading() {
        event(1_000, Kind.RESUMED, "first")
        event(20_000, Kind.PAUSED, "first")
        event(20_100, Kind.RESUMED, "second")
        event(20_200, Kind.STOPPED, "first")
        read(60_000)
        assertEquals(mapOf("first" to 1_000L), timeline.around(10_000, true).inUse)
        assertEquals(mapOf("second" to 20_100L), timeline.around(30_000, true).inUse)
        assertEquals(mapOf("first" to 20_200L), timeline.around(30_000, true).left)
        read(150_000)
        assertEquals("two minutes after it left", setOf("first"), timeline.around(20_199 + Candidates.RECENT_MS, true).left.keys)
        assertEquals("and no longer", emptySet<String>(), timeline.around(20_200 + Candidates.RECENT_MS, true).left.keys)
    }

    /** An activity that records as it is created: on screen a moment after the recording began, a candidate all the same. */
    @Test
    fun oneThatComesAMomentAfterIsThereToo() {
        event(1_000, Kind.RESUMED, "launcher")
        event(10_050, Kind.RESUMED, "fixture")
        event(10_400, Kind.STOPPED, "launcher")
        event(10_060, Kind.SERVICE_START, "fixture", "S")
        read(60_000)
        val around = timeline.around(10_000, true)
        assertEquals(mapOf("launcher" to 1_000L, "fixture" to 10_050L), around.inUse)
        assertEquals(mapOf(Service("fixture", "S") to 10_060L), around.services)
        assertEquals(setOf("launcher"), timeline.around(10_050 - Candidates.SETTLE_MS - 1, true).inUse.keys)
    }

    /** With the screen off nothing is on screen; the app it went off over has just left. */
    @Test
    fun withTheScreenOffTheAppBeforeHasLeft() {
        event(1_000, Kind.RESUMED, "app")
        event(30_000, Kind.SCREEN_OFF, "android", null)
        event(30_100, Kind.STOPPED, "app")
        read(60_000, screen = false)
        val after = timeline.around(35_000, false)
        assertEquals(emptyMap<String, Long>(), after.inUse)
        assertEquals(mapOf("app" to 30_000L), after.left)
        assertEquals("Android said off a moment before its event", mapOf("app" to 29_990L), timeline.around(29_990, false).left)
    }

    /** A service keeps its true start over many readings, and each class is one of its own. */
    @Test
    fun aServiceKeepsItsStartOverReadings() {
        event(1_000, Kind.SERVICE_START, "app", "S1")
        event(2_000, Kind.SERVICE_START, "app", "S2")
        for (until in 30_000L..300_000L step 30_000L) read(until)
        event(305_000, Kind.SERVICE_STOP, "app", "S1")
        read(330_000)
        assertEquals(mapOf(Service("app", "S1") to 1_000L, Service("app", "S2") to 2_000L), timeline.around(290_000, true).services)
        assertEquals(mapOf(Service("app", "S2") to 2_000L), timeline.around(310_000, true).services)
    }

    /** Only the last minutes are held, unless a question waits for an older moment. */
    @Test
    fun itHoldsTheLastMinutesOnly() {
        for (i in 0 until 500) {
            event(i * 10_000L, Kind.RESUMED, "app$i")
            event(i * 10_000L + 9_000, Kind.PAUSED, "app$i")
            event(i * 10_000L + 9_100, Kind.STOPPED, "app$i")
        }
        read(5_000_000)
        assertTrue("held ${timeline.size}", timeline.size <= 14)
        val waiting = UsageTimeline().apply { oldest = 4_000_000 }
        waiting.read(events, 5_000_000, 0, true)
        assertEquals(setOf("app400"), waiting.around(4_005_000, true).inUse.keys)
    }

    /** Only the names an interval holds are held: an app that is gone for minutes is named nowhere, one that runs on is. */
    @Test
    fun itHoldsNoNameButTheirs() {
        event(1_000, Kind.SERVICE_START, "running", "S")
        for (i in 0 until 50) {
            event(i * 10_000L + 2_000, Kind.RESUMED, "app$i")
            event(i * 10_000L + 9_000, Kind.PAUSED, "app$i")
            event(i * 10_000L + 9_100, Kind.STOPPED, "app$i")
        }
        for (until in 50_000L..500_000L step 50_000L) read(until)
        assertTrue("held ${timeline.held()}", "running" in timeline.held() && timeline.held().size <= 15)
        assertTrue("app0" !in timeline.held() && "app49" in timeline.held())
    }

    /** A tap on an app's notification is no use of it: the app is neither on screen nor just left. */
    @Test
    fun aTapOnANotificationIsNoUse() {
        event(5_000, Kind.INTERACTION, "tapped", null)
        read(60_000)
        assertEquals(Apps(), timeline.around(6_000, true))
        assertEquals(emptySet<String>(), timeline.held())
    }

    /** One app is one of them: on screen, or just left, never both. */
    @Test
    fun anAppBackOnScreenHasNotLeft() {
        event(1_000, Kind.RESUMED, "app")
        event(5_000, Kind.PAUSED, "app")
        event(5_100, Kind.STOPPED, "app")
        event(8_000, Kind.RESUMED, "app")
        read(60_000)
        val around = timeline.around(10_000, true)
        assertEquals(mapOf("app" to 8_000L), around.inUse)
        assertEquals(emptyMap<String, Long>(), around.left)
    }

    /** At a clear, what left the screen or ended before it is neither told nor held, not even in an event; what runs is. */
    @Test
    fun afterAClearWhatLeftBeforeIsNotToldNorHeld() {
        event(1_000, Kind.RESUMED, "before")
        event(35_000, Kind.PAUSED, "before")
        event(35_100, Kind.STOPPED, "before")
        event(2_000, Kind.SERVICE_START, "running", "S")
        event(2_000, Kind.SERVICE_START, "ended", "S")
        event(34_000, Kind.SERVICE_STOP, "ended", "S")
        read(40_000)
        assertEquals(setOf("before", "running", "ended"), timeline.held())
        timeline.forget(39_000)
        assertEquals(setOf("running"), timeline.held())
        event(41_000, Kind.RESUMED, "after")
        event(45_000, Kind.PAUSED, "after")
        event(45_100, Kind.STOPPED, "after")
        read(43_000)
        read(47_000)
        assertEquals("nor by a reading that tells of it again", setOf("running", "after"), timeline.held())
        val around = timeline.around(46_000, true)
        assertEquals(setOf("after"), around.left.keys)
        assertEquals(1, around.services.size)
    }

    /** While the screen is off after a clear, what stops as it goes off is not held either, in an event or as a name. */
    @Test
    fun whileTheScreenIsOffNothingThatStoppedIsHeld() {
        event(1_000, Kind.RESUMED, "before")
        event(2_000, Kind.SERVICE_START, "running", "S")
        read(30_000)
        timeline.forget(Long.MAX_VALUE)
        // Android logs these a moment after the clear.
        event(30_500, Kind.SCREEN_OFF, "android", null)
        event(30_600, Kind.STOPPED, "before")
        read(33_000, screen = false)
        assertEquals(setOf("running"), timeline.held())
        event(90_000, Kind.SCREEN_ON, "android", null)
        event(91_000, Kind.RESUMED, "after")
        event(95_000, Kind.STOPPED, "after")
        read(89_000, screen = false)
        timeline.forget(90_100)
        read(100_000)
        assertEquals("from the screen's coming on it tells again", setOf("after"), timeline.around(96_000, true).left.keys)
    }

    /** Without knowledge nothing is told, and the next reading that knows tells of the time before it too. */
    @Test
    fun aReadingThatKnowsAgainRebuildsWhatWas() {
        event(1_000, Kind.SERVICE_START, "app", "S")
        read(30_000)
        timeline.unknown()
        assertEquals(Apps(), timeline.around(20_000, true))
        read(60_000)
        assertEquals(mapOf(Service("app", "S") to 1_000L), timeline.around(20_000, true).services)
    }

    /** After a clock set back, a reading that knew nothing loses nothing of what was open at the set: the tracker's rule. */
    @Test
    fun aServiceIsKeptThroughAClockSetBackAndAReadingThatKnewNothing() {
        event(1_000, Kind.SERVICE_START, "app", "S")
        read(100_000)
        timeline.clockSet(at = 42_000, step = -60_000)
        events.clear()
        read(50_000)
        timeline.unknown()
        read(70_000)
        assertEquals(setOf(Service("app", "S")), timeline.around(60_000, true).services.keys)
    }

    /** A clock set, back or ahead, moves what is held onto the new clock: each app at its own moments, not a minute off. */
    @Test
    fun aClockSetMovesWhatIsHeld() {
        for (step in listOf(-60_000L, 60_000L)) {
            val timeline = UsageTimeline()
            val at = 1_000_000L
            val told = listOf(
                Event(at + 10_000, Kind.RESUMED, "first", "A"),
                Event(at + 90_000, Kind.PAUSED, "first", "A"),
                Event(at + 90_100, Kind.STOPPED, "first", "A"),
                Event(at + 90_200, Kind.RESUMED, "second", "A"),
            )
            timeline.oldest = at
            timeline.read(told, at + 100_000, 0, true)
            timeline.clockSet(at + 100_000 + step, step)
            assertEquals("$step", setOf("first"), timeline.around(at + step + 50_000, true).inUse.keys)
            assertEquals("$step", setOf("second"), timeline.around(at + step + 95_000, true).inUse.keys)
        }
    }

    /** Set ahead, an event Android wrote before the set and the reading had not seen is read with the time Android moved it to. */
    @Test
    fun anEventNotReadYetWhenTheClockWasSetAheadIsStillRead() {
        event(1_000, Kind.SERVICE_START, "early", "S")
        read(50_000)
        event(55_000, Kind.SERVICE_START, "app", "S")
        timeline.clockSet(at = 3_660_000, step = 3_600_000)
        val moved = events.map { it.copy(time = it.time + 3_600_000) }
        timeline.read(moved, 3_670_000, 0, true)
        assertEquals(setOf("early", "app"), timeline.around(3_665_000, true).services.keys.map { it.app }.toSet())
    }
}
