package org.visadahyu.datapavan.qr

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder

/**
 * A QR code to draw: [size] modules a side, without its margin, which is [MARGIN] light modules on each side. Always dark on
 * light, whatever the theme, and never mirrored in a language that is written from right to left (ADR 0071, decision 3).
 */
class QrModules private constructor(private val matrix: ByteMatrix) {
    val size: Int get() = matrix.width

    /** Whether the module in column [x], from the left, and row [y], from the top, is dark. */
    fun isDark(x: Int, y: Int): Boolean = matrix[x, y] == 1.toByte()

    /**
     * The code as a picture's pixels (ARGB), [scale] pixels a module, with its margin, and how many pixels a side it has: for a
     * check without a screen, and the tests.
     */
    fun pixels(scale: Int): Pair<IntArray, Int> {
        val side = (size + 2 * MARGIN) * scale
        return IntArray(side * side) { at ->
            val x = at % side / scale - MARGIN
            val y = at / side / scale - MARGIN
            if (x in 0 until size && y in 0 until size && isDark(x, y)) DARK else LIGHT
        } to side
    }

    companion object {
        /** The light border that the standard asks for, in modules. */
        const val MARGIN = 4
        const val DARK = 0xff000000.toInt()
        const val LIGHT = 0xffffffff.toInt()

        /** [text] in the smallest code that holds it at error correction M; digits alone are packed as digits. */
        fun text(text: String): QrModules = encode(text, emptyMap())

        /**
         * [bytes] in a code of just [version] at error correction M, as they are, so that several codes are of one size; null where they
         * do not fit. ZXing takes text: each byte is given as the character of its number, which is how it writes text that says nothing
         * of its characters. Naming that set would add a header, and make the room two bytes smaller.
         */
        fun bytes(bytes: ByteArray, version: Int): QrModules? = try {
            encode(String(bytes, Charsets.ISO_8859_1), mapOf(EncodeHintType.QR_VERSION to version))
        } catch (_: com.google.zxing.WriterException) {
            null
        }

        private fun encode(text: String, hints: Map<EncodeHintType, Any>) = QrModules(Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix)
    }
}
