package org.visadahyu.datapavan.audit

/** The signing certificates of an installed app, as SHA-256 digests in lowercase hex. */
data class AppSigning(
    /** The certificates that sign the app now: one, or several for an app with several signers. */
    val current: List<String>,
    /** For an app with one signer, its rotation history from the oldest key to the current one. */
    val history: List<String>,
    /** Whether a current certificate is Android's debug certificate (`CN=Android Debug`). */
    val debug: Boolean,
)

/** One official certificate from `data/app-signers/signers.tsv` (ADR 0018). */
data class SignerRecord(
    val sha256: String,
    /** 1 for a fingerprint the developer publishes, down to 5 for a single unconfirmed reading. */
    val grade: Int,
    /** Whose key it is: `developer`, `google` or `fdroid`. */
    val controller: String,
    val debug: Boolean,
    /**
     * The day from which this certificate's key is held to have leaked, or null (ADR 0049, decision 3): the last column
     * of `signers.tsv`, which 0.1.2 and earlier do not read, on any row that holds the certificate.
     */
    val compromised: String? = null,
)

/** An app whose official certificates are known. */
data class KnownApp(
    val packageName: String,
    val name: String,
    /** Every official channel's key is recorded, so any other key means a modified copy. */
    val closed: Boolean,
    val records: List<SignerRecord>,
)

/** What the app's signature says about an installed copy (ADR 0018). */
sealed interface SignatureVerdict {
    /** The name of the known app. */
    val app: String

    /**
     * Signed with a key recorded for this app. [pastKeyOnly]: only an older key in its lineage matched, the newest
     * recorded one, which did not leak.
     */
    data class Genuine(override val app: String, val controller: String, val pastKeyOnly: Boolean) : SignatureVerdict

    /** A listed app with a key not recorded for it. Not a warning: most such copies come from a store whose key is not known yet. */
    data class UnknownKey(override val app: String, val fingerprint: String) : SignatureVerdict

    /** Positive evidence that someone other than the developer signed this copy. */
    data class Modified(override val app: String, val fingerprint: String, val debugKey: Boolean) : SignatureVerdict

    /** A genuine build of a known app under another package name, such as a disguised build. */
    data class Disguised(override val app: String) : SignatureVerdict

    /**
     * Signed with a recorded key of the app that its developer reported as leaked from [since] (ADR 0049, decision 3).
     * Genuine earlier releases carry the same key, so the copy is not shown as modified, and no longer as genuine
     * either. [otherName]: the copy has another package name than the app's, so it may be a build of the app under
     * another name, or anything whoever holds the key made (the review's C-8).
     */
    data class Compromised(
        override val app: String,
        val fingerprint: String,
        val since: String,
        val otherName: Boolean = false,
    ) : SignatureVerdict
}

/** How a certificate pinned by an earlier check compares with an app's signing now (ADR 0049, decision 3: the Verifier). */
sealed interface PinnedChange {
    /** The same certificate signs the app now. */
    data object Same : PinnedChange

    /** The pinned certificate was rotated to [to], its recorded successor in the app's lineage. */
    data class Rotation(val from: String, val to: String) : PinnedChange

    /** Any other change, which is reported. */
    data class Unexplained(val from: String, val to: String) : PinnedChange
}

/** The list of official certificates, and the rules that judge an installed copy against it. */
class AppSigners(apps: List<KnownApp>) {
    private val byPackage = apps.associateBy { it.packageName }

    /**
     * Developer keys, for recognising a known app under another name. Keys held by F-Droid or Google identify one build
     * only. A key that signs several packages keeps the last one's record; its compromised mark is the same on all of
     * them ([parse]).
     */
    private val byDeveloperKey: Map<String, Pair<KnownApp, SignerRecord>> = apps
        .flatMap { app -> app.records.filter { it.controller == "developer" && !it.debug }.map { it.sha256 to (app to it) } }
        .toMap()

    val size: Int get() = byPackage.size

