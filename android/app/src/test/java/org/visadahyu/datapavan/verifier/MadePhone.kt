package org.visadahyu.datapavan.verifier

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date

/** The DER that the tests' certificates and statements are made of. */
internal object Der {
    fun element(tag: ByteArray, content: ByteArray): ByteArray {
        val size = content.size
        val length = when {
            size < 0x80 -> byteArrayOf(size.toByte())
            size < 0x100 -> byteArrayOf(0x81.toByte(), size.toByte())
            else -> byteArrayOf(0x82.toByte(), (size shr 8).toByte(), size.toByte())
        }
        return tag + length + content
    }

    fun element(tag: Int, vararg content: ByteArray) = element(byteArrayOf(tag.toByte()), content.fold(ByteArray(0), ByteArray::plus))
    fun sequence(vararg content: ByteArray) = element(0x30, *content)
    fun set(vararg content: ByteArray) = element(0x31, *content)
    fun octets(content: ByteArray) = element(0x04, content)
    fun integer(value: Long) = element(0x02, BigInteger.valueOf(value).toByteArray())
    fun integer(value: BigInteger) = element(0x02, value.toByteArray())
    fun enumerated(value: Int) = element(0x0a, byteArrayOf(value.toByte()))
    fun boolean(value: Boolean) = element(0x01, byteArrayOf(if (value) -1 else 0))
    fun bits(content: ByteArray) = element(0x03, byteArrayOf(0), content)

    fun oid(dotted: String): ByteArray {
        val parts = dotted.split('.').map(String::toLong)
        val content = (listOf(parts[0] * 40 + parts[1]) + parts.drop(2)).flatMap { part ->
            generateSequence(part) { (it shr 7).takeIf { rest -> rest > 0 } }.mapIndexed { i, digits -> ((digits and 0x7f) or if (i > 0) 0x80 else 0).toByte() }.toList().reversed()
        }
        return element(0x06, content.toByteArray())
    }

    /** An entry of an authorization list: `[number] EXPLICIT`. */
    fun entry(number: Int, content: ByteArray): ByteArray = when {
        number < 31 -> element(0xa0 or number, content)
        else -> element(byteArrayOf(0xbf.toByte(), (0x80 or (number shr 7)).toByte(), (number and 0x7f).toByte()), content)
    }

    /** A name, one attribute in each part, in the order given. */
    fun name(vararg attributes: Pair<String, String>): ByteArray =
        sequence(*attributes.map { (type, value) -> set(sequence(oid(type), element(0x0c, value.toByteArray()))) }.toTypedArray())

