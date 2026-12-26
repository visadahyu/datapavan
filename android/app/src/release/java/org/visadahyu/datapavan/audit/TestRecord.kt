package org.visadahyu.datapavan.audit

/** Release builds trust no made-up log; the debug builds' is in src/debug (ADR 0062, decision 5). */
internal object TestRecord {
    val KEYS: List<SubmitKey> = emptyList()

    /** A build signed with a debug key is a test build, which is not in the record. */
    const val TEST_BUILDS_COUNT = false
}
