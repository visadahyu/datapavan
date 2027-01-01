package org.visadahyu.datapavan.verifier

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import org.visadahyu.datapavan.safety.LockedFile
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.verifier.RecordParts.date
import org.visadahyu.datapavan.verifier.RecordParts.flag
import org.visadahyu.datapavan.verifier.RecordParts.hex
import org.visadahyu.datapavan.verifier.RecordParts.key
import org.visadahyu.datapavan.verifier.RecordParts.month
import org.visadahyu.datapavan.verifier.RecordParts.string
import org.visadahyu.datapavan.verifier.RecordParts.text
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What a [Seal] made of something sealed. */
internal sealed interface Unsealed {
    class Plain(val bytes: ByteArray) : Unsealed

    /** It cannot be opened now: the phone is locked, or the keystore erred. */
    data object Closed : Unsealed

    /** It can never be opened again: the key is gone, or these are not bytes that it sealed. */
    data object Lost : Unsealed
}

/** The key that the phones which are remembered are sealed under; the keystore's on a phone ([KeystoreSeal]), another in tests. */
internal interface Seal {
    /** [plain], sealed, by a key that this makes where there is none; throws where the keystore fails. */
    fun seal(plain: ByteArray): ByteArray

    /** What was [sealed]; throws where the keystore fails, which is the same as [Unsealed.Closed]. */
    fun open(sealed: ByteArray): Unsealed

    /** Destroys the key, if there is one: nothing that it sealed opens again. Throws where the keystore fails. */
    fun destroy()
}

/**
 * The phones that are remembered, as one file sealed whole under a key of its own (ADR 0071, decision 7): in the folder that no backup takes, and there only
 * while there is one. It is written beside the old file and renamed into its place.
 */
internal class SealedPhones(private val file: File, private val io: LockedFile.Io, private val seal: Seal) : PhonesPlace {
    /** Whether there is one; Android 10's AtomicFile leaves the old one under a name of its own where a writing was cut short. */
    private val exists: Boolean get() = file.isFile || File(file.parentFile, "${file.name}.bak").isFile

    override fun read(): Held {
        if (!exists) return Held.Phones(emptyList())
        return when (val opened = io.read(file)?.let(::opened)) {
            null, Unsealed.Closed -> Held.Closed
            Unsealed.Lost -> Held.Lost
            is Unsealed.Plain -> PhonesRecord.decode(opened.bytes)?.let(Held::Phones) ?: Held.Lost
        }
    }

    /** A keystore's errors come in many forms: a GeneralSecurityException, a ProviderException, and an IllegalStateException where its service is gone. None of them says that anything is lost. */
    private fun opened(sealed: ByteArray): Unsealed = try {
        seal.open(sealed)
    } catch (_: Exception) {
        Unsealed.Closed
    }

    override fun write(phones: List<RememberedPhone>): Boolean = try {
        val plain = PhonesRecord.encode(phones)
        // A key without a file sealed nothing that is still there, and may be one that this phone made and cannot use.
        if (!exists) seal.destroy()
        val sealed = seal.seal(plain)
        // What does not open again, or would be no record when it does, must not cost what is there.
        val opens = PhonesRecord.decode(plain) != null && (opened(sealed) as? Unsealed.Plain)?.bytes.contentEquals(plain)
        if (opens) io.write(file, sealed)
        // Android's AtomicFile only logs that a file could not be synced or renamed.
        opens && io.read(file).contentEquals(sealed)
    } catch (_: Exception) {
        false
    }

    /** The key first, so that nothing that flash still holds can be read; and the file whatever became of the key. */
    override fun forget(): Boolean {
        val isDestroyed = try {
            seal.destroy()
            true
        } catch (_: Exception) {
            false
        }
        io.delete(file)
        return isDestroyed && !exists
    }

    companion object {
        fun of(context: Context) = SealedPhones(File(context.noBackupFilesDir, Stores.REMEMBERED_PHONES.name), Profile.atomicIo, KeystoreSeal)
    }
}

/**
 * AES-256-GCM under a key that the Android keystore made and never gives out, in the secure chip where there is one and it takes the key. Where [needsUnlocked] says so it works on an
 * unlocked phone alone, which a check needs anyway.
 */
internal object KeystoreSeal : Seal {
    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Said beside what is sealed, so that no other store's bytes open as these, should two ever share a key. */
    private val LABEL = "datapavan remembered phones 1".toByteArray(Charsets.US_ASCII)

    private val store: KeyStore by lazy { KeyStore.getInstance(PROVIDER).apply { load(null) } }

    private fun key(): SecretKey? = store.getKey(Stores.REMEMBERED_PHONES_KEY.name, null) as? SecretKey

    override fun seal(plain: ByteArray): ByteArray = Cipher.getInstance(TRANSFORMATION).run {
        init(Cipher.ENCRYPT_MODE, key() ?: made())
        updateAAD(LABEL)
        check(iv.size == IV_BYTES)
        iv + doFinal(plain)
    }

