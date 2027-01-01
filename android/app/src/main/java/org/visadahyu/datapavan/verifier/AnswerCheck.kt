package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AppSigning
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.AttestationFields
import org.visadahyu.datapavan.audit.AttestationTrust
import org.visadahyu.datapavan.audit.HardwareCheck
import org.visadahyu.datapavan.audit.SignatureVerdict
import org.visadahyu.datapavan.verifier.RecordParts.bytes
import org.visadahyu.datapavan.verifier.RecordParts.hex
import java.io.ByteArrayInputStream
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec
import java.util.Date

/**
 * The check of the answer that another phone gave to this one's question (ADR 0071, decision 6). It gives what that phone's secure hardware says of how
 * the system was started, or why the check could not be made ([WhyNot]). It never judges whether the phone is safe, and compares nothing with what is
 * remembered but the lasting key itself: the rest is [Told]'s.
 *
 * In this order, so that nothing is taken from an answer before what vouches for it was checked: the answer's form; each
 * certificate's signature up to one of Google's roots, the list of withdrawn keys and the dates, by the rules of the phone's
 * own check ([AttestationChain]); the digits, which the hardware signed; that it was hardware; and that a genuine Datapavan of
 * the edition that the answer names asked for the key.
 *
 * **An answer for now only** has one key. What it may be used for and where it was made are not asked: they decide whether the certificates
 * that a key signs can be believed, and here there are none. An attestation above the leaf is refused ([WhyNot.FORGED]).
 *
 * **A first answer** has two, and the lasting key is judged first, by all of the above. It has to be made in the hardware for its one purpose
 * ([WhyNot.KEY_UNFIT]): an attest key's word is believed of the fresh key's certificate alone, since a key that may sign anything could sign any
 * statement. Then it has to vouch for the fresh key ([WhyNot.NOT_TIED]), and the two statements are held against each other ([WhyNot.TWO_STATEMENTS]).
 *
 * **A later answer** brings no lasting key. The one that this phone remembers has to vouch for the fresh key ([WhyNot.ANOTHER_KEY]), and its certificates'
 * serial numbers are held against the newest list of withdrawn keys, but their dates are not.
 *
 * It lives in this module beside the chain check and the reader of a KeyDescription, which it uses, and needs nothing of
 * Android's. **It runs in the isolated process alone** ([SecondPhoneService]), handed the lists: everything it reads is a
 * stranger's, and Android's own certificate code reads it too. It takes a bare question and knows nothing of the 30 minutes and the
 * one answer, which [Asked] holds in the app's process. A test names who may make one (SecondPhoneSourcesTest).
 */
