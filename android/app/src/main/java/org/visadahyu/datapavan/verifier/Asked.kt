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
) {
    private val since = clock()
    private var answered = false

    /**
     * What [check] finds in the answer that was read, and why it is not even asked where the question holds no more. A check that
     * throws is one whose reader stopped, which a hostile answer can bring about: a reason of its own, and never a result.
     */
    @Synchronized
    fun take(check: (Question) -> CheckResult): CheckResult = when {
        answered -> CheckResult.NotMade(WhyNot.ANSWERED_ALREADY)
        clock() - since > HOLDS_MILLIS -> CheckResult.NotMade(WhyNot.TOO_LATE)
        // An answer that could not be read, or was another's, does not use the question up: the right one may follow.
        else -> try {
            check(question).also { answered = it is CheckResult.Facts }
        } catch (_: Exception) {
            CheckResult.NotMade(WhyNot.READER_STOPPED)
        }
    }

    companion object {
        const val HOLDS_MILLIS = 30 * 60 * 1000L

        /** A new question for the pair [pair], or for a new one, held against the clock that nobody can set and that runs on while the phone sleeps. */
        fun ask(pair: String? = null): Asked = Asked(Question.ask(pair), SystemClock::elapsedRealtime)
    }
}
