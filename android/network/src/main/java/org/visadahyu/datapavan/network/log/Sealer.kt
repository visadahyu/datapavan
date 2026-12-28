package org.visadahyu.datapavan.network.log

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Seals and opens the records of one day key (ADR 0037): AES-256-GCM under a key derived from the
 * day key, a fresh 96-bit nonce per record, and the day, the key's row and the app's token as
 * associated data. The token is an HMAC of the UID under a second derived key, so that it links one
 * app's rows under that key and nothing else.
 *
 * What the day adds up to is sealed under a third derived key ([ofSums]), which opens that alone (ADR 0037, decision 2).
 *
 * Not for two threads at once: the log has its own.
 */
class Sealer(dayKey: ByteArray, private val day: Long, val keyId: Long) {
    private val sealKey = SecretKeySpec(derive(dayKey, "datapavan-network log seal"), "AES")
    private val tokenKey = SecretKeySpec(derive(dayKey, "datapavan-network log token"), "HmacSHA256")

    private val sums = derive(dayKey, "datapavan-network log sums")

    /** One cipher for all the rows that are opened, set anew for each, where a long day has thousands. */
    private val opener by lazy(LazyThreadSafetyMode.NONE) { Cipher.getInstance("AES/GCM/NoPadding") }

    /** What seals the day's sums, by a key of their own. */
    val ofSums: Sealer by lazy(LazyThreadSafetyMode.NONE) { Sealer(sums, day, keyId) }

    /** The token of the row of the day's sums, by which it is found without the day's others. */
    val sumsToken: ByteArray by lazy(LazyThreadSafetyMode.NONE) { ofSums.token(SUMS) }

    /** The key that [ofSums] is made from: it opens the sums of the day and no record of it. */
    fun sumsKey(): ByteArray = sums.copyOf()

    /** The token of the app with `uid` (null: Android did not name it). */
    fun token(uid: Int?): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(tokenKey)
        val bytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(uid ?: -1).array()
        return mac.doFinal(bytes).copyOf(TOKEN)
    }

    /** The record sealed: nonce, then ciphertext and tag. */
    fun seal(record: ByteArray, token: ByteArray): ByteArray {
        val nonce = random(NONCE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, sealKey, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(associated(token))
        return nonce + cipher.doFinal(record)
    }

    /** The record a sealed row holds, or null if it was not sealed under this key for this token. */
    fun open(sealed: ByteArray, token: ByteArray): ByteArray? {
        if (sealed.size < NONCE + TAG_BITS / 8) return null
        return try {
            opener.init(Cipher.DECRYPT_MODE, sealKey, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE))
            opener.updateAAD(associated(token))
            opener.doFinal(sealed, NONCE, sealed.size - NONCE)
        } catch (e: java.security.GeneralSecurityException) {
            null
        }
    }

    private fun associated(token: ByteArray): ByteArray =
        ByteBuffer.allocate(16 + TOKEN).order(ByteOrder.LITTLE_ENDIAN).putLong(day).putLong(keyId).put(token).array()

    companion object {
        /** A day key's length: 256 bits. */
        const val KEY = 32

        /** In the place of an app's UID in the token of a day's sums: no UID is below nought. */
        const val SUMS = -2
        private const val NONCE = 12
        private const val TAG_BITS = 128
        private const val TOKEN = 8
        private val random = SecureRandom()

        /** A fresh day key. */
        fun newDayKey(): ByteArray = random(KEY)

        /** So many fresh random bytes. */
        internal fun random(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

        /** HMAC-SHA-256 of `label` under the day key: one key for each use. */
        private fun derive(dayKey: ByteArray, label: String): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(dayKey, "HmacSHA256"))
            return mac.doFinal(label.toByteArray(Charsets.US_ASCII))
        }
    }
}
