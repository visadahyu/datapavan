package org.visadahyu.datapavan.ui

import android.os.ParcelFileDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.visadahyu.datapavan.verifier.Asked
import org.visadahyu.datapavan.verifier.CheckResult
import org.visadahyu.datapavan.verifier.Checked
import org.visadahyu.datapavan.verifier.CheckedFlow
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.CheckingFlow
import org.visadahyu.datapavan.verifier.CodesReader
import org.visadahyu.datapavan.verifier.Frame
import org.visadahyu.datapavan.verifier.PictureFailure
import org.visadahyu.datapavan.verifier.PictureRead
import org.visadahyu.datapavan.verifier.Question
import org.visadahyu.datapavan.verifier.Held
import org.visadahyu.datapavan.verifier.PhonesPlace
import org.visadahyu.datapavan.verifier.QuestionReading
import org.visadahyu.datapavan.verifier.RememberedPhone
import org.visadahyu.datapavan.verifier.RememberedPhones
import org.visadahyu.datapavan.verifier.Told
import org.visadahyu.datapavan.verifier.WhyNot
import java.time.LocalDate

/** What outlives a rotation is held here, one page's at a time: another page, the same one begun anew, and the end of the screen each end what was held. */
class SecondPhoneModelTest {
    private val closed = mutableListOf<Question>()

    /** A phone that remembers no other. */
    private object Nothing : PhonesPlace {
        override fun read() = Held.Phones(emptyList())
        override fun write(phones: List<RememberedPhone>) = false
        override fun forget() = true
    }

    private fun checking() = CheckingFlow<ParcelFileDescriptor>(
        { pair -> Asked(Question.ask(pair)) { 0 } }, { question, since -> Asked(question, { 0 }, since) },
        { asked ->
            object : CodesReader<ParcelFileDescriptor> {
                override fun add(picture: ParcelFileDescriptor) = PictureRead.Failed(PictureFailure.NO_CODE)
                override fun frame(frame: Frame) = PictureRead.Failed(PictureFailure.NO_CODE)
                override fun kept() = ByteArray(0)
                override fun keep(kept: ByteArray) = PictureRead.Failed(PictureFailure.NO_CODE)
                override fun told() = Told.NotMade(CheckResult.NotMade(WhyNot.UNREADABLE))
                override fun close() {
                    closed += asked.question
                }
            }
        },
        { null }, Runnable::run, { 0 }, RememberedPhones({ Nothing }, { LocalDate.of(2027, 1, 1) }),
    ).apply { newQuestion() }

    private fun checked() = CheckedFlow<ParcelFileDescriptor>(
        { QuestionReading.Read.Failed(PictureFailure.NO_CODE) }, { throw IllegalStateException("no keystore") }, Runnable::run,
    ).apply { goOn() }

    @Test
    fun `what is begun ends what was held before it, and the typed digits go with it`() {
        val model = SecondPhoneModel()
        val first = model.begin(checking())
        assertSame(first, model.checking)
        val digits = first.state.value.question
        val second = model.begin(checking())
        assertSame(second, model.checking)
        assertEquals("the first one's reader is let go, and its digits are gone", listOf(digits) to Checking(Checking.Step.START), closed to first.state.value)
        val answering = model.begin(checked())
        assertNull(model.checking)
        assertEquals(2 to Checking(Checking.Step.START), closed.size to second.state.value)
        model.typed.value = "1234"
        assertSame(answering, model.checked)
        assertEquals(Checked(Checked.Step.DIGITS), answering.state.value)
        model.begin(checked())
        assertEquals("" to Checked(Checked.Step.BEFORE), model.typed.value to answering.state.value)
    }

    /** The name that somebody types is that phone's: a rotation leaves it, and another phone's page, or the end, does not. */
    @Test
    fun `a name that is typed goes with its phone`() {
        val model = SecondPhoneModel()
        val name = model.nameOf("12345", "Maryam")
        assertEquals("Maryam", name.value)
        name.value = "Mary"
        assertEquals("Mary", model.nameOf("12345", "Maryam").value)
        assertEquals("", model.nameOf("54321", "").value)
        model.nameOf("12345", "Maryam").value = "Reza"
        model.end()
        assertEquals("" to "Maryam", name.value to model.nameOf("12345", "Maryam").value)
    }

    /** Whose leaving gives the camera back: the phone that checks as its check is over, the one that is checked only once its page is closed. */
    @Test
    fun `the camera may go where no check needs it`() {
        val model = SecondPhoneModel()
        assertEquals(listOf(true, true, false), listOf(null, SecondRole.CHECKING, SecondRole.CHECKED).map(model::isOver))
        val asking = model.begin(checking())
        assertEquals("the digits are shown", listOf(true, false, false), listOf(null, SecondRole.CHECKING, SecondRole.CHECKED).map(model::isOver))
        asking.end()
        assertEquals(true, model.isOver(SecondRole.CHECKING))
    }

    /**
     * The line under every result leads to the page on Datapavan's mistakes, which takes the whole screen. Of a later result Android keeps nothing, so beneath that page it waits here (the
     * review of 3b, 2); and it goes with the check's own page, and where the way back to it is gone.
     */
    @Test
    fun `a check waits beneath the page on mistakes, and nowhere else`() {
        val model = SecondPhoneModel()
        val flow = model.begin(checking())
        val seen = flow.state.value
        model.left(flow, isCovered = true)
        assertSame("the same one, as it was", flow, model.checking)
        assertEquals(seen to 0, flow.state.value to closed.size)
        // Left by its own way out, or by whatever else takes the page away.
        model.left(flow, isCovered = false)
        assertNull(model.checking)
        assertEquals(Checking(Checking.Step.START) to 1, flow.state.value to closed.size)
        // A page that was left does not take the next one's check with it.
        val next = model.begin(checking())
        model.left(flow, isCovered = false)
        assertSame(next, model.checking)
        model.left(next, isCovered = true)
        model.end()
        assertNull("its way back is gone", model.checking)
        assertEquals(Checking(Checking.Step.START), next.state.value)
    }

    @Test
    fun `nothing outlives the screen`() {
        for (end in listOf(SecondPhoneModel::end, SecondPhoneModel::onCleared)) {
            closed.clear()
            val model = SecondPhoneModel()
            val asking = model.begin(checking())
            end(model)
            assertNull(model.checking)
            assertEquals(1 to Checking(Checking.Step.START), closed.size to asking.state.value)
            val answering = model.begin(checked())
            model.typed.value = "1234"
            end(model)
            assertNull(model.checked)
            assertEquals("" to Checked(Checked.Step.BEFORE), model.typed.value to answering.state.value)
        }
    }
}
