package org.visadahyu.datapavan.network

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.visadahyu.datapavan.network.tunnel.KeystoreWrap
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.Wrap
import org.visadahyu.datapavan.safety.Stores

/**
 * The network part's small settings, sealed under key A (W9, part 3b; ADR 0047's threat 3, a file-system extraction of a
 * phone after its first unlock, which Android's file-based encryption does not stop): the chain's ([Stores.CHAIN]), the
 * apps left out ([Stores.LEFT_OUT]), blocking's ([Stores.BLOCKING]), the choices for a network's own proxy
 * ([Stores.NETWORK_PROXY]), the names' ([Stores.DNS]) and the apps and tools chosen one by one ([Stores.LOGGED_PROXIES]),
 * each a section of one file, `noBackupFilesDir/network-settings` ([Stores.SEALED_SETTINGS]). The file is one
 * AES-256-GCM wrap under key A (`network-tunnels`, [KeystoreWrap], the key of [TunnelStore]'s routes), with a label of
 * its own in the associated data: an extraction of the files yields nothing readable unless the extractor runs code as
 * Datapavan with access to its Keystore.
 *
 * Each section is a [SharedPreferences], so the stores read it as they read their preferences, and [Frozen] copies it as
 * it copied them. The file is opened once per process ([open], at the process's start), then read from memory alone:
 * the engine's hand-overs read some of these on their hot paths, and a read never waits for the Keystore. A change is
 * seen at once; `apply` seals the whole file again on a thread of its own, `commit` before it returns; each writes the new
 * file beside the old, flushed, and renames it into place. A store whose sections are all empty has no file. What the
 * stores keep in memory alone under the profile (the chain's tool, the apps and tools chosen one by one) never reaches a
 * section, as it never reached their preferences.
 *
 * - **Migration.** The plain preference file of a section that an earlier build wrote ([Legacy]) is read into its
 *   section at the open, the file is sealed, and only then is the plain file deleted; a seal that fails leaves it for
 *   the next write. A plain file found beside a sealed one (a crash between the two, or an emulator check's file)
 *   replaces its section the same way.
 * - **Cannot be opened now** (the Keystore busy or restarting, the file unreadable): the store is [State.CLOSED], reads
 *   as empty, keeps a change in memory to lay over what the file holds once it opens, and [holds] is true, so that the
 *   service holds every app rather than read a chained app's setting as off. It tries again at a read after
 *   [RETRY_MS], and when the service asks.
 * - **Lost for good** (key A gone, as after a reset of the phone's Keystore, or the file damaged): `TunnelStore`'s path.
 *   The settings go (the file is deleted and the sections start empty), the process lives, and the user is told: the
 *   marker [Stores.SETTINGS_LOST] stays until the user has read so on the network screen ([seen]), one notification
 *   shows meanwhile, and the service holds every app, since nothing tells which went through the tool or the network's
 *   proxy.
 */
