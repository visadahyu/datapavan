package org.visadahyu.datapavan.safety

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore

/**
 * ADR 0047's wipes (decision 7; W9, part 1, decision 4): "Delete everything now", a trigger from the connected PanicKit
 * app, and "Forgot the code" on Advanced's lock screen. Two layers:
 * 1. each store's own wipe in its own process, through the store, so that no live copy in memory writes it back (the
 *    audit's in the main process, the network part's in `:network`);
 * 2. the wipe's owner (Basic's main process, Advanced's `:network`) then deletes everything under the app's data folder
 *    that [Stores.kept] does not keep, `lib` alone aside, and everything in its device-protected data folder, and every
 *    alias in the app's AndroidKeyStore but the lock's, so that a store or a key added later cannot outlive a wipe
 *    ([sweep]; review C7 and K8: a `getDir` folder, `code_cache` and the device-protected storage included).
 *    `code_cache` goes while the processes run, which is harmless and kept (W9, part 3, the fixer's note on part 1): it
 *    holds only caches Android and its libraries make again (the renderer's shader caches, compiled code), a file open
 *    in it stays readable until it is closed, and `getCodeCacheDir` makes the folder again at its next call; the
 *    profile check opens the app's screens again after each wipe.
 *
 * Crash-safe by markers in `noBackupFilesDir` (one per process, then [Stores.WIPE_SWEEP] last): each process deletes
 * its own after its part, and runs its part at its start while the marker is there; the sweep runs once both are gone,
 * and deletes its marker last, so that a sweep cut short runs again. A part that finds its marker with no sweep's
 * marker beside it knows the beginning was cut short, and writes every marker again before it runs ([claim]), so that
 * no part is skipped and the sweep never runs without both (W9, part 1, review C6). No count or date of wipes is kept.
 * Each marker holds the wipe's [Kind], since the forgotten-code wipe also deletes the lock.
 */
object Wipe {
    /**
     * Whether the button's and the panic's wipes keep the lock's verifier, its attempt state and the PanicKit pin: yes,
     * at the maintainer's word of 2026-11-29 («بله، نگه دار», ADR 0047 decision 7 as amended that day), so that whoever
     * holds the phone after a wipe cannot set a new code and watch "Now". The forgotten-code wipe deletes the lock all
     * the same.
     */
    const val KEEPS_LOCK_AND_PIN = true

    /** Which wipe: they differ in whether the lock goes, and whether the audit's stores and the sweep take part. */
    enum class Kind(internal val word: String) {
        /** The button, or the connected PanicKit app (decision 4). */
        FULL("full"),

        /** A forgotten code under the profile: the full wipe, and the lock with it. */
        FORGOT_FULL("forgot-full"),

        /** A forgotten code without the profile: the network part's stores and the lock, never the audit's journal. */
        FORGOT_NETWORK("forgot-network"),
        ;

        /** Whether the lock's verifier and key go. */
        val deletesLock: Boolean get() = this != FULL || !KEEPS_LOCK_AND_PIN

        /** Whether the PanicKit pin goes: only where the wipes keep nothing of the lock. */
        val deletesPin: Boolean get() = !KEEPS_LOCK_AND_PIN

        /** Whether the audit's stores and the sweep take part. */
        val whole: Boolean get() = this != FORGOT_NETWORK

        companion object {
            fun of(bytes: ByteArray?): Kind? = bytes?.toString(Charsets.US_ASCII)?.trim()?.let { word -> entries.firstOrNull { it.word == word } }
        }
    }

    /**
     * The markers a wipe of [kind] begins with, in [advanced] or Basic, in the order they are written: each process's,
     * the network part's first (its part freezes the running tunnel's chain), then the sweep's last.
     */
    fun markers(kind: Kind, advanced: Boolean): List<Stores.Store> = buildList {
        if (advanced) add(Stores.WIPE_NETWORK)
        if (kind.whole) add(Stores.WIPE_AUDIT)
        if (kind.whole) add(Stores.WIPE_SWEEP)
    }

    /** Begins a wipe of [kind]: writes its markers, then tells each process, which does its part ([Profile.tellAll]). */
    fun start(context: Context, kind: Kind) {
        begin(context.noBackupFilesDir, kind, Profile.advanced(context))
        Profile.tellAll(context, ACTION)
    }

    /** The action each process's receiver runs its part on, and the network part its sweep. */
    const val ACTION = "org.visadahyu.datapavan.profile.WIPE"

    /** Writes the markers of a wipe of [kind] in [dir], the sweep's last. */
    fun begin(dir: File, kind: Kind, advanced: Boolean, io: LockedFile.Io = Profile.atomicIo) {
        for (marker in markers(kind, advanced)) io.write(File(dir, marker.name), kind.word.toByteArray(Charsets.US_ASCII))
    }

    /**
     * A process's part at its start: the wipe whose [marker] is there, or null. A whole wipe's marker with no sweep's
     * marker beside it is a beginning cut short, whose markers are all written again first (review C6); once the sweep's
     * is there no part writes any again, so no part's marker comes back after it is done.
     */
    fun claim(context: Context, marker: Stores.Store): Kind? = claim(context.noBackupFilesDir, marker, Profile.advanced(context))

