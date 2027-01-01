package org.visadahyu.datapavan.qr

import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.ResultPoint
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.GridSampler
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.PerspectiveTransform
import com.google.zxing.multi.qrcode.detector.MultiFinderPatternFinder
import com.google.zxing.qrcode.decoder.Decoder
import com.google.zxing.qrcode.detector.Detector
import com.google.zxing.qrcode.detector.FinderPatternInfo
import kotlin.math.abs

/**
 * Reads the QR code in one frame of a live camera with ZXing's core library, and where there is one that does not read says what a person who aims the
 * camera can do (ADR 0071, decision 11 and unit 2b). A frame is hostile input as a picture is ([QrPixels]), so this runs only in an isolated process, which also
 * bounds its time; pure here, for the JVM tests.
 *
 * Unlike a photo's reader it knows how many modules a side the codes have that it is there for. ZXing guesses that from the corners, and a guess that is two in
 * a hundred off reads nothing: of drawn frames of our denser code, five pixels a module, a little blurred, its own way read 1 in 10 and this one all
 * (2027-01-01). Another code is read by ZXing's guess, so that the page can say that it is another.
 */
object QrFrames {
    sealed interface Seen {
        class Read(val code: QrPixels.Code) : Seen

        /** No QR code, or too little of one to tell. */
        data object Nothing : Seen

        /** One that does not read, each of its modules so few pixels wide that moving closer helps. */
        data object Small : Seen

        /** One that does not read and is large enough: the phone moves, or the picture is not sharp yet. */
        data object Unsteady : Seen
    }

    /** Under so many pixels a module a code that does not read is called small: from there on one reads that is a little blurred (drawn frames, 2027-01-01). */
    const val SMALL = 5f

    /** The most sets of three corners that are tried: a page shows one code, and what is around it may look like corners too. */
    private const val MOST = 4

    /** How many bytes a frame of [width] by [height] takes, a row every [stride] bytes and the last one no longer than it is; null where it is none within the bounds of [QrPixels]. */
    fun length(width: Int, height: Int, stride: Int): Int? = when {
        width <= 0 || height <= 0 || stride !in width..QrPixels.MAX_SIDE || height > QrPixels.MAX_SIDE -> null
        stride.toLong() * height > QrPixels.MAX_PIXELS -> null
        else -> stride * (height - 1) + width
    }

    /** What stands in a frame of [width] by [height], by its brightness alone: a byte a pixel, a row every [stride]. [sides] are the codes' that it is there for, in modules. */
    fun read(brightness: ByteArray, width: Int, height: Int, stride: Int, sides: List<Int>): Seen {
        require((length(width, height, stride) ?: Int.MAX_VALUE) <= brightness.size)
        val whole = PlanarYUVLuminanceSource(brightness, stride, height, 0, 0, width, height, false)
        val seen = seen(listOf(HybridBinarizer(whole), GlobalHistogramBinarizer(whole)), sides, drawn = 1)
        if (seen != Seen.Nothing) return seen
        // ZXing finds no corners whose rings are some three pixels wide and a little blurred. Drawn twice as large it does, and the code is told as small: that it is
        // there, a person who aims by words alone has to know first. In the middle alone, where whoever aims has it, and since this takes as long as the frame itself.
        val middle = twice(brightness, width, height, stride)
        return try {
            seen(listOf(HybridBinarizer(PlanarYUVLuminanceSource(middle, width / 2 * 2, height / 2 * 2, 0, 0, width / 2 * 2, height / 2 * 2, false))), sides, drawn = 2)
        } finally {
            middle.fill(0)
        }
    }

    /** The code in a [picture] by the [sides] that it may have, or null: for a photo, which [QrPixels] tried in its own ways before. */
    internal fun read(picture: LuminanceSource, sides: List<Int>): QrPixels.Code? =
        (seen(listOf(HybridBinarizer(picture), GlobalHistogramBinarizer(picture)), sides, drawn = 1) as? Seen.Read)?.code

    /** What stands in a picture by each of the [ways] to part its light from its dark, in turn; it is [drawn] so many times larger than the frame is. */
    private fun seen(ways: List<Binarizer>, sides: List<Int>, drawn: Int): Seen {
        var seen: Seen = Seen.Nothing
        for (way in ways) {
            try {
                val picture = BinaryBitmap(way).blackMatrix
                for (corners in MultiFinderPatternFinder(picture, null).findMulti(HINTS).take(MOST)) {
                    Grids(picture, corners).all(sides).firstNotNullOfOrNull(::decoded)?.let { return Seen.Read(it) }
                    if (seen == Seen.Nothing) module(corners)?.let { seen = if (it / drawn < SMALL) Seen.Small else Seen.Unsteady }
                }
            } catch (_: ReaderException) {
                // No corners: the next way, or the next frame.
            }
        }
        return seen
    }

