package org.visadahyu.datapavan.network

/** Release builds have no burst trace and name no function of it; the debug build's LabTrace is in src/debug. */
internal object LabTrace {
    @Suppress("UNUSED_PARAMETER")
    fun call(command: Int, argument: Long = 0, uids: IntArray = IntArray(0)): ByteArray? = null
}
