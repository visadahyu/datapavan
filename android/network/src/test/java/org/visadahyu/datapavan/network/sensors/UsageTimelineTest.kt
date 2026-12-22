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

    /** Under the profile, what left the screen before a clear is not told after it; the services running are. */
    @Test
    fun afterAClearWhatLeftBeforeIsNotTold() {
        event(1_000, Kind.RESUMED, "before")
        event(5_000, Kind.STOPPED, "before")
        event(2_000, Kind.SERVICE_START, "running", "S")
        event(20_000, Kind.RESUMED, "after")
        event(25_000, Kind.STOPPED, "after")
        read(40_000)
        assertEquals(setOf("before", "after"), timeline.around(30_000, true).left.keys)
        timeline.forget(10_000)
        assertEquals(setOf("after"), timeline.around(30_000, true).left.keys)
        assertEquals(1, timeline.around(30_000, true).services.size)
        assertEquals(3, timeline.size)
        read(41_000)
        assertEquals("nor by a reading that tells it again", setOf("after"), timeline.around(30_000, true).left.keys)
        assertEquals("nor held any more", 2, timeline.size)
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

    /** A clock set back moves what is held onto the new clock. */
    @Test
    fun aClockSetBackMovesWhatIsHeld() {
        event(1_000, Kind.SERVICE_START, "app", "S")
        read(100_000)
        timeline.setBack(at = 42_000, by = 60_000)
        assertEquals(setOf(Service("app", "S")), timeline.around(30_000, true).services.keys)
        events.clear()
        read(70_000)
        assertEquals(setOf(Service("app", "S")), timeline.around(60_000, true).services.keys)
    }
}
