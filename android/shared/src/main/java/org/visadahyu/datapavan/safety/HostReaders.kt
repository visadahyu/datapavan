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
     * and split APKs, the shared libraries it uses and the WebView provider's files, as Android reports them), not of
     * an installed package that cannot be a host ([notHosts], as [notHosts] picks them), and not of the system's
     * partitions, APEX, or the folders Android keeps overlays and their maps in: what an app cloner that runs
     * Datapavan's code inside itself maps beside it, its own APK first. Each once, in the order of the map.
     */
    fun foreignApks(maps: String, own: Collection<String>, notHosts: Collection<String> = emptyList()): List<String> =
        mapped(maps)
            .filter { it.endsWith(".apk") && it !in own && it !in notHosts && NOT_A_HOST.none(it::startsWith) }
            .distinct()
            .toList()

    /** An installed package as [notHosts] reads it: its UID, whether it is an overlay or has code, and its APKs. */
    data class Installed(val uid: Int, val overlay: Boolean, val hasCode: Boolean, val apks: List<String>)

    /**
     * The APKs of the installed packages [installed] that cannot be the host of a process of UID [uid]: a cloner runs
     * Datapavan's code under its own UID, so its package, and any package that shares that UID, has the process's UID.
     * Another UID's package is mapped for what it lends: Datapavan's audit reads each app's name and icon from its APK,
     * which maps it into the process for a moment (Chrome's, on the Android 15 emulator, when the page was read while
     * the audit ran: the fix round's private-space check); a runtime resource overlay that targets `android`, a maker's
     * theme or icon style updated on `/data`, is mapped into every app, and so is a package of resources alone (review O
     * J2). Neither an overlay nor a package without code is a host, whatever its UID. An APK of the process's own UID
     * with code, or one that is no installed package's (inside another app's data folder), still counts.
     */
    fun notHosts(installed: Collection<Installed>, uid: Int): Set<String> =
        installed.filter { it.uid != uid || it.overlay || !it.hasCode }.flatMap { it.apks }.toSet()

    /**
     * Where the system's own APKs live: its partitions, and APEX modules, whose files sit under /apex; and where Android
     * keeps overlays it makes or installs itself (`/data/overlays/`, a maker's, such as Samsung's language overlays) and
     * the maps between overlays and their targets (`/data/resource-cache/`).
     */
    private val NOT_A_HOST = listOf(
        "/system/", "/system_ext/", "/product/", "/vendor/", "/odm/", "/oem/", "/apex/", "/data/overlays/", "/data/resource-cache/",
    )

    /**
     * The names of processes of this app's own UID that are not this app's ([packageName], or [packageName] and a
     * colon and a name, as `android:process` makes them), this process's own name included: in an app cloner, the
     * host's processes, and this one, carry the host's name. [names] are the processes' command lines' first part,
     * empty for one that ended or whose line cannot be read, which are passed over.
     */
    fun strangers(names: Collection<String>, packageName: String): List<String> =
        names.filter { it.isNotEmpty() && it != packageName && !it.startsWith("$packageName:") }.distinct()

    /**
     * The names of the processes seen in both of two readings of `/proc` a moment apart ([first], [second]: each
     * process's ID and name), for [strangers] (the fix round's review, O m1). A process Android starts for the app
     * carries the zygote's name, then `<pre-initialized>`, until it is bound to the app, and Android's crash dumper runs
     * for a moment under the app's UID: a reading while the network part starts, or a thread crashes, would show them.
     * So a name counts only when the same process carries it in both readings, and those passing names never count.
     */
    fun steadyNames(first: Map<Int, String>, second: Map<Int, String>): List<String> =
        first.filter { (pid, name) -> second[pid] == name && name.substringAfterLast('/') !in PASSING }.values.toList()

    /**
     * Whether a process that started at [started] was started by an ask sent at [asked] (both elapsed time, as
     * `Process.getStartElapsedRealtime` and `SystemClock.elapsedRealtime` give them): a network part that was not
     * running when the page looked, which Android started for the ask's receiver (the fix round's review, O m1).
     */
    fun startedBy(started: Long, asked: Long): Boolean = asked > 0 && started >= asked

    /**
     * Whether this copy runs in a space beside the phone's main one, a plain fact for the page (ADR 0047 decision 8;
     * the fix round's review, O m6), from Android's answers for this copy's user: [profile] (`UserManager.isProfile`,
     * from Android 13, null before), [systemUser] (`isSystemUser`) and [headless] (`isHeadlessSystemUserMode`, from
     * Android 12, null before). On a phone whose system user runs no person's apps (headless), every person's user is
     * not the system user, so that alone says nothing: a profile does, and another user only where the system user is a
     * person's.
     */
    fun otherSpace(profile: Boolean?, systemUser: Boolean, headless: Boolean?): Boolean =
        profile == true || (!systemUser && headless != true)

    /** The names a process of the app's UID carries for a moment: the zygotes', before binding, the crash dumper's. */
    private val PASSING = setOf(
        "<pre-initialized>", "zygote", "zygote64", "usap32", "usap64", "crash_dump", "crash_dump32", "crash_dump64",
    )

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

    /**
     * Substrings of file names, lower case. Frida's gadget as `libgadget`, its usual name when renamed: a bare "gadget"
     * matched the USB gadget HAL's libraries (`android.hardware.usb.gadget@1.0.so`) of the Galaxy A40's system (review
     * O J2). Checked against every library, APK and JAR name of the A40's partitions (HostReadersTest).
     */
    private val HOOK_FILES = listOf(
        "frida", "gum-js", "libgadget", "xposed", "lspd", "lsposed", "edxp", "riru", "zygisk", "substrate", "sandhook",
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
