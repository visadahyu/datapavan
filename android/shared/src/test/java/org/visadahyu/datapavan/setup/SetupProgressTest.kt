package org.visadahyu.datapavan.setup

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.safety.LockedFile
import org.visadahyu.datapavan.safety.Stores

/** Advanced's onboarding's file (W9, part 2): what it holds, and that it is read whole from the disk. */
class SetupProgressTest {
    private val dir: File = Files.createTempDirectory("setup").toFile()

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    @Test
    fun no_file_is_a_new_onboarding_and_the_file_round_trips() {
        assertEquals(SetupProgress.NEW, SetupProgress.decode(null))
        assertEquals(SetupProgress.NEW, SetupProgress.decode("garbage\n".toByteArray()))
        assertFalse(SetupProgress.NEW.done)
        val some = SetupProgress(setOf(SetupStep.WHAT, SetupStep.PROFILE), SummaryChoice.ON)
        assertEquals(some, SetupProgress.decode(SetupProgress.encode(some)))
        assertEquals("seen=what,profile\nsummary=on\n", SetupProgress.encode(some).toString(Charsets.US_ASCII))
        // A word another build does not know is not a step passed.
        assertEquals(setOf(SetupStep.WHAT), SetupProgress.decode("seen=what,later\nsummary=maybe\n".toByteArray()).seen)
        assertEquals(SummaryChoice.UNASKED, SetupProgress.decode("seen=what\nsummary=maybe\n".toByteArray()).summary)
    }

    /** Onboarding is done once its last step, the start, is passed, and only then. */
    @Test
    fun done_is_the_start_passed() {
        assertFalse(SetupProgress(SetupStep.entries.toSet() - SetupStep.START, SummaryChoice.OFF).done)
        assertTrue(SetupProgress(setOf(SetupStep.START), SummaryChoice.UNASKED).done)
    }

    /** The file holds the steps and the summary's answer only: no app, no time, no answer to the profile's question. */
    @Test
    fun the_file_holds_nothing_about_the_user_or_the_apps() {
        val file = LockedFile(File(dir, Stores.SETUP.name), File(dir, Stores.SETUP_LOCK.name))
        file.write(SetupProgress.encode(SetupProgress(SetupStep.entries.toSet(), SummaryChoice.OFF)))
        val text = File(dir, Stores.SETUP.name).readText()
        assertEquals(listOf("seen", "summary"), text.lines().filter { it.isNotBlank() }.map { it.substringBefore('=') })
        for (word in listOf("yes", "unsure", "no,", "uid", "package")) assertFalse("the file holds $word", word in text)
        // The profile keeps it; the full wipe deletes it, since ADR 0047 decision 7 keeps only the switch, the appearance,
        // the language, the data packs, the code and the pin. Onboarding then runs again, behind the code the wipe keeps.
        assertEquals(Stores.Fate.WIPED, Stores.SETUP.fate)
        assertEquals(Stores.Fate.WIPED, Stores.SETUP_LOCK.fate)
        for (lock in listOf(false, true)) {
            assertFalse(Stores.kept(Stores.Place.NO_BACKUP, Stores.SETUP.name, keepLock = lock, keepPin = lock, lab = false))
            assertFalse(Stores.kept(Stores.Place.NO_BACKUP, Stores.SETUP_LOCK.name, keepLock = lock, keepPin = lock, lab = false))
        }
    }
}
