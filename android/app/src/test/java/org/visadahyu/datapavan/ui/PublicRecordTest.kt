package org.visadahyu.datapavan.ui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.ProofRefusal
import org.visadahyu.datapavan.audit.RecordEdition
import org.visadahyu.datapavan.audit.RecordState
import org.visadahyu.datapavan.audit.ReleaseVersion

/** Each state of the public record has words of its own (ADR 0062, decision 5; ADR 0040, "a sign, never a proof"). */
class PublicRecordTest {
    private val version = ReleaseVersion(0, 3, 1)
    private val confirmed = RecordState.Confirmed(LocalDate.of(2027, 1, 20), 2)
    private val states = listOf(
        RecordState.NotHere, RecordState.Unreadable, RecordState.TestBuild, RecordState.OtherKey, RecordState.FromPlay, RecordState.Parts,
        confirmed, RecordState.OtherBytes(version), RecordState.StrangeVersion, RecordState.TooOld,
        RecordState.NotListed(version, ReleaseVersion(0, 3, 0), ReleaseVersion(0, 4, 0)), RecordState.NoProof(version), RecordState.NoAnswer,
    )

    private fun ltr(text: String) = isolateLtr(text)

    @Test
    fun `this copy's pass is a sign, with both limits under it`() {
        val lines = ownRecordLines(confirmed, RecordEdition.BASIC)
        assertEquals(listOf(R.plurals.record_own_seen, R.string.record_limit, R.string.record_own_limit), lines.map { it.text })
        assertEquals(listOf<Any>(2, ltr("2027-01-20")), lines.first().arguments)
        assertEquals(2, lines.first().count)
        val undated = ownRecordLines(RecordState.Confirmed(null, 3), RecordEdition.BASIC).first()
        assertEquals(RecordLine(R.plurals.record_own_seen_undated, listOf(3), 3), undated)
    }

    @Test
    fun `the other edition and the pack have the limit too`() {
        val other = otherRecordLines(confirmed, RecordEdition.ADVANCED)
        assertEquals(listOf(R.plurals.record_other_seen, R.string.record_limit), other.map { it.text })
        assertEquals(listOf<Any>("Datapavan Advanced", 2, ltr("2027-01-20")), other.first().arguments)
        val pack = packRecordLines(4, confirmed)
        assertEquals(listOf(R.plurals.record_pack_seen, R.string.record_limit), pack.map { it.text })
        assertEquals(listOf(RecordLine(R.string.record_pack_none, listOf(4, ltr("datapavan-data-4.pack.proof")))), packRecordLines(4, null))
        assertEquals(listOf(RecordLine(R.string.record_no_answer)), packRecordLines(4, RecordState.NoAnswer))
    }

    /** Only a copy in the record gets the limit, and each other state one text, which is no other state's. */
    @Test
    fun `each state says its own`() {
        for (lines in listOf(states.map { ownRecordLines(it, RecordEdition.BASIC) }, states.map { otherRecordLines(it, RecordEdition.BASIC) })) {
            val single = lines.filterIndexed { index, _ -> states[index] != confirmed }
            assertTrue(single.all { it.size == 1 })
        }
        // This copy is always here; and a test build of the other edition is signed with another key.
        assertEquals(states.size - 1, states.map { ownRecordLines(it, RecordEdition.BASIC).first().text }.toSet().size)
        assertEquals(states.size - 1, states.map { otherRecordLines(it, RecordEdition.BASIC).first().text }.toSet().size)
    }

    @Test
    fun `the file to fetch is the one the release page has`() {
        val none = RecordState.NoProof(version)
        assertEquals(listOf<Any>(ltr("datapavan-basic-0.3.1.apk.proof")), ownRecordLines(none, RecordEdition.BASIC).single().arguments)
        assertEquals(
            listOf<Any>("Datapavan Advanced", ltr("datapavan-advanced-0.3.1.apk.proof"), ltr("0.3.1")),
            otherRecordLines(none, RecordEdition.ADVANCED).single().arguments,
        )
        val listed = otherRecordLines(states.filterIsInstance<RecordState.NotListed>().single(), RecordEdition.BASIC).single()
        assertEquals(listOf<Any>("Datapavan Basic", ltr("0.3.0"), ltr("0.4.0"), ltr("0.3.1")), listed.arguments)
    }

    @Test
    fun `each refusal says why`() {
        val texts = ProofRefusal.entries.map(::proofRefusalText)
        assertEquals(ProofRefusal.entries.size, texts.toSet().size)
        assertEquals(R.string.record_refused_other_file, proofRefusalText(ProofRefusal.OTHER_FILE))
        assertEquals(R.string.record_refused_ended_key, proofRefusalText(ProofRefusal.ENDED_KEY))
    }

    /** It is kept by its name while another page stands over this one, and says the same after it; a name of another version says nothing, and never "done". */
    @Test
    fun `an outcome kept by its name says what it said`() {
        for (refusal in ProofRefusal.entries) assertEquals(proofRefusalText(refusal), proofOutcomeText(refusal.name))
        assertEquals(R.string.record_import_done, proofOutcomeText(IMPORTED))
        assertTrue(ProofRefusal.entries.none { it.name == IMPORTED })
        assertEquals(null, proofOutcomeText("A_LATER_ONE"))
    }
}
