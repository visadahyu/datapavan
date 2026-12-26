package org.visadahyu.datapavan.record

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.visadahyu.datapavan.record.RecordChoice.Answer
import org.visadahyu.datapavan.record.RecordChoice.State
import org.visadahyu.datapavan.safety.LockedFile

/** The yes in the app and the mode's states (ADR 0060, decision 4). */
class RecordChoiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val disk by lazy { File(folder.root, "record") }
    private val file by lazy { LockedFile(disk, File(folder.root, "record.lock")) }
    private val stored get() = RecordChoice.decode(file.read())

    @Test
    fun everyStateFromThePermissionTheAnswerAndTheMark() {
        fun state(held: Boolean, answer: Answer, seen: Boolean, last: RecordAnswer? = null) = RecordChoice(answer, seen).with(held).state(held, last)
        for (seen in listOf(true, false)) {
            assertEquals(State.GIVEN, state(true, Answer.NONE, seen))
            assertEquals(State.ON, state(true, Answer.YES, seen))
            assertEquals(State.OFF, state(true, Answer.NO, seen))
        }
        for (answer in Answer.entries) {
            assertEquals(State.NEVER, state(false, answer, seen = false))
            assertEquals(State.GONE, state(false, answer, seen = true))
        }
        // This phone does not give it, whether at the yes or after an update of Android; once without an answer is not that.
        for (closed in listOf(RecordAnswer.Refused, RecordAnswer.Unknown)) {
            assertEquals(State.CLOSED, state(true, Answer.YES, true, closed))
            assertEquals("nothing is asked then", State.OFF, state(true, Answer.NO, true, closed))
            assertEquals(State.GIVEN, state(true, Answer.NONE, true, closed))
        }
        assertEquals(State.ON, state(true, Answer.YES, true, RecordAnswer.Failed))
    }

    @Test
    fun theYesGoesWithThePermission() {
        RecordChoice.choose(file, show = true, held = true)
        assertEquals(Answer.YES, RecordChoice.settle(file, held = true).answer)
        assertEquals(State.GONE, RecordChoice.settle(file, held = false).state(held = false))
        assertEquals("who gives it again has no yes", State.GIVEN, RecordChoice.settle(file, held = true).state(held = true))
        RecordChoice.choose(file, show = false, held = true)
        assertEquals(State.OFF, RecordChoice.settle(file, held = true).state(held = true))
        RecordChoice.choose(file, show = true, held = false)
        assertEquals("no yes without the permission", Answer.NONE, stored.answer)
    }

    @Test
    fun thatItIsGoneIsSaidUntilItWasRead() {
        assertEquals(State.GIVEN, RecordChoice.settle(file, held = true).state(held = true))
        assertEquals(State.GONE, RecordChoice.settle(file, held = false).state(held = false))
        assertEquals(State.GONE, RecordChoice.settle(file, held = false).state(held = false))
        RecordChoice.read(file, held = true)
        assertEquals("while it is held there is nothing to have read", true, stored.seen)
        RecordChoice.read(file, held = false)
        assertEquals(State.NEVER, RecordChoice.settle(file, held = false).state(held = false))
        assertFalse("nothing said and nothing seen leaves no file", disk.exists())
    }

    @Test
    fun aFileThatIsNotUnderstoodSaysNothing() {
        for (answer in Answer.entries) for (seen in listOf(true, false)) {
            assertEquals(RecordChoice(answer, seen), RecordChoice.decode(RecordChoice(answer, seen).encode()))
        }
        assertEquals("yes seen", String(RecordChoice(Answer.YES, true).encode()))
        for (text in listOf("", "yes", "seen", "yes yes", "YES seen", "yes seen more", "maybe seen", "yes  seen")) {
            assertEquals("'$text'", RecordChoice(), RecordChoice.decode(text.toByteArray()))
        }
        assertEquals(RecordChoice(), RecordChoice.decode(null))
    }
}