    /** The middle half of a frame, in both directions, twice as large: what lies between two pixels is halfway between them. */
    private fun twice(brightness: ByteArray, width: Int, height: Int, stride: Int): ByteArray {
        val (across, down) = width / 2 to height / 2
        val made = ByteArray(4 * across * down)
        for (y in 0 until 2 * down) {
            val row = (height / 4 + y / 2) * stride + width / 4
            val next = if (y % 2 == 0) row else row + stride
            for (x in 0 until across) {
                val here = (brightness[row + x].toInt() and 0xff) + (brightness[next + x].toInt() and 0xff)
                val beside = (brightness[row + x + 1].toInt() and 0xff) + (brightness[next + x + 1].toInt() and 0xff)
                made[2 * (y * across + x)] = (here / 2).toByte()
                made[2 * (y * across + x) + 1] = ((here + beside) / 4).toByte()
            }
        }
        return made
    }

    private fun decoded(grid: BitMatrix): QrPixels.Code? = try {
        Decoder().decode(grid, HINTS).let { QrPixels.Code(it.text, it.byteSegments?.reduceOrNull(ByteArray::plus)) }
    } catch (_: ReaderException) {
        null
    }

    /** The modules between three corners of a code, by each way to lay a grid over them. */
    private class Grids(private val picture: BitMatrix, private val corners: FinderPatternInfo) : Detector(picture) {
        /** For a code of each of [sides], then for one of ZXing's own guess; each made as it is asked for. */
        fun all(sides: List<Int>): Sequence<BitMatrix> = sequence {
            for (side in sides) for (grid in listOf(::byAlignment, ::square)) laid { grid(side) }?.let { yield(it) }
            laid { processFinderPatternInfo(corners).bits }?.let { yield(it) }
        }

        private fun laid(grid: () -> BitMatrix): BitMatrix? = try {
            grid()
        } catch (_: ReaderException) {
            null
        }

        /** By the small mark near the fourth corner, which tells how the code is tilted. */
        private fun byAlignment(side: Int): BitMatrix {
            val across = corners.topRight.x - corners.topLeft.x to corners.topRight.y - corners.topLeft.y
            val down = corners.bottomLeft.x - corners.topLeft.x to corners.bottomLeft.y - corners.topLeft.y
            val module = (ResultPoint.distance(corners.topLeft, corners.topRight) + ResultPoint.distance(corners.topLeft, corners.bottomLeft)) / 2 / (side - 7)
            // Three modules nearer than the corner would be, and looked for around there, wider each time.
            val share = 1 - 3f / (side - 7)
            val x = (corners.topLeft.x + share * (across.first + down.first)).toInt()
            val y = (corners.topLeft.y + share * (across.second + down.second)).toInt()
            for (around in listOf(4f, 8f, 16f)) {
                try {
                    return sampled(side, side - 6.5f, findAlignmentInRegion(module, x, y, around))
                } catch (_: NotFoundException) {
                    continue
                }
            }
            throw NotFoundException.getNotFoundInstance()
        }

        /** As if the code stood flat before the camera. */
        private fun square(side: Int): BitMatrix = sampled(
            side, side - 3.5f,
            ResultPoint(corners.topRight.x - corners.topLeft.x + corners.bottomLeft.x, corners.topRight.y - corners.topLeft.y + corners.bottomLeft.y),
        )

        /** The grid of [side] modules in which the fourth point stands at [fourth] across and down, and in the picture at [point]. */
        private fun sampled(side: Int, fourth: Float, point: ResultPoint): BitMatrix {
            val last = side - 3.5f
            val toPicture = PerspectiveTransform.quadrilateralToQuadrilateral(
                3.5f, 3.5f, last, 3.5f, fourth, fourth, 3.5f, last,
                corners.topLeft.x, corners.topLeft.y, corners.topRight.x, corners.topRight.y, point.x, point.y, corners.bottomLeft.x, corners.bottomLeft.y,
            )
            return GridSampler.getInstance().sampleGrid(picture, side, side, toPicture)
        }
    }

    /**
     * How many pixels a module of the code is wide whose [corners] these are, or null where they are no code's: in a picture of anything else three marks may
     * pass for corners, and nobody is to be told to hold still over a carpet. A code's stand in a square, a little askew, and are of one size.
     */
    private fun module(corners: FinderPatternInfo): Float? {
        val down = ResultPoint.distance(corners.topLeft, corners.bottomLeft)
        val across = ResultPoint.distance(corners.topLeft, corners.topRight)
        val slope = ResultPoint.distance(corners.bottomLeft, corners.topRight)
        val sizes = listOf(corners.topLeft, corners.topRight, corners.bottomLeft).map { it.estimatedModuleSize }
        val isSquare = down in across * 0.7f..across * 1.4f && abs(slope * slope / (down * down + across * across) - 1) < 0.25f
        return sizes.average().toFloat().takeIf { isSquare && sizes.max() < sizes.min() * 1.6f }
    }

    private val HINTS = mapOf<DecodeHintType, Any>(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
}
