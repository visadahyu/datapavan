package org.visadahyu.datapavan.network.lock

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Log
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileValue
import org.visadahyu.datapavan.safety.Stores

/**
 * Advanced's own lock in the network process (ADR 0040, decision 3; W9, part 1, decision 6): [LockCore] with the
 * phone's Keystore and clock, and the gate's state for the screens ([gate]). Not `ConnectionLog.Lock`, which is the
 * log key's state.
 *
 * It guards every screen of the network part: the network screen, "Now", the guides, the profile's screen with the
 * lock's and PanicKit's settings, and PanicKit's connection; each composes the lock screen in place of its own while
 * [gate] is not [Gate.OPEN], and reads nothing behind it. It locks at each process start, at screen-off, when the last
 * guarded screen has left and its timeout passed, by "Lock now" and by any PanicKit trigger; under ADR 0047's profile
 * at once on leaving, with the timeout greyed.
 *
 * No biometric: ADR 0040's threat is a forced unlock, and a finger or a face is easier to force than a code;
 * `BiometricPrompt` with the device's own credential would let the phone's code open Advanced, which ADR 0040 decision
 * 3 is there to prevent.
 */
object AppLock {
    /** What the network part's screens show. */
    enum class Gate {
        /** The screens' own content. */
        OPEN,

        /** The lock screen. */
        LOCKED,

        /**
         * ADR 0047's profile holds and no code is set: a code first. It holds when the switch is on, and in Advanced also
         * while it was never answered (review K1): a new install, or after a forgotten code's wipe under the profile.
         */
        SET_CODE,

        /**
         * A code is set and can no longer be checked, its key gone or its file unreadable: only the forgotten-code route is
         * offered, never a quiet new key.
         */
        KEY_LOST,
    }

    private val gateFlow = MutableStateFlow(Gate.LOCKED)

    /** The gate, kept current as the lock changes. */
    val gate: StateFlow<Gate> get() = gateFlow.asStateFlow()

    @Volatile
    private var core: LockCore? = null

    fun of(context: Context): LockCore = core ?: synchronized(this) {
        core ?: run {
            val app = context.applicationContext
            KeystoreHmac.screenLockSet = { app.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure != false }
            LockCore(FileStore(File(app.noBackupFilesDir, Stores.LOCK.name)), KeystoreHmac, SystemClock::elapsedRealtime) { size ->
                ByteArray(size).also { SecureRandom().nextBytes(it) }
            }.also { core = it }
        }
    }.also { refresh(context) }

    /** A try found the key unusable (invalidated rather than gone): only the forgotten-code route is left. */
    @Volatile
    private var lostSeen = false

    fun lost(context: Context) {
        lostSeen = true
        refresh(context)
    }

    /** Sets [code] (zeroed after), its PBKDF2 count calibrated on this phone; off the main thread. */
    fun set(context: Context, code: CharArray) {
        of(context).set(code, calibrate())
        lostSeen = false
        refresh(context)
    }

    /**
     * [set], saying whether the code was set: a Keystore that refuses a key, a file that cannot be written, or a key not
     * usable now is said on the screen, never the end of `:network`, which carries the tunnel (review N10).
     */
    fun trySet(context: Context, code: CharArray): Boolean = try {
        set(context, code)
        true
    } catch (e: GeneralSecurityException) {
        failed(context, code, e)
    } catch (e: java.io.IOException) {
        failed(context, code, e)
    } catch (e: LockCore.KeyLost) {
        failed(context, code, e)
    } catch (e: LockCore.UnavailableNow) {
        failed(context, code, e)
    } catch (e: ProviderException) {
        failed(context, code, e)
    }

    private fun failed(context: Context, code: CharArray, e: Exception): Boolean {
        code.fill('\u0000')
        Log.w(TAG, "The code could not be set", e)
        refresh(context)
        return false
    }

    /** Works the gate out again from the lock and the switch. */
    fun refresh(context: Context) {
        val lock = core ?: return
        if (!lock.hasCode) lostSeen = false
        gateFlow.value = gateFor(Profile.value(context), lock.hasCode, lock.keyLost || lostSeen, lock.open)
    }

    /**
     * The gate for the switch's stored [value], read as this edition reads it ([Profile.effective]: unasked is on in
     * Advanced, the only edition with this lock), so that a new install's screens are behind a code (review K1).
     */
    internal fun gateFor(value: ProfileValue, hasCode: Boolean, keyLost: Boolean, open: Boolean): Gate = when {
        keyLost -> Gate.KEY_LOST
        !hasCode && Profile.effective(value, advanced = true) -> Gate.SET_CODE
        !hasCode -> Gate.OPEN
        open -> Gate.OPEN
        else -> Gate.LOCKED
    }

    /** Whether the screens may show their content now. */
    fun isOpen(context: Context): Boolean {
        of(context)
        return gateFlow.value == Gate.OPEN
    }

    fun lock(context: Context) {
        of(context).lock()
        refresh(context)
    }

