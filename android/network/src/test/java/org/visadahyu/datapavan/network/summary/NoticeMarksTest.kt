package org.visadahyu.datapavan.network.summary

import java.io.File
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.visadahyu.datapavan.network.SealedFile
import org.visadahyu.datapavan.network.activity.AtOnce
import org.visadahyu.datapavan.network.activity.Baseline
import org.visadahyu.datapavan.network.activity.MadeUpKey
import org.visadahyu.datapavan.network.log.LogClock
import org.visadahyu.datapavan.network.summary.NoticeMarks.Day
import org.visadahyu.datapavan.network.summary.NoticeMarks.Look
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.Wrap

/** The marks in the opt-in notice: when they are looked for, that each is told once, and what is kept for the bound (ADR 0046, decision 4). */
class NoticeMarksTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val key = MadeUpKey()
    private val path get() = File(folder.root, "notice-days")
    private val file get() = SealedFile(path, key, Wrap.Part.NOTICE_DAYS, TunnelStore.Disk { file, bytes -> file.writeBytes(bytes).also { writes++ } })
    private var writes = 0
    private var elapsed = 0L
    private var yes = true
    private var today = 100L
    private val clock = object : LogClock {
        override fun now() = today * DAY + 12 * 3_600_000
        override fun zone(): ZoneId = ZoneOffset.UTC
    }
    private val removed = HashSet<Int>()
    private val asked = ArrayList<Long>()
    private var look: Look = Look.None
    private lateinit var marks: NoticeMarks

    private fun process() {
        marks = NoticeMarks(file, { after -> look.also { asked += after } }, { yes }, { elapsed }, clock, { it in removed }, AtOnce())
    }

    /** A log on [today], after [before] days that count, whose days after the last look have the marks [on]. */
    private fun log(today: Long, before: Int = 30, vararg on: Pair<Long, Set<Int>>) {
        this.today = today
        val first = (kept()?.until?.plus(1) ?: (today - 1)).coerceAtLeast(today - 28)
        look = Look.Days(today, (first..today).map { Day(it, true, on.toMap()[it].orEmpty()) }, yesterday = true, before = before)
    }

    private fun kept(): NoticeDays? = (file.read() as? Opened.Plain)?.let { NoticeDays.parse(it.bytes) }

    /** An unlock an hour after the last: whether there is more to look at. */
    private fun unlock(): Boolean? {
        elapsed += NoticeMarks.EVERY_MS
        var more: Boolean? = null
        marks.unlocked { more = it }
        return more
    }

    /** Without the yes nothing is looked at and nothing kept. */
    @Test
    fun nothingWithoutTheYes() {
        process()
        yes = false
        log(100, on = arrayOf(100L to setOf(1)))
        assertEquals(null, unlock())
        assertEquals(listOf(0, 0, false, 0), listOf(marks.new, asked.size, path.exists(), key.made))
    }

    /** With the log: today's marks and yesterday's, each app and day once, also after the process ended; and no older one, which "Now" does not show. */
    @Test
    fun eachMarkIsToldOnce() {
        process()
        log(100, on = arrayOf(99L to setOf(1), 100L to setOf(1, 2)))
        assertEquals(true to 3, unlock() to marks.new)
        assertEquals("nothing more", false to 3, unlock() to marks.new)
        log(100, on = arrayOf(100L to setOf(1, 2, 3)))
        assertEquals(true to 4, unlock() to marks.new)
        marks.looked()
        assertEquals(false to 0, unlock() to marks.new)
        process()
        assertEquals("told by the process before", false to 0, unlock() to marks.new)
        // Late yesterday, after the last look, and another that was told then.
        log(101, on = arrayOf(100L to setOf(3, 4)))
        assertEquals(true to 1, unlock() to marks.new)
        // Two days with no unlock: the marks of the first are the bound's alone, and what waited is of a day that "Now" shows no more.
        log(104, on = arrayOf(102L to setOf(5), 103L to setOf(6)))
        assertEquals(1, unlock().let { marks.new })
        assertEquals(setOf(1, 2, 3, 4, 5, 6), kept()?.marked?.keys)
    }

    /** The days that count are added up from the log's own over the looks, since it holds no 30 besides today; and what is asked for is what comes after the last. */
    @Test
    fun theDaysAreLearnedFromTheLog() {
        process()
        log(100, before = 28, on = arrayOf(99L to setOf(1), 100L to setOf(1)))
        unlock()
        assertEquals("29 with yesterday", Triple(0, 29, 99L), Triple(marks.new, kept()?.learned, kept()?.until))
        log(101, before = 29, on = arrayOf(101L to setOf(2)))
        assertEquals(true to 30, unlock() to kept()?.learned)
        log(102, before = 29, on = arrayOf(102L to setOf(3)))
        assertEquals(true to 30, unlock() to kept()?.learned)
        assertEquals(listOf(Long.MIN_VALUE, 99L, 100L), asked)
        today = 103
        val counts = Look.Days(103, listOf(Day(102, false, emptySet()), Day(103, true, emptySet())), yesterday = true, before = 0)
        file.delete()
        look = counts.copy(before = 7)
        unlock()
        assertEquals("a day that does not count", 7, kept()?.learned)
    }

    /** With the baseline today's marks alone are told, after as many days as it learned; the days that ended are the bound's, by its own writing or by a look, and once. */
    @Test
    fun theBaselineTellsTodayAlone() {
        process()
        fun baseline(today: Long, learned: Int, marked: Set<Int>, vararg ended: Pair<Long, Set<Int>>) {
            this.today = today
            look = Look.Days(today, ended.map { Day(it.first, true, it.second, learned - 1) } + Day(today, true, marked, learned), yesterday = false, before = 0)
        }
        baseline(100, 29, setOf(1))
        assertEquals(false to 0, unlock() to marks.new)
        baseline(101, 30, setOf(1), 100L to setOf(1, 2))
        assertEquals(true to 1, unlock() to marks.new)
        assertEquals(mapOf(1 to listOf(100L, 101L), 2 to listOf(100L)), kept()?.marked)
        val day = Baseline.begin(101, List(Baseline.KINDS) { 0 }).copy(before = Baseline.Stretch(60, 30, emptyMap()))
        today = 102
        marks.ended(day, setOf(1, 3))
        marks.ended(day, setOf(4))
        assertEquals(listOf(101L), kept()?.marked?.get(3))
        assertEquals("told as it ended the first time", null, kept()?.marked?.get(4))
        assertEquals("the day that ended is told by nobody", 1, marks.new)
        baseline(102, 31, emptySet())
        assertEquals("yesterday's is not shown any more", 0, unlock().let { marks.new })
        baseline(103, 33, emptySet(), 102L to setOf(7))
        assertEquals("nor one of a day that ended since", false to 0, unlock() to marks.new)
    }

    /** The days are looked at once an hour at most, and again at once after what was there went. */
    @Test
    fun theDaysAreLookedAtOnceAnHour() {
        process()
        log(100)
        unlock()
        elapsed += NoticeMarks.EVERY_MS - 1
        marks.unlocked { error("looked") }
        elapsed++
        marks.unlocked { }
        assertEquals(2, asked.size)
        marks.forget()
        marks.unlocked { }
        assertEquals(3, asked.size)
    }

    /** Where the history or the file cannot be opened now, nothing is told and nothing changes; a file that never opens again begins anew. */
    @Test
    fun whatCannotBeOpenedChangesNothing() {
        process()
        log(100, on = arrayOf(99L to setOf(1)))
        unlock()
        marks.looked()
        val before = path.readBytes()
        look = Look.Closed
        assertEquals(false, unlock())
        key.locked = true
        look = Look.Days(100, listOf(Day(100, true, setOf(1, 2, 3))), yesterday = true, before = 30)
        assertEquals(false to 0, unlock() to marks.new)
        assertTrue(before.contentEquals(path.readBytes()))
        key.locked = false
        path.writeBytes(byteArrayOf(9, 9, 9))
        assertEquals(true to 3, unlock() to marks.new)
        assertEquals(setOf(1, 2, 3), kept()?.marked?.keys)
    }

    /** With no history of the days nothing is kept; and all of it goes with the yes, the history, the profile and a wipe, what a look under way brings too. */
    @Test
    fun itGoesWithWhatItIsOf() {
        process()
        log(100, on = arrayOf(100L to setOf(1)))
        unlock()
        assertTrue(path.exists())
        look = Look.None
        assertEquals(listOf(false, 0, false, false), listOf(unlock(), marks.new, path.exists(), key.there))
        log(100, on = arrayOf(100L to setOf(1)))
        unlock()
        marks.forget()
        assertEquals(listOf(0, false, false), listOf(marks.new, path.exists(), key.there))
        // A wipe while the days are read.
        val days = look
        marks = NoticeMarks(file, { marks.forget(); days }, { yes }, { elapsed }, clock, { false }, AtOnce())
        assertEquals(false, unlock())
        assertEquals(0 to false, marks.new to path.exists())
        // The live view's clear takes what waits, and not the bound.
        process()
        unlock()
        marks.clear()
        assertEquals(0 to true, marks.new to path.exists())
    }

    /** An app's days go with the app. */
    @Test
    fun anAppsDaysGoWithIt() {
        process()
        log(100, on = arrayOf(99L to setOf(1, 2)))
        unlock()
        removed += 1
        unlock()
        assertEquals(setOf(2), kept()?.marked?.keys)
    }

    /**
     * The review's major 4: "for 28 days" holds while the VPN does not run too, when no look comes. Each day goes once the bounds look at it no
     * more, and the file and its key with the last; on a locked phone, which opens nothing, the file goes whole by when it was last written.
     */
    @Test
    fun theDaysGrowOldWithNoLook() {
        fun marked() = kept()?.marked
        fun begin() {
            process()
            marks.forget()
            log(100, on = arrayOf(99L to setOf(1), 100L to setOf(2)))
            unlock()
            path.setLastModified(clock.now())
        }
        fun expired(on: Long): Map<Int, List<Long>>? {
            var done = 0
            today = on
            marks.expire { done++ }
            assertEquals("the job is told once", 1, done)
            return marked()
        }
        begin()
        process()
        val before = path.readBytes()
        val times = writes
        assertEquals(mapOf(1 to listOf(99L), 2 to listOf(100L)), expired(127))
        assertTrue("nothing to write", before.contentEquals(path.readBytes()))
        val written = path.lastModified()
        assertEquals(100L to 0, clock.dayOf(written) to writes - times)
        assertEquals(mapOf(2 to listOf(100L)), expired(128))
        assertEquals(1, writes - times)
        assertEquals("a locked phone goes by the days, not by when the older ones went", written, path.lastModified())
        assertEquals(null, expired(129))
        assertEquals(false to false, path.exists() to key.there)
        assertEquals("none there", null, expired(400))
        // Locked.
        begin()
        key.locked = true
        expired(128)
        assertTrue(path.exists())
        expired(129)
        assertEquals(false to false, path.exists() to key.there)
        key.locked = false
        // One that never opens again, and one of a clock that was ahead.
        begin()
        path.writeBytes(byteArrayOf(9, 9, 9))
        expired(100)
        assertFalse(path.exists())
        begin()
        expired(98)
        assertFalse(path.exists())
        // A wipe while it is written.
        begin()
        val wiping = SealedFile(path, key, Wrap.Part.NOTICE_DAYS, TunnelStore.Disk { file, bytes -> marks.forget(); file.writeBytes(bytes) })
        marks = NoticeMarks(wiping, { look }, { yes }, { elapsed }, clock, { false }, AtOnce())
        expired(128)
        assertEquals(false to false, path.exists() to key.there)
    }

    /** The review's minor 5: a clock that was a year ahead for one look does not silence the notice until then; a second look on one day, and a clock back by a day as on a journey, begin nothing anew. */
    @Test
    fun aClockThatWasAheadSilencesNothing() {
        process()
        log(466)
        unlock()
        assertEquals(465L, kept()?.until)
        log(102, on = arrayOf(102L to setOf(1)))
        today = 102
        look = Look.Days(102, listOf(Day(101, true, setOf(3)), Day(102, true, setOf(1))), yesterday = true, before = 30)
        assertEquals(true to 2, unlock() to marks.new)
        assertEquals(listOf(Long.MIN_VALUE, Long.MIN_VALUE), asked)
        assertEquals(101L, kept()?.until)
        assertEquals(false, unlock())
        today = 101
        look = Look.Days(101, listOf(Day(101, true, setOf(3))), yesterday = true, before = 30)
        assertEquals(false, unlock())
        assertEquals("what it knows stays", setOf(1, 3), kept()?.marked?.keys)
        assertEquals(101L, asked.last())
    }

    /** The review's minor 6: a day's end that waited while all went brings nothing back. */
    @Test
    fun aDaysEndAfterAWipeBringsNothingBack() {
        val waiting = ArrayList<Runnable>()
        val later = object : java.util.concurrent.AbstractExecutorService() {
            override fun execute(command: Runnable) { waiting += command }
            override fun shutdown() = Unit
            override fun shutdownNow(): List<Runnable> = emptyList()
            override fun isShutdown() = false
            override fun isTerminated() = false
            override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
        }
        marks = NoticeMarks(file, { look }, { yes }, { elapsed }, clock, { false }, later)
        val day = Baseline.begin(100, List(Baseline.KINDS) { 0 })
        marks.ended(day, setOf(1))
        marks.forget()
        waiting.forEach(Runnable::run)
        assertEquals(false to false, path.exists() to key.there)
        waiting.clear()
        marks.ended(day, setOf(1))
        waiting.forEach(Runnable::run)
        assertEquals(setOf(1), kept()?.marked?.keys)
    }

    /** The review's minor 8: the yes is taken only where this phone keeps what the bound needs, and the asking leaves nothing. */
    @Test
    fun aPhoneThatCannotKeepTheDaysSaysSo() {
        process()
        fun keeps(): Boolean? {
            var said: Boolean? = null
            marks.keeps { said = it }
            return said
        }
        assertEquals(listOf(true, false, false), listOf(keeps(), path.exists(), key.there))
        key.refuses = true
        assertEquals(listOf(false, false), listOf(keeps(), path.exists()))
        key.refuses = false
        key.locked = true
        assertEquals(listOf(false, false, false), listOf(keeps(), path.exists(), key.there))
        key.locked = false
        log(100, on = arrayOf(100L to setOf(1)))
        unlock()
        assertEquals("on already", true to setOf(1), keeps() to kept()?.marked?.keys)
    }

    /** Whether the notice stopped, for the page of its switch: by the days before today, and not where the file does not open. */
    @Test
    fun thePageIsToldThatItStopped() {
        process()
        assertFalse(marks.stopped(100))
        for (day in 101L..105) {
            log(day, on = arrayOf(day to setOf(day.toInt())))
            assertEquals(true, unlock())
        }
        assertEquals("the days before it", listOf(false, true), listOf(105L, 106L).map(marks::stopped))
        log(106, on = arrayOf(106L to setOf(106)))
        assertEquals("it stopped", false, unlock())
        assertEquals("what came on it counts for how long", listOf(true, false), listOf(130L, 131L).map(marks::stopped))
        key.locked = true
        assertFalse(marks.stopped(106))
    }

    /** The one place where the notice's number is made: each input only by its yes, and neither takes anything from the other. */
    @Test
    fun theNumberIsBothInputsEachByItsYes() {
        assertEquals(listOf(0, 3, 2, 5), listOf(EventsNotice.number(null, null), EventsNotice.number(3, null), EventsNotice.number(null, 2), EventsNotice.number(3, 2)))
        assertEquals("the marks stopped", 3, EventsNotice.number(3, 0))
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
    }
}
