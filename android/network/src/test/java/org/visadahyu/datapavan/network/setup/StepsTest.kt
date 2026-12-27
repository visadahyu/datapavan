package org.visadahyu.datapavan.network.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileAnswer
import org.visadahyu.datapavan.safety.ProfileValue
import org.visadahyu.datapavan.setup.SetupProgress
import org.visadahyu.datapavan.setup.SetupStep
import org.visadahyu.datapavan.setup.SummaryChoice

/** Advanced's onboarding's rules (W9, part 2, as the brief's audit ordered them). */
class StepsTest {
    /** The questions and the start only, the tool found before the start, so that the slot is never taken unseen. */
    @Test
    fun the_steps_come_in_the_audited_order() {
        assertEquals(
            listOf(SetupStep.WHAT, SetupStep.PROFILE, SetupStep.RETENTION, SetupStep.TOOL, SetupStep.START),
            Steps.order(profileOn = false),
        )
        assertTrue(Steps.order(false).indexOf(SetupStep.TOOL) < Steps.order(false).indexOf(SetupStep.START))
        assertTrue(Steps.order(false).indexOf(SetupStep.PROFILE) < Steps.order(false).indexOf(SetupStep.RETENTION))
    }

    /** Under the profile the retention is not shown: the log keeps nothing (ADR 0047, decision 1). */
    @Test
    fun the_profile_hides_the_retention() {
        assertEquals(listOf(SetupStep.WHAT, SetupStep.PROFILE, SetupStep.TOOL, SetupStep.START), Steps.order(profileOn = true))
        val afterQuestion = SetupProgress(setOf(SetupStep.WHAT, SetupStep.PROFILE), SummaryChoice.OFF)
        assertEquals(SetupStep.TOOL, Steps.next(afterQuestion, ProfileValue.ON, retentionAsked = false))
        assertEquals(SetupStep.RETENTION, Steps.next(afterQuestion.copy(summary = SummaryChoice.ON), ProfileValue.OFF, retentionAsked = false))
    }

    /** A stop at each step resumes at that step; once every step is passed, the checklist shows (null). */
    @Test
    fun a_stop_at_each_step_resumes_there() {
        val steps = Steps.order(profileOn = false)
        var progress = SetupProgress.NEW
        for (step in steps) {
            val profile = if (SetupStep.PROFILE in progress.seen) ProfileValue.OFF else ProfileValue.UNASKED
            val asked = SetupStep.RETENTION in progress.seen
            assertEquals("after ${progress.seen}", step, Steps.next(progress, profile, asked))
            // The same progress read again (the app stopped and came back) resumes at the same step.
            val again = SetupProgress.decode(SetupProgress.encode(progress))
            assertEquals(step, Steps.next(again, profile, asked))
            progress = Steps.passed(progress, step)
            if (step == SetupStep.PROFILE) progress = progress.copy(summary = Steps.summary(profileOn = false, wanted = true))
        }
        assertNull(Steps.next(progress, ProfileValue.OFF, retentionAsked = true))
        assertTrue(progress.done)
    }

    /** A passed step whose answer went missing is asked again: the switch unasked, a retention never chosen. */
    @Test
    fun a_missing_answer_is_asked_again() {
        val all = SetupProgress(SetupStep.entries.toSet(), SummaryChoice.ON)
        assertEquals(SetupStep.PROFILE, Steps.next(all, ProfileValue.UNASKED, retentionAsked = true))
        assertEquals(SetupStep.RETENTION, Steps.next(all, ProfileValue.OFF, retentionAsked = false))
        assertEquals(SetupStep.PROFILE, Steps.next(all.copy(summary = SummaryChoice.UNASKED), ProfileValue.OFF, retentionAsked = true))
        // "Set up again": every step from the first, the answers where they live.
        assertEquals(SetupStep.WHAT, Steps.next(Steps.again(all), ProfileValue.OFF, retentionAsked = true))
        assertEquals(SummaryChoice.ON, Steps.again(all).summary)
    }

