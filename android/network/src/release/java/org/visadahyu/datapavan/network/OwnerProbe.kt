package org.visadahyu.datapavan.network

import android.net.ConnectivityManager
import java.io.PrintWriter

/** Release builds have no owner probe; the debug build's OwnerProbe is in src/debug. */
internal object OwnerProbe {
    @Suppress("UNUSED_PARAMETER")
    fun dump(connectivity: ConnectivityManager, args: List<String>, writer: PrintWriter) = Unit
}
