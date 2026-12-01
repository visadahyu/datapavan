package org.visadahyu.datapavan.datapack

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataPackStoreTest {
    /** A reader that refuses every pack, as for one whose chain's last key did not sign it. */
    private val refusing = object : PackNative {
        override fun readDataPack(pack: ByteArray, keys: String): IntArray = intArrayOf(PackRefusal.BAD_SIGNATURE.code)
        override fun readDataPayload(payload: ByteArray): IntArray = intArrayOf(PackRefusal.NOT_PACK.code)
    }

    private fun installed(): File = Files.createTempDirectory("datapack").toFile().also {
        File(it, "installed.pack").writeBytes(byteArrayOf(1, 2, 3))
        File(it, "installed.chain").writeText("RWSkey\n")
    }

    /**
     * A pack that no longer applies is deleted only by a store that cleans, the audit's; the network process reads
     * without deleting, so that it cannot undo an import the audit is writing that moment (review c1 of W5's
     * third part, engine, m5).
     */
    @Test
    fun onlyAStoreThatCleansDeletesAPackThatNoLongerApplies() {
        val reading = installed()
        assertNull(DataPackStore.loadInstalled(reading, refusing, { error("not asked") }, cleans = false))
        assertTrue(File(reading, "installed.pack").exists() && File(reading, "installed.chain").exists())
        val cleaning = installed()
        assertNull(DataPackStore.loadInstalled(cleaning, refusing, { error("not asked") }, cleans = true))
        assertFalse(File(cleaning, "installed.pack").exists() || File(cleaning, "installed.chain").exists())
        reading.deleteRecursively()
        cleaning.deleteRecursively()
    }

    /**
     * Packs this test makes, each read back by the engine's layout for its bytes ([PackReader.decode]) when one of the
     * keys given is [KEY], as if signed with it; the APK's payload the same way.
     */
    private class Packs : PackNative {
        private val layouts = mutableMapOf<String, IntArray>()

        fun make(sequence: Int, files: Map<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            fun put(text: String): List<Int> = out.size().let { start ->
                out.write(text.toByteArray())
                listOf(start, out.size() - start)
            }
            val date = put("2026-12-01")
            val key = put(KEY)
            val entries = files.toSortedMap().map { (path, text) -> put(path) + put(text) }
            val layout = listOf(0, 0, 0, sequence) + date + listOf(1) + key + listOf(0, entries.size) + entries.flatten()
            return out.toByteArray().also { layouts[String(it, Charsets.ISO_8859_1)] = layout.toIntArray() }
        }

        override fun readDataPack(pack: ByteArray, keys: String): IntArray =
            if (KEY !in keys.lines()) intArrayOf(PackRefusal.UNKNOWN_KEY.code) else layouts[String(pack, Charsets.ISO_8859_1)] ?: intArrayOf(PackRefusal.NOT_PACK.code)

        override fun readDataPayload(payload: ByteArray): IntArray =
            layouts[String(payload, Charsets.ISO_8859_1)]?.copyOf()?.also { it[1] = -1 } ?: intArrayOf(PackRefusal.NOT_PACK.code)
    }

    /**
     * `write` checks the pack again against the data in use then (the fix round's review, O m9): a pack read while
     * another waited, and shown as changing nothing of trust, changes trust once the other is taken, so it comes back
     * to be shown in turn rather than being written.
     */
    @Test
    fun aPackReadBeforeAnotherWasTakenIsShownAgain() {
        val packs = Packs()
        val google = File("../../data/attestation/google-roots.pem").readText()
        val own = requireNotNull(javaClass.getResource("/attestation/own-root.pem")).readText()
        val base = mapOf(
            TrustChanges.ROOTS_PATH to google,
            TrustChanges.REVOKED_PATH to "1\n",
            "attestation/SOURCE" to "retrieved: 2026-11-01\n",
        )
        val directory = Files.createTempDirectory("datapack").toFile()
        val store = DataPackStore.over(directory, packs, packs.make(1, base), network = false)
        val roots = (store.verify(packs.make(2, base + (TrustChanges.ROOTS_PATH to google + own))) as Verification.Ready).pending
        val later = (store.verify(packs.make(3, base + ("exodus/trackers.tsv" to "1\tOne\n"))) as Verification.Ready).pending
        assertEquals(listOf(TrustChange.ROOTS), roots.changes)
        assertEquals(emptyList<TrustChange>(), later.changes)
        assertTrue(store.write(roots) is ImportResult.Imported)
        // Over the pack now in use, the later pack takes its root away again: a change the user was not shown.
        val again = store.write(later)
        assertEquals(listOf(TrustChange.ROOTS), (again as? ImportResult.Unconfirmed)?.pending?.changes)
        assertEquals(2, store.active.sequence)
        // Once shown, it is taken.
        assertTrue(store.write((again as ImportResult.Unconfirmed).pending) is ImportResult.Imported)
        assertEquals(3, store.active.sequence)
        directory.deleteRecursively()
    }

    private companion object {
        const val KEY = "RWStestkey"
    }
}
