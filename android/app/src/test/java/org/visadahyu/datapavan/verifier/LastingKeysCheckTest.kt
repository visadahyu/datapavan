package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AttestationChain
import java.io.File
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.LocalDate
import java.util.Date

/**
 * The check of answers that are tied to a lasting key (ADR 0071, decision 6), a first one and a later one, in both ways of the key: made by the tests' own phones under a root of the
 * tests' own, each forgery refused for its own reason.
 */
class LastingKeysCheckTest {
    private val google = MadeCertificates.root()
    private val phone = MadeCertificates.factoryPhone(google)
    private val question = MadeStatements.QUESTION
    private val signers = File("../../data/app-signers").let { AppSigners.parse(File(it, "apps.tsv").readText(), File(it, "signers.tsv").readText()) }

    private fun trusted(vararg withdrawn: BigInteger) = AttestationChain(listOf(google.certificate), withdrawn.map { it.toString(16) }.toSet(), LocalDate.of(2026, 12, 30))

    private fun checker(withdrawn: List<BigInteger> = emptyList(), now: Date = MadeCertificates.TODAY, testAnswersCount: Boolean = false) =
        AnswerCheck({ trusted(*withdrawn.toTypedArray()) }, { signers }, EngineStandIn::readAnswer, MadeStatements::parse, { now }, testAnswersCount)

    private fun sign(key: KeyPair, bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(key.private)
        update(bytes)
        sign()
    }

    private fun List<X509Certificate>.ders() = map { it.encoded }

    /** The certificate of a fresh key of which [statement] says what it says, signed by [lasting]. */
    private fun under(lasting: Authority, statement: String) = MadeCertificates.leaf(MadeStatements.of(statement).extension(), MadeCertificates.newKeys(), lasting)

    private fun packed(inside: ByteArray?) = AnswerPacking.pack(requireNotNull(inside))

    /** A first answer whose lasting key attests: its own statement, and the fresh key's, by name. */
    private fun firstAttested(
        lasting: String = "an attest key", fresh: String = "basic", phone: MadeCertificates.Phone = this.phone, edition: AnswerEdition = AnswerEdition.BASIC,
        key: Authority = phone.lasting(MadeStatements.of(lasting)), signer: Authority = key,
    ) = packed(AnswerInside.write(edition, Way.ATTESTS, listOf(under(signer, fresh).encoded), phone.chain(key).dropLast(1).ders()) { throw AssertionError("an attest key signs no answer") })

    /** One whose lasting key signs, as [signer] does it over what it is given for [question]. */
    private fun firstSigned(
        lasting: String = "the lasting key's challenge", fresh: String = "basic", phone: MadeCertificates.Phone = this.phone, freshPhone: MadeCertificates.Phone = phone,
        key: Authority = phone.lasting(MadeStatements.of(lasting)), signer: KeyPair = key.keys, question: Question = this.question, format: Int = AnswerPacking.FORMAT,
    ) = packed(
        AnswerInside.write(AnswerEdition.BASIC, Way.SIGNS, freshPhone.attest(MadeStatements.of(fresh)).dropLast(1).ders(), phone.chain(key).dropLast(1).ders()) { sign(signer, question.signed(it, format)) },
    )

    private fun result(answer: ByteArray, checker: AnswerCheck = checker(), known: LastingKey? = null, question: Question = this.question) = checker.check(question, answer, recognises = true, known = known)
    private fun why(answer: ByteArray, checker: AnswerCheck = checker(), known: LastingKey? = null, question: Question = this.question) =
        (result(answer, checker, known, question) as? CheckResult.NotMade)?.why ?: throw AssertionError("a result: ${result(answer, checker, known, question)}")

    private val sound = CheckResult.Facts(
        edition = AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa".repeat(32), bootHash = "bb".repeat(32), osVersion = 160_000,
        osPatchLevel = 202_612, vendorPatchLevel = 202_611, bootPatchLevel = 202_610, model = CheckResult.Model("Google", "Pixel 9 Pro"),
        withdrawnKeysOf = LocalDate.of(2026, 12, 30), test = false,
    )

    private fun lastingKey(way: Way, key: Authority, phone: MadeCertificates.Phone = this.phone, test: Boolean = false) =
        LastingKey(way, MadeStatements.hex(key.keys.public.encoded), phone.chain(key).map { it.serialNumber.toString(16) }, test)

