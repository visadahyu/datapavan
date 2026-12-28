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
import org.visadahyu.datapavan.network.ui.surelyWithout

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

    private fun at(ms: Long) = GapWatch.Moment(ms, ms)

    /** A look that takes no time, once Android was asked for the tunnel. */
    private fun GapWatch.at(now: Long, inside: Boolean, done: Boolean = true, from: Long = now) = look(at(from), now, inside, done, asking = at(0))

    /** Looks at 0, 2, 4... ms, outside from [from] until [until], the setup made at [made]: the watch, and when it was over. */
    private fun watched(from: Long, until: Long, made: Long, settled: Long = 100, most: Long = 10_000): Pair<GapWatch, Long> {
        val watch = GapWatch(settled, most)
        var now = 0L
        while (!watch.at(now, inside = now < from || now >= until, done = now >= made)) now += 2
        return watch to now
    }

    @Test
    fun aGapIsAsLongAsNewSocketsWentOutside() {
        val (watch, over) = watched(from = 40, until = 240, made = 30)
        assertEquals("from the last look that found the tunnel", 202, watch.outside)
        assertEquals(38L, watch.since)
        assertEquals("over once the tunnel held for a while", 340, over)
    }

    /** What lay between two looks counts as outside where either found no tunnel: a gap is told as long as it can have been, never shorter. */
    @Test
    fun aGapIsNeverToldShorterThanItCanHaveBeen() {
        val watch = GapWatch(settledMs = 100)
        // Outside at 910 after a look that was held up, and not looked at again before 1,010, as on a busy phone.
        watch.at(0, inside = true)
        watch.at(910, inside = false, from = 5)
        watch.at(1_010, inside = true)
        assertEquals(1_010, watch.outside)
        assertEquals(0L, watch.since)
        assertEquals("what was seen is not missed", 0L, watch.blind)
    }

    /** A gap between two looks is not seen, so how long one could have been missed is known: from the begin of the one look to the end of the next. */
    @Test
    fun howLongAGapCanHaveBeenMissedIsKnown() {
        val watch = GapWatch(settledMs = 100)
        watch.at(1, inside = true, from = 0)
        watch.at(5, inside = true, from = 3)
        assertEquals("two looks as they lie on a phone at rest", 5L to 0L, watch.blind to watch.blindSince)
        watch.at(47, inside = true, from = 20)
        assertEquals("the next was held up", 44L to 3L, watch.blind to watch.blindSince)
        assertNull(watch.since)
    }

    /** Until Android is asked for the new tunnel the old one stands, whatever holds the looks up; from then on also a first look that comes late. */
    @Test
    fun noGapIsMissedBeforeAndroidIsAsked() {
        val early = GapWatch(settledMs = 100)
        early.look(at(0), 1, inside = true, done = false, asking = null)
        early.look(at(2), 400, inside = true, done = false, asking = null)
        assertEquals(0L, early.blind)
        early.look(at(402), 409, inside = true, done = false, asking = at(405))
        assertEquals("only since it was asked", 4L to 405L, early.blind to early.blindSince)
        val late = GapWatch(settledMs = 100)
        late.look(at(500), 501, inside = true, done = true, asking = at(100))
        assertEquals("the thread itself was held up", 401L to 100L, late.blind to late.blindSince)
    }

    /** A phone that sleeps between two looks sends nothing: the time asleep is no gap, seen or missed, and what began before it began when it did. */
    @Test
    fun aPhoneThatFallsAsleepIsNotBusy() {
        val hour = 3_600_000L
        val quiet = GapWatch(settledMs = 100)
        quiet.look(GapWatch.Moment(0, 0), 1, inside = true, done = true, asking = at(0))
        quiet.look(GapWatch.Moment(3, 3 + hour), 4, inside = true, done = true, asking = at(0))
        assertEquals(4L, quiet.blind)
        val outside = GapWatch(settledMs = 100)
        outside.look(GapWatch.Moment(0, 0), 1, inside = true, done = true, asking = at(0))
        outside.look(GapWatch.Moment(3, 3), 4, inside = false, done = true, asking = at(0))
        outside.look(GapWatch.Moment(6, 6 + hour), 7, inside = true, done = true, asking = at(0))
        assertEquals(7L to 0L, outside.outside to outside.since)
    }

    @Test
    fun aGapThatComesAfterTheSetupReturnedIsSeen() {
        assertEquals("the old tunnel answered a while longer", 52L, watched(from = 90, until = 140, made = 10).first.outside)
        val none = watched(from = 5_000, until = 5_100, made = 10).first
        assertNull(none.since)
        assertEquals(0, none.outside)
        assertEquals(2L, none.blind)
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
        while (!watch.at(now, inside = now !in outside)) now++
        assertEquals(52, watch.outside)
        assertEquals(9L, watch.since)
    }

    @Test
    fun aSetupIsWatchedOnAThreadOfItsOwnAndAnEndedTunnelIsNoGap() {
        val inside = AtomicBoolean(true)
        val clock = AtomicLong()
        val said = java.util.concurrent.LinkedBlockingQueue<Triple<Why, Long, Long>>()
        val gaps = GapThread(inside::get, { at(clock.addAndGet(100)) }) { why, since, lasted -> said.put(Triple(why, since, lasted)) }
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
        val ended = GapThread({ looked.countDown(); back.get() }, { at(clock.addAndGet(100)) }) { why, since, lasted -> said.put(Triple(why, since, lasted)) }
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
            val gaps = GapThread({ true }, { at(clock.addAndGet(step)) }, { why, since, most -> said.put(Triple(why, since, most)) }) { _, _, _ -> error("none was seen") }
            gaps.begin(Why.SET_UP)
            gaps.asking()
            gaps.made()
            return said.poll(if (step < 10) 700 else 5_000, TimeUnit.MILLISECONDS)
        }
        val (why, since, most) = checkNotNull(watched(step = 100))
        assertTrue("since Android was asked, or the look after it: $since for $most", why == Why.SET_UP && since in 100L..500L && most in 200L..500L)
        assertNull(watched(step = 5))
        Stretches.unseen(Why.SET_UP, 9_000, 41)
        assertEquals(Stretch(Why.SET_UP, 9_000, null, most = 41), Stretches.told.value.stretches.first())
    }

    /** What a time without the VPN meant is said where there was one, and not of a setup alone in which none was seen: its own words say "if". */
    @Test
    fun whatItMeantIsNotSaidOfWhatMayNotHaveBeen() {
        val unseen = Stretch(Why.SET_UP, 9_000, null, most = 41)
        assertFalse(surelyWithout(Stretches.Told(listOf(unseen, unseen))))
        assertTrue(surelyWithout(Stretches.Told(listOf(unseen, Stretch(Why.LIST, 3_000, 70)))))
        assertTrue("one whose length nothing says was one", surelyWithout(Stretches.Told(listOf(Stretch(Why.ITSELF, null, null)))))
        assertTrue("those before it are not known", surelyWithout(Stretches.Told(listOf(unseen), dropped = 1)))
    }
}
