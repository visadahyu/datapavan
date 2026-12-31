package org.visadahyu.datapavan.audit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class AttestationFieldsTest {
    /** The record `encodes_the_record_the_app_decodes` in `core/jni` writes: one layout on both sides. */
    private val record = (
        "03" +
            "000000000000012c" +
            "0000000000000001" +
            "0000000000000001" +
            "0000000000000001" +
            "0000000000027100" +
            "000000000003170b" +
            "0000000000031706" +
            "ffffffffffffffff" +
            "0000000000000007" +
            "0000000000000001" +
            "00000003" + "616263" +
            "00000002" + "aabb" +
            "ffffffff" +
            "00000006" + "676f6f676c65" +
            "ffffffff" +
            "ffffffff" +
            "00000006" + "476f6f676c65" +
            "0000000b" + "506978656c20392050726f" +
            "00000007" + "6f72672e617070" +
            "00000020" + "c1".repeat(32)
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `reads the record the engine writes`() {
        val fields = requireNotNull(AttestationFields.decode(record))
        assertEquals(300L, fields.attestationVersion)
        assertEquals(1, fields.securityLevel)
        assertEquals(true, fields.deviceLocked)
        assertEquals(1, fields.verifiedBoot)
        assertEquals(160_000, fields.osVersion)
        assertEquals(202_507, fields.osPatchLevel)
        assertEquals(202_502, fields.vendorPatchLevel)
        assertNull(fields.bootPatchLevel)
        assertArrayEquals("abc".toByteArray(), fields.challenge)
        assertArrayEquals(byteArrayOf(0xaa.toByte(), 0xbb.toByte()), fields.verifiedBootKey)
        assertNull(fields.verifiedBootHash)
        assertEquals("google", fields.brand)
        assertNull(fields.device)
        assertNull(fields.product)
        assertEquals("Google", fields.manufacturer)
        assertEquals("Pixel 9 Pro", fields.model)
        assertEquals(7, fields.solePurpose)
        assertEquals(true, fields.generated)
        assertEquals("org.app", fields.applicationPackage)
        assertEquals("c1".repeat(32), fields.applicationSigner)
    }

    @Test
    fun `reads a key of which no more is told as one that says nothing`() {
        val nothing = record.copyOf(PURPOSE) + ByteArray(8) { -1 } + ByteArray(8) + record.copyOfRange(CHALLENGE, ASKED) + ByteArray(8) { -1 }
        val fields = requireNotNull(AttestationFields.decode(nothing))
        assertNull(fields.solePurpose)
        assertEquals(false, fields.generated)
        assertNull(fields.applicationPackage)
        assertNull(fields.applicationSigner)
        assertEquals("Pixel 9 Pro", fields.model)
    }

    @Test
    fun `reads the app that asked whole or not at all`() {
        fun with(name: ByteArray?, signer: ByteArray?) = requireNotNull(
            AttestationFields.decode(
                listOf(name, signer).fold(record.copyOf(ASKED)) { made, bytes ->
                    made + ByteBuffer.allocate(4).putInt(bytes?.size ?: -1).array() + (bytes ?: ByteArray(0))
                },
            ),
        ).let { it.applicationPackage to it.applicationSigner }
        val name = "org.app".toByteArray()
        val signer = ByteArray(32) { 1 }
        assertEquals("org.app" to "01".repeat(32), with(name, signer))
        val longest = ByteArray(AttestationFields.MAX_PACKAGE_BYTES) { 'a'.code.toByte() }
        assertEquals("a".repeat(223), with(longest, signer).first)
        for ((badName, badSigner) in listOf(
            null to signer, name to null, ByteArray(0) to signer, longest + longest[0] to signer, byteArrayOf(-1) to signer,
            name to ByteArray(31), name to ByteArray(33),
        )) assertEquals(null to null, with(badName, badSigner))
    }

    @Test
    fun `reads an ID that is not UTF-8 as absent`() {
        // The model's last byte made a lone continuation byte, then a lead byte without its continuation.
        for (bad in listOf(0x80, 0xc3)) {
            val fields = requireNotNull(AttestationFields.decode(record.copyOf().also { it[ASKED - 1] = bad.toByte() }))
            assertNull(fields.model)
            assertEquals("Google", fields.manufacturer)
        }
    }

    @Test
    fun `reads an ID that is empty or longer than the engine's cap as absent`() {
        // The model, the last ID, replaced by one of n bytes.
        val modelAt = ASKED - 4 - 11
        fun withModel(n: Int) = requireNotNull(
            AttestationFields.decode(
                record.copyOf(modelAt) + ByteBuffer.allocate(4).putInt(n).array() + ByteArray(n) { 'M'.code.toByte() } + record.copyOfRange(ASKED, record.size),
            ),
        )
        assertEquals("M".repeat(256), withModel(AttestationFields.MAX_ID_BYTES).model)
        assertEquals("M", withModel(1).model)
        assertNull(withModel(AttestationFields.MAX_ID_BYTES + 1).model)
        assertNull(withModel(0).model)
        // The rest still read.
        assertEquals("Google", withModel(0).manufacturer)
        assertEquals("Pixel 9 Pro", requireNotNull(AttestationFields.decode(record)).model)
    }

    @Test
    fun `refuses anything else`() {
        assertNull(AttestationFields.decode(ByteArray(0)))
        assertNull(AttestationFields.decode(record.copyOf(record.size - 1)))
        assertNull(AttestationFields.decode(record + 0))
        // Format 1, from before the attested IDs, format 2, from before a second phone's check, and any other.
        for (format in listOf(1, 2, 4)) assertNull(AttestationFields.decode(record.copyOf().also { it[0] = format.toByte() }))
        // The last length, past the end.
        assertNull(AttestationFields.decode(record.copyOf().also { it[it.size - 33] = 0x21 }))
        // A length beyond the record, a negative one other than -1, and a challenge that is absent.
        assertNull(AttestationFields.decode(record.copyOf().also { it[CHALLENGE + 3] = 0x7f }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[CHALLENGE] = 0xfe.toByte() }))
        val noChallenge = record.copyOf(CHALLENGE) + byteArrayOf(-1, -1, -1, -1) + record.copyOfRange(CHALLENGE + 7, record.size)
        assertNull(AttestationFields.decode(noChallenge))
        // A value too large for an Int, and values outside their ranges.
        assertNull(AttestationFields.decode(record.copyOf().also { it[33] = 1 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[16] = 3 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[24] = 2 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[32] = 4 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[PURPOSE + 3] = 1 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[PURPOSE + 15] = 2 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it.fill(-1, PURPOSE + 8, PURPOSE + 16) }))
    }

    private companion object {
        /** Where the ninth integer stands, the key's purpose, and with it the tenth. */
        const val PURPOSE = 1 + 8 * 8

        /** Where the first byte string stands, the challenge. */
        const val CHALLENGE = 1 + 10 * 8

        /** Where the last two byte strings stand, the app's name and its signer's digest. */
        const val ASKED = CHALLENGE + 4 + 3 + 4 + 2 + 4 + 4 + 6 + 4 + 4 + 4 + 6 + 4 + 11
    }
}
