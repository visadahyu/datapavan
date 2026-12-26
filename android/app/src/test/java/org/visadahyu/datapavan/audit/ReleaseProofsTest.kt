package org.visadahyu.datapavan.audit

import java.time.LocalDate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.datapack.RecordPolicy

/** What the audit reads of the isolated reader's numbers, and what it says of a copy (ADR 0062, decision 5). */
class ReleaseProofsTest {
    private val time = 1_798_000_100L
    private val day = LocalDate.of(2026, 12, 23)
    private val seen = ProofCheck.Seen(key = 0, time = time, witnesses = 2)

    private fun decode(vararg numbers: Long, files: Int = 2, keys: Int = 3, policies: Int = 1) =
        ProofAnswer.decode(numbers, files, keys, policies)

    /** The numbers of core/engine's own tests (transparency/tests.rs, `an_answer_about_...`). */
    @Test
    fun `the engine's numbers are read as it writes them`() {
        assertEquals(ProofAnswer.One(1, ProofCheck.Seen(2, time, 2)), decode(0, 1, 0, 2, 0, time, 2))
        assertEquals(ProofAnswer.One(1, ProofCheck.Seen(2, null, 2)), decode(0, 1, 0, 2, 0, -1, 2))
        assertEquals(ProofAnswer.One(null, ProofCheck.Refused(ProofRefusal.OTHER_FILE)), decode(0, -1, 4, -1, -1, -1, -1))
        assertEquals(ProofAnswer.One(null, ProofCheck.Refused(ProofRefusal.ENDED_POLICY)), decode(0, -1, 8, -1, -1, -1, -1))
        assertEquals(ProofAnswer.One(null, ProofCheck.Refused(ProofRefusal.DAMAGED)), decode(1, 1))
        assertEquals(ProofAnswer.One(null, ProofCheck.Refused(ProofRefusal.NEWER_FORM)), decode(1, 2))
        val releases = longArrayOf(0, 3, 0, 0, 10, 0, -1, -1, -1, -1, -1, -1)
        val answer = longArrayOf(1, 0, 101, -1, -1, -1, -1, 100, -1, -1, -1, -1) + releases
        val range = ReleaseVersion(0, 3, 0)..ReleaseVersion(0, 10, 0)
        assertEquals(
            ProofAnswer.Listed(listOf(ProofCheck.OtherBytes, ProofCheck.NotListed), mapOf(RecordEdition.BASIC to range)),
            ProofAnswer.decode(answer, 2, 3, 1),
        )
    }

    /** A reader that a crafted file subverted may send any numbers: none that make no sense are taken. */
    @Test
    fun `numbers out of their range are no answer`() {
        assertNull(ProofAnswer.decode(null, 2, 3, 1))
        val wrong = mapOf(
            "nothing" to longArrayOf(),
            "another kind" to longArrayOf(2, 1, 0, 2, 0, time, 2),
            "a number too few" to longArrayOf(0, 1, 0, 2, 0, time),
            "a number too many" to longArrayOf(0, 1, 0, 2, 0, time, 2, 0),
            "a file not asked about" to longArrayOf(0, 2, 0, 2, 0, time, 2),
            "no file" to longArrayOf(0, -1, 0, 2, 0, time, 2),
            "a key not pinned" to longArrayOf(0, 1, 0, 3, 0, time, 2),
            "a policy not held" to longArrayOf(0, 1, 0, 2, 1, time, 2),
            "one witness" to longArrayOf(0, 1, 0, 2, 0, time, 1),
            "too many witnesses" to longArrayOf(0, 1, 0, 2, 0, time, 33),
            "a time before 2026" to longArrayOf(0, 1, 0, 2, 0, 1_767_225_599, 2),
            "a time after 2099" to longArrayOf(0, 1, 0, 2, 0, 4_102_444_800, 2),
            "an unknown reason" to longArrayOf(0, -1, 9, -1, -1, -1, -1),
            "a reason of the app's own" to longArrayOf(0, -1, -1, -1, -1, -1, -1),
            "a proof that is not on a list" to longArrayOf(0, -1, 100, -1, -1, -1, -1),
            "a list cut short" to longArrayOf(1, 0, 100, -1, -1, -1, -1),
            "a list with half a version" to longArrayOf(1, 0, 100, -1, -1, -1, -1, 100, -1, -1, -1, -1, 0, 3, -1, 0, 3, 0, -1, -1, -1, -1, -1, -1),
            "a list whose newest is older" to longArrayOf(1, 0, 100, -1, -1, -1, -1, 100, -1, -1, -1, -1, 0, 4, 0, 0, 3, 0, -1, -1, -1, -1, -1, -1),
        )
        for ((what, numbers) in wrong) assertNull(what, ProofAnswer.decode(numbers, 2, 3, 1))
    }

