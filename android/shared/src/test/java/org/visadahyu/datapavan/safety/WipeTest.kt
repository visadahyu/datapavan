package org.visadahyu.datapavan.safety

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ADR 0047's wipes (W9, part 1, decision 4, and the maintainer's word of 2026-11-29): what each kind takes, what the
 * sweep keeps against the registry, and that a wipe cut short at any step is finished at the next start.
 */
class WipeTest {
    private val root: File = Files.createTempDirectory("wipe").toFile()
    private val io = LockedFile.Io.FILES

    @After
    fun clean() {
        root.deleteRecursively()
    }

    /** The button's and the panic's wipes keep the lock and the pin; the forgotten-code wipes delete the lock. */
    @Test
    fun the_kinds_take_the_lock_as_the_maintainer_decided() {
        assertTrue(Wipe.KEEPS_LOCK_AND_PIN)
        assertFalse(Wipe.Kind.FULL.deletesLock)
        assertFalse(Wipe.Kind.FULL.deletesPin)
        assertTrue(Wipe.Kind.FORGOT_FULL.deletesLock)
        assertTrue(Wipe.Kind.FORGOT_NETWORK.deletesLock)
        assertFalse(Wipe.Kind.FORGOT_FULL.deletesPin)
        assertFalse(Wipe.Kind.FORGOT_NETWORK.deletesPin)
        // Without the profile a forgotten code takes the network part's stores alone, never the audit's journal.
        assertEquals(listOf(Stores.WIPE_NETWORK), Wipe.markers(Wipe.Kind.FORGOT_NETWORK, advanced = true))
        // The parts' markers first, the network part's first of all, and the sweep's last (review C6).
        assertEquals(listOf(Stores.WIPE_NETWORK, Stores.WIPE_AUDIT, Stores.WIPE_SWEEP), Wipe.markers(Wipe.Kind.FULL, advanced = true))
        assertEquals(listOf(Stores.WIPE_AUDIT, Stores.WIPE_SWEEP), Wipe.markers(Wipe.Kind.FULL, advanced = false))
    }

    /**
     * A phone's data folder: a file for every store of the registry in its folder, a few no one named, and what lies
     * beside the registry's folders (Android's `code_cache`, a `getDir` folder, a file at the top, and `lib`).
     */
    private fun seed(): File {
        val data = File(root, "data").apply { mkdirs() }
        val byPlace = Stores.folders.entries.associate { (name, place) -> place to File(data, name).apply { mkdirs() } }
        for (store in Stores.all.filter { it.place != Stores.Place.KEY }) {
            val name = if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name
            File(byPlace.getValue(store.place), name).writeText("x")
        }
        File(byPlace.getValue(Stores.Place.FILES), "profileinstaller_profileWrittenFor_lastUpdateTime.dat").writeText("x")
        File(byPlace.getValue(Stores.Place.NO_BACKUP), "a-store-added-later").writeText("x")
        File(byPlace.getValue(Stores.Place.PREFS), "a_store_added_later.xml").writeText("x")
        File(byPlace.getValue(Stores.Place.DATABASE), "log.db-wal").writeText("x")
        File(byPlace.getValue(Stores.Place.NO_BACKUP), Stores.PROFILE.name + ".bak").writeText("x")
        File(byPlace.getValue(Stores.Place.FILES), "a-folder-added-later").mkdirs()
        File(byPlace.getValue(Stores.Place.FILES), "a-folder-added-later/inside").writeText("x")
        for (path in listOf("code_cache/startup", "app_textures/t", "app_webview/Default/Cookies", "a-file-at-the-top", "lib/libdatapavan.so")) {
            File(data, path).apply { parentFile?.mkdirs() }.writeText("x")
        }
        return data
    }

    /** The files [Wipe.doomed] leaves under [data], by their paths from it. */
    private fun survivors(data: File, kind: Wipe.Kind, lab: Boolean): Set<String> {
        val doomed = Wipe.doomed(data, kind, lab).map { it.first }
        return data.walkTopDown().filter { it.isFile }.filter { file -> doomed.none { file == it || file.startsWith(it) } }
            .map { it.relativeTo(data).path }.toSet()
    }

