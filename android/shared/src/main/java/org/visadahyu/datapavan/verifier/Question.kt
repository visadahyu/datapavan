package org.visadahyu.datapavan.verifier

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The question that one phone puts to another before it checks it (ADR 0071, decision 2): 24 digits, shown in six groups of
 * four and as a QR code of the same digits, so that whoever has no camera at hand types them.
 *
 * | Digits | Hold |
 * |---|---|
 * | 1 | the highest format that the verifying phone knows ([format], decision 4) |
 * | 5 | the pair of phones ([pair]), by which the checked phone finds the key it made for this one, if it made any |
 * | 16 | random, used once |
 * | 2 | a check (ISO 7064, MOD 97-10), which catches every slip of one digit and every two neighbours changed |
 *
 * The digits are no secret: they stand on a screen. What they give is that an answer made before they were shown does
 * not fit, since the checked phone's hardware signs [challenge].
 */
class Question private constructor(
    /** The 24 digits, 0 to 9 of ASCII. */
    val digits: String,
) {
    val format: Int get() = digits[0] - '0'
    val pair: String get() = digits.substring(1, 1 + PAIR)

    /** As it stands on the screen: six groups of four. */
    val grouped: String get() = digits.chunked(4).joinToString(" ")

    /** What a key is made for: a lasting key's statement can never pass for a fresh one's, nor the other way round. */
    enum class Role(internal val label: String) { FRESH("fresh"), LASTING("lasting") }

    /** What the checked phone's keystore is given as the challenge of the key of [role], and the verifying phone expects. */
    fun challenge(role: Role): ByteArray = MessageDigest.getInstance("SHA-256").digest(labelled(role.label))

    /**
     * What a lasting key that signs puts its name to (ADR 0071, decision 5): the whole [answer], for this question alone, as an answer in [format]. The label keeps it from passing
     * for anything else that such a key might ever sign. The format stands outside the answer's own bytes ([AnswerPacking]), and the digits name only the highest that the asking phone
     * knows: without it, bytes that were signed in one format could be read in another.
     */
    fun signed(answer: ByteArray, format: Int = AnswerPacking.FORMAT): ByteArray = labelled("answer $format") + 0 + answer

    private fun labelled(label: String) = "Datapavan Verifier\u0000$label\u0000$digits".toByteArray(Charsets.US_ASCII)

    override fun equals(other: Any?) = other is Question && other.digits == digits
    override fun hashCode() = digits.hashCode()

    /** How far somebody has come who types the digits. */
    sealed interface Typed {
        data class Short(val digits: Int) : Typed

        /** Too many, a sign that is none, or 24 that do not fit together: one is wrong, and nobody can tell which. */
        data object Wrong : Typed
        data class Whole(val question: Question) : Typed
    }

    companion object {
        const val DIGITS = 24
        const val PAIR = 5
        private const val RANDOM = 16

        /**
         * A new question for the pair [pair], or for a new one where there is none. Its format is the one that this version reads:
         * asking in a later one would promise what it cannot keep.
         */
        fun ask(pair: String? = null, random: SecureRandom = SecureRandom()): Question {
            require(pair == null || isPair(pair)) { "a pair of five digits" }
            val body = "${AnswerPacking.FORMAT}" + (pair ?: some(PAIR, random)) + some(RANDOM, random)
            return Question(body + check(body))
        }

        /** Whether [text] is the five digits of a pair, as they stand in a question, in an alias and in what is remembered. */
        fun isPair(text: String): Boolean = text.length == PAIR && text.all { it in '0'..'9' }

        /**
         * The question in [text], typed or read from a code, or null where it is none. Spaces and hyphens may stand anywhere,
         * and the digits may be Latin, Persian or Arabic ones, since each keyboard has its own. So may the signs that set a text's
         * direction, which nobody sees and which come along where digits are copied from a Persian or Arabic sentence.
         */
        fun read(text: String): Question? = (typed(text) as? Typed.Whole)?.question

        /** The same of a [text] that is still being typed. */
        fun typed(text: String): Typed {
            val digits = StringBuilder(DIGITS)
            for (sign in text) {
                val digit = when (sign) {
                    in '0'..'9' -> sign - '0'
                    in '\u06f0'..'\u06f9' -> sign - '\u06f0'
                    in '\u0660'..'\u0669' -> sign - '\u0660'
                    ' ', '-', '\u00a0', '\u202f', '\n', '\t' -> continue
                    '\u200e', '\u200f', '\u061c', in '\u202a'..'\u202e', in '\u2066'..'\u2069' -> continue
                    else -> return Typed.Wrong
                }
                if (digits.length == DIGITS) return Typed.Wrong
                digits.append('0' + digit)
            }
            return when {
                digits.length < DIGITS -> Typed.Short(digits.length)
                digits[0] == '0' || remainder(digits) != 1 -> Typed.Wrong
                else -> Typed.Whole(Question(digits.toString()))
            }
        }

        private fun some(count: Int, random: SecureRandom) = buildString { repeat(count) { append('0' + random.nextInt(10)) } }

        /** ISO 7064, MOD 97-10: the two digits after which the whole number leaves 1 when it is divided by 97. */
        private fun check(body: String): String = (98 - remainder("${body}00")).toString().padStart(2, '0')

        private fun remainder(digits: CharSequence): Int = digits.fold(0) { left, digit -> (left * 10 + (digit - '0')) % 97 }
    }
}
