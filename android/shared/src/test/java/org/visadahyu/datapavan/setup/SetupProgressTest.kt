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

    /** The two yeses on the sensors are off in every file that does not say so, one of before them among these, and the profile keeps neither. */
    @Test
    fun a_yes_on_the_sensors_is_never_taken_for_given() {
        for (text in listOf("seen=start\nsummary=on\n", "seen=start\nsummary=on\nsensors=\nevents=yes\n", "summary=on\nsensors=off\n")) {
            assertEquals(text, false to false, SetupProgress.decode(text.toByteArray()).let { it.sensors to it.events })
            assertFalse(text, SetupProgress.decode(text.toByteArray()).marks)
        }
        assertEquals(false to false, SetupProgress.NEW.let { it.sensors to it.events })
        for ((sensors, events) in listOf(true to false, false to true, true to true)) {
            val some = SetupProgress(setOf(SetupStep.START), SummaryChoice.ON, sensors = sensors, events = events)
            assertEquals(some, SetupProgress.decode(SetupProgress.encode(some)))
            assertEquals(SetupProgress(setOf(SetupStep.START), SummaryChoice.ON), some.underProfile())
        }
        val both = SetupProgress(setOf(SetupStep.START), SummaryChoice.ON, sensors = true, events = true)
        assertEquals("seen=start\nsummary=on\nsensors=on\nevents=on\n", SetupProgress.encode(both).toString(Charsets.US_ASCII))
        // The marks in the notice are a third yes, which neither of the two gives.
        val marks = both.copy(marks = true)
        assertEquals("seen=start\nsummary=on\nsensors=on\nevents=on\nmarks=on\n", SetupProgress.encode(marks).toString(Charsets.US_ASCII))
        assertEquals(marks, SetupProgress.decode(SetupProgress.encode(marks)))
        assertEquals(SetupProgress(setOf(SetupStep.START), SummaryChoice.ON), marks.underProfile())
    }

    /** A replay of "Set up again" round-trips apart from the steps passed, and a file without one has none. */
    @Test
    fun a_replay_is_kept_apart_from_the_steps_passed() {
        val replaying = SetupProgress(SetupStep.entries.toSet(), SummaryChoice.OFF, again = setOf(SetupStep.WHAT))
        assertEquals(replaying, SetupProgress.decode(SetupProgress.encode(replaying)))
        assertEquals(
            "seen=what,profile,retention,tool,start\nsummary=off\nagain=what\n",
            SetupProgress.encode(replaying).toString(Charsets.US_ASCII),
        )
        // A replay just begun has passed nothing in it, which is not the same as no replay.
        assertEquals(emptySet<SetupStep>(), SetupProgress.decode("seen=start\nsummary=off\nagain=\n".toByteArray()).again)
        assertEquals(null, SetupProgress.decode("seen=start\nsummary=off\n".toByteArray()).again)
        assertTrue("a replay is not an onboarding undone", replaying.done)
    }

    /**
     * Every wipe's share in the network part takes the start step back (N5; W9 parts 3 and 3b's review, E2), in the file
     * where it is there, and makes none where it is not: the steps before it and the summary's answer stay, a replay
     * ends, and no marker of the wipe is written.
     */
    @Test
    fun a_wipe_takes_the_start_step_back_and_makes_no_file() {
        val done = SetupProgress(SetupStep.entries.toSet(), SummaryChoice.ON, again = setOf(SetupStep.WHAT))
        assertEquals(SetupProgress(SetupStep.entries.toSet() - SetupStep.START, SummaryChoice.ON), done.wiped())
        assertFalse(done.wiped().done)
        val file = LockedFile(File(dir, Stores.SETUP.name), File(dir, Stores.SETUP_LOCK.name))
        Setup.wiped(file)
        assertFalse("a wipe made onboarding's file", File(dir, Stores.SETUP.name).exists())
        file.write(SetupProgress.encode(done))
        Setup.wiped(file)
        assertEquals("seen=what,profile,retention,tool\nsummary=on\n", File(dir, Stores.SETUP.name).readText())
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
