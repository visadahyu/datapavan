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
        assertTrue(table.size >= 30)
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
        // Of one for now only nothing is said of a lasting key.
        assertEquals(5, rows.values.filterIsInstance<Read.Whole>().count { it.inside.tie == null })
        assertEquals(table.size - 5 - 4, rows.values.count { it == Read.Refused })
    }

    @Test
    fun `reads how an answer is tied to a lasting key`() {
        val rows = table.associate { (name, hex, told) -> name to (bytes(hex) to numbers(told)) }
        fun inside(name: String) = rows.getValue(name).let { (inside, told) -> (AnswerInside.read(inside, told) as Read.Whole).inside }
        fun texts(certificates: List<ByteArray>?) = certificates?.map { it.decodeToString() }
        for ((name, way, lasting, fresh) in listOf(
            Row("a first answer, attested", Way.ATTESTS, listOf("lasting", "top"), listOf("leaf")),
            Row("a first answer, signed", Way.SIGNS, listOf("lasting", "top"), listOf("leaf", "middle", "top")),
            Row("a later answer, attested", Way.ATTESTS, null, listOf("leaf")),
            Row("a later answer, signed", Way.SIGNS, null, listOf("leaf", "middle", "top")),
        )) {
            val inside = inside(name)
            val tie = requireNotNull(inside.tie)
            assertEquals(name, way to lasting, tie.way to texts(tie.lasting))
            assertEquals(name, fresh, texts(inside.certificates))
            assertEquals(name, if (way == Way.SIGNS) "signature" else null, tie.signature?.decodeToString())
            // What is signed is everything before the signature, the head included.
            val whole = rows.getValue(name).first
            assertArrayEquals(name, whole.copyOf(whole.size - (tie.signature?.size ?: 0)), tie.signed)
        }
    }

    private data class Row(val name: String, val way: Way, val lasting: List<String>?, val fresh: List<String>)

    @Test
    fun `writes an answer with a lasting key as the table has it`() {
        val three = listOf("leaf", "middle", "top").map(String::toByteArray)
        val lasting = listOf("lasting", "top").map(String::toByteArray)
        fun row(name: String) = table.single { it[0] == name }[1]
        val asked = mutableListOf<ByteArray>()
        fun write(way: Way, edition: AnswerEdition, fresh: List<ByteArray>, lasting: List<ByteArray>?) =
            MadeStatements.hex(requireNotNull(AnswerInside.write(edition, way, fresh, lasting) { "signature".toByteArray().also { _ -> asked += it } }))
        assertEquals(row("a first answer, attested"), write(Way.ATTESTS, AnswerEdition.BASIC, three.take(1), lasting))
        assertEquals(row("a later answer, attested"), write(Way.ATTESTS, AnswerEdition.PLAY, three.take(1), null))
        assertEquals("an attest key signs no answer", 0, asked.size)
        assertEquals(row("a first answer, signed"), write(Way.SIGNS, AnswerEdition.ADVANCED, three, lasting))
        assertEquals(row("a later answer, signed"), write(Way.SIGNS, AnswerEdition.BASIC, three, null))
        // All that stands before the signature.
        assertEquals(listOf("a first answer, signed", "a later answer, signed").map { row(it).removeSuffix(MadeStatements.hex("signature".toByteArray())) }, asked.map(MadeStatements::hex))
    }

    @Test
    fun `writes no answer with a lasting key that the engine would refuse`() {
        val (one, two) = List(2) { at -> List(at + 1) { ByteArray(9) } }
        fun write(way: Way, fresh: List<ByteArray>, lasting: List<ByteArray>?, signature: Int = 9) = AnswerInside.write(AnswerEdition.BASIC, way, fresh, lasting) { ByteArray(signature) }
        for (lasting in listOf(null, one)) {
            assertNull("two that an attest key signed", write(Way.ATTESTS, two, lasting))
            assertNull("none", write(Way.SIGNS, emptyList(), lasting))
            assertNull("five", write(Way.SIGNS, List(5) { ByteArray(9) }, lasting))
            assertNull("no signature", write(Way.SIGNS, one, lasting, 0))
            assertNull("too long a signature", write(Way.SIGNS, one, lasting, AnswerInside.LONGEST_SIGNATURE + 1))
            for (sound in listOf(write(Way.SIGNS, one, lasting, AnswerInside.LONGEST_SIGNATURE), write(Way.SIGNS, two, lasting), write(Way.ATTESTS, one, lasting))) {
                val inside = requireNotNull(sound)
                assertTrue(AnswerInside.read(inside, EngineStandIn.readAnswer(inside)) is Read.Whole)
            }
        }
        for (lasting in listOf(emptyList(), List(5) { ByteArray(9) }, listOf(ByteArray(0)), listOf(ByteArray(AnswerInside.LONGEST_CERTIFICATE + 1)))) assertNull(write(Way.ATTESTS, one, lasting))
        // The signature counts.
        val most = List(2) { ByteArray(AnswerInside.LONGEST_CERTIFICATE - 10) }
        assertEquals(AnswerInside.LONGEST, write(Way.SIGNS, most.take(1), most.drop(1), 11)?.size)
        assertNull(write(Way.SIGNS, most.take(1), most.drop(1), 12))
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
            intArrayOf(1, 1, 13, 9), intArrayOf(1, 1, -1, 9), intArrayOf(1, 1, 9, inside.size + 1), intArrayOf(3, 1, 9, 13), intArrayOf(4, 1, 1, 1, 9, 13), intArrayOf(3), intArrayOf(2),
        )) assertEquals(numbers.joinToString(), Read.Refused, AnswerInside.read(inside, numbers))
        // Of an answer with a lasting key: its way, how many certificates are the fresh key's, and whether anything stands behind them.
        val end = inside.size
        assertTrue(AnswerInside.read(inside, intArrayOf(2, 1, 1, 1, 9, 13, 13, end)) is Read.Whole)
        assertTrue(AnswerInside.read(inside, intArrayOf(3, 1, 2, 1, 9, 13)) is Read.Whole)
        for (numbers in listOf(
            intArrayOf(2, 1, 0, 1, 9, 13, 13, end), intArrayOf(2, 1, 3, 1, 9, 13, 13, end), intArrayOf(2, 1, 1, 0, 9, 13, 13, end), intArrayOf(2, 1, 1, 2, 9, 13, 13, end),
            intArrayOf(2, 1, 1, 3, 9, 13, 13, end), intArrayOf(3, 1, 1, 1, 9, 13, 13, end), intArrayOf(3, 1, 1, 1, 9, 13), intArrayOf(3, 1, 2, 1, 9, end), intArrayOf(3, 1, 1, 1),
            intArrayOf(3, 4, 1, 1, 9, end), intArrayOf(3, 1, 1, 1, 9, end + 1),
        )) assertEquals(numbers.joinToString(), Read.Refused, AnswerInside.read(inside, numbers))
    }
}

