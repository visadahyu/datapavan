package org.visadahyu.datapavan.network.setup

import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileValue
import org.visadahyu.datapavan.setup.SetupProgress
import org.visadahyu.datapavan.setup.SetupStep
import org.visadahyu.datapavan.setup.SummaryChoice

/**
 * The rules of Advanced's onboarding (W9, part 2, as the brief's audit reordered it), as pure functions the JVM tests
 * hold: the questions and the start only, (1) what Advanced does, (2) ADR 0047's question with ADR 0046 (a)'s summary,
 * (3) the retention, (4) the tool found, (5) the start; the rest is the setup checklist.
 */
object Steps {
    /** The steps in their order: the retention is not shown under the profile, since the log keeps nothing (ADR 0047). */
    fun order(profileOn: Boolean): List<SetupStep> = SetupStep.entries.filter { !(profileOn && it == SetupStep.RETENTION) }

    /**
     * The step to show: the first in order that was not passed (in a replay, not passed in it), or whose answer is missing
     * (the profile's switch still unasked, a retention never chosen); null once all are, when the checklist shows.
     * Unasked, the profile reads as on in Advanced, so the retention waits behind the question, which comes before it.
     */
    fun next(progress: SetupProgress, profile: ProfileValue, retentionAsked: Boolean): SetupStep? {
        val on = Profile.effective(profile, advanced = true)
        val seen = progress.again ?: progress.seen
        return order(on).firstOrNull { step ->
            val answered = when (step) {
                SetupStep.PROFILE -> profile != ProfileValue.UNASKED && progress.summary != SummaryChoice.UNASKED
                SetupStep.RETENTION -> retentionAsked
                else -> true
            }
            step !in seen || !answered
        }
    }

    /** The progress once [step] is passed; in a replay, passed in it too, and the replay over at its start step. */
    fun passed(progress: SetupProgress, step: SetupStep): SetupProgress = progress.copy(
        seen = progress.seen + step,
        again = progress.again?.plus(step)?.takeIf { step != SetupStep.START },
    )

    /**
     * "Set up again": every step from the first, the answers kept where they live, and the steps passed kept apart, so
     * that onboarding stays done and an unattended start holds nothing meanwhile (N5; the review's engine minor 1).
     */
    fun again(progress: SetupProgress): SetupProgress = progress.copy(again = emptySet())

    /**
     * The summary's answer stored with the profile's (ADR 0046 (a); ADR 0047's table): with the profile on it is off,
     * whatever the switch showed; without it, what the user left the switch at, on unless turned off. Turning the profile
     * off later leaves it off, the safer choice: nothing is posted that the user did not ask for while it was off, and
     * the checklist offers the switch.
     */
    fun summary(profileOn: Boolean, wanted: Boolean): SummaryChoice = if (profileOn || !wanted) SummaryChoice.OFF else SummaryChoice.ON

    /**
     * Whether the summary may be posted now: only after the question was answered "No" and the summary chosen (nothing
     * before step 2, ADR 0046 (a)), never under the profile, and only where Android lets notifications show.
     */
    fun summaryShown(progress: SetupProgress, profile: ProfileValue, notificationsAllowed: Boolean): Boolean =
        progress.summary == SummaryChoice.ON && profile == ProfileValue.OFF && notificationsAllowed

    /** Whether the summary also says for how long the microphone and the cameras were in use: only where it shows and the user said yes to that. */
    fun sensorsShown(progress: SetupProgress, profile: ProfileValue, notificationsAllowed: Boolean): Boolean =
        progress.sensors && summaryShown(progress, profile, notificationsAllowed)

    /** Whether the notice of the uses of the microphone and the cameras may be posted: only after the user turned it on, never under the profile. */
    fun eventsShown(progress: SetupProgress, profile: ProfileValue): Boolean = progress.events && profile == ProfileValue.OFF

    /** Whether that notice also counts the days marked in what apps sent: a yes of its own, since who agreed to the one has not agreed to the other. */
    fun marksShown(progress: SetupProgress, profile: ProfileValue): Boolean = progress.marks && profile == ProfileValue.OFF

    /** Whether there is a notice at all. */
    fun noticeShown(progress: SetupProgress, profile: ProfileValue): Boolean = eventsShown(progress, profile) || marksShown(progress, profile)

    /**
     * Whether the question of step 2 is answered: until it is, the tiles behave as under the profile and a tap opens
     * onboarding (the audit's major 7; ADR 0047 decision 1, the safer error).
     */
    fun answered(profile: ProfileValue): Boolean = profile != ProfileValue.UNASKED

    /**
     * Whether Advanced's own lock guards onboarding's screen: from the question's answer on, the setup checklist always,
     * and wherever a code is set. While the switch is unasked and no code is set, Advanced reads it as on and every other
     * network screen asks for a code first (W9 part 1's review K1, `AppLock.gateFor`); onboarding then shows only its
     * first two steps ([next] gives no other), outside the lock, since the question comes before any code. The
     * checklist, which the audit's settings open too, is a network screen as the others are, and asks for the code first
     * while the switch is unasked. A code set while the switch is unasked (from the audit's settings, or kept by a wipe)
     * guards the question too: without it, anyone could answer "No" and turn the profile off (W9 part 2's review O3).
     */
    fun guarded(answered: Boolean, checklist: Boolean, hasCode: Boolean): Boolean = answered || checklist || hasCode

    /** What follows Android's notifications dialog, or a tap on the start step's button. */
    enum class Next {
        /** Only the checklist's facts are read again: the dialog was the checklist's, or no start is under way. */
        FACTS,

        /** Another VPN is up and the user has not confirmed: the start step says so, and waits for the second tap. */
        CONFIRM,

        /** Android's VPN consent, then the start. */
        CONSENT,
    }

    /**
     * Whether the start goes on to Android's VPN consent (W9 part 2's review O1 and its minor): only from the start
     * step's own tap ([starting]), never from the checklist's notifications button, which shares Android's dialog; and,
     * read again after the dialog or a recreation, never while another VPN is up unless the user confirmed ([anyway]),
     * since `VpnService.prepare` hands an app that holds consent the slot with no dialog.
     */
    fun next(starting: Boolean, otherVpn: Boolean, anyway: Boolean): Next = when {
        !starting -> Next.FACTS
        otherVpn && !anyway -> Next.CONFIRM
        else -> Next.CONSENT
    }
}
