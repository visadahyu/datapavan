package org.visadahyu.datapavan.verifier

import android.os.SystemClock

/**
 * A [question] that this phone shows, from the moment that this is made. It holds for 30 minutes, so that nobody has to hurry,
 * and for one answer (ADR 0071, decision 2). It is the only thing that an answer is checked for: the check itself takes a bare
 * question, and only [take] calls for it, through the isolated process ([AnswerReading]).
 */
internal class Asked(
    val question: Question,
    /** Milliseconds that only go forward, also while the phone sleeps; only tests give another than [ask] does. */
    private val clock: () -> Long,
    /** When it was first shown, by [clock]. */
    val since: Long,
) {
    /** Shown from now on. */
    constructor(question: Question, clock: () -> Long) : this(question, clock, clock())

    /** Whether it had its answer. Read under the lock that [take] holds for as long as a check takes, so by nobody else. */
    private var isAnswered = false

    /** Whether its time is not over. Waits for no check. */
    val holds: Boolean
        // Shown after now, by a clock that never goes back: the phone was started anew since, and nobody knows how long ago it was.
        get() = clock() - since in 0..HOLDS_MILLIS

    /**
     * What [check] finds in the answer that was read, and why it is not even asked where the question holds no more. A check that
     * throws is one whose reader stopped, which a hostile answer can bring about: a reason of its own, and never a result.
     */
    @Synchronized
    fun take(check: (Question) -> CheckResult): CheckResult = when {
        isAnswered -> CheckResult.NotMade(WhyNot.ANSWERED_ALREADY)
        !holds -> CheckResult.NotMade(WhyNot.TOO_LATE)
        // An answer that could not be read, or was another's, does not use the question up: the right one may follow.
        else -> try {
            check(question).also { isAnswered = it is CheckResult.Facts }
        } catch (_: Exception) {
            CheckResult.NotMade(WhyNot.READER_STOPPED)
        }
    }

    companion object {
        const val HOLDS_MILLIS = 30 * 60 * 1000L

        /** The clock that nobody can set and that runs on while the phone sleeps. */
        private val CLOCK: () -> Long = SystemClock::elapsedRealtime

        /** A new question for the pair [pair], or for a new one. */
        fun ask(pair: String? = null): Asked = Asked(Question.ask(pair), CLOCK)

        /** The [question] of a page that is drawn anew, whose answer it has not shown yet: it holds no longer for it. */
        fun again(question: Question, since: Long): Asked = Asked(question, CLOCK, since)
    }
}
