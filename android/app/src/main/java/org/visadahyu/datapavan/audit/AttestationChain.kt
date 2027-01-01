package org.visadahyu.datapavan.audit

import org.visadahyu.datapavan.datapack.AttestationRoots
import org.visadahyu.datapavan.datapack.DataPack
import org.visadahyu.datapavan.datapack.DataPackRules
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.PublicKey
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.time.LocalDate
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * Checks a key attestation certificate chain, leaf first, as Google's reference verifier does
 * (`android/keyattestation`, `KeyAttestationCertPathValidator.kt`), for the key the app has just generated:
 *
 * - The KeyDescription extension occurs once, in the leaf: a certificate below the attested key, which a
 *   hooked keystore can sign with any key of its own, carries a forged one ([AttestationTrust.FORGED]).
 * - The caller compares the challenge, once the extension is decoded ([verdict]): an attestation of another
 *   request is [AttestationTrust.FORGED].
 * - The leaf certifies the key the app generated ([AttestationTrust.FORGED] otherwise). This costs nothing but
 *   protects little: on Android 12 and later the keystore takes the generated key's public half from the same
 *   answer's leaf, and on 10 and 11 from its own export of the key, so a hooked keystore controls both. It
 *   catches a keystore that answers with another key's chain by mistake, and Google's verifier does not check
 *   it.
 * - The chain has the shape of its provisioning, as Google's verifier tells it from the certificate the root
 *   signed: four certificates from a factory-provisioned key, five from a remotely provisioned one, and three
 *   or four when that certificate names neither. Each is issued by the next by name and signed by it, the root
 *   by itself ([AttestationTrust.BROKEN_CHAIN]).
 * - No certificate is on Google's revocation list ([AttestationTrust.REVOKED]), as of the day the list in
 *   the data pack was fetched ([revocationListDate]). The root holds one of Google's attestation root keys.
 *   Two roots that vouch for nothing are told apart from the root of a maker outside Google's programme
 *   ([AttestationTrust.OTHER_ROOT]): AOSP's software attestation root, whose private key is published with
 *   Android's source code ([AttestationTrust.SOFTWARE_ROOT]), and Google's test root for unregistered devices,
 *   under which anyone running Android's emulator holds a key, told by its name ([RKP_TEST_ROOT],
 *   [AttestationTrust.TEST_ROOT]).
 * - Every certificate between the leaf and the root is valid at the phone's date, but for an expired one in
 *   a factory-provisioned chain, which Google exempts ([AttestationTrust.OUT_OF_DATE]). The leaf's dates are
 *   set on the phone and the root's are not used, as in Google's verifier. The roots' verdicts come first, so
 *   a chain under a root that is not Google's is that root's whatever its dates.
 *
 * Like Google's verifier, it does not require basicConstraints or keyUsage of the certificates above the
 * leaf: the attestation certificates of a Pixel 2 and a Sony Xperia 10 III in Google's test data are not
 * marked as CAs, and their chains are genuine. Their places in the chain are fixed by its shape instead.
 *
 * The date is the phone's, which its system sets. A wrong date can make a sound chain look out of date; a
 * system that sets the date back can make an expired one look valid, but cannot make a chain to an unknown or
 * revoked key, or one with a forged extension, pass.
 *
 * The roots and the revocation list come from `data/attestation`, in the data pack (ADR 0015).
 *
 * A chain that another phone sent (ADR 0071) is judged by the same rules ([trustWithoutRoot]), but for two things. It comes
 * without its root, which is completed from the pack's own. And nothing here knows the key it is for: whoever asks holds the
 * leaf against what they know, for a fresh key the challenge that they set. Of a key that is remembered its chain's [serials] are
 * kept, which a later list may name ([withdrawn]).
 */
