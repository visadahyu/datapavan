package org.visadahyu.datapavan.network

import android.content.Context
import java.io.PrintWriter

/** Release builds have no profile lab; the debug build's ProfileLab is in src/debug. */
internal object ProfileLab {
    @Suppress("UNUSED_PARAMETER")
    fun dump(context: Context, args: List<String>, writer: PrintWriter) = Unit
}
