package org.visadahyu.datapavan.safety

/**
 * ADR 0040 decision 4's calm signals about where this copy of Datapavan runs (the threat model's fixes, M8; the audit's
 * J12 and m-f): the readers, each a pure function over what the process reads of itself, so that the JVM tests run each
 * over fixtures ([HostReadersTest]). What reads the files, and when, is [HostCheck].
 *
 * Each is a signal, never a proof: a changed system, or a hook already in the process, can hide every one of them.
 */
object HostReaders {
    /** The `TracerPid` of a `/proc/<pid>/status`: the process that traces this one, 0 for none; null if unreadable. */
    fun tracerPid(status: String?): Int? =
        status?.lineSequence()?.firstOrNull { it.startsWith("TracerPid:") }?.substringAfter(':')?.trim()?.toIntOrNull()

    /**
     * The tracer seen in two readings a moment apart, or null: Android's crash dumper (`crash_dump`) attaches for a
     * moment when a thread of the process crashes, and so does a profiler's single sample; a debugger stays.
     */
    fun tracer(first: String?, second: String?): Int? {
        val one = tracerPid(first) ?: return null
        val two = tracerPid(second) ?: return null
        return two.takeIf { one != 0 && it != 0 }
    }

    /**
     * The APK files mapped into the process, from its `/proc/<pid>/maps`, that are not this app's own ([own]: its base
     * and split APKs, the shared libraries it uses and the WebView provider's files, as Android reports them), and not
     * of the system's partitions or APEX: what an app cloner that runs Datapavan's code inside itself maps beside it,
     * its own APK first. Each once, in the order of the map.
     */
    fun foreignApks(maps: String, own: Collection<String>): List<String> =
        mapped(maps)
            .filter { it.endsWith(".apk") && it !in own && SYSTEM.none(it::startsWith) }
            .distinct()
            .toList()

    /** Where the system's own APKs live: its partitions, and APEX modules, whose files sit under /apex. */
    private val SYSTEM = listOf("/system/", "/system_ext/", "/product/", "/vendor/", "/odm/", "/oem/", "/apex/")

    /**
     * The names of processes of this app's own UID that are not this app's ([packageName], or [packageName] and a
     * colon and a name, as `android:process` makes them), this process's own name included: in an app cloner, the
     * host's processes, and this one, carry the host's name. [names] are the processes' command lines' first part,
     * empty for one that ended or whose line cannot be read, which are passed over.
     */
    fun strangers(names: Collection<String>, packageName: String): List<String> =
        names.filter { it.isNotEmpty() && it != packageName && !it.startsWith("$packageName:") }.distinct()

    /**
     * The packages Android names for this process's UID ([forUid], from `getPackagesForUid`) that are not this app, or
     * a line saying none, when Android names none: in an app cloner the UID is the host's. A shared UID would also show,
     * which no edition of Datapavan has.
     */
    fun uidStrangers(forUid: Collection<String>?, packageName: String): List<String> = when {
        forUid.isNullOrEmpty() -> listOf(NO_PACKAGE)
        packageName !in forUid -> forUid.toList()
        else -> forUid.filter { it != packageName }
    }

    /** What [uidStrangers] says when Android names no package for the UID. */
    const val NO_PACKAGE = "-"

    /**
     * Whether [filesDir] (`Context.getFilesDir`, its canonical path) is where Android keeps this app's files for one of
     * its users: `/data/user/<user>/<package>/files`, `/data/data/<package>/files`, or the same on adopted storage
     * (`/mnt/expand/<volume>/user/<user>/...`). An app cloner keeps Datapavan's files inside its own folder.
     */
    fun dataFolderOurs(filesDir: String, packageName: String): Boolean {
        val pkg = Regex.escape(packageName)
        return Regex("(/data/user/\\d+|/data/data|/mnt/expand/[^/]+/user/\\d+)/$pkg/files").matches(filesDir)
    }

    /**
     * Traces of known hooking frameworks in the process: library and file names in its maps (Frida's agent and gadget,
     * Xposed and its successors LSPosed and EdXposed, Riru, Zygisk, Substrate, SandHook, Whale), its threads' names
     * (Frida's `gum-js-loop`, `pool-frida`, and GLib's `gmain` and `gdbus`, which Frida brings and Datapavan never
     * runs), and Xposed's bridge class where a class loader finds it ([loadable]). Each once, in that order.
     */
    fun hookTraces(maps: String, threads: Collection<String>, loadable: (String) -> Boolean): List<String> {
        val files = mapped(maps).map { it.substringAfterLast('/') }
            .filter { name -> HOOK_FILES.any { name.lowercase().contains(it) } }
        val named = threads.map(String::trim).filter { it in HOOK_THREADS || it.startsWith("frida") }
        val classes = HOOK_CLASSES.filter(loadable)
        return (files + named + classes).distinct().toList()
    }

    private val HOOK_FILES = listOf(
        "frida", "gum-js", "gadget", "xposed", "lspd", "lsposed", "edxp", "riru", "zygisk", "substrate", "sandhook",
        "libwhale",
    )
    private val HOOK_THREADS = setOf("gum-js-loop", "gmain", "gdbus", "pool-frida")
    private val HOOK_CLASSES = listOf("de.robv.android.xposed.XposedBridge", "de.robv.android.xposed.XposedHelpers")

    /**
     * The path of each mapping of a `maps` file that names one, without " (deleted)": the sixth field on, since a path
     * may hold spaces.
     */
    private fun mapped(maps: String): Sequence<String> = maps.lineSequence().mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"), limit = 6)
        fields.getOrNull(5)?.removeSuffix(" (deleted)")?.takeIf { it.startsWith("/") }
    }
}