class AttestationChain(
    /** The trusted roots: their keys are what is trusted, and with their certificates a chain that came without its root is completed ([trustWithoutRoot]). */
    private val roots: List<X509Certificate>,
    /** Revoked certificate serial numbers in lowercase hex, as in Google's list. */
    private val revokedSerials: Set<String>,
    /** The day Google's revocation list was fetched: a key revoked since then passes. */
    val revocationListDate: LocalDate? = null,
) {
    /** SHA-256 of each trusted root's SubjectPublicKeyInfo, in lowercase hex. */
    private val rootKeys: Set<String> = roots.map { keyFingerprint(it.publicKey) }.toSet()

    /** The verdict on [chain], leaf first, as the attestation of [generatedKey], at [now] by the phone's clock. */
    fun trust(chain: List<X509Certificate>, generatedKey: PublicKey, now: Date): AttestationTrust {
        notAttestedOnce(chain)?.let { return it }
        if (!chain[0].publicKey.encoded.contentEquals(generatedKey.encoded)) return AttestationTrust.FORGED
        return trustOfWhole(chain, now)
    }

    /**
     * The verdict on [chain], leaf first, which came from elsewhere without its root, at [now] by this phone's clock. It does
     * not say whose key the leaf certifies: the caller has to compare the challenge, at least.
     *
     * A root that is not among the trusted ones is not there to be checked, so it is told by the name that the last
     * certificate gives its issuer, Google's test root and AOSP's published one among them: a false name gains nothing, since
     * none of the three is trusted. A name of Google's root over a signature that is not its own is a broken chain.
     */
    fun trustWithoutRoot(chain: List<X509Certificate>, now: Date): AttestationTrust {
        notAttestedOnce(chain)?.let { return it }
        val last = chain.last()
        val issuer = last.issuerX500Principal
        // A root in the chain, which nobody asked for: it would stand twice.
        if (issuer == last.subjectX500Principal) return AttestationTrust.BROKEN_CHAIN
        val named = roots.filter { it.subjectX500Principal == issuer }
        named.firstOrNull { signedBy(last, it.publicKey) }?.let { return trustOfWhole(chain + it, now) }
        return when {
            named.isNotEmpty() || !shaped(last, chain.size + 1) || !chained(chain) -> AttestationTrust.BROKEN_CHAIN
            revoked(chain) -> AttestationTrust.REVOKED
            issuer == AOSP_SOFTWARE_ROOT -> AttestationTrust.SOFTWARE_ROOT
            issuer == RKP_TEST_ROOT -> AttestationTrust.TEST_ROOT
            else -> AttestationTrust.OTHER_ROOT
        }
    }

    /** What is wrong where the KeyDescription extension does not stand once in [chain], in its leaf; null where it does. */
    private fun notAttestedOnce(chain: List<X509Certificate>): AttestationTrust? {
        val holders = chain.indices.filter { chain[it].getExtensionValue(KEY_DESCRIPTION_OID) != null }
        return when (holders) {
            emptyList<Int>() -> AttestationTrust.BROKEN_CHAIN
            listOf(0) -> null
            else -> AttestationTrust.FORGED
        }
    }

    /** Whether a chain of [size] certificates, root included, has the shape of its provisioning, which [below], the one that the root signed, tells. */
    private fun shaped(below: X509Certificate, size: Int): Boolean = when (provisioning(below.subjectX500Principal)) {
        Provisioning.FACTORY -> size == 4
        Provisioning.REMOTE -> size == 5
        null -> size == 3 || size == 4
    }

    /** Whether each certificate of [chain] but the last is issued by the next, by name and by signature. */
    private fun chained(chain: List<X509Certificate>): Boolean = chain.zipWithNext().all { (certificate, issuer) ->
        certificate.issuerX500Principal == issuer.subjectX500Principal && signedBy(certificate, issuer.publicKey)
    }

    private fun revoked(chain: List<X509Certificate>): Boolean = withdrawn(chain.map { serial(it.serialNumber) })

    /** Whether this list of withdrawn keys names one of [serials]. */
    fun withdrawn(serials: Collection<String>): Boolean = serials.any { it in revokedSerials }

    /** The serial numbers of [chain], which came without its root, and of the trusted root that signed its last, as the list has them. */
    fun serials(chain: List<X509Certificate>): List<String> {
        val last = chain.last()
        val root = roots.firstOrNull { it.subjectX500Principal == last.issuerX500Principal && signedBy(last, it.publicKey) }
        return (chain + listOfNotNull(root)).map { serial(it.serialNumber) }
    }

    /** The verdict on a whole [chain], root included, whose leaf alone carries the extension. */
    private fun trustOfWhole(chain: List<X509Certificate>, now: Date): AttestationTrust {
        val below = chain.getOrNull(chain.size - 2)
        // The root is its own issuer.
        val chained = chained(chain + chain.last())
        return when {
            below == null || !shaped(below, chain.size) || !chained -> AttestationTrust.BROKEN_CHAIN
            revoked(chain) -> AttestationTrust.REVOKED
            keyFingerprint(chain.last().publicKey) in AOSP_SOFTWARE_ROOT_KEYS -> AttestationTrust.SOFTWARE_ROOT
            keyFingerprint(chain.last().publicKey) !in rootKeys ->
                if (chain.last().subjectX500Principal == RKP_TEST_ROOT) AttestationTrust.TEST_ROOT else AttestationTrust.OTHER_ROOT
            !valid(chain.subList(1, chain.lastIndex), now, expiryExempt = provisioning(below.subjectX500Principal) == Provisioning.FACTORY) ->
                AttestationTrust.OUT_OF_DATE
            else -> AttestationTrust.GOOGLE_ROOT
        }
    }

    private fun signedBy(certificate: X509Certificate, key: PublicKey): Boolean = try {
        certificate.verify(key)
        true
    } catch (_: GeneralSecurityException) {
        false
    }

    private fun valid(certificates: List<X509Certificate>, now: Date, expiryExempt: Boolean): Boolean =
        certificates.all { certificate ->
            try {
                certificate.checkValidity(now)
                true
            } catch (_: CertificateNotYetValidException) {
                false
            } catch (_: CertificateExpiredException) {
                expiryExempt
            }
        }

    /** How the phone's attestation key was provisioned, as Google's verifier tells it from the certificate the root signed. */
    private enum class Provisioning { FACTORY, REMOTE }

    companion object {
        const val ROOTS_PATH = "attestation/google-roots.pem"
        const val REVOKED_PATH = "attestation/revoked-serials.txt"
        const val SOURCE_PATH = "attestation/SOURCE"

        /**
         * SHA-256 of the SubjectPublicKeyInfo of AOSP's software attestation root for EC keys, the kind the app
         * generates ("Android Keystore Software Attestation Root", the root of the Pixel XL's chain in Google's
         * test data). Its private key is published with AOSP's software keymaster, so anyone can sign under it.
         */
        val AOSP_SOFTWARE_ROOT_KEYS = setOf("d5100c7942ef2e8310dc30ef82729680cf48d690735c3f68179a33c7c370f286")

        /**
         * The root of the certificates that Google's key provisioning service gives to devices their maker did not
         * register, "Droid Unregistered Device CA" of "Google Test LLC" (core/engine/testdata/emulator: Android 15's
         * emulator, captured 2026-11-17). Its keys are not among Google's attestation roots, and anyone who runs the
         * emulator, whose KeyMint runs in software (AOSP's android.hardware.security.keymint-service), holds a key
         * under it, so it vouches for nothing about a phone. It is told by its name, not its key: Google reissues
         * it (the captured one was issued the day of its intermediate and lives 72 days), nothing says its key
         * stays, and the name gives a forger nothing that the published software root's key does not already.
         */
        val RKP_TEST_ROOT = X500Principal("O=Google Test LLC, CN=Droid Unregistered Device CA")

        /** The name of AOSP's software attestation root for EC keys, whose key is in [AOSP_SOFTWARE_ROOT_KEYS]. */
        val AOSP_SOFTWARE_ROOT = X500Principal(
            "CN=Android Keystore Software Attestation Root, OU=Android, O=\"Google, Inc.\", L=Mountain View, ST=California, C=US",
        )
        const val KEY_DESCRIPTION_OID = "1.3.6.1.4.1.11129.2.1.17"

        /**
         * The verdict once the leaf's KeyDescription is decoded: an attestation whose challenge is not the one the
         * app generated the key with answers another request, however sound its chain.
         */
        fun verdict(chainTrust: AttestationTrust, attestedChallenge: ByteArray, challenge: ByteArray): AttestationTrust =
            if (attestedChallenge.contentEquals(challenge)) chainTrust else AttestationTrust.FORGED

        /** SHA-256 of [key]'s SubjectPublicKeyInfo, in lowercase hex, as the roots are read ([AttestationRoots.keyFingerprint]). */
        fun keyFingerprint(key: PublicKey): String = AttestationRoots.keyFingerprint(key)

        private fun serial(number: BigInteger): String = number.toString(16)

        /**
         * A factory-provisioned intermediate names its serial number (OID 2.5.4.5); Remote Key Provisioning's is
         * "Droid CA2" of "Google LLC"; anything else is unknown, as in Google's `KeyAttestationCertPath.kt`.
         */
        private fun provisioning(subject: X500Principal): Provisioning? {
            val attributes = attributes(subject)
            return when {
                attributes.any { it.first == OID_SERIAL_NUMBER } -> Provisioning.FACTORY
                (OID_COMMON_NAME to "Droid CA2") in attributes && (OID_ORGANIZATION to "Google LLC") in attributes ->
                    Provisioning.REMOTE
                else -> null
            }
        }

        private const val OID_COMMON_NAME = "2.5.4.3"
        private const val OID_SERIAL_NUMBER = "2.5.4.5"
        private const val OID_ORGANIZATION = "2.5.4.10"

        /**
         * The attribute types (dotted OIDs) and string values of a name, read from its DER encoding, which the
         * platform has already parsed, rather than from a printed form that differs between platforms.
         */
        private fun attributes(name: X500Principal): List<Pair<String, String>> {
            val der = name.encoded
            val out = mutableListOf<Pair<String, String>>()
            // Name ::= SEQUENCE OF RelativeDistinguishedName ::= SET OF SEQUENCE { type OID, value ANY }.
            val (_, nameStart, nameEnd) = element(der, 0) ?: return out
            var set = nameStart
            while (set < nameEnd) {
                val (_, setStart, setEnd) = element(der, set) ?: return out
                var pair = setStart
                while (pair < setEnd) {
                    val (_, pairStart, pairEnd) = element(der, pair) ?: return out
                    val (oidTag, oidStart, oidEnd) = element(der, pairStart) ?: return out
                    val (_, valueStart, valueEnd) = element(der, oidEnd) ?: return out
                    if (oidTag == 0x06 && valueEnd <= pairEnd) {
                        out += oid(der.copyOfRange(oidStart, oidEnd)) to String(der.copyOfRange(valueStart, valueEnd), Charsets.UTF_8)
                    }
                    pair = pairEnd
                }
                set = setEnd
            }
            return out
        }

        /** The tag, content start and end of the DER element at [at], or null when it does not fit. */
        private fun element(der: ByteArray, at: Int): Triple<Int, Int, Int>? {
            if (at + 2 > der.size) return null
            val tag = der[at].toInt() and 0xff
            var length = der[at + 1].toInt() and 0xff
            var start = at + 2
            if (length and 0x80 != 0) {
                val count = length and 0x7f
                if (count == 0 || count > 3 || start + count > der.size) return null
                length = (0 until count).fold(0) { acc, i -> (acc shl 8) or (der[start + i].toInt() and 0xff) }
                start += count
            }
            return if (start + length <= der.size) Triple(tag, start, start + length) else null
        }

        private fun oid(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val first = bytes[0].toInt() and 0xff
            val parts = mutableListOf(minOf(first / 40, 2).toLong(), (first - minOf(first / 40, 2) * 40).toLong())
            var value = 0L
            for (i in 1 until bytes.size) {
                val b = bytes[i].toInt() and 0xff
                value = (value shl 7) or (b and 0x7f).toLong()
                if (b and 0x80 == 0) {
                    parts += value
                    value = 0
                }
            }
            return parts.joinToString(".")
        }

        /**
         * Reads the data pack's files: PEM certificates, one serial per line with `#` comments, and the dataset's
         * SOURCE, whose `retrieved:` line dates the revocation list. The roots are read as the trust warning reads
         * them, plain `CERTIFICATE` blocks and nothing else ([AttestationRoots]); a file of any other form is refused,
         * and no root is trusted (the threat model's fixes, review O-C1).
         */
        fun load(roots: InputStream, revoked: InputStream, source: InputStream? = null): AttestationChain {
            val certificates = AttestationRoots.certificates(roots.readBytes()) ?: throw IOException("$ROOTS_PATH: not only certificate blocks")
            val serials = revoked.bufferedReader().useLines { lines ->
                lines.map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
            }
            val date = source?.bufferedReader()?.use { it.readText() }?.let(DataPackRules::retrieved)
            return AttestationChain(certificates, serials, date)
        }

        /**
         * Reads the attestation dataset from [packs], the active pack first: the root keys from the first pack
         * that holds them, and the revocation list together with its SOURCE from the first pack that holds the
         * list, so that the date shown is the date of the list in use. Read file by file, as DataPackStore.file
         * falls back, a newer pack's date could be put on the APK's older list, or the APK's older date on a
         * newer list. A list without its SOURCE is undated.
         */
        fun load(vararg packs: DataPack): AttestationChain = files(*packs).let { load(it.roots.inputStream(), it.revoked.inputStream(), it.source?.inputStream()) }

        /** The dataset's files as [load] takes them from [packs]: for the check of another phone, which loads them in an isolated process. */
        fun files(vararg packs: DataPack): Files {
            val roots = packs.firstNotNullOfOrNull { it.file(ROOTS_PATH) } ?: throw IOException(ROOTS_PATH)
            val (pack, revoked) = packs.firstNotNullOfOrNull { pack -> pack.file(REVOKED_PATH)?.let { pack to it } }
                ?: throw IOException(REVOKED_PATH)
            return Files(roots, revoked, pack.file(SOURCE_PATH))
        }
    }

    /** The attestation dataset's files: the roots, the revocation list, and its SOURCE where the pack has it. */
    class Files(val roots: ByteArray, val revoked: ByteArray, val source: ByteArray?)
}
