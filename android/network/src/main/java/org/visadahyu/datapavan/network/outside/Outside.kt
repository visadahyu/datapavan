package org.visadahyu.datapavan.network.outside

import android.content.Context
import android.os.Process
import android.os.SystemClock
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.visadahyu.datapavan.network.Engine
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.Stretches

/**
 * What went outside the tunnel, as Android counted it (BH4, DESIGN §13.3): the readings that [Ledger] asks for, made one at a time on a
 * thread of their own, and what "Now" says of them. The service tells it each start, stop and change of the tunnel; "Now" that it is
 * on the screen.
 *
 * **When Android is asked:** two to four times at a start, a stop and a changed list, within some 35 seconds, and once a minute while
 * "Now" shows an app that the user left out. Never else: no timer of its own, no alarm, nothing that wakes the phone. After a wipe
 * nothing is asked until the tunnel stops ([Frozen]).
 *
 * In this process's memory alone. It goes with the process, with a wipe, and under ADR 0047's profile at each screen-off and
 * screen-on ([clear]).
 */
internal object Outside {
    /**
     * What "Now" says: the apps the user left out of the running tunnel, and whether Datapavan has the usage access it needs, which is not
     * said to be missing where Android gave no count for another reason.
     */
    data class Told(val access: Boolean = true, val lines: List<LeftOutLine> = emptyList())

    /** A tunnel about to end: since when, and what the engine had carried by then. */
    class Ending(val at: Long, val carried: Ways)

    private val flow = MutableStateFlow(Told())
    val told: StateFlow<Told> get() = flow.asStateFlow()

    /** When this process last asked Android for its counts, by the time since the phone started ([lastAsked]). */
    @Volatile
    var lastAsked: Long? = null
        private set

