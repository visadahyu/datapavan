package org.visadahyu.datapavan.verifier

/**
 * A [question] that this phone shows, from the moment that this is made. It holds for 30 minutes, so that nobody has to hurry,
 * and for one answer (ADR 0071, decision 2).
 */
class Asked(
    val question: Question,
    /** Milliseconds that only go forward, also while the phone sleeps: on Android `SystemClock.elapsedRealtime`, since the phone's date can be set. */
    private val clock: () -> Long,
) {
    private val since = clock()
    private var answered = false

    /** What [check] finds in [answer], and why it is not even looked at where the question holds no more. */
    @Synchronized
    fun check(answer: ByteArray, check: (Question, ByteArray) -> CheckResult): CheckResult = when {
        answered -> CheckResult.NotMade(WhyNot.ANSWERED_ALREADY)
        clock() - since > HOLDS_MILLIS -> CheckResult.NotMade(WhyNot.TOO_LATE)
        // An answer that could not be read, or was another's, does not use the question up: the right one may follow.
        else -> check(question, answer).also { answered = it is CheckResult.Facts }
    }

    companion object {
        const val HOLDS_MILLIS = 30 * 60 * 1000L
    }
}
