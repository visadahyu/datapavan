package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.verifier.RecordParts.LONGEST_DIGEST
import org.visadahyu.datapavan.verifier.RecordParts.LONGEST_KEY
import org.visadahyu.datapavan.verifier.RecordParts.LONGEST_NAME
import org.visadahyu.datapavan.verifier.RecordParts.LONGEST_SERIALS
import org.visadahyu.datapavan.verifier.RecordParts.bytes
import org.visadahyu.datapavan.verifier.RecordParts.date
import org.visadahyu.datapavan.verifier.RecordParts.day
import org.visadahyu.datapavan.verifier.RecordParts.flag
import org.visadahyu.datapavan.verifier.RecordParts.hex
import org.visadahyu.datapavan.verifier.RecordParts.key
import org.visadahyu.datapavan.verifier.RecordParts.month
import org.visadahyu.datapavan.verifier.RecordParts.serials
import org.visadahyu.datapavan.verifier.RecordParts.string
import org.visadahyu.datapavan.verifier.RecordParts.text
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * A check's result as it crosses from the isolated process to the app: numbers and byte strings alone, big-endian. The app holds every
 * one to its bounds again ([decode]), since the process has read a stranger's answer: whatever it sends is a result of the right shape
 * or none. That the result is *true* rests on that process, which is why it is one of its own, started for the one answer.
 *
 * | Holds | |
 * |---|---|
 * | 1 byte | 1 for facts, 2 for a check that could not be made |
 * | facts: 12 numbers of 32 bits | edition, chip, locked, boot state, Android's version, the three patch levels, the list's day, test, and of a lasting key how the answer is tied to it and whether it is a test's; -1 where not told |
 * | facts: 6 byte strings, each its length in 32 bits, -1 where not told | boot key, boot hash, maker, model, and of a first answer the lasting key's public half and its serial numbers |
 * | not made: 3 numbers | the reason, the list's day, the answer's format; -1 where there is none |
 */
internal object ResultRecord {
    private const val FACTS: Byte = 1
    private const val NOT_MADE: Byte = 2

    /** How an answer is tied to a lasting key: not at all, by a first answer whose key has the way of this number, or by the key that the app handed over. */
    private const val FOR_NOW = 0
    private const val KNOWN = 3

    private const val NUMBERS = 12

    /** An answer names its format in one byte. */
    private const val LONGEST_FORMAT = 255

    fun encode(result: CheckResult): ByteArray = when (result) {
        is CheckResult.NotMade ->
            ByteBuffer.allocate(1 + 3 * 4).put(NOT_MADE).putInt(result.why.ordinal).putInt(day(result.listsOf)).putInt(result.format ?: -1).array()
        is CheckResult.Facts -> {
            val lasting = (result.tied as? CheckResult.Tied.New)?.key
            val tied = if (result.tied == CheckResult.Tied.Known) KNOWN else lasting?.way?.number ?: FOR_NOW
            val numbers = listOf(
                result.edition.number, if (result.chip) 1 else 0, if (result.deviceLocked) 1 else 0, result.verifiedBoot, result.osVersion ?: -1,
                result.osPatchLevel ?: -1, result.vendorPatchLevel ?: -1, result.bootPatchLevel ?: -1, day(result.withdrawnKeysOf), if (result.test) 1 else 0,
                tied, if (lasting?.test == true) 1 else 0,
            )
            val strings = listOf(
                bytes(result.bootKey), result.bootHash?.let(::bytes), result.model?.manufacturer?.toByteArray(), result.model?.name?.toByteArray(),
                lasting?.publicKey?.let(::bytes), lasting?.serials?.let(::serials),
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
        val numbers = List(NUMBERS) { buffer.getInt() }
        val bootKey = string(buffer, 0..LONGEST_DIGEST) ?: return null
        val bootHash = string(buffer, 0..LONGEST_DIGEST)
        val maker = string(buffer, 1..LONGEST_NAME)?.let(::text)
        val model = string(buffer, 1..LONGEST_NAME)?.let(::text)
        require((maker == null) == (model == null))
        val publicKey = string(buffer, 0..LONGEST_KEY)
        val serials = string(buffer, 0..LONGEST_SERIALS)
        val edition = requireNotNull(AnswerEdition.entries.firstOrNull { it.number == numbers[0] })
        val test = flag(numbers[9])
        // A release build is never told of a test phone: such a record is no answer to what it asked.
        require(!test || testAnswersCount)
        val keysTest = flag(numbers[11])
        // What a test's key vouches for is a test's.
        require(!keysTest || test)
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
            tied = tied(numbers[10], publicKey, serials, keysTest),
        )
    }

    /** How an answer is tied to a lasting key: a new one has its public half and serial numbers, and nothing else has. */
    private fun tied(number: Int, publicKey: ByteArray?, serials: ByteArray?, test: Boolean): CheckResult.Tied? {
        val way = Way.entries.firstOrNull { it.number == number }
        require((publicKey != null) == (way != null) && (serials != null) == (way != null) && (way != null || !test))
        if (way != null) return CheckResult.Tied.New(key(way, requireNotNull(publicKey), requireNotNull(serials), test))
        require(number == FOR_NOW || number == KNOWN)
        return if (number == KNOWN) CheckResult.Tied.Known else null
    }
}
