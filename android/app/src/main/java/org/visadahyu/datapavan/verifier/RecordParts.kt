package org.visadahyu.datapavan.verifier

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.util.Locale

/**
 * What a check's record holds ([ResultRecord]) and what is remembered of a phone ([PhonesRecord]), value by value: each is held to its bounds as it is
 * read, and what is out of them throws an IllegalArgumentException. -1 stands for what was not told.
 */
internal object RecordParts {
    /** The longest digest of a boot key or of what was started: SHA-512's; Android's are SHA-256's. */
    const val LONGEST_DIGEST = 64

    /** The longest maker's or model's name, in bytes: the engine's bound (`attestation::MAX_ID_BYTES`). */
    const val LONGEST_NAME = 256

    /** A lasting key's public half, in bytes: more is none of ours, whose form [LastingKey.isP256] holds. */
    const val LONGEST_KEY = 128

    /** The serial numbers of its certificates, one after the other with a space between them. */
    const val LONGEST_SERIALS = LastingKey.MOST_SERIALS * (LastingKey.LONGEST_SERIAL + 1)

    fun flag(number: Int): Boolean = (number == 1).also { require(number in 0..1) }

    /** A patch level as `YYYYMM`, as the engine lets it through. */
    fun month(number: Int): Int? = number.takeIf { it != -1 }?.also { require(it in 100_000..999_999 && it % 100 in 1..12) }

    fun day(date: LocalDate?): Int = date?.toEpochDay()?.toInt() ?: -1

    fun date(day: Int): LocalDate? = day.takeIf { it != -1 }?.also { require(it in 0..100_000) }?.let { LocalDate.ofEpochDay(it.toLong()) }

    /** A byte string of [sizes] bytes behind its length, or null where that is -1. */
    fun string(buffer: ByteBuffer, sizes: IntRange): ByteArray? {
        val size = buffer.getInt()
        if (size == -1) return null
        require(size in sizes && size <= buffer.remaining())
        return ByteArray(size).also { buffer.get(it) }
    }

    fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        throw IllegalArgumentException("not UTF-8")
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }

    fun bytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun serials(serials: List<String>): ByteArray = serials.joinToString(" ").toByteArray(Charsets.US_ASCII)

    /** A lasting key as the app hands it to the isolated process: its way, whether it is a test's, its public half and its serial numbers. */
    fun encode(key: LastingKey): ByteArray {
        val (publicKey, serials) = bytes(key.publicKey) to serials(key.serials)
        return ByteBuffer.allocate(4 * 4 + publicKey.size + serials.size).putInt(key.way.number).putInt(if (key.test) 1 else 0)
            .putInt(publicKey.size).put(publicKey).putInt(serials.size).put(serials).array()
    }

    /** What [encode] wrote. The app is believed: a record of any other form is a fault of ours, and throws. */
    fun decodeKey(record: ByteArray): LastingKey {
        val buffer = ByteBuffer.wrap(record)
        val way = buffer.getInt().let { number -> Way.entries.first { it.number == number } }
        val test = flag(buffer.getInt())
        return key(way, requireNotNull(string(buffer, 1..LONGEST_KEY)), requireNotNull(string(buffer, 1..LONGEST_SERIALS)), test)
    }

    /** A lasting key, whose public half is a P-256 key's and whose certificates have at least one serial number. */
    fun key(way: Way, publicKey: ByteArray, serials: ByteArray, test: Boolean): LastingKey {
        val numbers = text(serials).split(' ')
        require(LastingKey.isP256(hex(publicKey)) && numbers.size <= LastingKey.MOST_SERIALS && numbers.all(LastingKey::isSerial))
        return LastingKey(way, hex(publicKey), numbers, test)
    }
}
