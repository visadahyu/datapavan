package org.visadahyu.datapavan.network.log

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Log
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.RSAKeyGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/** Whether the phone has a screen lock now (`KeyguardManager.isDeviceSecure`), for [KeystoreWrap]; true when unknown. */
fun screenLockOf(context: Context): () -> Boolean {
    val app = context.applicationContext
    return { app.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != false }
}

/** Wraps day keys for storage and unwraps them for reading (ADR 0037). */
interface KeyWrap {
    /** The day key wrapped, ready to store. Works on a locked phone. */
    fun wrap(dayKey: ByteArray): ByteArray

    /** The day key, or null when it cannot be unwrapped now (a locked phone) or at all. */
    fun unwrap(wrapped: ByteArray): ByteArray?

    /** Destroys the key that unwraps, so that nothing wrapped with it can be read again. */
    fun destroy()

    /** Whether the key exists. */
    fun exists(): Boolean

    /** Whether the key opens now what it wraps, as on an unlocked phone: a day key that it does not open then was wrapped by one that is gone. */
    fun opens(): Boolean = exists() && try {
        val probe = ByteArray(32).also(SecureRandom()::nextBytes)
        unwrap(wrap(probe)).contentEquals(probe)
    } catch (e: GeneralSecurityException) {
        false
    }
}

/**
 * The Keystore's RSA key pair for the log: its private key never leaves the Keystore and works only
 * while the phone is unlocked; the public key wraps each day key with RSA-OAEP. RSA-2048 in StrongBox
 * where the phone has one (StrongBox's largest RSA key), otherwise RSA-3072 in the trusted environment.
 */
class KeystoreWrap(
    private val prefs: SharedPreferences,
    private val alias: String,
    /**
     * Whether the phone has a screen lock (`KeyguardManager.isDeviceSecure`); true when not told, so that a key pair is
     * never made without the unlocked-device flag on a guess.
     */
    private val screenLockSet: () -> Boolean = { true },
) : KeyWrap {
    private val keyStore: KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }

    /** Whether the key pair works only on an unlocked phone; false where the phone refused that. */
    val unlockedOnly: Boolean get() = prefs.getBoolean(UNLOCKED_ONLY, true)

    override fun wrap(dayKey: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, publicKey(), OAEP)
        return cipher.doFinal(dayKey)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray? = try {
        val key = keyStore.getKey(alias, null) as? PrivateKey
        key?.let {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, it, OAEP)
            cipher.doFinal(wrapped)
        }
    } catch (e: GeneralSecurityException) {
        // A locked phone, or a key that is gone.
        null
    }

    override fun exists(): Boolean = try {
        keyStore.containsAlias(alias)
    } catch (e: GeneralSecurityException) {
        false
    }

    override fun destroy() {
        try {
            keyStore.deleteEntry(alias)
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "The log's key could not be deleted", e)
        }
    }

    private fun publicKey() = (keyStore.getCertificate(alias) ?: generate().let { keyStore.getCertificate(alias) }).publicKey

    private fun generate() {
        for ((strongBox, bits, unlocked) in listOf(Triple(true, 2048, true), Triple(false, 3072, true), Triple(false, 3072, false))) {
            try {
                val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT) // Stores: LOG_KEY
                    .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(bits, RSAKeyGenParameterSpec.F4))
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .setUnlockedDeviceRequired(unlocked)
                    .setIsStrongBoxBacked(strongBox)
                    .build()
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER).apply { initialize(spec) }.generateKeyPair()
                // Android 12's Keystore can make a key pair tied to the screen lock after the screen lock was removed and
                // then not use its private key on the unlocked phone ("Required super decryption key is not in memory"),
                // while its public key still wraps: every earlier day written under it could never be read again. A key
                // pair the phone made but cannot use with no screen lock is a refusal too, as where the phone refuses to
                // make it (BH1 unit 3, the log's model test on CI run 50055542414, Android 12; AppLock's key the same).
                if (unlocked && !screenLockSet() && !usable()) {
                    Log.w(TAG, "The log's key pair was made but cannot be used with no screen lock: strongBox=$strongBox bits=$bits")
                    destroy()
                    continue
                }
                prefs.edit { putBoolean(UNLOCKED_ONLY, unlocked) }
                return
            } catch (e: StrongBoxUnavailableException) {
                continue
            } catch (e: GeneralSecurityException) {
                // Some phones refuse a combination: try the next one (ADR 0037, "Keystore behaviour").
                Log.w(TAG, "Key pair refused: strongBox=$strongBox bits=$bits unlocked=$unlocked", e)
            } catch (e: java.security.ProviderException) {
                Log.w(TAG, "Key pair refused: strongBox=$strongBox bits=$bits unlocked=$unlocked", e)
            }
        }
        throw GeneralSecurityException("No key pair for the log")
    }

    /** Whether the key pair just made opens now what it wraps, by the same ways as [wrap] and [unwrap]. */
    private fun usable(): Boolean = try {
        val probe = ByteArray(PROBE_BYTES).also { SecureRandom().nextBytes(it) }
        val public = keyStore.getCertificate(alias)?.publicKey
        val key = keyStore.getKey(alias, null) as? PrivateKey
        public != null && key != null && Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, OAEP)
            doFinal(
                Cipher.getInstance(TRANSFORMATION).run {
                    init(Cipher.ENCRYPT_MODE, public, OAEP)
                    doFinal(probe)
                },
            )
        }.contentEquals(probe)
    } catch (e: GeneralSecurityException) {
        false
    } catch (e: java.security.ProviderException) {
        false
    }

    private companion object {
        const val TAG = "NetworkLog"
        const val PROBE_BYTES = 32
        const val PROVIDER = "AndroidKeyStore"
        const val UNLOCKED_ONLY = "log_key_unlocked_only"
        const val TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"

        /** SHA-256 for OAEP, SHA-1 for its MGF1: the combination every Keystore version accepts. */
        val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    }
}