    @Test
    fun `a first answer tells the facts and the key that may be remembered`() {
        for (made in listOf(phone, MadeCertificates.remotePhone(google), MadeCertificates.plainPhone(google))) {
            val attests = made.lasting(MadeStatements.of("an attest key"))
            assertEquals(sound.copy(tied = CheckResult.Tied.New(lastingKey(Way.ATTESTS, attests, made))), result(firstAttested(phone = made, key = attests)))
            val signs = made.lasting(MadeStatements.of("the lasting key's challenge"))
            assertEquals(sound.copy(tied = CheckResult.Tied.New(lastingKey(Way.SIGNS, signs, made))), result(firstSigned(phone = made, key = signs)))
        }
        val chip = phone.lasting(MadeStatements.of("an attest key in the chip"))
        assertEquals(sound.copy(chip = true, tied = CheckResult.Tied.New(lastingKey(Way.ATTESTS, chip))), result(firstAttested(key = chip, fresh = "secure chip")))
    }

    /** What an unlocked phone answers is told, as at every check; that it is not remembered is RememberedPhones' to hold. */
    @Test
    fun `a page without a memory is told of no lasting key, whatever the answer holds`() {
        for (answer in listOf(firstAttested(), firstSigned(), laterAttested(), laterSigned(), firstAttested("an attest key that signs too"))) {
            assertEquals(CheckResult.NotMade(WhyNot.KIND_TO_COME), checker().check(question, answer))
        }
        // And one for now only is the same to a phone that could remember it.
        val answer = packed(AnswerInside.write(AnswerEdition.BASIC, phone.attest(MadeStatements.of("basic")).dropLast(1).ders()))
        assertEquals(sound, result(answer))
        assertEquals(sound, result(answer, known = lastingKey(Way.ATTESTS, attests)))
    }

    /** An attest key's word is believed of the key that it attests because it can do nothing else: with another purpose its owner could sign any statement. */
    @Test
    fun `a lasting key that may do more, or was not made in the hardware, is refused`() {
        for (name in listOf("an attest key that signs too", "the lasting key's challenge", "an attest key by the system's word", "an attest key that was brought in", "an attest key of no told origin")) {
            assertEquals(name, WhyNot.KEY_UNFIT, why(firstAttested(name)))
        }
        for (name in listOf("an attest key", "an attest key that signs too", "a signing key that was brought in")) assertEquals(name, WhyNot.KEY_UNFIT, why(firstSigned(name)))
        for (name in listOf("a fresh key that signs and attests", "a fresh key that was brought in")) {
            assertEquals(name, WhyNot.KEY_UNFIT, why(firstAttested(fresh = name)))
            assertEquals(name, WhyNot.KEY_UNFIT, why(firstSigned(fresh = name)))
        }
        // A key of another kind than Datapavan makes, which would be given to Android's cryptography at every later check.
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertEquals(WhyNot.KEY_UNFIT, why(firstSigned(key = phone.lasting(MadeStatements.of("the lasting key's challenge"), rsa), signer = MadeCertificates.newKeys())))
    }

    @Test
    fun `a fresh key that the lasting one does not vouch for is refused`() {
        val other = phone.lasting(MadeStatements.of("an attest key"))
        assertEquals(WhyNot.NOT_TIED, why(firstAttested(signer = other)))
        // By the key above, as if the two were the same kind.
        assertEquals(WhyNot.NOT_TIED, why(firstAttested(signer = phone.above.first())))
        assertEquals(WhyNot.NOT_TIED, why(firstSigned(signer = MadeCertificates.newKeys())))
        // Signed for other digits, and over another answer.
        assertEquals(WhyNot.NOT_TIED, why(firstSigned(question = MadeStatements.OTHER_QUESTION)))
        // And as an answer in another format, whose byte whoever passes it on can change.
        assertEquals(WhyNot.NOT_TIED, why(firstSigned(format = 2)))
        val key = phone.lasting(MadeStatements.of("the lasting key's challenge"))
        val chains = phone.attest(MadeStatements.of("basic")).dropLast(1).ders() to phone.chain(key).dropLast(1).ders()
        val another = AnswerInside.write(AnswerEdition.PLAY, Way.SIGNS, chains.first, chains.second) { sign(key.keys, question.signed(it)) }.let(::requireNotNull).also { it[1] = 1 }
        assertEquals(WhyNot.NOT_TIED, why(packed(another)))
        // Bytes that are no signature at all.
        assertEquals(WhyNot.NOT_TIED, why(packed(AnswerInside.write(AnswerEdition.BASIC, Way.SIGNS, chains.first, chains.second) { byteArrayOf(1) })))
    }

