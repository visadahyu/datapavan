package org.visadahyu.datapavan.network.owner

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Companion.FIRST
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Companion.RETRY
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Companion.STEP
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Kept
import org.visadahyu.datapavan.network.owner.OwnerStages.DAY_MS

/** The count of the questions put to Android since its system process started ([OwnerQuestions]). */
class OwnerQuestionsTest {
    private class Memory(override var boot: Int = 7, override var opened: Boolean = true) : OwnerQuestions.Store {
        var kept: Kept? = null
        val writes = AtomicInteger()
        override fun read(): Kept? = kept
        override fun write(kept: Kept) {
            this.kept = kept
            writes.incrementAndGet()
        }
    }

    private fun OwnerQuestions.ask(times: Int) = repeat(times) { asked() }

    @Test
    fun eachQuestionCountsOnce() {
        val questions = OwnerQuestions(Memory())
        assertEquals(0L, questions.sinceStart())
        questions.ask(3)
        assertEquals(3L, questions.sinceStart())
        assertEquals(3L, questions.sinceProcess)
    }

    /** An answer counts, one that names nobody too; a question Android refused opened nothing and counts for nothing. */
    @Test
    fun whatAndroidAnsweredCountsAndWhatItRefusedDoesNot() {
        val questions = OwnerQuestions(Memory())
        assertEquals(10_123, Owners.counted(questions) { 10_123 })
        assertEquals(-1, Owners.counted(questions) { -1 })
        assertThrows(SecurityException::class.java) { Owners.counted(questions) { throw SecurityException("not the VPN") } }
        assertEquals(2L, questions.sinceStart())
        assertEquals("a release build asks and counts nothing", 5, Owners.counted(null) { 5 })
    }

    /**
     * What is kept is never below what was asked, at any moment a process could end, nor above it by more than it asked itself,
     * [FIRST] at first and [STEP] at most.
     */
    @Test
    fun aProcessThatEndsLeavesTheCountNeverTooLow() {
        val memory = Memory()
        val questions = OwnerQuestions(memory)
        for (n in 1L..5 * STEP) {
            questions.asked()
            val kept = checkNotNull(memory.kept).upTo
            assertTrue("asked $n, kept $kept", kept in n..n + n.coerceIn(FIRST, STEP))
        }
        assertTrue("${memory.writes.get()} writes", memory.writes.get() <= 12)
    }

    /** Many short processes do not add up to a stop (the review's minor: 24 of them with 24 questions passed 24,000). */
    @Test
    fun manyShortProcessesAddUpToLittle() {
        val memory = Memory()
        repeat(24) { OwnerQuestions(memory).ask(24) }
        val count = checkNotNull(OwnerQuestions(memory).sinceStart())
        assertTrue("576 were asked, $count are kept", count in 576..576 + 24 * FIRST)
    }

    /** A tunnel that stops as it should leaves the count itself, and what is asked after it, by one that starts again, counts on. */
    @Test
    fun aStoppedTunnelLeavesTheCountItself() {
        val memory = Memory()
        val questions = OwnerQuestions(memory)
        questions.ask(500)
        questions.end()
        assertEquals(500L, checkNotNull(memory.kept).upTo)
        assertEquals(500L, OwnerQuestions(memory).sinceStart())
        questions.asked()
        assertTrue("kept at once", checkNotNull(memory.kept).upTo >= 501)
        assertEquals(501L, questions.sinceStart())
    }

    @Test
    fun theNextProcessGoesOnFromWhatWasKept() {
        val memory = Memory()
        OwnerQuestions(memory).ask(10)
        val next = OwnerQuestions(memory)
        assertEquals(1 + FIRST, next.sinceStart())
        next.ask(2)
        assertEquals(1 + FIRST + 2, next.sinceStart())
        assertEquals(2L, next.sinceProcess)
        // A process that asks nothing leaves the count as it is, however often it starts.
        val kept = checkNotNull(memory.kept).upTo
        repeat(5) { OwnerQuestions(memory).run { begin(others = false, alwaysOn = false, installedMs = DAY_MS); end() } }
        assertEquals(kept, checkNotNull(memory.kept).upTo)
    }

    /** Android's system process started again: its descriptors are gone, and so is the count. */
    @Test
    fun anotherBootStartsAnew() {
        val memory = Memory()
        OwnerQuestions(memory).ask(10)
        memory.boot = 8
        val next = OwnerQuestions(memory)
        assertEquals(0L, next.sinceStart())
        next.ask(1)
        assertEquals(8 to 1 + FIRST, memory.kept?.run { boot to upTo })
    }