    /** Calibrates PBKDF2's count on this phone: one run of [PROBE] iterations, scaled to [LockCore.TARGET_MS]. */
    fun calibrate(): Int {
        val started = SystemClock.elapsedRealtime()
        LockCore.pbkdf2("calibrate".toCharArray(), ByteArray(LockCore.SALT_BYTES), PROBE).fill(0)
        return LockCore.calibrated(PROBE, SystemClock.elapsedRealtime() - started)
    }

    private const val PROBE = 20_000

    /** The lock's file, written whole by a new file renamed onto it. */
    private class FileStore(private val file: File) : LockCore.Store {
        // As AtomicFile reads it: the file, or the backup a write cut short left in its place.
        override fun exists(): Boolean = file.isFile || File(file.parentFile, file.name + ".bak").isFile

        override fun read(): ByteArray? = Profile.atomicIo.read(file)

        override fun write(bytes: ByteArray) = Profile.atomicIo.write(file, bytes)

        override fun delete() = Profile.atomicIo.delete(file)
    }

    /**
     * The lock's HMAC-SHA256 key, `network-lock`: never leaving the Keystore, in StrongBox first, usable only while the
     * phone is unlocked where the phone allows it (`setUnlockedDeviceRequired`; the code is checked only on a visible
     * screen of an unlocked phone, and the tunnel never reads this key), as the log's key pair falls back (ADR 0037).
     */
    private object KeystoreHmac : LockCore.Hmac {
        private const val PROVIDER = "AndroidKeyStore"
        private val alias = Stores.LOCK_KEY.name

        private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }

        // Lost only when the Keystore says the alias is not there: an error that passes is not a lost key, and the try
        // then reads the Keystore as busy (review N9).
        override fun exists(): Boolean = try {
            store().containsAlias(alias)
        } catch (e: GeneralSecurityException) {
            true
        } catch (e: java.io.IOException) {
            true
        }

        /**
         * Whether the phone has a screen lock (`KeyguardManager.isDeviceSecure`), set by [of]; true until then, so that a
         * key is never made without the unlocked-device flag on a guess.
         */
        @Volatile
        var screenLockSet: () -> Boolean = { true }

        override fun create() {
            for ((strongBox, unlocked) in listOf(true to true, false to true, false to false)) {
                try {
                    val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN) // Stores: LOCK_KEY
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setUnlockedDeviceRequired(unlocked)
                        .setIsStrongBoxBacked(strongBox)
                        .build()
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, PROVIDER).apply { init(spec) }.generateKey()
                    // Android 12's Keystore can make a key tied to the screen lock after the screen lock was removed, and
                    // then not use it on the unlocked phone ("Required super decryption key is not in memory"): the code
                    // could then never be set. A key the phone made but cannot use with no screen lock is a refusal too,
                    // as where the phone refuses to make it (BH1 unit 3, CI run 49556583015 on Android 12).
                    if (unlocked && !screenLockSet() && !usable()) {
                        Log.w(TAG, "The lock's key was made but cannot be used with no screen lock: strongBox=$strongBox")
                        delete()
                        continue
                    }
                    return
                } catch (e: StrongBoxUnavailableException) {
                    continue
                } catch (e: GeneralSecurityException) {
                    Log.w(TAG, "The lock's key was refused: strongBox=$strongBox unlocked=$unlocked", e)
                } catch (e: ProviderException) {
                    Log.w(TAG, "The lock's key was refused: strongBox=$strongBox unlocked=$unlocked", e)
                }
            }
            throw GeneralSecurityException("No key for the lock")
        }

        // Lost only when the alias is not there or the key was invalidated for good, which some versions report
        // inside an UnrecoverableKeyException; any other error is a Keystore not usable now (review N9).
        override fun mac(data: ByteArray): ByteArray {
            val key = try {
                store().getKey(alias, null) as? SecretKey
            } catch (e: GeneralSecurityException) {
                throw if (invalidated(e)) LockCore.KeyLost() else LockCore.UnavailableNow()
            } catch (e: java.io.IOException) {
                throw LockCore.UnavailableNow()
            } catch (e: ProviderException) {
                throw if (invalidated(e)) LockCore.KeyLost() else LockCore.UnavailableNow()
            } ?: throw LockCore.KeyLost()
            return try {
                Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(data)
            } catch (e: GeneralSecurityException) {
                throw if (invalidated(e)) LockCore.KeyLost() else LockCore.UnavailableNow()
            } catch (e: ProviderException) {
                throw if (invalidated(e)) LockCore.KeyLost() else LockCore.UnavailableNow()
            }
        }

        private fun invalidated(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8).any { it is KeyPermanentlyInvalidatedException }

        /** Whether the key gives an HMAC now. */
        private fun usable(): Boolean = try {
            mac(ByteArray(0))
            true
        } catch (e: LockCore.UnavailableNow) {
            false
        } catch (e: LockCore.KeyLost) {
            false
        }

        override fun delete() {
            try {
                store().deleteEntry(alias)
            } catch (e: GeneralSecurityException) {
                Log.w(TAG, "The lock's key could not be deleted", e)
            } catch (e: java.io.IOException) {
                Log.w(TAG, "The lock's key could not be deleted", e)
            }
        }
    }

    private const val TAG = "NetworkLock"
}
