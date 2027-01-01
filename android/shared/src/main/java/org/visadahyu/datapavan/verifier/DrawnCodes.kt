package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.qr.QrModules

/** The codes that the two phones show each other (ADR 0071, decisions 2 and 3), to be drawn and turned over on the screen. */
object DrawnCodes {
    /** How dense an answer's codes are, all of one size: [room] bytes in a code of [version]. */
    enum class Size(internal val room: Int, internal val version: Int) {
        MEDIUM(AnswerCodes.MEDIUM, 20),

        /** For a dim or cracked screen: "larger codes, more of them". */
        LARGE(AnswerCodes.LARGE, 15),
        ;

        /** How many modules a side the codes of this size have. */
        val side: Int get() = 17 + 4 * version
    }

    /** How many modules a side the question's code has: 24 digits always fit into the smallest there is. */
    const val QUESTION_SIDE = 21

    /** The question's digits, as they stand on the screen beside it. */
    fun of(question: Question): QrModules = QrModules.text(question.digits)

    /**
     * An answer's codes in their order, or null where it does not fit into [AnswerCodes.MOST] of this [size]: the screen offers the
     * larger codes only where there are some.
     */
    fun of(answer: ByteArray, size: Size): List<QrModules>? =
        AnswerCodes.part(answer, size.room)?.map { requireNotNull(QrModules.bytes(it, size.version)) }
}