    /** The phone of the tests below: its clock, when it started by the wall clock, and what a process finds at its start. */
    private inner class Phone {
        val memory = Memory()
        var now = 0L
        var startedAt = 1_000_000_000L
        private var process: OwnerQuestions? = null

        fun start(others: Boolean = false, alwaysOn: Boolean = false, installedMs: Long = 100 * DAY_MS, fresh: Boolean = true): OwnerQuestions {
            val q = process?.takeUnless { fresh } ?: OwnerQuestions(memory, { now }, { startedAt + now })
            process = q
            q.begin(others, alwaysOn, installedMs)
            return q
        }
    }

    /**
     * Nothing is known of this boot: an earlier version asked uncounted before an update, or what was kept went with the app's
     * data. The time since the phone's start is reckoned with, whether another VPN app is there or not; where none is, not the
     * time before this app was installed (the review's major 6).
     */
    @Test
    fun aCountThatWasNotKeptIsSaidToBeMissed() {
        for (others in listOf(false, true)) {
            val phone = Phone().apply { now = 3 * DAY_MS }
            assertEquals("others $others", 3 * DAY_MS, phone.start(others).missedMs)
            phone.memory.kept = null
            val fresh = phone.start(others, installedMs = 60_000)
            assertEquals("installed a minute ago, others $others", if (others) 3 * DAY_MS else 60_000L, fresh.missedMs)
            assertEquals("kept with the count", fresh.missedMs, phone.start().missedMs)
        }
        val unknown = OwnerQuestions(Memory(boot = -1), { DAY_MS })
        unknown.begin(others = false, alwaysOn = true, installedMs = 9 * DAY_MS)
        assertEquals("a phone that gives no boot count: at each start", DAY_MS, unknown.missedMs)
    }

    /**
     * The user stops Datapavan, runs another VPN app and starts again (the review's major 6), in the same process or another:
     * the time between is reckoned with, but not where no other VPN app is there; nor the time it counted itself.
     */
    @Test
    fun thePauseBetweenTwoRunsIsReckonedWith() {
        for (fresh in listOf(false, true)) for (others in listOf(false, true)) {
            val phone = Phone()
            val first = phone.start()
            first.ask(40)
            phone.now = DAY_MS
            first.end()
            phone.now = 3 * DAY_MS
            val next = phone.start(others, fresh = fresh)
            assertEquals("fresh $fresh others $others", if (others) 2 * DAY_MS else 0L, next.missedMs)
            assertEquals(40L, next.sinceStart())
            phone.now = 4 * DAY_MS
            assertEquals("one day before and one after, the pause left out", 2 * DAY_MS, next.countedMs())
        }
    }

    /**
     * A process that ended without a word wrote ahead: the time those questions take at the phone's own rate is not missed
     * again, and what is longer is.
     */
    @Test
    fun aProcessThatDiedIsNotTakenTwice() {
        val phone = Phone()
        val first = phone.start(others = true)
        // 1,440 a day from the start on: one a minute.
        repeat(2 * 1_440) {
            phone.now += 60_000
            first.asked()
        }
        val kept = checkNotNull(phone.memory.kept)
        val ahead = kept.upTo - 2 * 1_440
        assertTrue("$ahead ahead", ahead > 60)
        phone.now += 60 * 60_000
        assertEquals("an hour, within what was written ahead", 0L, phone.start(others = true).missedMs)
        phone.memory.kept = kept
        phone.now += 2 * DAY_MS
        val missed = phone.start(others = true).missedMs
        val expected = 2 * DAY_MS + (60 - ahead) * 60_000
        assertTrue("$missed for about $expected", missed in expected - 2 * 60 * 60_000..expected + 2 * 60 * 60_000)
    }

    /**
     * Android's system process starts again without the phone, whose clock runs on: only the time since the last count can be
     * missed, not the days before it (the review's minor); a start of the phone's own is another, and one of Android's
     * always-on VPN had nobody before it.
     */
    @Test
    fun androidsOwnRestartIsNotThePhones() {
        val phone = Phone()
        val first = phone.start(others = true)
        first.ask(1)
        phone.now = 9 * DAY_MS
        first.end()
        phone.memory.boot = 8
        phone.now += 60_000
        val after = phone.start(others = true)
        assertEquals(60_000L, after.missedMs)
        assertEquals("its descriptors came back", 0L, after.sinceStart())

        val kept = phone.memory.kept
        phone.memory.boot = 9
        phone.startedAt += 20 * DAY_MS
        phone.now = 8 * 60 * 60_000
        assertEquals("eight hours after the phone's own start", phone.now, phone.start(others = true).missedMs)
        phone.memory.kept = kept
        assertEquals("nobody but Datapavan was there", 0L, phone.start(others = false).missedMs)
        phone.memory.kept = kept
        assertEquals("Android started it itself", 0L, phone.start(others = true, alwaysOn = true).missedMs)
    }

