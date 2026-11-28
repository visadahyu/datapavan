package org.visadahyu.datapavan.audit

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * The fields of a key attestation's KeyDescription, as the Rust engine decodes them in the parsers' isolated
 * process (`core/jni`, `encode`). Absent values are null. [challenge] is the KeyDescription's own field. The others
 * after [securityLevel] (the lock and boot states, the OS version, the patch levels and the boot key and hash) come
 * from one authorization list: with a [securityLevel] of 1 or 2, the one the secure hardware enforces itself, never
 * the one the system writes; with 0, the system's, whose word they then are. So do the attested IDs (the identity
 * unit, ADR 0056), present only for a key made with the device's properties: each is the keystore's bytes read as
 * strict UTF-8, and absent where they are not, or where they are not 1 to [MAX_ID_BYTES] bytes, as the engine reads
 * them.
 */
class AttestationFields(
    val attestationVersion: Long,
    /** 0 software, 1 trusted execution environment, 2 secure chip: the weaker of the attestation's and the key's. */
    val securityLevel: Int,
    val deviceLocked: Boolean?,
    /** 0 verified, 1 self-signed, 2 unverified, 3 failed. */
    val verifiedBoot: Int?,
    /** Android's version as `MMmmpp`. */
    val osVersion: Int?,
    /** Patch levels as `YYYYMM`. */
    val osPatchLevel: Int?,
    val vendorPatchLevel: Int?,
    val bootPatchLevel: Int?,
    /** The challenge the key was generated with, which the app compares with its own. */
    val challenge: ByteArray,
    /** A digest of the key that verified the system. */
    val verifiedBootKey: ByteArray?,
    /** A digest of the verified boot images. */
    val verifiedBootHash: ByteArray?,
    /** The attested brand, device, product, manufacturer and model, as the factory set them up. */
    val brand: String? = null,
    val device: String? = null,
    val product: String? = null,
    val manufacturer: String? = null,
    val model: String? = null,
) {
    companion object {
        /** Format of the record, which `core/jni` writes. */
        private const val FORMAT: Byte = 2

        /**
         * The longest attested ID, in bytes: `core/engine`'s `attestation::MAX_ID_BYTES`. The engine never writes a
         * longer or an empty one; the app holds the same bounds itself, since the record comes from another process
         * (the identity unit's review, n3).
         */
        internal const val MAX_ID_BYTES = 256

        /**
         * Reads the record that NativeCore.parseAttestation returns, or null when it is not one: it comes from
         * the isolated process, so it is checked like any input.
         */
        fun decode(record: ByteArray): AttestationFields? = try {
            val buffer = ByteBuffer.wrap(record)
            if (buffer.get() != FORMAT) {
                null
            } else {
                val numbers = LongArray(8) { buffer.getLong() }
                val bytes = List(8) { bytes(buffer) }
                val challenge = bytes[0]
                val valid = numbers[0] in 0..UInt.MAX_VALUE.toLong() && numbers[1] in 0..2 && numbers[2] in -1..1 &&
                    numbers[3] in -1..3 && numbers.drop(4).all { it in -1..Int.MAX_VALUE.toLong() }
                if (buffer.hasRemaining() || challenge == null || !valid) {
                    null
                } else {
                    fun int(index: Int) = numbers[index].takeIf { it >= 0 }?.toInt()
                    AttestationFields(
                        attestationVersion = numbers[0],
                        securityLevel = numbers[1].toInt(),
                        deviceLocked = int(2)?.let { it == 1 },
                        verifiedBoot = int(3),
                        osVersion = int(4),
                        osPatchLevel = int(5),
                        vendorPatchLevel = int(6),
                        bootPatchLevel = int(7),
                        challenge = challenge,
                        verifiedBootKey = bytes[1],
                        verifiedBootHash = bytes[2],
                        brand = id(bytes[3]),
                        device = id(bytes[4]),
                        product = id(bytes[5]),
                        manufacturer = id(bytes[6]),
                        model = id(bytes[7]),
                    )
                }
            }
        } catch (_: BufferUnderflowException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        /** An attested ID: [bytes] of 1 to [MAX_ID_BYTES] bytes as UTF-8, or null. */
        private fun id(bytes: ByteArray?): String? = bytes?.takeIf { it.size in 1..MAX_ID_BYTES }?.let(::utf8)

        /** [bytes] as UTF-8, or null where they are not valid UTF-8. */
        private fun utf8(bytes: ByteArray): String? = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

        private fun bytes(buffer: ByteBuffer): ByteArray? {
            val length = buffer.getInt()
            if (length == -1) return null
            require(length >= 0 && length <= buffer.remaining())
            return ByteArray(length).also { buffer.get(it) }
        }
    }
}
