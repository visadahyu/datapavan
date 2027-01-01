package org.visadahyu.datapavan.network.tunnel

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * The WireGuard configurations the network part keeps (W7, part 2, ADR 0035), each in a slot of its own, numbered from
 * 1 and never numbered again while an app is routed to it, in files under [dir], which is in the network part's
 * `noBackupFilesDir`: out of cloud backup and device-to-device transfer, as the application's data extraction rules
 * also say of every file of both editions.
 *
 * Two Keystore keys (AES-256-GCM, [KeystoreWrap]; the maintainer's decision of 2026-11-20, ADR 0035): key A ([wrap])
 * opens at any time, key B ([unlockedWrap]) only while the phone is unlocked (`setUnlockedDeviceRequired`). Each
 * configuration's text and name are wrapped apart, with the slot's number bound to each, under key B while ADR
 * 0047's profile for phones that may be searched is on ([State.profile], [setProfile]), under key A otherwise; each
 * file says which key wrapped it. What decides a route is wrapped under key A alone, so that the network part, started
 * again while the phone is locked, still knows which apps to hold and holds them, never sending one directly: the slots
 * in order, the default first, "Local network directly", the next number, the profile, and each app routed to a slot
 * by package name ([State]).
 *
 * The text never becomes a `String`: it is handed in and out as bytes, which the caller zeroes after use. A change
 * leaves the store as it was or changes it whole (W7, part 2, fix round, security review M3): every wrap is made
 * first, so that a Keystore error changes nothing; then every file the change writes is written beside its own,
 * flushed to the disk, so that a full disk changes nothing either; and only then is each put in place of its own
 * by a rename, which takes no space. One store per process ([of]); its methods hold its lock.
 */
class TunnelStore(
    private val dir: File,
    private val wrap: Wrap,
    private val unlockedWrap: Wrap = wrap,
    private val disk: Disk = Disk.SYNCED,
) {
    /**
     * ADR 0047's switch as its own file holds it (W9, part 1): the only source of the flag for a store that has no state
     * yet, as after a wipe; the switch's receiver brings the state's own into line at each start ([setProfile]).
     */
    @Volatile
    var profileOn: () -> Boolean = { false }

    /**
     * Whether this phone makes no key that needs an unlocked phone, as key B does, because it has no screen lock: Android 12 to 14 without one
     * (docs/ci-flakes.md, "Known failures of Android").
     */
    @Volatile
    var screenLockMissing: () -> Boolean = { false }

    /** Writes a file's bytes to the disk, flushed; the tests' own fills up. */
    fun interface Disk {
        fun write(file: File, bytes: ByteArray)

        companion object {
            val SYNCED = Disk { file, bytes ->
                FileOutputStream(file).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
            }
        }
    }

    /** A change that named a slot no configuration holds any more: removed while the confirmation was open. */
    class SlotGone(slot: Int) : IllegalArgumentException("No configuration in slot $slot")

    /**
     * A wrap a call needs could not be opened now: the state's, under key A, which leaves nothing to tell of any app's
     * route meanwhile, so that the service holds every app until it opens; or a configuration's, under key B on a
     * locked phone, which a move between the keys needs.
     */
    class StateClosed : java.security.GeneralSecurityException("A wrap of the configurations cannot be opened now")

    /**
     * The state can never be opened again (key A gone, or its wrap damaged) while the marker says it held a
     * configuration or a route: some apps went through a configuration or the tool, and nothing tells which. The
     * service holds every app until the user chooses ([forget]); a data clear, which takes the marker too, reads as
     * an empty store instead (the maintainer's word of 2026-11-20).
     */
    class StateLost : java.security.GeneralSecurityException("The configurations' state can no longer be opened")

    /** Key B wraps nothing on this phone until it has a screen lock ([screenLockMissing]): trying again does not help. */
    class NeedsScreenLock(cause: Exception) : java.security.GeneralSecurityException("No key that needs an unlocked phone without a screen lock", cause)

    /** Which of the two keys wrapped a file, by its first byte. */
    enum class Key(val mark: Byte) { A('a'.code.toByte()), B('b'.code.toByte()) }

    /** What [setProfile] moved: the slots now under the profile's key, and those it could not move, still under the other. */
    data class Rewrapped(val moved: List<Int>, val unmoved: List<Int>)

    /** What decides the routes, wrapped under key A. */
    data class State(
        /** The slots that hold a configuration, the default first. */
        val order: List<Int> = emptyList(),
        /** The slots whose apps reach the local network directly (ADR 0035, question 8). */
        val local: Set<Int> = emptySet(),
        /** The number the next configuration takes. */
        val next: Int = 1,
        /** Each app sent through a tunnel, by package name, to its slot; a slot removed with its apps waiting stays. */
        val routes: Map<String, Int> = emptyMap(),
        /** ADR 0047's profile: configurations are wrapped under key B, which needs an unlocked phone. */
        val profile: Boolean = false,
    ) {
        /** The default tunnel's slot, the first. */
        val default: Int? get() = order.firstOrNull()

        /** Whether the engine's bound is reached. */
        val full: Boolean get() = order.size >= MAX
    }

    /** A configuration's name, as far as it can be read now. */
    sealed interface Name {
        data class Known(val name: String) : Name

        /** The key works only on an unlocked phone, which is locked. */
        data object Locked : Name

        /**
         * The Keystore or the disk erred: it cannot be opened now, and the network part tries again
         * ([Opened.Unavailable]).
         */
        data object Unavailable : Name

        /** The key is gone or the wrap damaged: the configuration cannot be opened again. */
        data object Lost : Name

        /** No configuration holds the slot: it was removed, its apps perhaps still waiting. */
        data object Removed : Name
    }

    private val stateFile = File(dir, STATE)

    /**
     * A file that holds nothing but its presence, beside the wraps: it exists while any configuration or route
     * exists, and goes when the user removes the last, so that a state lost for good is told from a store emptied.
     */
    private val marker = File(dir, MARKER)

    /** Names read since the store's last change: reading one opens a wrap, which StrongBox makes slow. */
    private val names = mutableMapOf<Int, Name.Known>()

    @Synchronized
    fun state(): State = read()

    /**
     * Keeps a new configuration under [name] (see [cleanName]), with "Local network directly" as [local] and the
     * [apps] sent through it, in one change, and returns its slot; null when the engine's bound ([MAX]) is reached.
     * [text] is the caller's, which it zeroes.
     */
    @Synchronized
    fun add(name: String, text: ByteArray, local: Boolean = false, apps: Set<String> = emptySet()): Int? {
        require(apps.all { PACKAGE.matches(it) }) { "Not a package name" }
        val state = read()
        if (state.full) return null
        val slot = generateSequence(state.next) { it + 1 }.first { it !in state.order && it !in state.routes.values }
        val added = state.copy(
            order = state.order + slot,
            local = if (local) state.local + slot else state.local,
            next = slot + 1,
            routes = state.routes + apps.associateWith { slot },
        )
        val key = keyFor(state)
        commitState(
            added,
            listOf(
                file(slot, Wrap.Part.TEXT) to sealed(key, slot, Wrap.Part.TEXT, text),
                file(slot, Wrap.Part.NAME) to wrappedName(key, slot, name),
            ),
        )
        wrote(slot)
        return slot
    }

    /**
     * Puts [text] in place of the slot's configuration, its apps and switches kept, and [name] if given; [SlotGone]
     * when the slot was removed meanwhile.
     */
    @Synchronized
    fun replace(slot: Int, text: ByteArray, name: String?) {
        val state = read()
        if (slot !in state.order) throw SlotGone(slot)
        val key = keyFor(state)
        // A name kept goes under the same key as the text, so that a slot is under one key whole.
        val kept = if (name == null && keyOf(slot) != key) (name(slot) as? Name.Known)?.name else null
        if (name == null && kept == null && keyOf(slot) != key) throw StateClosed()
        commit(
            listOfNotNull(
                file(slot, Wrap.Part.TEXT) to sealed(key, slot, Wrap.Part.TEXT, text),
                (name ?: kept)?.let { file(slot, Wrap.Part.NAME) to wrappedName(key, slot, it) },
            ),
        )
        wrote(slot)
    }

    /** Names the slot's configuration anew, under the key its text is under; its text is not opened. */
    @Synchronized
    fun rename(slot: Int, name: String) {
        if (slot !in read().order) throw SlotGone(slot)
        commit(listOf(file(slot, Wrap.Part.NAME) to wrappedName(keyOf(slot) ?: Key.A, slot, name)))
        names.remove(slot)
    }

    /**
     * Turns ADR 0047's profile on or off (W9 wires the profile's switch to it; debug builds' dump has `tunnel-profile`):
     * the state says so at once, so that a configuration added after goes under the profile's key, and then each
     * configuration is wrapped again under that key, its text and name together, in one change for the slot, which
     * leaves the slot as it was when it fails. Wrapping under key B, or opening what it wrapped, needs an unlocked
     * phone: a slot that cannot be moved now is listed in [Rewrapped.unmoved], still under the other key, and a
     * later call moves it.
     */
    @Synchronized
    fun setProfile(on: Boolean): Rewrapped {
        val state = read()
        // An empty store writes nothing (a wipe left none, ADR 0047): the first configuration added carries the profile.
        profileWanted = on
        if (state.profile != on && stateFile.isFile) write(state.copy(profile = on))
        val target = if (on) Key.B else Key.A
        val moved = mutableListOf<Int>()
        val unmoved = mutableListOf<Int>()
        for (slot in state.order) {
            if (keyOf(slot) == target) {
                moved += slot
                continue
            }
            try {
                rewrap(slot, target)
                moved += slot
            } catch (e: IOException) {
                unmoved += slot
            } catch (e: java.security.GeneralSecurityException) {
                unmoved += slot
            } catch (e: java.security.ProviderException) {
                unmoved += slot
            }
        }
        return Rewrapped(moved, unmoved)
    }

    /** Which key wrapped the slot's text, or null for none. */
    @Synchronized
    fun keyOf(slot: Int): Key? = try {
        file(slot, Wrap.Part.TEXT).takeIf { it.isFile }?.inputStream()?.use { it.read() }?.let { first -> Key.entries.firstOrNull { it.mark.toInt() == first } }
    } catch (e: IOException) {
        null
    }

    /** Opens the slot's text and name under their key and wraps both under [target], in one change. */
    private fun rewrap(slot: Int, target: Key) {
        val parts = listOf(Wrap.Part.TEXT, Wrap.Part.NAME)
        val opened = parts.map { part -> opened(slot, part) }
        try {
            if (opened.any { it !is Opened.Plain }) throw StateClosed()
            commit(parts.zip(opened).map { (part, plain) -> file(slot, part) to sealed(target, slot, part, (plain as Opened.Plain).bytes) })
        } finally {
            opened.forEach { (it as? Opened.Plain)?.bytes?.fill(0) }
        }
        wrote(slot)
    }

    /**
     * Removes the slot's configuration. Its apps stay routed to the slot and wait, never going directly, while
     * [appsWait] (the screen asks the user); otherwise they go their other way, directly or through the tool.
     */
    @Synchronized
    fun remove(slot: Int, appsWait: Boolean) {
        val state = read()
        // The state first: a disk that fails leaves the configuration as it was; its wraps go once it is out.
        write(
            state.copy(
                order = state.order - slot,
                local = state.local - slot,
                routes = if (appsWait) state.routes else state.routes.filterValues { it != slot },
            ),
        )
        for (part in listOf(Wrap.Part.TEXT, Wrap.Part.NAME)) file(slot, part).delete()
        names.remove(slot)
        marks.remove(slot)
    }

    @Synchronized
    fun setLocal(slot: Int, on: Boolean) {
        val state = read()
        if (slot !in state.order) return
        write(state.copy(local = if (on) state.local + slot else state.local - slot))
    }

    /** Makes the slot's configuration the default tunnel: flows of no app and ping take it while any app is tunnelled. */
    @Synchronized
    fun setDefault(slot: Int) {
        val state = read()
        if (slot !in state.order) return
        write(state.copy(order = listOf(slot) + (state.order - slot)))
    }

    /** Sends the app [packageName] through the slot's configuration, or, with null, its other way. */
    @Synchronized
    fun route(packageName: String, slot: Int?) {
        require(PACKAGE.matches(packageName)) { "Not a package name" }
        val state = read()
        write(state.copy(routes = if (slot == null) state.routes - packageName else state.routes + (packageName to slot)))
    }

    /** The slot's name, read from its wrap the first time. */
    @Synchronized
    fun name(slot: Int): Name {
        names[slot]?.let { return it }
        if (!file(slot, Wrap.Part.NAME).isFile) return Name.Removed
        return when (val opened = opened(slot, Wrap.Part.NAME)) {
            is Opened.Plain -> Name.Known(String(opened.bytes, Charsets.UTF_8)).also {
                opened.bytes.fill(0)
                names[slot] = it
            }
            Opened.Locked -> Name.Locked
            Opened.Unavailable -> Name.Unavailable
            Opened.Lost -> Name.Lost
        }
    }

    /**
     * The slot's configuration, for the engine: the bytes in [Opened.Plain] are the caller's to zero. A file that
     * cannot be read now is [Opened.Unavailable], as a Keystore error is: tried again, never taken as lost.
     */
    @Synchronized
    fun text(slot: Int): Opened = opened(slot, Wrap.Part.TEXT)

    /** A slot's file opened under the key its first byte names: lost when it is gone or names no key. */
    private fun opened(slot: Int, part: Wrap.Part): Opened {
        val file = file(slot, part)
        if (!file.isFile) return Opened.Lost
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            return Opened.Unavailable
        }
        return unsealed(slot, part, bytes)
    }

    /** [bytes] as a file holds them: the key's mark, then the wrap. */
    private fun unsealed(slot: Int, part: Wrap.Part, bytes: ByteArray): Opened {
        val key = Key.entries.firstOrNull { it.mark == bytes.firstOrNull() } ?: return Opened.Lost
        return wrapOf(key).unwrap(slot, part, bytes.copyOfRange(1, bytes.size))
    }

    /** [plain] wrapped under [key], with the key's mark first. */
    private fun sealed(key: Key, slot: Int, part: Wrap.Part, plain: ByteArray): ByteArray = byteArrayOf(key.mark) + try {
        wrapOf(key).wrap(slot, part, plain)
    } catch (e: java.security.GeneralSecurityException) {
        throw refused(key, e)
    } catch (e: java.security.ProviderException) {
        throw refused(key, e)
    }

    /**
     * Why [key] did not wrap: [NeedsScreenLock] only where it is key B, the phone has no screen lock and makes no such key without one, and the Keystore
     * answers all the same, since key A wraps at that moment; anything else, a busy Keystore among it, as it came ([e]).
     */
    private fun refused(key: Key, e: Exception): Exception {
        if (key != Key.B || !screenLockMissing()) return e
        return try {
            wrap.wrap(0, Wrap.Part.STATE, ByteArray(0))
            NeedsScreenLock(e)
        } catch (busy: java.security.GeneralSecurityException) {
            e
        } catch (busy: java.security.ProviderException) {
            e
        }
    }

    private fun wrapOf(key: Key): Wrap = if (key == Key.B) unlockedWrap else wrap

    private fun keyFor(state: State): Key = if (state.profile) Key.B else Key.A

    /** The profile [setProfile] last set in this process, for a store that has no state yet. */
    @Volatile
    private var profileWanted: Boolean? = null

    /** Where the key lives, for the screen. */
    fun home(): KeyHome = wrap.home()

    /**
     * What the slot's text was last written as, for the service to tell a configuration that changed from one it
     * already set: the file's time and length, and the count of this process's writes of it, so that two writes
     * within a tick of the file's time still differ. The IV is not read: that would read the file.
     */
    @Synchronized
    fun stamp(slot: Int): Long = file(slot, Wrap.Part.TEXT).let { it.lastModified() * 31 + it.length() + writes.getOrDefault(slot, 0) }

    /** The writes of each slot's text by this process, so that two within a file time's tick still differ. */
    private val writes = mutableMapOf<Int, Long>()

    /** The last writing of each slot's text by this process, each a mark of its own, which no later one has ([mark]). */
    private val marks = java.util.concurrent.ConcurrentHashMap<Int, Any>()

    /**
     * Which writing of the slot's text by this process was its last, to be compared by identity alone; null where there was
     * none, or the slot holds no configuration since. In memory, without the store's lock: a change holds it while the
     * Keystore works, and the screen asks each second.
     */
    fun mark(slot: Int): Any? = marks[slot]

    private fun wrote(slot: Int) {
        writes[slot] = writes.getOrDefault(slot, 0) + 1
        marks[slot] = Any()
        names.remove(slot)
    }

    private fun wrappedName(key: Key, slot: Int, name: String): ByteArray = sealed(key, slot, Wrap.Part.NAME, cleanName(name).toByteArray(Charsets.UTF_8))

    private fun file(slot: Int, part: Wrap.Part) = File(dir, "$slot.${part.label}")

    /**
     * Puts each file's bytes in place of it, all or none as far as the disk allows: each is first written to a new
     * file beside its own and flushed, and any failure there deletes them all and leaves every file as it was; then
     * each new file is renamed onto its own, which replaces it whole and needs no space.
     */
    private fun commit(files: List<Pair<File, ByteArray>>) {
        dir.mkdirs()
        val staged = mutableListOf<Pair<File, File>>()
        try {
            for ((target, bytes) in files) {
                val fresh = File(dir, "${target.name}.new")
                staged += fresh to target
                disk.write(fresh, bytes)
            }
            for ((fresh, target) in staged) {
                Files.move(fresh.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            for ((fresh, _) in staged) fresh.delete()
            throw e
        }
    }

    /**
     * The state, opened under key A. A state written before it was wrapped (part 2's builds before its fix round) is
     * read as it is, and wrapped at the next change. One that cannot be opened now throws [StateClosed]; one whose key
     * is gone for good, which leaves every configuration's wrap unopenable too, throws [StateLost] while the marker
     * exists, and reads as an empty store once it is gone, as after Android clears the app's data.
     */
    private fun read(): State {
        if (!stateFile.isFile) return if (marker.isFile) throw StateLost() else State(profile = profileWanted ?: profileOn())
        val bytes = stateFile.readBytes()
        if (bytes.firstOrNull() == 'o'.code.toByte()) return parse(String(bytes, Charsets.US_ASCII))
        return when (val opened = unsealed(0, Wrap.Part.STATE, bytes)) {
            is Opened.Plain -> try {
                parse(String(opened.bytes, Charsets.US_ASCII))
            } finally {
                opened.bytes.fill(0)
            }
            Opened.Locked, Opened.Unavailable -> throw StateClosed()
            Opened.Lost -> if (marker.isFile) throw StateLost() else State()
        }
    }

    private fun parse(text: String): State {
        var order = emptyList<Int>()
        val local = mutableSetOf<Int>()
        var next = 1
        var profile = false
        val routes = mutableMapOf<String, Int>()
        for (line in text.lines()) {
            val words = line.split(' ').filter { it.isNotEmpty() }
            when (words.firstOrNull()) {
                "order" -> order = words.drop(1).mapNotNull { it.toIntOrNull()?.takeIf { slot -> slot > 0 } }.distinct()
                "local" -> local += words.drop(1).mapNotNull { it.toIntOrNull() }
                "next" -> next = words.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: next
                "profile" -> profile = words.getOrNull(1) == "on"
                "route" -> {
                    val app = words.getOrNull(1)?.takeIf { PACKAGE.matches(it) }
                    val slot = words.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 }
                    if (app != null && slot != null) routes[app] = slot
                }
            }
        }
        // A slot whose text is gone (a crash between two writes) is not offered; its apps keep waiting.
        order = order.filter { file(it, Wrap.Part.TEXT).isFile }
        return State(order, local intersect order.toSet(), next, routes, profile)
    }

    private fun write(state: State) = commitState(state, emptyList())

    /**
     * Commits [state] with [others] in one change, and keeps the marker to it: made before a state that holds a
     * configuration or a route, deleted after one that holds neither, so that a crash between leaves it present.
     */
    private fun commitState(state: State, others: List<Pair<File, ByteArray>>) {
        val kept = state.order.isNotEmpty() || state.routes.isNotEmpty()
        if (kept && !marker.isFile) {
            dir.mkdirs()
            marker.createNewFile()
        }
        commit(others + (stateFile to encode(state)))
        if (!kept) marker.delete()
    }

    /**
     * Forgets everything the store kept, wraps, state and marker, once the user chose so after the state was lost
     * for good ([StateLost]): the apps then go their way, and configurations are added anew.
     */
    @Synchronized
    fun forget() {
        dir.listFiles()?.forEach { it.delete() }
        names.clear()
        writes.clear()
        marks.clear()
    }

    /**
     * ADR 0047's wipe (decision 7): the folder whole, the names this process opened, and both Keystore keys, so that no
     * copy of a wrap made before can be opened. The user adds the configurations again afterwards.
     */
    @Synchronized
    fun wipe() {
        profileWanted = null
        forget()
        dir.delete()
        wrap.destroy()
        unlockedWrap.destroy()
    }

    /** The state as its file holds it: wrapped under key A, which opens while the phone is locked. */
    private fun encode(state: State): ByteArray {
        val plain = buildString {
            append("order ${state.order.joinToString(" ")}\n")
            append("local ${state.local.sorted().joinToString(" ")}\n")
            append("next ${state.next}\n")
            append("profile ${if (state.profile) "on" else "off"}\n")
            for ((app, slot) in state.routes.toSortedMap()) append("route $app $slot\n")
        }.toByteArray(Charsets.US_ASCII)
        return try {
            sealed(Key.A, 0, Wrap.Part.STATE, plain)
        } finally {
            plain.fill(0)
        }
    }

    companion object {
        /** The engine's bound on configurations at once (core/net's `MAX_TUNNELS`). */
        const val MAX = 8

        /** The record's version, bound into each wrap's associated data. */
        const val VERSION: Byte = 1

        /** The longest name kept, in characters. */
        const val NAME_LENGTH = 64

        /**
         * How long after its [attempt]th try in a row a configuration that could not be opened now is tried again:
         * a pause that grows, bounded, then null, and it waits for the next change, start or unlock (fix round,
         * security review m2).
         */
        fun retryAfterMs(attempt: Int): Long? = RETRIES_MS.getOrNull(attempt)

        private val RETRIES_MS = listOf(2_000L, 5_000L, 15_000L, 30_000L, 60_000L)

        private const val STATE = "state"
        private const val MARKER = "kept"
        private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

        /**
         * A name as kept: no control or formatting characters (a direction override would reorder the screen's
         * sentence around it), spaces made one, at most [NAME_LENGTH] characters.
         */
        fun cleanName(name: String): String {
            val kept = name.replace(Regex("[\\s\\p{Z}]+"), " ")
                .filterNot { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }
                .replace(Regex(" +"), " ")
                .trim()
            if (kept.length <= NAME_LENGTH) return kept
            // Not between the two halves of a character outside the basic plane.
            val end = if (Character.isHighSurrogate(kept[NAME_LENGTH - 1])) NAME_LENGTH - 1 else NAME_LENGTH
            return kept.substring(0, end).trim()
        }

        @Volatile
        private var store: TunnelStore? = null

        /** The process's store, in `noBackupFilesDir/tunnels`, with key A and key B. */
        fun of(context: Context): TunnelStore = store ?: synchronized(this) {
            store ?: run {
                val app = context.applicationContext
                // An error the Keystore gives without saying why is told by the lock's own state.
                KeystoreWrap.locked = { app.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == true }
                TunnelStore(
                    File(app.noBackupFilesDir, Stores.TUNNELS.name),
                    KeystoreWrap(Stores.TUNNELS_KEY_A.name),
                    KeystoreWrap(Stores.TUNNELS_KEY_B.name, unlockedOnly = true),
                ).also {
                    it.profileOn = { Profile.on(app) }
                    it.screenLockMissing = {
                        android.os.Build.VERSION.SDK_INT in android.os.Build.VERSION_CODES.S..android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                            app.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == false
                    }
                    store = it
                }
            }
        }
    }
}
