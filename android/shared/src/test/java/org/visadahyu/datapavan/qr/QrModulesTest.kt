package org.visadahyu.datapavan.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes
import java.util.Random

/** What is written into a QR code is what is read out of its picture, byte for byte. */
class QrModulesTest {
    private val random = Random(71)

    private fun read(code: QrModules, scale: Int = 3, turned: (Int) -> Int = { it }): ByteArray? {
        val (pixels, side) = code.pixels(scale)
        return QrPixels.read(IntArray(pixels.size) { turned(pixels[it]) }, side, side)?.bytes
    }

    /** ZXing hands on what a code holds as text, and guesses in which characters: bytes from 128 on, zeros and line ends are where that goes wrong. */
    @Test
    fun everyByteComesBackAsItWas() {
        val all = ByteArray(256) { it.toByte() }
        for (bytes in listOf(all, all.reversedArray(), ByteArray(256) { -1 }, ByteArray(256), all + all.copyOf(156))) {
            for (version in listOf(15, 20)) {
                val code = requireNotNull(QrModules.bytes(bytes, version))
                assertEquals(17 + 4 * version, code.size)
                assertArrayEquals(bytes, read(code))
            }
        }
        // Each byte alone, too, at the front of others, where it would choose the guess.
        for (byte in 0..255) {
            val bytes = byteArrayOf('D'.code.toByte(), 'V'.code.toByte(), 1, byte.toByte(), byte.toByte())
            assertArrayEquals("$byte", bytes, read(requireNotNull(QrModules.bytes(bytes, 5))))
        }
    }

    /** The two sizes hold just what [AnswerCodes] says of them. */
    @Test
    fun aCodeHoldsWhatItsVersionHoldsAndNoByteMore() {
        for ((room, version) in listOf(AnswerCodes.MEDIUM to 20, AnswerCodes.LARGE to 15)) {
            val full = ByteArray(room).also(random::nextBytes)
            assertArrayEquals(full, read(requireNotNull(QrModules.bytes(full, version))))
            assertNull(QrModules.bytes(full + 0, version))
        }
    }

    @Test
    fun digitsAreASmallCodeAndReadAsText() {
        val digits = "112345012345678901234520"
        val code = QrModules.text(digits)
        assertEquals(21, code.size)
        val (pixels, side) = code.pixels(4)
        val read = QrPixels.read(pixels, side, side)
        assertEquals(digits, read?.text)
        assertNull(read?.bytes)
    }

    /** ZXing's detector misreads about one clean code in a hundred; read as the code alone, each comes back (ADR 0035, question 10). */
    @Test
    fun manyCodesAllComeBackLightOnDarkToo() {
        repeat(150) { at ->
            val bytes = ByteArray(if (at % 2 == 0) AnswerCodes.MEDIUM else 300).also(random::nextBytes)
            val code = requireNotNull(QrModules.bytes(bytes, 20))
            assertArrayEquals("$at", bytes, read(code, scale = 2 + at % 3, turned = { if (at % 5 == 0) it xor 0xffffff else it }))
        }
    }

    @Test
    fun aPictureHasItsMarginAndTheCodeInTheRightPlace() {
        val code = QrModules.text("1")
        val (pixels, side) = code.pixels(2)
        assertEquals((code.size + 8) * 2, side)
        // Light to the last module of the margin, then the dark corner of the first finder pattern, in three corners and not the fourth.
        fun dark(x: Int, y: Int) = pixels[y * side + x] == QrModules.DARK
        assertTrue((0 until side).none { dark(it, 7) || dark(7, it) || dark(it, side - 8) || dark(side - 8, it) })
        assertEquals(listOf(true, true, true), listOf(8 to 8, side - 9 to 8, 8 to side - 9).map { (x, y) -> dark(x, y) })
        assertTrue(code.isDark(0, 0) && code.isDark(code.size - 1, 0) && code.isDark(0, code.size - 1))
        assertNotNull(QrPixels.read(pixels, side, side))
    }

    @Test
    fun whatIsNoPictureOfACodeGivesNone() {
        assertNull(QrPixels.read(IntArray(300 * 300) { QrModules.LIGHT }, 300, 300))
        assertNull(QrPixels.read(IntArray(300 * 300) { random.nextInt() }, 300, 300))
        assertEquals(false, QrPixels.fits(IntArray(10), 100, 100))
        assertEquals(false, QrPixels.fits(IntArray(0), 0, 0))
        assertEquals(false, QrPixels.fits(IntArray(1), QrPixels.TARGET + 1, QrPixels.TARGET + 1))
    }
}
