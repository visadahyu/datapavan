package org.visadahyu.datapavan.network

import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.ProviderException
import org.visadahyu.datapavan.network.tunnel.Opened
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.tunnel.Wrap

/**
 * One small file sealed whole under a key of its own ([Wrap]), as [SealedSettings] seals the settings: written beside the old one,
 * flushed, and renamed into place, so that it can be read meanwhile. Its caller writes it from one thread.
 */
internal class SealedFile(private val file: File, private val wrap: Wrap, private val part: Wrap.Part, private val disk: TunnelStore.Disk = TunnelStore.Disk.SYNCED) {
    private val fresh = File(file.parentFile, "${file.name}.new")

    /** Whether there is one, which can be asked of a locked phone too. */
    val exists: Boolean get() = file.isFile

    /** When it was last written, in milliseconds since 1970, which can be asked of a locked phone too; 0 where there is none. */
    var changed: Long
        get() = file.lastModified()
        set(at) {
            file.setLastModified(at)
        }

    /** What it holds, or why it cannot be opened now or ever; null where there is none. */
    fun read(): Opened? {
        if (!exists) return null
        val sealed = try {
            file.readBytes()
        } catch (e: IOException) {
            return Opened.Unavailable
        }
        return wrap.unwrap(0, part, sealed)
    }

    /** Whether [bytes] are in the file now, in place of what it held. */
    fun write(bytes: ByteArray): Boolean = try {
        file.parentFile?.mkdirs()
        disk.write(fresh, wrap.wrap(0, part, bytes))
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        true
    } catch (e: IOException) {
        failed(e)
    } catch (e: GeneralSecurityException) {
        failed(e)
    } catch (e: ProviderException) {
        failed(e)
    } catch (e: IllegalStateException) {
        // The Keystore gave an IV of another length (KeystoreWrap's check).
        failed(e)
    }

    /** The key first, so that nothing left in flash can be read whatever becomes of the file; whether the file is gone. */
    fun delete(): Boolean {
        wrap.destroy()
        fresh.delete()
        file.delete()
        return !exists
    }

    private fun failed(e: Exception): Boolean {
        // The kind of error alone: a message could quote what was being written.
        Log.w("NetworkSealed", "${file.name} was not written: ${e.javaClass.name}")
        fresh.delete()
        return false
    }
}
