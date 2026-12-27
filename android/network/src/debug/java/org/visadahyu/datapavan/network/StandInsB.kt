package org.visadahyu.datapavan.network

import java.io.PrintWriter

/**
 * Debug builds only: the switch of option B's prototype (ADR 0058, point 9; the engine's
 * core/net/src/engine/standins_b.rs and core/network-jni/src/standinsb.rs), which only the lab's build of the library
 * carries, built with -Pdatapavan.standInsB=true. In any other library the function is missing, and the dump prints
 * `standins-b absent`. Release builds declare no such function and name none of its words: their StandInsB, in
 * src/release, answers nothing, and verifyApkRelease fails a release APK whose code or library names them.
 */
internal object StandInsB {
    private const val WORD = "standins-b"

    /** The dump's line for a command it does not take. */
    const val USAGE = "standins-b usage mode off|auto|forced-all | fetch on|off | real NAME | fill N | clear | status"

    /** The most names `fill` puts in the map: both its rooms, B's 2,048 and the chain's 16,384 (core/net/src/standins.rs). */
    private const val MOST = 18_432

    /** Writes the engine's answer to the `standins-b` command in [args], if they hold one: whether they did. */
    fun dump(args: List<String>, writer: PrintWriter): Boolean {
        val at = args.indexOf(WORD)
        if (at < 0) return false
        val command = parse(args.drop(at + 1))
        writer.println(if (command == null) USAGE else call(command).trimEnd())
        return true
    }

    /**
     * The command the engine is given for the [words] after `standins-b`, or null for any it does not take: no words
     * or `status`, `mode off|auto|forced-all`, `fetch on|off`, `real NAME` (a host name in lower case), `fill N`
     * (1 to both rooms' capacity together), `clear`.
     */
    fun parse(words: List<String>): String? = when {
        words.isEmpty() -> "status"
        words.size == 1 && words[0] in setOf("status", "clear") -> words[0]
        words.size != 2 -> null
        words[0] == "mode" && words[1] in setOf("off", "auto", "forced-all") -> words.joinToString(" ")
        words[0] == "fetch" && words[1] in setOf("on", "off") -> words.joinToString(" ")
        words[0] == "real" && HOST.matches(words[1]) -> words.joinToString(" ")
        words[0] == "fill" && words[1].toIntOrNull()?.let { it in 1..MOST } == true && words[1].all(Char::isDigit) ->
            words.joinToString(" ")
        else -> null
    }

    private val HOST = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*")

    private fun call(command: String): String = try {
        System.loadLibrary("datapavan_network")
        nativeStandInsB(command)
    } catch (e: UnsatisfiedLinkError) {
        "standins-b absent"
    }

    private external fun nativeStandInsB(command: String): String
}