    private val worker by lazy {
        ScheduledThreadPoolExecutor(1) { Thread(it, "network-counts").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
    }

    /** Whether anything was asked of the worker in this process: until then there is nothing to clear. */
    @Volatile
    private var used = false

    /** Each [clear], so that a reading under way then says nothing after it; [flow] is set under its lock. */
    private val clears = Clears()

    // The worker's alone.
    private val counts = AndroidCounts { Counted.parse(Engine.nativeCounted()) }
    private var ledger: Ledger? = null
    private var services: Set<Int>? = null
    private var waiting: ScheduledFuture<*>? = null
    private val period = Period()

    /** The looks of "Now", while it is on the screen. */
    private val looks = Looks()

    private fun now() = SystemClock.elapsedRealtime()

    /** [task] on the worker, with the ledger, then the next reading's turn. */
    private fun post(context: Context, task: (Ledger) -> Unit) {
        val app = context.applicationContext
        used = true
        worker.execute {
            val here = ledger ?: Ledger(Process.myUid(), countsHigh(), tell = ::tell).also { ledger = it }
            task(here)
            publish(clears.begin(), here)
            pump(app, here)
        }
    }

    /** A stretch's sum is known, or will not be. */
    private fun tell(stretch: Any, ways: Ways?) = Stretches.moved(stretch as Stretches.Stretch, Stretches.Moved(ways))

    private fun publish(of: Int?, ledger: Ledger) = clears.since(of) {
        flow.value = flow.value.copy(lines = ledger.told())
    }

    private fun pump(context: Context, ledger: Ledger, soonest: Long = 0) {
        waiting?.cancel(false)
        val due = ledger.due() ?: return
        waiting = worker.schedule({ read(context, ledger) }, (due - now()).coerceAtLeast(soonest), TimeUnit.MILLISECONDS)
    }

    private fun read(context: Context, ledger: Ledger) {
        if (ledger.isShown && looks.left(now())) {
            ledger.shown(null)
            return pump(context, ledger)
        }
        // A clear is under way, whose own turn on this thread comes next.
        val of = clears.begin() ?: return pump(context, ledger, CLEAR_MS)
        if (Frozen.on) {
            ledger.drop()
            publish(of, ledger)
            return
        }
        val wall = System.currentTimeMillis()
        if (!ledger.begun || period.over(now(), wall)) {
            if (ledger.begun) ledger.lost(now())
            period.begin(now(), wall)
        }
        // Said before it too: Android may answer the guided check with the count that this one is having made.
        lastAsked = now()
        val reading = counts.read(context, period, ledger.wantsInterfaces, settled = ledger.closes)
        lastAsked = now()
        if (ledger.hasLines) {
            ledger.services = services ?: counts.services(context).also { services = it }
            ledger.check { counts.uidOf(context, it) }
        }
        // What was read before a clear is not for after it: the clear's own turn comes next.
        val access = reading != null || counts.allowed(context)
        clears.since(of) {
            if (reading == null) ledger.lost(now()) else ledger.read(reading)
            flow.value = Told(access, ledger.told())
        }
        pump(context, ledger)
    }

    // --- The tunnel's, from the service -------------------------------------------------------------------------------

    /** The tunnel is about to end: Android is asked at once, beside the end, which waits for nothing. */
    fun ending(context: Context): Ending? {
        if (Frozen.on) return null
        // The engine's count first: what it carries between the two is then taken off, and never told as outside.
        val carried = Counted.parse(Engine.nativeCounted()).sum()
        val ending = Ending(now(), carried)
        post(context) { it.edge(ending.at) }
        return ending
    }

    /** The tunnel ends now, [last] what the engine carried in all; with no [ending], nothing of it is kept. */
    fun ended(context: Context, ending: Ending?, last: Counted) = post(context) {
        if (ending == null) it.drop() else it.stopped(ending.at, (last.sum() - ending.carried).floored())
    }

    /** A start of the tunnel is under way, which leaves apps out ([leavesOut]) or not: when it began. */
    fun starting(context: Context, leavesOut: Boolean): Long {
        val at = now()
        if (!Frozen.on) post(context) { if (leavesOut || it.waits) it.edge(at) }
        return at
    }

    /** The tunnel is up, its start begun at [at], with [outside] left out, null where nothing is to be said; [stretch] ended with it. */
    fun started(context: Context, at: Long, outside: LeftOutside?, stretch: Stretches.Stretch?) {
        val now = outside.takeUnless { Frozen.on }
        post(context) {
            services = null
            it.started(at, now, stretch)
        }
    }

    /** The running tunnel is about to be set up again, with another list of apps left out where [another]: when it began. */
    fun changing(context: Context, another: Boolean): Long {
        val at = now()
        if (!Frozen.on && (another || used)) {
            post(context) {
                it.interrupted()
                if (another) it.edge(at)
            }
        }
        return at
    }

    fun changed(context: Context, at: Long, outside: LeftOutside?) {
        val now = outside.takeUnless { Frozen.on }
        post(context) { it.changed(at, now) }
    }

    // --- "Now", the clears and the audit -----------------------------------------------------------------------------

    /** "Now" is on the screen and goes on counting: called each second while it is. */
    fun looked(context: Context) {
        if (Frozen.on) return
        val at = now()
        if (looks.look(at)) post(context) { it.shown(at) }
    }

    /**
     * All that was read goes at once, as at a wipe, and at each screen-off and screen-on under ADR 0047's profile, with the [engine]'s
     * live view, whose count of what it carried this is compared with; what comes after begins once the screen is on ([goesOn]).
     */
    fun clear(context: Context, goesOn: Boolean, engine: () -> Unit) {
        val at = now()
        val one = clears.clear(engine) {
            flow.value = flow.value.copy(lines = flow.value.lines.map { LeftOutLine(it.uid, it.packages, at) })
        }
        if (!goesOn) looks.gone()
        if (!used) return clears.done(one)
        post(context) {
            it.clear(at, goesOn && !Frozen.on)
            clears.done(one)
        }
    }

    /** How soon a reading that finds a clear under way is tried again. */
    private const val CLEAR_MS = 20L
}
