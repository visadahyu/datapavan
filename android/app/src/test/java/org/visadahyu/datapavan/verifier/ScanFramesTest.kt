package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** The one place of a scan's frames: never written while it is read, and wiped as the scan ends. */
class ScanFramesTest {
    private val events = mutableListOf<String>()

    /** Memory as Android shares it, seen from both sides. */
    private inner class Made(override val room: Int) : FrameMemory {
        val seen = ByteArray(room)
        var isGone = false

        override fun write(rows: ByteBuffer) {
            assertTrue("written after the end", !isGone)
            rows.get(seen, 0, rows.remaining())
            events += "write ${seen.toList()}"
        }

        override fun giveTo(process: ISecondPhone) = Unit

        override fun wipe() {
            seen.fill(0)
            isGone = true
            events += "wipe"
        }
    }

    private val made = mutableListOf<Made>()
    private val slot = FrameSlot { room -> Made(room).also(made::add) }
    private val read = mutableListOf<Pair<Frame, () -> Unit>>()
    private fun offer(vararg rows: Byte) = slot.offer(ByteBuffer.wrap(rows), 2, 1, 3) { frame, done -> read += frame to done }

    @Test
    fun `a frame that comes while one is read is let go, and the memory is written over`() {
        offer(1, 2, 3)
        val (frame, done) = read.single()
        assertSame(made.single(), frame.memory)
        assertEquals(Triple(2, 1, 3), Triple(frame.width, frame.height, frame.stride))
        offer(4, 5, 6)
        assertEquals("the reader reads what it was given", listOf("write [1, 2, 3]"), events)
        done()
        offer(7, 8)
        assertEquals(2, read.size)
        assertSame("one memory for all", made.single(), read.last().first.memory)
        assertEquals("write [7, 8, 3]", events.last())
        // One that needs more room gets another, and the first goes.
        read.last().second()
        offer(1, 2, 3, 4)
        assertNotSame(made[0], read.last().first.memory)
        assertEquals(listOf(3, 4), made.map { it.room })
        assertEquals(listOf(true, false), made.map { it.isGone })
    }

    @Test
    fun `the end wipes the memory, and waits for the reader alone`() {
        offer(1, 2, 3)
        slot.close()
        assertEquals("it is read just now", false, made.single().isGone)
        read.single().second()
        assertTrue(made.single().isGone && made.single().seen.all { it == 0.toByte() })
        offer(4, 5, 6)
        assertEquals("nothing after the end", 1 to 1, read.size to made.size)
        slot.close()
        assertEquals(1, events.count { it == "wipe" })
        // Nothing is read: at once. And a scan without a frame has nothing to wipe.
        val idle = FrameSlot { room -> Made(room).also(made::add) }
        idle.offer(ByteBuffer.wrap(byteArrayOf(9)), 1, 1, 1) { _, done -> done() }
        idle.close()
        assertTrue(made.last().isGone)
        FrameSlot { throw AssertionError("no frame came") }.close()
    }

    @Test
    fun `the camera's size is the best for a square code that every camera gives`() {
        val phone = listOf(4_000 to 3_000, 1_920 to 1_440, 1_920 to 1_080, 1_440 to 1_080, 1_280 to 960, 1_280 to 720, 640 to 480, 176 to 144)
        assertEquals("as high as the widest, and no wider than it has to be", 1_440 to 1_080, ScanCamera.best(phone))
        assertEquals(1_080 to 1_080, ScanCamera.best(phone + (1_080 to 1_080)))
        assertEquals(1_920 to 1_080, ScanCamera.best(listOf(1_920 to 1_080, 640 to 480)))
        assertEquals("a sensor that stands upright", 1_080 to 1_440, ScanCamera.best(listOf(1_080 to 1_440, 480 to 640)))
        assertEquals(null, ScanCamera.best(listOf(4_000 to 3_000, 0 to 0)))
        assertEquals(null, ScanCamera.best(emptyList()))
    }

    @Test
    fun `the picture has the shape on the screen that it has in the hand`() {
        // A phone's sensor lies on its side in it; a laptop's stands upright.
        val phone = ScanCamera("0", 1_440, 1_080, turned = 90, focuses = null)
        assertEquals(listOf(.75f, 4 / 3f, .75f, 4 / 3f), listOf(0, 90, 180, 270).map(phone::aspect))
        assertEquals(listOf(4 / 3f, .75f), listOf(0, 90).map(phone.copy(turned = 0)::aspect))
        assertEquals(.75f, phone.copy(turned = 270).aspect(0))
    }
}
