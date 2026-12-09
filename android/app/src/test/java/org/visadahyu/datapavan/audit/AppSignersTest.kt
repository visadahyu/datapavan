package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory

class AppSignersTest {
    private val dev = "a".repeat(64)
    private val play = "b".repeat(64)
    private val old = "c".repeat(64)
    private val other = "d".repeat(64)

    private val apps = """
        # comment
        org.example.closed	Closed	yes	note
        org.example.open	Open	no
        org.example.weak	Weak	yes
        org.example.debugbuilds	Debug builds	no
    """.trimIndent()

    private val signers = """
        # comment
        org.example.closed	$dev	1	developer	github,website	no	2026-10-30	https://example.org
        org.example.closed	$play	4	google	play	no	2026-10-30	https://example.org
        org.example.closed	$old	1	developer	website	no	2026-10-30	https://example.org
        org.example.open	${"e".repeat(64)}	2	developer	fdroid	no	2026-10-30	https://example.org
        org.example.weak	${"f".repeat(64)}	5	developer	github	no	2026-10-30	https://example.org
        org.example.debugbuilds	${"9".repeat(64)}	4	developer	github	yes	2026-10-30	https://example.org
        org.example.closed	not-a-digest	1	developer	github	no	2026-10-30	https://example.org
    """.trimIndent()

    private val list = AppSigners.parse(apps, signers)

    private fun signing(vararg current: String, history: List<String> = current.toList(), debug: Boolean = false) =
        AppSigning(current.toList(), history, debug)

    @Test
    fun `a recorded key is genuine and names whose key it is`() {
        assertEquals(SignatureVerdict.Genuine("Closed", "developer", pastKeyOnly = false), list.judge("org.example.closed", signing(dev), fresh = true))
        assertEquals(SignatureVerdict.Genuine("Closed", "google", pastKeyOnly = false), list.judge("org.example.closed", signing(play), fresh = true))
    }

    @Test
    fun `an older key in the lineage still identifies a genuine copy`() {
        val rotated = signing(other, history = listOf(old, other))
        assertEquals(SignatureVerdict.Genuine("Closed", "developer", pastKeyOnly = true), list.judge("org.example.closed", rotated, fresh = true))
    }

    /**
     * APK Signature Scheme v3.2, Google Play's "quantum-ready" signing, as Android reported it on 2026-12-09 for a
     * fixture signed with three throwaway keys (`dumpsys package`): Android 15 shows only the v3 block's classical key
     * `k0`, with no history; Android 17 shows the ML-DSA key as the one current signer, after `k0` and the hybrid
     * block's classical key in its history. With all three recorded, as data/app-signers/update.py now records them,
     * both copies are genuine without the note on an earlier key. With only the key one Android level sees, the
     * other level misjudges a genuine copy: that is why update.py reads Android 16 and lower apart from Android 17.
     */
    @Test
    fun `a v3 point 2 hybrid copy is genuine on Android 16 and on Android 17 when its three keys are recorded`() {
        val k0 = "1".repeat(64)
        val classical = "2".repeat(64)
        val pqc = "3".repeat(64)
        fun hybrid(vararg recorded: String) = AppSigners.parse(
            "org.example.hybrid\tHybrid\tyes\tGoogle Play's quantum-ready keys",
            recorded.joinToString("\n") { "org.example.hybrid\t$it\t1\tgoogle\tplay\tno\t2026-12-09\thttps://example.org\t-" },
        )
        val android16 = signing(k0)
        val android17 = signing(pqc, history = listOf(k0, classical, pqc))
        val all = hybrid(k0, classical, pqc)
        assertEquals(SignatureVerdict.Genuine("Hybrid", "google", pastKeyOnly = false), all.judge("org.example.hybrid", android16, fresh = true))
        assertEquals(SignatureVerdict.Genuine("Hybrid", "google", pastKeyOnly = false), all.judge("org.example.hybrid", android17, fresh = true))
        // What update.py recorded before: the hybrid block's classical key alone. Android 16 and lower then call a
        // genuine copy modified, and Android 17 says it is signed with a key the app has since replaced.
        val classicalOnly = hybrid(classical)
        assertEquals(SignatureVerdict.Modified("Hybrid", k0, debugKey = false), classicalOnly.judge("org.example.hybrid", android16, fresh = true))
        assertEquals(SignatureVerdict.Genuine("Hybrid", "google", pastKeyOnly = true), classicalOnly.judge("org.example.hybrid", android17, fresh = true))
    }

