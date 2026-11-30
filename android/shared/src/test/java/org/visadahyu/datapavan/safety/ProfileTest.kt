package org.visadahyu.datapavan.safety

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0047's switch (W9, part 1, decision 1): its three answers, its file and its readings by edition. */
class ProfileTest {
    private val dir: File = Files.createTempDirectory("profile").toFile()

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun file() = LockedFile(File(dir, Stores.PROFILE.name), File(dir, Stores.PROFILE_LOCK.name))

    /** "Yes" and "I'm not sure" store the same value, so that the file cannot tell them apart; "No" stores off. */
    @Test
    fun the_three_answers_store_two_values_and_never_the_answer() {
        assertEquals(ProfileValue.ON, Profile.valueOf(ProfileAnswer.YES))
        assertEquals(ProfileValue.ON, Profile.valueOf(ProfileAnswer.UNSURE))
        assertEquals(ProfileValue.OFF, Profile.valueOf(ProfileAnswer.NO))
        val written = ProfileAnswer.entries.map { answer ->
            file().write(Profile.encode(Profile.valueOf(answer)))
            File(dir, Stores.PROFILE.name).readBytes().toString(Charsets.US_ASCII)
        }
        assertEquals(listOf("on", "off", "on"), written.let { listOf(it[0], it[1], it[2]) })
        for (bytes in written) {
            for (word in listOf("yes", "unsure", "sure", "no ")) assertFalse("the file holds $word", word in bytes.lowercase())
        }
        assertEquals(written[0], written[2])
    }

    /** Unasked, Advanced reads the switch as on, the safer error, and Basic as off until its own question asks. */
    @Test
    fun unasked_is_on_in_advanced_and_off_in_basic() {
        assertTrue(Profile.effective(ProfileValue.UNASKED, advanced = true))
        assertFalse(Profile.effective(ProfileValue.UNASKED, advanced = false))
        for (advanced in listOf(true, false)) {
            assertTrue(Profile.effective(ProfileValue.ON, advanced))
            assertFalse(Profile.effective(ProfileValue.OFF, advanced))
        }
        // No file, an empty one or one of another build's words: unasked.
        assertEquals(ProfileValue.UNASKED, Profile.decode(null))
        assertEquals(ProfileValue.UNASKED, Profile.decode(ByteArray(0)))
        assertEquals(ProfileValue.UNASKED, Profile.decode("maybe".toByteArray()))
        assertEquals(ProfileValue.ON, Profile.decode("on\n".toByteArray()))
    }

    /** The file is read from the disk at each read: a write by another store object (another process) shows at once. */
    @Test
    fun every_read_comes_from_the_disk() {
        val one = file()
        val two = file()
        one.write(Profile.encode(ProfileValue.ON))
        assertEquals(ProfileValue.ON, Profile.decode(two.read()))
        two.write(Profile.encode(ProfileValue.OFF))
        assertEquals(ProfileValue.OFF, Profile.decode(one.read()))
    }

    /**
     * Two writers at once, each writing whole: every read sees one value or the other, never a mixed or an empty file,
     * and the last write stands. In one JVM the lock is the process's mutex and the FileLock together.
     */
    @Test
    fun two_writers_never_leave_a_mixed_file() {
        val pool = Executors.newFixedThreadPool(3)
        val start = CountDownLatch(1)
        val seen = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val writers = listOf(ProfileValue.ON, ProfileValue.OFF).map { value ->
            pool.submit {
                start.await()
                repeat(200) { file().write(Profile.encode(value)) }
            }
        }
        val reader = pool.submit {
            start.await()
            repeat(400) { file().read()?.let { seen += it.toString(Charsets.US_ASCII) } }
        }
        start.countDown()
        writers.forEach { it.get(30, TimeUnit.SECONDS) }
        reader.get(30, TimeUnit.SECONDS)
        pool.shutdown()
        assertTrue("a read saw ${seen.filter { it != "on" && it != "off" }}", seen.all { it == "on" || it == "off" })
        assertTrue(Profile.decode(file().read()) in setOf(ProfileValue.ON, ProfileValue.OFF))
        assertFalse("no new file is left beside it", File(dir, Stores.PROFILE.name + ".new").exists())
    }

    /** An update reads and writes under one lock: a counter kept in the file loses no increment. */
    @Test
    fun an_update_is_one_step() {
        val counter = LockedFile(File(dir, "counter"), File(dir, "counter.lock"))
        val pool = Executors.newFixedThreadPool(4)
        val jobs = (1..4).map { pool.submit { repeat(50) { counter.update { bytes -> ((bytes?.toString(Charsets.US_ASCII)?.toInt() ?: 0) + 1).toString().toByteArray() } } } }
        jobs.forEach { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals("200", counter.read()?.toString(Charsets.US_ASCII))
    }

    /**
     * W9, part 3: an answer that turns the switch on asks first, naming what goes, where the switch was off, or where it
     * was never asked and the phone keeps a journal, a review or a scan (0.1.x); never on a phone that keeps nothing,
     * nor once it is on.
     */
    @Test
    fun turning_it_on_asks_first_only_where_something_would_go() {
        assertTrue(confirmsDeletion(ProfileValue.OFF, keeps = false))
        assertTrue(confirmsDeletion(ProfileValue.UNASKED, keeps = true))
        assertFalse(confirmsDeletion(ProfileValue.UNASKED, keeps = false))
        assertFalse(confirmsDeletion(ProfileValue.ON, keeps = true))
    }
}
