package org.visadahyu.datapavan.datapack

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The one reader of the attestation roots, for the hardware check and the trust warning (the threat model's fixes,
 * review O-C1), on Google's real roots and a root of a pack's own (`attestation/generate.sh` in the test resources).
 */
class AttestationRootsTest {
    private val google = File("../../data/attestation/google-roots.pem").readBytes()

    private fun resource(name: String): String = javaClass.getResource("/attestation/$name")!!.readText()

    @Test
    fun `Google's roots are read as the keys the check trusts`() {
        assertEquals(
            setOf(
                "feb2ea7551ee316ed4bb443c8293b884dbfdea40b603ee3e4f4a897e4580fbae",
                "3ee44512a1af2beb39c889490c60ea3f82e43f5d5a5532f5ab9419f676cd07ec",
            ),
            AttestationRoots.keys(google),
        )
        // Lines' ends and blank lines between blocks change nothing; no file, and a file of white space, hold none.
        assertEquals(AttestationRoots.keys(google), AttestationRoots.keys(("\n" + google.decodeToString().replace("\n", "\r\n\n")).toByteArray()))
        assertNull(AttestationRoots.keys(null))
        assertEquals(emptySet<String>(), AttestationRoots.keys(" \n\t\r\n".toByteArray()))
        assertEquals(3, AttestationRoots.certificates(google + resource("own-root.pem").toByteArray())?.size)
    }

    @Test
    fun `anything but plain certificate blocks is refused`() {
        val text = google.decodeToString()
        val own = resource("own-root.pem")
        val refused = mapOf(
            "PKCS#7 bag first" to resource("own-root-bag.pem") + text,
            "X509 CERTIFICATE" to text + own.replace(" CERTIFICATE-----", " X509 CERTIFICATE-----"),
            "TRUSTED CERTIFICATE" to text + resource("own-root-trusted.pem"),
            "another block between" to own.replace(" CERTIFICATE-----", " PUBLIC KEY-----") + text,
            "a comment" to "# roots\n$text",
            "a header in a block" to text.replaceFirst("-----BEGIN CERTIFICATE-----\n", "-----BEGIN CERTIFICATE-----\nProc-Type: 4,ENCRYPTED\n\n"),
            "no end" to text.substringBeforeLast("-----END CERTIFICATE-----"),
            "not base64" to text.replaceFirst("MII", "MI*"),
            "a byte outside ASCII" to text + " ",
            "two certificates in one block" to text.replaceFirst("-----END CERTIFICATE-----\n-----BEGIN CERTIFICATE-----\n", ""),
        )
        assertEquals(emptyMap<String, Set<String>?>(), refused.mapValues { AttestationRoots.keys(it.value.toByteArray()) }.filterValues { it != null })
    }
}
