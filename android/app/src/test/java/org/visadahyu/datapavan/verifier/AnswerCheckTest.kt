package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.AttestationFields
import org.visadahyu.datapavan.audit.IntegrityFailure
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.LocalDate
import java.util.Date

/**
 * The check of another phone's answer, on answers that the tests' own phones make under a root of the tests' own, which stands in for
 * Google's. Each forgery that an answer "for now only" can have (ADR 0071, "Checks") is refused, and for its own reason.
 */
class AnswerCheckTest {
    private val google = MadeCertificates.root()
    private val phone = MadeCertificates.factoryPhone(google)

    private fun trusted(vararg withdrawn: BigInteger) =
        AttestationChain(listOf(google.certificate), withdrawn.map { it.toString(16) }.toSet(), LocalDate.of(2026, 12, 30))

    private val signers = File("../../data/app-signers").let { AppSigners.parse(File(it, "apps.tsv").readText(), File(it, "signers.tsv").readText()) }

    private fun checker(
        chains: () -> AttestationChain = { trusted() },
        signers: () -> AppSigners = { this.signers },
        parse: (ByteArray) -> AttestationFields? = MadeStatements::parse,
        now: Date = MadeCertificates.TODAY,
        testAnswersCount: Boolean = false,
        unpack: (ByteArray) -> AnswerPacking.Unpacked = AnswerPacking::unpack,
    ) = AnswerCheck(chains, signers, EngineStandIn::readAnswer, parse, { now }, testAnswersCount, unpack)

    /** An answer with [certificates], as a phone would send it whatever they are. */
    private fun answer(certificates: List<X509Certificate>, edition: AnswerEdition = AnswerEdition.BASIC): ByteArray =
        AnswerPacking.pack(requireNotNull(AnswerInside.write(edition, certificates.map { it.encoded })))

    /** The answer of [phone] whose hardware states the statement of that [name]. */
    private fun answer(name: String, phone: MadeCertificates.Phone = this.phone, edition: AnswerEdition = AnswerEdition.BASIC) =
        answer(phone.attest(MadeStatements.of(name)).dropLast(1), edition)

    private fun AnswerCheck.of(answer: ByteArray) = check(MadeStatements.QUESTION, answer)

    private fun notMade(answer: ByteArray, checker: AnswerCheck = checker()) = checker.of(answer) as CheckResult.NotMade

    private fun why(answer: ByteArray, checker: AnswerCheck = checker()): WhyNot = notMade(answer, checker).why

    private fun facts(answer: ByteArray, checker: AnswerCheck = checker()): CheckResult.Facts = checker.of(answer).let { it as? CheckResult.Facts ?: throw AssertionError("$it") }

    private val sound = CheckResult.Facts(
        edition = AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "aa".repeat(32), bootHash = "bb".repeat(32), osVersion = 160_000,
        osPatchLevel = 202_612, vendorPatchLevel = 202_611, bootPatchLevel = 202_610, model = CheckResult.Model("Google", "Pixel 9 Pro"),
        withdrawnKeysOf = LocalDate.of(2026, 12, 30), test = false,
    )

    @Test
    fun `every statement of the tests' phones is in the engine's table`() {
        assertEquals(
            MadeStatements.ALL.map { (name, statement) -> name to MadeStatements.hex(statement.extension()) },
            MadeStatements.TABLE.map { (name, row) -> name to row.first },
        )
    }

