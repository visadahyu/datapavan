package org.visadahyu.datapavan.verifier

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.LocalDate

/**
 * A check's result as it crosses from the isolated process to the app: numbers and byte strings alone, big-endian. The app holds every
 * one to its bounds again ([decode]), since the process has read a stranger's answer: whatever it sends is a result of the right shape
 * or none. That the result is *true* rests on that process, which is why it is one of its own, started for the one answer.
 *
 * | Holds | |
 * |---|---|
 * | 1 byte | 1 for facts, 2 for a check that could not be made |
 * | facts: 10 numbers of 32 bits | edition, chip, locked, boot state, Android's version, the three patch levels, the list's day, test; -1 where not told |
 * | facts: 4 byte strings, each its length in 32 bits, -1 where not told | boot key, boot hash, maker, model |
 * | not made: 3 numbers | the reason, the list's day, the answer's format; -1 where there is none |
 */
internal object ResultRecord {
    private const val FACTS: Byte = 1
    private const val NOT_MADE: Byte = 2

    /** The longest digest of a boot key or of what was started: SHA-512's; Android's are SHA-256's. */
    const val LONGEST_DIGEST = 64

    /** An answer names its format in one byte. */
    private const val LONGEST_FORMAT = 255

    /** The longest maker's or model's name, in bytes: the engine's bound (`attestation::MAX_ID_BYTES`). */
    const val LONGEST_NAME = 256

    fun encode(result: CheckResult): ByteArray = when (result) {
        is CheckResult.NotMade ->
            ByteBuffer.allocate(1 + 3 * 4).put(NOT_MADE).putInt(result.why.ordinal).putInt(day(result.listsOf)).putInt(result.format ?: -1).array()
        is CheckResult.Facts -> {
            val numbers = listOf(
                result.edition.number, if (result.chip) 1 else 0, if (result.deviceLocked) 1 else 0, result.verifiedBoot, result.osVersion ?: -1,
                result.osPatchLevel ?: -1, result.vendorPatchLevel ?: -1, result.bootPatchLevel ?: -1, day(result.withdrawnKeysOf), if (result.test) 1 else 0,
            )
            val strings = listOf(
                bytes(result.bootKey), result.bootHash?.let(::bytes), result.model?.manufacturer?.toByteArray(), result.model?.name?.toByteArray(),
            )
            val buffer = ByteBuffer.allocate(1 + numbers.size * 4 + strings.sumOf { 4 + (it?.size ?: 0) }).put(FACTS)
            numbers.forEach(buffer::putInt)
            strings.forEach { if (it == null) buffer.putInt(-1) else buffer.putInt(it.size).put(it) }
            buffer.array()
        }
    }

    /** The result in [record], or null where it is none. [testAnswersCount] says whether this build may be told of a test phone at all. */
    fun decode(record: ByteArray?, testAnswersCount: Boolean): CheckResult? = try {
        val buffer = ByteBuffer.wrap(record ?: ByteArray(0))
        val result = when (buffer.get()) {
            FACTS -> facts(buffer, testAnswersCount)
            NOT_MADE -> {
                val why = WhyNot.entries.getOrNull(buffer.getInt())
                val day = buffer.getInt()
                val format = buffer.getInt().takeIf { it != -1 }?.also { require(it in 0..LONGEST_FORMAT) }
                // The one reason that needs the number has it, and no other: the screen names a phone by it.
                require((why == WhyNot.OTHER_FORMAT) == (format != null))
                why?.let { CheckResult.NotMade(it, date(day), format) }
            }
            else -> null
        }
        result.takeUnless { buffer.hasRemaining() }
    } catch (_: BufferUnderflowException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun facts(buffer: ByteBuffer, testAnswersCount: Boolean): CheckResult.Facts? {
        val numbers = List(10) { buffer.getInt() }
        val bootKey = string(buffer, 0..LONGEST_DIGEST) ?: return null
        val bootHash = string(buffer, 0..LONGEST_DIGEST)
        val maker = string(buffer, 1..LONGEST_NAME)?.let(::text)
        val model = string(buffer, 1..LONGEST_NAME)?.let(::text)
        require((maker == null) == (model == null))
        val edition = requireNotNull(AnswerEdition.entries.firstOrNull { it.number == numbers[0] })
        val test = flag(numbers[9])
        // A release build is never told of a test phone: such a record is no answer to what it asked.
        require(!test || testAnswersCount)
        return CheckResult.Facts(
            edition = edition,
            chip = flag(numbers[1]),
            deviceLocked = flag(numbers[2]),
            verifiedBoot = numbers[3].also { require(it in 0..3) },
            bootKey = hex(bootKey),
            bootHash = bootHash?.let(::hex),
            osVersion = numbers[4].takeIf { it != -1 }?.also { require(it >= 0) },
            osPatchLevel = month(numbers[5]),
            vendorPatchLevel = month(numbers[6]),
            bootPatchLevel = month(numbers[7]),
            model = if (maker != null && model != null) CheckResult.Model(maker, model) else null,
            withdrawnKeysOf = date(numbers[8]),
            test = test,
        )
    }

    private fun flag(number: Int): Boolean = (number == 1).also { require(number in 0..1) }

    /** A patch level as `YYYYMM`, as the engine lets it through. */
    private fun month(number: Int): Int? = number.takeIf { it != -1 }?.also { require(it in 100_000..999_999 && it % 100 in 1..12) }

    private fun day(date: LocalDate?): Int = date?.toEpochDay()?.toInt() ?: -1

    private fun date(day: Int): LocalDate? = day.takeIf { it != -1 }?.also { require(it in 0..100_000) }?.let { LocalDate.ofEpochDay(it.toLong()) }

    private fun string(buffer: ByteBuffer, sizes: IntRange): ByteArray? {
        val size = buffer.getInt()
        if (size == -1) return null
        require(size in sizes && size <= buffer.remaining())
        return ByteArray(size).also { buffer.get(it) }
    }

    private fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        throw IllegalArgumentException("not UTF-8")
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    private fun bytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
