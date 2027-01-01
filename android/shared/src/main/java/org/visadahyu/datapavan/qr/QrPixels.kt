package org.visadahyu.datapavan.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.LuminanceSource
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Finds and reads the QR code in a picture's pixels with ZXing's core library, within bounds, for both editions: the import of a
 * WireGuard configuration in Advanced's network part (ADR 0035, question 10), and the codes of a check from a second phone (ADR
 * 0071, decision 11). A picture is hostile input, so this runs only in an isolated process of each, which also bounds its time;
 * pure here, for the JVM tests, which draw their pictures with ZXing's own encoder.
 */
object QrPixels {
    /**
     * What a code holds: its [text], for one that was written as text, and its [bytes] as they were written, null for one that holds none,
     * as one of digits alone. The text of bytes is a guess at their characters, which changes some of them.
     */
    class Code(val text: String, val bytes: ByteArray?)

    /** The longest side a picture is read at: a QR code that fills a third of a photo still has some ten pixels a module. */
    const val TARGET = 2_048

    /** The most pixels read, after the picture is brought down to [TARGET]. */
    const val MAX_PIXELS = TARGET * TARGET

    /** The largest picture taken at all, before it is brought down: 16,384 pixels a side, a phone camera's largest. */
    const val MAX_SIDE = 16_384

    /**
     * The power of two a picture of [width] by [height] is brought down by to fit [TARGET], or null when it is
     * larger than [MAX_SIDE] a side or empty: such a picture is not read at all.
     */
    fun sampleSize(width: Int, height: Int): Int? {
        if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE) return null
        var size = 1
        while (width / size > TARGET || height / size > TARGET) size *= 2
        return size
    }

    /** Whether [pixels] hold a picture of [width] by [height] within the bounds, whole. */
    fun fits(pixels: IntArray, width: Int, height: Int): Boolean =
        width > 0 && height > 0 && width.toLong() * height <= MAX_PIXELS && pixels.size >= width * height

    /**
     * The QR code in [pixels], [width] by [height], as Android's `Bitmap.getPixels` gives them (ARGB), or null where there is
     * none that reads. The picture [fits]: the caller has looked. Where the caller knows how many modules a side the codes have that it
     * is there for, [sides] are they: a picture that none of the ways here reads is then tried by them too ([QrFrames]).
     */
    fun read(pixels: IntArray, width: Int, height: Int, sides: List<Int> = emptyList()): Code? {
        require(fits(pixels, width, height))
        val source = RGBLuminanceSource(width, height, pixels)
        // The usual way first, then for a code drawn light on dark (a screen in dark mode), then with the binarizer
        // that copes better with an evenly lit, low-contrast photo. Last, a picture that is the code alone, as a
        // screenshot or a saved image of one is, read as such, dark on light and the other way: ZXing's detector, which
        // looks for the code in a photo, misread about one clean configuration's code in a hundred (27 of 3,000 drawn
        // as WireGuard's app draws them, 2026-12-21; CI runs 45591465112 and 50533802716), and the code alone read
        // every one.
        val attempts = listOf<Pair<(LuminanceSource) -> BinaryBitmap, Map<DecodeHintType, Any>>>(
            { it: LuminanceSource -> BinaryBitmap(HybridBinarizer(it)) } to HINTS,
            { it: LuminanceSource -> BinaryBitmap(HybridBinarizer(it.invert())) } to HINTS,
            { it: LuminanceSource -> BinaryBitmap(GlobalHistogramBinarizer(it)) } to HINTS,
            { it: LuminanceSource -> BinaryBitmap(HybridBinarizer(it)) } to PURE,
            { it: LuminanceSource -> BinaryBitmap(HybridBinarizer(it.invert())) } to PURE,
        )
        for ((attempt, hints) in attempts) {
            val found = try {
                QRCodeReader().decode(attempt(source), hints)
            } catch (e: NotFoundException) {
                continue
            } catch (e: ChecksumException) {
                continue
            } catch (e: FormatException) {
                continue
            }
            val segments = found.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? Iterable<*>
            return Code(found.text, segments?.filterIsInstance<ByteArray>()?.reduceOrNull(ByteArray::plus))
        }
        return if (sides.isEmpty()) null else QrFrames.read(source, sides)
    }

    private val HINTS = mapOf<DecodeHintType, Any>(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    /** For a picture that is the code alone, with its margin: read from its corners, with no search for the code. */
    private val PURE = mapOf<DecodeHintType, Any>(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.PURE_BARCODE to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )
}
