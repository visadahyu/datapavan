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
    /**
     * How many screenshots Android said were taken of this process's screens since it started ([ScreenWatch]): the
     * network part's, carried to the audit's page with its reading, whose own count the page reads live (the fix
     * round's review, O m3).
     */
    val screenshots: Int = 0,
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
    /**
     * Reads this process now, off the main thread: about a third of a second, for the second tracer reading and the
     * second reading of the UID's processes.
     */
    fun read(context: Context): HostReading {
        val processes = ownUidProcesses()
        val first = readText("/proc/self/status")
        SystemClock.sleep(TRACER_PAUSE_MS)
        val second = readText("/proc/self/status")
        val processesAgain = ownUidProcesses()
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
            addAll(HostReaders.foreignApks(maps, own, notHostApks(context)))
            addAll(HostReaders.strangers(HostReaders.steadyNames(processes, processesAgain), packageName))
            addAll(HostReaders.uidStrangers(context.packageManager.getPackagesForUid(Process.myUid())?.toList(), packageName).map { "UID ${Process.myUid()}: $it" })
            val files = try { context.filesDir.canonicalPath } catch (e: java.io.IOException) { context.filesDir.path }
            if (!HostReaders.dataFolderOurs(files, packageName)) add(files)
            val reported = try { context.packageManager.getApplicationInfo(packageName, 0).uid } catch (e: Exception) { null }
            if (reported != Process.myUid()) add("UID ${Process.myUid()} / ${reported ?: HostReaders.NO_PACKAGE}")
        }.distinct()
        val threads = File("/proc/self/task").listFiles().orEmpty().mapNotNull { readText("${it.path}/comm")?.trim() }
        val hooks = HostReaders.hookTraces(maps, threads) { name -> loadable(name, context.classLoader) }
        return HostReading(debugger, cloner, hooks, ScreenWatch.screenshots.value)
    }

    /**
     * Whether this copy runs in a space beside the phone's main one: a work profile, a private space, a clone or
     * dual-app profile, or another user. A plain fact, never a signal (the audit's J12; ADR 0047, decision 8): Android's
     * own separation, in which the audit sees only that space's apps. Read as [HostReaders.otherSpace] reads it.
     */
    fun inOtherSpace(context: Context): Boolean {
        val users = context.getSystemService(UserManager::class.java) ?: return false
        return HostReaders.otherSpace(
            profile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) users.isProfile else null,
            systemUser = users.isSystemUser,
            headless = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) UserManager.isHeadlessSystemUserMode() else null,
        )
    }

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

        /** The network part answered that its reading failed (the fix round's review, O m7). */
        data object NotRead : Network
    }

    /**
     * Asks the `:network` process to read itself, if it runs: the audit's page in Advanced. Not asked when it does not
     * run. Should it end between that look and the ask, Android starts it for the ask's receiver; the ask carries when
     * it was sent, and a process started after that answers that it was not running and reads nothing, leaving Android
     * to end it as it ends any process with nothing to do (the fix round's review, O m1).
     */
    // The app's own receiver, which an app always sees.
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    fun askNetwork(context: Context) {
        val running = context.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty()
            .any { it.processName == context.packageName + NETWORK_PROCESS }
        if (!running) {
            networkFlow.value = Network.NotRunning
            return
        }
        val at = SystemClock.elapsedRealtime()
        networkFlow.value = Network.Asked(at)
        val ask = Intent(ACTION_ASK).setClassName(context, HostAsk::class.java.name).setPackage(context.packageName)
            .putExtra(EXTRA_ASKED_AT, at)
        if (context.packageManager.queryBroadcastReceivers(ask, 0).isEmpty()) return
        context.sendBroadcast(ask)
    }

    /** What the network part answers an ask sent at [askedAt]: its reading, or that it did not run, or could not read. */
    internal fun answer(context: Context, askedAt: Long): Intent {
        val answer = Intent(ACTION_ANSWER).setClassName(context, HostAnswer::class.java.name).setPackage(context.packageName)
        if (HostReaders.startedBy(Process.getStartElapsedRealtime(), askedAt)) return answer.putExtra(EXTRA_STATE, STATE_NOT_RUNNING)
        val reading = try {
            read(context)
        } catch (e: Throwable) {
            return answer.putExtra(EXTRA_STATE, STATE_NOT_READ)
        }
        return intentOf(reading, answer)
    }

    internal fun answered(intent: Intent) {
        networkFlow.value = when (intent.getStringExtra(EXTRA_STATE)) {
            STATE_NOT_RUNNING -> Network.NotRunning
            STATE_NOT_READ -> Network.NotRead
            else -> Network.Read(readingOf(intent))
        }
    }

    const val ACTION_ASK = "org.visadahyu.datapavan.host.ASK"
    const val ACTION_ANSWER = "org.visadahyu.datapavan.host.ANSWER"
    internal const val EXTRA_ASKED_AT = "asked_at"
    private const val NETWORK_PROCESS = ":network"
    private const val EXTRA_DEBUGGER = "debugger"
    private const val EXTRA_CLONER = "cloner"
    private const val EXTRA_HOOKS = "hooks"
    private const val EXTRA_SCREENSHOTS = "screenshots"
    private const val EXTRA_STATE = "state"
    private const val STATE_NOT_RUNNING = "not_running"
    private const val STATE_NOT_READ = "not_read"

    /** Long enough for a crash dumper or a profiler's sample to let go; short enough not to keep a page waiting. */
    private const val TRACER_PAUSE_MS = 300L

    internal fun intentOf(reading: HostReading, intent: Intent): Intent = intent
        .putStringArrayListExtra(EXTRA_DEBUGGER, ArrayList(reading.debugger))
        .putStringArrayListExtra(EXTRA_CLONER, ArrayList(reading.cloner))
        .putStringArrayListExtra(EXTRA_HOOKS, ArrayList(reading.hooks))
        .putExtra(EXTRA_SCREENSHOTS, reading.screenshots)

    internal fun readingOf(intent: Intent): HostReading = HostReading(
        intent.getStringArrayListExtra(EXTRA_DEBUGGER).orEmpty(),
        intent.getStringArrayListExtra(EXTRA_CLONER).orEmpty(),
        intent.getStringArrayListExtra(EXTRA_HOOKS).orEmpty(),
        intent.getIntExtra(EXTRA_SCREENSHOTS, 0),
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
     * The processes of this process's UID that it can see, by ID, each with its name (empty for one whose line cannot
     * be read). Android hides other UIDs' processes from an app's view of /proc, so the UID is checked again from each
     * one's status.
     */
    private fun ownUidProcesses(): Map<Int, String> {
        val uid = Process.myUid().toString()
        return File("/proc").listFiles { file -> file.name.all(Char::isDigit) }.orEmpty().mapNotNull { dir ->
            val status = readText("${dir.path}/status") ?: return@mapNotNull null
            val real = status.lineSequence().firstOrNull { it.startsWith("Uid:") }?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.firstOrNull()
            val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
            if (real != uid) null else pid to processName(pid).orEmpty()
        }.toMap()
    }

    /**
     * The APKs of the installed packages that cannot host this process ([HostReaders.notHosts]): another UID's, an
     * overlay's, or one without code (review O J2, and the fix round's private-space check), each with the shared
     * libraries it uses. Reading an app's name and icon maps its shared libraries too: Chrome's TrichromeLibrary.apk, a
     * static shared library under /data/app that the package list does not show, on Android 17 (seen on 2026-12-09 in
     * the private-space check, where it read as a host). Both editions hold QUERY_ALL_PACKAGES, so every package is
     * seen; none is named if the list cannot be read.
     */
    // Both editions' manifests hold QUERY_ALL_PACKAGES (app/src/main/AndroidManifest.xml); this library's does not.
    @android.annotation.SuppressLint("QueryPermissionsNeeded")
    private fun notHostApks(context: Context): Set<String> = try {
        val packages = context.packageManager
        val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.getInstalledApplications(0)
        }
        HostReaders.notHosts(
            installed.map {
                HostReaders.Installed(
                    it.uid,
                    overlay = it.isResourceOverlay,
                    hasCode = it.flags and ApplicationInfo.FLAG_HAS_CODE != 0,
                    apks = listOfNotNull(it.sourceDir) + it.splitSourceDirs.orEmpty() + it.sharedLibraryFiles.orEmpty(),
                )
            },
            Process.myUid(),
        )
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

/**
 * In Advanced's `:network` process: reads that process and answers the audit's page ([HostCheck.askNetwork]). Nothing
 * thrown on its thread reaches the process, whose tunnel it would end (the fix round's review, O m7): a failed reading
 * answers that it was not read, and a failed answer leaves the page saying that the network part did not answer.
 */
class HostAsk : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HostCheck.ACTION_ASK) return
        val askedAt = intent.getLongExtra(HostCheck.EXTRA_ASKED_AT, 0L)
        val pending = goAsync()
        Thread {
            try {
                context.sendBroadcast(HostCheck.answer(context, askedAt))
            } catch (e: Throwable) {
                // The page's wait ends with "The network part did not answer."
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** In the main process: the network part's answer, for the audit's page ([HostCheck.network]). */
class HostAnswer : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == HostCheck.ACTION_ANSWER) HostCheck.answered(intent)
    }
}
