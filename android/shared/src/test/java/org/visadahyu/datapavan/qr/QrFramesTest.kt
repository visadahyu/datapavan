package org.visadahyu.datapavan.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.visadahyu.datapavan.verifier.AnswerCodes
import org.visadahyu.datapavan.verifier.DrawnCodes
import org.visadahyu.datapavan.verifier.DrawnCodes.Size
import org.visadahyu.datapavan.verifier.MadeFrames
import org.visadahyu.datapavan.verifier.Question
import java.util.Random

/** A frame of a live camera: what reads, and what a person who aims is told where it does not. The frames are drawn; no camera gave one of them. */
class QrFramesTest {
    private val random = Random(72)
    private val sides = Size.entries.map { it.side }
    private fun bytes(length: Int) = ByteArray(length).also(random::nextBytes)
    private fun code(size: Size, bytes: ByteArray = bytes(if (size == Size.LARGE) AnswerCodes.LARGE else AnswerCodes.MEDIUM)) = requireNotNull(QrModules.bytes(bytes, size.version))

    private fun seen(frame: MadeFrames.Made, sides: List<Int> = this.sides) = QrFrames.read(frame.brightness, frame.width, frame.height, frame.stride, sides)

    @Test
    fun aCodeOfBothSizesReadsAtAnyTurnAndByteForByte() {
        assertEquals(listOf(97, 77), sides)
        for ((size, room) in listOf(Size.MEDIUM to AnswerCodes.MEDIUM, Size.LARGE to AnswerCodes.LARGE)) {
            for (turn in listOf(0.0, 33.0, 200.0)) for (module in listOf(3.5, 7.0)) {
                val written = bytes(room)
                val read = seen(MadeFrames.of(code(size, written), module, turn, random = random))
                assertArrayEquals("$size $turn $module", written, (read as QrFrames.Seen.Read).code.bytes)
            }
        }
    }

    /** What the sides are for: without them ZXing guesses, and of these frames it reads few. */
    @Test
    fun aCodeThatIsALittleBlurredReadsByItsSide() {
        val frames = (1..8).map { MadeFrames.of(code(Size.MEDIUM), 5.0, it * 41.0, blur = 1.5, random = random) }
        assertEquals(8, frames.count { seen(it) is QrFrames.Seen.Read })
        assertEquals(true, frames.count { seen(it, emptyList()) is QrFrames.Seen.Read } < 4)
    }

    /** One that is tilted, as a phone is that is held by hand: by the mark near its fourth corner. */
    @Test
    fun aCodeThatIsTiltedReads() {
        val frames = (1..8).map { MadeFrames.of(code(Size.MEDIUM), 6.0, it * 5.0, tilt = 0.15, random = random) }
        assertEquals(true, frames.count { seen(it) is QrFrames.Seen.Read } >= 6)
    }

    /**
     * A whole code that is far away, and so small and blurred, as a camera shows it: "Move closer", and not that there is none (the review of 2027-01-01, 1). One
     * that is smaller still looks like nothing, which the words for that allow for (SecondPhoneWordsTest).
     */
    @Test
    fun aCodeThatIsTooFarAwayIsSmall() {
        for (size in Size.entries) {
            val frames = (0 until 8).map { MadeFrames.of(code(size), 2.8, it * 4.0, blur = 1.3, random = random) }
            val seen = frames.map(::seen)
            assertEquals("$size: $seen", true, seen.count { it == QrFrames.Seen.Small } >= 6 && seen.none { it == QrFrames.Seen.Unsteady })
            assertEquals("$size: no nearer, and sharper, it reads", true, seen(MadeFrames.of(code(size), 2.8, 5.0, blur = 1.0, random = random)) is QrFrames.Seen.Read)
        }
    }

    /** At the distance that the page names a module has six pixels or more (ScanFramesTest), and there a good deal of blur costs nothing. */
    @Test
    fun aCodeAHandsLengthAwayReads() {
        for ((module, blur) in listOf(6.2 to 2.0, 7.0 to 2.5, 7.5 to 2.5)) for (size in Size.entries) {
            val frames = (0 until 4).map { MadeFrames.of(code(size), module, it * 7.0, blur = blur, random = random) }
            assertEquals("$size $module $blur", 4, frames.count { seen(it) is QrFrames.Seen.Read })
        }
    }

