package org.visadahyu.datapavan.datapack

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale

/**
 * The attestation roots of a pack (`attestation/google-roots.pem`), read the one way that both the hardware check
 * (`AttestationChain.load`) and the trust warning ([TrustChanges]) use, so that the warning compares exactly what the
 * check trusts (the threat model's fixes, review O-C1). Android's certificate factory reads more than plain
 * certificates: a file that starts with a PKCS#7 bag is read as that bag alone, and a block marked `X509 CERTIFICATE`
 * or `TRUSTED CERTIFICATE` is read beside `CERTIFICATE` ones. A pack could have added a root of its own that way while
 * a reader of `CERTIFICATE` blocks alone saw Google's unchanged. So nothing of that kind is read here: only exact
 * `CERTIFICATE` blocks with white space between them, each block's bytes one X.509 certificate's DER, parsed alone.
 */
object AttestationRoots {
    private const val BEGIN = "-----BEGIN CERTIFICATE-----"
    private const val END = "-----END CERTIFICATE-----"
    private const val SPACE = " \t\r\n"
    private val BASE64 = Regex("[A-Za-z0-9+/=$SPACE]*")

    /**
     * The certificates of [pem], in its order; null when anything but white space lies outside exact `CERTIFICATE`
     * blocks, or a block is anything but the base64 of one X.509 certificate's DER, read whole. A file with no block
     * holds no certificate.
     */
    fun certificates(pem: ByteArray): List<X509Certificate>? {
        val text = pem.toString(Charsets.US_ASCII)
        val factory = CertificateFactory.getInstance("X.509")
        val found = mutableListOf<X509Certificate>()
        var at = 0
        while (true) {
            while (at < text.length && text[at] in SPACE) at++
            if (at == text.length) return found
            if (!text.startsWith(BEGIN, at)) return null
            val end = text.indexOf(END, at + BEGIN.length).takeIf { it >= 0 } ?: return null
            val body = text.substring(at + BEGIN.length, end)
            if (!BASE64.matches(body)) return null
            val der = try {
                Base64.getDecoder().decode(body.filterNot { it in SPACE })
            } catch (_: IllegalArgumentException) {
                return null
            }
            val certificate = try {
                factory.generateCertificate(ByteArrayInputStream(der)) as? X509Certificate
            } catch (_: CertificateException) {
                null
            } ?: return null
            // The factory reads a PKCS#7 bag's first certificate, or one certificate and leaves bytes after it.
            if (!certificate.encoded.contentEquals(der)) return null
            found += certificate
            at = end + END.length
        }
    }

    /**
     * The keys the hardware check trusts in [pem], each as [keyFingerprint]; null as for [certificates], and for no
     * file at all.
     */
    fun keys(pem: ByteArray?): Set<String>? = pem?.let(::certificates)?.map { keyFingerprint(it.publicKey) }?.toSet()

    /** SHA-256 of [key]'s SubjectPublicKeyInfo, in lowercase hex. */
    fun keyFingerprint(key: PublicKey): String =
        MessageDigest.getInstance("SHA-256").digest(key.encoded).joinToString("") { "%02x".format(Locale.ROOT, it) }
}
