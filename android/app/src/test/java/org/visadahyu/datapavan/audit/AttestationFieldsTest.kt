package org.visadahyu.datapavan.audit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttestationFieldsTest {
    /** The record `encodes_the_record_the_app_decodes` in `core/jni` writes: one layout on both sides. */
    private val record = (
        "02" +
            "000000000000012c" +
            "0000000000000001" +
            "0000000000000001" +
            "0000000000000001" +
            "0000000000027100" +
            "000000000003170b" +
            "0000000000031706" +
            "ffffffffffffffff" +
            "00000003" + "616263" +
            "00000002" + "aabb" +
            "ffffffff" +
            "00000006" + "676f6f676c65" +
            "ffffffff" +
            "ffffffff" +
            "00000006" + "476f6f676c65" +
            "0000000b" + "506978656c20392050726f"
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
    }

    @Test
    fun `reads an ID that is not UTF-8 as absent`() {
        // The model's last byte made a lone continuation byte, then a lead byte without its continuation.
        for (bad in listOf(0x80, 0xc3)) {
            val fields = requireNotNull(AttestationFields.decode(record.copyOf().also { it[it.size - 1] = bad.toByte() }))
            assertNull(fields.model)
            assertEquals("Google", fields.manufacturer)
        }
    }

    @Test
    fun `reads an ID that is empty or longer than the engine's cap as absent`() {
        // The model, the record's last field, replaced by an ID of n bytes.
        val modelAt = record.size - 4 - 11
        fun withModel(n: Int) = requireNotNull(
            AttestationFields.decode(
                record.copyOf(modelAt) + java.nio.ByteBuffer.allocate(4).putInt(n).array() + ByteArray(n) { 'M'.code.toByte() },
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
        // Format 1, from before the attested IDs, and any other.
        assertNull(AttestationFields.decode(record.copyOf().also { it[0] = 1 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[0] = 3 }))
        // An ID's length past the end.
        assertNull(AttestationFields.decode(record.copyOf().also { it[it.size - 12] = 0x0c }))
        // A length beyond the record, a negative one other than -1, and a challenge that is absent.
        assertNull(AttestationFields.decode(record.copyOf().also { it[65 + 3] = 0x7f }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[65] = 0xfe.toByte() }))
        val noChallenge = record.copyOf(65) + byteArrayOf(-1, -1, -1, -1) + record.copyOfRange(72, record.size)
        assertNull(AttestationFields.decode(noChallenge))
        // A value too large for an Int, and values outside their ranges.
        assertNull(AttestationFields.decode(record.copyOf().also { it[33] = 1 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[16] = 3 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[24] = 2 }))
        assertNull(AttestationFields.decode(record.copyOf().also { it[32] = 4 }))
    }
}
