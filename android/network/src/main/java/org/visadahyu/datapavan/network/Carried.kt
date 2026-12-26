package org.visadahyu.datapavan.network

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.nio.ByteBuffer
import kotlin.math.ln
import kotlin.random.Random
import org.visadahyu.datapavan.network.summary.EventsNotice
import org.visadahyu.datapavan.network.summary.SummaryNotice

/**
 * What a wipe's frozen copy ([Frozen]) needs to outlive the network part's process, so that the tunnel goes on as it was (the
 * maintainer, 2026-12-22, «بله، راه تازه»; ADR 0047, decision 7, amended that day). Without it a process that dies after a wipe
 * would leave every app going out directly, the ones sent through the tool among them, or, with every app held, a phone
 * without internet, itself a sign.
 *
 * It is kept in Android's own memory, never on the disk: in the *transient extras* of a job of the network part's own. Read in
 * AOSP (`JobSchedulerService`, `JobStore`, `JobStatus`, `Bundle`; Android 10, 14 and 16 by the parts named here): only persisted
 * jobs are written to a file; the extras stay as the bytes they came as, so that `dumpsys jobscheduler` and a bug report print
 * their size and never their content; a job is given back to its own app alone (`getPendingJob`); the death of the app's process
 * keeps it, an update too; a force stop, an uninstall and a restart of the phone take it.
 *
 * **No sign of a wipe.** The job is there for everyone while the tunnel runs, of one size ([SIZE]), with nothing in it until a
 * wipe. Android's dump also says how long ago a job was made, so it is made anew at times drawn at random ([nextMs]): one made at
 * a wipe looks like any other.
 *
 * **Its end.** It goes when the tunnel stops. Where the process died and nothing brought the tunnel back, the job runs out: after
 * [LATENCY_MS] without being made anew, Android runs it, and it is then the last to know that a tunnel ran ([CarriedJob]).
 *
 * **What is in it** is [Frozen.copy]'s to say: never a WireGuard configuration. A count of the tunnel's returns in a row goes with
 * it, for a run after a wipe, which writes nothing to the disk ([Return]).
 */
internal object Carried {
    /** What the job held: the count of returns, and the frozen copy's sections, null for none. */
    class Kept(val returns: Int, val copy: Map<String, Map<String, Any>>?)

    /** The job's extras are always as long as this; a copy that does not fit is not carried, and the apps are then held. */
    const val SIZE = 64 * 1024

    /** How long after it was last made the job runs out. */
    const val LATENCY_MS = 20 * 60 * 1_000L

    private const val MEAN_MS = 5 * 60 * 1_000.0
    private const val LEAST_MS = 10 * 1_000L
    private const val MOST_MS = 15 * 60 * 1_000L

    private const val JOB = 7_300
    private const val KEY = "kept"
    private const val FORMAT: Byte = 1
    private const val HEAD = 1 + 1 + 4
    private const val TAG = "DatapavanCarried"

    /** Whether the tunnel runs in this process, and its returns in a row while nothing may be written to the disk. */
    private var live = false
    private var returns = 0

    /** [returns] and [copy] in [SIZE] bytes, whatever they are; null where the copy does not fit. */
    fun pack(returns: Int, copy: Map<String, Map<String, Any>>?): ByteArray? {
        val content = copy?.let(SealedSettings::encode) ?: ByteArray(0)
        if (content.size > SIZE - HEAD) return null
        return ByteBuffer.allocate(SIZE).put(FORMAT).put(returns.coerceIn(0, 127).toByte()).putInt(content.size).put(content).array()
            .also { content.fill(0) }
    }

    /** What [pack] made, or null for bytes it did not make. */
    fun unpack(bytes: ByteArray?): Kept? {
        if (bytes == null || bytes.size != SIZE || bytes[0] != FORMAT) return null
        val head = ByteBuffer.wrap(bytes, 1, HEAD - 1)
        val returns = head.get().toInt()
        val size = head.getInt()
        if (returns < 0 || size !in 0..SIZE - HEAD) return null
        if (size == 0) return Kept(returns, null)
        return SealedSettings.decode(bytes.copyOfRange(HEAD, HEAD + size))?.let { Kept(returns, it) }
    }

    /**
     * The bytes for the copy as it stands: without the audit's scans where they are what does not fit, since blocking goes on
     * without them, as on a phone not scanned yet; with none where the rest does not, which [Return] then reads as no copy.
     */
    fun packed(returns: Int, copy: Map<String, Map<String, Any>>?): ByteArray =
        pack(returns, copy) ?: pack(returns, copy?.minus(Frozen.SCANS)) ?: checkNotNull(pack(returns, null))

    /**
     * When the job is made anew, from [random], uniform in 0 until 1: after a time that says nothing of the one before, five
     * minutes in the mean, and always before it runs out.
     */
    fun nextMs(random: Random = Random.Default): Long = (-ln(1 - random.nextDouble()) * MEAN_MS).toLong().coerceIn(LEAST_MS, MOST_MS)

    /** The tunnel is up: the job is there from now on. [goesOn] keeps the count of a return after a wipe. */
    @Synchronized
    fun begin(context: Context, goesOn: Boolean) {
        live = true
        if (!goesOn) returns = 0
        // Off the main thread: 64 KB to Android, and the copy put together.
        NetworkProcess.later { again(context)?.let { TunnelState.jobHeld(context, it) } }
    }

