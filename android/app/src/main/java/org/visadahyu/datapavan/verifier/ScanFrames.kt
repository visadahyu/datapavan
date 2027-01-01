package org.visadahyu.datapavan.verifier

import android.os.SharedMemory
import android.system.OsConstants
import java.nio.ByteBuffer

/** The memory that a scan's frames go through, from the camera to the reader's process: the app writes it, and looks at nothing in it. */
internal interface FrameMemory {
    /** How many bytes it holds. */
    val room: Int

    /** Writes [rows] into it, from its first byte. */
    fun write(rows: ByteBuffer)

    /** Lets the reader's process see it, to be read alone. */
    fun giveTo(process: ISecondPhone)

    /** Overwrites what stands in it, for both processes, and lets it go. */
    fun wipe()
}

/** One frame in [memory], its brightness alone: a byte a pixel, a row every [stride]. */
internal class Frame(val memory: FrameMemory, val width: Int, val height: Int, val stride: Int)

/**
 * The one place of a scan's frames (ADR 0071, decision 11: no frame is kept). The camera's thread fills it and the reader's process reads it, never both at
 * once: what comes while one is read is let go, so the newest is the next. [close] wipes it, at once or as soon as the reader is done with it.
 */
internal class FrameSlot(private val make: (Int) -> FrameMemory = ::SharedFrames) : AutoCloseable {
    private var memory: FrameMemory? = null
    private var isRead = false
    private var isClosed = false

    /** Hands [rows], a frame of [width] by [height], to [read], which calls what it is given once the frame was read; or lets it go. */
    @Synchronized
    fun offer(rows: ByteBuffer, width: Int, height: Int, stride: Int, read: (Frame, () -> Unit) -> Unit) {
        if (isRead || isClosed) return
        val length = rows.remaining()
        val memory = memory?.takeIf { it.room >= length } ?: make(length).also {
            memory?.wipe()
            memory = it
        }
        memory.write(rows)
        isRead = true
        read(Frame(memory, width, height, stride), ::wasRead)
    }

    @Synchronized
    private fun wasRead() {
        isRead = false
        if (isClosed) wipe()
    }

    @Synchronized
    override fun close() {
        isClosed = true
        if (!isRead) wipe()
    }

    private fun wipe() {
        memory?.wipe()
        memory = null
    }
}

/** [FrameMemory] as Android shares it: once this app sees it, nobody else can ask for more than to read it. */
internal class SharedFrames(override val room: Int) : FrameMemory {
    private val memory = SharedMemory.create(null, room)
    private val seen = memory.mapReadWrite()

    init {
        check(memory.setProtect(OsConstants.PROT_READ))
    }

    override fun write(rows: ByteBuffer) {
        seen.clear()
        seen.put(rows)
    }

    override fun giveTo(process: ISecondPhone) = process.frames(memory)

    override fun wipe() {
        seen.clear()
        seen.put(ByteArray(room))
        SharedMemory.unmap(seen)
        memory.close()
    }
}
