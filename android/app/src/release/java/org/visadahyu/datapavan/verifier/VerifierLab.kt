package org.visadahyu.datapavan.verifier

import android.content.Context

/** Release builds take no answer from a test build or under a test root; the debug builds' switch is in src/debug (ADR 0071, decision 6). */
internal object VerifierLab {
    const val TEST_ANSWERS_COUNT = false

    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun testAnswersCount(context: Context): Boolean = false

    /** Nor is an unlocked phone ever one that can be remembered. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    fun unlockedCounts(context: Context): Boolean = false
}
