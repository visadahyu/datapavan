package org.visadahyu.datapavan.datapack

/**
 * The rows of `system-keys/keys.tsv` (ADR 0023), read one way for the audit (`SystemKeys.parse`) and for the trust
 * warning ([TrustChanges]), so that a key the warning counts as taken off is one the audit would no longer name (the
 * threat model's fixes, review O J1).
 */
object SystemKeyRows {
    const val PATH = "system-keys/keys.tsv"

    /** The kinds the audit knows: AOSP's test keys, Google's development keys, and makers' leaked keys. */
    val KINDS = setOf("aosp-test", "google-dev", "leaked")

    private val SHA256 = Regex("[0-9a-f]{64}")

    /**
     * Each key's SHA-256 and kind, from every line that is not blank or a `#` comment and holds a lowercase SHA-256 in
     * its first column and a known kind in its second; other lines are skipped, and a later line of the same key wins.
     */
    fun parse(tsv: String): Map<String, String> = tsv.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('\t') }
        .filter { it.size >= 2 && SHA256.matches(it[0]) && it[1] in KINDS }
        .associate { it[0] to it[1] }
}
