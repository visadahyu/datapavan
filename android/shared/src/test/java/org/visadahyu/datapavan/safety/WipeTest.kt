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

    /** A phone's app folders, with a file for every store of the registry and a few no one named. */
    private fun seed(): List<Pair<File, Stores.Place>> {
        val folders = Stores.Place.entries.filter { it != Stores.Place.KEY }.map { place -> File(root, place.name.lowercase()).apply { mkdirs() } to place }
        val byPlace = folders.associate { (folder, place) -> place to folder }
        for (store in Stores.all.filter { it.place != Stores.Place.KEY }) {
            val name = if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name
            File(byPlace.getValue(store.place), name).writeText("x")
        }
        File(byPlace.getValue(Stores.Place.FILES), "profileinstaller_profileWrittenFor_lastUpdateTime.dat").writeText("x")
        File(byPlace.getValue(Stores.Place.NO_BACKUP), "a-store-added-later").writeText("x")
        File(byPlace.getValue(Stores.Place.PREFS), "a_store_added_later.xml").writeText("x")
        File(byPlace.getValue(Stores.Place.DATABASE), "log.db-wal").writeText("x")
        File(byPlace.getValue(Stores.Place.NO_BACKUP), Stores.PROFILE.name + ".bak").writeText("x")
        return folders
    }

    /**
     * The sweep deletes everything but the switch, the appearance and the language, the data packs, the lock and the pin
     * where the wipe keeps them, the labs' files in a debug build, and its own marker, which it deletes last; a store
     * added later is deleted with no change here.
     */
    @Test
    fun the_sweep_keeps_only_the_kept_list() {
        val folders = seed()
        fun survivors(kind: Wipe.Kind, lab: Boolean): Set<String> {
            val doomed = Wipe.doomed(folders, kind, lab).map { it.first }.toSet()
            return folders.flatMap { (folder, _) -> folder.listFiles().orEmpty().toList() }.filter { it !in doomed }.map { it.name }.toSet()
        }
        val always = setOf("profile", "profile.bak", "profile.lock", "settings.xml", "datapack", "wipe-sweep")
        assertEquals(always + setOf("panic", "panic.lock", "lock"), survivors(Wipe.Kind.FULL, lab = false))
        assertEquals(always + setOf("panic", "panic.lock"), survivors(Wipe.Kind.FORGOT_FULL, lab = false))
        val labs = Stores.all.filter { it.fate == Stores.Fate.LAB }.map { if (it.place == Stores.Place.PREFS) it.name + ".xml" else it.name }.toSet()
        assertEquals(always + setOf("panic", "panic.lock", "lock") + labs, survivors(Wipe.Kind.FULL, lab = true))
        // Every store the profile does not keep goes with the full wipe.
        val doomed = Wipe.doomed(folders, Wipe.Kind.FULL, lab = false).map { it.first.name }.toSet()
        for (store in Stores.all.filter { it.fate in setOf(Stores.Fate.PROFILE, Stores.Fate.PROFILE_PART, Stores.Fate.WIPED) && it.place != Stores.Place.KEY }) {
            val name = if (store.place == Stores.Place.PREFS) store.name + ".xml" else store.name
            assertTrue("${store.name} survives the wipe", name in doomed)
        }
        assertTrue("a store added later goes", "a-store-added-later" in doomed && "a_store_added_later.xml" in doomed)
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
