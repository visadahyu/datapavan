package org.visadahyu.datapavan.network.owner

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.system.OsConstants
import androidx.core.content.edit
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.SealedSettings
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.owner.OwnerStages.Answer
import org.visadahyu.datapavan.network.owner.OwnerStages.Stage
import org.visadahyu.datapavan.safety.Stores

/**
 * The one place that asks Android whose a connection is (`ConnectivityManager.getConnectionOwnerUid`): the engine's flows,
 * the check of the tool's port and the search for the tool. On a phone whose Android 10 loses a descriptor at each question,
 * or may ([OwnerLeak]), it counts them ([OwnerQuestions]) and asks by stages ([OwnerStages]; ADR 0066); on every other phone
 * it only asks. Debug builds count on every phone, for their dump and the measurement (lab/owner-descriptors).
 */
internal object Owners {
    private const val COUNT_BOOT = "owner_questions_boot"
    private const val COUNT = "owner_questions"
    private const val COUNT_BEGAN = "owner_questions_began"
    private const val COUNT_UNSEEN = "owner_questions_unseen"
    private const val COUNT_TOLD = "owner_questions_told"
    private const val LEAK = "owner_leak"
    private const val LEAK_WHY = "owner_leak_why"
    private const val LEAK_OF = "owner_leak_of"

    /** Android's resolver (AID_DNS), whose lookups the engine takes for no app's (ADR 0058). */
    private const val RESOLVER_UID = 1051
    private const val NOBODY = -1
    private const val DNS_PORT = 53

    /** How often the forecast is looked at, in questions; a stage's own bound is seen at once. */
    private const val LOOK_EVERY = 64L

    /** What the running tunnel gives: the user's rules, its own DNS addresses, and the tool's port with the tool's UID. */
    data class Setting(
        val rules: OwnerStages.Rules = OwnerStages.Rules(),
        val dns: Set<InetAddress> = emptySet(),
        val port: InetSocketAddress? = null,
        val tool: Int = NOBODY,
    )

    /** What the screens and the notification show: null where the phone loses nothing. */
    data class View(val lines: List<OwnerStages.Line>, val stage: Stage, val leftMs: Long?, val warned: Boolean, val unseen: Boolean)

    @Volatile
    private var questions: OwnerQuestions? = null

    /** What was read of this phone's code; null until [begin]'s thread has it. */
    @Volatile
    var leak: OwnerLeak.Found? = null
        private set

    /** Debug builds may lower them ([OwnerStages.Bounds]) and have the phone taken for one that loses descriptors. */
    @Volatile
    var bounds = OwnerStages.Bounds()

    @Volatile
    var forced = false

    @Volatile
    var setting = Setting()
        set(value) {
            if (field.port != value.port || field.tool != value.tool) port.forget()
            field = value
            publish()
        }

    /** Whether the running tunnel has the tool left out for the stop ([OwnerStages.toolOut]): the service sets it. */
    @Volatile
    var toolIsOut = false

    /** Called off the main thread where the stage, or whether the tool is left out, changes, and when the user is to be told. */
    @Volatile
    var changed: (() -> Unit)? = null

    @Volatile
    private var seen: Triple<Stage, Boolean, Boolean>? = null
    private val port = PortWatch(SystemClock::elapsedRealtime)
    private val viewFlow = MutableStateFlow<View?>(null)
    val view: StateFlow<View?> get() = viewFlow.asStateFlow()

    /** Whether this phone's Android loses a descriptor at each question, or cannot be told not to. */
    val losing: Boolean
        get() = forced || (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && leak?.reading != OwnerLeak.Reading.CLOSES)

    val stage: Stage get() = if (losing) OwnerStages.stage(count(), bounds) else Stage.ALL

    /** Whether no question is asked any more, so that every new flow has no name. */
    val stopped: Boolean get() = stage == Stage.STOPPED

    /** Whether the tool is to be left out of the tunnel now. */
    val leavesTool: Boolean get() = losing && OwnerStages.toolOut(count(), bounds, setting.rules)

    /** Whether flows without a name go through the tool: once the questions stopped, and only with the tool left out. */
    val unnamedToTool: Boolean
        get() = stopped && toolIsOut && OwnerStages.way(setting.rules) == OwnerStages.Way.TOOL

    /** The questions as the bounds take them: the count, and what another VPN app may have asked before. */
    private fun count(): Long {
        val q = questions ?: return 0
        return (q.sinceStart() ?: q.sinceProcess) + if (q.unseen) bounds.unseen else 0
    }

