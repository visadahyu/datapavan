package org.visadahyu.datapavan.network

/**
 * Debug builds only (the A40 real-apps lab; its plan's audit, A8): the engine's burst trace and the shapes lab's packet
 * trace (core/net/src/engine/labtrace.rs and packettrace.rs, core/network-jni/src/labtrace.rs), which only the lab's build
 * of the library carries, built with -Pdatapavan.labTrace=true. In any other library the function is missing, and [call]
 * gives null, which the dump prints as `lab-trace absent` or `lab-packets absent`. Release builds declare no such
 * function: their LabTrace, in src/release, gives null always, and verifyApkRelease fails a release APK whose code or
 * library names it.
 */
internal object LabTrace {
    /**
     * The trace's answer to [command] ([LabCommand.Trace.code]) with its [argument], the capacity for a start, and [uids],
     * the apps the packet trace is started of: its status ([LabCommands.status]), or for a drain the lab's file; null
     * where the library has no trace.
     */
    fun call(command: Int, argument: Long = 0, uids: IntArray = IntArray(0)): ByteArray? = try {
        System.loadLibrary("datapavan_network")
        nativeLabTrace(command, argument, uids)
    } catch (e: UnsatisfiedLinkError) {
        null
    }

    private external fun nativeLabTrace(command: Int, argument: Long, uids: IntArray): ByteArray
}
