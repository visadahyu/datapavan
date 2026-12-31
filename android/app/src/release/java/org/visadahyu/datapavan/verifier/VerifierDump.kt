package org.visadahyu.datapavan.verifier

import android.content.Context
import java.io.PrintWriter

/** Release builds check no phone through a dump; the debug builds' commands are in src/debug (ADR 0071). */
object VerifierDump {
    @Suppress("UNUSED_PARAMETER")
    fun dump(context: Context, args: List<String>, writer: PrintWriter) = Unit
}