    @Test
    fun `another key is modified only for a closed, fresh and proven key set`() {
        assertEquals(SignatureVerdict.Modified("Closed", other, debugKey = false), list.judge("org.example.closed", signing(other), fresh = true))
        // Stale data: keys change, so the same copy is only unknown.
        assertEquals(SignatureVerdict.UnknownKey("Closed", other), list.judge("org.example.closed", signing(other), fresh = false))
        // Not closed, or resting on a single reading.
        assertEquals(SignatureVerdict.UnknownKey("Open", other), list.judge("org.example.open", signing(other), fresh = true))
        assertEquals(SignatureVerdict.UnknownKey("Weak", other), list.judge("org.example.weak", signing(other), fresh = true))
    }

    @Test
    fun `a debug key is modified only where official builds never use one`() {
        assertEquals(SignatureVerdict.Modified("Open", other, debugKey = true), list.judge("org.example.open", signing(other, debug = true), fresh = false))
        assertEquals(SignatureVerdict.UnknownKey("Debug builds", other), list.judge("org.example.debugbuilds", signing(other, debug = true), fresh = true))
        assertEquals(SignatureVerdict.UnknownKey("Weak", other), list.judge("org.example.weak", signing(other, debug = true), fresh = true))
    }

    @Test
    fun `several signers must all be recorded`() {
        assertEquals(SignatureVerdict.Genuine("Closed", "developer", pastKeyOnly = false), list.judge("org.example.closed", signing(dev, old), fresh = true))
        assertEquals(SignatureVerdict.Modified("Closed", "$dev $other", debugKey = false), list.judge("org.example.closed", signing(dev, other), fresh = true))
    }

    @Test
    fun `a developer key under another package name is a disguised build`() {
        assertEquals(SignatureVerdict.Disguised("Closed"), list.judge("com.random.name", signing(dev), fresh = true))
        // Keys held by Google or F-Droid identify one build of one app, not a developer.
        assertNull(list.judge("com.random.name", signing(play), fresh = true))
        assertNull(list.judge("com.random.name", signing(other), fresh = true))
        assertNull(list.judge("org.example.closed", null, fresh = true))
    }

    // ADR 0049, decision 3: key A rotated to key B; C is a key of whoever took A, with a lineage from A to C.
    private val keyA = "1".repeat(64)
    private val keyB = "2".repeat(64)
    private val keyC = "3".repeat(64)
    private val leaked = "2026-12-01"

    private fun edition(a: String = "-", withB: Boolean = true): AppSigners = AppSigners.parse(
        "org.example.edition\tEdition\tyes\n",
        buildString {
            append("org.example.edition\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t$a\n")
            if (withB) append("org.example.edition\t$keyB\t1\tdeveloper\tgithub\tno\t2026-12-02\thttps://example.org\t-\n")
        },
    )

    @Test
    fun `the compromised mark is the last column, and anything but - or nothing marks the key`() {
        fun mark(line: String) = AppSigners.parse("org.example.x\tX\tyes\n", line).judge("org.example.x", signing(keyA), fresh = true)
        val row = "org.example.x\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org"
        assertEquals(SignatureVerdict.Compromised("X", keyA, leaked), mark("$row\t$leaked"))
        // The review's K-8: a malformed mark fails closed, shown as it is written.
        assertEquals(SignatureVerdict.Compromised("X", keyA, "soon"), mark("$row\tsoon"))
        assertEquals(SignatureVerdict.Compromised("X", keyA, "2026-12"), mark("$row\t2026-12"))
        // `-`, a missing column (the rows 0.1.2 wrote) and an empty one mark nothing.
        for (line in listOf("$row\t-", row, "$row\t", "$row\t\t$leaked")) {
            assertEquals(line, SignatureVerdict.Genuine("X", "developer", pastKeyOnly = false), mark(line))
        }
    }

    @Test
    fun `a copy signed now with a key that leaked is neither genuine nor modified`() {
        assertEquals(SignatureVerdict.Compromised("Edition", keyA, leaked), edition(a = leaked).judge("org.example.edition", signing(keyA), fresh = true))
        // Stale data changes nothing: the mark is a fact about the key, not about the list's age.
        assertEquals(SignatureVerdict.Compromised("Edition", keyA, leaked), edition(a = leaked).judge("org.example.edition", signing(keyA), fresh = false))
    }

