package org.visadahyu.datapavan.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** A photo of a code is gone on every path (the camera's intent and grant are Android's, seen on an emulator). */
class PhotoFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun photo(name: String, text: String = "photo", written: Long = 0) =
        File(temporary.root, name).apply { writeText(text) }.also { if (written > 0) it.setLastModified(written) }

    /** The name comes back from what Android kept for a page: it names a photo of ours, or no file at all. */
    @Test
    fun aNameIsOneOfOursOrNone() {
        assertTrue(PhotoFiles.NAME.matches("0123456789abcdef01234567.jpg"))
        for (name in listOf("", "a.jpg", "../0123456789abcdef01234567.jpg", "0123456789abcdef01234567.jpg/..", "0123456789ABCDEF01234567.jpg", "0123456789abcdef01234567xjpg")) {
            assertFalse(name, PhotoFiles.NAME.matches(name))
        }
    }

    @Test
    fun aPhotoIsReadOnceAndDeletedOnEveryPath() {
        assertEquals("photo", PhotoFiles.finish(photo("a.jpg"), taken = true) { it.readText() })
        assertNull("the camera was cancelled", PhotoFiles.finish(photo("b.jpg"), taken = false) { it.readText() })
        assertNull("the camera wrote nothing", PhotoFiles.finish(photo("c.jpg", ""), taken = true) { it.readText() })
        assertThrows(IOException::class.java) { PhotoFiles.finish(photo("d.jpg"), taken = true) { throw IOException("read") } }
        assertThrows(SecurityException::class.java) { PhotoFiles.abandon(photo("e.jpg")) { throw SecurityException("revoke") } }
        assertEquals(emptyList<String>(), temporary.root.list()?.toList())
    }

    @Test
    fun whatACrashLeftGoesButTheOneThatACameraMayStillWrite() {
        val kept = photo("kept.jpg")
        photo("left.jpg")
        PhotoFiles.deleteLeftovers(temporary.root, "kept.jpg")
        assertEquals(listOf("kept.jpg"), temporary.root.list()?.toList())
        kept.delete()

        val now = 1_798_700_000_000
        val young = photo("young.jpg", written = now - 60_000)
        val old = photo("old.jpg", written = now - 60_001)
        val ahead = photo("ahead.jpg", written = now + 5_000)
        PhotoFiles.deleteOlder(temporary.root, 60_000, now)
        assertTrue(young.exists())
        assertFalse(old.exists())
        assertFalse("a clock set back keeps nothing for ever", ahead.exists())
        // No folder yet.
        PhotoFiles.deleteOlder(File(temporary.root, "none"), 60_000, now)
    }
}
