package org.visadahyu.datapavan.audit

import java.io.File
import java.io.IOException

/**
 * The proofs the user imported that hold for a file on this phone (ADR 0062, decision 5), beside the imported data pack in
 * app-private storage that backups exclude, so that none need be imported again. A proof says only which version is
 * installed, which the phone shows anyway: ADR 0047's profile and its wipes keep it as they keep packs. No verdict is
 * kept: each is read again when the page opens.
 */
internal class ProofStore(private val directory: File) {
    /** A proof or a list of proofs as it was imported. */
    class Kept(val file: File, val text: ByteArray)

    /** Every proof kept, the one kept last first. */
    fun all(): List<Kept> = files().mapNotNull { file ->
        try {
            file.takeIf { it.length() <= MAX_BYTES }?.let { Kept(it, it.readBytes()) }
        } catch (_: IOException) {
            null
        }
    }

    /** Keeps [text], through a temporary file, so that a crash leaves it whole or not at all. The oldest go beyond [MAX_KEPT]. */
    fun keep(text: ByteArray, now: Long = System.currentTimeMillis()): Boolean {
        val target = File(directory, "$PREFIX${InstalledFile.sha256(text.inputStream())}")
        try {
            directory.mkdirs()
            val temporary = File(directory, "proof.tmp")
            temporary.writeBytes(text)
            if (!temporary.renameTo(target)) return false
            target.setLastModified(now)
        } catch (_: IOException) {
            return false
        }
        files().drop(MAX_KEPT).forEach(File::delete)
        return true
    }

    fun drop(kept: Kept) {
        kept.file.delete()
    }

    private fun files(): List<File> =
        directory.listFiles { file -> file.name.startsWith(PREFIX) }.orEmpty().sortedByDescending { it.lastModified() }

    companion object {
        private const val PREFIX = "proof-"

        /** One for each file on the phone that can have one, with room for a list or two. */
        const val MAX_KEPT = 8

        /** As the engine reads a list of proofs at most. */
        const val MAX_BYTES = 4 shl 20
    }
}
