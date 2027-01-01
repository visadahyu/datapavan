package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.Question.Role

class QuestionTest {
    @Test
    fun theDigitsAreCountedAsTheyAreTyped() {
        val question = Question.ask()
        for (some in 0 until Question.DIGITS) assertEquals(Question.Typed.Short(some), Question.typed(question.digits.take(some)))
        assertEquals("spaces are none", Question.Typed.Short(5), Question.typed("1234 5 "))
        assertEquals(Question.Typed.Whole(question), Question.typed(question.grouped))
        val wrong = question.digits.dropLast(1) + (question.digits.last().digitToInt() + 1) % 10
        for (text in listOf(wrong, question.digits + "1", "12a")) assertEquals(text, Question.Typed.Wrong, Question.typed(text))
    }

    /** Reckoned by hand from ISO 7064's rule, not by the code: 1 12345 0123456789012345 leaves 78 with two zeros after it, so 20. */
    private val known = "112345012345678901234520"

    @Test
    fun aQuestionThatWasAskedIsReadBack() {
        repeat(200) {
            val asked = Question.ask()
            assertEquals(Question.DIGITS, asked.digits.length)
            // What this version asks in is what it reads.
            assertEquals(AnswerPacking.FORMAT, asked.format)
            assertEquals(asked, Question.read(asked.digits))
            assertEquals(asked, Question.read(asked.grouped))
        }
        assertEquals("00421", Question.ask(pair = "00421").pair)
        assertNotEquals(Question.ask("00421"), Question.ask("00421"))
    }

    /** A phone with a later version asks in a later format, and this one answers it in its own (decision 4). */
    @Test
    fun aQuestionInALaterFormatIsRead() {
        val body = "9123450123456789012345"
        val question = (0..99).mapNotNull { Question.read(body + it.toString().padStart(2, '0')) }.single()
        assertEquals(9, question.format)
    }

    @Test
    fun theCheckDigitsAreIso7064s() {
        val question = requireNotNull(Question.read(known))
        assertEquals("12345", question.pair)
        assertEquals("1123 4501 2345 6789 0123 4520", question.grouped)
    }

    /** Persian and Arabic keyboards write digits of their own, and people leave spaces where they like. */
    @Test
    fun digitsOfThreeScriptsAreOneQuestion() {
        val written = { zero: Char -> known.map { zero + (it - '0') }.joinToString("") }
        assertEquals(known, Question.read(written('\u06f0'))?.digits)
        assertEquals(known, Question.read(written('\u0660'))?.digits)
        assertEquals(known, Question.read(" 1123-4501 2345\u00a06789\u202f0123 45 20\n")?.digits)
        assertEquals(known, Question.read(written('\u06f0').take(12) + known.drop(12))?.digits)
    }

    /** Digits in a Persian or Arabic text are set apart by signs that nobody sees (decision 9), and come along when they are copied. */
    @Test
    fun signsOfDirectionBesideTheDigitsArePassedOver() {
        for (sign in listOf('\u200e', '\u200f', '\u061c') + ('\u202a'..'\u202e') + ('\u2066'..'\u2069')) {
            assertEquals("%04x".format(sign.code), known, Question.read("$sign${known.take(4)}$sign ${known.drop(4)}$sign")?.digits)
        }
        assertNull(Question.read("\u2066\u2069"))
        // Another sign that nobody sees is none of these.
        assertNull(Question.read("\u200b$known"))
    }

    @Test
    fun everySlipOfOneDigitAndEveryTwoNeighboursChangedAreCaught() {
        for (at in known.indices) {
            for (digit in '0'..'9') {
                if (digit != known[at]) assertNull("$at $digit", Question.read(known.replaceRange(at, at + 1, "$digit")))
            }
            if (at > 0 && known[at] != known[at - 1]) {
                assertNull("$at", Question.read(known.replaceRange(at - 1, at + 1, "${known[at]}${known[at - 1]}")))
            }
        }
    }

    @Test
    fun whatIsNoQuestionIsNone() {
        for (text in listOf("", " ", known.dropLast(1), known + "0", known + known, "x$known", known.replaceRange(4, 5, "x"), "+$known", "\u0967" + known.drop(1))) {
            assertNull(text, Question.read(text))
        }
        // The first digit is a format, and there is no format 0, though its check fits.
        val body = "0123450123456789012345"
        assertNull((0..99).map { body + it.toString().padStart(2, '0') }.firstNotNullOfOrNull(Question::read))
        assertThrows(IllegalArgumentException::class.java) { Question.ask(pair = "123") }
        assertThrows(IllegalArgumentException::class.java) { Question.ask(pair = "1234\u06f5") }
    }

    /** Fixed for good with format 1: another phone, with another version, reckons the same. */
    @Test
    fun eachRoleHasItsOwnChallengeAndItNeverChanges() {
        val question = requireNotNull(Question.read(known))
        val hex = { bytes: ByteArray -> bytes.joinToString("") { "%02x".format(it) } }
        assertEquals("ff1d025cbbdb82956732116a8c4204d06d0f2b0430e9df74a3f784e1a653eaaf", hex(question.challenge(Role.FRESH)))
        assertEquals("e2e80a21536da715311356765f17e7a1b5922577faff21969692a42d2db6cd8c", hex(question.challenge(Role.LASTING)))
        val other = Question.ask(pair = question.pair)
        assertFalse(question.challenge(Role.FRESH).contentEquals(other.challenge(Role.FRESH)))
        assertTrue(question.challenge(Role.FRESH).size <= 128)
    }

    /** What a lasting key signs, to the byte: a phone that has a release signs it so for as long as that key lives. The format is in it, which stands outside the answer's own bytes. */
    @Test
    fun `a lasting key signs the answer for these digits and for this format`() {
        val question = requireNotNull(Question.read(known))
        fun signed(format: Int) = "Datapavan Verifier\u0000answer $format\u0000${question.digits}\u0000inside"
        assertEquals(signed(1), question.signed("inside".toByteArray()).decodeToString())
        assertEquals(signed(2), question.signed("inside".toByteArray(), format = 2).decodeToString())
    }
}
