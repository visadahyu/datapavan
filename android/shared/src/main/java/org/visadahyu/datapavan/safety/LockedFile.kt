package org.visadahyu.datapavan.safety

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A small file that both of Advanced's processes read and write (ADR 0047's switch, the PanicKit pin): Android's
 * preferences are not safe across processes (`LoggedApps`'s review C-rest 5), so it is a file of its own, read from
 * the disk at every read and never cached. A file beside it ([lock]) carries a lock across processes, shared for
 * reads and exclusive for writes, and a mutex orders the threads of one process, since a `FileLock` belongs to the
 * whole JVM. The file is written whole through [Io], `AtomicFile` on the phone, so that a crash leaves the old bytes or
 * the new.
 */
class LockedFile(private val file: File, private val lock: File, private val io: Io = Io.FILES) {
    /** How the bytes reach the disk: `AtomicFile` on the phone ([Atomic]), plain files and a rename in the JVM tests. */
    interface Io {
        fun read(file: File): ByteArray?

        fun write(file: File, bytes: ByteArray)

        fun delete(file: File)

        companion object {
            /** A new file beside it, flushed, then renamed onto it. */
            val FILES = object : Io {
                override fun read(file: File): ByteArray? = try {
                    if (file.isFile) file.readBytes() else null
                } catch (e: IOException) {
                    null
                }

                override fun write(file: File, bytes: ByteArray) {
                    file.parentFile?.mkdirs()
                    val fresh = File(file.parentFile, file.name + ".new")
                    FileOutputStream(fresh).use { out ->
                        out.write(bytes)
                        out.fd.sync()
                    }
                    Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                }

                override fun delete(file: File) {
                    file.delete()
                    File(file.parentFile, file.name + ".new").delete()
                }
            }
        }
    }

    /** The bytes as the disk holds them now, or null for none. */
    fun read(): ByteArray? = locked(shared = true) { io.read(file) }

    /** Writes [bytes] whole. */
    fun write(bytes: ByteArray) = locked(shared = false) { io.write(file, bytes) }

    /** Deletes the file. */
    fun delete() = locked(shared = false) { io.delete(file) }

    /** Reads the file, and writes what [change] makes of it, under one exclusive lock; null from [change] deletes it. */
    fun update(change: (ByteArray?) -> ByteArray?) = locked(shared = false) {
        val after = change(io.read(file))
        if (after == null) io.delete(file) else io.write(file, after)
    }

    private fun <T> locked(shared: Boolean, task: () -> T): T = synchronized(PROCESS) {
        lock.parentFile?.mkdirs()
        RandomAccessFile(lock, "rw").use { access ->
            access.channel.lock(0, Long.MAX_VALUE, shared).use { task() }
        }
    }

    private companion object {
        /** One mutex for every such file in the process: a `FileLock` is the JVM's, not a thread's. */
        val PROCESS = Any()
    }
}