    /** The phone's own rate is read once, from the first whole day of one run, by the flows met, whatever is left unasked. */
    @Test
    fun theOwnRateIsReadFromAWholeDay() {
        val phone = Phone()
        val q = phone.start()
        repeat(3_000) { q.met() }
        q.ask(10)
        phone.now = DAY_MS - 1
        q.settle()
        assertEquals(0L, q.perDay)
        phone.now = DAY_MS
        q.settle()
        assertEquals("met, not asked", 3_000L, q.perDay)
        phone.now = 9 * DAY_MS
        q.settle()
        assertEquals("once", 3_000L, q.perDay)
        assertEquals("kept", 3_000L, phone.start().perDay)
    }

    /** When the count began and what the user was told live as long as the count. */
    @Test
    fun whatGoesWithTheCountIsKeptUntilTheNextBoot() {
        val phone = Phone().apply { now = 500 }
        val first = phone.start()
        assertNull(first.countedMs())
        first.ask(1)
        phone.now = 9_000
        first.tell(OwnerQuestions.WARNED)
        val next = phone.start()
        assertEquals(8_500L, next.countedMs())
        assertEquals(OwnerQuestions.WARNED, next.told)
        next.tell(OwnerQuestions.NOTHING)
        assertEquals("told once is told", OwnerQuestions.WARNED, phone.start().told)
        phone.memory.boot = 8
        val after = phone.start()
        assertTrue(after.told == OwnerQuestions.NOTHING && after.countedMs() == null && after.missedMs == 0L)
    }

    /**
     * After ADR 0047's wipe nothing of the count is written (the review's major 7): neither while the frozen tunnel runs on,
     * whose count is cached, nor when it stops and the store takes writes again.
     */
    @Test
    fun aWipedCountIsNeverWrittenAgain() {
        val memory = Memory()
        val questions = OwnerQuestions(memory)
        questions.ask(500)
        // The wipe: the frozen copy closes the store to the count, and what was kept goes.
        memory.opened = false
        memory.kept = null
        questions.ask(3_000)
        questions.tell(OwnerQuestions.WARNED)
        assertNull(memory.kept)
        assertEquals("it still counts", 3_500L, questions.sinceStart())
        questions.forget()
        memory.opened = true
        questions.ask(3_000)
        questions.tell(OwnerQuestions.STOPPED)
        questions.end()
        assertNull(memory.kept)
    }

    /** While the store cannot be read, what earlier processes asked is not known, and is not said to be nothing. */
    @Test
    fun aClosedStoreIsNotTakenForAnEmptyOne() {
        val memory = Memory().apply { kept = Kept(7, 500) }
        memory.opened = false
        val questions = OwnerQuestions(memory)
        questions.ask(4)
        assertNull(questions.sinceStart())
        assertEquals("nothing is written over what it holds", Kept(7, 500), memory.kept)
        memory.opened = true
        assertEquals(504L, questions.sinceStart())
        questions.ask(RETRY.toInt())
        assertTrue("kept again once it can be", checkNotNull(memory.kept).upTo >= 504 + RETRY)
        val unknown = Memory(boot = -1)
        OwnerQuestions(unknown).ask(1)
        assertNull("no boot count, nothing to know the count again by", unknown.kept)
    }

    @Test
    fun questionsFromManyThreadsAreAllCounted() {
        val memory = Memory()
        val questions = OwnerQuestions(memory)
        val threads = List(8) { Thread { questions.ask(5_000) } }
        threads.forEach(Thread::start)
        threads.forEach(Thread::join)
        assertEquals(40_000L, questions.sinceStart())
        assertTrue(checkNotNull(memory.kept).upTo in 40_000L..40_000 + STEP)
    }

    /** Every question goes through [Owners.uid], or it would not be counted: the source names the call nowhere else. */
    @Test
    fun androidIsAskedInOnePlaceOnly() {
        val asking = listOf("src/main", "src/debug", "src/release").map(::File).filter(File::isDirectory)
            .flatMap { it.walkTopDown().filter { file -> file.extension == "kt" }.toList() }
            .filter { file -> file.readLines().any { CALL.containsMatchIn(it) } }
            .map { it.name }
        assertEquals(listOf("Owners.kt"), asking)
    }

    private companion object {
        val CALL = Regex("^[^*/]*\\.getConnectionOwnerUid\\(")
    }
}
