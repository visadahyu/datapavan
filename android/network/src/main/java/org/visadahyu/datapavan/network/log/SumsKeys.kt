package org.visadahyu.datapavan.network.log

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The keys of the days' sums, kept so that the sums of all days that are over open by one use of the Keystore's key (ADR 0037, decision
 * 2): each sealed under one key for all of them, the past's, which is stored only wrapped as a day key is. What is sealed here is never a
 * day key but the key derived from it for that day's sums alone ([Sealer.sumsKey]), so the past's key opens no record of any day.
 *
 * It is a copy to be quicker by: the day's own wrapped key stays, and whatever does not open here is read by that.
 */
internal object SumsKeys {
    private const val NONCE = 12
    private const val TAG_BITS = 128
    private const val SEALED = NONCE + Sealer.KEY + TAG_BITS / 8

    /**
     * [sums], the key of the sums under the day key [id] of [day], sealed under [past]. It is bound to that key's row, its day and to
     * [wrapped], the day key as the row has it: SQLite may give the number of a row that went to another.
     */
    fun seal(past: ByteArray, sums: ByteArray, id: Long, day: Long, wrapped: ByteArray): ByteArray {
        require(sums.size == Sealer.KEY)
        val nonce = Sealer.random(NONCE)
        return nonce + cipher(Cipher.ENCRYPT_MODE, past, nonce, id, day, wrapped).doFinal(sums)
    }

    /** The key that [sealed] holds, or null if it was not sealed under [past] for this very day key. */
    fun open(past: ByteArray, sealed: ByteArray, id: Long, day: Long, wrapped: ByteArray): ByteArray? {
        if (sealed.size != SEALED) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, past, sealed.copyOf(NONCE), id, day, wrapped).doFinal(sealed, NONCE, sealed.size - NONCE)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, past: ByteArray, nonce: ByteArray, id: Long, day: Long, wrapped: ByteArray): Cipher {
        val hash = MessageDigest.getInstance("SHA-256").digest(wrapped)
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(past, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(ByteBuffer.allocate(16 + hash.size).order(ByteOrder.LITTLE_ENDIAN).putLong(day).putLong(id).put(hash).array())
        }
    }

    /**
     * The keys of the days' sums that one reading of the days met, by the rows of their day keys: those that the past's key opened, and those
     * that their own day's did. It lives as long as the reading, whose sums say as much. [ConnectionLog] alone fills it, on its own thread.
     */
    class Met {
        internal val keys = HashMap<Long, ByteArray>()

        /** Whether one of them was opened by its own day's key, not being kept yet. */
        internal var anew = false

        /** The log's wipes as the reading began: after another none of these keys is the log's. */
        internal var wipes: Int? = null

        internal fun add(id: Long, key: ByteArray, kept: Boolean) {
            if (!kept) anew = true
            keys.put(id, key)?.fill(0)
        }

        fun forget() {
            keys.values.forEach { it.fill(0) }
            keys.clear()
            anew = false
        }
    }
}
