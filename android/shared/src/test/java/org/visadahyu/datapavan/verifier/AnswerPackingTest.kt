package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.datapack.AttestationRoots
import org.visadahyu.datapavan.verifier.AnswerPacking.Unpacked
import java.io.File
import java.security.MessageDigest
import java.util.Random
import java.util.zip.Deflater

class AnswerPackingTest {
    private val random = Random(71)

    private fun corpus(path: String): List<ByteArray> =
        requireNotNull(AttestationRoots.certificates(File("../../core/engine/testdata/keyattestation/$path").readBytes())).map { it.encoded }

    private val dictionary = AnswerPacking.dictionary

    private fun inside(unpacked: Unpacked) = (unpacked as Unpacked.Inside).bytes

    /** The stream of [bytes], as the packing writes it but with [dictionary], or none. */
    private fun stream(bytes: ByteArray, dictionary: ByteArray?): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        dictionary?.let(deflater::setDictionary)
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArray(bytes.size + 1024)
        return byteArrayOf(1) + out.copyOf(deflater.deflate(out)).also { deflater.end() }
    }

    /**
     * The dictionary of format 1 is these certificates of Google's test data, one after the other, and **never changes once a
     * version with it is out**: a phone with another one could not read the answer. Those that Google's root signed come
     * first, since phones of one kind share them; then one of each kind below; the attested keys' own last, whose many short
     * pieces every answer has, and which cost least when they are near.
     */
    @Test
    fun theDictionaryIsTheCorpussCertificatesAndDoesNotChange() {
        val blueline = corpus("blueline/sdk28/SB_RSA_NONE.pem")
        val malformed = corpus("invalid/malformed_rot_device_locked.pem")
        val unordered = corpus("invalid/tags_not_in_ascending_order.pem")
        val sony = corpus("sony-xperia10-iii/sdk33/TEE_EC.pem")
        val akita = corpus("akita/sdk34/TEE_EC_NONE.pem")
        val caiman = corpus("caiman/sdk36/TEE_EC_RKP.pem")
        val tokay = corpus("tokay/sdk37/TEE_MLDSA_RKP.pem")
        val marlin = corpus("marlin/sdk29/TEE_EC_NONE.pem")
        val made = listOf(
            blueline[2], malformed[2], unordered[2], sony[2], akita[3], caiman[3], tokay[3],
            sony[1], malformed[1], akita[2], tokay[2], tokay[1],
            marlin[0], unordered[0], sony[0], akita[0], caiman[0],
        ).reduce(ByteArray::plus)
        assertArrayEquals(made, dictionary)
        assertEquals(12_963, dictionary.size)
        val sum = "9047fda3cc6ebee805316e0f9a216de0713cad795105ec8c29d0219540a46c0f"
        assertEquals(sum, MessageDigest.getInstance("SHA-256").digest(dictionary).joinToString("") { "%02x".format(it) })
        assertEquals(sum, AnswerPacking.DICTIONARY_SHA256)
        // What DEFLATE can look back to.
        assertTrue(dictionary.size <= 32 * 1024)
    }

    /** The other phone is never blamed for a file that this copy lacks: no file, one that is not base64, and one that is another. */
    @Test
    fun aMissingOrDamagedDictionaryIsAFaultOfThisCopy() {
        assertArrayEquals(dictionary, AnswerPacking.dictionary("/verifier/answer-1.dictionary"))
        for (file in listOf("/verifier/answer-0.dictionary", "/verifier/not-base64.dictionary", "/verifier/another.dictionary")) {
            assertThrows(file, AnswerPacking.NoDictionary::class.java) { AnswerPacking.dictionary(file) }
        }
    }

    @Test
    fun whatIsPackedComesBack() {
        val sony = corpus("sony-xperia10-iii/sdk33/TEE_EC.pem").dropLast(1)
        for (inside in listOf(requireNotNull(AnswerInside.write(AnswerEdition.BASIC, sony)), ByteArray(0), ByteArray(AnswerInside.LONGEST))) {
            val answer = AnswerPacking.pack(inside)
            assertEquals(AnswerPacking.FORMAT.toByte(), answer[0])
            assertArrayEquals(inside, inside(AnswerPacking.unpack(answer)))
        }
        // Bytes that DEFLATE cannot shrink still come out whole; they are longer than any answer that is taken.
        val noise = ByteArray(AnswerCodes.LONGEST - 100).also(random::nextBytes)
        assertArrayEquals(noise, inside(AnswerPacking.unpack(AnswerPacking.pack(noise))))
    }

    /** What the dictionary is for: what phones' certificates have in common. The Pixel 2's are not in it, but for one that it shares with the Xperia. */
    @Test
    fun theDictionaryMakesAnAnswerShorter() {
        val walleye = requireNotNull(AnswerInside.write(AnswerEdition.BASIC, corpus("walleye/sdk27/TEE_EC_NONE.pem").dropLast(1)))
        assertEquals(2_144, walleye.size)
        assertTrue(stream(walleye, null).size > 1_700)
        assertTrue(AnswerPacking.pack(walleye).size < 700)
    }

    @Test
    fun anotherFormatIsToldFromBytesThatAreNoAnswer() {
        val answer = AnswerPacking.pack(ByteArray(100))
        for (format in listOf(0, 2, 9, 255)) {
            assertEquals(Unpacked.OtherFormat(format), AnswerPacking.unpack(answer.copyOf().also { it[0] = format.toByte() }))
        }
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(ByteArray(0)))
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(byteArrayOf(1)))
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(ByteArray(100) { 1 }))
    }

    @Test
    fun anAnswerThatWasCutOrGrewIsRefused() {
        val answer = AnswerPacking.pack(requireNotNull(AnswerInside.write(AnswerEdition.PLAY, corpus("akita/sdk34/TEE_EC_NONE.pem").dropLast(1))))
        for (size in 1 until answer.size) assertEquals("$size", Unpacked.Unreadable, AnswerPacking.unpack(answer.copyOf(size)))
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(answer + 0))
        // The stream carries a sum of what it holds, so a changed byte is seen, whichever it is.
        for (at in 1 until answer.size) {
            assertEquals("$at", Unpacked.Unreadable, AnswerPacking.unpack(answer.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }))
        }
    }

    @Test
    fun aStreamWithAnotherDictionaryOrNoneIsRefused() {
        val bytes = ByteArray(500) { it.toByte() }
        assertArrayEquals(bytes, inside(AnswerPacking.unpack(stream(bytes, dictionary))))
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(stream(bytes, null)))
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(stream(bytes, dictionary.copyOf(dictionary.size - 1))))
    }

    /** A few codes could hold megabytes. The room for the longest inside is all that is ever taken, so one byte more is refused. */
    @Test
    fun anAnswerThatUnpacksToMoreThanTheLongestInsideIsRefused() {
        assertEquals(AnswerInside.LONGEST, inside(AnswerPacking.unpack(AnswerPacking.pack(ByteArray(AnswerInside.LONGEST)))).size)
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(AnswerPacking.pack(ByteArray(AnswerInside.LONGEST + 1))))
        val bomb = AnswerPacking.pack(ByteArray(4 shl 20))
        assertTrue(bomb.size < AnswerCodes.LONGEST)
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(bomb))
    }

    @Test
    fun anAnswerLongerThanTheCodesHoldIsNotEvenUnpacked() {
        // Stored rather than shrunk, so that the stream is sound and only its length is wrong.
        val noise = ByteArray(AnswerCodes.LONGEST).also(random::nextBytes)
        val answer = AnswerPacking.pack(noise)
        assertTrue(answer.size > AnswerCodes.LONGEST)
        assertEquals(Unpacked.Unreadable, AnswerPacking.unpack(answer))
    }
}