    private fun file(version: String? = "0.3.1", parts: Boolean = false) = InstalledFile.Read("a".repeat(64), parts, version)

    private fun copy(file: InstalledFile.Read? = file(), signer: RecordSigner = RecordSigner.PROJECT, play: Boolean = false) =
        InstalledCopy(RecordEdition.ADVANCED, signer, play, file)

    private val versions = ReleaseVersion(0, 3, 0)..ReleaseVersion(0, 10, 0)

    private fun state(
        copy: InstalledCopy?, proofs: List<ProofCheck> = emptyList(), listed: ProofCheck? = null,
        releases: ClosedRange<ReleaseVersion>? = versions,
    ) = recordState(copy, proofs, listed, releases, testBuildsCount = false)

    /**
     * What makes a copy's bytes say nothing comes before any proof, the parts above all: whoever holds a leaked key can
     * add one to a copy whose main file is the published one, byte for byte (the audit's C1).
     */
    @Test
    fun `no proof confirms a copy that is not whole, not the project's or not read`() {
        val proof = listOf(seen)
        assertEquals(RecordState.Confirmed(day, 2), state(copy(), proof, seen))
        assertEquals(RecordState.NotHere, state(null, proof, seen))
        assertEquals(RecordState.Unreadable, state(copy(file = null), proof, seen))
        assertEquals(RecordState.Unreadable, state(copy(signer = RecordSigner.UNREAD), proof, seen))
        assertEquals(RecordState.TestBuild, state(copy(signer = RecordSigner.TEST), proof, seen))
        assertEquals(RecordState.OtherKey, state(copy(signer = RecordSigner.OTHER), proof, seen))
        assertEquals(RecordState.FromPlay, state(copy(play = true), proof, seen))
        assertEquals(RecordState.Parts, state(copy(file(parts = true)), proof, seen))
        // Another key first, whatever else is true: then nothing of the copy is the project's.
        assertEquals(RecordState.OtherKey, state(copy(file(parts = true), RecordSigner.OTHER, play = true), proof, seen))
        // Only a debug build looks a test build up, against the made-up log.
        assertEquals(RecordState.Confirmed(day, 2), recordState(copy(signer = RecordSigner.TEST), proof, null, null, testBuildsCount = true))
        assertEquals(RecordState.OtherKey, recordState(copy(signer = RecordSigner.OTHER), proof, null, null, testBuildsCount = true))
    }

    @Test
    fun `a proof kept or on the list confirms, by its earliest day`() {
        val later = seen.copy(time = time + 5 * 86_400, witnesses = 3)
        assertEquals(RecordState.Confirmed(day, 2), state(copy(), listOf(later), seen))
        assertEquals(RecordState.Confirmed(day, 2), state(copy(), listOf(seen, later)))
        assertEquals(RecordState.Confirmed(day, 2), state(copy(), listOf(seen.copy(time = null), seen)))
        assertEquals(RecordState.Confirmed(null, 2), state(copy(), listOf(seen.copy(time = null))))
        // The bytes decide, whatever the version's name is.
        assertEquals(RecordState.Confirmed(day, 2), state(copy(file("beta")), listOf(seen)))
    }

