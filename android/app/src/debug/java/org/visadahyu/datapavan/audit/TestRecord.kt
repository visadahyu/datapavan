package org.visadahyu.datapavan.audit

/**
 * Debug builds trust the made-up log of `scripts/testdata/public-record-test.tsv`, whose keys are public, so that proofs
 * can be made and checked with no network and no key of the project's (ADR 0062, decision 5). The build puts the log's
 * policy into their data pack; `verifyApkRelease` fails for a release that holds either.
 */
internal object TestRecord {
    val KEYS: List<SubmitKey> = listOf(SubmitKey("ae04d3a452712b90aa27f02468ebff3bc2197b41b2f4821095b275c3744b47cf"))

    /** Whether a build signed with a debug key is looked up as a release is: this copy, and the other edition's. */
    const val TEST_BUILDS_COUNT = true
}
