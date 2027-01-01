package org.visadahyu.datapavan.network.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ADR 0047's rule for what a page asks Android for (a file, a picture, a photo) with "Keep nothing on this phone" on: the
 * lock closes as the page leaves for Android's screen, only the ending of the tasks is put off, and only then ([leave],
 * [atLeave]); what was chosen waits for the right code, and is gone once the screen turned off ([Asked]).
 */
class AskedTest {
    private class Disk : LockCore.Store {
        var bytes: ByteArray? = null

        override fun exists() = bytes != null

        override fun read() = bytes

        override fun write(bytes: ByteArray) {
            this.bytes = bytes.copyOf()
        }

        override fun delete() {
            bytes = null
        }
    }

    private class Key : LockCore.Hmac {
        private var made = false

        override fun exists() = made

        override fun create() {
            made = true
        }

        override fun mac(data: ByteArray): ByteArray =
            javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(ByteArray(32) { 7 }, "HmacSHA256")) }.doFinal(data)

        override fun delete() {
            made = false
        }
    }

    private val lock = LockCore(Disk(), Key(), { 1_000_000L }) { size -> ByteArray(size) { 5 } }.also {
        it.set(RIGHT.toCharArray(), LockCore.MIN_ITERATIONS)
        assertTrue(it.open)
    }

    /** One guarded page, which asks; and the rest of the process's, for what is due. */
    private val page = Asked<String> { "this process" }
    private val count = LockGate.Count(lock)
    private var gateTold = 0

    private fun comes(count: LockGate.Count = this.count) = count.start(atOnce = true)

    private fun leaves(
        place: Place,
        count: LockGate.Count = this.count,
        asked: Asked<*>? = page,
        changing: Boolean = false,
        profile: Boolean = true,
    ): AtLeave = leave(count, asked, listOf(page), changing, profile, closed = { gateTold++ }) { place }

    private fun code(typed: String) = lock.unlock(typed.toCharArray())

    /** The page asked and left for Android's screen, as it is brought about. */
    private fun asksAndLeaves() {
        comes()
        page.ask()
        assertEquals(AtLeave.PUT_OFF, leaves(ANDROIDS))
    }

    @Test
    fun the_lock_closes_as_the_page_leaves_for_androids_screen_and_only_the_ending_is_put_off() {
        comes()
        page.ask()
        assertEquals(AtLeave.PUT_OFF, leaves(ANDROIDS))
        assertFalse("the lock closed by it, as by every leave", lock.open)
        assertEquals("and the gate was told at once", 1, gateTold)
    }

    @Test
    fun a_leave_with_no_request_ends_every_task_as_before() {
        comes()
        // The same place, with Android's Settings on top of the page, which the page opened and asked nothing of.
        assertEquals(AtLeave.TASKS, leaves(ANDROIDS))
        assertFalse(lock.open)
        // A page that cannot ask, over another app's screen.
        comes()
        code(RIGHT)
        assertEquals(AtLeave.TASKS, leaves(ANDROIDS, asked = null))
    }

    @Test
    fun every_other_way_out_ends_the_tasks_with_a_request_out_too() {
        // Home from a page that Android's screen had not covered whole (the picker's sheet), where Android says so.
        assertEquals(AtLeave.TASKS, atLeave(asked = true, ANDROIDS.copy(shown = false)))
        // The screen turned off.
        assertEquals(AtLeave.TASKS, atLeave(asked = true, ANDROIDS.copy(interactive = false)))
        // Nothing of Android's stands over the page.
        assertEquals(AtLeave.TASKS, atLeave(asked = true, ANDROIDS.copy(covered = false)))
        // Back into the audit.
        assertEquals(AtLeave.SCREENS, atLeave(asked = true, ANDROIDS.copy(covered = false, backInApp = true)))
        assertEquals(AtLeave.SCREENS, atLeave(asked = false, ANDROIDS.copy(backInApp = true)))
        // Before Android 12L the phone does not say whether the task is on the screen: the request alone decides there.
        assertEquals(AtLeave.PUT_OFF, atLeave(asked = true, ANDROIDS.copy(shown = null)))
        // An audit's screen on top of another of the app's tasks is no way back from Android's screen.
        assertEquals(AtLeave.PUT_OFF, atLeave(asked = true, ANDROIDS.copy(backInApp = true)))
    }

    @Test
    fun another_apps_screen_covers_the_page_also_where_android_does_not_name_it() {
        assertTrue(covered("com.android.documentsui", OWN, finishing = false))
        assertTrue("named with nothing", covered("", OWN, finishing = false))
        assertTrue("not named", covered(null, OWN, finishing = false))
        assertFalse("the page, or another screen of the app", covered(OWN, OWN, finishing = false))
        assertFalse("a page that ends left for nothing", covered("com.android.documentsui", OWN, finishing = true))
    }

    @Test
    fun the_ending_put_off_is_due_at_the_next_leave_though_the_lock_was_closed_by_then() {
        asksAndLeaves()
        // Back from Android's screen with nothing chosen, the code not given, then Home.
        comes()
        page.answered(null, profile = true)
        assertEquals(AtLeave.TASKS, leaves(HOME))
        // The code given: as at every leave.
        comes()
        code(RIGHT)
        assertTrue(lock.open)
        assertEquals(AtLeave.TASKS, leaves(HOME))
        // And Back at the code goes back into the audit.
        comes()
        assertEquals(AtLeave.SCREENS, leaves(HOME.copy(backInApp = true)))
    }

    @Test
    fun another_screen_left_with_the_code_not_given_ends_what_was_put_off() {
        asksAndLeaves()
        // "Now", opened by the tile over the lock, while Android's screen still stands in the page's task.
        val now = LockGate.Count(lock)
        comes(now)
        assertEquals(AtLeave.TASKS, leaves(HOME, count = now, asked = null))
    }

    @Test
    fun what_is_due_waits_for_a_leave() {
        asksAndLeaves()
        // A screen outside the lock (onboarding before its question) never counted: its stop is no leave of the network part.
        assertEquals(AtLeave.NOTHING, leaves(HOME, count = LockGate.Count(lock), asked = null))
        // The page is back and asks for the code; the phone is turned, and the page made anew with its count handed over.
        comes()
        assertEquals("a rotation at the code", AtLeave.NOTHING, leaves(HOME, changing = true))
        comes()
        // Another guarded screen over it: the page stops, and that one is still shown.
        val above = LockGate.Count(lock)
        comes(above)
        assertEquals("another screen still shown", AtLeave.NOTHING, leaves(HOME))
        assertEquals(AtLeave.TASKS, leaves(HOME, count = above, asked = null))
        // The profile turned off meanwhile: nothing ends by a leave there.
        comes()
        assertEquals("without the profile", AtLeave.NOTHING, leaves(HOME, profile = false))
    }

    @Test
    fun nothing_ends_where_nothing_did_before() {
        // The lock closed already and nothing was put off: a locked page left by Home.
        comes()
        lock.lock()
        assertEquals(AtLeave.NOTHING, leaves(HOME))
        // Another guarded screen still shown.
        comes()
        code(RIGHT)
        val above = LockGate.Count(lock)
        comes(above)
        page.ask()
        assertEquals(AtLeave.NOTHING, leaves(ANDROIDS))
        assertTrue("the lock stays open for it", lock.open)
        // The screen made anew, and a page while the profile is off.
        comes()
        assertEquals(AtLeave.NOTHING, leaves(ANDROIDS, changing = true))
        assertEquals(AtLeave.TASKS, leaves(HOME, count = above, asked = null))
        val off = LockGate.Count(lock)
        comes(off)
        code(RIGHT)
        assertEquals(AtLeave.NOTHING, leaves(HOME, count = off, profile = false))
    }

    @Test
    fun what_was_chosen_comes_only_after_the_right_code() {
        asksAndLeaves()
        assertTrue("kept until then", page.answered("provider.conf", profile = true))
        comes()
        assertNull("before any code", page.take(lock.open))
        assertFalse(page.tellLost(lock.open))
        code("000000")
        assertNull("after a wrong code", page.take(lock.open))
        code(RIGHT)
        assertEquals("provider.conf", page.take(lock.open))
        assertNull("once alone", page.take(lock.open))
    }

    @Test
    fun nothing_chosen_outlives_the_screens_turning_off() {
        // Chosen, and the screen turned off before the code.
        asksAndLeaves()
        page.answered("provider.conf", profile = true)
        page.forget()
        code(RIGHT)
        assertFalse(page.open)
        assertNull(page.take(lock.open))
        // Chosen after it, where Android's screen still stood: refused, and nothing said of it.
        page.ask()
        page.forget()
        assertFalse(page.answered("provider.conf", profile = true))
        assertNull(page.take(lock.open))
        assertFalse(page.tellLost(lock.open))
    }

    @Test
    fun an_answer_to_a_process_that_ended_is_dropped_and_said_after_the_code() {
        val anew = Asked<String> { "the next process" }
        anew.restore("this process")
        assertTrue("the ending is due", anew.putOff)
        assertFalse(anew.answered("provider.conf", profile = true))
        assertFalse("nothing said before the code", anew.tellLost(open = false))
        assertTrue(anew.tellLost(open = true))
        assertFalse("once alone", anew.tellLost(open = true))
        assertNull(anew.take(open = true))
        // Nothing was chosen: nothing to say.
        val cancelled = Asked<String> { "the next process" }
        cancelled.restore("this process")
        assertFalse(cancelled.answered(null, profile = true))
        assertFalse(cancelled.tellLost(open = true))
        // Without the profile it waits for the lock, as before.
        val off = Asked<String> { "the next process" }
        off.restore("this process")
        assertTrue(off.answered("provider.conf", profile = false))
        assertNull(off.take(open = false))
        assertEquals("provider.conf", off.take(open = true))
    }

    @Test
    fun a_screen_made_anew_in_the_same_process_goes_on_and_an_old_saved_state_says_nothing_new() {
        val anew = Asked<String> { "this process" }
        anew.restore("this process")
        assertTrue(anew.answered("provider.conf", profile = true))
        assertEquals("provider.conf", anew.take(open = true))
        // The model outlived a rotation, and the screen turned off since the state was saved.
        page.ask()
        page.forget()
        page.restore("this process")
        assertFalse(page.out)
        assertFalse(page.answered("provider.conf", profile = true))
    }

    @Test
    fun a_request_is_over_once_the_page_is_in_front_again() {
        comes()
        page.ask()
        page.front(false)
        page.front(true)
        // Left then for Android's Settings, which the page opens in its own task: no request is out.
        assertEquals(AtLeave.TASKS, leaves(ANDROIDS))
        // Nor where none could be made.
        comes()
        code(RIGHT)
        page.ask()
        page.failed()
        assertEquals(AtLeave.TASKS, leaves(ANDROIDS))
    }

    @Test
    fun a_late_word_that_the_page_is_in_front_ends_no_request_of_the_same_tap() {
        // Split screen: the tap brought the page to the front and asked; Android says the first of it afterwards.
        comes()
        page.ask()
        page.front(true)
        assertEquals(AtLeave.PUT_OFF, leaves(ANDROIDS))
        // The next request starts anew: what came over the page before it does not count for it.
        val other = Asked<String> { "this process" }
        other.ask()
        other.front(false)
        other.answered(null, profile = true)
        other.front(true)
        other.ask()
        other.front(true)
        assertTrue(other.out)
        // A page made anew was away: in front, its request is over.
        val anew = Asked<String> { "this process" }
        anew.restore("this process")
        anew.front(true)
        assertFalse(anew.out)
    }

    @Test
    fun a_new_request_leaves_nothing_of_the_one_before() {
        page.ask()
        assertTrue(page.answered("provider.conf", profile = true))
        assertFalse("answered", page.out)
        page.ask()
        assertFalse(page.answered(null, profile = true))
        assertNull(page.take(open = true))
        // Nor the word that a choice was not kept.
        val anew = Asked<String> { "the next process" }
        anew.restore("this process")
        anew.answered("provider.conf", profile = true)
        anew.ask()
        assertFalse(anew.tellLost(open = true))
    }

    @Test
    fun a_request_from_before_a_forgetting_counts_no_more_though_the_screen_was_made_anew_since() {
        val before = Asked<String>()
        before.ask()
        val kept = Asked<String>()
        kept.restore(before.by)
        assertTrue("with no forgetting between", kept.answered("provider.conf", profile = true))
        // Android ended the screen alone, and the phone's screen turned off before it was made anew.
        val anew = Asked<String>()
        anew.restore(before.by)
        Asked.forgotten()
        assertFalse(anew.answered("provider.conf", profile = true))
        assertTrue("said after the code", anew.tellLost(open = true))
        val next = Asked<String>()
        next.ask()
        assertTrue(next.answered("provider.conf", profile = true))
    }

    @Test
    fun an_old_saved_state_says_nothing_new_to_a_screen_that_knows() {
        // Its request was answered, and the screen made anew with the state of before.
        val answered = Asked<String> { "this process" }
        answered.answered(null, profile = true)
        answered.restore("this process")
        assertFalse("after an answer", answered.out)
        // Forgotten.
        val forgotten = Asked<String> { "this process" }
        forgotten.forget()
        forgotten.restore("this process")
        assertFalse("after a forgetting", forgotten.out)
        // Restored once, and over since.
        val restored = Asked<String> { "this process" }
        restored.restore("this process")
        restored.front(true)
        restored.restore("this process")
        assertFalse("after an earlier restore", restored.out)
    }

    @Test
    fun a_forgetting_takes_the_word_of_a_lost_choice_too() {
        val anew = Asked<String> { "the next process" }
        anew.restore("this process")
        anew.answered("provider.conf", profile = true)
        anew.forget()
        assertFalse(anew.tellLost(open = true))
    }

    @Test
    fun an_answer_with_no_request_is_refused_under_the_profile() {
        assertFalse(page.answered("provider.conf", profile = true))
        assertNull(page.take(open = true))
        assertTrue(page.answered("provider.conf", profile = false))
        assertEquals("provider.conf", page.take(open = true))
    }

    private companion object {
        const val RIGHT = "246813"
        const val OWN = "org.visadahyu.datapavan.advanced"

        /** Android's screen over the page, in its own task, which is on the screen. */
        val ANDROIDS = Place(covered = true, shown = true, interactive = true, backInApp = false)

        /** The home screen, the page on top of its own task. */
        val HOME = Place(covered = false, shown = false, interactive = true, backInApp = false)
    }
}
