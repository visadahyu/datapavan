package org.visadahyu.datapavan.network

/**
 * What `dumpsys activity service ...NetworkVpnService` prints in a release build (W9, the threat model's fixes, m3; its
 * audit's m-h): only whether the tunnel runs. adb and every bug report reach the dump without Advanced's code, so it says
 * nothing of Android's VPN settings, the tiles, the counters, the resolver's way or the log, which a searcher who forced
 * the phone's unlock could otherwise read with USB debugging on. Debug builds print their whole account, and the checks'
 * commands. A pure function, for the JVM tests.
 */
internal object ServiceDump {
    /** The release build's lines, or null in a debug build, which prints its own. */
    fun releaseLines(debuggable: Boolean, running: Boolean): List<String>? = if (debuggable) null else listOf("running $running")
}