    @Test
    fun `an answer is made, carried in codes and checked`() {
        for (made in listOf(phone, MadeCertificates.remotePhone(google), MadeCertificates.plainPhone(google))) {
            val keys = FakeKeys(hasChip = true) { chip, _, challenge -> made.attest(MadeStatements.of(if (chip) "secure chip" else "basic").also { assertTrue(it.challenge.contentEquals(challenge)) }) }
            val answered = Answering(keys, AnswerEdition.BASIC, sdk = 36, failure = { IntegrityFailure.FAILED }).forNowOnly(MadeStatements.QUESTION) as Answered.Answer
            val gathering = AnswerCodes.Gathering()
            requireNotNull(AnswerCodes.part(answered.bytes)).shuffled().forEach { assertEquals(AnswerCodes.Read.NEW, gathering.add(it)) }
            val asked = Asked(MadeStatements.QUESTION) { 0 }
            val carried = requireNotNull(gathering.answer())
            assertEquals(sound.copy(chip = true), asked.take { checker().check(it, carried) })
            // The same answer twice.
            assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), asked.take { checker().check(it, carried) })
            assertEquals(emptyList<String>(), keys.aliases())
        }
    }

    @Test
    fun `the facts are the hardware's own`() {
        assertEquals(sound, facts(answer("basic")))
        assertEquals(sound.copy(chip = true), facts(answer("secure chip")))
        assertEquals(sound.copy(edition = AnswerEdition.PLAY), facts(answer("play", edition = AnswerEdition.PLAY)))
        assertEquals(sound.copy(edition = AnswerEdition.ADVANCED), facts(answer("advanced", edition = AnswerEdition.ADVANCED)))
        // An unlocked phone and one with a system of its own are facts like any other, not failures.
        assertEquals(sound.copy(deviceLocked = false, verifiedBoot = 2, bootKey = "00".repeat(32)), facts(answer("unlocked")))
        assertEquals(sound.copy(verifiedBoot = 1, bootKey = "cc".repeat(32)), facts(answer("a system of its own")))
    }

    @Test
    fun `a model is told only where the hardware confirmed it`() {
        for (name in listOf("no model", "model before KeyMint", "model without its maker", "a maker without a model")) {
            assertEquals(name, sound.copy(model = null), facts(answer(name)))
        }
    }

    @Test
    fun `a value that the system alone states is not told`() {
        assertEquals(WhyNot.STATE_NOT_TOLD, why(answer("the state by the system alone")))
        assertEquals(
            sound.copy(osVersion = null, osPatchLevel = null, vendorPatchLevel = null, bootPatchLevel = null, model = null),
            facts(answer("the rest by the system alone")),
        )
    }

    @Test
    fun `the answer to another question is refused`() {
        assertEquals(WhyNot.ANOTHER_QUESTION, why(answer("another question")))
        // The statement of a lasting key never passes for a fresh one's.
        assertEquals(WhyNot.ANOTHER_QUESTION, why(answer("the lasting key's challenge")))
        // The same answer, sound for its own question.
        assertEquals(sound, checker().check(MadeStatements.OTHER_QUESTION, answer("another question")))
    }

    @Test
    fun `a certificate below the attested key is forged`() {
        // The phone's own system asks for a sound key and signs with it a certificate that says what it likes.
        val key = MadeCertificates.newKeys()
        for (made in listOf(phone, MadeCertificates.plainPhone(google))) {
            val chain = made.attest(MadeStatements.of("another question"), key).dropLast(1)
            val signer = Authority(chain[0].subjectX500Principal.encoded, key, chain[0])
            val statement = MadeStatements.of("basic").extension()
            assertEquals(WhyNot.FORGED, why(answer(listOf(MadeCertificates.leaf(statement, MadeCertificates.newKeys(), signer)) + chain)))
            // Nor one without a statement, over the sound one's.
            assertEquals(WhyNot.FORGED, why(answer(listOf(MadeCertificates.leaf(null, MadeCertificates.newKeys(), signer)) + chain)))
        }
    }

    @Test
    fun `a chain that does not hold together is broken`() {
        val chain = phone.attest(MadeStatements.of("basic")).dropLast(1)
        val other = MadeCertificates.factoryPhone(google).attest(MadeStatements.of("basic")).dropLast(1)
        // Signed by the key of another phone of the same names, at each place; and by a root that only bears the name.
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(listOf(chain[0], other[1], other[2]))))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(listOf(chain[0], chain[1], other[2]))))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer("basic", MadeCertificates.factoryPhone(MadeCertificates.root()))))
        // Signed by the right key, in the name of another.
        val misnamed = Authority(MadeCertificates.MAKERS_ROOT, phone.above[0].keys, phone.above[0].certificate)
        val leaf = MadeCertificates.leaf(MadeStatements.of("basic").extension(), MadeCertificates.newKeys(), misnamed)
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(listOf(leaf) + chain.drop(1))))
        // A certificate missing, twice, or in another order; and the root, which nobody asked for.
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(chain.take(2))))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(chain + chain.last())))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(listOf(chain[0], chain[2], chain[1]))))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(chain + google.certificate)))
        assertEquals(WhyNot.BROKEN_CHAIN, why(answer(chain.take(1))))
    }

    @Test
    fun `a withdrawn key is refused, wherever it stands`() {
        for (made in listOf(phone, MadeCertificates.remotePhone(google))) {
            val chain = made.attest(MadeStatements.of("basic")).dropLast(1)
            for (certificate in chain) {
                assertEquals(WhyNot.WITHDRAWN, why(answer(chain), checker(chains = { trusted(certificate.serialNumber) })))
            }
            assertEquals(sound, facts(answer(chain)))
        }
    }

    @Test
    fun `a certificate out of date is refused, by the rule of the phone's own check`() {
        val ended = Instant.parse("2026-12-20T00:00:00Z")
        val begins = Instant.parse("2027-01-05T00:00:00Z")
        assertEquals(WhyNot.OUT_OF_DATE, why(answer("basic", MadeCertificates.remotePhone(google, until = ended))))
        assertEquals(WhyNot.OUT_OF_DATE, why(answer("basic", MadeCertificates.remotePhone(google, from = begins))))
        // Google exempts a factory's certificates that expired, and nothing exempts one that is not valid yet.
        assertEquals(sound, facts(answer("basic", MadeCertificates.factoryPhone(google, until = ended))))
        assertEquals(WhyNot.OUT_OF_DATE, why(answer("basic"), checker(now = Date.from(Instant.parse("2026-11-01T00:00:00Z")))))
    }

    @Test
    fun `each root that is not Google's is refused for what it is`() {
        val roots = mapOf(MadeCertificates.MAKERS_ROOT to WhyNot.OTHER_ROOT, MadeCertificates.TEST_ROOT to WhyNot.TEST_KEY, MadeCertificates.AOSP_ROOT to WhyNot.TEST_KEY)
        for ((name, expected) in roots) {
            val root = MadeCertificates.root(name)
            for (made in listOf(MadeCertificates.factoryPhone(root), MadeCertificates.remotePhone(root), MadeCertificates.plainPhone(root))) {
                assertEquals(expected, why(answer("basic", made)))
                assertEquals(expected, why(answer("software", made)))
            }
        }
    }

    /** A root or a form of chain that Google brings after this phone's list was made looks like these two, so they come with the list's day. */
    @Test
    fun `the two reasons that an old list can give come with its day, and no other does`() {
        val day = LocalDate.of(2026, 12, 30)
        assertEquals(CheckResult.NotMade(WhyNot.OTHER_ROOT, day), notMade(answer("basic", MadeCertificates.factoryPhone(MadeCertificates.root(MadeCertificates.MAKERS_ROOT)))))
        assertEquals(CheckResult.NotMade(WhyNot.BROKEN_CHAIN, day), notMade(answer(phone.attest(MadeStatements.of("basic")).take(2))))
        assertEquals(CheckResult.NotMade(WhyNot.TEST_KEY), notMade(answer("basic", MadeCertificates.factoryPhone(MadeCertificates.root(MadeCertificates.TEST_ROOT)))))
        assertEquals(CheckResult.NotMade(WhyNot.ANOTHER_QUESTION), notMade(answer("another question")))
    }

    @Test
    fun `an attestation in software is no answer of the hardware, even under Google's root`() {
        assertEquals(WhyNot.NO_HARDWARE, why(answer("software")))
        // No attestation at all.
        val chain = phone.attest(MadeStatements.of("basic")).dropLast(1)
        val bare = MadeCertificates.leaf(null, MadeCertificates.newKeys(), phone.above.first())
        assertEquals(WhyNot.NO_HARDWARE, why(answer(listOf(bare) + chain.drop(1))))
    }

    @Test
    fun `another app is refused, and Datapavan with another signer`() {
        for (name in listOf("another app", "another app with Datapavan's key")) assertEquals(name, WhyNot.ANOTHER_APP, why(answer(name)))
        for (name in listOf("another signer", "Advanced's key on Basic")) assertEquals(name, WhyNot.ANOTHER_SIGNER, why(answer(name)))
        // The answer names one edition, and another asked for the key.
        assertEquals(WhyNot.ANOTHER_APP, why(answer("basic", edition = AnswerEdition.ADVANCED)))
        assertEquals(WhyNot.ANOTHER_APP, why(answer("play", edition = AnswerEdition.BASIC)))
    }

    /** A genuine phone may name no app, as after a crash of Android's own: nothing is said against the app that answered. */
    @Test
    fun `an answer that names no one app is refused for that, and not as another app's`() {
        for (name in listOf("no app", "two packages", "two signers")) assertEquals(name, WhyNot.APP_NOT_TOLD, why(answer(name)))
    }

    /** Android states an app's oldest key, so a genuine copy may state one that leaked and was replaced: it is refused, and not called another's. */
    @Test
    fun `a Datapavan whose key leaked is refused for that`() {
        val leaked = AppSigners.parse(
            "org.visadahyu.datapavan\tDatapavan\tyes\t",
            "org.visadahyu.datapavan\t${Statement.BASIC_KEY}\t1\tdeveloper\tgithub\tno\t2026-11-06\t-\t2026-12-01",
        )
        assertEquals(WhyNot.LEAKED_SIGNER, why(answer("basic"), checker(signers = { leaked })))
        assertEquals(WhyNot.ANOTHER_SIGNER, why(answer("another signer"), checker(signers = { leaked })))
    }

    @Test
    fun `every signer of Datapavan's own that the data holds is taken`() {
        val rows = File("../../data/app-signers/signers.tsv").readLines().filter { it.startsWith("org.visadahyu.datapavan") }.map { it.split('\t') }
        assertEquals(5, rows.size)
        for ((packageName, signer) in rows) {
            val edition = AnswerEdition.entries.single { it.packageName == packageName }
            val asked = { extension: ByteArray -> requireNotNull(MadeStatements.parse(extension)).let { fields(it, packageName, signer) } }
            assertEquals(sound.copy(edition = edition), facts(answer("basic", edition = edition), checker(parse = asked)))
        }
    }

    /** [read] with another app that asked for the key. */
    private fun fields(read: AttestationFields, packageName: String, signer: String) = AttestationFields(
        read.attestationVersion, read.securityLevel, read.deviceLocked, read.verifiedBoot, read.osVersion, read.osPatchLevel, read.vendorPatchLevel, read.bootPatchLevel,
        read.challenge, read.verifiedBootKey, read.verifiedBootHash, read.brand, read.device, read.product, read.manufacturer, read.model, read.solePurpose, read.generated,
        packageName, signer,
    )

    @Test
    fun `codes that hold no whole answer, and answers of other formats and kinds, are told apart`() {
        val answer = answer("basic")
        for (bytes in listOf(ByteArray(0), answer.copyOf(answer.size - 1), answer + 0, ByteArray(AnswerCodes.LONGEST + 1) { 1 }, "https://example.org".toByteArray().also { it[0] = 1 })) {
            assertEquals(WhyNot.UNREADABLE, why(bytes))
        }
        // The format's number comes with the reason, so that the screen can name the phone that needs the update.
        for (format in listOf(0, 2, 255)) assertEquals(CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = format), notMade(answer.copyOf().also { it[0] = format.toByte() }))
        val inside = (AnswerPacking.unpack(answer) as AnswerPacking.Unpacked.Inside).bytes
        fun with(at: Int, value: Int) = AnswerPacking.pack(inside.copyOf().also { it[at] = value.toByte() })
        for (kind in listOf(2, 3)) assertEquals(WhyNot.KIND_TO_COME, why(with(0, kind)))
        for (kind in listOf(0, 4)) assertEquals(WhyNot.UNREADABLE, why(with(0, kind)))
        assertEquals(WhyNot.UNREADABLE, why(with(1, 9)))
        assertEquals(WhyNot.UNREADABLE, why(AnswerPacking.pack(inside + 0)))
    }

    /** Each certificate is one certificate's DER and nothing else, whatever more Android's reader would take. */
    @Test
    fun `a certificate with anything beside it is refused`() {
        val chain = phone.attest(MadeStatements.of("basic")).dropLast(1).map { it.encoded }
        fun why(certificates: List<ByteArray>) = why(AnswerPacking.pack(requireNotNull(AnswerInside.write(AnswerEdition.BASIC, certificates))))
        val pem = "-----BEGIN CERTIFICATE-----\n${java.util.Base64.getMimeEncoder().encodeToString(chain[0])}\n-----END CERTIFICATE-----\n".toByteArray()
        for (leaf in listOf(chain[0] + 0, pem, chain[0].copyOf(chain[0].size - 1), byteArrayOf(0x30), "leaf".toByteArray())) {
            assertEquals(WhyNot.UNREADABLE, why(listOf(leaf) + chain.drop(1)))
        }
    }

    @Test
    fun `an attestation that the engine cannot read is no answer`() {
        assertEquals(WhyNot.UNREADABLE, why(answer("basic"), checker(parse = { null })))
        assertEquals(WhyNot.UNREADABLE, why(answer("basic"), checker(parse = { throw IllegalStateException("reader") })))
    }

    @Test
    fun `a phone that cannot read its own lists says so`() {
        assertEquals(WhyNot.FAILED_HERE, why(answer("basic"), checker(chains = { throw IOException("data pack") })))
        assertEquals(WhyNot.FAILED_HERE, why(answer("basic"), checker(signers = { throw IOException("data pack") })))
        assertEquals(WhyNot.FAILED_HERE, why(answer("basic"), checker(unpack = { throw AnswerPacking.NoDictionary() })))
    }

    /** What debug builds take besides, so that emulators can show a check: test roots, software and test builds. All else is refused there too. */
    @Test
    fun `a debug build takes test roots and test builds, marks them, and nothing more`() {
        val debug = checker(testAnswersCount = true)
        for (name in listOf(MadeCertificates.TEST_ROOT, MadeCertificates.AOSP_ROOT)) {
            val emulator = MadeCertificates.plainPhone(MadeCertificates.root(name))
            assertEquals(sound.copy(test = true), facts(answer("basic", emulator), debug))
            // In software a model is the system's word.
            assertEquals(sound.copy(model = null, test = true), facts(answer("software", emulator), debug))
            assertEquals(WhyNot.ANOTHER_QUESTION, why(answer("another question", emulator), debug))
            assertEquals(WhyNot.ANOTHER_APP, why(answer("another app", emulator), debug))
        }
        assertEquals(sound.copy(test = true), facts(answer("another signer"), debug))
        assertEquals(sound, facts(answer("basic"), debug))
        assertEquals(WhyNot.OTHER_ROOT, why(answer("basic", MadeCertificates.plainPhone(MadeCertificates.root(MadeCertificates.MAKERS_ROOT))), debug))
        assertEquals(WhyNot.NO_HARDWARE, why(answer("software"), debug))
        assertEquals(WhyNot.ANOTHER_APP, why(answer("another app"), debug))
    }
}