    /** Each value of decision 6, and each alone. */
    @Test
    fun `two statements that one phone does not give are refused`() {
        assertEquals(10, MadeStatements.OTHERWISE.size)
        for (value in MadeStatements.OTHERWISE.keys) assertEquals(value, WhyNot.TWO_STATEMENTS, why(firstAttested("an attest key, with another $value")))
        // The app's signer too: both are Google Play's own, of two times.
        fun play(lasting: String) = firstAttested(lasting, "play", edition = AnswerEdition.PLAY)
        assertTrue(result(play("Play's attest key")) is CheckResult.Facts)
        assertEquals(WhyNot.TWO_STATEMENTS, why(play("Play's attest key by its other signer")))
        // Where the lasting key signs, the fresh one could be another phone's, sound for itself.
        assertEquals(WhyNot.TWO_STATEMENTS, why(firstSigned("a signing key in the chip")))
        assertEquals(WhyNot.TWO_STATEMENTS, why(firstSigned(fresh = "a system of its own", freshPhone = MadeCertificates.factoryPhone(google))))
    }

    @Test
    fun `the lasting key's statement is held to every rule of a fresh one's`() {
        assertEquals(WhyNot.ANOTHER_QUESTION, why(firstAttested("another question's attest key")))
        // A fresh key's statement never passes for a lasting one's, nor the other way round.
        assertEquals(WhyNot.ANOTHER_QUESTION, why(firstAttested("an attest key of a fresh key's challenge")))
        assertEquals(WhyNot.ANOTHER_QUESTION, why(firstAttested(fresh = "the lasting key's challenge")))
        assertEquals(WhyNot.ANOTHER_QUESTION, why(firstAttested(fresh = "another question")))
        assertEquals(WhyNot.ANOTHER_APP, why(firstAttested("another app's attest key")))
        assertEquals(WhyNot.ANOTHER_APP, why(firstAttested(fresh = "another app")))
        assertEquals(WhyNot.NO_HARDWARE, why(firstAttested("an attest key in software")))
        assertEquals(WhyNot.NO_HARDWARE, why(firstAttested(fresh = "software")))
        assertEquals(WhyNot.STATE_NOT_TOLD, why(firstAttested("an attest key, with another state", "the state by the system alone")))
        // And its certificates to every rule of a chain.
        assertEquals(WhyNot.BROKEN_CHAIN, why(firstAttested(phone = MadeCertificates.factoryPhone(MadeCertificates.root()))))
        assertEquals(WhyNot.OTHER_ROOT, why(firstAttested(phone = MadeCertificates.factoryPhone(MadeCertificates.root(MadeCertificates.MAKERS_ROOT)))))
        assertEquals(WhyNot.TEST_KEY, why(firstAttested(phone = MadeCertificates.factoryPhone(MadeCertificates.root(MadeCertificates.TEST_ROOT)))))
        assertEquals(WhyNot.OUT_OF_DATE, why(firstAttested(phone = MadeCertificates.remotePhone(google, until = Instant.parse("2026-12-20T00:00:00Z")))))
        val key = phone.lasting(MadeStatements.of("an attest key"))
        for (certificate in phone.chain(key).dropLast(1)) assertEquals(WhyNot.WITHDRAWN, why(firstAttested(key = key), checker(listOf(certificate.serialNumber))))
        // A fresh key's certificates, where it has its own, no less.
        assertEquals(WhyNot.BROKEN_CHAIN, why(firstSigned(freshPhone = MadeCertificates.factoryPhone(MadeCertificates.root()))))
        assertEquals(WhyNot.TEST_KEY, why(firstSigned(freshPhone = MadeCertificates.factoryPhone(MadeCertificates.root(MadeCertificates.AOSP_ROOT)))))
    }

    /** A lasting key below another key's attestation, and a certificate without any. */
    @Test
    fun `a lasting key's certificate below an attested key is forged`() {
        val keys = MadeCertificates.newKeys()
        val sound = phone.attest(MadeStatements.of("another question"), keys).dropLast(1)
        val forged = Authority(sound[0].subjectX500Principal.encoded, MadeCertificates.newKeys(), sound[0]).let {
            MadeCertificates.leaf(MadeStatements.of("an attest key").extension(), it.keys, Authority(it.name, keys, sound[0])) to it.keys
        }
        val signer = Authority(forged.first.subjectX500Principal.encoded, forged.second, forged.first)
        assertEquals(WhyNot.FORGED, why(packed(AnswerInside.write(AnswerEdition.BASIC, Way.ATTESTS, listOf(under(signer, "basic").encoded), (listOf(forged.first) + sound).ders()) { it })))
        val bare = MadeCertificates.leaf(null, MadeCertificates.newKeys(), attests)
        assertEquals(WhyNot.NO_HARDWARE, why(packed(AnswerInside.write(AnswerEdition.BASIC, Way.ATTESTS, listOf(bare.encoded), phone.chain(attests).dropLast(1).ders()) { it })))
    }