/** What `NativeCore.readAnswer` gives, for tests that have no native library: `answer.rs` again, held to the same table. */
internal object EngineStandIn {
    fun readAnswer(inside: ByteArray): IntArray {
        fun byte(at: Int) = inside[at].toInt() and 0xff
        if (inside.size > 8192) return intArrayOf(1)
        // The head is read byte by byte, each of them only once it is there.
        if (inside.isEmpty()) return intArrayOf(2)
        val kind = byte(0)
        if (kind !in 1..3) return intArrayOf(4)
        if (inside.size < 2) return intArrayOf(2)
        if (byte(1) !in 1..3) return intArrayOf(5)
        if (kind != 1 && inside.size < 3) return intArrayOf(2)
        val way = if (kind == 1) null else byte(2)
        if (way != null && way !in 1..2) return intArrayOf(9)
        val counts = mutableListOf<Int>()
        var at = if (way == null) 2 else 3
        repeat(if (kind == 2) 2 else 1) {
            if (inside.size <= at) return intArrayOf(2)
            counts += byte(at++)
            if (counts.last() !in 1..4 || way == 1 && counts[0] != 1) return intArrayOf(6)
        }
        var start = at + 2 * counts.sum()
        if (inside.size < start) return intArrayOf(2)
        val ranges = mutableListOf<Int>()
        for (i in 0 until counts.sum()) {
            val length = byte(at + 2 * i) * 256 + byte(at + 1 + 2 * i)
            if (length !in 1..4096) return intArrayOf(7)
            ranges += listOf(start, start + length)
            start += length
        }
        val after = inside.size - start
        if (after < 0) return intArrayOf(2)
        if (way == 2 && after !in 1..72) return intArrayOf(10)
        if (way != 2 && after > 0) return intArrayOf(8)
        return listOfNotNull(kind, byte(1), way, counts[0].takeIf { way != null }).toIntArray() + ranges
    }
}
