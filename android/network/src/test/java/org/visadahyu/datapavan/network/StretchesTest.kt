package org.visadahyu.datapavan.network

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.Stretches.Stretch
import org.visadahyu.datapavan.network.Stretches.Why
import org.visadahyu.datapavan.network.ui.stretchWords
import org.visadahyu.datapavan.network.ui.stretchWordsUnknown

/** What "Now" says of each stretch without the tunnel (ADR 0044, amended on 2026-12-22). */
class StretchesTest {
    @After
    fun closed() {
        Stretches.began(0)
        Stretches.forget()
    }

    private val told get() = Stretches.told.value.stretches

    @Test
    fun aStretchLastsFromTheTunnelsEndToItsNextStart() {
        Stretches.ended(Why.USER, 1_000)
        assertEquals("nothing is said of one that has not ended", emptyList<Stretch>(), told)
        Stretches.began(61_000)
        assertEquals(listOf(Stretch(Why.USER, 1_000, 60_000)), told)
        Stretches.began(70_000)
        assertEquals("a start with no end before it is no stretch", 1, told.size)
    }

    @Test
    fun severalEndsWithNoTunnelBetweenAreOneStretch() {
        Stretches.ended(Why.ITSELF, 1_000)
        Stretches.ended(Why.ITSELF, 5_000)
        Stretches.began(9_000)
        assertEquals("from the first of them", listOf(Stretch(Why.ITSELF, 1_000, 8_000)), told)
    }

    @Test
    fun whatNothingSaysIsNotGuessed() {
        Stretches.ended(Why.ITSELF, null)
        Stretches.began(9_000)
        assertEquals("Android 10 keeps no time of a process's end", listOf(Stretch(Why.ITSELF, null, null)), told)
        Stretches.ended(Why.UPDATE, 20_000)
        Stretches.began(19_000)
        assertEquals("the phone's clock was set back", Stretch(Why.UPDATE, 20_000, null), told.first())
    }

    @Test
    fun theNewestComeFirstAndTheOldestAreCounted() {
        for (i in 1..Stretches.KEPT + 3) Stretches.gap(Why.LIST, i * 1_000L, 100)
        Stretches.gap(Why.LIST, 99_000, 0)
        assertEquals("a setup in which no moment was seen is none", Stretches.KEPT + 3L, told.first().at!! / 1_000)
        assertEquals(Stretches.KEPT, told.size)
        assertEquals(3, Stretches.told.value.dropped)
        Stretches.forget()
        assertEquals(Stretches.Told(), Stretches.told.value)
    }

    @Test
    fun aStretchStillOpenOutlivesAForgetting() {
        Stretches.ended(Why.ITSELF, 1_000)
        Stretches.forget()
        Stretches.began(3_000)
        assertEquals("the VPN went off before the screen did, and came back after", listOf(Stretch(Why.ITSELF, 1_000, 2_000)), told)
    }

    @Test
    fun aClockSetWithinAStretchOfThisProcessChangesNothingInItsLength() {
        Stretches.ended(Why.USER, 1_000_000, since = 500)
        Stretches.began(9_000_000, boot = 60_500)
        assertEquals(Stretch(Why.USER, 1_000_000, 60_000), told.first())
        // One that began before this process has the clock alone.
        Stretches.ended(Why.ITSELF, 10_000_000)
        Stretches.began(10_005_000, boot = 70_000)
        assertEquals(Stretch(Why.ITSELF, 10_000_000, 5_000), told.first())
    }

    @Test
    fun whatMovedIsSaidOfItsOwnStretchAlone() {
        Stretches.ended(Why.USER, 1_000)
        val first = Stretches.began(2_000)!!
        Stretches.ended(Why.USER, 1_000)
        val second = Stretches.began(2_000)!!
        assertEquals("two alike", first, second)
        val moved = Stretches.Moved(org.visadahyu.datapavan.network.outside.Ways(5, 6))
        Stretches.moved(first, moved)
        assertEquals(listOf(null, moved), told.map { it.moved })
        Stretches.forget()
        Stretches.moved(second, moved)
        assertEquals("one forgotten does not come back", emptyList<Stretch>(), told)
    }

    /** The profile's screen-on: what came of a stretch while the screen was off is counted traffic, and goes with the rest. */
    @Test
    fun whatMovedIsForgottenAtTheScreenOnAndItsStretchStays() {
        Stretches.ended(Why.USER, 1_000)
        val counted = Stretches.began(2_000)!!
        Stretches.moved(counted, Stretches.Moved(org.visadahyu.datapavan.network.outside.Ways(5, 6)))
        Stretches.gap(Why.LIST, 3_000, 70)
        Stretches.forgetMoved()
        assertEquals(listOf(Stretch(Why.LIST, 3_000, 70), Stretch(Why.USER, 1_000, 1_000, Stretches.Moved(null))), told)
    }

    @Test
    fun eachStretchHasWordsOfItsOwn() {
        assertEquals("one text for two causes", Why.entries.size, Why.entries.map(::stretchWords).toSet().size)
        assertFalse(stretchWordsUnknown(Why.UPDATE) == stretchWordsUnknown(Why.ITSELF))
    }

    /** Looks at 0, 2, 4... ms, outside from [from] until [until], the setup made at [made]: the watch, and when it was over. */
    private fun watched(from: Long, until: Long, made: Long, settled: Long = 100, most: Long = 10_000): Pair<GapWatch, Long> {
        val watch = GapWatch(settled, most)
        var now = 0L
        while (!watch.look(now, inside = now < from || now >= until, done = now >= made)) now += 2
        return watch to now
    }

