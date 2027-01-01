package org.visadahyu.datapavan.verifier

import org.visadahyu.datapavan.qr.QrModules
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Frames as a live camera gives them, drawn: a code on a grey ground, turned, tilted, blurred and with noise; or anything but a code. */
internal object MadeFrames {
    class Made(val brightness: ByteArray, val width: Int, val height: Int, val stride: Int)

    private const val WIDTH = 1_440
    private const val HEIGHT = 1_080

    /**
     * [code] in the middle, each module [module] pixels wide, turned by [turn] degrees; [tilt] is by how much the lower edge of the frame is nearer than the
     * upper one, [blur] how far a point spreads, in pixels. [broken], its corners stand and the rest is another code's. [spare] bytes follow each row.
     */
    fun of(code: QrModules, module: Double, turn: Double, blur: Double = 0.7, tilt: Double = 0.0, broken: Boolean = false, random: Random, spare: Int = 0): Made {
        val (ca, sa) = cos(Math.toRadians(turn)) to sin(Math.toRadians(turn))
        val whole = code.size + 2 * QrModules.MARGIN
        require(module * whole * (abs(ca) + abs(sa)) < HEIGHT) { "the code is larger than the frame" }
        val mixed = if (broken) BooleanArray(code.size * code.size) { random.nextBoolean() } else null
        fun isDark(x: Int, y: Int): Boolean {
            val atCorner = (x < 9 || x >= code.size - 9) && (y < 9 || y >= code.size - 9) && !(x > 9 && y > 9)
            return if (mixed == null || atCorner) code.isDark(x, y) else mixed[y * code.size + x]
        }
        fun light(x: Double, y: Double): Float {
            val near = 1 + tilt * (y - HEIGHT / 2.0) / HEIGHT
            val (dx, dy) = (x - WIDTH / 2.0) / near to (y - HEIGHT / 2.0) / near
            val column = floor((dx * ca + dy * sa) / module + whole / 2.0).toInt() - QrModules.MARGIN
            val row = floor((-dx * sa + dy * ca) / module + whole / 2.0).toInt() - QrModules.MARGIN
            val rim = -QrModules.MARGIN until code.size + QrModules.MARGIN
            if (column !in rim || row !in rim) return 90f
            return if (column in 0 until code.size && row in 0 until code.size && isDark(column, row)) 30f else 220f
        }
        val sharp = FloatArray(WIDTH * HEIGHT) { at ->
            val (x, y) = at % WIDTH to at / WIDTH
            (light(x + .25, y + .25) + light(x + .75, y + .25) + light(x + .25, y + .75) + light(x + .75, y + .75)) / 4
        }
        val seen = spread(spread(sharp, blur, 1, 0), blur, 0, 1)
        return rows(WIDTH + spare, random) { x, y -> seen[y * WIDTH + x] + random.nextGaussian() * 6 }
    }

    private fun spread(from: FloatArray, by: Double, dx: Int, dy: Int): FloatArray {
        val reach = ceil(3 * by).toInt()
        val share = FloatArray(2 * reach + 1) { exp(-(it - reach) * (it - reach) / (2 * by * by)).toFloat() }
        val sum = share.sum()
        return FloatArray(from.size) { at ->
            val (x, y) = at % WIDTH to at / WIDTH
            var light = 0f
            for (i in -reach..reach) light += share[i + reach] * from[(y + i * dy).coerceIn(0, HEIGHT - 1) * WIDTH + (x + i * dx).coerceIn(0, WIDTH - 1)]
            light / sum
        }
    }

    fun plain(light: Int): Made = rows(WIDTH, Random(0)) { _, _ -> light.toDouble() }

    /** A carpet of squares, one of waves, and one of slanting bars, of [grain] pixels. */
    fun textures(grain: Int, random: Random): List<Made> {
        val squares = BooleanArray(WIDTH * HEIGHT) { random.nextBoolean() }
        return listOf<(Int, Int) -> Double>(
            { x, y -> if (squares[y / grain * WIDTH + x / grain]) 200.0 else 40.0 },
            { x, y -> 128 + 90 * sin(x / grain.toDouble()) * cos(y / grain.toDouble()) },
            { x, y -> if ((x / grain + y / grain) % 3 == 0) 220.0 else 60.0 },
        ).map { light -> rows(WIDTH, random) { x, y -> light(x, y) + random.nextInt(20) } }
    }

    private fun rows(stride: Int, random: Random, light: (Int, Int) -> Double): Made {
        val bytes = ByteArray(stride * (HEIGHT - 1) + WIDTH).also(random::nextBytes)
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) bytes[y * stride + x] = light(x, y).roundToInt().coerceIn(0, 255).toByte()
        return Made(bytes, WIDTH, HEIGHT, stride)
    }
}