    private val attests = phone.lasting(MadeStatements.of("an attest key"))
    private val signs = phone.lasting(MadeStatements.of("the lasting key's challenge"))
    private val later = MadeStatements.OTHER_QUESTION

    private fun laterAttested(fresh: String = "another question", signer: Authority = attests, edition: AnswerEdition = AnswerEdition.BASIC) =
        packed(AnswerInside.write(edition, Way.ATTESTS, listOf(under(signer, fresh).encoded), null) { throw AssertionError("an attest key signs no answer") })

    private fun laterSigned(fresh: String = "another question", signer: KeyPair = signs.keys, phone: MadeCertificates.Phone = this.phone, question: Question = later, format: Int = AnswerPacking.FORMAT) =
        packed(AnswerInside.write(AnswerEdition.BASIC, Way.SIGNS, phone.attest(MadeStatements.of(fresh)).dropLast(1).ders(), null) { sign(signer, question.signed(it, format)) })

    private fun laterResult(answer: ByteArray, known: LastingKey?, checker: AnswerCheck = checker()) = result(answer, checker, known, later)
    private fun laterWhy(answer: ByteArray, known: LastingKey?, checker: AnswerCheck = checker()) = why(answer, checker, known, later)

    private val knownAttests = lastingKey(Way.ATTESTS, attests)
    private val knownSigns = lastingKey(Way.SIGNS, signs)

    @Test
    fun `a later answer is believed by the word of the key that is remembered`() {
        val same = sound.copy(tied = CheckResult.Tied.Known)
        assertEquals(same, laterResult(laterAttested(), knownAttests))
        assertEquals(same, laterResult(laterSigned(), knownSigns))
        assertEquals(same.copy(chip = true), laterResult(laterAttested("another question, in the chip"), knownAttests))
        // What changed since is told as it is: what it is beside the memory is for others.
        assertEquals(same.copy(deviceLocked = false, verifiedBoot = 2, bootKey = "00".repeat(32)), laterResult(laterAttested("another question, unlocked"), knownAttests))
        assertEquals(same.copy(osPatchLevel = 202_701, bootHash = "dd".repeat(32)), laterResult(laterSigned("another question, after an update"), knownSigns))
    }

    @Test
    fun `a later answer by another key is not taken for the one that is remembered`() {
        for (other in listOf(phone.lasting(MadeStatements.of("an attest key")), phone.above.first())) assertEquals(WhyNot.ANOTHER_KEY, laterWhy(laterAttested(signer = other), knownAttests))
        assertEquals(WhyNot.ANOTHER_KEY, laterWhy(laterSigned(signer = MadeCertificates.newKeys()), knownSigns))
        assertEquals(WhyNot.ANOTHER_KEY, laterWhy(laterSigned(format = 2), knownSigns))
        // The remembered key in the other way: what a signing key signed is never believed as an attestation.
        assertEquals(WhyNot.ANOTHER_KEY, laterWhy(laterAttested(signer = signs), knownSigns))
        assertEquals(WhyNot.ANOTHER_KEY, laterWhy(laterSigned(signer = attests.keys), knownAttests))
        // Nothing is remembered for these digits.
        for (answer in listOf(laterAttested(), laterSigned())) assertEquals(WhyNot.NOTHING_REMEMBERED, laterWhy(answer, null))
    }