    @Test
    fun `a lineage through a key that leaked makes nothing genuine`() {
        val forged = signing(keyC, history = listOf(keyA, keyC))
        assertEquals(SignatureVerdict.Modified("Edition", keyC, debugKey = false), edition(a = leaked).judge("org.example.edition", forged, fresh = true))
        assertEquals(SignatureVerdict.UnknownKey("Edition", keyC), edition(a = leaked).judge("org.example.edition", forged, fresh = false))
        // Before the mark, the same lineage was enough: this is the race that the notice and the data pack shorten.
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), edition().judge("org.example.edition", forged, fresh = true))
    }

    // The review's K-1: A rotated to B as planned, B leaked later, and whoever holds B extends the published lineage to a
    // key X of their own. The newest recorded key decides, so A's sound record vouches for nothing after B.
    private val keyX = "4".repeat(64)

    private fun lineage(a: String = "-", b: String = "-"): AppSigners = AppSigners.parse(
        "org.example.edition\tEdition\tyes\n",
        "org.example.edition\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t$a\n" +
            "org.example.edition\t$keyB\t1\tdeveloper\tgithub\tno\t2026-12-02\thttps://example.org\t$b\n",
    )

    @Test
    fun `the newest recorded key of the lineage decides`() {
        // [A, B(leaked), X]: B decides, and it leaked.
        val throughB = signing(keyX, history = listOf(keyA, keyB, keyX))
        assertEquals(SignatureVerdict.Modified("Edition", keyX, debugKey = false), lineage(b = leaked).judge("org.example.edition", throughB, fresh = true))
        assertEquals(SignatureVerdict.UnknownKey("Edition", keyX), lineage(b = leaked).judge("org.example.edition", throughB, fresh = false))
        // [A(leaked), B, C]: B, rotated to a key the list does not hold yet, did not leak.
        val afterB = signing(keyC, history = listOf(keyA, keyB, keyC))
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), lineage(a = leaked).judge("org.example.edition", afterB, fresh = true))
        // A key the list does not hold, between: passed over, so the recorded key before it decides.
        val unrecordedBetween = signing(keyC, history = listOf(keyA, keyB, keyX, keyC))
        assertEquals(SignatureVerdict.Modified("Edition", keyC, debugKey = false), lineage(b = leaked).judge("org.example.edition", unrecordedBetween, fresh = true))
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), lineage(a = leaked).judge("org.example.edition", unrecordedBetween, fresh = true))
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), lineage().judge("org.example.edition", unrecordedBetween, fresh = true))
        // [A, X, C] with A sound and X unknown: A decides.
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), lineage(b = leaked).judge("org.example.edition", signing(keyC, history = listOf(keyA, keyX, keyC)), fresh = true))
    }

    @Test
    fun `the release after the rotation stays genuine when the old key leaked`() {
        val rotated = signing(keyB, history = listOf(keyA, keyB))
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = false), edition(a = leaked).judge("org.example.edition", rotated, fresh = true))
    }

    @Test
    fun `the self-check's cases of the rotation rehearsal`() {
        val before = signing(keyA)
        val after = signing(keyB, history = listOf(keyA, keyB))
        val forged = signing(keyC, history = listOf(keyA, keyC))
        // Both A and B in the data: genuine.
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = false), edition().judge("org.example.edition", after, fresh = true))
        // A alone (data older than the rotation): genuine, only an older key matched.
        assertEquals(SignatureVerdict.Genuine("Edition", "developer", pastKeyOnly = true), edition(withB = false).judge("org.example.edition", after, fresh = true))
        // A marked: the release before the rotation cannot be confirmed, and C's copy is modified.
        assertEquals(SignatureVerdict.Compromised("Edition", keyA, leaked), edition(a = leaked).judge("org.example.edition", before, fresh = true))
        assertEquals(SignatureVerdict.Modified("Edition", keyC, debugKey = false), edition(a = leaked).judge("org.example.edition", forged, fresh = true))
    }

    @Test
    fun `several signers with one that leaked, and a leaked key under another name, confirm nothing`() {
        val both = AppSigning(listOf(keyA, keyB), listOf(keyA, keyB), debug = false)
        assertEquals(SignatureVerdict.Compromised("Edition", keyA, leaked), edition(a = leaked).judge("org.example.edition", both, fresh = true))
        assertEquals(SignatureVerdict.Compromised("Edition", keyA, leaked, otherName = true), edition(a = leaked).judge("com.random.name", signing(keyA), fresh = true))
        assertEquals(SignatureVerdict.Disguised("Edition"), edition(a = leaked).judge("com.random.name", signing(keyB), fresh = true))
    }

    @Test
    fun `a leak belongs to the key, on every package it signs`() {
        // The review's K-2: one certificate for two packages, as v2rayNG and its F-Droid flavour have; one row marked.
        val shared = AppSigners.parse(
            "org.example.one\tOne\tyes\norg.example.two\tTwo\tyes\n",
            "org.example.one\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t$leaked\n" +
                "org.example.two\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t-\n" +
                "org.example.two\t$keyB\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t-\n",
        )
        for (name in listOf("org.example.one", "org.example.two")) {
            val app = if (name.endsWith("one")) "One" else "Two"
            assertEquals(SignatureVerdict.Compromised(app, keyA, leaked), shared.judge(name, signing(keyA), fresh = true))
        }
        // A lineage through it makes nothing genuine under the package whose row was not marked either.
        assertEquals(SignatureVerdict.Modified("Two", keyX, debugKey = false), shared.judge("org.example.two", signing(keyX, history = listOf(keyA, keyX)), fresh = true))
        // Under a third name, the verdict no longer depends on which row came last.
        assertEquals(SignatureVerdict.Compromised("Two", keyA, leaked, otherName = true), shared.judge("com.random.name", signing(keyA), fresh = true))
        // Two days for one certificate: the earliest.
        val twoDays = AppSigners.parse(
            "org.example.one\tOne\tyes\norg.example.two\tTwo\tyes\n",
            "org.example.one\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t2026-12-05\n" +
                "org.example.two\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t$leaked\n",
        )
        assertEquals(SignatureVerdict.Compromised("One", keyA, leaked), twoDays.judge("org.example.one", signing(keyA), fresh = true))
    }

    @Test
    fun `a pinned certificate changes only to its recorded successor`() {
        val pin = edition()
        assertEquals(PinnedChange.Same, pin.pinnedChange("org.example.edition", keyA, signing(keyA)))
        assertEquals(PinnedChange.Rotation(keyA, keyB), pin.pinnedChange("org.example.edition", keyA, signing(keyB, history = listOf(keyA, keyB))))
        // Not recorded, not in the lineage, not right after the pinned one, leaked, or several signers: reported.
        assertEquals(PinnedChange.Unexplained(keyA, keyC), pin.pinnedChange("org.example.edition", keyA, signing(keyC, history = listOf(keyA, keyC))))
        assertEquals(PinnedChange.Unexplained(keyA, keyB), edition(withB = false).pinnedChange("org.example.edition", keyA, signing(keyB, history = listOf(keyA, keyB))))
        assertEquals(PinnedChange.Unexplained(keyA, keyB), pin.pinnedChange("org.example.edition", keyA, signing(keyB)))
        assertEquals(PinnedChange.Unexplained(keyC, keyB), pin.pinnedChange("org.example.edition", keyC, signing(keyB, history = listOf(keyC, keyA, keyB))))
        val leakedB = AppSigners.parse(
            "org.example.edition\tEdition\tyes\n",
            "org.example.edition\t$keyA\t1\tdeveloper\tgithub\tno\t2026-11-06\thttps://example.org\t-\n" +
                "org.example.edition\t$keyB\t1\tdeveloper\tgithub\tno\t2026-12-02\thttps://example.org\t$leaked\n",
        )
        assertEquals(PinnedChange.Unexplained(keyA, keyB), leakedB.pinnedChange("org.example.edition", keyA, signing(keyB, history = listOf(keyA, keyB))))
        assertEquals(PinnedChange.Unexplained(keyA, "$keyA $keyB"), pin.pinnedChange("org.example.edition", keyA, AppSigning(listOf(keyA, keyB), emptyList(), debug = false)))
    }

    @Test
    fun `every bundled row carries the compromised column last`() {
        val rows = File("../../data/app-signers/signers.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(rows.isNotEmpty())
        for (row in rows) {
            val columns = row.split('\t')
            assertEquals(row, 9, columns.size)
            assertTrue(row, columns[8] == "-" || Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(columns[8]))
        }
    }

    @Test
    fun `reads the bundled lists`() {
        // Unit tests run in the app module's directory.
        val bundled = AppSigners.parse(File("../../data/app-signers/apps.tsv").readText(), File("../../data/app-signers/signers.tsv").readText())
        assertTrue(bundled.size > 20)
        val proton = "dcc9439ec1a6c6a8d0203f3423ee42bcc8b970628e53cb73a0393f398dd5b853"
        assertEquals(SignatureVerdict.Genuine("Proton VPN", "developer", pastKeyOnly = false), bundled.judge("ch.protonvpn.android", signing(proton), fresh = true))
    }

    @Test
    fun `the bundled lists hold the published certificate as Datapavan's only key`() {
        val bundled = AppSigners.parse(File("../../data/app-signers/apps.tsv").readText(), File("../../data/app-signers/signers.tsv").readText())
        val certificate = File("../../keys/datapavan-release.pem").inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        val own = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
        val datapavan = "org.visadahyu.datapavan"
        assertEquals(SignatureVerdict.Genuine("Datapavan", "developer", pastKeyOnly = false), bundled.judge(datapavan, signing(own), fresh = true))
        assertEquals(SignatureVerdict.Modified("Datapavan", other, debugKey = false), bundled.judge(datapavan, signing(other), fresh = true))
        assertEquals(SignatureVerdict.Modified("Datapavan", other, debugKey = true), bundled.judge(datapavan, signing(other, debug = true), fresh = true))
        assertEquals(SignatureVerdict.Disguised("Datapavan"), bundled.judge("org.example.lookalike", signing(own), fresh = true))
    }
}
