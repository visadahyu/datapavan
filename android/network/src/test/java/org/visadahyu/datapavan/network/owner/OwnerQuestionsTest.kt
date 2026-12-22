package org.visadahyu.datapavan.network.owner

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Companion.RETRY
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Companion.STEP
import org.visadahyu.datapavan.network.owner.OwnerQuestions.Kept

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

    /** What is kept is never below what was asked, at any moment a process could end, nor above it by more than a step. */
    @Test
    fun aProcessThatEndsLeavesTheCountNeverTooLow() {
        val memory = Memory()
        val questions = OwnerQuestions(memory)
        for (n in 1L..5 * STEP) {
            questions.asked()
            val kept = checkNotNull(memory.kept).upTo
            assertTrue("asked $n, kept $kept", kept in n..n + STEP)
        }
        assertTrue("${memory.writes.get()} writes", memory.writes.get() <= 6)
    }

    @Test
    fun theNextProcessGoesOnFromWhatWasKept() {
        val memory = Memory()
        OwnerQuestions(memory).ask(10)
        val next = OwnerQuestions(memory)
        assertEquals(10L.coerceAtLeast(1 + STEP), next.sinceStart())
        next.ask(2)
        assertEquals(1 + STEP + 2, next.sinceStart())
        assertEquals(2L, next.sinceProcess)
        // A process that asks nothing writes nothing, so that restarts alone never raise the count.
        val writes = memory.writes.get()
        repeat(5) { OwnerQuestions(memory).sinceStart() }
        assertEquals(writes, memory.writes.get())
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
        assertEquals(Kept(8, 1 + STEP), memory.kept)
    }

    /** When the count began, what another VPN app may have asked, and what the user was told live as long as the count. */
    @Test
    fun whatGoesWithTheCountIsKeptUntilTheNextBoot() {
        val memory = Memory()
        var now = 500L
        val first = OwnerQuestions(memory) { now }
        assertEquals(false, first.counted())
        assertNull(first.since())
        first.ask(1)
        now = 9_000
        first.mayHaveMissed()
        first.tell(OwnerQuestions.WARNED)
        val next = OwnerQuestions(memory) { now }
        assertEquals(true, next.counted())
        assertEquals(500L, next.since())
        assertTrue(next.unseen)
        assertEquals(OwnerQuestions.WARNED, next.told)
        next.tell(OwnerQuestions.NOTHING)
        assertEquals("told once is told", OwnerQuestions.WARNED, OwnerQuestions(memory).also { it.sinceStart() }.told)
        memory.boot = 8
        val after = OwnerQuestions(memory) { now }
        assertEquals(false, after.counted())
        assertTrue(!after.unseen && after.told == OwnerQuestions.NOTHING && after.since() == null)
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
        assertTrue("kept again once it can be", checkNotNull(memory.kept).upTo >= 504 + STEP)
        val unknown = OwnerQuestions(Memory(boot = -1))
        unknown.ask(1)
        assertNull("no boot count, no count since the start", unknown.sinceStart())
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
