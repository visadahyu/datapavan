package org.visadahyu.datapavan.datapack

/**
 * What an imported pack would change of what the apps trust, told before it is taken (the threat model's fixes, M10;
 * the audit's J13; the review's O J1). Whoever holds the data-signing key, and persuades someone to import one file,
 * could otherwise make the hardware check trust a root of their own, take a leaked key off Google's revocation list,
 * stop the audit naming apps signed with a leaked or public system key, pair an ODoH relay and a target that are one
 * party, point a DNS service the user chose at a server of theirs, bring witnesses of their own for the public record of
 * releases, or name a key of their own for every later pack. The
 * signature cannot tell these from the project's own updates, which make the same changes now and then; the user can,
 * by where the file came from.
 */
enum class TrustChange {
    /** Any file of `odoh/`: the relays, the targets, their keys, and the facts the pair rule reads. Advanced only. */
    ODOH,

    /**
     * Any file of `dns-presets/`: each DoH and DoT service's endpoint, bootstrap addresses and pins, and what the
     * screen says of it, which decide where the user's names go with their address. Advanced only.
     */
    DNS_PRESETS,

    /**
     * The attestation roots (`attestation/google-roots.pem`): the keys the hardware check trusts, or a file it would
     * refuse ([AttestationRoots]).
     */
    ROOTS,

    /** Serial numbers taken off the attestation revocation list (`attestation/revoked-serials.txt`). */
    REVOCATIONS_REMOVED,

    /**
     * Keys taken off the system signing keys that cannot be trusted (`system-keys/keys.tsv`: leaked makers' keys, AOSP's
     * test keys, Google's development keys), whose apps the audit would no longer name.
     */
    SYSTEM_KEYS_REMOVED,

    /**
     * The policies by which a file is found in the public record (`transparency/policies.tsv` and its files): one added,
     * changed, ended or dropped ([RecordPolicies.held]). With witnesses chosen by someone else, a file made for one person
     * could look like a published one.
     */
    RECORD_POLICIES,

    /** A data-signing key trusted after the import that was not before: a new key announced, or one no longer revoked. */
    SIGNING_KEY,
}

object TrustChanges {
    const val ODOH_DATASET = "odoh/"
    const val DNS_PRESETS_DATASET = "dns-presets/"
    const val ROOTS_PATH = "attestation/google-roots.pem"
    const val REVOKED_PATH = "attestation/revoked-serials.txt"
    const val SYSTEM_KEYS_PATH = SystemKeyRows.PATH

    /**
     * The changes of trust from the data in use to [candidate]'s, file by file as the apps read them: a file of
     * [installed] (the imported pack in use, or null), else of [bundled], against a file of [candidate], else of
     * [bundled] (`DataPackStore.file`). ODoH and the DNS presets count only where the edition uses them ([network]):
     * Basic never resolves a name, and a pack imported into Basic changes nothing of Advanced's.
     */
    fun between(bundled: DataPack, installed: DataPack?, candidate: DataPack, network: Boolean): List<TrustChange> {
        val now = installed ?: bundled
        fun before(path: String): ByteArray? = now.file(path) ?: bundled.file(path)
        fun after(path: String): ByteArray? = candidate.file(path) ?: bundled.file(path)
        fun anyChangeIn(dataset: String): Boolean =
            (now.paths + bundled.paths + candidate.paths).filter { it.startsWith(dataset) }.toSet()
                .any { !before(it).contentEqualsOrBothNull(after(it)) }
        return buildList {
            if (network && anyChangeIn(ODOH_DATASET)) add(TrustChange.ODOH)
            if (network && anyChangeIn(DNS_PRESETS_DATASET)) add(TrustChange.DNS_PRESETS)
            if (rootsChanged(before(ROOTS_PATH), after(ROOTS_PATH))) add(TrustChange.ROOTS)
            if (!serials(after(REVOKED_PATH)).containsAll(serials(before(REVOKED_PATH)))) add(TrustChange.REVOCATIONS_REMOVED)
            if (!systemKeys(after(SYSTEM_KEYS_PATH)).containsAll(systemKeys(before(SYSTEM_KEYS_PATH)))) {
                add(TrustChange.SYSTEM_KEYS_REMOVED)
            }
            if (RecordPolicies.held(bundled, installed).toSet() != RecordPolicies.held(bundled, candidate).toSet()) {
                add(TrustChange.RECORD_POLICIES)
            }
            val trusted = DataPackRules.trustedKeys(bundled, installed).toSet()
            if (DataPackRules.trustedKeys(bundled, candidate).any { it !in trusted }) add(TrustChange.SIGNING_KEY)
        }
    }

    /**
     * Whether the roots the hardware check trusts change: the keys of [before]'s roots against [after]'s, each read as
     * the check reads them ([AttestationRoots.keys]), so that line endings, the order of the roots or a root reissued
     * with the same key change nothing; a file the check would refuse, on either side, is a change unless the file
     * itself stays as it is (review O-C1).
     */
    private fun rootsChanged(before: ByteArray?, after: ByteArray?): Boolean {
        if (before.contentEqualsOrBothNull(after)) return false
        val was = AttestationRoots.keys(before) ?: return true
        val will = AttestationRoots.keys(after) ?: return true
        return was != will
    }

    /**
     * The serials of a revocation list exactly as `AttestationChain` reads them: trimmed, comments and blank lines left
     * out, case kept, so that a serial written in another case, which the check would no longer match, counts as removed.
     */
    internal fun serials(list: ByteArray?): Set<String> =
        list?.toString(Charsets.UTF_8)?.lineSequence().orEmpty()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toSet()

    /** The untrusted system keys of a `keys.tsv`, of any kind, exactly as the audit reads them ([SystemKeyRows.parse]). */
    private fun systemKeys(list: ByteArray?): Set<String> = SystemKeyRows.parse(list?.toString(Charsets.UTF_8).orEmpty()).keys

    private fun ByteArray?.contentEqualsOrBothNull(other: ByteArray?): Boolean =
        if (this == null || other == null) this == null && other == null else contentEquals(other)
}