    /**
     * "Set up again" replays every step and keeps onboarding done throughout (W9 parts 3 and 3b's review, the engine's
     * minor 1): a replay left before its start step holds no unattended start (N5), and its start step ends it.
     */
    @Test
    fun set_up_again_replays_every_step_and_onboarding_stays_done() {
        val all = SetupProgress(SetupStep.entries.toSet(), SummaryChoice.OFF)
        var progress = Steps.again(all)
        assertTrue("set up again undid onboarding", progress.done)
        val shown = mutableListOf<SetupStep>()
        while (true) {
            val step = Steps.next(progress, ProfileValue.OFF, retentionAsked = true) ?: break
            shown += step
            progress = Steps.passed(progress, step)
            assertTrue("the replay undid onboarding at $step", progress.done)
            // Left after the first step: still done, and the replay goes on where it was.
            if (step == SetupStep.WHAT) assertEquals(SetupStep.PROFILE, Steps.next(progress, ProfileValue.OFF, retentionAsked = true))
        }
        assertEquals(SetupStep.entries.toList(), shown)
        assertNull("the start step did not end the replay", progress.again)
        assertEquals(all, progress)
    }

    /** The summary: on unless turned off without the profile, off with it, whatever its switch showed. */
    @Test
    fun the_summary_follows_the_profile() {
        assertEquals(SummaryChoice.ON, Steps.summary(profileOn = false, wanted = true))
        assertEquals(SummaryChoice.OFF, Steps.summary(profileOn = false, wanted = false))
        assertEquals(SummaryChoice.OFF, Steps.summary(profileOn = true, wanted = true))
        for (answer in ProfileAnswer.entries) {
            val on = Profile.effective(Profile.valueOf(answer), advanced = true)
            assertEquals(answer != ProfileAnswer.NO, on)
            assertEquals(if (on) SummaryChoice.OFF else SummaryChoice.ON, Steps.summary(on, wanted = true))
        }
    }

    /** Nothing is posted before step 2, never under the profile, never without Android's leave. */
    @Test
    fun nothing_is_posted_before_the_question() {
        assertFalse(Steps.summaryShown(SetupProgress.NEW, ProfileValue.UNASKED, notificationsAllowed = true))
        // Even a summary stored "on" is not shown while the switch is unasked or on.
        val on = SetupProgress(setOf(SetupStep.WHAT, SetupStep.PROFILE), SummaryChoice.ON)
        assertFalse(Steps.summaryShown(on, ProfileValue.UNASKED, notificationsAllowed = true))
        assertFalse(Steps.summaryShown(on, ProfileValue.ON, notificationsAllowed = true))
        assertFalse(Steps.summaryShown(on, ProfileValue.OFF, notificationsAllowed = false))
        assertFalse(Steps.summaryShown(on.copy(summary = SummaryChoice.OFF), ProfileValue.OFF, notificationsAllowed = true))
        assertTrue(Steps.summaryShown(on, ProfileValue.OFF, notificationsAllowed = true))
        assertFalse(Steps.answered(ProfileValue.UNASKED))
        assertTrue(Steps.answered(ProfileValue.ON))
        assertTrue(Steps.answered(ProfileValue.OFF))
    }

    /** The summary says nothing of the microphone and the cameras without a yes to that itself, a summary chosen before there was one included. */
    @Test
    fun the_sensors_line_needs_a_yes_of_its_own() {
        val summary = SetupProgress(setOf(SetupStep.WHAT, SetupStep.PROFILE), SummaryChoice.ON)
        assertFalse(Steps.sensorsShown(summary, ProfileValue.OFF, notificationsAllowed = true))
        val both = summary.copy(sensors = true)
        assertTrue(Steps.sensorsShown(both, ProfileValue.OFF, notificationsAllowed = true))
        assertFalse(Steps.sensorsShown(both.copy(summary = SummaryChoice.OFF), ProfileValue.OFF, notificationsAllowed = true))
        assertFalse(Steps.sensorsShown(both, ProfileValue.ON, notificationsAllowed = true))
        assertFalse(Steps.sensorsShown(both, ProfileValue.UNASKED, notificationsAllowed = true))
        assertFalse(Steps.sensorsShown(both, ProfileValue.OFF, notificationsAllowed = false))
    }

    /** The notice of the sensors' uses: off until turned on, whatever the summary's answers are, and none under the profile nor before its question. */
    @Test
    fun the_notice_of_the_sensors_is_off_until_turned_on() {
        for (summary in SummaryChoice.entries) for (sensors in listOf(false, true)) {
            val progress = SetupProgress(SetupStep.entries.toSet(), summary, sensors = sensors)
            assertFalse(Steps.eventsShown(progress, ProfileValue.OFF))
            assertEquals(
                listOf(true, false, false), listOf(ProfileValue.OFF, ProfileValue.ON, ProfileValue.UNASKED).map { Steps.eventsShown(progress.copy(events = true), it) },
            )
        }
    }

