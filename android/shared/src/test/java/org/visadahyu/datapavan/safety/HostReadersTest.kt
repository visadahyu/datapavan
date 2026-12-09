package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ADR 0040 decision 4's readers over fixtures (W9's threat model's fixes, M8; the audit's m-f): the maps of Datapavan's
 * own process on an Android 15 emulator (`host/maps-own.txt`), and the same with what an app cloner and a hooking
 * framework add, as their sources describe them.
 */
class HostReadersTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("host/$name")) { name }.readText()

    private val ownApk = "/data/app/~~8j6pmu_ynalxHhQE7gP_NQ==/org.visadahyu.datapavan-0-cu1sLJ3U9185tDlUhEcQ==/base.apk"

    @Test
    fun `a tracer counts only when both readings show it`() {
        val none = "Name:\tdatapavan\nState:\tS (sleeping)\nTracerPid:\t0\nUid:\t10190\t10190\t10190\t10190\n"
        val traced = none.replace("TracerPid:\t0", "TracerPid:\t4321")
        assertEquals(0, HostReaders.tracerPid(none))
        assertEquals(4321, HostReaders.tracerPid(traced))
        assertNull(HostReaders.tracerPid("Name:\tx\n"))
        assertNull(HostReaders.tracerPid(null))
        assertEquals(4321, HostReaders.tracer(traced, traced))
        // A crash dumper's or a sampler's moment: one reading only.
        assertNull(HostReaders.tracer(traced, none))
        assertNull(HostReaders.tracer(none, traced))
        assertNull(HostReaders.tracer(none, none))
        assertNull(HostReaders.tracer(null, traced))
    }

    @Test
    fun `the app's own process maps no APK but its own and the system's`() {
        val maps = fixture("maps-own.txt")
        assertTrue("the fixture maps the app's own APK", ownApk in maps)
        assertEquals(emptyList<String>(), HostReaders.foreignApks(maps, listOf(ownApk)))
        assertEquals(emptyList<String>(), HostReaders.hookTraces(maps, OWN_THREADS) { false })
        // Without its own APK in the list, it would be the one foreign file.
        assertEquals(listOf(ownApk), HostReaders.foreignApks(maps, emptyList()))
    }

    @Test
    fun `an app cloner's own APK is foreign, and the WebView's and a split are not`() {
        val host = "/data/app/~~a1b2==/com.lbe.parallel.intl-c3d4==/base.apk"
        val copied = "/data/user/0/com.lbe.parallel.intl/parallel_intl/0/org.visadahyu.datapavan/base.apk"
        val split = "/data/app/~~Zx3g==/org.visadahyu.datapavan-mLs5==/split_config.en.apk"
        val webView = "/data/app/~~w==/com.google.android.webview-v==/base.apk"
        val maps = fixture("maps-own.txt") + listOf(host, copied, host, split, webView, "$host (deleted)").joinToString("") {
            "7a1c3e400000-7a1c3e600000 r--p 00000000 fe:0c 81234 $it\n"
        }
        assertEquals(listOf(host, copied), HostReaders.foreignApks(maps, listOf(ownApk, split, webView)))
    }

    @Test
    fun `system partitions and APEX are the system's`() {
        val maps = listOf(
            "/system/framework/framework-res.apk",
            "/product/overlay/GoogleConfigOverlay.apk",
            "/system_ext/priv-app/x/x.apk",
            "/vendor/overlay/v.apk",
            "/odm/overlay/o.apk",
            "/oem/app/o.apk",
            "/apex/com.android.extservices/priv-app/GoogleExtServices@350820300/GoogleExtServices.apk",
            "/data/resource-cache/product@overlay@GoogleConfigOverlay.apk@idmap",
            "/data/app/~~e==/evil.systemlookalike-1==/system/base.apk",
        ).joinToString("") { "7a00-7b00 r--p 00000000 fe:0c 1 $it\n" }
        assertEquals(listOf("/data/app/~~e==/evil.systemlookalike-1==/system/base.apk"), HostReaders.foreignApks(maps, emptyList()))
    }

    /**
     * Overlays and packages of resources alone are mapped into apps that run none of their code (review O J2): a
     * maker's theme or icon style that targets `android`, updated on `/data`, an overlay Android keeps in
     * `/data/overlays/`, and an overlay's map in `/data/resource-cache/`. An APK of a package with code, and one in
     * another app's data folder, still count.
     */
    @Test
    fun `overlays and packages without code are not hosts`() {
        val theme = "/data/app/~~t1==/com.samsung.android.themecenter.overlay-k2==/base.apk"
        val icons = "/data/app/~~i1==/com.example.iconpack.resources-q9==/base.apk"
        val locale = "/data/overlays/current_locale_apks/files/SamsungLocaleOverlay.apk"
        val idmap = "/data/resource-cache/data@app@~~t1==@com.samsung.android.themecenter.overlay-k2==@base.apk"
        val host = "/data/app/~~a1b2==/com.lbe.parallel.intl-c3d4==/base.apk"
        val copied = "/data/user/0/com.lbe.parallel.intl/files/theme/base.apk"
        val maps = fixture("maps-own.txt") + listOf(theme, icons, locale, idmap, host, copied).joinToString("") {
            "7a1c3e400000-7a1c3e600000 r--p 00000000 fe:0c 81234 $it\n"
        }
        assertEquals(listOf(host, copied), HostReaders.foreignApks(maps, listOf(ownApk), notHosts = setOf(theme, icons)))
    }

    /**
     * A cloner runs Datapavan's code under its own UID: only a package of the process's UID can host it. Another UID's
     * APK is mapped for what it lends, as Chrome's was on the Android 15 emulator while the audit read apps' names and
     * icons and the page read the process (the fix round's private-space check, which showed "This copy seems to run
     * inside another app" with Chrome's APK); an overlay or a package without code is no host whatever its UID.
     */
    @Test
    fun `only a package of the process's UID with code can host it`() {
        val uid = 10_190
        val chrome = HostReaders.Installed(10_123, overlay = false, hasCode = true, apks = listOf("/data/app/~~c==/com.android.chrome-d==/Chrome.apk"))
        val theme = HostReaders.Installed(10_124, overlay = true, hasCode = false, apks = listOf("/data/app/~~t==/com.example.theme-u==/base.apk"))
        val host = HostReaders.Installed(uid, overlay = false, hasCode = true, apks = listOf("/data/app/~~a==/com.lbe.parallel.intl-b==/base.apk", "/data/app/~~a==/com.lbe.parallel.intl-b==/split_arm64.apk"))
        val sharedResources = HostReaders.Installed(uid, overlay = false, hasCode = false, apks = listOf("/data/app/~~r==/com.lbe.parallel.res-s==/base.apk"))
        val notHosts = HostReaders.notHosts(listOf(chrome, theme, host, sharedResources), uid)
        assertEquals(chrome.apks.toSet() + theme.apks + sharedResources.apks, notHosts)
        val copied = "/data/user/0/com.lbe.parallel.intl/parallel_intl/0/org.visadahyu.datapavan/base.apk"
        val maps = (chrome.apks + theme.apks + host.apks + sharedResources.apks + copied).joinToString("") { "7a00-7b00 r--p 00000000 fe:0c 1 $it\n" }
        assertEquals(host.apks + copied, HostReaders.foreignApks(maps, listOf(ownApk), notHosts))
    }

    /**
     * Android 17's private-space check, 2026-12-09: reading Chrome's name and icon mapped Chrome's static shared library,
     * TrichromeLibrary.apk under /data/app, which the package list does not show. HostCheck passes each installed
     * package's shared library files with its APKs, so another UID's library is no host, as its app is not.
     */
    @Test
    fun `another UID's shared library is not a host`() {
        val uid = 10_190
        val trichrome = "/data/app/~~lDAefYwU3cHHwkIXVreKTQ==/com.google.android.trichromelibrary_763221838-GU7XkgbuKQfW_5kCc2uudQ==/TrichromeLibrary.apk"
        val chrome = HostReaders.Installed(10_123, overlay = false, hasCode = true, apks = listOf("/data/app/~~c==/com.android.chrome-d==/Chrome.apk", trichrome))
        val notHosts = HostReaders.notHosts(listOf(chrome), uid)
        val maps = (chrome.apks + ownApk).joinToString("") { "7a00-7b00 r--p 00000000 fe:0c 1 $it\n" }
        assertEquals(emptyList<String>(), HostReaders.foreignApks(maps, listOf(ownApk), notHosts))
        // Without the library among Chrome's files, as before: the signal Android 17 showed.
        val before = HostReaders.notHosts(listOf(chrome.copy(apks = chrome.apks.take(1))), uid)
        assertEquals(listOf(trichrome), HostReaders.foreignApks(maps, listOf(ownApk), before))
    }

    /**
     * Basic's debug build on the lab's Galaxy A40 (Android 11, One UI 3.1), 2026-12-01, with AOSP's icon shape and accent
     * colour overlays of `android` turned on, the two styles it applies without an account (`host/maps-a40.txt`; its
     * high contrast themes ask to accept Galaxy Themes' terms first, so they were not tried): the page said "None found",
     * and its maps show no signal. The names of every library, APK and JAR of its system partitions and APEX
     * (`host/libraries-a40.txt`) hold no hooking framework's trace: the USB gadget HAL's libraries are not Frida's gadget.
     */
    @Test
    fun `a Samsung phone's own process and libraries show no signal`() {
        val maps = fixture("maps-a40.txt")
        assertTrue("the fixture maps the app's own APK", A40_APK in maps)
        assertTrue("the fixture maps the overlays", "/vendor/overlay/IconShapePebble/IconShapePebbleOverlay.apk" in maps)
        assertEquals(emptyList<String>(), HostReaders.foreignApks(maps, listOf(A40_APK)))
        assertEquals(emptyList<String>(), HostReaders.hookTraces(maps, A40_THREADS) { false })
        val libraries = fixture("libraries-a40.txt").lines().filter(String::isNotBlank)
        assertTrue(libraries.size > 1800)
        val mapped = libraries.joinToString("") { "7a00-7b00 r-xp 00000000 00:01 9 /system/lib64/$it\n" }
        assertEquals(emptyList<String>(), HostReaders.hookTraces(mapped, emptyList()) { false })
    }

    @Test
    fun `processes of the app's UID with another name`() {
        val pkg = "org.visadahyu.datapavan.advanced"
        assertEquals(emptyList<String>(), HostReaders.strangers(listOf(pkg, "$pkg:network", ""), pkg))
        assertEquals(listOf("com.lbe.parallel.intl", "com.lbe.parallel.intl:p0"), HostReaders.strangers(listOf("com.lbe.parallel.intl", "com.lbe.parallel.intl:p0", pkg), pkg))
        // Another edition's name is not this one's: Basic's package is a prefix of Advanced's.
        assertEquals(listOf("org.visadahyu.datapavan.advanced"), HostReaders.strangers(listOf("org.visadahyu.datapavan.advanced"), "org.visadahyu.datapavan"))
    }

    /**
     * A process Android starts for the app is named after the zygote, then `<pre-initialized>`, before it is bound, and
     * the crash dumper runs a moment under the app's UID (review O m1): only a name the same process carries in both
     * readings counts, and those passing names never do.
     */
    @Test
    fun `processes count only when both readings show them under one name`() {
        val pkg = "org.visadahyu.datapavan.advanced"
        val starting = mapOf(4100 to pkg, 4200 to "zygote64", 4300 to "/apex/com.android.runtime/bin/crash_dump64")
        val started = mapOf(4100 to pkg, 4200 to "<pre-initialized>", 4400 to "usap64")
        assertEquals(emptyList<String>(), HostReaders.strangers(HostReaders.steadyNames(starting, started), pkg))
        val bound = mapOf(4100 to pkg, 4200 to "$pkg:network")
        assertEquals(emptyList<String>(), HostReaders.strangers(HostReaders.steadyNames(bound, bound), pkg))
        // A slow start, seen twice before it is bound, and a cloner's own process, seen twice.
        val slow = mapOf(4100 to pkg, 4200 to "<pre-initialized>", 4500 to "com.lbe.parallel.intl:p0")
        assertEquals(listOf("com.lbe.parallel.intl:p0"), HostReaders.strangers(HostReaders.steadyNames(slow, slow), pkg))
    }

    /** A network part started by the ask itself was not running when the page looked (review O m1). */
    @Test
    fun `a process started after the ask was started by it`() {
        assertTrue(HostReaders.startedBy(started = 10_500, asked = 10_000))
        assertFalse(HostReaders.startedBy(started = 2_000, asked = 10_000))
        assertFalse(HostReaders.startedBy(started = 10_500, asked = 0))
    }

    /**
     * On a phone whose system user runs no person's apps (headless, Android 12 and later), the first person's user is
     * not the system user: that alone is no space of its own (review O m6).
     */
    @Test
    fun `a space of its own, on phones with and without a headless system user`() {
        // Android 13 and later: a profile is one, on either kind of phone; a headless phone's main user is not.
        assertTrue(HostReaders.otherSpace(profile = true, systemUser = false, headless = true))
        assertFalse(HostReaders.otherSpace(profile = false, systemUser = false, headless = true))
        assertFalse(HostReaders.otherSpace(profile = false, systemUser = true, headless = false))
        // Another person's user beside the system user's.
        assertTrue(HostReaders.otherSpace(profile = false, systemUser = false, headless = false))
        // Android 12: no answer about profiles; Android 10 and 11: no answer about headless phones either.
        assertFalse(HostReaders.otherSpace(profile = null, systemUser = false, headless = true))
        assertTrue(HostReaders.otherSpace(profile = null, systemUser = false, headless = false))
        assertTrue(HostReaders.otherSpace(profile = null, systemUser = false, headless = null))
        assertFalse(HostReaders.otherSpace(profile = null, systemUser = true, headless = null))
    }

    @Test
    fun `the packages Android names for the UID`() {
        val pkg = "org.visadahyu.datapavan"
        assertEquals(emptyList<String>(), HostReaders.uidStrangers(listOf(pkg), pkg))
        assertEquals(listOf("com.lbe.parallel.intl"), HostReaders.uidStrangers(listOf("com.lbe.parallel.intl"), pkg))
        assertEquals(listOf("com.other"), HostReaders.uidStrangers(listOf(pkg, "com.other"), pkg))
        assertEquals(listOf(HostReaders.NO_PACKAGE), HostReaders.uidStrangers(null, pkg))
        assertEquals(listOf(HostReaders.NO_PACKAGE), HostReaders.uidStrangers(emptyList(), pkg))
    }

    @Test
    fun `the data folder is Android's for the app`() {
        val pkg = "org.visadahyu.datapavan"
        assertTrue(HostReaders.dataFolderOurs("/data/user/0/$pkg/files", pkg))
        assertTrue(HostReaders.dataFolderOurs("/data/user/10/$pkg/files", pkg))
        assertTrue(HostReaders.dataFolderOurs("/data/data/$pkg/files", pkg))
        assertTrue(HostReaders.dataFolderOurs("/mnt/expand/0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0/user/0/$pkg/files", pkg))
        assertFalse(HostReaders.dataFolderOurs("/data/user/0/com.lbe.parallel.intl/parallel_intl/0/$pkg/files", pkg))
        assertFalse(HostReaders.dataFolderOurs("/data/user/0/$pkg.advanced/files", pkg))
        // The package's dots are dots, not any character.
        assertFalse(HostReaders.dataFolderOurs("/data/user/0/orgXvisadahyuXdatapavan/files", pkg))
    }

    @Test
    fun `hooking frameworks' traces in maps, threads and classes`() {
        val frida = fixture("maps-own.txt") + listOf(
            "/data/local/tmp/re.frida.server/frida-agent-64.so",
            "/memfd:frida-agent-64.so (deleted)",
            "/data/adb/lspd/bin/liblspd.so",
        ).joinToString("") { "7a00-7b00 r-xp 00000000 00:01 9 $it\n" }
        assertEquals(
            listOf("frida-agent-64.so", "memfd:frida-agent-64.so", "liblspd.so", "gum-js-loop", "gmain", "de.robv.android.xposed.XposedBridge"),
            HostReaders.hookTraces(frida, OWN_THREADS + listOf("gum-js-loop", "gmain", "gum-js-loop")) { it.endsWith("XposedBridge") },
        )
        assertEquals(listOf("pool-frida", "frida-main-loo", "gdbus"), HostReaders.hookTraces("", listOf("pool-frida", "frida-main-loo", "gdbus", "pool-3-thread-1"), { false }))
        assertEquals(listOf("libgadget.so"), HostReaders.hookTraces("7a00-7b00 r-xp 00000000 00:01 9 /data/app/x/lib/arm64/libgadget.so\n", emptyList()) { false })
    }

    private companion object {
        const val A40_APK = "/data/app/~~Tsmi3vOHE5YbzfTJ9wJcMw==/org.visadahyu.datapavan-g1iHaLJZ0kI2bPVX2jmLWQ==/base.apk"

        /** The same process's threads on the A40, as above. */
        val A40_THREADS = listOf(
            "dahyu.datapavan", "Signal Catcher", "perfetto_hprof_", "ADB-JDWP Connec", "Jit thread pool", "HeapTaskDaemon",
            "ReferenceQueueD", "FinalizerDaemon", "FinalizerWatchd", "Binder:19247_1", "Binder:19247_2", "Binder:19247_3",
            "Profile Saver", "RenderThread", "mali-mem-purge", "mali-utility-wo", "mali-cmar-backe", "DefaultDispatch",
            "Binder:19247_4",
        )

        /**
         * Thread names of Datapavan Basic's own process on the Android 15 emulator (dp-api35-ci, 2026-12-01), as
         * /proc/<pid>/task/<tid>/comm gives them, cut at 15 characters.
         */
        val OWN_THREADS = listOf(
            "ADB-JDWP Connec", "android.bg", "binder:4124_1", "binder:4124_2", "binder:4124_3", "binder:4124_4",
            "binder:4124_5", "binder:4124_6", "dahyu.datapavan", "DefaultDispatch", "FinalizerDaemon", "FinalizerWatchd",
            "HeapTaskDaemon", "hwuiTask0", "hwuiTask1", "Jit thread pool", "Metrics Backgro", "perfetto_hprof_",
            "Profile Saver", "ReferenceQueueD", "RenderThread", "Signal Catcher", "SurfaceSyncGrou",
        )
    }
}