    fun claim(dir: File, marker: Stores.Store, advanced: Boolean, io: LockedFile.Io = Profile.atomicIo): Kind? {
        val kind = pending(dir, marker, io) ?: return null
        if (kind.whole && pending(dir, Stores.WIPE_SWEEP, io) == null) begin(dir, kind, advanced, io)
        return kind
    }

    /** The wipe whose [marker] is there, or null. */
    fun pending(context: Context, marker: Stores.Store): Kind? = pending(context.noBackupFilesDir, marker)

    fun pending(dir: File, marker: Stores.Store, io: LockedFile.Io = Profile.atomicIo): Kind? {
        val file = File(dir, marker.name)
        return if (file.isFile) Kind.of(io.read(file)) ?: Kind.FULL else null
    }

    /** Deletes [marker], once its process's part is done. */
    fun done(context: Context, marker: Stores.Store) = done(context.noBackupFilesDir, marker)

    fun done(dir: File, marker: Stores.Store, io: LockedFile.Io = Profile.atomicIo) = io.delete(File(dir, marker.name))

    /** Whether the sweep may run now: its marker is there and every process's part is done. */
    fun sweepDue(context: Context): Kind? = sweepDue(context.noBackupFilesDir)

    fun sweepDue(dir: File, io: LockedFile.Io = Profile.atomicIo): Kind? {
        val kind = pending(dir, Stores.WIPE_SWEEP, io) ?: return null
        if (pending(dir, Stores.WIPE_AUDIT, io) != null || pending(dir, Stores.WIPE_NETWORK, io) != null) return null
        return kind
    }

    /**
     * The entries under the data folder [dataDir] that the sweep deletes: in the folders the registry names
     * ([Stores.folders]), every entry [Stores.kept] does not keep, with its place; every other entry whole, with no
     * place, but [Stores.LIB]. Pure, for the JVM tests. A preference file is named without `.xml`, as
     * `getSharedPreferences` names it.
     */
    fun doomed(dataDir: File, kind: Kind, lab: Boolean): List<Pair<File, Stores.Place?>> =
        dataDir.listFiles().orEmpty().sortedBy { it.name }.flatMap { top ->
            val place = Stores.folders[top.name]
            when {
                top.name == Stores.LIB -> emptyList()
                place == null || !top.isDirectory -> listOf(top to null)
                else -> top.listFiles().orEmpty().sortedBy { it.name }.filter { entry ->
                    val name = if (place == Stores.Place.PREFS) entry.name.removeSuffix(".xml") else entry.name
                    !Stores.kept(place, name, keepLock = !kind.deletesLock, keepPin = !kind.deletesPin, lab = lab)
                }.map { it to place }
            }
        }

    /**
     * Layer 2 (decision 4): deletes [doomed] whole, preferences by `deleteSharedPreferences` and databases by
     * `deleteDatabase`, so that Android forgets their copies in memory, then every Keystore alias but the lock's
     * while the wipe keeps it, then the sweep's marker. The owner runs it once every process's part is done; each
     * store's memory was cleared through the store in layer 1, so nothing writes a deleted file back.
     */
    fun sweep(context: Context, kind: Kind) {
        val lab = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val dataDir = File(context.applicationInfo.dataDir)
        for ((entry, place) in doomed(dataDir, kind, lab)) {
            when (place) {
                Stores.Place.PREFS -> if (entry.name.endsWith(".xml")) context.deleteSharedPreferences(entry.name.removeSuffix(".xml")) else entry.delete()
                Stores.Place.DATABASE -> if (entry.name.endsWith(".db")) context.deleteDatabase(entry.name) else entry.deleteRecursively()
                else -> entry.deleteRecursively()
            }
        }
        // The device-protected storage keeps nothing of the registry's: everything there goes, but the libraries' link.
        val protected = context.applicationInfo.deviceProtectedDataDir?.let(::File)
        if (protected != null && protected.canonicalPath != dataDir.canonicalPath) {
            for (entry in protected.listFiles().orEmpty()) if (entry.name != Stores.LIB) entry.deleteRecursively()
        }
        sweepKeys(keepLock = !kind.deletesLock)
        done(context, Stores.WIPE_SWEEP)
    }

    /** Deletes every alias of the app's AndroidKeyStore, but the lock's key while [keepLock]. */
    fun sweepKeys(keepLock: Boolean) {
        try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            for (alias in store.aliases().toList()) {
                if (Stores.keptAlias(alias, keepLock)) continue
                try {
                    store.deleteEntry(alias)
                } catch (e: GeneralSecurityException) {
                    Log.w(TAG, "A key could not be deleted", e)
                }
            }
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "The keys could not be listed", e)
        } catch (e: java.io.IOException) {
            Log.w(TAG, "The keys could not be listed", e)
        }
    }

    private const val TAG = "DatapavanWipe"
}