    /** The marks in the same notice are a yes of their own: who agreed to the sensors' has not agreed to them, and either makes the notice. None under the profile nor before its question. */
    @Test
    fun the_marks_in_the_notice_need_a_yes_of_their_own() {
        val events = SetupProgress(SetupStep.entries.toSet(), SummaryChoice.ON, sensors = true, events = true)
        assertEquals(false to true, Steps.marksShown(events, ProfileValue.OFF) to Steps.noticeShown(events, ProfileValue.OFF))
        val marks = events.copy(events = false, marks = true)
        assertEquals(false to true, Steps.eventsShown(marks, ProfileValue.OFF) to Steps.noticeShown(marks, ProfileValue.OFF))
        for (value in listOf(ProfileValue.ON, ProfileValue.UNASKED)) for (some in listOf(events, marks)) assertFalse(Steps.marksShown(some, value) || Steps.noticeShown(some, value))
        assertFalse(Steps.noticeShown(marks.copy(marks = false), ProfileValue.OFF))
        assertFalse("the profile takes it", marks.underProfile().marks)
    }

    /**
     * W9 part 1's review K1 with onboarding: while the switch is unasked and no code is set, every network screen asks for
     * a code first, and onboarding stays outside the lock only for its first two steps, the only ones it can show then,
     * whatever its file holds; the checklist asks for the code first as the network screen does, and once the question is
     * answered everything is guarded. A code set while unasked guards the question too, which the lock then asks for
     * (W9 part 2's review O3: without it, anyone could answer "No" and turn the profile off).
     */
    @Test
    fun only_the_question_is_outside_the_lock_while_unasked() {
        val unasked = ProfileValue.UNASKED
        assertEquals(
            org.visadahyu.datapavan.network.lock.AppLock.Gate.SET_CODE,
            org.visadahyu.datapavan.network.lock.AppLock.gateFor(unasked, hasCode = false, keyLost = false, open = false),
        )
        val subsets = (0 until (1 shl SetupStep.entries.size)).map { bits -> SetupStep.entries.filterIndexed { i, _ -> bits and (1 shl i) != 0 }.toSet() }
        for (seen in subsets) for (summary in SummaryChoice.entries) for (retention in listOf(false, true)) {
            val step = Steps.next(SetupProgress(seen, summary), unasked, retention)
            assertTrue("unasked, $seen and $summary show $step", step == SetupStep.WHAT || step == SetupStep.PROFILE)
        }
        assertFalse(Steps.guarded(answered = Steps.answered(unasked), checklist = false, hasCode = false))
        assertTrue(Steps.guarded(answered = Steps.answered(unasked), checklist = true, hasCode = false))
        // A code while unasked: the question behind it, and the lock asks for it.
        assertTrue(Steps.guarded(answered = Steps.answered(unasked), checklist = false, hasCode = true))
        assertEquals(
            org.visadahyu.datapavan.network.lock.AppLock.Gate.LOCKED,
            org.visadahyu.datapavan.network.lock.AppLock.gateFor(unasked, hasCode = true, keyLost = false, open = false),
        )
        for (value in listOf(ProfileValue.ON, ProfileValue.OFF)) for (checklist in listOf(false, true)) for (hasCode in listOf(false, true)) {
            assertTrue(Steps.guarded(answered = Steps.answered(value), checklist = checklist, hasCode = hasCode))
        }
    }

    /**
     * Review O1 and its minor: Android's notifications dialog is shared by the start step and the checklist's button,
     * and only the start step's own tap goes on to the VPN consent, which for an app that holds consent takes the slot
     * at once; another VPN that came up during the dialog, or before a recreation, is named first unless the user
     * confirmed.
     */
    @Test
    fun only_the_start_steps_tap_goes_on_to_the_consent() {
        for (otherVpn in listOf(false, true)) for (anyway in listOf(false, true)) {
            assertEquals("the checklist's button, other VPN $otherVpn", Steps.Next.FACTS, Steps.next(starting = false, otherVpn = otherVpn, anyway = anyway))
        }
        assertEquals(Steps.Next.CONSENT, Steps.next(starting = true, otherVpn = false, anyway = false))
        assertEquals(Steps.Next.CONFIRM, Steps.next(starting = true, otherVpn = true, anyway = false))
        assertEquals(Steps.Next.CONSENT, Steps.next(starting = true, otherVpn = true, anyway = true))
    }
}
