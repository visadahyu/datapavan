package org.visadahyu.datapavan.verifier

import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * An answer in a few codes of medium density (ADR 0071, decision 3), since one very dense code is the first that a blurred or
 * cracked screen makes unreadable. Each code is [HEADER] bytes and a part of the answer:
 *
 * | Bytes | Hold |
 * |---|---|
 * | 2 | `DV`, so that a code of anything else is told from ours |
 * | 1 | the format of the parting itself, 1 |
 * | 1 | which part this is, from 0, in the upper four bits, and how many there are in the lower four |
 * | 4 | the first bytes of the whole answer's SHA-256, by which the parts of two answers are never joined |
 *
 * The four bytes keep parts apart and catch a misread; they prove nothing about who made the answer, which the signatures in it do.
 */
object AnswerCodes {
    const val HEADER = 8

    /** What a code of version 20 holds at error correction M, ZXing's own table; the answer's parts are cut to it. */
    const val MEDIUM = 666

    /**
     * What a code of version 15 holds at M, by the same table, for a dim or cracked screen: "larger codes, more of them". In a trial with drawn blur
     * and cracks it was read more often than [MEDIUM], and [MOST] of them carry every answer measured, the longest 2,839 bytes. Still coarser ones do not.
     */
    const val LARGE = 412

    /** More parts than this are not taken: a real answer has two to five. */
    const val MOST = 8

    /** The longest answer that is taken, joined, before anything in it is read. */
    const val LONGEST = MOST * (MEDIUM - HEADER)

    /** The longest that [Gathering.kept] gives: every code of the longest answer, each behind its length. */
    const val KEPT_LONGEST = MOST * (2 + MEDIUM)

    /** [answer] in codes of at most [room] bytes, or null where it does not fit into [MOST] of them. */
    fun part(answer: ByteArray, room: Int = MEDIUM): List<ByteArray>? {
        require(room > HEADER)
        if (answer.isEmpty()) return null
        val parts = answer.asList().chunked(room - HEADER)
        if (parts.size > MOST) return null
        val tag = tag(answer)
        return parts.mapIndexed { at, part -> code(at, parts.size, tag, part.toByteArray()) }
    }

    private fun code(at: Int, count: Int, tag: ByteArray, part: ByteArray) =
        byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 1, (at shl 4 or count).toByte()) + tag + part

    private fun tag(answer: ByteArray) = MessageDigest.getInstance("SHA-256").digest(answer).copyOf(4)

    /** What a code that was read is to the answer that is being gathered. */
    enum class Read {
        NEW,
        KNOWN,
        OF_ANOTHER_ANSWER,
        NOT_OURS,

        /** The last that was missing, and all together are no answer: one was read wrongly. All are forgotten, to be read again. */
        DO_NOT_FIT,
    }

    /** Gathers the codes of one answer in any order. What it is given is a stranger's: every length is checked, and nothing is kept past [MOST] parts. */
    class Gathering {
        private var tag: ByteArray? = null
        private var parts = arrayOfNulls<ByteArray>(0)
        private var whole: ByteArray? = null

        /** How many parts there are, once one was read. */
        val count: Int get() = parts.size

        /** How many were read. */
        val read: Int get() = parts.count { it != null }

        fun add(code: ByteArray): Read {
            if (code.size <= HEADER || code.size > MEDIUM || code[0] != 'D'.code.toByte() || code[1] != 'V'.code.toByte() || code[2] != 1.toByte()) return Read.NOT_OURS
            val at = code[3].toInt() shr 4 and 0xf
            val count = code[3].toInt() and 0xf
            if (count !in 1..MOST || at >= count) return Read.NOT_OURS
            val codesTag = code.copyOfRange(4, HEADER)
            if (tag == null) {
                tag = codesTag
                parts = arrayOfNulls(count)
            } else if (!codesTag.contentEquals(tag) || count != parts.size) {
                return Read.OF_ANOTHER_ANSWER
            }
            val part = code.copyOfRange(HEADER, code.size)
            val known = parts[at]
            if (known != null) return if (known.contentEquals(part)) Read.KNOWN else Read.OF_ANOTHER_ANSWER
            parts[at] = part
            if (parts.any { it == null }) return Read.NEW
            val joined = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()
            if (tag(joined).contentEquals(tag)) {
                whole = joined
                return Read.NEW
            }
            // Kept, the wrong part would refuse the right one for ever, and which it is nobody can tell.
            tag = null
            parts = arrayOfNulls(0)
            return Read.DO_NOT_FIT
        }

        /**
         * The codes that were read, as they were, each behind its length in two bytes; empty where there is none. The app holds them, unread, for a
         * page that Android may close, and hands them to another process, whose [keep] reads them again.
         */
        fun kept(): ByteArray = ByteArrayOutputStream().apply {
            val tag = tag ?: return@apply
            parts.forEachIndexed { at, part ->
                if (part == null) return@forEachIndexed
                val code = code(at, parts.size, tag, part)
                write(code.size shr 8)
                write(code.size)
                write(code)
            }
        }.toByteArray()

        /** Reads the codes that [kept] gave, each as if it had just been read, and says what the last one was. */
        fun keep(kept: ByteArray): Read {
            var read = Read.NOT_OURS
            var at = 0
            while (at + 2 <= kept.size) {
                val end = at + 2 + ((kept[at].toInt() and 0xff shl 8) or (kept[at + 1].toInt() and 0xff))
                if (end > kept.size) return Read.NOT_OURS
                read = add(kept.copyOfRange(at + 2, end))
                at = end
            }
            return read
        }

        /** The answer, once every part was read; null until then. */
        fun answer(): ByteArray? = whole
    }
}