    @Test
    fun `a later answer is held to the rules of every answer`() {
        assertEquals(WhyNot.ANOTHER_QUESTION, laterWhy(laterAttested("basic"), knownAttests))
        // An older answer of the same phone, whose signature is for the older digits, is told as one.
        assertEquals(WhyNot.ANOTHER_QUESTION, laterWhy(laterSigned("basic", question = question), knownSigns))
        assertEquals(WhyNot.ANOTHER_APP, laterWhy(laterAttested("another question, in Advanced"), knownAttests))
        assertEquals(WhyNot.NO_HARDWARE, laterWhy(laterAttested("another question, in software"), knownAttests))
        assertEquals(WhyNot.KEY_UNFIT, laterWhy(laterAttested("another question, by a fresh key that attests"), knownAttests))
        assertEquals(WhyNot.KEY_UNFIT, laterWhy(laterSigned("another question, by a fresh key that attests"), knownSigns))
        // Where the lasting key signs, the fresh one has certificates of Google's, with all their rules.
        assertEquals(WhyNot.OUT_OF_DATE, laterWhy(laterSigned(phone = MadeCertificates.remotePhone(google, until = Instant.parse("2026-12-20T00:00:00Z"))), knownSigns))
        assertEquals(WhyNot.BROKEN_CHAIN, laterWhy(laterSigned(phone = MadeCertificates.factoryPhone(MadeCertificates.root())), knownSigns))
    }

    /** Google's short-lived certificates run out within weeks; without this a phone that cannot reach Google could not be checked again. */
    @Test
    fun `the lasting key's certificates are held against a newer list and not against their dates`() {
        val years = Date.from(Instant.parse("2029-06-01T00:00:00Z"))
        assertEquals(sound.copy(tied = CheckResult.Tied.Known), laterResult(laterAttested(), knownAttests, checker(now = years)))
        assertEquals(5 - 1, knownAttests.serials.size)
        for ((answer, known) in listOf(laterAttested() to knownAttests, laterSigned() to knownSigns)) {
            // Each of them, the root's too. The fresh key's own chain shares those above with a signing key's here, and is refused for the same.
            for (serial in known.serials) assertEquals(WhyNot.WITHDRAWN, laterWhy(answer, known, checker(listOf(BigInteger(serial, 16)))))
        }
        // The lasting key's alone, where the fresh one came by another way.
        val remote = MadeCertificates.remotePhone(google)
        assertEquals(WhyNot.WITHDRAWN, laterWhy(laterSigned(phone = remote), knownSigns, checker(listOf(BigInteger(knownSigns.serials[1], 16)))))
        // That way itself, from a factory's certificates to Google's service and back, is told by nothing.
        assertEquals(sound.copy(tied = CheckResult.Tied.Known), laterResult(laterSigned(phone = remote), knownSigns))
    }

    /** What an emulator's key vouches for counts where the lab lets it, and is marked; a release build does not take a memory from there either. */
    @Test
    fun `a test phone's lasting key is a test's for ever`() {
        val debug = checker(testAnswersCount = true)
        val emulator = MadeCertificates.plainPhone(MadeCertificates.root(MadeCertificates.TEST_ROOT))
        val key = emulator.lasting(MadeStatements.of("an attest key in software"))
        // The root is not one of this phone's, so its serial number is not known either.
        val known = LastingKey(Way.ATTESTS, MadeStatements.hex(key.keys.public.encoded), emulator.chain(key).dropLast(1).map { it.serialNumber.toString(16) }, test = true)
        assertEquals(sound.copy(model = null, test = true, tied = CheckResult.Tied.New(known)), result(firstAttested(fresh = "software", phone = emulator, key = key), debug))
        assertEquals(WhyNot.TEST_KEY, why(firstAttested(fresh = "software", phone = emulator, key = key)))
        val answer = laterAttested("another question, in software", key)
        assertEquals(sound.copy(model = null, test = true, tied = CheckResult.Tied.Known), laterResult(answer, known, debug))
        assertEquals(WhyNot.TEST_KEY, laterWhy(answer, known))
        // Software under a key of Google's own is refused in a debug build too, and a hardware's statement under a test's key stays a test's.
        assertEquals(WhyNot.NO_HARDWARE, laterWhy(laterAttested("another question, in software"), knownAttests, debug))
        assertEquals(true, (laterResult(laterAttested(signer = key), known, debug) as CheckResult.Facts).test)
    }

    @Test
    fun `only the keys that Datapavan makes are of the form that is remembered`() {
        val hex = MadeStatements.hex(MadeCertificates.newKeys().public.encoded)
        assertTrue(LastingKey.isP256(hex))
        for (other in listOf("", hex.dropLast(2), hex + "00", hex.uppercase(), "31" + hex.drop(2), hex.dropLast(1) + "g")) assertEquals(other, false, LastingKey.isP256(other))
        for (serial in listOf("1", "-7f", "a".repeat(64))) assertTrue(serial, LastingKey.isSerial(serial))
        for (other in listOf("", "-", "0x1", "A", " 1", "a".repeat(65))) assertEquals(other, false, LastingKey.isSerial(other))
    }
}