    fun time(at: Instant): ByteArray = element(0x18, DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'").withZone(ZoneOffset.UTC).format(at).toByteArray())
}

/**
 * What the hardware states about a key, as the tests' phones have it stated: each entry of the two lists by its tag. Nothing in it is
 * random, so that each one stands, as the engine reads it, in `core/engine/testdata/answer/statements.tsv` ([MadeStatements]).
 */
internal data class Statement(
    val challenge: ByteArray,
    val version: Long = 300,
    /** Of the attestation and of the key alike: 0 software, 1 trusted environment, 2 secure chip. */
    val level: Int = 1,
    val hardware: Map<Int, ByteArray> = HARDWARE,
    val software: Map<Int, ByteArray> = asked("org.visadahyu.datapavan", BASIC_KEY),
) {
    /** The extension's value, as `X509Certificate.getExtensionValue` returns it. */
    fun extension(): ByteArray = Der.octets(
        Der.sequence(
            Der.integer(version), Der.enumerated(level), Der.integer(version), Der.enumerated(level), Der.octets(challenge), Der.octets(ByteArray(0)),
            list(software), list(hardware),
        ),
    )

    fun withHardware(vararg entries: Pair<Int, ByteArray>) = copy(hardware = hardware + entries)
    fun withoutHardware(vararg tags: Int) = copy(hardware = hardware - tags.toSet())

    /** The same with what the system states moved there: [tags] of the hardware's list. */
    fun toldBySystemAlone(vararg tags: Int) = copy(hardware = hardware - tags.toSet(), software = software + hardware.filterKeys { it in tags })

    private fun list(entries: Map<Int, ByteArray>) = Der.sequence(*entries.toSortedMap().map { (tag, value) -> Der.entry(tag, value) }.toTypedArray())

    companion object {
        const val PURPOSE = 1
        const val ORIGIN = 702
        const val ROOT_OF_TRUST = 704
        const val OS_VERSION = 705
        const val OS_PATCH_LEVEL = 706
        const val APPLICATION_ID = 709
        const val MANUFACTURER = 716
        const val MODEL = 717
        const val VENDOR_PATCH_LEVEL = 718
        const val BOOT_PATCH_LEVEL = 719

        /** Datapavan's own signers, as `data/app-signers` has them. */
        const val BASIC_KEY = "fa6a24042abcac8bd0090110f704ffefe7dad3adf5db38fb073890ab4cb1fa84"
        const val PLAY_KEY = "1ce6f5d444d8273505eae30bcee0d1e3e52adc0f792623503a6d65b4c9d4ba57"
        const val PLAYS_OTHER_KEY = "4bee65b0722c7228c6277eec9f389d7c005e952b6054fc3872774adf9abd00fc"
        const val ADVANCED_KEY = "73d9d08a38263ddc0a9c7cb2f113bd28f74be2f11476bebc58e4cc51f2ba9403"

        fun rootOfTrust(locked: Boolean, boot: Int, key: Int = 0xaa, hash: Int = 0xbb) =
            Der.sequence(Der.octets(ByteArray(32) { key.toByte() }), Der.boolean(locked), Der.enumerated(boot), Der.octets(ByteArray(32) { hash.toByte() }))

        /** What a key may do, by KeyMint's numbers: 2 signs, 7 attests. */
        fun purpose(vararg numbers: Long) = PURPOSE to Der.set(*numbers.map(Der::integer).toTypedArray())

        /** A locked phone that started its maker's system: Android 16, a Pixel 9 Pro. Each patch level is of a month of its own, so that none passes for another. */
        val HARDWARE: Map<Int, ByteArray> = mapOf(
            PURPOSE to Der.set(Der.integer(2)),
            2 to Der.integer(3),
            3 to Der.integer(256),
            ORIGIN to Der.integer(0),
            ROOT_OF_TRUST to rootOfTrust(locked = true, boot = 0),
            OS_VERSION to Der.integer(160_000),
            OS_PATCH_LEVEL to Der.integer(202_612),
            710 to Der.octets("google".toByteArray()),
            711 to Der.octets("caiman".toByteArray()),
            712 to Der.octets("caiman".toByteArray()),
            MANUFACTURER to Der.octets("Google".toByteArray()),
            MODEL to Der.octets("Pixel 9 Pro".toByteArray()),
            VENDOR_PATCH_LEVEL to Der.integer(20_261_105),
            BOOT_PATCH_LEVEL to Der.integer(20_261_001),
        )

        /** What Keystore says of the app that asked: [packages] of one user ID, signed by [signers]. */
        fun asked(packages: List<String>, signers: List<String>): Map<Int, ByteArray> = mapOf(
            701 to Der.integer(1_798_675_200_000),
            APPLICATION_ID to Der.octets(
                Der.sequence(
                    Der.set(*packages.map { Der.sequence(Der.octets(it.toByteArray()), Der.integer(30)) }.toTypedArray()),
                    Der.set(*signers.map { hex -> Der.octets(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()) }.toTypedArray()),
                ),
            ),
        )

        fun asked(packageName: String, signer: String) = asked(listOf(packageName), listOf(signer))
    }
}

/** A key that signs certificates under its [name], and the certificate of it that the level above signed. */
internal class Authority(val name: ByteArray, val keys: KeyPair, val certificate: X509Certificate)

/** Certificates that the tests make and sign with keys of their own, which exist only while they run. */
internal object MadeCertificates {
    val ISSUED: Instant = Instant.parse("2026-12-01T00:00:00Z")
    val UNTIL: Instant = Instant.parse("2027-03-01T00:00:00Z")

    /** A day on which every certificate is valid that a test does not date otherwise. */
    val TODAY: Date = Date.from(Instant.parse("2026-12-31T12:00:00Z"))

    private const val COMMON_NAME = "2.5.4.3"
    private const val SERIAL_NUMBER = "2.5.4.5"
    private const val ORGANIZATION = "2.5.4.10"
    private var serial = 0x7000L

