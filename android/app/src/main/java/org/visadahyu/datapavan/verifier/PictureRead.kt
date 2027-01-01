package org.visadahyu.datapavan.verifier

/** What became of one picture, or of one frame of the live camera, that was handed to the reader of another phone's codes. */
sealed interface PictureRead {
    /** A code was found. [read] says what it is to the answer, of whose [count] codes [have] are there now. */
    data class Code(val read: AnswerCodes.Read, val have: Int, val count: Int) : PictureRead {
        /** Whether nothing is missing. */
        val isWhole: Boolean get() = count > 0 && have == count
    }

    data class Failed(val why: PictureFailure) : PictureRead

    companion object {
        /** As it crosses the binder: numbers alone. */
        internal fun encode(read: PictureRead): IntArray = when (read) {
            is Code -> intArrayOf(0, read.read.ordinal, read.have, read.count)
            is Failed -> intArrayOf(1, read.why.ordinal)
        }

        /** What the app reads of the reader's numbers, held to their bounds again: a process that a picture subverted may send anything. */
        internal fun decode(numbers: IntArray?): PictureRead {
            val stopped = Failed(PictureFailure.STOPPED)
            return when {
                numbers == null -> stopped
                numbers.size == 4 && numbers[0] == 0 -> {
                    val read = AnswerCodes.Read.entries.getOrNull(numbers[1])
                    val (have, count) = numbers[2] to numbers[3]
                    if (read != null && count in 0..AnswerCodes.MOST && have in 0..count) Code(read, have, count) else stopped
                }
                numbers.size == 2 && numbers[0] == 1 -> PictureFailure.entries.getOrNull(numbers[1])?.let(::Failed) ?: stopped
                else -> stopped
            }
        }
    }
}

/** Why no code came out of a picture. */
enum class PictureFailure {
    /** Not a picture that Android can read, or one that could not be opened. */
    NOT_A_PICTURE,

    /** Larger than the bounds: in the file's length, a side, or the pixels left once it is brought down. */
    TOO_LARGE,

    /** No QR code found, or one that does not read. */
    NO_CODE,

    /** A QR code, and not one of ours: for a question, one without its digits. */
    NOT_OURS,

    /** In a frame of the live camera alone, as the next: a QR code, so small in it that it does not read. */
    TOO_SMALL,

    /** A QR code, large enough, that does not read: the phone moves, or the picture is not sharp yet. */
    NOT_STEADY,

    /** Reading took longer than its time. */
    TOO_SLOW,

    /** The reader's process stopped or did not answer. */
    STOPPED,
    ;

    /** Whether the reader's process ended with this picture, and with it the codes that were read before: they are to be read again. */
    val losesCodes: Boolean get() = this == TOO_SLOW || this == STOPPED
}