    /**
     * Judges [signing] of [packageName]. [fresh] is false once the data pack is more than six months
     * old: keys change, so a closed key set no longer proves that another key is a modification.
     */
    fun judge(packageName: String, signing: AppSigning?, fresh: Boolean): SignatureVerdict? {
        signing ?: return null
        val known = byPackage[packageName]
        if (known == null) {
            val single = signing.current.singleOrNull() ?: return null
            val (app, record) = byDeveloperKey[single] ?: return null
            // A key that leaked proves nothing of a build under another name (ADR 0049, decision 3).
            return record.compromised?.let { SignatureVerdict.Compromised(app.name, single, it, otherName = true) }
                ?: SignatureVerdict.Disguised(app.name)
        }
        val recorded = known.records.associateBy { it.sha256 }
        if (signing.current.size > 1) {
            // Several signers: every one of them must be recorded, and none may have leaked.
            if (signing.current.all { it in recorded }) {
                signing.current.firstNotNullOfOrNull { current -> recorded.getValue(current).compromised?.let { current to it } }
                    ?.let { (current, since) -> return SignatureVerdict.Compromised(known.name, current, since) }
                return SignatureVerdict.Genuine(known.name, recorded.getValue(signing.current.first()).controller, pastKeyOnly = false)
            }
        } else {
            val current = signing.current.firstOrNull() ?: return null
            recorded[current]?.let {
                // Signed now with a key that leaked (ADR 0049, decision 3): no longer genuine, and not modified.
                return it.compromised?.let { since -> SignatureVerdict.Compromised(known.name, current, since) }
                    ?: SignatureVerdict.Genuine(known.name, it.controller, pastKeyOnly = false)
            }
            // The newest recorded key of the lineage decides, walking back from the current key and passing over keys
            // the list does not hold (ADR 0049, decision 3, which changes ADR 0018's decision 5). Whoever holds a key
            // that leaked can extend any lineage through it to a key of their own, so a recorded key that leaked
            // makes nothing after it genuine, however sound the keys before it are.
            val newest = signing.history.asReversed().firstNotNullOfOrNull { recorded[it] }
            if (newest != null && newest.compromised == null) {
                return SignatureVerdict.Genuine(known.name, newest.controller, pastKeyOnly = true)
            }
        }
        val fingerprint = signing.current.joinToString(" ")
        val provenRecords = known.records.isNotEmpty() && known.records.all { it.grade <= MAX_PROVEN_GRADE }
        val closedAndFresh = known.closed && fresh && provenRecords
        // A debug certificate on an app whose official builds never use one.
        val strayDebugKey = signing.debug && known.records.none { it.debug } &&
            known.records.any { it.grade <= MAX_PROVEN_GRADE }
        return when {
            strayDebugKey -> SignatureVerdict.Modified(known.name, fingerprint, debugKey = true)
            closedAndFresh -> SignatureVerdict.Modified(known.name, fingerprint, debugKey = false)
            else -> SignatureVerdict.UnknownKey(known.name, fingerprint)
        }
    }

    /**
     * How [signing] of [packageName] compares with the certificate [pinned] by an earlier check (ADR 0049, decision 3,
     * for the Verifier of ADR 0040). A change is a rotation only if the new certificate is recorded for the app and did
     * not leak, and the app's lineage holds the pinned certificate just before it. Any other change, to a key the list
     * does not hold included, is unexplained, and the Verifier reports it.
     */
    fun pinnedChange(packageName: String, pinned: String, signing: AppSigning): PinnedChange {
        val now = signing.current.singleOrNull() ?: return PinnedChange.Unexplained(pinned, signing.current.joinToString(" "))
        if (now == pinned) return PinnedChange.Same
        val record = byPackage[packageName]?.records?.firstOrNull { it.sha256 == now }
        val at = signing.history.indexOf(now)
        val successor = at > 0 && signing.history[at - 1] == pinned
        return if (record != null && record.compromised == null && successor) PinnedChange.Rotation(pinned, now)
        else PinnedChange.Unexplained(pinned, now)
    }

    companion object {
        const val APPS_PATH = "app-signers/apps.tsv"
        const val SIGNERS_PATH = "app-signers/signers.tsv"

        /** Grades 1 to 4 are evidence; grade 5 is a single reading. */
        private const val MAX_PROVEN_GRADE = 4

        /**
         * Reads `apps.tsv` and `signers.tsv` as `data/app-signers/update.py` writes them. Malformed lines are skipped.
         * `signers.tsv`'s columns are read by position. The compromised mark, a date or `-`, is the last one, the ninth,
         * so that copies that read only the first six read the file as before (ADR 0049, decision 3). Any other value
         * there marks the key too, shown as it is written, so that a malformed mark never reads as no mark.
         */
        fun parse(apps: String, signers: String): AppSigners {
            val read = rows(signers).mapNotNull { columns ->
                val grade = columns.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
                if (columns.size < 6 || !SHA256.matches(columns[1])) return@mapNotNull null
                // Fails closed (the review's K-8): any value but `-` or nothing marks the key, a malformed one too.
                val compromised = columns.getOrNull(COMPROMISED_COLUMN)?.takeIf { it.isNotEmpty() && it != "-" }
                columns[0] to SignerRecord(columns[1], grade, columns[3].split(',').first(), columns[5] == "yes", compromised)
            }
            // A leak belongs to a key, not to a package (the review's K-2): a certificate marked on any row is marked on
            // every row that holds it, from the earliest day given.
            val leaked = read.mapNotNull { (_, record) -> record.compromised?.let { record.sha256 to it } }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, days) -> days.min() }
            val records = read.map { (packageName, record) -> packageName to record.copy(compromised = leaked[record.sha256]) }
                .groupBy({ it.first }, { it.second })
            val known = rows(apps).mapNotNull { columns ->
                if (columns.size < 3) return@mapNotNull null
                KnownApp(columns[0], columns[1], columns[2] == "yes", records[columns[0]].orEmpty())
            }
            return AppSigners(known)
        }

        private fun rows(tsv: String) = tsv.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t') }
            .toList()

        private val SHA256 = Regex("[0-9a-f]{64}")

        /** `signers.tsv`'s last column: the day from which a key is held to have leaked, or `-`. */
        private const val COMPROMISED_COLUMN = 8
    }
}
