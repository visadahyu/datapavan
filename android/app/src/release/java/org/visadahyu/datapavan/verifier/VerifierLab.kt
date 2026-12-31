package org.visadahyu.datapavan.verifier

/** Release builds take no answer from a test build or under a test root; the debug builds' switch is in src/debug (ADR 0071, decision 6). */
internal object VerifierLab {
    const val TEST_ANSWERS_COUNT = false
}