    /**
     * The sweep goes through the whole data folder but `lib` (review C7 and K8) and keeps exactly what ADR 0047 decision 7
     * keeps, as the registry's kept entries say: the switch, the appearance and the language, the data packs, the lock's
     * verifier and its attempt state and the PanicKit pin where the wipe keeps them, the labs' files in a debug build,
     * and its own marker, which it deletes last. A store added later, a `getDir` folder, `code_cache` and a file at the
     * top go with no change here.
     */
    @Test
    fun the_sweep_keeps_only_the_kept_list() {
        val data = seed()
        val always = setOf(
            "no_backup/profile", "no_backup/profile.bak", "no_backup/profile.lock", "shared_prefs/settings.xml", "no_backup/datapack",
            "no_backup/wipe-sweep", "lib/libdatapavan.so",
        )
        val pin = setOf("no_backup/panic", "no_backup/panic.lock")
        assertEquals(always + pin + "no_backup/lock", survivors(data, Wipe.Kind.FULL, lab = false))
        assertEquals(always + pin, survivors(data, Wipe.Kind.FORGOT_FULL, lab = false))
        val labs = Stores.all.filter { it.fate == Stores.Fate.LAB && it.place != Stores.Place.KEY }.map { store ->
            val folder = Stores.folders.entries.single { it.value == store.place }.key
            "$folder/" + if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name
        }.toSet()
        assertEquals(always + pin + "no_backup/lock" + labs, survivors(data, Wipe.Kind.FULL, lab = true))
        // The kept list is the registry's: KEPT, the lock and the pin, the sweep's marker, and nothing else.
        val kept = Stores.all.filter { it.fate == Stores.Fate.KEPT || it.fate == Stores.Fate.LOCK_AND_PIN && it.place != Stores.Place.KEY || it == Stores.WIPE_SWEEP }
        assertEquals(
            kept.map { store -> Stores.folders.entries.single { it.value == store.place }.key + "/" + if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name }.toSet(),
            survivors(data, Wipe.Kind.FULL, lab = false) - "no_backup/profile.bak" - "lib/libdatapavan.so",
        )
        // Every store the profile does not keep goes with the full wipe, and so does whatever no one named.
        val gone = (data.walkTopDown().filter { it.isFile }.map { it.relativeTo(data).path }.toSet() - survivors(data, Wipe.Kind.FULL, lab = false))
        for (store in Stores.all.filter { it.fate in setOf(Stores.Fate.PROFILE, Stores.Fate.PROFILE_PART, Stores.Fate.WIPED) && it.place != Stores.Place.KEY }) {
            val folder = Stores.folders.entries.single { it.value == store.place }.key
            val name = if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name
            assertTrue("${store.name} survives the wipe", "$folder/$name" in gone)
        }
        for (path in listOf(
            "no_backup/a-store-added-later", "shared_prefs/a_store_added_later.xml", "files/a-folder-added-later/inside", "code_cache/startup",
            "app_textures/t", "app_webview/Default/Cookies", "a-file-at-the-top", "databases/log.db-wal",
        )) assertTrue("$path survives the wipe", path in gone)
        // The registry's folders themselves stay, emptied; the rest of the top goes whole, but lib.
        val tops = Wipe.doomed(data, Wipe.Kind.FULL, lab = false).filter { it.second == null }.map { it.first.name }.toSet()
        assertEquals(setOf("code_cache", "app_textures", "app_webview", "a-file-at-the-top"), tops)
    }

    /** Only the lock's key is kept, and only while the wipe keeps the lock; every other alias goes. */
    @Test
    fun the_keys_kept() {
        assertTrue(Stores.keptAlias(Stores.LOCK_KEY.name, keepLock = true))
        assertFalse(Stores.keptAlias(Stores.LOCK_KEY.name, keepLock = false))
        for (alias in listOf(Stores.LOG_KEY.name, Stores.CHAIN_KEY.name, Stores.TUNNELS_KEY_A.name, Stores.TUNNELS_KEY_B.name, "${Stores.ATTESTATION_KEY_PREFIX}-1", "anything-later")) {
            assertFalse(alias, Stores.keptAlias(alias, keepLock = true))
        }
    }

