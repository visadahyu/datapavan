package org.visadahyu.datapavan.audit

import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An installed app's main file is hashed as it stands, with its parts; and the proofs that were imported are kept. */
class InstalledFileTest {
    private val facts = InstalledFile.Facts("/data/app/base.apk", emptyList(), 1, "0.3.0")

    /** Reads with [seen] as what Android says each time it is asked. */
    private fun read(vararg seen: InstalledFile.Facts?, hash: (String) -> String? = { "hash of $it" }): InstalledFile.Read? {
        val left = seen.toMutableList()
        return InstalledFile.read({ if (left.size > 1) left.removeAt(0) else left.single() }, hash)
    }

    @Test
    fun `a part added while the file is hashed is seen`() {
        assertEquals(InstalledFile.Read("hash of /data/app/base.apk", hasParts = false, "0.3.0"), read(facts))
        val split = facts.copy(parts = listOf("/data/app/split.apk"))
        assertEquals(true, read(split)?.hasParts)
        // Whole before the hashing and not after it: read again, and the part is told.
        assertEquals(true, read(facts, split)?.hasParts)
        // Updated meanwhile: the new file's own hash and version.
        val updated = facts.copy(path = "/data/app/new.apk", updated = 2, version = "0.3.1")
        assertEquals(InstalledFile.Read("hash of /data/app/new.apk", hasParts = false, "0.3.1"), read(facts, updated))
        assertEquals("the same path, another time", "0.3.0", read(facts, facts.copy(updated = 2))?.version)
    }

    /** Not the audit's reading, which is of when the app was opened: an edition installed or replaced since has another. */
    @Test
    fun `who signed an app is read with its file`() {
        val one = AppSigning(listOf("a".repeat(64)), listOf("a".repeat(64)), debug = false)
        val other = AppSigning(listOf("b".repeat(64)), listOf("b".repeat(64)), debug = false)
        assertEquals(one, read(facts.copy(signing = one))?.signing)
        // Taken off and another installed while the file was hashed.
        assertEquals(other, read(facts.copy(signing = one), facts.copy(signing = other, updated = 2))?.signing)
        assertEquals(other, read(facts.copy(signing = one), facts.copy(signing = other))?.signing)
    }

    @Test
    fun `an app that is gone, cannot be read or never stands still is not read`() {
        assertNull(read(null))
        assertNull(read(facts, hash = { null }))
        var at = 0L
        assertNull(InstalledFile.read({ facts.copy(updated = at++) }, { "hash" }))
        assertEquals(6L, at)
    }

    @Test
    fun `a file's hash is its SHA-256`() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", InstalledFile.sha256(ByteArray(0).inputStream()))
        // Longer than one chunk: the SHA-256 of 100,000 letters a, by `openssl dgst`.
        assertEquals("6d1cf22d7cc09b085dfc25ee1a1f3ae0265804c607bc2074ad253bcc82fd81ee", InstalledFile.sha256(ByteArray(100_000) { 'a'.code.toByte() }.inputStream()))
    }

    @Test
    fun `proofs are kept whole, the newest first, and only so many`() {
        val folder = Files.createTempDirectory("proofs").toFile()
        try {
            val store = ProofStore(java.io.File(folder, "datapack"))
            assertEquals(0, store.all().size)
            for (at in 1..ProofStore.MAX_KEPT + 2) assertEquals(true, store.keep("proof $at".toByteArray(), now = at * 1000L))
            assertEquals((3..ProofStore.MAX_KEPT + 2).reversed().map { "proof $it" }, store.all().map { String(it.text) })
            // The same proof twice is one; the pack beside it is none.
            java.io.File(folder, "datapack/installed.pack").writeText("a pack")
            store.keep("proof 5".toByteArray(), now = 99_000)
            assertEquals(ProofStore.MAX_KEPT, store.all().size)
            assertArrayEquals("proof 5".toByteArray(), store.all().first().text)
            store.drop(store.all().first())
            assertEquals(ProofStore.MAX_KEPT - 1, store.all().size)
            assertEquals("a pack", java.io.File(folder, "datapack/installed.pack").readText())
        } finally {
            folder.deleteRecursively()
        }
    }
}