    /**
     * The job made anew with the copy as it stands, while the tunnel runs: at its times, and at once at a wipe. Whether Android
     * took it; null where no tunnel runs.
     */
    @Synchronized
    fun again(context: Context): Boolean? = if (live) make(context, Frozen.copy()) else null

    /** The tunnel ran long enough: a row of returns ended. */
    @Synchronized
    fun ranSound() {
        returns = 0
    }

    /** Counts a return before its start, in the job alone, with the [copy] the job had: after a wipe, or with the settings closed. */
    @Synchronized
    fun count(context: Context, inARow: Int, copy: Map<String, Map<String, Any>>?) {
        returns = inARow
        make(context, copy)
    }

    /** The tunnel stopped, or stays off: nothing is kept. */
    @Synchronized
    fun end(context: Context) {
        live = false
        returns = 0
        takeAway(context)
    }

    /** Also from the job's own process ([CarriedJob]). */
    fun takeAway(context: Context) {
        scheduler(context)?.cancel(JOB)
    }

    /** What the job of the process before holds; null for no job, or bytes of another build. */
    fun read(context: Context): Kept? = try {
        unpack(scheduler(context)?.getPendingJob(JOB)?.transientExtras?.getByteArray(KEY))
    } catch (e: RuntimeException) {
        Log.w(TAG, "The job could not be read", e)
        null
    }

    private fun make(context: Context, copy: Map<String, Map<String, Any>>?): Boolean {
        val bytes = packed(returns, copy)
        return try {
            schedule(context, Bundle().apply { putByteArray(KEY, bytes) })
        } finally {
            bytes.fill(0)
        }
    }

    /** The job made anew with [held] as it is: by [make], and by the job itself, which has it from Android and opens nothing of it. */
    fun schedule(context: Context, held: Bundle): Boolean {
        val job = JobInfo.Builder(JOB, ComponentName(context, CarriedJob::class.java))
            .setMinimumLatency(LATENCY_MS)
            .setTransientExtras(held)
            .build()
        return try {
            (scheduler(context)?.schedule(job) == JobScheduler.RESULT_SUCCESS).also { if (!it) Log.w(TAG, "Android did not take the job") }
        } catch (e: RuntimeException) {
            // As a maker's Android may refuse it: a death after a wipe then holds every app, and nothing counts it.
            Log.w(TAG, "Android refused the job", e)
            false
        }
    }

    /**
     * What the job does where it is run while the tunnel's service [runs]: it makes itself anew, and takes that back where the
     * service is gone by then. The tunnel's end takes the job away before the service goes and once more as it goes, so none is left
     * behind by an end in between, to start the tunnel twenty minutes after the user's stop.
     */
    fun goesOn(runs: () -> Boolean, again: () -> Unit, takeAway: () -> Unit): Boolean {
        if (!runs()) return false
        again()
        if (!runs()) takeAway()
        return true
    }

    private fun scheduler(context: Context): JobScheduler? = context.applicationContext.getSystemService(JobScheduler::class.java)
}

/**
 * The job of [Carried]. Android runs it only where it was not made anew for [Carried.LATENCY_MS]: on a phone that slept, where it
 * makes itself anew; or because the tunnel's process died and no service of it was made again. The tunnel's end takes the job
 * away, so one that runs with no tunnel says that nothing told its end: it shows the notice first, whatever comes, and then has
 * the network part come back ([Return.Untold]).
 *
 * **In a process of its own, `:returns`,** which holds nothing else and lives for the job alone. Android runs no job in a process that it
 * gave up for its crashes (`JobSchedulerService.isComponentUsable`, `AppErrors`; read in 10 to 17), so that a job in the network part's
 * might never come where nothing else is left: in run 51109419413 on Android 15 the new process ended 0.9 s after it began, before
 * its first line, Android made no third, and nothing said that the tunnel was off. Which of its rules that was is not known (ADR 0034).
 * A binding by the app itself makes such a process good again. On Android 10 and 11 the whole app is given up, not one process, so there
 * this one has no job either until the user opens Datapavan.
 *
 * The network part answers by what it does with the job: it takes it away or makes it anew, which ends this one ([onStopJob]).
 * Where no answer comes within [ANSWER_MS] the notice is shown again, with its sound.
 */
class CarriedJob : JobService() {
    private val main = Handler(Looper.getMainLooper())
    private var asked: ServiceConnection? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (Carried.goesOn({ Return.tunnelRuns(this) }, { Carried.schedule(this, params.transientExtras) }, { Carried.takeAway(this) })) return false
        Log.i("DatapavanCarried", "The tunnel is off and nothing said so")
        Notices.show(this, Notices.Kind.STOPPED, true, quiet = true)
        SummaryNotice.cancel(this)
        EventsNotice.cancel(this)
        val binding = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        asked = binding
        bindService(Intent(this, Return.Untold::class.java), binding, Context.BIND_AUTO_CREATE)
        main.postDelayed({
            letGo()
            if (!Return.tunnelRuns(this)) {
                // One that stands without having sounded would keep this one from it.
                Notices.show(this, Notices.Kind.STOPPED, false)
                Notices.show(this, Notices.Kind.STOPPED, true)
            }
            jobFinished(params, false)
        }, ANSWER_MS)
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        main.removeCallbacksAndMessages(null)
        letGo()
        return false
    }

    private fun letGo() {
        asked?.let(::unbindService)
        asked = null
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        letGo()
        super.onDestroy()
    }

    private companion object {
        const val ANSWER_MS = 30_000L
    }
}
