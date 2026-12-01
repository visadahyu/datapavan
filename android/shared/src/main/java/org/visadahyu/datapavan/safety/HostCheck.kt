package org.visadahyu.datapavan.safety

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.webkit.WebView
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What one process of this copy read of itself (ADR 0040 decision 4; the threat model's fixes, M8): each list names
 * what showed its signal, empty where nothing did.
 */
data class HostReading(
    /** A Java debugger, or a native tracer seen twice ([HostReaders.tracer]). */
    val debugger: List<String>,
    /** An app cloner: APKs not this app's, processes or packages of another name on its UID, files kept elsewhere. */
    val cloner: List<String>,
    /** Known hooking frameworks' traces ([HostReaders.hookTraces]). */
    val hooks: List<String>,
) {
    val clear: Boolean get() = debugger.isEmpty() && cloner.isEmpty() && hooks.isEmpty()
}

/**
 * Reads [HostReading] in this process, each part from its own `/proc/self` (a process cannot read another's, which
 * Android keeps from being dumped), and carries the network part's reading to the audit's page: in Advanced, the
 * `:network` process reads itself when asked and answers by an explicit intent to a receiver of the main process that
 * is not exported ([HostAsk], [HostAnswer]; the audit's m-f). Nothing is kept on disk and nothing is sent anywhere; the
 * page reads again each time it opens.
 */
object HostCheck {
    /** Reads this process now, off the main thread: about a third of a second, for the second tracer reading. */
    fun read(context: Context): HostReading {
        val first = readText("/proc/self/status")
        SystemClock.sleep(TRACER_PAUSE_MS)
        val second = readText("/proc/self/status")
        val maps = readText("/proc/self/maps").orEmpty()
        val debugger = buildList {
            if (Debug.isDebuggerConnected()) add("JDWP")
            HostReaders.tracer(first, second)?.let { pid -> add("TracerPid $pid${processName(pid)?.let { " ($it)" }.orEmpty()}") }
        }
        val packageName = context.packageName
        val info = context.applicationInfo
        val own = buildList {
            add(info.sourceDir)
            info.splitSourceDirs?.let(::addAll)
            info.sharedLibraryFiles?.let(::addAll)
            addAll(webViewFiles())
        }
        val cloner = buildList {
            addAll(HostReaders.foreignApks(maps, own, codelessApks(context)))
            addAll(HostReaders.strangers(ownUidProcesses(), packageName))
            addAll(HostReaders.uidStrangers(context.packageManager.getPackagesForUid(Process.myUid())?.toList(), packageName).map { "UID ${Process.myUid()}: $it" })
            val files = try { context.filesDir.canonicalPath } catch (e: java.io.IOException) { context.filesDir.path }
            if (!HostReaders.dataFolderOurs(files, packageName)) add(files)
            val reported = try { context.packageManager.getApplicationInfo(packageName, 0).uid } catch (e: Exception) { null }
            if (reported != Process.myUid()) add("UID ${Process.myUid()} / ${reported ?: HostReaders.NO_PACKAGE}")
        }.distinct()
        val threads = File("/proc/self/task").listFiles().orEmpty().mapNotNull { readText("${it.path}/comm")?.trim() }
        val hooks = HostReaders.hookTraces(maps, threads) { name -> loadable(name, context.classLoader) }
        return HostReading(debugger, cloner, hooks)
    }

    /**
     * Whether this copy runs for an Android user other than the phone's first: a work profile, a private space, a
     * clone or dual-app profile, or another user. A plain fact, never a signal (the audit's J12; ADR 0047, decision 8):
     * Android's own separation, in which the audit sees only that profile's apps.
     */
    fun inOtherSpace(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isSystemUser == false

    /** The network part's reading, for the audit's page: [Network.Unknown] until [askNetwork]. */
    val network: StateFlow<Network> get() = networkFlow.asStateFlow()

    private val networkFlow = MutableStateFlow<Network>(Network.Unknown)

    sealed interface Network {
        data object Unknown : Network
        /** The `:network` process does not run, so there is nothing of it to read. */
        data object NotRunning : Network
        /** Asked at [at] (elapsed time), no answer yet. */
        data class Asked(val at: Long) : Network
        data class Read(val reading: HostReading) : Network
    }

    /**
     * Asks the `:network` process to read itself, if it runs: the audit's page in Advanced. Not asked when it does not
     * run, so that the page never starts it.
     */
    fun askNetwork(context: Context) {
        val running = context.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty()
            .any { it.processName == context.packageName + NETWORK_PROCESS }
        if (!running) {
            networkFlow.value = Network.NotRunning
            return
        }
        networkFlow.value = Network.Asked(SystemClock.elapsedRealtime())
        Profile.tell(context, HostAsk::class.java.name, ACTION_ASK)
    }

    internal fun answered(reading: HostReading) {
        networkFlow.value = Network.Read(reading)
    }

    const val ACTION_ASK = "org.visadahyu.datapavan.host.ASK"
    const val ACTION_ANSWER = "org.visadahyu.datapavan.host.ANSWER"
    private const val NETWORK_PROCESS = ":network"
    private const val EXTRA_DEBUGGER = "debugger"
    private const val EXTRA_CLONER = "cloner"
    private const val EXTRA_HOOKS = "hooks"

    /** Long enough for a crash dumper or a profiler's sample to let go; short enough not to keep a page waiting. */
    private const val TRACER_PAUSE_MS = 300L

    internal fun intentOf(reading: HostReading, intent: Intent): Intent = intent
        .putStringArrayListExtra(EXTRA_DEBUGGER, ArrayList(reading.debugger))
        .putStringArrayListExtra(EXTRA_CLONER, ArrayList(reading.cloner))
        .putStringArrayListExtra(EXTRA_HOOKS, ArrayList(reading.hooks))

    internal fun readingOf(intent: Intent): HostReading = HostReading(
        intent.getStringArrayListExtra(EXTRA_DEBUGGER).orEmpty(),
        intent.getStringArrayListExtra(EXTRA_CLONER).orEmpty(),
        intent.getStringArrayListExtra(EXTRA_HOOKS).orEmpty(),
    )

    private fun readText(path: String): String? = try {
        File(path).readText()
    } catch (e: Exception) {
        null
    }

    /** The first part of [pid]'s command line, if this process may read it: one of its own UID. */
    private fun processName(pid: Int): String? =
        readText("/proc/$pid/cmdline")?.substringBefore('\u0000')?.takeIf { it.isNotEmpty() }

    /**
     * The names of the processes of this process's UID that it can see. Android hides other UIDs' processes from an
     * app's view of /proc, so the UID is checked again from each one's status.
     */
    private fun ownUidProcesses(): List<String> {
        val uid = Process.myUid().toString()
        return File("/proc").listFiles { file -> file.name.all(Char::isDigit) }.orEmpty().mapNotNull { dir ->
            val status = readText("${dir.path}/status") ?: return@mapNotNull null
            val real = status.lineSequence().firstOrNull { it.startsWith("Uid:") }?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.firstOrNull()
            if (real != uid) null else processName(dir.name.toInt()).orEmpty()
        }
    }

    /**
     * The APKs of the installed packages that are resource overlays or carry no code (review O J2): Android maps an
     * overlay of `android`, or a package of resources an app uses, into apps that run no code of it. Both editions hold
     * QUERY_ALL_PACKAGES, so every package is seen; none is named if the list cannot be read.
     */
    private fun codelessApks(context: Context): Set<String> = try {
        val packages = context.packageManager
        val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.getInstalledApplications(0)
        }
        installed.filter { it.isResourceOverlay || it.flags and ApplicationInfo.FLAG_HAS_CODE == 0 }
            .flatMap { listOfNotNull(it.sourceDir) + it.splitSourceDirs.orEmpty() }
            .toSet()
    } catch (e: Exception) {
        emptySet()
    }

    /** The WebView provider's APKs and libraries, which a process maps once it shows a web page. */
    private fun webViewFiles(): List<String> = try {
        WebView.getCurrentWebViewPackage()?.applicationInfo?.let { webView ->
            listOf(webView.sourceDir) + webView.splitSourceDirs.orEmpty() + webView.sharedLibraryFiles.orEmpty()
        }.orEmpty()
    } catch (e: Exception) {
        emptyList()
    }

    private fun loadable(name: String, appLoader: ClassLoader?): Boolean = listOfNotNull(ClassLoader.getSystemClassLoader(), appLoader).any { loader ->
        try {
            Class.forName(name, false, loader)
            true
        } catch (e: ClassNotFoundException) {
            false
        } catch (e: LinkageError) {
            false
        }
    }
}

/** In Advanced's `:network` process: reads that process and answers the audit's page ([HostCheck.askNetwork]). */
class HostAsk : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HostCheck.ACTION_ASK) return
        val pending = goAsync()
        Thread {
            try {
                val answer = HostCheck.intentOf(HostCheck.read(context), Intent(HostCheck.ACTION_ANSWER))
                    .setClassName(context, HostAnswer::class.java.name).setPackage(context.packageName)
                context.sendBroadcast(answer)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** In the main process: the network part's answer, for the audit's page ([HostCheck.network]). */
class HostAnswer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == HostCheck.ACTION_ANSWER) HostCheck.answered(HostCheck.readingOf(intent))
    }
}
