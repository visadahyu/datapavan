package org.visadahyu.datapavan.verifier

import android.content.Context
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.core.NativePacks
import org.visadahyu.datapavan.datapack.DataPack
import org.visadahyu.datapavan.datapack.DataPackStore
import java.io.IOException

/**
 * This phone's own lists for the check of another one, as the data pack's files hold them: the isolated process has no way to the
 * pack, so it is handed them.
 */
internal class PhoneLists(val attestation: AttestationChain.Files, val apps: ByteArray, val signers: ByteArray) {
    init {
        // They go through the binder in one call, whose room is one mebibyte for the whole process.
        val size = attestation.roots.size + attestation.revoked.size + (attestation.source?.size ?: 0) + apps.size + signers.size
        if (size > LONGEST) throw IOException("the lists of $size bytes are too long to hand over")
    }

    companion object {
        /** Half of what a binder call carries. The lists of the last day of 2026 are 72 KB, most of it the withdrawn keys; a test warns long before they reach this. */
        const val LONGEST = 512 * 1024

        /** Throws an IOException where the pack lacks one of them. */
        fun read(context: Context): PhoneLists = DataPackStore.get(context, NativePacks).let { of(it.active, it.bundled) }

        /** From [packs], the active pack first, each file as the rest of the app falls back for it. */
        fun of(vararg packs: DataPack): PhoneLists {
            fun file(path: String) = packs.firstNotNullOfOrNull { it.file(path) } ?: throw IOException(path)
            return PhoneLists(AttestationChain.files(*packs), file(AppSigners.APPS_PATH), file(AppSigners.SIGNERS_PATH))
        }
    }
}