    /** One whose corners stand in the frame and whose inside is broken, as by a movement that no frame here can draw: closer, until it is large enough, and then still. */
    @Test
    fun aCodeThatIsBrokenIsSmallAndThenUnsteady() {
        for (size in Size.entries) {
            for ((module, expected) in listOf(3.0 to QrFrames.Seen.Small, 4.0 to QrFrames.Seen.Small, 6.0 to QrFrames.Seen.Unsteady, 7.5 to QrFrames.Seen.Unsteady)) {
                for (turn in listOf(0.0, 12.0)) assertEquals("$size $module $turn", expected, seen(MadeFrames.of(code(size), module, turn, broken = true, random = random)))
            }
        }
    }

    /** Nobody is told to hold still over a carpet. */
    @Test
    fun whatIsNoCodeIsNothing() {
        for (frame in listOf(MadeFrames.plain(200), MadeFrames.plain(0)) + (2..25 step 2).flatMap { MadeFrames.textures(it, random) }) assertEquals(QrFrames.Seen.Nothing, seen(frame))
    }

    /** Another code is read too, so that the page can say that it is another: the question's own, and one of anything. */
    @Test
    fun anotherCodeIsReadAsWhatItIs() {
        val question = Question.ask()
        assertEquals(question.digits, (seen(MadeFrames.of(DrawnCodes.of(question), 9.0, 10.0, random = random)) as QrFrames.Seen.Read).code.text)
        val address = "https://example.org/a-page"
        assertEquals(address, (seen(MadeFrames.of(QrModules.text(address), 9.0, 10.0, random = random)) as QrFrames.Seen.Read).code.text)
    }

    /** A photo's reader tries its own ways first and then the codes' sides, where it is told them: an import of anything else tells it none. */
    @Test
    fun aPhotoIsReadByTheSidesToo() {
        val photos = (1..6).map { at ->
            val written = bytes(AnswerCodes.MEDIUM)
            written to MadeFrames.of(code(Size.MEDIUM, written), 5.0, at * 41.0, blur = 1.5, random = random)
        }
        fun read(sides: List<Int>) = photos.count { (written, frame) -> photo(frame, sides)?.bytes?.contentEquals(written) == true }
        assertEquals(6, read(sides))
        assertEquals(true, read(emptyList()) < 4)
        val digits = photo(MadeFrames.of(DrawnCodes.of(Question.ask()), 6.0, 20.0, blur = 2.0, random = random), listOf(DrawnCodes.QUESTION_SIDE))
        assertEquals(DrawnCodes.QUESTION_SIDE, DrawnCodes.of(Question.ask()).size)
        assertEquals(24, digits?.text?.length)
        // A picture that holds no code holds none by its sides either.
        for (frame in MadeFrames.textures(7, random) + MadeFrames.plain(90)) assertNull(photo(frame, sides + DrawnCodes.QUESTION_SIDE))
    }

    private fun photo(frame: MadeFrames.Made, sides: List<Int>) =
        QrPixels.read(IntArray(frame.width * frame.height) { (frame.brightness[it].toInt() and 0xff) * 0x010101 or (0xff shl 24) }, frame.width, frame.height, sides)

    /** What the camera leaves between two rows is no part of the picture. */
    @Test
    fun aRowMayBeLongerThanThePicture() {
        val written = bytes(AnswerCodes.LARGE)
        val made = MadeFrames.of(code(Size.LARGE, written), 5.0, 3.0, random = random, spare = 64)
        assertEquals(made.width + 64, made.stride)
        assertArrayEquals(written, (seen(made) as QrFrames.Seen.Read).code.bytes)
    }

    @Test
    fun aFrameIsHeldToItsBounds() {
        assertEquals(1_920 * 1_080, QrFrames.length(1_920, 1_080, 1_920))
        assertEquals("the last row ends with the picture", 2_048 * 1_079 + 1_920, QrFrames.length(1_920, 1_080, 2_048))
        for ((width, height, stride) in listOf(
            Triple(0, 10, 10), Triple(10, 0, 10), Triple(-1, 10, 10), Triple(10, 10, 9), Triple(10, 10, QrPixels.MAX_SIDE + 1), Triple(10, QrPixels.MAX_SIDE + 1, 10), Triple(2_048, 2_049, 2_048),
            Triple(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE),
        )) assertNull("$width $height $stride", QrFrames.length(width, height, stride))
        assertThrows(IllegalArgumentException::class.java) { QrFrames.read(ByteArray(99), 10, 10, 10, sides) }
        assertThrows(IllegalArgumentException::class.java) { QrFrames.read(ByteArray(99), 0, 10, 10, sides) }
    }
}
