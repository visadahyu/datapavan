package org.visadahyu.datapavan.datapack

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

/** What an imported pack changes of trust, told before it is taken (the threat model's fixes, M10; the audit's J13). */
class TrustChangesTest {
    private fun pack(
        sequence: Int,
        files: Map<String, String>,
        keys: List<String> = listOf(OLD_KEY),
        revoked: List<String> = emptyList(),
    ): DataPack {
        val bytes = ByteArrayOutputStream()
        val ranges = files.toSortedMap().mapValues { (_, text) ->
            val start = bytes.size()
            bytes.write(text.toByteArray())
            start until bytes.size()
        }
        return DataPack(bytes.toByteArray(), 0, sequence, "2026-12-01", keys, revoked, ranges)
    }

    private val files = mapOf(
        TrustChanges.ROOTS_PATH to pem(ROOT_A, ROOT_B),
        TrustChanges.REVOKED_PATH to "# Serial numbers\n111\n222\n",
        "odoh/relays.tsv" to "relay\tNuma\n",
        "odoh/targets.tsv" to "target\tcrypto.sx\n",
        "odoh/pairs.tsv" to "relay\ttarget\n",
        "exodus/trackers.tsv" to "1\tOne\n",
    )
    private val bundled = pack(1, files)

    private fun changes(candidate: DataPack, installed: DataPack? = null, network: Boolean = true) =
        TrustChanges.between(bundled, installed, candidate, network)

    @Test
    fun `a pack that changes other data changes nothing of trust`() {
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + ("exodus/trackers.tsv" to "1\tOne\n2\tTwo\n"))))
        // A pack without the datasets falls back to the APK's files, as DataPackStore.file does.
        assertEquals(emptyList<TrustChange>(), changes(pack(2, mapOf("exodus/trackers.tsv" to "2\tTwo\n"))))
    }

    @Test
    fun `any change in odoh is told, in Advanced only`() {
        val pairs = pack(2, files + ("odoh/pairs.tsv" to "relay\tother\n"))
        assertEquals(listOf(TrustChange.ODOH), changes(pairs))
        assertEquals(emptyList<TrustChange>(), changes(pairs, network = false))
        // The facts the pair rule reads, a file added, a file gone: each a change.
        assertEquals(listOf(TrustChange.ODOH), changes(pack(2, files + ("odoh/relays.tsv" to "relay\tCrypto.sx\n"))))
        assertEquals(listOf(TrustChange.ODOH), changes(pack(2, files + ("odoh/keys.tsv" to "k\n"))))
        // A file the APK lacks and the imported pack in use holds, missing from the next pack.
        val installed = pack(2, files + ("odoh/extra.tsv" to "x\n"))
        assertEquals(listOf(TrustChange.ODOH), changes(pack(3, files), installed))
        assertEquals(emptyList<TrustChange>(), changes(pack(3, files + ("odoh/extra.tsv" to "x\n")), installed))
    }

    @Test
    fun `roots changed are told, their order and line ends are not`() {
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A, ROOT_C)))))
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A)))))
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A, ROOT_B, ROOT_C)))))
        val reordered = pem(ROOT_B, ROOT_A).replace("\n", "\r\n")
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (TrustChanges.ROOTS_PATH to reordered))))
    }

    @Test
    fun `revocations removed are told, revocations added are not`() {
        val list = TrustChanges.REVOKED_PATH
        assertEquals(listOf(TrustChange.REVOCATIONS_REMOVED), changes(pack(2, files + (list to "111\n"))))
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (list to "111\n222\n333\n"))))
        // Comments and blank lines are not entries; a serial in another case no longer matches, as AttestationChain reads.
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (list to "\n  222\n111  \n# new\n"))))
        val lower = pack(2, files + (list to "111\n222\nabc\n"))
        assertEquals(listOf(TrustChange.REVOCATIONS_REMOVED), changes(pack(3, files + (list to "111\n222\nABC\n")), lower))
        assertEquals(listOf(TrustChange.REVOCATIONS_REMOVED), changes(pack(2, files + (list to "111\n# 222\n"))))
    }

    @Test
    fun `a key trusted after the import that was not before is told`() {
        assertEquals(listOf(TrustChange.SIGNING_KEY), changes(pack(2, files, keys = listOf(OLD_KEY, NEW_KEY))))
        // A key the pack in use revoked, which the next pack no longer revokes.
        val revoking = pack(2, files, keys = listOf(OLD_KEY, NEW_KEY), revoked = listOf(NEW_KEY))
        assertEquals(listOf(TrustChange.SIGNING_KEY), changes(pack(3, files, keys = listOf(OLD_KEY, NEW_KEY)), revoking))
        assertEquals(emptyList<TrustChange>(), changes(pack(3, files, keys = listOf(OLD_KEY, NEW_KEY), revoked = listOf(NEW_KEY)), revoking))
        // A key named again, or one revoked, is no change.
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files, keys = listOf(OLD_KEY))))
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files, keys = listOf(OLD_KEY, NEW_KEY), revoked = listOf(NEW_KEY))))
    }

    @Test
    fun `every change is told together, in one order`() {
        val all = pack(
            2,
            files + mapOf(TrustChanges.ROOTS_PATH to pem(ROOT_C), TrustChanges.REVOKED_PATH to "", "odoh/pairs.tsv" to ""),
            keys = listOf(OLD_KEY, NEW_KEY),
        )
        assertEquals(TrustChange.entries.toList(), changes(all))
    }

    private companion object {
        const val OLD_KEY = "RWSoldkey"
        const val NEW_KEY = "RWSnewkey"
        const val ROOT_A = "MIIBroot+A/aaaa\nAAAA"
        const val ROOT_B = "MIIBroot+B/bbbb\nBBBB"
        const val ROOT_C = "MIIBroot+C/cccc\nCCCC"

        fun pem(vararg bodies: String) =
            bodies.joinToString("") { "-----BEGIN CERTIFICATE-----\n$it\n-----END CERTIFICATE-----\n" }
    }
}
