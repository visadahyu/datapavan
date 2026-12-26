package org.visadahyu.datapavan.datapack

import java.io.ByteArrayOutputStream
import java.io.File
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
        "dns-presets/presets.tsv" to "quad9-doh\tQuad9\tQuad9\tCH\tdoh\thttps://dns.quad9.net/dns-query\t9.9.9.9\t2620:fe::fe\n",
        "dns-presets/SOURCE" to "retrieved: 2026-11-20\n",
        TrustChanges.SYSTEM_KEYS_PATH to "# keys\n$LEAKED\tleaked\tapvi-1\n$TEST_KEY\taosp-test\tplatform\n",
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

    /**
     * A preset's endpoint, bootstrap addresses and pins decide where the user's names go, with their address (review
     * O J1): any change of `dns-presets/` is told, in Advanced only, as `odoh/` is.
     */
    @Test
    fun `any change in dns-presets is told, in Advanced only`() {
        val row = files.getValue("dns-presets/presets.tsv")
        val moved = mapOf(
            "endpoint" to row.replace("https://dns.quad9.net/dns-query", "https://dns.example/dns-query"),
            "ipv4" to row.replace("9.9.9.9", "203.0.113.9"),
            "ipv6" to row.replace("2620:fe::fe", "2001:db8::9"),
            "pins" to row.trimEnd() + "\t-\t-\t-\t-\tsha256/AAAA\n",
            "a row added" to row + row.replace("quad9-doh", "other-doh"),
            "a file added" to row,
        ).mapValues { (name, presets) ->
            val extra = if (name == "a file added") mapOf("dns-presets/more.tsv" to "x\n") else emptyMap()
            pack(2, files + ("dns-presets/presets.tsv" to presets) + extra)
        }
        assertEquals(emptyMap<String, List<TrustChange>>(), moved.mapValues { changes(it.value) }.filterValues { it != listOf(TrustChange.DNS_PRESETS) })
        assertEquals(emptyList<TrustChange>(), changes(moved.getValue("endpoint"), network = false))
    }

    /**
     * A key taken off `system-keys/keys.tsv` no longer marks the apps it signs (review O J1): the same kind of change as
     * a revocation removed, told in both editions; a key added, or a row's comment, is not.
     */
    @Test
    fun `untrusted system keys removed are told, keys added are not`() {
        val path = TrustChanges.SYSTEM_KEYS_PATH
        val list = files.getValue(path)
        assertEquals(listOf(TrustChange.SYSTEM_KEYS_REMOVED), changes(pack(2, files + (path to list.lines().filterNot { "leaked" in it }.joinToString("\n")))))
        assertEquals(listOf(TrustChange.SYSTEM_KEYS_REMOVED), changes(pack(2, files + (path to list.replace("aosp-test", "unknown-kind"))), network = false))
        assertEquals(listOf(TrustChange.SYSTEM_KEYS_REMOVED), changes(pack(2, files + (path to "# none\n"))))
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (path to "$list${"c".repeat(64)}\tleaked\tapvi-3\n"))))
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (path to "# reordered\n" + list.lines().reversed().joinToString("\n")))))
    }

    @Test
    fun `roots changed are told, their order and line ends are not`() {
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A, ROOT_C)))))
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A)))))
        assertEquals(listOf(TrustChange.ROOTS), changes(pack(2, files + (TrustChanges.ROOTS_PATH to pem(ROOT_A, ROOT_B, ROOT_C)))))
        val reordered = pem(ROOT_B, ROOT_A).replace("\n", "\r\n")
        assertEquals(emptyList<TrustChange>(), changes(pack(2, files + (TrustChanges.ROOTS_PATH to reordered))))
    }

    /**
     * Android's certificate factory reads more than `CERTIFICATE` blocks, and the hardware check trusts what it reads:
     * each way a pack could add a root of its own beside Google's unchanged blocks is a change (review O-C1), whatever
     * the check would make of it, since both read the roots through one reader ([AttestationRoots]).
     */
    @Test
    fun `a root added in any form the factory reads is told`() {
        val google = pem(ROOT_A, ROOT_B)
        val forms = mapOf(
            // A PKCS#7 bag first: the factory reads the bag alone, the pack's own root in it.
            "PKCS#7 bag first" to resource("own-root-bag.pem") + google,
            // A block of the older label, which BoringSSL still reads as a certificate.
            "X509 CERTIFICATE" to google + resource("own-root.pem").replace(" CERTIFICATE-----", " X509 CERTIFICATE-----"),
            // OpenSSL's certificate with trust settings after it.
            "TRUSTED CERTIFICATE" to google + resource("own-root-trusted.pem"),
            "another block between" to pem(ROOT_A) + resource("own-root.pem").replace(" CERTIFICATE-----", " CERTIFICATE REQUEST-----") + pem(ROOT_B),
            "text outside the blocks" to "# Google's roots\n$google",
            "half a certificate" to google + pem(ROOT_C.take(ROOT_C.length / 2)),
            "two certificates in one block" to pem(ROOT_A + ROOT_C, ROOT_B),
            "a plain block added" to google + resource("own-root.pem"),
        )
        val untold = forms.filterValues { changes(pack(2, files + (TrustChanges.ROOTS_PATH to it))) != listOf(TrustChange.ROOTS) }
        assertEquals(emptySet<String>(), untold.keys)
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
            files + mapOf(
                TrustChanges.ROOTS_PATH to pem(ROOT_C),
                TrustChanges.REVOKED_PATH to "",
                "odoh/pairs.tsv" to "",
                "dns-presets/presets.tsv" to "",
                TrustChanges.SYSTEM_KEYS_PATH to "",
                // A policy of the public record (RecordPoliciesTest), "log", with the SHA-256 of its text.
                RecordPolicies.path("new") to "log",
                RecordPolicies.TABLE to "new\t836ff184e7b41b1e13cb5fd89fa1de98dbbab99e9d2918913ff43b86a5c7c213\t-\n",
            ),
            keys = listOf(OLD_KEY, NEW_KEY),
        )
        assertEquals(TrustChange.entries.toList(), changes(all))
    }

    private companion object {
        const val OLD_KEY = "RWSoldkey"
        const val NEW_KEY = "RWSnewkey"
        const val LEAKED = "2464ddfefa071f268ea7667123df05ead2293272ff2a64d9cee021c38b46c6af"
        const val TEST_KEY = "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8"

        /** A file of the test resources' `attestation/`, written by its `generate.sh`. */
        fun resource(name: String): String = TrustChangesTest::class.java.getResource("/attestation/$name")!!.readText()

        /** The base64 of each certificate of [text], without its lines' ends. */
        fun bodies(text: String): List<String> =
            Regex("-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", RegexOption.DOT_MATCHES_ALL)
                .findAll(text).map { it.groupValues[1].filterNot(Char::isWhitespace) }.toList()

        // Unit tests run in the module's directory: Google's two attestation roots, and a root of a pack's own.
        val GOOGLE = bodies(File("../../data/attestation/google-roots.pem").readText())
        val ROOT_A = GOOGLE[0]
        val ROOT_B = GOOGLE[1]
        val ROOT_C = bodies(resource("own-root.pem")).single()

        fun pem(vararg bodies: String) = bodies.joinToString("") { body ->
            "-----BEGIN CERTIFICATE-----\n${body.chunked(64).joinToString("\n")}\n-----END CERTIFICATE-----\n"
        }
    }
}