    @Test
    fun aGapIsAsLongAsNewSocketsWentOutside() {
        val (watch, over) = watched(from = 40, until = 240, made = 30)
        assertEquals(200, watch.outside)
        assertEquals(40L, watch.since)
        assertEquals("over once the tunnel held for a while", 340, over)
    }

    @Test
    fun theTimeBetweenTwoLooksCountsByHowItWasAtTheFirst() {
        val watch = GapWatch(settledMs = 100)
        // Outside from 10 on, and not looked at again before 110, as on a busy phone.
        watch.look(0, inside = true, done = true)
        watch.look(10, inside = false, done = true)
        watch.look(110, inside = true, done = true)
        assertEquals(100, watch.outside)
    }

    /** A gap between two looks is not seen, so how long one could have been missed is known: from the begin of the one look to the end of the next. */
    @Test
    fun howLongAGapCanHaveBeenMissedIsKnown() {
        val watch = GapWatch(settledMs = 100)
        watch.look(1, inside = true, done = true, from = 0)
        watch.look(5, inside = true, done = true, from = 3)
        assertEquals("two looks as they lie on a phone at rest", 5L to 0L, watch.blind to watch.blindSince)
        watch.look(47, inside = true, done = true, from = 20)
        assertEquals("the next was held up", 44L to 3L, watch.blind to watch.blindSince)
        watch.look(50, inside = false, done = true, from = 48)
        watch.look(150, inside = true, done = true, from = 149)
        assertEquals("a time at whose end apps were outside is counted, and not missed", 44L to 100L, watch.blind to watch.outside)
        assertEquals(3L to 0L, watched(from = 40, until = 40, made = 30).first.let { it.blind + 1 to it.outside })
    }

    @Test
    fun aGapThatComesAfterTheSetupReturnedIsSeen() {
        assertEquals("the old tunnel answered a while longer", 50L, watched(from = 90, until = 140, made = 10).first.outside)
        val none = watched(from = 5_000, until = 5_100, made = 10).first
        assertNull(none.since)
        assertEquals(0, none.outside)
    }

    @Test
    fun aWatchThatIsNotDoneGoesOnAndNoneGoesOnForEver() {
        assertEquals("the setup takes longer than the tunnel must hold", 500, watched(from = 10, until = 20, made = 500).second)
        assertEquals("a tunnel that never comes back", 2_000, watched(from = 10, until = Long.MAX_VALUE, made = 20, most = 2_000).second)
    }

    @Test
    fun twoGapsInOneSetupCountTogetherFromTheFirst() {
        val watch = GapWatch(settledMs = 100)
        val outside = (10L..29L) + (50L..79L)
        var now = 0L
        while (!watch.look(now, inside = now !in outside, done = true)) now++
        assertEquals(50, watch.outside)
        assertEquals(10L, watch.since)
    }

    @Test
    fun aSetupIsWatchedOnAThreadOfItsOwnAndAnEndedTunnelIsNoGap() {
        val inside = AtomicBoolean(true)
        val clock = AtomicLong()
        val said = java.util.concurrent.LinkedBlockingQueue<Triple<Why, Long, Long>>()
        val gaps = GapThread(inside::get, { clock.addAndGet(100) }) { why, since, lasted -> said.put(Triple(why, since, lasted)) }
        assertFalse(gaps.watched)
        gaps.begin(Why.LIST)
        inside.set(false)
        Thread.sleep(30)
        // A second setup before the first was over: one stretch, not two.
        gaps.begin(Why.ADDRESSES)
        gaps.made()
        assertTrue("told of nothing yet: the dump says so", gaps.watched)
        inside.set(true)
        gaps.made()
        val one = said.poll(5, TimeUnit.SECONDS)
        assertTrue("a gap was seen: $one", one != null && one.first == Why.LIST && one.third > 0)
        assertNull("and said once", said.poll(200, TimeUnit.MILLISECONDS))
        assertFalse(gaps.watched)

        val looked = CountDownLatch(3)
        val back = AtomicBoolean(false)
        val ended = GapThread({ looked.countDown(); back.get() }, { clock.addAndGet(100) }) { why, since, lasted -> said.put(Triple(why, since, lasted)) }
        ended.begin(Why.LIST)
        assertTrue(looked.await(5, TimeUnit.SECONDS))
        ended.cancel()
        ended.made()
        // Another tunnel, as after the user's stop and start: the watch of the one before says nothing of it.
        back.set(true)
        assertNull("the tunnel ended meanwhile", said.poll(200, TimeUnit.MILLISECONDS))
    }

    /** Where no gap was seen, one that could have been missed is told as such, and nothing where the looks lay close together. */
    @Test
    fun aGapThatMayHaveBeenMissedIsTold() {
        fun watched(step: Long): Triple<Why, Long, Long>? {
            val said = java.util.concurrent.LinkedBlockingQueue<Triple<Why, Long, Long>>()
            val clock = AtomicLong()
            val gaps = GapThread({ true }, { clock.addAndGet(step) }, { why, since, most -> said.put(Triple(why, since, most)) }) { _, _, _ -> error("none was seen") }
            gaps.begin(Why.SET_UP)
            gaps.made()
            return said.poll(if (step < 10) 700 else 5_000, TimeUnit.MILLISECONDS)
        }
        assertEquals("from the begin of one look to the end of the next: three readings of the clock", Triple(Why.SET_UP, 100L, 300L), watched(step = 100))
        assertNull(watched(step = 5))
        Stretches.unseen(Why.SET_UP, 9_000, 41)
        assertEquals(Stretch(Why.SET_UP, 9_000, null, most = 41), Stretches.told.value.stretches.first())
    }
}