    /**
     * A wipe cut at each step, by the process ending, each marker's write a step of its own (review C6): the next start
     * of each process, in either order, runs its part while its marker is there, and writes the markers again where the
     * beginning was cut short; the sweep runs only once every part ran, and runs again if it was cut. At the end no
     * marker is left, each part ran, the sweep came after every part, and never before one.
     */
    @Test
    fun a_wipe_cut_at_any_step_is_finished_at_the_next_start() {
        for (advanced in listOf(true, false)) {
            for (kind in Wipe.Kind.entries.filter { advanced || it.whole }) {
                val plan = steps(kind, advanced)
                for (networkFirst in listOf(false, true).filter { advanced || !it }) {
                    for (cut in 0..plan.size) {
                        val dir = File(root, "cut-$advanced-$kind-$networkFirst-$cut").apply { mkdirs() }
                        val ran = mutableListOf<String>()
                        // The first run, cut after `cut` steps.
                        for (step in plan.take(cut)) step(dir, ran)
                        // The next start of each process, then the owner's sweep, as many times as starts may happen.
                        repeat(3) { restart(dir, advanced, networkFirst, ran) }
                        val left = Stores.all.filter { it.fate == Stores.Fate.MARKER }.filter { File(dir, it.name).exists() }
                        val what = "cut at $cut of $kind ($advanced, network first $networkFirst)"
                        assertEquals("$what: markers left", emptyList<Stores.Store>(), left)
                        if (cut == 0) continue
                        val parts = Wipe.markers(kind, advanced).filter { it != Stores.WIPE_SWEEP }.map { it.name }
                        for (part in parts) assertTrue("$what: $part ran", part in ran)
                        if (kind.whole) {
                            assertTrue("$what: the sweep ran", "sweep" in ran)
                            for (part in parts) {
                                assertTrue("$what: the sweep came before $part", ran.indexOf(part) < ran.indexOf("sweep"))
                                assertTrue("$what: the sweep came after $part", ran.lastIndexOf(part) < ran.lastIndexOf("sweep"))
                            }
                        } else {
                            assertFalse("a forgotten code without the profile never sweeps", "sweep" in ran)
                        }
                    }
                }
            }
        }
    }

    private fun interface Step {
        operator fun invoke(dir: File, ran: MutableList<String>)
    }

    /** A whole wipe's steps, in order: each marker, each process's part and its marker, the sweep and its marker. */
    private fun steps(kind: Wipe.Kind, advanced: Boolean): List<Step> = buildList {
        for (marker in Wipe.markers(kind, advanced)) {
            add(Step { dir, _ -> io.write(File(dir, marker.name), kind.word.toByteArray(Charsets.US_ASCII)) })
        }
        for (marker in Wipe.markers(kind, advanced).filter { it != Stores.WIPE_SWEEP }) {
            add(Step { _, ran -> ran += marker.name })
            add(Step { dir, _ -> Wipe.done(dir, marker, io) })
        }
        if (kind.whole) {
            add(Step { dir, ran -> if (Wipe.sweepDue(dir, io) != null) ran += "sweep" })
            add(Step { dir, _ -> if (Wipe.sweepDue(dir, io) != null) Wipe.done(dir, Stores.WIPE_SWEEP, io) })
        }
    }

    /**
     * A start: each process, in the order given, claims its part while its marker is there, writing the markers again
     * where the beginning was cut, as both processes do; then the sweep where it is due.
     */
    private fun restart(dir: File, advanced: Boolean, networkFirst: Boolean, ran: MutableList<String>) {
        val processes = listOfNotNull(Stores.WIPE_AUDIT, Stores.WIPE_NETWORK.takeIf { advanced })
        for (marker in if (networkFirst) processes.reversed() else processes) {
            if (Wipe.claim(dir, marker, advanced, io) != null) {
                ran += marker.name
                Wipe.done(dir, marker, io)
            }
        }
        if (Wipe.sweepDue(dir, io) != null) {
            ran += "sweep"
            Wipe.done(dir, Stores.WIPE_SWEEP, io)
        }
    }

    /** A marker that reads as nothing known is a full wipe, the safer reading; none is none. */
    @Test
    fun a_marker_reads_as_its_kind() {
        val dir = File(root, "kinds").apply { mkdirs() }
        assertNull(Wipe.pending(dir, Stores.WIPE_AUDIT, io))
        Wipe.begin(dir, Wipe.Kind.FORGOT_FULL, advanced = true, io = io)
        assertEquals(Wipe.Kind.FORGOT_FULL, Wipe.pending(dir, Stores.WIPE_NETWORK, io))
        assertNull("the sweep waits for both parts", Wipe.sweepDue(dir, io))
        File(dir, Stores.WIPE_AUDIT.name).writeText("garbled")
        assertEquals(Wipe.Kind.FULL, Wipe.pending(dir, Stores.WIPE_AUDIT, io))
    }
}
