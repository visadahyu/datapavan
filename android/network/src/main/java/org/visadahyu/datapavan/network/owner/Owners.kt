package org.visadahyu.datapavan.network.owner

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Process
import android.os.SystemClock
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
import org.visadahyu.datapavan.network.owner.OwnerStages.NOBODY
import org.visadahyu.datapavan.network.owner.OwnerStages.Stage
import org.visadahyu.datapavan.network.owner.OwnerStages.Unnamed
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
    private const val COUNT_UNTIL = "owner_questions_until"
    private const val COUNT_STARTED = "owner_questions_started"
    private const val COUNT_MISSED = "owner_questions_missed"
    private const val COUNT_A_DAY = "owner_questions_a_day"
    private const val COUNT_TOLD = "owner_questions_told"
    private const val LEAK = "owner_leak"
    private const val LEAK_WHY = "owner_leak_why"
    private const val LEAK_OF = "owner_leak_of"

    /** Android's resolver (AID_DNS), whose lookups the engine takes for no app's (ADR 0058). */
    private const val RESOLVER_UID = 1051
    private const val DNS_PORT = 53

    /** How often the forecast is looked at, in flows; a stage's own bound is seen at once. */
    private const val LOOK_EVERY = 64L

    /**
     * What the running tunnel gives: the user's rules, its own DNS addresses, and the tool's port, UID and package. Set
     * where the engine is told of it next, so that the two never differ for longer than that takes.
     */
    data class Setting(
        val rules: OwnerStages.Rules = OwnerStages.Rules(),
        val dns: Set<InetAddress> = emptySet(),
        val port: InetSocketAddress? = null,
        val tool: Int = NOBODY,
        val toolPackage: String? = null,
    )

    /**
     * What the screens and the notification show: null where the phone loses nothing. [toolOut]: the user's tool is left out of the
     * tunnel already, which it is from some time before the stop on ([OwnerStages.Bounds.turn]), its own lookups with it.
     */
    data class View(
        val lines: List<OwnerStages.Line>, val stage: Stage, val leftMs: Long?, val warned: Boolean, val unseen: Boolean, val toolOut: Boolean = false,
    )

    /** Where the count stands, as far as anything is done of it ([look]). */
    private data class Standing(val stage: Stage, val near: Boolean, val leaves: Int, val warned: Boolean, val unseen: Boolean)

    @Volatile
    private var questions: OwnerQuestions? = null

    /** What was read of this phone's code; null until [begin], or its thread where nothing was kept, has it. */
    @Volatile
    var leak: OwnerLeak.Found? = null
        private set

    /** Debug builds may lower them ([OwnerStages.Bounds]) and have the phone taken for one that loses descriptors. */
    @Volatile
    var bounds = OwnerStages.Bounds()

    @Volatile
    var forced = false

    /** Whether a tunnel runs, whose rules [setting] says. */
    @Volatile
    private var runs = false

    @Volatile
    var setting = Setting()
        set(value) {
            if (field.port != value.port || field.tool != value.tool) port.forget()
            field = value
            publish()
        }

    /** The app the tunnel's last set-up was to leave out for the stop, and the one it did, by UID ([setUp]). */
    @Volatile
    var asked = NOBODY
        private set

    @Volatile
    var toolOut = NOBODY
        private set

    /** What the engine was last told flows without a name do, with the chain: the service sets it as it hands the chain. */
    @Volatile
    var handed = Unnamed.AS_BEFORE

    /**
     * Whether the engine was handed blocking in this run, which always covers flows without a name
     * ([org.visadahyu.datapavan.network.blocking.Coverage.handed]): until it was, the questions go on past the stop ([told]).
     */
    @Volatile
    var covered = false

    /**
     * Whether the engine lets through what has no name, as the service last handed it the choices of internet per app (ADR 0067, decision
     * 2 (g)): until it does, with an app limited, the questions go on past the stop, or every app would lose its internet there ([told]).
     */
    @Volatile
    var letThrough = false

    /** Called off the main thread where something is to be done or said anew ([Standing]). */
    @Volatile
    var changed: (() -> Unit)? = null

    @Volatile
    private var seen: Standing? = null
    private val port = PortWatch(SystemClock::elapsedRealtime)
    private val viewFlow = MutableStateFlow<View?>(null)
    val view: StateFlow<View?> get() = viewFlow.asStateFlow()

    /** Whether this phone's Android loses a descriptor at each question, or cannot be told not to ([OwnerStages.loses]). */
    val losing: Boolean
        get() = forced || OwnerStages.loses(Build.VERSION.SDK_INT, leak?.reading)

    val stage: Stage get() = if (losing) OwnerStages.stage(count(), bounds) else Stage.ALL

    /** Whether the stop is near enough, or there, that what comes with it is made ready ([OwnerStages.Bounds.turn]). */
    val near: Boolean get() = losing && count() >= bounds.turn

    /** The UID of the app to leave out of the tunnel now: the tool's, for the stop, or [NOBODY]. */
    val leaves: Int get() = if (losing) OwnerStages.leaves(count(), bounds, setting.rules, setting.tool) else NOBODY

    /** What the engine is to be told flows without a name do. */
    val unnamed: Unnamed get() = OwnerStages.unnamed(near, setting.rules, toolIsOut)

    /** Whether the tool of now is the app that the running tunnel has left out for the stop. */
    private val toolIsOut: Boolean get() = toolOut != NOBODY && toolOut == setting.tool

    /**
     * Whether the engine was told what flows without a name do, for each of the user's rules that needs their app: until
     * then the questions go on past the stop, within the reserve, so that no flow meets a rule the engine has not.
     */
    private val told: Boolean get() = setting.rules.let { (!it.tool || handed != Unnamed.AS_BEFORE) && (!it.blocking || covered) && (!it.cut || letThrough) }

    /** The stage the questions go by: as [stage], but past the stop, within the reserve, until the engine was [told]. */
    private val asking: Stage get() = stage.let { if (it == Stage.STOPPED && !told && count() < bounds.reserve) Stage.NEEDED else it }

    /**
     * Whether Android is asked whose a new flow is, a lookup aside: else none has a name, not for want of Android's, and the
     * screens say so ([org.visadahyu.datapavan.network.activity.NowRows.Says.UNASKED]).
     */
    val asks: Boolean get() = !losing || OwnerStages.answer(asking, lookup = false, setting.rules) == Answer.ASK

    /** The questions as the bounds take them: those counted, and what stands for the time nobody counted. */
    private fun count(): Long = questions?.let { (it.sinceStart() ?: it.sinceProcess) + missed(it) } ?: 0

    private fun missed(q: OwnerQuestions): Long = OwnerStages.missed(q.missedMs, q.perDay.takeIf { it > 0 }, bounds)

    /**
     * At each start of the tunnel, before the first question. [taken]: Android's VPN slot was taken since the last run, so
     * that another VPN app ran, on the phone still or not; [alwaysOn]: Android itself starts this app's VPN, as at each start
     * of its own.
     */
    fun begin(context: Context, taken: Boolean, alwaysOn: Boolean) {
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.Q && !debuggable) return
        val app = context.applicationContext
        val q = questions ?: OwnerQuestions(Kept(app), SystemClock::elapsedRealtime, System::currentTimeMillis) { bounds.usual }
        q.begin(others = taken || otherVpnApps(app), alwaysOn = alwaysOn, installedMs = installedMs(app))
        if (leak == null) leak = keptReading(app)
        started(q)
        if (leak == null) {
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                leak = read(app)
                look()
            }, "owner-leak").start()
        }
    }

    /** The rest of [begin], without Android: the tunnel runs from now on, and [q] counts. The JVM tests' start too. */
    internal fun started(q: OwnerQuestions?) {
        questions = q
        seen = null
        handed = Unnamed.AS_BEFORE
        covered = false
        asked = NOBODY
        toolOut = NOBODY
        runs = true
        publish()
    }

    /** The tunnel stopped: the count is kept as it is, and what the user chose is no longer said, nor asked by. */
    fun ended() {
        changed = null
        questions?.end()
        if (questions?.forgotten == true) questions = null
        runs = false
        asked = NOBODY
        toolOut = NOBODY
        handed = Unnamed.AS_BEFORE
        covered = false
        letThrough = false
        setting = Setting()
    }

    /**
     * ADR 0047's wipe: nothing of the count is written again or shown, so that nothing tells of what was before it. A tunnel
     * that runs on goes by it to its end; the next start counts as an app that was just installed does.
     */
    fun wiped() {
        questions?.forget()
        if (!runs) questions = null
        publish()
    }

    /** The tunnel was set up to leave the app [asked] out for the stop, and has [out] left out for it, by UID. */
    fun setUp(asked: Int, out: Int) {
        this.asked = asked
        toolOut = out
        publish()
    }

    /** Whether another app on the phone can run a VPN, the user's tool among them. */
    private fun otherVpnApps(context: Context): Boolean =
        context.packageManager.queryIntentServices(Intent(VpnService.SERVICE_INTERFACE), 0)
            .any { it.serviceInfo?.packageName != context.packageName }

    /** For how long this app has been on the phone, by the wall clock; since ever where that cannot be told. */
    private fun installedMs(context: Context): Long = try {
        @Suppress("DEPRECATION")
        val since = System.currentTimeMillis() - context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        if (since >= 0) since else Long.MAX_VALUE / 2
    } catch (e: PackageManager.NameNotFoundException) {
        Long.MAX_VALUE / 2
    }

    /**
     * The UID Android names for the connection, or what stands for it unasked; -1 for none. [search]: asked by a search for
     * the user's tool, which is let ask within the reserve, since under ADR 0047's profile no tool is known at a start.
     * Throws as Android does.
     */
    fun uid(connectivity: ConnectivityManager, protocol: Int, local: InetSocketAddress, remote: InetSocketAddress, search: Boolean = false): Int =
        uid(protocol, local, remote, search) { connectivity.getConnectionOwnerUid(protocol, local, remote) }

    internal fun uid(protocol: Int, local: InetSocketAddress, remote: InetSocketAddress, search: Boolean = false, android: () -> Int): Int {
        val q = questions
        q?.met()
        val ask = { counted(q, android) }
        if (!losing) return ask()
        val given = setting
        val said = when {
            protocol == TCP && local == given.port && toolIsOut -> port.owner(given.tool, count() < bounds.reserve, ask)
            search && count() < bounds.reserve -> ask()
            else -> {
                val lookup = remote.port == DNS_PORT && remote.address in given.dns
                when (OwnerStages.answer(asking, lookup, given.rules)) {
                    Answer.ASK -> ask()
                    Answer.RESOLVER -> RESOLVER_UID
                    Answer.NONE -> NOBODY
                }
            }
        }
        if (q != null && (q.flows % LOOK_EVERY == 0L || seen?.stage != stage || seen?.near != near)) look()
        return said
    }

    /** The engine or a search found the tool's port not the tool's: it is asked about again at once. */
    fun portRefused() = port.forget()

    /**
     * Asks and counts it, whatever the answer. One Android refused is not counted: this app not being the VPN, it threw
     * before Android opened anything.
     */
    internal fun counted(questions: OwnerQuestions?, ask: () -> Int): Int = ask().also { questions?.asked() }

    private fun perDay(): Long? = questions?.let { q -> OwnerStages.perDay(q.sinceStart() ?: return null, q.countedMs() ?: return null) }

    /** Whether the user is to be told, by the count or by the phone's own rate; kept once it is ([OwnerQuestions.tell]). */
    private fun warned(): Boolean = losing &&
        ((questions?.told ?: 0) >= OwnerQuestions.WARNED || OwnerStages.warns(count(), perDay(), bounds))

    private fun unseen(): Boolean = losing && questions?.let { OwnerStages.unseen(missed(it), bounds) } == true

    /** Looks at where the count stands, and says so once where it changed. */
    @Synchronized
    private fun look() {
        questions?.settle()
        val now = Standing(stage, near, leaves, warned(), unseen())
        if (seen == now) return
        seen = now
        publish()
        changed?.invoke()
    }

    /** Looked at now: after a changed bound of a debug build's, and at the tunnel's start. */
    fun looked() = look()

    private fun publish() {
        val q = questions
        viewFlow.value = if (q == null || !losing || Frozen.on || q.forgotten) {
            null
        } else {
            val rules = setting.rules.takeIf { runs }
            val left = OwnerStages.leftMs(count(), perDay(), bounds, rules)
            val warned = warned()
            val sure = leak?.reading == OwnerLeak.Reading.LEAKS
            View(OwnerStages.lines(sure, stage, warned, left, rules, unseen()), stage, left, warned, unseen(), toolOut != NOBODY)
        }
    }

    /** What the user is to be told now and was not yet in this boot, told with this call; null for nothing new. */
    fun news(): View? {
        val q = questions ?: return null
        publish()
        val shown = view.value ?: return null
        val what = if (shown.stage == Stage.STOPPED) OwnerQuestions.STOPPED else if (shown.warned) OwnerQuestions.WARNED else OwnerQuestions.NOTHING
        if (what <= q.told) return null
        q.tell(what)
        return shown
    }

    /** The questions since the system process started and this process's, for the debug dump: `-` where not known. */
    fun said(): String = questions?.let { "since-start ${it.sinceStart() ?: "-"} here ${it.sinceProcess}" } ?: "since-start - here -"

    /** For the debug dump: the stage and what follows from it. */
    fun state(): String = "losing $losing stage ${stage.name.lowercase()} warned ${view.value?.warned ?: false} unseen ${unseen()} " +
        "missed ${questions?.let(::missed) ?: 0} tool-out ${toolOut != NOBODY} unnamed ${handed.name.lowercase().replace('_', '-')} covered $covered"

    /** The reading kept for this build of the phone's system and this version of the rule; null where none is, or not now. */
    private fun keptReading(context: Context): OwnerLeak.Found? {
        val section = SealedSettings.of(context).section(Stores.NETWORK_STATE)
        if (section.getString(LEAK_OF, null) != readingOf()) return null
        val kept = OwnerLeak.Reading.entries.firstOrNull { it.name == section.getString(LEAK, null) } ?: return null
        return OwnerLeak.Found(kept, section.getString(LEAK_WHY, null).orEmpty())
    }

    private fun readingOf() = "${OwnerLeak.VERSION} ${Build.FINGERPRINT}"

    /** This phone's reading: kept once for each build of its system and each version of the rule, else read now. */
    private fun read(context: Context): OwnerLeak.Found {
        keptReading(context)?.let { return it }
        val found = OwnerLeak.ofPhone()
        if (!TunnelState.leavesNoTrace && found.kept) {
            val settings = SealedSettings.of(context)
            settings.afterOpen {
                settings.section(Stores.NETWORK_STATE).edit {
                    putString(LEAK, found.reading.name)
                    putString(LEAK_WHY, found.why)
                    putString(LEAK_OF, readingOf())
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

        // While a tunnel runs on after a wipe, or came back after one, nothing is written: a count left behind would tell of it.
        override val opened: Boolean get() = settings.state == SealedSettings.State.OPEN && !TunnelState.leavesNoTrace
        override fun read(): OwnerQuestions.Kept? = if (section.contains(COUNT)) {
            OwnerQuestions.Kept(
                boot = section.getInt(COUNT_BOOT, -1),
                upTo = section.getLong(COUNT, 0),
                began = section.getLong(COUNT_BEGAN, 0),
                until = section.getLong(COUNT_UNTIL, 0),
                started = section.getLong(COUNT_STARTED, 0),
                missedMs = section.getLong(COUNT_MISSED, 0),
                perDay = section.getLong(COUNT_A_DAY, 0),
                told = section.getInt(COUNT_TOLD, OwnerQuestions.NOTHING),
            )
        } else {
            null
        }

        override fun write(kept: OwnerQuestions.Kept) {
            // A phone that is known to lose nothing has no count to keep: a debug build's is in memory alone there.
            if (leak != null && !losing) return
            section.edit {
                putInt(COUNT_BOOT, kept.boot)
                putLong(COUNT, kept.upTo)
                putLong(COUNT_BEGAN, kept.began)
                putLong(COUNT_UNTIL, kept.until)
                putLong(COUNT_STARTED, kept.started)
                putLong(COUNT_MISSED, kept.missedMs)
                putLong(COUNT_A_DAY, kept.perDay)
                putInt(COUNT_TOLD, kept.told)
            }
        }
    }

    /** `IPPROTO_TCP`, as the engine and Android name it: a constant of its own, since the JVM tests have none of Android's. */
    private const val TCP = 6
}