internal class SealedSettings(
    private val file: File,
    private val lostMarker: File,
    private val wrap: Wrap,
    private val legacy: Legacy,
    private val disk: TunnelStore.Disk = TunnelStore.Disk.SYNCED,
    /** Runs a write after a delay, off the caller's thread on the phone; the JVM tests run it at once. */
    private val later: (delayMs: Long, task: () -> Unit) -> Unit = { _, task -> task() },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The plain preference files an earlier build wrote, by a section's name. */
    interface Legacy {
        /** What the file holds, or null where there is none. */
        fun read(name: String): Map<String, *>?

        fun delete(name: String)
    }

    enum class State {
        /** Not opened yet in this process. */
        UNREAD,

        /** Opened: the sections hold what the file held, or nothing where there was none. */
        OPEN,

        /** The file could not be opened now, and is tried again. */
        CLOSED,
    }

    @Volatile
    var state: State = State.UNREAD
        private set

    /** Each section's values, by its name, replaced whole at each change, so that a read sees a change whole or not at all. */
    @Volatile
    private var values: Map<String, Map<String, Any>> = emptyMap()

    /** Whether the settings were lost and the user has not read so yet: the marker's, in memory. */
    @Volatile
    private var lostNow = false

    /** Whether the settings were lost and the user has not read so yet, read once the store is open. */
    val lost: Boolean
        get() {
            readable()
            return lostNow
        }

    @Volatile
    private var retryAt = 0L

    /** The changes made while closed, laid over the file's values once it opens. */
    private val whileClosed = mutableListOf<Change>()

    /** The plain files read into their sections and not deleted yet, since no seal of them has succeeded. */
    private val plainLeft = mutableSetOf<String>()

    private var dirty = false
    private var queued = false
    private var failures = 0
    private val lock = Any()

    /** Called after the store opens, closes, is lost or the loss is read, outside its lock: the notification and the service. */
    @Volatile
    var changed: () -> Unit = {}

    /**
     * Whether the service holds every app for these settings: they cannot be opened now, or they were lost and the user
     * has not read so yet.
     */
    val holds: Boolean
        get() {
            readable()
            return state != State.OPEN || lostNow
        }

    private val sections = SECTIONS.associate { it.name to Section(it.name) }

    /** The section of [store], one of [SECTIONS]. */
    fun section(store: Stores.Store): SharedPreferences = requireNotNull(sections[store.name]) { "No section ${store.name}" }

    /** Opens the store on the first read, and again while it is closed once [RETRY_MS] passed; an open store takes no lock. */
    private fun readable() {
        when (state) {
            State.OPEN -> return
            State.CLOSED -> if (clock() < retryAt) return
            State.UNREAD -> Unit
        }
        open()
    }

    /** Opens the store, once per process and again while it is closed, and says how it stands. */
    fun open(): State {
        val before: Pair<State, Boolean>
        val after: Pair<State, Boolean>
        synchronized(lock) {
            before = state to lostNow
            if (state != State.OPEN) openLocked()
            after = state to lostNow
        }
        // An ordinary first open tells no one.
        if (before != after && !(before.first == State.UNREAD && after == (State.OPEN to false))) changed()
        return after.first
    }

    private fun openLocked() {
        lostNow = lostMarker.isFile
        val bytes = if (file.isFile) {
            try {
                file.readBytes()
            } catch (e: IOException) {
                return closeLocked(e)
            }
        } else {
            null
        }
        if (bytes == null) {
            values = emptyMap()
            return openedLocked()
        }
        val read = when (val opened = unsealed(bytes)) {
            is Opened.Plain -> try {
                decode(opened.bytes)
            } finally {
                opened.bytes.fill(0)
            }
            Opened.Locked, Opened.Unavailable -> return closeLocked(null)
            Opened.Lost -> null
        }
        if (read == null) return loseLocked()
        values = read
        openedLocked()
    }

    /** Open: the plain files read into their sections, then the changes made while closed laid over, then sealed if any. */
    private fun openedLocked() {
        state = State.OPEN
        failures = 0
        var changes = false
        for (store in SECTIONS) {
            val plain = legacy.read(store.name) ?: continue
            values = values + (store.name to typed(plain))
            plainLeft += store.name
            changes = true
        }
        for (change in whileClosed) values = change.over(values)
        changes = changes || whileClosed.isNotEmpty()
        whileClosed.clear()
        if (changes) {
            dirty = true
            writeLocked()
        }
    }

    private fun closeLocked(e: Exception?) {
        Log.w(TAG, "The network part's settings cannot be opened now", e)
        state = State.CLOSED
        retryAt = clock() + RETRY_MS
    }

    /** Lost for good: the marker first, so that a crash before the file goes finds the loss again; then the file goes. */
    private fun loseLocked() {
        Log.w(TAG, "The network part's settings can no longer be opened: they go, and the user is told")
        try {
            lostMarker.parentFile?.mkdirs()
            lostMarker.createNewFile()
        } catch (e: IOException) {
            Log.w(TAG, "The loss of the network part's settings could not be marked", e)
        }
        lostNow = true
        file.delete()
        values = emptyMap()
        openedLocked()
    }

    private fun unsealed(bytes: ByteArray): Opened {
        if (bytes.firstOrNull() != TunnelStore.Key.A.mark) return Opened.Lost
        return wrap.unwrap(SLOT, Wrap.Part.SETTINGS, bytes.copyOfRange(1, bytes.size))
    }

    /**
     * Seals every section that holds something into the file, in place of the old one whole, or deletes the file where
     * none does; then the plain files read in go. A failure leaves the old file and the plain ones, and is tried again
     * a few times, then at the next change.
     */
    private fun writeLocked(): Boolean {
        if (state != State.OPEN) return false
        val kept = values.filterValues { it.isNotEmpty() }
        try {
            if (kept.isEmpty()) {
                if (file.exists() && !file.delete()) throw IOException("The settings' file could not be deleted")
            } else {
                val plain = encode(kept)
                val sealed = try {
                    byteArrayOf(TunnelStore.Key.A.mark) + wrap.wrap(SLOT, Wrap.Part.SETTINGS, plain)
                } finally {
                    plain.fill(0)
                }
                val fresh = File(file.parentFile, "${file.name}.new")
                file.parentFile?.mkdirs()
                try {
                    disk.write(fresh, sealed)
                    Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (e: IOException) {
                    fresh.delete()
                    throw e
                }
            }
        } catch (e: IOException) {
            return failedLocked(e)
        } catch (e: GeneralSecurityException) {
            return failedLocked(e)
        } catch (e: ProviderException) {
            return failedLocked(e)
        } catch (e: IllegalStateException) {
            // The Keystore gave an IV of another length (KeystoreWrap's check).
            return failedLocked(e)
        }
        dirty = false
        failures = 0
        for (name in plainLeft) legacy.delete(name)
        plainLeft.clear()
        return true
    }

    private fun failedLocked(e: Exception): Boolean {
        Log.w(TAG, "The network part's settings could not be sealed now", e)
        TunnelStore.retryAfterMs(failures++)?.let(::queueLocked)
        return false
    }

    private fun queueLocked(delayMs: Long) {
        if (queued) return
        queued = true
        later(delayMs) {
            synchronized(lock) {
                queued = false
                if (dirty) writeLocked()
            }
        }
    }

    /** One editor's change of one section, as SharedPreferences makes it: cleared first, then each key's last edit, null removing. */
    private class Change(val section: String, val clear: Boolean, val edits: Map<String, Any?>) {
        fun over(values: Map<String, Map<String, Any>>): Map<String, Map<String, Any>> {
            val next = HashMap(if (clear) emptyMap() else values[section].orEmpty())
            for ((key, value) in edits) if (value == null) next.remove(key) else next[key] = value
            return values + (section to next)
        }
    }

    /** Makes [change], sealed before it returns where [now] (`commit`), else on the writer's thread (`apply`). */
    private fun change(change: Change, now: Boolean): Boolean {
        readable()
        synchronized(lock) {
            values = change.over(values)
            if (state != State.OPEN) {
                whileClosed += change
                return false
            }
            dirty = true
            if (now) return writeLocked()
            queueLocked(0)
            return true
        }
    }

    /**
     * ADR 0047's wipe (decision 7): every section, the file, any plain file left and the loss's marker, so that the store
     * reads as empty, and open, after it. [Frozen]'s copy, taken before, keeps the running tunnel's.
     */
    fun wipe() {
        val was: Pair<State, Boolean>
        synchronized(lock) {
            was = state to lostNow
            values = emptyMap()
            whileClosed.clear()
            dirty = false
            file.delete()
            File(file.parentFile, "${file.name}.new").delete()
            for (store in SECTIONS) legacy.delete(store.name)
            plainLeft.clear()
            lostMarker.delete()
            lostNow = false
            state = State.OPEN
        }
        if (was != (State.OPEN to false)) changed()
    }

    /** The user read on the network screen that the settings were lost: the marker goes, and the hold with it. */
    fun seen() {
        synchronized(lock) {
            if (!lostNow) return
            lostMarker.delete()
            lostNow = false
        }
        changed()
    }

    /**
     * The sections as the file holds them now, opened again from the disk rather than read from memory, for the debug
     * builds' dump: null with no file, and one section named `-` when it cannot be opened, with why.
     */
    fun onDisk(): Map<String, Map<String, Any>>? {
        if (!file.isFile) return null
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            return mapOf("-" to mapOf("why" to "unreadable"))
        }
        return when (val opened = unsealed(bytes)) {
            is Opened.Plain -> try {
                decode(opened.bytes) ?: mapOf("-" to mapOf("why" to "malformed"))
            } finally {
                opened.bytes.fill(0)
            }
            else -> mapOf("-" to mapOf("why" to opened.toString().lowercase()))
        }
    }

    /** One section, read from memory once the store is open. Android's own listeners are never called: no store uses them. */
    private inner class Section(private val name: String) : SharedPreferences {
        private fun read(): Map<String, Any> {
            readable()
            return values[name].orEmpty()
        }

        override fun getAll(): MutableMap<String, *> = HashMap(read())

        override fun getString(key: String, defValue: String?): String? = read()[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (read()[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String, defValue: Int): Int = read()[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long = read()[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float = read()[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean = read()[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = read().containsKey(key)

        override fun edit(): SharedPreferences.Editor = Editor(name)

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private inner class Editor(private val name: String) : SharedPreferences.Editor {
        private val edits = LinkedHashMap<String, Any?>()
        private var clearing = false

        private fun put(key: String, value: Any?): SharedPreferences.Editor {
            edits[key] = value
            return this
        }

        override fun putString(key: String, value: String?) = put(key, value)

        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values?.toSet())

        override fun putInt(key: String, value: Int) = put(key, value)

        override fun putLong(key: String, value: Long) = put(key, value)

        override fun putFloat(key: String, value: Float) = put(key, value)

        override fun putBoolean(key: String, value: Boolean) = put(key, value)

        override fun remove(key: String) = put(key, null)

        override fun clear(): SharedPreferences.Editor {
            clearing = true
            return this
        }

        override fun commit(): Boolean = change(Change(name, clearing, LinkedHashMap(edits)), now = true)

        override fun apply() {
            change(Change(name, clearing, LinkedHashMap(edits)), now = false)
        }
    }

    /** The plain preference files of an earlier build, in `shared_prefs` by a section's name, read through Android's own. */
    private class PlainFiles(private val context: Context) : Legacy {
        // Stores: CHAIN, LEFT_OUT, BLOCKING, NETWORK_PROXY, DNS, LOGGED_PROXIES
        private val folder = File(context.dataDir, "shared_prefs")

        override fun read(name: String): Map<String, *>? {
            if (!File(folder, "$name.xml").isFile && !File(folder, "$name.xml.bak").isFile) return null
            // Stores: CHAIN, LEFT_OUT, BLOCKING, NETWORK_PROXY, DNS, LOGGED_PROXIES
            return context.getSharedPreferences(name, Context.MODE_PRIVATE).all
        }

        override fun delete(name: String) {
            if (File(folder, "$name.xml").exists() || File(folder, "$name.xml.bak").exists()) context.deleteSharedPreferences(name)
        }
    }

    /** A stream whose buffer is zeroed after use. */
    private class Zeroing : ByteArrayOutputStream() {
        fun wipe() = buf.fill(0)
    }

    companion object {
        /** The stores sealed here, each a section by its name. */
        val SECTIONS = listOf(Stores.CHAIN, Stores.LEFT_OUT, Stores.BLOCKING, Stores.NETWORK_PROXY, Stores.DNS, Stores.LOGGED_PROXIES)

        /** The format of the sealed bytes, their first byte. */
        const val FORMAT: Byte = 1

        /** How long a closed store waits before a read tries to open it again. */
        const val RETRY_MS = 2_000L

        /** The slot bound into the wrap's associated data, beside its own label ([org.visadahyu.datapavan.network.tunnel.associated]). */
        private const val SLOT = 0
        private const val TAG = "NetworkSettings"

        /** [values]' types that a preference holds, others dropped. */
        internal fun typed(values: Map<String, *>): Map<String, Any> = values.mapNotNull { (key, value) ->
            when (value) {
                is Boolean, is Int, is Long, is Float, is String -> key to value
                is Set<*> -> key to value.filterIsInstance<String>().toSet()
                else -> null
            }
        }.toMap()

        /** The sections as sealed: the format, then each section's name and its entries, each with its type. */
        internal fun encode(sections: Map<String, Map<String, Any>>): ByteArray {
            val bytes = Zeroing()
            try {
                DataOutputStream(bytes).use { out ->
                    out.writeByte(FORMAT.toInt())
                    out.writeInt(sections.size)
                    for ((name, entries) in sections.toSortedMap()) {
                        out.text(name)
                        out.writeInt(entries.size)
                        for ((key, value) in entries.toSortedMap()) {
                            out.text(key)
                            when (value) {
                                is Boolean -> out.tagged('z') { writeBoolean(value) }
                                is Int -> out.tagged('i') { writeInt(value) }
                                is Long -> out.tagged('j') { writeLong(value) }
                                is Float -> out.tagged('f') { writeFloat(value) }
                                is String -> out.tagged('s') { text(value) }
                                is Set<*> -> out.tagged('S') {
                                    val strings = value.map { it as String }.sorted()
                                    writeInt(strings.size)
                                    strings.forEach { text(it) }
                                }
                                else -> throw IllegalArgumentException("Not a preference's value: ${value.javaClass.simpleName}")
                            }
                        }
                    }
                }
                return bytes.toByteArray()
            } finally {
                bytes.wipe()
            }
        }

        /** What [encode] made, or null for bytes it did not make. */
        internal fun decode(bytes: ByteArray): Map<String, Map<String, Any>>? = try {
            DataInputStream(bytes.inputStream()).use { input ->
                if (input.readByte() != FORMAT) return null
                val sections = HashMap<String, Map<String, Any>>()
                repeat(input.count()) {
                    val name = input.text()
                    val entries = HashMap<String, Any>()
                    repeat(input.count()) {
                        val key = input.text()
                        entries[key] = when (input.readByte().toInt().toChar()) {
                            'z' -> input.readBoolean()
                            'i' -> input.readInt()
                            'j' -> input.readLong()
                            'f' -> input.readFloat()
                            's' -> input.text()
                            'S' -> List(input.count()) { input.text() }.toSet()
                            else -> return null
                        }
                    }
                    sections[name] = entries
                }
                if (input.read() != -1) return null
                sections
            }
        } catch (e: IOException) {
            null
        }

        private inline fun DataOutputStream.tagged(tag: Char, value: DataOutputStream.() -> Unit) {
            writeByte(tag.code)
            value()
        }

        private fun DataOutputStream.text(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            writeInt(bytes.size)
            write(bytes)
        }

        /** A count, never more than the bytes left: a damaged length fails rather than allocates. */
        private fun DataInputStream.count(): Int {
            val count = readInt()
            if (count < 0 || count > available()) throw IOException("A count past the end")
            return count
        }

        private fun DataInputStream.text(): String {
            val bytes = ByteArray(count())
            readFully(bytes)
            return String(bytes, Charsets.UTF_8)
        }

        @Volatile
        private var instance: SealedSettings? = null

        /**
         * The process's store: in `noBackupFilesDir`, under key A, its writes on a thread of its own; a change of whether
         * it holds the apps shows or takes away the notification and has the running service follow.
         */
        fun of(context: Context): SealedSettings = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val writer = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "network-settings").apply { isDaemon = true } }
                SealedSettings(
                    File(app.noBackupFilesDir, Stores.SEALED_SETTINGS.name),
                    File(app.noBackupFilesDir, Stores.SETTINGS_LOST.name),
                    KeystoreWrap(Stores.TUNNELS_KEY_A.name),
                    PlainFiles(app),
                    later = { delayMs, task ->
                        writer.schedule(
                            Runnable {
                                try {
                                    task()
                                } catch (e: RuntimeException) {
                                    Log.w(TAG, "The network part's settings could not be written", e)
                                }
                            },
                            delayMs,
                            TimeUnit.MILLISECONDS,
                        )
                    },
                ).also { store ->
                    store.changed = {
                        Notices.show(app, Notices.Kind.SETTINGS_LOST, store.lost)
                        NetworkVpnService.handSettings()
                    }
                    instance = store
                }
            }
        }
    }
}
