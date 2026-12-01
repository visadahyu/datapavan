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
 */
class AttestationChain(
    /** SHA-256 of each trusted root's SubjectPublicKeyInfo, in lowercase hex. */
    private val rootKeys: Set<String>,
    /** Revoked certificate serial numbers in lowercase hex, as in Google's list. */
    private val revokedSerials: Set<String>,
    /** The day Google's revocation list was fetched: a key revoked since then passes. */
    val revocationListDate: LocalDate? = null,
) {
    /** The verdict on [chain], leaf first, as the attestation of [generatedKey], at [now] by the phone's clock. */
    fun trust(chain: List<X509Certificate>, generatedKey: PublicKey, now: Date): AttestationTrust {
        val holders = chain.indices.filter { chain[it].getExtensionValue(KEY_DESCRIPTION_OID) != null }
        if (holders.isEmpty()) return AttestationTrust.BROKEN_CHAIN
        if (holders != listOf(0)) return AttestationTrust.FORGED
        if (!chain[0].publicKey.encoded.contentEquals(generatedKey.encoded)) return AttestationTrust.FORGED

        val provisioning = if (chain.size >= 2) provisioning(chain[chain.size - 2].subjectX500Principal) else null
        val shaped = when (provisioning) {
            Provisioning.FACTORY -> chain.size == 4
            Provisioning.REMOTE -> chain.size == 5
            null -> chain.size == 3 || chain.size == 4
        }
        val chained = chain.indices.all { i ->
            val issuer = chain[minOf(i + 1, chain.lastIndex)]
            chain[i].issuerX500Principal == issuer.subjectX500Principal && signedBy(chain[i], issuer.publicKey)
        }
        return when {
            !shaped || !chained -> AttestationTrust.BROKEN_CHAIN
            chain.any { serial(it.serialNumber) in revokedSerials } -> AttestationTrust.REVOKED
            keyFingerprint(chain.last().publicKey) in AOSP_SOFTWARE_ROOT_KEYS -> AttestationTrust.SOFTWARE_ROOT
            keyFingerprint(chain.last().publicKey) !in rootKeys ->
                if (chain.last().subjectX500Principal == RKP_TEST_ROOT) AttestationTrust.TEST_ROOT else AttestationTrust.OTHER_ROOT
            !valid(chain.subList(1, chain.lastIndex), now, expiryExempt = provisioning == Provisioning.FACTORY) ->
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
            val keys = AttestationRoots.keys(roots.readBytes()) ?: throw IOException("$ROOTS_PATH: not only certificate blocks")
            val serials = revoked.bufferedReader().useLines { lines ->
                lines.map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
            }
            val date = source?.bufferedReader()?.use { it.readText() }?.let(DataPackRules::retrieved)
            return AttestationChain(keys, serials, date)
        }

        /**
         * Reads the attestation dataset from [packs], the active pack first: the root keys from the first pack
         * that holds them, and the revocation list together with its SOURCE from the first pack that holds the
         * list, so that the date shown is the date of the list in use. Read file by file, as DataPackStore.file
         * falls back, a newer pack's date could be put on the APK's older list, or the APK's older date on a
         * newer list. A list without its SOURCE is undated.
         */
        fun load(vararg packs: DataPack): AttestationChain {
            val roots = packs.firstNotNullOfOrNull { it.file(ROOTS_PATH) } ?: throw IOException(ROOTS_PATH)
            val (pack, revoked) = packs.firstNotNullOfOrNull { pack -> pack.file(REVOKED_PATH)?.let { pack to it } }
                ?: throw IOException(REVOKED_PATH)
            return load(roots.inputStream(), revoked.inputStream(), pack.file(SOURCE_PATH)?.inputStream())
        }
    }
}
