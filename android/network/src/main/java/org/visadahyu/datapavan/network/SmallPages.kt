package org.visadahyu.datapavan.network

import android.system.ErrnoException
import android.system.Os
import android.util.Log

/**
 * The network process's memory in the kernel's small pages (4 KB, or the device's 16), never in transparent huge ones of
 * 2 MB. Some kernels give every process huge pages unasked (`transparent_hugepage/enabled` at "always"): Android 10's
 * emulator image, and phones such as the Galaxy S20 FE 5G by its published source. There the first byte written in an
 * aligned 2 MB range holds all of it, so that the process holds memory it never used, and as much as its heap's layout
 * happens to leave: at `alone` on Android 10's emulator 2 to 14 MB of the native heap were in huge pages, and the
 * footprint read 25.5 to 38.3 MB for the same allocations (docs/network-memory.md, "Freed pages given back").
 *
 * Asked once, at the process's first component, before the engine and the screens take their memory: `prctl`'s
 * PR_SET_THP_DISABLE, which any process may ask for itself. It is one system call, starts nothing and changes nothing
 * where the kernel gives no huge page unasked. What the process took in huge pages before it stays. A kernel that
 * refuses it leaves the process as it was.
 */
internal object SmallPages {
    /** `<linux/prctl.h>`'s numbers, which android.system.OsConstants does not carry. */
    const val PR_SET_THP_DISABLE = 41
    const val PR_GET_THP_DISABLE = 42

    private const val TAG = "Network"

    /** Asks the kernel; true where it took the request. [prctl] is the system call, given by the JVM tests. */
    fun ask(prctl: (option: Int, value: Long) -> Int = ::system): Boolean =
        try {
            prctl(PR_SET_THP_DISABLE, 1) == 0
        } catch (e: ErrnoException) {
            Log.w(TAG, "The kernel did not take the request for small pages", e)
            false
        }

    /** Whether the process has asked and the kernel holds to it, as the kernel says; debug builds' dump. */
    fun held(prctl: (option: Int, value: Long) -> Int = ::system): Boolean =
        try {
            prctl(PR_GET_THP_DISABLE, 0) == 1
        } catch (_: ErrnoException) {
            false
        }

    private fun system(option: Int, value: Long): Int = Os.prctl(option, value, 0, 0, 0)
}