    /** At each start of the tunnel, before the first question. [taken]: Android's VPN slot was taken since the last run. */
    fun begin(context: Context, taken: Boolean) {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.Q && !debuggable) return
        val app = context.applicationContext
        val q = questions ?: OwnerQuestions(Kept(app), SystemClock::elapsedRealtime).also { questions = it }
        if (losing && OwnerStages.unseen(otherVpnApps(app), q.counted() != false, SystemClock.elapsedRealtime(), taken)) q.mayHaveMissed()
        seen = null
        if (leak == null) {
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                leak = read(app)
                look()
            }, "owner-leak").start()
        }
        publish()
    }

    /** Whether another app on the phone can run a VPN, the user's tool among them. */
    private fun otherVpnApps(context: Context): Boolean =
        context.packageManager.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE), 0)
            .any { it.serviceInfo?.packageName != context.packageName }

    /** The UID Android names for the connection, or what stands for it unasked; -1 for none. Throws as Android does. */
    fun uid(connectivity: ConnectivityManager, protocol: Int, local: InetSocketAddress, remote: InetSocketAddress): Int {
        val ask = { counted(questions) { connectivity.getConnectionOwnerUid(protocol, local, remote) } }
        if (!losing) return ask()
        val given = setting
        val said = if (protocol == OsConstants.IPPROTO_TCP && toolIsOut && local == given.port) {
            port.owner(given.tool, count() < bounds.reserve, ask)
        } else {
            val lookup = remote.port == DNS_PORT && remote.address in given.dns
            when (OwnerStages.answer(stage, lookup, given.rules)) {
                Answer.ASK -> ask()
                Answer.RESOLVER -> RESOLVER_UID
                Answer.NONE -> NOBODY
            }
        }
        val q = questions
        if (q != null && (q.sinceProcess % LOOK_EVERY == 0L || seen?.first != stage || seen?.second != leavesTool)) look()
        return said
    }

    /** The engine or a search found the tool's port not the tool's: it is asked about again at once. */
    fun portRefused() = port.forget()

    /**
     * Asks and counts it, whatever the answer. One Android refused is not counted: this app not being the VPN, it threw
     * before Android opened anything.
     */
    internal fun counted(questions: OwnerQuestions?, ask: () -> Int): Int = ask().also { questions?.asked() }

    private fun perDay(): Long? = questions?.let { q ->
        val since = q.since() ?: return null
        OwnerStages.perDay(q.sinceStart() ?: return null, SystemClock.elapsedRealtime() - since)
    }

    /** Whether the user is to be told, by the count or by the phone's own rate; kept once it is ([OwnerQuestions.tell]). */
    private fun warned(): Boolean = losing &&
        ((questions?.told ?: 0) >= OwnerQuestions.WARNED || OwnerStages.warns(count(), perDay(), bounds))

    /** Looks at where the count stands, and says so once where it changed. */
    @Synchronized
    private fun look() {
        val now = Triple(stage, leavesTool, warned())
        if (seen == now) return
        seen = now
        publish()
        changed?.invoke()
    }

    /** Debug builds: looked at now, as after a changed bound. */
    fun looked() = look()

    private fun publish() {
        val q = questions
        viewFlow.value = if (q == null || !losing) {
            null
        } else {
            val left = OwnerStages.leftMs(count(), perDay(), bounds)
            val warned = warned()
            val sure = leak?.reading == OwnerLeak.Reading.LEAKS
            View(OwnerStages.lines(sure, stage, warned, left, setting.rules, q.unseen), stage, left, warned, q.unseen)
        }
    }

    /** What the user is to be told now and was not yet in this boot, told with this call; null for nothing new. */
    fun news(): View? {
        val q = questions ?: return null
        val shown = view.value ?: return null
        val what = if (shown.stage == Stage.STOPPED) OwnerQuestions.STOPPED else if (shown.warned) OwnerQuestions.WARNED else OwnerQuestions.NOTHING
        if (what <= q.told) return null
        q.tell(what)
        return shown
    }

    /** The questions since the system process started and this process's, for the debug dump: `-` where not known. */
    fun said(): String = questions?.let { "since-start ${it.sinceStart() ?: "-"} here ${it.sinceProcess}" } ?: "since-start - here -"

    /** For the debug dump: the stage and what follows from it. */
    fun state(): String = "losing $losing stage ${stage.name.lowercase()} warned ${view.value?.warned ?: false} unseen " +
        "${questions?.unseen ?: false} tool-out $toolIsOut unnamed-to-tool $unnamedToTool"

    /** This phone's reading: kept once for each build of its system and each version of the rule, else read now. */
    private fun read(context: Context): OwnerLeak.Found {
        val settings = SealedSettings.of(context)
        val section = settings.section(Stores.NETWORK_STATE)
        val of = "${OwnerLeak.VERSION} ${Build.FINGERPRINT}"
        if (section.getString(LEAK_OF, null) == of) {
            val kept = OwnerLeak.Reading.entries.firstOrNull { it.name == section.getString(LEAK, null) }
            if (kept != null) return OwnerLeak.Found(kept, section.getString(LEAK_WHY, null).orEmpty())
        }
        val found = OwnerLeak.ofPhone()
        if (!Frozen.on) {
            settings.afterOpen {
                section.edit {
                    putString(LEAK, found.reading.name)
                    putString(LEAK_WHY, found.why)
                    putString(LEAK_OF, of)
                }
            }
        }
        return found
    }

    /** The count in the sealed settings' section of Android's own state ([TunnelState]). */
    private class Kept(private val context: Context) : OwnerQuestions.Store {
        private val settings = SealedSettings.of(context)
        private val section get() = settings.section(Stores.NETWORK_STATE)
        override val boot: Int by lazy { TunnelState.boot(context) }

        // While a tunnel runs on after a wipe (Frozen) nothing is written: a count left behind would tell of it.
        override val opened: Boolean get() = settings.state == SealedSettings.State.OPEN && !Frozen.on
        override fun read(): OwnerQuestions.Kept? = if (section.contains(COUNT)) {
            OwnerQuestions.Kept(
                section.getInt(COUNT_BOOT, -1),
                section.getLong(COUNT, 0),
                section.getLong(COUNT_BEGAN, 0),
                section.getBoolean(COUNT_UNSEEN, false),
                section.getInt(COUNT_TOLD, OwnerQuestions.NOTHING),
            )
        } else {
            null
        }

        override fun write(kept: OwnerQuestions.Kept) = section.edit {
            putInt(COUNT_BOOT, kept.boot)
            putLong(COUNT, kept.upTo)
            putLong(COUNT_BEGAN, kept.began)
            putBoolean(COUNT_UNSEEN, kept.unseen)
            putInt(COUNT_TOLD, kept.told)
        }
    }
}
