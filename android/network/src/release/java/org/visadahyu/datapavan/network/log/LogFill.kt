package org.visadahyu.datapavan.network.log

import android.content.Context

/** Release builds put no made-up days into the log; the debug build's is in src/debug. */
object LogFill {
    @Suppress("UNUSED_PARAMETER")
    fun answer(context: Context, log: ConnectionLog, args: List<String>): String? = null
}
