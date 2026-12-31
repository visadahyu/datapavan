package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerInside.Read
import java.io.File

/** The app's side of an answer's layout, whose reader is the engine's (`core/engine`, `answer.rs`): both are held to one table. */
class AnswerInsideTest {
    private val table = File("../../core/engine/testdata/answer/insides.tsv").readLines().filter { !it.startsWith("#") }.map { it.split('\t') }

    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun numbers(text: String) = text.split(' ').map(String::toInt).toIntArray()

    @Test
    fun `the tests' engine answers as the table says`() {
        assertTrue(table.size >= 12)
        for ((name, hex, expected) in table) assertArrayEquals(name, numbers(expected), EngineStandIn.readAnswer(bytes(hex)))
    }

    @Test
    fun `reads what the engine says of each row`() {
        val texts = { read: Read -> (read as Read.Whole).inside.run { edition to certificates.map { it.decodeToString() } } }
        val rows = table.associate { (name, hex, told) -> name to AnswerInside.read(bytes(hex), numbers(told)) }
        val three = listOf("leaf", "middle", "top")
        assertEquals(AnswerEdition.BASIC to three, texts(rows.getValue("basic")))
        assertEquals(AnswerEdition.PLAY to three, texts(rows.getValue("play")))
        assertEquals(AnswerEdition.ADVANCED to three, texts(rows.getValue("advanced")))
        assertEquals(AnswerEdition.BASIC to listOf("leaf"), texts(rows.getValue("one certificate")))
        assertEquals(AnswerEdition.BASIC to three + "x", texts(rows.getValue("four certificates")))
        assertEquals(setOf("a first answer, to come", "a later answer, to come"), rows.filterValues { it == Read.KindToCome }.keys)
        assertEquals(table.size - 5 - 2, rows.values.count { it == Read.Refused })
    }

    @Test
    fun `writes what the engine reads`() {
        val three = listOf("leaf", "middle", "top").map(String::toByteArray)
        for (edition in AnswerEdition.entries) {
            val row = table.single { it[0] == edition.name.lowercase() }
            assertEquals(row[1], MadeStatements.hex(requireNotNull(AnswerInside.write(edition, three))))
        }
        // A length that needs both its bytes.
        val long = listOf(ByteArray(0x0123) { 1 }, ByteArray(AnswerInside.LONGEST_CERTIFICATE) { 2 })
        val inside = requireNotNull(AnswerInside.write(AnswerEdition.PLAY, long))
        val read = (AnswerInside.read(inside, EngineStandIn.readAnswer(inside)) as Read.Whole).inside
        assertEquals(long.map(MadeStatements::hex), read.certificates.map(MadeStatements::hex))
    }

    @Test
    fun `writes nothing that the engine would refuse`() {
        fun write(vararg sizes: Int) = AnswerInside.write(AnswerEdition.BASIC, sizes.map(::ByteArray))
        assertNull(write())
        assertNull(write(1, 1, 1, 1, 1))
        assertNull(write(1, 0))
        assertNull(write(AnswerInside.LONGEST_CERTIFICATE + 1))
        val room = AnswerInside.LONGEST - 3 - 2 * 2 - AnswerInside.LONGEST_CERTIFICATE
        assertEquals(AnswerInside.LONGEST, write(AnswerInside.LONGEST_CERTIFICATE, room)?.size)
        assertNull(write(AnswerInside.LONGEST_CERTIFICATE, room + 1))
    }

    @Test
    fun `an app knows its edition by its package`() {
        for (edition in AnswerEdition.entries) assertEquals(edition, AnswerEdition.of(edition.packageName))
        // The lab's build of Advanced (app/build.gradle.kts).
        assertEquals(AnswerEdition.ADVANCED, AnswerEdition.of("org.visadahyu.datapavan.advanced.lab"))
    }

    /** The numbers come from the isolated process, so they are held to the bytes that they speak of. */
    @Test
    fun `refuses numbers that are no answer of the engine's`() {
        val inside = bytes(table.single { it[0] == "basic" }[1])
        assertTrue(AnswerInside.read(inside, intArrayOf(1, 1, 9, inside.size)) is Read.Whole)
        for (numbers in listOf(
            intArrayOf(), intArrayOf(1), intArrayOf(1, 1), intArrayOf(1, 1, 9), intArrayOf(1, 1, 9, 13, 13), intArrayOf(2, 1, 9, 13), intArrayOf(1, 4, 9, 13),
            intArrayOf(1, 1, 13, 9), intArrayOf(1, 1, -1, 9), intArrayOf(1, 1, 9, inside.size + 1), intArrayOf(3, 1, 9, 13),
        )) assertEquals(numbers.joinToString(), Read.Refused, AnswerInside.read(inside, numbers))
    }
}

/** What `NativeCore.readAnswer` gives, for tests that have no native library: `answer.rs` again, held to the same table. */
internal object EngineStandIn {
    fun readAnswer(inside: ByteArray): IntArray {
        fun byte(at: Int) = inside[at].toInt() and 0xff
        if (inside.size > 8192) return intArrayOf(1)
        if (inside.size < 3) return intArrayOf(2)
        if (byte(0) != 1) return intArrayOf(if (byte(0) in 2..3) 3 else 4)
        if (byte(1) !in 1..3) return intArrayOf(5)
        val count = byte(2)
        if (count !in 1..4) return intArrayOf(6)
        var start = 3 + 2 * count
        if (inside.size < start) return intArrayOf(2)
        val ranges = mutableListOf<Int>()
        for (i in 0 until count) {
            val length = byte(3 + 2 * i) * 256 + byte(4 + 2 * i)
            if (length !in 1..4096) return intArrayOf(7)
            ranges += listOf(start, start + length)
            start += length
        }
        if (start != inside.size) return intArrayOf(if (start > inside.size) 2 else 8)
        return intArrayOf(byte(0), byte(1)) + ranges
    }
}
