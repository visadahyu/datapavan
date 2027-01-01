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
        /** How the answer is tied to a lasting key (decision 5); null for one "for now only". */
        val tied: Tied? = null,
    ) : CheckResult

    /** What an answer that is no "for now only" showed of a lasting key, once its signatures were checked. */
    sealed interface Tied {
        /** A first answer: the [key] that this phone may remember, after a yes. */
        data class New(val key: LastingKey) : Tied

        /** A later answer, of the key that this phone remembers and had given to the check. */
        data object Known : Tied
    }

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

/** What is remembered of a lasting key of another phone (ADR 0071, decision 7): enough to know it again, and to hold its certificates against a newer list. */
data class LastingKey(
    val way: Way,
    /** Its public half, a P-256 key's SubjectPublicKeyInfo in lowercase hex. */
    val publicKey: String,
    /** The serial numbers of its certificates, the root's among them, in lowercase hex as Google's list of withdrawn keys has them. */
    val serials: List<String>,
    /** Only ever true in a debug build: its certificates lead to a test root, so what it vouches for is a test's too. */
    val test: Boolean,
) {
    companion object {
        /** The most certificates whose serial numbers are held: a chain's with its root. */
        const val MOST_SERIALS = AnswerInside.MOST_CERTIFICATES + 1

        /** Of a serial number, which has 20 bytes at the most (RFC 5280), and some room: no rule keeps a maker to it. */
        const val LONGEST_SERIAL = 64

        /** What a P-256 key's SubjectPublicKeyInfo begins with, in hex, up to the point itself. */
        private const val P256 = "3059301306072a8648ce3d020106082a8648ce3d03010703420004"
        private const val P256_DIGITS = 2 * 91

        /** Whether [hex] is a P-256 key as Datapavan makes its lasting ones, by its form: no other is remembered, or given to Android's cryptography later. */
        fun isP256(hex: String): Boolean = hex.length == P256_DIGITS && hex.startsWith(P256) && isHex(hex)

        /** A serial number as `BigInteger` writes it; some makers' are negative, since nothing fills their first byte. */
        fun isSerial(hex: String): Boolean = hex.length <= LONGEST_SERIAL && hex.removePrefix("-").let { it.isNotEmpty() && isHex(it) }

        private fun isHex(text: String) = text.all { it in '0'..'9' || it in 'a'..'f' }
    }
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

    /** An answer of a phone that wants to be recognised, where nothing can be remembered of it: on the pages until they offer that. */
    KIND_TO_COME,

    /** The answer to other digits: an older one, or another phone's. */
    ANOTHER_QUESTION,

    /** The question had its answer. */
    ANSWERED_ALREADY,

    /** The question was shown more than 30 minutes ago. */
    TOO_LATE,

    /** A certificate stands below the attested key, or an attestation above it: something other than the hardware made the statement. */
    FORGED,

    /**
     * The lasting key or the fresh one may do more than the one thing it is for, or the hardware does not say that it made it. What such a lasting key signs
     * could hold any words.
     */
    KEY_UNFIT,

    /** The lasting key that a first answer brings did not vouch for its fresh one. */
    NOT_TIED,

    /** The two statements of a first answer differ in something that one phone says the same of both its keys. */
    TWO_STATEMENTS,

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

    /** A later answer, whose lasting key this phone does not remember: nothing here can tell whose it is. */
    NOTHING_REMEMBERED,

    /** A later answer that the lasting key which this phone remembers did not vouch for. Beside what is remembered it is no failure but a phone that was not recognised (`Told`). */
    ANOTHER_KEY,

    /** What this phone remembers could not be opened, so nothing can be held against it: never told as a first check. */
    MEMORY_CLOSED,

    /** This phone could not read its own list of roots, withdrawn keys or signers, or its copy of the app is damaged. */
    FAILED_HERE,
}
