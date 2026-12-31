package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date

/**
 * The verdict on a chain that another phone sent without its root (ADR 0071), on real phones' chains: it is the one that the whole chain has
 * as this phone's own ([AttestationChainTest]), whose rules it shares.
 */
class AttestationChainFromElsewhereTest {
    private fun chain(path: String): List<X509Certificate> = File("../../core/engine/testdata/$path").inputStream().use { input ->
        CertificateFactory.getInstance("X.509").generateCertificates(input).map { it as X509Certificate }
    }

    private fun google(vararg withdrawn: BigInteger) = File("../../data/attestation/google-roots.pem").inputStream().use { roots ->
        AttestationChain.load(roots, withdrawn.joinToString("\n") { it.toString(16) }.byteInputStream())
    }

    private fun whenValid(chain: List<X509Certificate>) = Date(chain.subList(1, chain.lastIndex).maxOf { it.notBefore.time } + 60_000)

    @Test
    fun `a real phone's chain without its root has the verdict of the whole one`() {
        val google = google()
        val verdicts = PHONES.associateWith { path ->
            val chain = chain(path)
            for (day in listOf(whenValid(chain), Date.from(Instant.parse("2026-11-17T00:00:00Z")), Date.from(Instant.parse("2015-01-01T00:00:00Z")))) {
                assertEquals("$path $day", google.trust(chain, chain[0].publicKey, day), google.trustWithoutRoot(chain.dropLast(1), day))
            }
            google.trustWithoutRoot(chain.dropLast(1), whenValid(chain))
        }
        assertEquals(7, verdicts.values.count { it == AttestationTrust.GOOGLE_ROOT })
        // The Pixel XL's keystore and Android 11's emulator, both in software; Android 15's emulator; and the chain whose leaf was edited.
        assertEquals(AttestationTrust.SOFTWARE_ROOT, verdicts["keyattestation/marlin/sdk29/TEE_EC_NONE.pem"])
        assertEquals(AttestationTrust.SOFTWARE_ROOT, verdicts["emulator/sdk30.pem"])
        assertEquals(AttestationTrust.TEST_ROOT, verdicts["emulator/sdk35.pem"])
        assertEquals(AttestationTrust.BROKEN_CHAIN, verdicts["keyattestation/invalid/tags_not_in_ascending_order.pem"])
    }

    @Test
    fun `a withdrawn certificate is found under every root`() {
        for (path in PHONES - "keyattestation/invalid/tags_not_in_ascending_order.pem") {
            val chain = chain(path)
            for (certificate in chain.dropLast(1)) {
                assertEquals(path, AttestationTrust.REVOKED, google(certificate.serialNumber).trustWithoutRoot(chain.dropLast(1), whenValid(chain)))
            }
        }
    }

    @Test
    fun `an attestation below the attested key is forged, as in the phone's own check`() {
        val genuine = chain("keyattestation/sony-xperia10-iii/sdk33/TEE_EC.pem")
        val other = chain("keyattestation/walleye/sdk27/TEE_EC_NONE.pem")
        assertEquals(AttestationTrust.FORGED, google().trustWithoutRoot(other.take(1) + genuine.dropLast(1), whenValid(genuine)))
        assertEquals(AttestationTrust.FORGED, google().trustWithoutRoot(other.subList(1, 2) + genuine.dropLast(1), whenValid(genuine)))
        // None at all: the chain from the attestation key up; and no certificate.
        assertEquals(AttestationTrust.BROKEN_CHAIN, google().trustWithoutRoot(genuine.subList(1, 3), whenValid(genuine)))
        assertEquals(AttestationTrust.BROKEN_CHAIN, google().trustWithoutRoot(emptyList(), whenValid(genuine)))
    }

    @Test
    fun `a chain that brings its root is broken, and one that lacks more than it leads nowhere`() {
        for (path in PHONES) {
            val chain = chain(path)
            assertEquals(path, AttestationTrust.BROKEN_CHAIN, google().trustWithoutRoot(chain, whenValid(chain)))
            for (less in 2 until chain.size) {
                assertTrue(path, google().trustWithoutRoot(chain.dropLast(less), whenValid(chain)) in setOf(AttestationTrust.BROKEN_CHAIN, AttestationTrust.OTHER_ROOT))
            }
        }
    }

    @Test
    fun `without the roots' own certificates no chain leads to Google's`() {
        val chain = chain("keyattestation/sony-xperia10-iii/sdk33/TEE_EC.pem")
        val keysAlone = AttestationChain(setOf(AttestationChain.keyFingerprint(chain.last().publicKey)), emptySet())
        assertEquals(AttestationTrust.OTHER_ROOT, keysAlone.trustWithoutRoot(chain.dropLast(1), whenValid(chain)))
        assertEquals(AttestationTrust.GOOGLE_ROOT, keysAlone.trust(chain, chain[0].publicKey, whenValid(chain)))
    }

    @Test
    fun `AOSP's root is named as its certificate names it`() {
        val root = chain("emulator/sdk30.pem").last()
        assertEquals(AttestationChain.AOSP_SOFTWARE_ROOT, root.subjectX500Principal)
        assertTrue(AttestationChain.keyFingerprint(root.publicKey) in AttestationChain.AOSP_SOFTWARE_ROOT_KEYS)
    }

    private companion object {
        val PHONES = listOf(
            "keyattestation/akita/sdk34/TEE_EC_NONE.pem", "keyattestation/caiman/sdk36/TEE_EC_RKP.pem", "keyattestation/tokay/sdk37/TEE_MLDSA_RKP.pem",
            "keyattestation/blueline/sdk28/SB_RSA_NONE.pem", "keyattestation/sony-xperia10-iii/sdk33/TEE_EC.pem", "keyattestation/walleye/sdk27/TEE_EC_NONE.pem",
            "keyattestation/invalid/malformed_rot_device_locked.pem", "keyattestation/invalid/tags_not_in_ascending_order.pem", "keyattestation/marlin/sdk29/TEE_EC_NONE.pem",
            "emulator/sdk30.pem", "emulator/sdk35.pem",
        )
    }
}
