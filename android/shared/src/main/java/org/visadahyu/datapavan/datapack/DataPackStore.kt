package org.visadahyu.datapavan.datapack

import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores
import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The data the app uses: its own pack from the APK, or a newer pack the user imported through the
 * system file picker (ADR 0015, decision 11). Datapavan has no network access, so this is the only
 * way data changes between app updates. An imported pack is stored as it arrived, signature and all,
 * in app-private storage that backups exclude, and its signature is checked again whenever it is
 * loaded. [native] is the Rust reader of the process: the audit's, or the network part's in the network process, which
 * reads the same files with the same rules (W5's third part).
 */
class DataPackStore private constructor(
    /** The APK's payload, read once when [bundled] is first used. */
    private val bundledPayload: () -> ByteArray,
    private val resolver: ContentResolver?,
    private val directory: File,
    private val native: PackNative,
    /**
     * Whether this store deletes an imported pack that no longer applies: the audit's, which imports packs,
     * does; the network part's, which only reads them in a process of its own, never does, so that it cannot delete a
     * pack the audit is writing that moment (review c1 of W5's third part, engine, m5).
     */
    private val cleans: Boolean,
    /** Whether this edition uses `odoh/` (Advanced), so that a change of it is told at import ([TrustChanges.between]). */
    private val network: Boolean,
) {
    /** The pack in the APK. A build that cannot read its own data is broken, so this fails loudly. */
    val bundled: DataPack by lazy {
        when (val reading = PackReader.payload(native, bundledPayload())) {
            is PackReading.Read -> reading.pack
            is PackReading.Refused -> error("$BUNDLED_ASSET: ${reading.reason}")
        }
    }

    internal class Installed(val pack: DataPack, val chain: List<String>)

    @Volatile
    private var installed: Installed? = null
    private var loaded = false

    /** The pack the audit uses now. */
    val active: DataPack get() = installedPack()?.pack ?: bundled

    /** Whether [active] was imported rather than shipped with the app. */
    val isImported: Boolean get() = installedPack() != null

    /** The imported pack in use as it was imported, or null: for its place in the public record of releases (ADR 0062). */
    fun importedBytes(): ByteArray? = try {
        if (isImported) packFile.readBytes() else null
    } catch (_: IOException) {
        null
    }

    /** The keys that may sign the next pack. Empty until the project's data-signing key exists. */
    val trustedKeys: List<String> get() = DataPackRules.trustedKeys(bundled, installedPack()?.pack)

    /** A file of the active pack, or of the APK's pack if a newer pack happens to lack it. */
    fun file(path: String): ByteArray? = active.file(path) ?: bundled.file(path)

    fun text(path: String): String? = file(path)?.toString(Charsets.UTF_8)

    /**
     * Reads the pack the user picked and checks it as [verify] does; nothing is written yet. An import is three steps
     * (the threat model's fixes, M10; the audit's J13): verify, then warn where [Pending.changes] is not empty, then
     * [write].
     */
    fun verify(uri: Uri): Verification {
        val bytes = try {
            resolver?.openInputStream(uri)?.use { readAtMost(it, MAX_PACK_BYTES) }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: return Verification.Refused(PackRefusal.UNREADABLE)
        return verify(bytes)
    }

    /**
     * Checks [bytes] as an import: signed by a trusted key, newer than [active], each dated dataset dated
     * ([DataPackRules.refusal]); and what the pack would change of what the app trusts ([TrustChanges.between]),
     * compared with the files in use now. Nothing is written.
     */
    @Synchronized
    fun verify(bytes: ByteArray): Verification {
        if (bytes.size > MAX_PACK_BYTES) return Verification.Refused(PackRefusal.TOO_LARGE)
        val trusted = trustedKeys
        if (trusted.isEmpty()) return Verification.Refused(PackRefusal.NO_TRUSTED_KEYS)
        val reading = when (val read = PackReader.signed(native, bytes, trusted)) {
            is PackReading.Refused -> return Verification.Refused(read.reason)
            is PackReading.Read -> read
        }
        DataPackRules.refusal(reading.pack, active)?.let { return Verification.Refused(it) }
        val current = installedPack()
        val chain = DataPackRules.chainAfter(bundled, current?.chain.orEmpty(), trusted[reading.signer])
        val changes = TrustChanges.between(bundled, current?.pack, reading.pack, network)
        return Verification.Ready(Pending(reading.pack, bytes, chain, changes))
    }

    /**
     * Takes a pack [verify] read, once the user has seen what it changes. It is checked again against the data in use
     * now, which another import may have changed meanwhile, and written only if it changes nothing of trust beyond
     * [Pending.changes]; otherwise the new check comes back ([ImportResult.Unconfirmed]), to be shown in turn.
     */
    @Synchronized
    fun write(pending: Pending): ImportResult {
        val again = when (val check = verify(pending.bytes)) {
            is Verification.Refused -> return ImportResult.Refused(check.reason)
            is Verification.Ready -> check.pending
        }
        if (!pending.changes.containsAll(again.changes)) return ImportResult.Unconfirmed(again)
        try {
            write(chainFile, again.chain.joinToString("\n", postfix = "\n").toByteArray(Charsets.US_ASCII))
            write(packFile, again.bytes)
        } catch (_: IOException) {
            return ImportResult.Refused(PackRefusal.UNREADABLE)
        }
        installed = Installed(again.pack, again.chain)
        return ImportResult.Imported(again.pack)
    }

    @Synchronized
    private fun installedPack(): Installed? {
        if (!loaded) {
            installed = loadInstalled()
            loaded = true
        }
        return installed
    }

    /** The imported pack, checked again; one that no longer applies is deleted. */
    private fun loadInstalled(): Installed? = loadInstalled(directory, native, { bundled }, cleans)

    private val packFile: File get() = File(directory, PACK_FILE)
    private val chainFile: File get() = File(directory, CHAIN_FILE)

    /** Writes through a temporary file, so a crash leaves the old file or the new one. */
    private fun write(file: File, bytes: ByteArray) {
        directory.mkdirs()
        val temporary = File(directory, file.name + ".tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) throw IOException("cannot replace $file")
    }

    companion object {
        const val BUNDLED_ASSET = "data/bundled.payload"
        private const val PACK_FILE = "installed.pack"
        private const val CHAIN_FILE = "installed.chain"
        /** As `MAX_PACK_BYTES` in the Rust engine. */
        const val MAX_PACK_BYTES = 32 shl 20

        @Volatile
        private var instance: DataPackStore? = null

        /** The process's store, read through [native], kept for the process's life (the audit's). */
        fun get(context: Context, native: PackNative): DataPackStore = instance ?: synchronized(this) {
            instance ?: DataPackStore(payloadOf(context.assets), context.contentResolver, File(context.noBackupFilesDir, Stores.DATAPACK.name), native, cleans = true, network = Profile.advanced(context))
                .also { instance = it }
        }

        /**
         * A store of its own, which reads the pack again and is gone with its last reference: for the network part,
         * which needs one file of the pack now and then and keeps no copy of the pack in its memory.
         */
        fun read(context: Context, native: PackNative): DataPackStore =
            DataPackStore(payloadOf(context.assets), context.contentResolver, File(context.noBackupFilesDir, Stores.DATAPACK.name), native, cleans = false, network = Profile.advanced(context))

        /**
         * A store over [directory], with [payload] as the APK's pack and no file picker: for the JVM tests of the import's
         * steps (DataPackStoreTest).
         */
        internal fun over(directory: File, native: PackNative, payload: ByteArray, network: Boolean): DataPackStore =
            DataPackStore({ payload }, null, directory, native, cleans = true, network = network)

        private fun payloadOf(assets: AssetManager): () -> ByteArray = { assets.open(BUNDLED_ASSET).use { it.readBytes() } }

        /**
         * The imported pack in [directory], checked again with [native] against the chain it was imported with
         * and the rules of [DataPackRules.keep] over [bundled]; null for none or one that no longer applies,
         * whose files are deleted only when [cleans].
         */
        internal fun loadInstalled(directory: File, native: PackNative, bundled: () -> DataPack, cleans: Boolean): Installed? {
            val packFile = File(directory, PACK_FILE)
            val chainFile = File(directory, CHAIN_FILE)
            if (!packFile.exists()) return null
            val found = try {
                val chain = chainFile.readLines().filter { it.isNotEmpty() }
                val reading = chain.lastOrNull()?.let { PackReader.signed(native, packFile.readBytes(), listOf(it)) }
                (reading as? PackReading.Read)?.pack
                    ?.takeIf { DataPackRules.keep(bundled(), it, chain) }
                    ?.let { Installed(it, chain) }
            } catch (_: IOException) {
                null
            }
            if (found == null && cleans) {
                packFile.delete()
                chainFile.delete()
            }
            return found
        }

        /** Reads at most [limit] + 1 bytes, so that a larger file is recognised without reading it all. */
        fun readAtMost(input: InputStream, limit: Int): ByteArray {
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 shl 10)
            while (buffer.size() <= limit) {
                val read = input.read(chunk, 0, minOf(chunk.size, limit + 1 - buffer.size()))
                if (read < 0) break
                buffer.write(chunk, 0, read)
            }
            return buffer.toByteArray()
        }
    }
}

/** A pack [DataPackStore.verify] read and checked, not yet written, with what it changes of trust. */
class Pending internal constructor(
    val pack: DataPack,
    internal val bytes: ByteArray,
    internal val chain: List<String>,
    /** What taking it changes of what the app trusts; empty for a pack that changes none of it. */
    val changes: List<TrustChange>,
)

/** The outcome of [DataPackStore.verify]. */
sealed interface Verification {
    data class Ready(val pending: Pending) : Verification
    data class Refused(val reason: PackRefusal) : Verification
}

/** The outcome of [DataPackStore.write]. */
sealed interface ImportResult {
    data class Imported(val pack: DataPack) : ImportResult
    data class Refused(val reason: PackRefusal) : ImportResult

    /** Checked again, the pack changes more of trust than the user was shown: [pending] is to be shown in turn. */
    data class Unconfirmed(val pending: Pending) : ImportResult
}
