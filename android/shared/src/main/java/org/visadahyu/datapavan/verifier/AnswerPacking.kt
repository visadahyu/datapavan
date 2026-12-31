package org.visadahyu.datapavan.verifier

import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * An answer as the codes carry it (ADR 0071, decisions 3 and 4): one byte that names the format, then the inside
 * ([AnswerInside]) packed by DEFLATE with a preset dictionary, as RFC 1950 writes such a stream. The dictionary is a part of
 * the format, as the layout is: it holds certificates like those that an answer has, so that what every phone's have in
 * common costs a few bytes. **Once released it never changes**, since a phone that holds another one cannot read the answer.
 *
 * It is Android's own zlib on both sides, as for the audit's DEX files (`StoredDex`): no library for it, and only one copy of
 * the dictionary in the APK, not one in each native library. An answer comes from a stranger's phone, so [unpack] belongs in
 * the parsers' isolated process.
 */
object AnswerPacking {
    /** The format that this version writes, and the only one there is. A phone that asks in a later one reads this too (decision 4). */
    const val FORMAT = 1

    /** The dictionary of format 1, from a file of the APK's own: base64, a certificate in a line, so that it can be read and compared. */
    internal val dictionary: ByteArray by lazy {
        requireNotNull(AnswerPacking::class.java.getResourceAsStream("/verifier/answer-1.dictionary")).bufferedReader().useLines { lines ->
            lines.filter { !it.startsWith("#") }.map(Base64.getDecoder()::decode).fold(ByteArray(0), ByteArray::plus)
        }
    }

    sealed interface Unpacked {
        class Inside(val bytes: ByteArray) : Unpacked

        /** An answer in a format that this version does not know, whose dictionary it does not have. */
        data object OtherFormat : Unpacked

        /** Cut, changed, too long once it is unpacked, or no answer at all. */
        data object Unreadable : Unpacked
    }

    /** [inside] as an answer in [FORMAT]. */
    fun pack(inside: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setDictionary(dictionary)
            deflater.setInput(inside)
            deflater.finish()
            // DEFLATE adds a few bytes to what it cannot shrink, never as many as these.
            val packed = ByteArray(inside.size + 1024)
            val size = deflater.deflate(packed)
            check(deflater.finished())
            return byteArrayOf(FORMAT.toByte()) + packed.copyOf(size)
        } finally {
            deflater.end()
        }
    }

    /**
     * The inside of [answer]. What is packed can grow a thousandfold, so there is room for the longest inside and one byte more,
     * taken once, and an answer that reaches that byte is refused there and then.
     */
    fun unpack(answer: ByteArray): Unpacked {
        if (answer.isEmpty() || answer.size > AnswerCodes.LONGEST) return Unpacked.Unreadable
        if (answer[0] != FORMAT.toByte()) return Unpacked.OtherFormat
        val inflater = Inflater()
        try {
            inflater.setInput(answer, 1, answer.size - 1)
            val room = ByteArray(AnswerInside.LONGEST + 1)
            // The stream says first which dictionary it needs; one that needs none, or another one, is not ours.
            if (inflater.inflate(room) != 0 || !inflater.needsDictionary()) return Unpacked.Unreadable
            inflater.setDictionary(dictionary)
            var size = 0
            while (!inflater.finished()) {
                val more = inflater.inflate(room, size, room.size - size)
                size += more
                if (more == 0 && !inflater.finished() || size == room.size) return Unpacked.Unreadable
            }
            return if (inflater.remaining == 0) Unpacked.Inside(room.copyOf(size)) else Unpacked.Unreadable
        } catch (_: DataFormatException) {
            return Unpacked.Unreadable
        } catch (_: IllegalArgumentException) {
            // Another dictionary than ours.
            return Unpacked.Unreadable
        } finally {
            inflater.end()
        }
    }
}
