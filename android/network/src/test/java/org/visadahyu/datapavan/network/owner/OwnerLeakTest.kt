package org.visadahyu.datapavan.network.owner

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.visadahyu.datapavan.network.owner.OwnerLeak.Reading

/**
 * Whether the phone's own code loses a descriptor at each question ([OwnerLeak]), over small DEX files of this project's
 * own (src/test/owner-dex, made by its build.sh): the bodies Google shipped, leaking and fixed, bodies a maker could have
 * written, and the files as a phone may hold them.
 */
class OwnerLeakTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun dex(name: String): ByteArray = Base64.getMimeDecoder().decode(
        checkNotNull(javaClass.getResourceAsStream("/owner-dex/$name.dex.txt")) { name }.readBytes(),
    )

    /** A services.jar of [entries], stored as Android 10's build stores them or [packed]. */
    private fun jar(vararg entries: Pair<String, ByteArray>, packed: Boolean = false): File {
        val file = File(folder.root, "services.jar")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                val entry = ZipEntry(name)
                if (!packed) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    /** A services.vdex as art's vdex_file.h of Android 10 lays it out; [section] "000" holds no code. */
    private fun vdex(vararg dexes: ByteArray, version: String = "021", section: String = "002"): File {
        val bytes = ByteBuffer.allocate(28 + 16 * dexes.size + 12 + dexes.sumOf { it.size + 8 }).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put("vdex$version\u0000$section\u0000".toByteArray())
        bytes.putInt(dexes.size).putInt(0).putInt(0).putInt(0)
        repeat(dexes.size) { bytes.putInt(0x1234) }
        if (section != "000") {
            bytes.putInt(dexes.sumOf { it.size }).putInt(0).putInt(0)
            for (dex in dexes) {
                bytes.putInt(0x55).put(dex)
                while (bytes.position() % 4 != 0) bytes.put(0)
            }
        }
        return File(folder.root, "services.vdex").also { it.writeBytes(bytes.array().copyOf(bytes.position())) }
    }

    private fun read(jar: File, vararg vdexes: File) = OwnerLeak.ofFiles(jar, vdexes.toList())

    private fun assertRead(reading: Reading, why: String, found: OwnerLeak.Found) =
        assertEquals(OwnerLeak.Found(reading, why), found)

    @Test
    fun googlesFirstBodyLeaksAndTheFixedOneCloses() {
        assertRead(Reading.LEAKS, "never-closes services.jar", read(jar("classes.dex" to dex("leaks"))))
        assertRead(Reading.CLOSES, "closes services.jar", read(jar("classes.dex" to dex("closes"))))
    }

    /** A body that is neither is never taken for either: closed by another name, inside a helper, only on a failure, or
     * one descriptor kept for all questions. */
    @Test
    fun anotherMakersBodyCannotBeTold() {
        assertRead(Reading.CANNOT_TELL, "another-body services.jar", read(jar("classes.dex" to dex("changed"))))
        assertRead(Reading.CANNOT_TELL, "another-helper services.jar", read(jar("classes.dex" to dex("closes-inside"))))
        assertRead(Reading.CANNOT_TELL, "another-body services.jar", read(jar("classes.dex" to dex("closes-late"))))
        assertRead(Reading.CANNOT_TELL, "another-body services.jar", read(jar("classes.dex" to dex("kept"))))
    }

    @Test
    fun theCodeIsFoundInAnyDexFileOfTheJar() {
        val other = without(dex("leaks"))
        assertRead(Reading.CLOSES, "closes services.jar", read(jar("classes.dex" to other, "classes2.dex" to dex("closes"))))
        assertRead(Reading.LEAKS, "never-closes services.jar", read(jar("classes.dex" to dex("leaks"), "classes2.dex" to other)))
        assertRead(Reading.CANNOT_TELL, "no-class services.jar", read(jar("classes.dex" to other)))
    }

    @Test
    fun aPackedJarIsUnpacked() {
        assertRead(Reading.LEAKS, "never-closes services.jar", read(jar("classes.dex" to dex("leaks"), packed = true)))
        assertRead(Reading.CLOSES, "closes services.jar", read(jar("classes.dex" to dex("closes"), packed = true)))
    }

    /** A build may move the code from the JAR to the .vdex beside it: then it is read there, and nowhere else. */
    @Test
    fun aStrippedJarIsReadInItsVdex() {
        val stripped = jar("META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\n".toByteArray())
        assertRead(Reading.LEAKS, "never-closes services.vdex", read(stripped, vdex(dex("leaks"))))
        assertRead(Reading.CLOSES, "closes services.vdex", read(stripped, vdex(without(dex("leaks")), dex("closes"))))
        assertRead(Reading.CANNOT_TELL, "no-code", read(stripped))
        assertRead(Reading.CANNOT_TELL, "no-code", read(stripped, vdex(section = "000")))
        assertRead(Reading.CANNOT_TELL, "unread-vdex", read(stripped, File(folder.root, "none.vdex")))
        assertRead(Reading.CANNOT_TELL, "broken-vdex services.vdex", read(stripped, vdex(dex("leaks"), version = "019")))
        // The JAR's own code comes first.
        assertRead(Reading.CLOSES, "closes services.jar", read(jar("classes.dex" to dex("closes")), vdex(dex("leaks"))))
    }

    @Test
    fun aFileThatIsNotThereCannotBeTold() {
        assertRead(Reading.CANNOT_TELL, "unread-jar", read(File(folder.root, "none.jar")))
    }

    /** Cut short anywhere, a file is never read as leaking or closing by what is left of it, and throws nothing. */
    @Test
    fun aFileCutShortCannotBeTold() {
        for (name in listOf("leaks", "closes")) {
            val whole = dex(name)
            for (length in 0 until whole.size) {
                val found = read(jar("classes.dex" to whole.copyOf(length)))
                assertRead(Reading.CANNOT_TELL, "broken-jar services.jar", found)
            }
            val file = jar("classes.dex" to whole).readBytes()
            for (length in 0 until file.size step 7) {
                val cut = File(folder.root, "cut.jar").apply { writeBytes(file.copyOf(length)) }
                assertEquals("cut at $length", Reading.CANNOT_TELL, read(cut).reading)
            }
        }
    }

    /**
     * One byte changed anywhere never ends in an exception, and a changed fixed body is never read as leaking: only a
     * change of the leaking body's own names or calls may read as anything else than what it is.
     */
    @Test
    fun aChangedFileThrowsNothingAndNeverAccusesAFixedBody() {
        val closes = dex("closes")
        for (at in closes.indices) {
            for (flip in listOf(0x01, 0x80, 0xff)) {
                val changed = closes.copyOf().also { it[at] = (it[at].toInt() xor flip).toByte() }
                val reading = judge(changed)
                assertTrue("byte $at changed by $flip reads $reading", reading != Reading.LEAKS)
            }
        }
        val leaks = dex("leaks")
        for (at in leaks.indices) {
            judge(leaks.copyOf().also { it[at] = (it[at].toInt() xor 0xff).toByte() })
        }
    }

    /** From Android 11 on the code is not read: Google closed the descriptor in every version since. */
    @Test
    fun aLaterAndroidIsNotRead() {
        val leaks = { OwnerLeak.Found(Reading.LEAKS, "read") }
        assertRead(Reading.CLOSES, "android-30", OwnerLeak.ofPhone(sdk = 30, read = leaks))
        assertRead(Reading.CLOSES, "android-37", OwnerLeak.ofPhone(sdk = 37, read = leaks))
        assertRead(Reading.LEAKS, "read", OwnerLeak.ofPhone(sdk = 29, read = leaks))
    }

    /** A packed JAR the process has no room for ends nothing: the phone cannot be told, and is read again at the next start. */
    @Test
    fun noRoomForTheCodeEndsNothing() {
        val found = OwnerLeak.ofPhone(sdk = 29) { throw OutOfMemoryError("a packed JAR") }
        assertEquals(Reading.CANNOT_TELL, found.reading)
        assertEquals("not kept as this phone's", false, found.kept)
        assertEquals(true, OwnerLeak.Found(Reading.CANNOT_TELL, "no-code services.jar").kept)
    }

    /** [dex] with the question's class named otherwise, as a DEX file that holds other classes. */
    private fun without(dex: ByteArray): ByteArray {
        val name = "Landroid/net/netlink/InetDiagMessage;".toByteArray()
        val at = (0..dex.size - name.size).first { start -> name.indices.all { dex[start + it] == name[it] } }
        return dex.copyOf().also { it[at + name.size - 2] = 'f'.code.toByte() }
    }

    private companion object {
        fun judge(dex: ByteArray): Reading = try {
            OwnerLeak.judge(listOf(Dex(ByteBuffer.wrap(dex)))).reading
        } catch (e: IllegalArgumentException) {
            Reading.CANNOT_TELL
        } catch (e: IndexOutOfBoundsException) {
            Reading.CANNOT_TELL
        } catch (e: java.nio.BufferUnderflowException) {
            Reading.CANNOT_TELL
        }
    }
}
