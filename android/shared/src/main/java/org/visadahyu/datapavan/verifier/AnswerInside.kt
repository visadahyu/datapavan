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

/** How a lasting key vouches for the fresh one of an answer (ADR 0071, decision 5), by its [number] in the format. */
enum class Way(val number: Int) {
    /** It signs the hardware's statement about the fresh key, and can sign nothing else: an attest key, of Android 12 and later. */
    ATTESTS(1),

    /** It signs the whole answer, whose fresh key has certificates of its own. */
    SIGNS(2),
}

/**
 * The inside of an answer (ADR 0071, decision 3), in format 1: which edition gave it, the [certificates] of the key that it made for the question, leaf
 * first and without the root, and the [tie] to a lasting key, which an answer "for now only" has not. `core/engine`'s `answer.rs` holds the layout and
 * reads it, since it comes from a stranger's phone; the phone that answers writes it here.
 */
class AnswerInside(val edition: AnswerEdition, val certificates: List<ByteArray>, val tie: Tie? = null) {
    /** What an answer shows of a lasting key. */
    class Tie(
        val way: Way,
        /** The lasting key's certificates, leaf first and without the root, in a first answer; null in a later one, which the other phone holds against the key that it remembers. */
        val lasting: List<ByteArray>?,
        /** All of the answer that stands before the [signature]. */
        val signed: ByteArray,
        /** The lasting key's, over [signed], the question and the answer's format ([Question.signed]), where it [Way.SIGNS]; else null. */
        val signature: ByteArray?,
    )

    /** What the engine says of the bytes of an answer. */
    sealed interface Read {
        class Whole(val inside: AnswerInside) : Read

        /** Anything else that is not the layout. */
        data object Refused : Read
    }

    companion object {
        private const val FOR_NOW_ONLY = 1
        private const val FIRST = 2
        private const val LATER = 3

        /** `answer.rs`'s bounds, each with its reason there. */
        const val LONGEST = 8 * 1024
        const val MOST_CERTIFICATES = 4
        const val LONGEST_CERTIFICATE = 4 * 1024
        const val LONGEST_SIGNATURE = 72

        /** The inside of an answer "for now only", or null where [certificates] do not fit into the format. */
        fun write(edition: AnswerEdition, certificates: List<ByteArray>): ByteArray? {
            if (certificates.size !in 1..MOST_CERTIFICATES) return null
            return write(byteArrayOf(FOR_NOW_ONLY.toByte(), edition.number.toByte(), certificates.size.toByte()), certificates)?.takeIf { it.size <= LONGEST }
        }

        /**
         * The inside of an answer whose [fresh] key a lasting one vouches for in its [way]: a first answer with the [lasting] key's certificates, a later one
         * where they are null. Null too where they do not fit into the format. [sign] is asked for the lasting key's signature where it [Way.SIGNS] alone.
         */
        fun write(edition: AnswerEdition, way: Way, fresh: List<ByteArray>, lasting: List<ByteArray>?, sign: (ByteArray) -> ByteArray): ByteArray? {
            if (fresh.size !in 1..(if (way == Way.ATTESTS) 1 else MOST_CERTIFICATES) || lasting != null && lasting.size !in 1..MOST_CERTIFICATES) return null
            val head = listOfNotNull(if (lasting != null) FIRST else LATER, edition.number, way.number, fresh.size, lasting?.size)
            val signed = write(head.map(Int::toByte).toByteArray(), fresh + lasting.orEmpty()) ?: return null
            val signature = if (way == Way.SIGNS) sign(signed).also { if (it.size !in 1..LONGEST_SIGNATURE) return null } else ByteArray(0)
            return (signed + signature).takeIf { it.size <= LONGEST }
        }

        private fun write(head: ByteArray, certificates: List<ByteArray>): ByteArray? {
            if (certificates.any { it.size !in 1..LONGEST_CERTIFICATE }) return null
            val lengths = certificates.flatMap { listOf((it.size shr 8).toByte(), it.size.toByte()) }.toByteArray()
            return certificates.fold(head + lengths, ByteArray::plus)
        }

        /**
         * What [numbers] say of [inside]: the engine's answer for it (`answer::layout`), either an error's code alone, or the
         * kind, the edition, with a lasting key its way and how many certificates are the fresh key's, and where each certificate starts and ends.
         */
        fun read(inside: ByteArray, numbers: IntArray): Read {
            val isTied = numbers.isNotEmpty() && numbers[0] in FIRST..LATER
            val head = if (isTied) 4 else 2
            if (numbers.size < head + 2 || numbers.size % 2 != 0 || !isTied && numbers[0] != FOR_NOW_ONLY) return Read.Refused
            val edition = AnswerEdition.entries.firstOrNull { it.number == numbers[1] } ?: return Read.Refused
            val certificates = numbers.drop(head).chunked(2).map { (start, end) ->
                if (start !in 0..end || end > inside.size) return Read.Refused
                inside.copyOfRange(start, end)
            }
            if (!isTied) return Read.Whole(AnswerInside(edition, certificates))
            val way = Way.entries.firstOrNull { it.number == numbers[2] } ?: return Read.Refused
            val fresh = numbers[3]
            // A first answer has certificates of both keys, a later one of the fresh key alone.
            if (fresh !in 1..certificates.size || (fresh < certificates.size) != (numbers[0] == FIRST)) return Read.Refused
            val end = numbers.last()
            if ((way == Way.SIGNS) != (end < inside.size)) return Read.Refused
            val tie = Tie(
                way, certificates.drop(fresh).takeIf { numbers[0] == FIRST }, inside.copyOf(end), if (way == Way.SIGNS) inside.copyOfRange(end, inside.size) else null,
            )
            return Read.Whole(AnswerInside(edition, certificates.take(fresh), tie))
        }
    }
}