    fun newKeys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun certificate(
        subject: ByteArray,
        key: PublicKey,
        issuer: ByteArray,
        signer: PrivateKey,
        from: Instant = ISSUED,
        until: Instant = UNTIL,
        extension: ByteArray? = null,
    ): X509Certificate {
        val algorithm = Der.sequence(Der.oid("1.2.840.10045.4.3.2"))
        val extensions = extension?.let { Der.element(0xa3, Der.sequence(Der.sequence(Der.oid("1.3.6.1.4.1.11129.2.1.17"), it))) } ?: ByteArray(0)
        val body = Der.sequence(
            Der.element(0xa0, Der.integer(2)), Der.integer(serial++), algorithm, issuer, Der.sequence(Der.time(from), Der.time(until)), subject, key.encoded, extensions,
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer)
            update(body)
            sign()
        }
        val der = Der.sequence(body, algorithm, Der.bits(signature))
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    fun root(name: ByteArray = GOOGLE): Authority = newKeys().let { Authority(name, it, certificate(name, it.public, name, it.private)) }

    fun Authority.signs(subject: ByteArray, from: Instant = ISSUED, until: Instant = UNTIL): Authority =
        newKeys().let { Authority(subject, it, certificate(subject, it.public, name, keys.private, from, until)) }

    /** The name of the root of the tests' own, as Google's RSA root is named. */
    val GOOGLE = Der.name(SERIAL_NUMBER to "f92009e853b6b045")
    val AOSP_ROOT = Der.name(
        "2.5.4.6" to "US", "2.5.4.8" to "California", "2.5.4.7" to "Mountain View", ORGANIZATION to "Google, Inc.", "2.5.4.11" to "Android",
        COMMON_NAME to "Android Keystore Software Attestation Root",
    )
    val TEST_ROOT = Der.name(COMMON_NAME to "Droid Unregistered Device CA", ORGANIZATION to "Google Test LLC")
    val MAKERS_ROOT = Der.name(ORGANIZATION to "A Maker", COMMON_NAME to "A Maker's Root")

    private fun factory(number: String) = Der.name(SERIAL_NUMBER to number, "2.5.4.12" to "TEE")
    private val DEVICE = Der.name(ORGANIZATION to "TEE", COMMON_NAME to "0123456789abcdef0123456789abcdef")
    private fun service(name: String) = Der.name(ORGANIZATION to "Google LLC", COMMON_NAME to name)
    private val KEY = Der.name(COMMON_NAME to "Android Keystore Key")

    /** The secure hardware of one phone: the key that attests its keys, and the certificates above it, the root last. */
    class Phone(val above: List<Authority>) {
        /** The chain of a key that this hardware made and states [statement] about, root last. */
        fun attest(statement: Statement, key: KeyPair = newKeys()): List<X509Certificate> =
            listOf(leaf(statement.extension(), key, above.first())) + above.map { it.certificate }

        /** A lasting key that this hardware made and states [statement] about, as what signs the certificates of others: its own name is Android's for every key. */
        fun lasting(statement: Statement, key: KeyPair = newKeys()): Authority = Authority(KEY, key, attest(statement, key).first())

        /** The certificates of [lasting], root last. */
        fun chain(lasting: Authority): List<X509Certificate> = listOf(lasting.certificate) + above.map { it.certificate }
    }

    fun leaf(extension: ByteArray?, key: KeyPair, signer: Authority): X509Certificate =
        certificate(KEY, key.public, signer.name, signer.keys.private, Instant.EPOCH, Instant.parse("2048-01-01T00:00:00Z"), extension)

    /** A phone whose keys came with it from the factory: four certificates, whose dates may lie [until] whenever. */
    fun factoryPhone(root: Authority, until: Instant = UNTIL): Phone {
        val batch = root.signs(factory("batch"), until = until)
        return Phone(listOf(batch.signs(factory("device"), until = until), batch, root))
    }

    /** A phone whose keys Google's service certifies for some weeks: five certificates, the phone's own until [until]. */
    fun remotePhone(root: Authority, from: Instant = ISSUED, until: Instant = UNTIL): Phone {
        val upper = root.signs(service("Droid CA2"))
        val lower = upper.signs(service("Droid CA3"))
        return Phone(listOf(lower.signs(DEVICE, from, until), lower, upper, root))
    }

    /** A phone whose certificates name neither way: three. */
    fun plainPhone(root: Authority): Phone = Phone(listOf(root.signs(DEVICE), root))
}