    /** Only the list in the signed data in use can say that a copy is not the project's; a proof that fails never does. */
    @Test
    fun `what is not confirmed`() {
        val version = ReleaseVersion(0, 3, 1)
        assertEquals(RecordState.OtherBytes(version), state(copy(), listed = ProofCheck.OtherBytes))
        assertEquals(RecordState.NotListed(version, ReleaseVersion(0, 3, 0), ReleaseVersion(0, 10, 0)), state(copy(), listed = ProofCheck.NotListed))
        assertEquals(RecordState.NoProof(version), state(copy(), listOf(ProofCheck.Refused(ProofRefusal.BROKEN), ProofCheck.OtherBytes)))
        // A record that is damaged itself, a list with none of this edition, and no list.
        assertEquals(RecordState.NoProof(version), state(copy(), listed = ProofCheck.Refused(ProofRefusal.UNKNOWN_RECORD)))
        assertEquals(RecordState.NoProof(version), state(copy(), listed = ProofCheck.NotListed, releases = null))
        assertEquals(RecordState.NoProof(version), state(copy()))
        // No answer about a proof or the list: "none has come" is not said, and what is known without them still is.
        val silent = { copy: InstalledCopy, proofs: List<ProofCheck>, listed: ProofCheck? -> recordState(copy, proofs, listed, versions, isWhole = false, testBuildsCount = false) }
        assertEquals(RecordState.NoAnswer, silent(copy(), emptyList(), null))
        assertEquals(RecordState.Confirmed(day, 2), silent(copy(), listOf(seen), null))
        assertEquals(RecordState.OtherBytes(version), silent(copy(), emptyList(), ProofCheck.OtherBytes))
        assertEquals(RecordState.TooOld, silent(copy(file("0.2.2")), emptyList(), null))
        // Newer than the list, as each new version is at first; within it, compared as numbers.
        assertEquals(RecordState.NoProof(ReleaseVersion(0, 10, 1)), state(copy(file("0.10.1")), listed = ProofCheck.NotListed))
        val ninth = ReleaseVersion(0, 9, 7)
        assertEquals(RecordState.NotListed(ninth, versions.start, versions.endInclusive), state(copy(file("0.9.7")), listed = ProofCheck.NotListed))
        assertEquals(RecordState.TooOld, state(copy(file("0.2.2")), listed = ProofCheck.NotListed))
        for (name in listOf(null, "", "0.3", "0.3.0-1", "0.03.0", "1.2.3.4", "3000000000.0.0", "0.3.1 is safe")) {
            assertEquals("$name", RecordState.StrangeVersion, state(copy(file(name)), listed = ProofCheck.NotListed))
        }
    }

    @Test
    fun `a key that is no longer used counts for the files it still stands for`() {
        val good = "b".repeat(64)
        val keys = listOf(SubmitKey("c".repeat(64)), SubmitKey("d".repeat(64), stillGoodFor = setOf(good)))
        assertEquals(seen, held(seen, "a".repeat(64), keys))
        assertEquals(seen.copy(key = 1), held(seen.copy(key = 1), good, keys))
        assertEquals(ProofCheck.Refused(ProofRefusal.ENDED_KEY), held(seen.copy(key = 1), "a".repeat(64), keys))
        assertEquals(ProofCheck.NotListed, held(ProofCheck.NotListed, good, keys))
    }

    @Test
    fun `why a file that was picked shows nothing`() {
        val asked = listOf(AskedFile("a".repeat(64), "one"), AskedFile("b".repeat(64), "two"))
        val keys = listOf(SubmitKey("c".repeat(64)), SubmitKey("d".repeat(64), stillGoodFor = setOf("b".repeat(64))))
        fun refusal(answer: ProofAnswer?) = importRefusal(answer, asked, keys)
        fun listed(vararg checks: ProofCheck) = refusal(ProofAnswer.Listed(checks.toList(), emptyMap()))
        assertNull(refusal(ProofAnswer.One(0, seen)))
        assertEquals(ProofRefusal.ENDED_KEY, refusal(ProofAnswer.One(0, seen.copy(key = 1))))
        assertNull(refusal(ProofAnswer.One(1, seen.copy(key = 1))))
        assertEquals(ProofRefusal.BROKEN, refusal(ProofAnswer.One(null, ProofCheck.Refused(ProofRefusal.BROKEN))))
        assertEquals(ProofRefusal.UNREADABLE, refusal(null))
        assertNull(listed(ProofCheck.OtherBytes, seen))
        assertNull(listed(ProofCheck.Refused(ProofRefusal.BROKEN), seen))
        assertEquals(ProofRefusal.BROKEN, listed(ProofCheck.NotListed, ProofCheck.Refused(ProofRefusal.BROKEN)))
        // Its names are signed by nobody, so other bytes under one are only another file, and never a warning.
        assertEquals(ProofRefusal.OTHER_FILE, listed(ProofCheck.OtherBytes, ProofCheck.NotListed))
    }

