package org.visadahyu.datapavan.verifier

/** An edition of Datapavan that can answer, by its [number] in the format of an answer (`core/engine`, `answer.rs`) and its package. */
enum class AnswerEdition(val number: Int, val packageName: String) {
    BASIC(1, "org.visadahyu.datapavan"),

    /** Basic from Google Play, which has a package and keys of its own. */
    PLAY(2, "org.visadahyu.datapavan.lite"),
    ADVANCED(3, "org.visadahyu.datapavan.advanced"),
    ;

    companion object {
        /** The edition of the app whose package is [name]: a lab's build has its edition's with a name of its own behind it. */
        fun of(name: String): AnswerEdition = entries.filter { name == it.packageName || name.startsWith("${it.packageName}.") }.maxBy { it.packageName.length }
    }
}

/**
 * The inside of an answer "for now only" (ADR 0071, decision 3), in format 1: which edition gave it, and the certificates of
 * the key that it made for the question, leaf first and without the root. `core/engine`'s `answer.rs` holds the layout and
 * reads it, since it comes from a stranger's phone; the phone that answers writes it here.
 */
class AnswerInside(val edition: AnswerEdition, val certificates: List<ByteArray>) {
    /** What the engine says of the bytes of an answer. */
    sealed interface Read {
        class Whole(val inside: AnswerInside) : Read

        /** An answer of a phone that wants to be recognised, which the format names and this version does not read yet. */
        data object KindToCome : Read

        /** Anything else that is not the layout. */
        data object Refused : Read
    }

    companion object {
        private const val FOR_NOW_ONLY = 1

        /** `answer.rs`'s bounds, each with its reason there. */
        const val LONGEST = 8 * 1024
        const val MOST_CERTIFICATES = 4
        const val LONGEST_CERTIFICATE = 4 * 1024

        /** `answer.rs`'s `Error::KindToCome`. */
        private const val KIND_TO_COME = 3

        /** The inside of an answer "for now only", or null where [certificates] do not fit into the format. */
        fun write(edition: AnswerEdition, certificates: List<ByteArray>): ByteArray? {
            if (certificates.size !in 1..MOST_CERTIFICATES || certificates.any { it.size !in 1..LONGEST_CERTIFICATE }) return null
            val head = byteArrayOf(FOR_NOW_ONLY.toByte(), edition.number.toByte(), certificates.size.toByte())
            val lengths = certificates.flatMap { listOf((it.size shr 8).toByte(), it.size.toByte()) }.toByteArray()
            return certificates.fold(head + lengths, ByteArray::plus).takeIf { it.size <= LONGEST }
        }

        /**
         * What [numbers] say of [inside]: the engine's answer for it (`answer::layout`), either an error's code alone, or the
         * kind, the edition, and where each certificate starts and ends.
         */
        fun read(inside: ByteArray, numbers: IntArray): Read {
            if (numbers.contentEquals(intArrayOf(KIND_TO_COME))) return Read.KindToCome
            if (numbers.size < 4 || numbers.size % 2 != 0 || numbers[0] != FOR_NOW_ONLY) return Read.Refused
            val edition = AnswerEdition.entries.firstOrNull { it.number == numbers[1] } ?: return Read.Refused
            val certificates = numbers.drop(2).chunked(2).map { (start, end) ->
                if (start !in 0..end || end > inside.size) return Read.Refused
                inside.copyOfRange(start, end)
            }
            return Read.Whole(AnswerInside(edition, certificates))
        }
    }
}
