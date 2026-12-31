package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AppSigning
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.AttestationFields
import org.visadahyu.datapavan.audit.AttestationTrust
import org.visadahyu.datapavan.audit.HardwareCheck
import org.visadahyu.datapavan.audit.SignatureVerdict
import java.io.ByteArrayInputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale

/**
 * The check of the answer that another phone gave to this one's question (ADR 0071, decision 6, "In every answer"), for an
 * answer "for now only". It gives what that phone's secure hardware says of how the system was started, or why the check could
 * not be made ([WhyNot]). It never judges whether the phone is safe.
 *
 * In this order, so that nothing is taken from an answer before what vouches for it was checked: the answer's form; each
 * certificate's signature up to one of Google's roots, the list of withdrawn keys and the dates, by the rules of the phone's
 * own check ([AttestationChain]); the digits, which the hardware signed; that it was hardware; and that a genuine Datapavan of
 * the edition that the answer names asked for the key.
 *
 * What a key may be used for and where it was made are not asked here. They decide whether the certificates that a key signs can
 * be believed, and an answer "for now only" has none: an attestation above the leaf is refused ([WhyNot.FORGED]).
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
    /** What [answer], the codes' parts joined, says to [question]. */
    fun check(question: Question, answer: ByteArray): CheckResult {
        val (roots, official) = try {
            chains() to signers()
        } catch (_: Exception) {
            return CheckResult.NotMade(WhyNot.FAILED_HERE)
        }
        return try {
            check(question, answer, roots, official)
        } catch (_: AnswerPacking.NoDictionary) {
            CheckResult.NotMade(WhyNot.FAILED_HERE)
        } catch (_: Exception) {
            // Whatever the readers make of a stranger's bytes, it is not a result.
            CheckResult.NotMade(WhyNot.UNREADABLE)
        }
    }

    private fun check(question: Question, answer: ByteArray, roots: AttestationChain, official: AppSigners): CheckResult {
        val bytes = when (val unpacked = unpack(answer)) {
            is AnswerPacking.Unpacked.Inside -> unpacked.bytes
            is AnswerPacking.Unpacked.OtherFormat -> return CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = unpacked.format)
            AnswerPacking.Unpacked.Unreadable -> return CheckResult.NotMade(WhyNot.UNREADABLE)
        }
        val inside = when (val whole = AnswerInside.read(bytes, read(bytes))) {
            is AnswerInside.Read.Whole -> whole.inside
            AnswerInside.Read.KindToCome -> return CheckResult.NotMade(WhyNot.KIND_TO_COME)
            AnswerInside.Read.Refused -> return CheckResult.NotMade(WhyNot.UNREADABLE)
        }
        val chain = inside.certificates.map { certificate(it) ?: return CheckResult.NotMade(WhyNot.UNREADABLE) }
        if (chain.all { it.getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID) == null }) return CheckResult.NotMade(WhyNot.NO_HARDWARE)

        val trust = roots.trustWithoutRoot(chain, now())
        val testKey = trust == AttestationTrust.SOFTWARE_ROOT || trust == AttestationTrust.TEST_ROOT
        whyNot(trust)?.let { why ->
            val aged = why == WhyNot.OTHER_ROOT || why == WhyNot.BROKEN_CHAIN
            if (!testKey || !testAnswersCount) return CheckResult.NotMade(why, roots.revocationListDate.takeIf { aged })
        }

        val fields = parse(chain[0].getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID)) ?: return CheckResult.NotMade(WhyNot.UNREADABLE)
        if (!fields.challenge.contentEquals(question.challenge(Question.Role.FRESH))) return CheckResult.NotMade(WhyNot.ANOTHER_QUESTION)
        val hardware = fields.securityLevel in 1..2
        if (!hardware && !testKey) return CheckResult.NotMade(WhyNot.NO_HARDWARE)

        // The parser tells the package and the signer together, or neither.
        val packageName = fields.applicationPackage ?: return CheckResult.NotMade(WhyNot.APP_NOT_TOLD)
        if (packageName != inside.edition.packageName) return CheckResult.NotMade(WhyNot.ANOTHER_APP)
        val signing = AppSigning(listOfNotNull(fields.applicationSigner), history = emptyList(), debug = false)
        val signer = official.judge(packageName, signing, fresh = true)
        if (signer is SignatureVerdict.Compromised) return CheckResult.NotMade(WhyNot.LEAKED_SIGNER)
        val genuine = signer is SignatureVerdict.Genuine
        if (!genuine && !testAnswersCount) return CheckResult.NotMade(WhyNot.ANOTHER_SIGNER)

        // The three stand together in the hardware's list, or none is told (`attestation.rs`, the root of trust).
        val locked = fields.deviceLocked
        val boot = fields.verifiedBoot
        val bootKey = fields.verifiedBootKey
        if (locked == null || boot == null || bootKey == null) return CheckResult.NotMade(WhyNot.STATE_NOT_TOLD)
        val manufacturer = fields.manufacturer
        val model = fields.model
        // As the phone's own check has it: before KeyMint it may be the system's words, echoed (ADR 0056, decision 2).
        val modelConfirmed = hardware && fields.attestationVersion >= HardwareCheck.KEYMINT_ATTESTATION
        return CheckResult.Facts(
            edition = inside.edition,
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
            test = testKey || !genuine,
        )
    }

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

    /** The certificate whose DER [bytes] are, and nothing else: Android's reader also takes other forms, and leaves what follows. */
    private fun certificate(bytes: ByteArray): X509Certificate? = try {
        (CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as? X509Certificate)
            ?.takeIf { it.encoded.contentEquals(bytes) }
    } catch (_: CertificateException) {
        null
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }
}