internal class AnswerCheck(
    /** The roots and the withdrawn keys, from the data pack. */
    private val chains: () -> AttestationChain,
    /** The official signers, from the data pack: Datapavan's own are among them. */
    private val signers: () -> AppSigners,
    /** The engine's reader of an answer's inside (`NativeCore.readAnswer`). */
    private val read: (ByteArray) -> IntArray,
    /** Decodes a KeyDescription extension; null when it is malformed. */
    private val parse: (ByteArray) -> AttestationFields?,
    /** This phone's date. */
    private val now: () -> Date,
    /** Whether answers of test builds and under test roots count: a debug build alone may say so ([VerifierLab]). */
    private val testAnswersCount: Boolean,
    private val unpack: (ByteArray) -> AnswerPacking.Unpacked = AnswerPacking::unpack,
) {
    /**
     * What [answer], the codes' parts joined, says to [question]. Where nothing can be remembered of the other phone, as [recognises] says, an answer with a
     * lasting key is one of a kind to come. [known] is the lasting key that this phone remembers for the question's pair.
     */
    fun check(question: Question, answer: ByteArray, recognises: Boolean = false, known: LastingKey? = null): CheckResult {
        val (roots, official) = try {
            chains() to signers()
        } catch (_: Exception) {
            return CheckResult.NotMade(WhyNot.FAILED_HERE)
        }
        return try {
            Judge(question, roots, official).result(answer, recognises, known)
        } catch (refused: Refused) {
            refused.result
        } catch (_: AnswerPacking.NoDictionary) {
            CheckResult.NotMade(WhyNot.FAILED_HERE)
        } catch (_: Exception) {
            // Whatever the readers make of a stranger's bytes, it is not a result.
            CheckResult.NotMade(WhyNot.UNREADABLE)
        }
    }

    /** The check ends here, without a result. */
    private class Refused(val result: CheckResult.NotMade) : Exception() {
        constructor(why: WhyNot) : this(CheckResult.NotMade(why))
    }

    /** What the hardware states of one key, once what vouches for the statement was checked; [genuine] where a release's Datapavan asked for it. */
    private class Stated(val fields: AttestationFields, val genuine: Boolean)

    /** One answer's check: what is refused is thrown. */
    private inner class Judge(private val question: Question, private val roots: AttestationChain, private val official: AppSigners) {
        fun result(answer: ByteArray, recognises: Boolean, known: LastingKey?): CheckResult {
            val bytes = when (val unpacked = unpack(answer)) {
                is AnswerPacking.Unpacked.Inside -> unpacked.bytes
                is AnswerPacking.Unpacked.OtherFormat -> throw Refused(CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = unpacked.format))
                AnswerPacking.Unpacked.Unreadable -> throw Refused(WhyNot.UNREADABLE)
            }
            val inside = (AnswerInside.read(bytes, read(bytes)) as? AnswerInside.Read.Whole)?.inside ?: throw Refused(WhyNot.UNREADABLE)
            val tie = inside.tie
            if (tie != null && !recognises) throw Refused(WhyNot.KIND_TO_COME)
            val fresh = certificates(inside.certificates)
            val lasting = tie?.lasting?.let(::certificates)
            return when {
                tie == null -> vouched(fresh).let { testKey -> facts(inside.edition, stated(fresh[0], Question.Role.FRESH, inside.edition, testKey), testKey, null) }
                lasting != null -> first(inside.edition, fresh, tie, lasting)
                else -> later(inside.edition, fresh, tie, known ?: throw Refused(WhyNot.NOTHING_REMEMBERED))
            }
        }

        /** A first answer: both keys' statements, and the lasting key that this phone may remember. */
        private fun first(edition: AnswerEdition, fresh: List<X509Certificate>, tie: AnswerInside.Tie, lasting: List<X509Certificate>): CheckResult {
            val testKey = vouched(lasting)
            val key = lasting[0].publicKey
            val publicKey = hex(key.encoded)
            val ofLasting = stated(lasting[0], Question.Role.LASTING, edition, testKey)
            if (!LastingKey.isP256(publicKey)) throw Refused(WhyNot.KEY_UNFIT)
            fit(ofLasting, if (tie.way == Way.ATTESTS) ATTEST else SIGN)
            val freshTestKey = if (tie.way == Way.ATTESTS) testKey else vouched(fresh)
            if (!ties(key, tie, fresh[0])) throw Refused(WhyNot.NOT_TIED)
            val ofFresh = stated(fresh[0], Question.Role.FRESH, edition, freshTestKey)
            fit(ofFresh, SIGN)
            if (said(ofLasting.fields) != said(ofFresh.fields)) throw Refused(WhyNot.TWO_STATEMENTS)
            val serials = roots.serials(lasting)
            require(serials.all(LastingKey::isSerial))
            return facts(edition, ofFresh, testKey || freshTestKey, CheckResult.Tied.New(LastingKey(tie.way, publicKey, serials, testKey)))
        }

        /** A later answer: the fresh key's statement, by the word of the lasting key [known]. */
        private fun later(edition: AnswerEdition, fresh: List<X509Certificate>, tie: AnswerInside.Tie, known: LastingKey): CheckResult {
            if (known.test && !testAnswersCount) throw Refused(WhyNot.TEST_KEY)
            if (tie.way != known.way) throw Refused(WhyNot.ANOTHER_KEY)
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes(known.publicKey)))
            // Where the lasting key signs, Google's root vouches for the fresh one by itself: the digits are looked at first, so that an older answer is told as one.
            val testKey = if (tie.way == Way.SIGNS) vouched(fresh).also { stated(fresh[0], Question.Role.FRESH, edition, it) } else known.test
            if (!ties(key, tie, fresh[0])) throw Refused(WhyNot.ANOTHER_KEY)
            if (roots.withdrawn(known.serials)) throw Refused(WhyNot.WITHDRAWN)
            val stated = stated(fresh[0], Question.Role.FRESH, edition, testKey)
            fit(stated, SIGN)
            return facts(edition, stated, testKey || known.test, CheckResult.Tied.Known)
        }

        /** Whether the lasting [key] vouches for the [fresh] one in its way: by its signature on that one's certificate, or on the whole answer to this question. */
        private fun ties(key: PublicKey, tie: AnswerInside.Tie, fresh: X509Certificate): Boolean = try {
            when (tie.way) {
                Way.ATTESTS -> fresh.verify(key).let { true }
                Way.SIGNS -> Signature.getInstance("SHA256withECDSA").run {
                    initVerify(key)
                    update(question.signed(tie.signed))
                    verify(requireNotNull(tie.signature))
                }
            }
        } catch (_: GeneralSecurityException) {
            false
        }

        /** Whether a test's root vouches for [chain], where such a one counts; refuses every chain that none of Google's vouches for. */
        private fun vouched(chain: List<X509Certificate>): Boolean {
            if (chain.all { it.getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID) == null }) throw Refused(WhyNot.NO_HARDWARE)
            val trust = roots.trustWithoutRoot(chain, now())
            val testKey = trust == AttestationTrust.SOFTWARE_ROOT || trust == AttestationTrust.TEST_ROOT
            whyNot(trust)?.let { why ->
                val aged = why == WhyNot.OTHER_ROOT || why == WhyNot.BROKEN_CHAIN
                if (!testKey || !testAnswersCount) throw Refused(CheckResult.NotMade(why, roots.revocationListDate.takeIf { aged }))
            }
            return testKey
        }

        /** What [leaf] states of the key of [role], for this question, from the hardware, and for a genuine Datapavan of the [edition] that the answer names. */
        private fun stated(leaf: X509Certificate, role: Question.Role, edition: AnswerEdition, testKey: Boolean): Stated {
            val extension = leaf.getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID) ?: throw Refused(WhyNot.NO_HARDWARE)
            val fields = parse(extension) ?: throw Refused(WhyNot.UNREADABLE)
            if (!fields.challenge.contentEquals(question.challenge(role))) throw Refused(WhyNot.ANOTHER_QUESTION)
            if (fields.securityLevel !in 1..2 && !testKey) throw Refused(WhyNot.NO_HARDWARE)

            // The parser tells the package and the signer together, or neither.
            val packageName = fields.applicationPackage ?: throw Refused(WhyNot.APP_NOT_TOLD)
            if (packageName != edition.packageName) throw Refused(WhyNot.ANOTHER_APP)
            val signing = AppSigning(listOfNotNull(fields.applicationSigner), history = emptyList(), debug = false)
            val signer = official.judge(packageName, signing, fresh = true)
            if (signer is SignatureVerdict.Compromised) throw Refused(WhyNot.LEAKED_SIGNER)
            val genuine = signer is SignatureVerdict.Genuine
            if (!genuine && !testAnswersCount) throw Refused(WhyNot.ANOTHER_SIGNER)
            return Stated(fields, genuine)
        }

        /** Refuses a key that may do more than its one [purpose], or that the hardware does not say it made. */
        private fun fit(stated: Stated, purpose: Int) {
            if (stated.fields.solePurpose != purpose || !stated.fields.generated) throw Refused(WhyNot.KEY_UNFIT)
        }

        private fun facts(edition: AnswerEdition, stated: Stated, testKey: Boolean, tied: CheckResult.Tied?): CheckResult.Facts {
            val fields = stated.fields
            // The three stand together in the hardware's list, or none is told (`attestation.rs`, the root of trust).
            val locked = fields.deviceLocked ?: throw Refused(WhyNot.STATE_NOT_TOLD)
            val boot = fields.verifiedBoot ?: throw Refused(WhyNot.STATE_NOT_TOLD)
            val bootKey = fields.verifiedBootKey ?: throw Refused(WhyNot.STATE_NOT_TOLD)
            val manufacturer = fields.manufacturer
            val model = fields.model
            // As the phone's own check has it: before KeyMint it may be the system's words, echoed (ADR 0056, decision 2).
            val modelConfirmed = fields.securityLevel in 1..2 && fields.attestationVersion >= HardwareCheck.KEYMINT_ATTESTATION
            return CheckResult.Facts(
                edition = edition,
                chip = fields.securityLevel == 2,
                deviceLocked = locked,
                verifiedBoot = boot,
                bootKey = hex(bootKey),
                bootHash = fields.verifiedBootHash?.let(::hex),
                osVersion = fields.osVersion,
                osPatchLevel = fields.osPatchLevel,
                vendorPatchLevel = fields.vendorPatchLevel,
                bootPatchLevel = fields.bootPatchLevel,
                model = if (modelConfirmed && manufacturer != null && model != null) CheckResult.Model(manufacturer, model) else null,
                withdrawnKeysOf = roots.revocationListDate,
                test = testKey || !stated.genuine,
                tied = tied,
            )
        }
    }

    /** What one phone says the same of both its keys (decision 6): where it was made, how the system was started and which one it is, and the app that asked. */
    private fun said(fields: AttestationFields): List<Any?> = listOf(
        fields.securityLevel, fields.deviceLocked, fields.verifiedBoot, fields.verifiedBootKey?.let(::hex), fields.verifiedBootHash?.let(::hex), fields.osVersion,
        fields.osPatchLevel, fields.vendorPatchLevel, fields.bootPatchLevel, fields.applicationPackage, fields.applicationSigner,
    )

    /** Why a chain with this verdict makes no check, or null for one that leads to Google's root. */
    private fun whyNot(trust: AttestationTrust): WhyNot? = when (trust) {
        AttestationTrust.GOOGLE_ROOT -> null
        AttestationTrust.OTHER_ROOT -> WhyNot.OTHER_ROOT
        AttestationTrust.BROKEN_CHAIN -> WhyNot.BROKEN_CHAIN
        AttestationTrust.REVOKED -> WhyNot.WITHDRAWN
        AttestationTrust.FORGED -> WhyNot.FORGED
        AttestationTrust.OUT_OF_DATE -> WhyNot.OUT_OF_DATE
        AttestationTrust.SOFTWARE_ROOT, AttestationTrust.TEST_ROOT -> WhyNot.TEST_KEY
    }

    /** The certificates whose DER each of [ders] is, and nothing else: Android's reader also takes other forms, and leaves what follows. */
    private fun certificates(ders: List<ByteArray>): List<X509Certificate> = ders.map { der ->
        val read = try {
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as? X509Certificate
        } catch (_: CertificateException) {
            null
        }
        read?.takeIf { it.encoded.contentEquals(der) } ?: throw Refused(WhyNot.UNREADABLE)
    }

    private companion object {
        /** KeyMint's numbers for the two purposes (`KeyPurpose.aidl`). */
        const val SIGN = 2
        const val ATTEST = 7
    }
}