    @Test
    fun `a question crosses as bytes and rows`() {
        val policies = listOf(RecordPolicy("new", "ab".toByteArray(), null), RecordPolicy("old", "cde".toByteArray(), LocalDate.of(2026, 12, 31)))
        val question = RecordQuestion(listOf(AskedFile("0aff" + "0".repeat(60), "one"), AskedFile("1".repeat(64), "two")), listOf(SubmitKey("80" + "0".repeat(62))), policies)
        assertEquals(64, question.files.size)
        assertArrayEquals(byteArrayOf(0x0a, -1, 0), question.files.copyOf(3))
        assertEquals("one\ntwo", question.names)
        assertEquals(-128, question.keys.first().toInt())
        assertEquals("abcde", String(question.policies))
        assertEquals("new 2 -\nold 3 1798761599", question.table)
    }

    @Test
    fun `who signed a copy, as the record's words need it`() {
        val genuine = SignatureVerdict.Genuine("Datapavan", "developer", pastKeyOnly = false)
        assertEquals(RecordSigner.PROJECT, RecordReader.signerOf(genuine, debug = false))
        // Just the case the record is for: the key leaked, and the signature no longer tells a copy from the published one.
        assertEquals(RecordSigner.PROJECT, RecordReader.signerOf(SignatureVerdict.Compromised("Datapavan", "f", "2027-01-01"), debug = false))
        assertEquals(RecordSigner.OTHER, RecordReader.signerOf(SignatureVerdict.Modified("Datapavan", "f", debugKey = false), debug = false))
        assertEquals(RecordSigner.OTHER, RecordReader.signerOf(SignatureVerdict.UnknownKey("Datapavan", "f"), debug = false))
        assertEquals(RecordSigner.UNREAD, RecordReader.signerOf(null, debug = false))
        assertEquals(RecordSigner.TEST, RecordReader.signerOf(SignatureVerdict.Modified("Datapavan", "f", debugKey = true), debug = true))
    }

    @Test
    fun `a proof is kept until no file on the phone needs it, and each was read`() {
        assertEquals(false, isOutlived(holds = true, listOf(copy())))
        assertEquals(true, isOutlived(holds = false, listOf(copy(), copy())))
        // In the middle of an update the other edition may not be read: its proof waits.
        assertEquals(false, isOutlived(holds = false, listOf(copy(), copy(file = null))))
    }

    /** By the file as just read: an edition that came, or took a fake one's place, since the audit ran is judged as it is now. */
    @Test
    fun `an edition is judged by the signature read with its file`() {
        val advanced = RecordEdition.ADVANCED.packageName
        val signers = AppSigners(listOf(advanced, RecordReader.PLAY).map { name ->
            KnownApp(name, name, closed = true, listOf(SignerRecord("b".repeat(64), 1, "developer", debug = false)))
        })
        fun signed(key: String, debug: Boolean = false) = file().copy(signing = AppSigning(listOf(key.repeat(64)), listOf(key.repeat(64)), debug))
        fun installed(file: InstalledFile.Read?, name: String = advanced) = RecordReader.installedCopy(name, file, signers, fresh = true)
        assertEquals(InstalledCopy(RecordEdition.ADVANCED, RecordSigner.PROJECT, play = false, signed("b")), installed(signed("b")))
        assertEquals(RecordState.Confirmed(day, 2), state(installed(signed("b")), listOf(seen)))
        assertEquals(RecordState.OtherKey, state(installed(signed("c")), listOf(seen)))
        assertEquals(RecordSigner.TEST, installed(signed("c", debug = true)).signer)
        assertEquals(RecordState.Unreadable, state(installed(null), listOf(seen)))
        assertEquals(RecordState.Unreadable, state(installed(file()), listOf(seen)))
        assertEquals(InstalledCopy(RecordEdition.BASIC, RecordSigner.PROJECT, play = true, signed("b")), installed(signed("b"), RecordReader.PLAY))
    }

    /** A pack's first line is signed by nobody: a changed one changes the file's hash and nothing in the pack. */
    @Test
    fun `a pack is asked about as stored and as signify wrote it`() {
        val written = "untrusted comment: verify with datapavan-data-1.pub\nRWS\npayload\nof two lines".toByteArray()
        val changed = "untrusted comment: hello\nRWS\npayload\nof two lines".toByteArray()
        val one = RecordReader.packFiles(written, 4)
        assertEquals(listOf(AskedFile(InstalledFile.sha256(written.inputStream()), "datapavan-data-4.pack")), one)
        assertEquals(listOf(InstalledFile.sha256(changed.inputStream()), one.single().sha256), RecordReader.packFiles(changed, 4).map { it.sha256 })
    }
}