    override fun open(sealed: ByteArray): Unsealed {
        if (sealed.size < IV_BYTES + TAG_BITS / 8) return Unsealed.Lost
        return try {
            val key = key() ?: return Unsealed.Lost
            Cipher.getInstance(TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
                updateAAD(LABEL)
                Unsealed.Plain(doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES))
            }
        } catch (_: AEADBadTagException) {
            Unsealed.Lost
        } catch (_: KeyPermanentlyInvalidatedException) {
            Unsealed.Lost
        }
    }

    override fun destroy() {
        if (store.containsAlias(Stores.REMEMBERED_PHONES_KEY.name)) store.deleteEntry(Stores.REMEMBERED_PHONES_KEY.name)
    }

    /**
     * Whether the key is made for an unlocked phone alone (`setUnlockedDeviceRequired`) on the Android version [sdk]: not on 12 to 14. There Android refuses such a key on a phone without
     * a screen lock, deletes it as the screen lock is taken off, and does not let it be used after an unlocking by a face; its own documentation advises it from 15 on (docs/ci-flakes.md,
     * "Known failures of Android"). Whoever can run code as Datapavan can use the key there on a locked phone too (ADR 0071, "As built").
     */
    fun needsUnlocked(sdk: Int): Boolean = sdk !in Build.VERSION_CODES.S..Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    private fun made(): SecretKey {
        for (chip in listOf(true, false)) {
            val spec = KeyGenParameterSpec.Builder(Stores.REMEMBERED_PHONES_KEY.name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUnlockedDeviceRequired(needsUnlocked(Build.VERSION.SDK_INT))
                .setIsStrongBoxBacked(chip)
                .build()
            try {
                return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
            } catch (_: StrongBoxUnavailableException) {
                continue
            } catch (error: ProviderException) {
                // Some phones name a chip that refuses such a key.
                if (!chip) throw error
            }
        }
        throw GeneralSecurityException("no key")
    }
}

/**
 * What is remembered, in bytes: a format of its own, which begins with its number, since it outlives the version of the app that wrote it. Big-endian: how many
 * phones there are, and of each its values in the order of [RememberedPhone] and [PhoneState], a byte string behind its length, -1 for what was not told.
 */
internal object PhonesRecord {
    private const val FORMAT = 1

    /** Of a name in UTF-8. */
    private const val LONGEST_NAME = 4 * RememberedPhones.LONGEST_NAME

    fun encode(phones: List<RememberedPhone>): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).run {
            fun string(text: ByteArray?) {
                writeInt(text?.size ?: -1)
                text?.let(::write)
            }
            writeByte(FORMAT)
            writeInt(phones.size)
            for (phone in phones) {
                string(phone.pair.toByteArray(Charsets.US_ASCII))
                writeInt(phone.number)
                string(phone.name?.toByteArray())
                writeInt(phone.key.way.number)
                string(RecordParts.bytes(phone.key.publicKey))
                string(RecordParts.serials(phone.key.serials))
                writeInt(if (phone.key.test) 1 else 0)
                phone.state.run {
                    for (number in listOf(edition.number, if (chip) 1 else 0, if (deviceLocked) 1 else 0, verifiedBoot)) writeInt(number)
                    string(RecordParts.bytes(bootKey))
                    string(bootHash?.let(RecordParts::bytes))
                    for (number in listOf(osVersion, osPatchLevel, vendorPatchLevel, bootPatchLevel)) writeInt(number ?: -1)
                    string(model?.manufacturer?.toByteArray())
                    string(model?.name?.toByteArray())
                }
                writeInt(RecordParts.day(phone.first))
                writeInt(RecordParts.day(phone.last))
            }
        }
    }.toByteArray()

    /** The phones in [record], or null where it is none: of another format, cut, or with a value out of its bounds. */
    fun decode(record: ByteArray): List<RememberedPhone>? = try {
        val buffer = ByteBuffer.wrap(record)
        require(buffer.get().toInt() == FORMAT)
        val count = buffer.getInt().also { require(it in 0..RememberedPhones.MOST) }
        val phones = List(count) { phone(buffer) }
        require(!buffer.hasRemaining() && phones.distinctBy { it.pair }.size == count && phones.distinctBy { it.number }.size == count)
        phones
    } catch (_: BufferUnderflowException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun phone(buffer: ByteBuffer): RememberedPhone {
        val pair = text(needed(buffer, 1..Question.PAIR)).also { require(Question.isPair(it)) }
        val number = buffer.getInt().also { require(it >= 1) }
        val name = string(buffer, 1..LONGEST_NAME)?.let(::text)
        val way = buffer.getInt().let { number -> requireNotNull(Way.entries.firstOrNull { it.number == number }) }
        val publicKey = needed(buffer, 1..RecordParts.LONGEST_KEY)
        val serials = needed(buffer, 1..RecordParts.LONGEST_SERIALS)
        val key = key(way, publicKey, serials, flag(buffer.getInt()))
        return RememberedPhone(pair, number, name, key, state(buffer), requireNotNull(date(buffer.getInt())), requireNotNull(date(buffer.getInt())))
    }

    private fun state(buffer: ByteBuffer): PhoneState {
        val edition = buffer.getInt().let { number -> requireNotNull(AnswerEdition.entries.firstOrNull { it.number == number }) }
        val chip = flag(buffer.getInt())
        val locked = flag(buffer.getInt())
        val boot = buffer.getInt().also { require(it in 0..3) }
        val bootKey = hex(needed(buffer, 0..RecordParts.LONGEST_DIGEST))
        val bootHash = string(buffer, 0..RecordParts.LONGEST_DIGEST)?.let(::hex)
        val osVersion = buffer.getInt().takeIf { it != -1 }?.also { require(it >= 0) }
        val (os, vendor, bootPatch) = List(3) { month(buffer.getInt()) }
        val maker = string(buffer, 1..RecordParts.LONGEST_NAME)?.let(::text)
        val model = string(buffer, 1..RecordParts.LONGEST_NAME)?.let(::text)
        require((maker == null) == (model == null))
        return PhoneState(edition, chip, locked, boot, bootKey, bootHash, osVersion, os, vendor, bootPatch, if (maker != null && model != null) CheckResult.Model(maker, model) else null)
    }

    private fun needed(buffer: ByteBuffer, sizes: IntRange): ByteArray = requireNotNull(string(buffer, sizes))
}
