package org.visadahyu.datapavan.verifier

import java.time.LocalDate

/**
 * What the check of another phone's answer gave (ADR 0071, decision 9): what that phone's secure hardware says, or that the
 * check could not be made. Neither says that a phone is safe, and the second is never shown as the first.
 */
sealed interface CheckResult {
    /**
     * What the hardware says of how the system was started, each value from the list that the hardware itself enforces, under a
     * chain that leads to Google's root. A null value was not told.
     */
    data class Facts(
        /** The edition of Datapavan that asked for the key: the system's word, worth as much as the state of the system beside it. */
        val edition: AnswerEdition,
        /** Whether the key lives in a secure chip of its own, and not in the main processor's trusted environment. */
        val chip: Boolean,
        val deviceLocked: Boolean,
        /** 0 the maker's system, 1 one with a key of its own, 2 not verified, 3 verification failed. */
        val verifiedBoot: Int,
        /** The digest of the key that verified the system, in lowercase hex, to compare with the one that a system's project publishes. */
        val bootKey: String,
        /** The digest of what was started, in lowercase hex. */
        val bootHash: String?,
        /** Android's version as `MMmmpp`. */
        val osVersion: Int?,
        /** Patch levels as `YYYYMM`. */
        val osPatchLevel: Int?,
        val vendorPatchLevel: Int?,
        val bootPatchLevel: Int?,
        /** The maker and model, where the hardware compared them with its factory copy; null too on Android 10 and 11, which cannot ask for them. */
        val model: Model?,
        /** The day of the list of withdrawn keys that the certificates were held against. */
        val withdrawnKeysOf: LocalDate?,
        /** Only ever true in a debug build: an answer that a release build refuses, from a test build or under a test root. */
        val test: Boolean,
    ) : CheckResult

    data class Model(val manufacturer: String, val name: String)

    data class NotMade(
        val why: WhyNot,
        /**
         * The day of this phone's list of roots and withdrawn keys, for the two reasons that are true only as long as the list is new:
         * [WhyNot.OTHER_ROOT] and [WhyNot.BROKEN_CHAIN], which a root or a form of chain that Google brings later also gives.
         */
        val listsOf: LocalDate? = null,
        /** For [WhyNot.OTHER_FORMAT] alone, the answer's format: a higher one than [AnswerPacking.FORMAT] says that this phone needs the update, a lower one the other. */
        val format: Int? = null,
    ) : CheckResult
}

/**
 * Why a check could not be made. Decision 10's rows are named where one speaks of this phone's result; the phone that has no
 * certificate left says so itself and gives no answer.
 */
enum class WhyNot {
    /** The codes hold no answer that can be read: mixed, cut, too long, or something else. */
    UNREADABLE,

    /** The process that reads answers apart from the app stopped or did not answer. An answer made to do that can bring it about, and so can a phone short of memory. */
    READER_STOPPED,

    /** An answer in a format that this version does not know: one of the two phones needs the update, and [CheckResult.NotMade.format] says which. */
    OTHER_FORMAT,

    /** An answer of a phone that wants to be recognised, which this version does not read yet. */
    KIND_TO_COME,

    /** The answer to other digits: an older one, or another phone's. */
    ANOTHER_QUESTION,

    /** The question had its answer. */
    ANSWERED_ALREADY,

    /** The question was shown more than 30 minutes ago. */
    TOO_LATE,

    /** A certificate stands below the attested key, or an attestation above it: something other than the hardware made the statement. */
    FORGED,

    /** The certificates do not lead from one to the next. */
    BROKEN_CHAIN,

    /** A certificate is on Google's list of withdrawn keys. */
    WITHDRAWN,

    /** A certificate is not valid on this phone's date. */
    OUT_OF_DATE,

    /** Decision 10, "Another maker's root". */
    OTHER_ROOT,

    /** Decision 10, "Google's test root or Android's published one". */
    TEST_KEY,

    /** Decision 10, "No attestation, or one in software". */
    NO_HARDWARE,

    /**
     * The other phone did not say which app asked for the key, or named more than one. A genuine phone may do so after a crash of
     * Android's own: restart it, and try again.
     */
    APP_NOT_TOLD,

    /** Another app than Datapavan asked for the key, or another edition than the answer names. */
    ANOTHER_APP,

    /** A Datapavan that the project did not sign asked for the key. */
    ANOTHER_SIGNER,

    /**
     * The key that signs the Datapavan which asked is the project's, and is held to have leaked. Android states an app's oldest key,
     * so a genuine copy and one that somebody made with the leaked key look the same here.
     */
    LEAKED_SIGNER,

    /** The hardware does not say how the system was started, whatever the system says of it. */
    STATE_NOT_TOLD,

    /** This phone could not read its own list of roots, withdrawn keys or signers, or its copy of the app is damaged. */
    FAILED_HERE,
}
