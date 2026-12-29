package org.visadahyu.datapavan.network.log

import android.content.Context
import android.os.Handler
import android.os.Looper

/** A shorter retention that waits for the user's yes: the [days] chosen, and how many days of the log go with it, or null where that is not known. */
internal data class ShorterLog(val days: Int, val lost: Int?)

/**
 * What the choice of a retention does, on the network screen and in "Set up again" (ADR 0037, decision 3, amended on 2026-12-29). A choice that keeps
 * every day the log holds is taken at once. One that does not deletes days at once and for good, and a tap can land on it by mistake, since what stands
 * above the choices grows as the VPN starts: it is asked about first ([ask]), with how many days go. The last tap holds, whatever comes of one before it.
 *
 * [kept] is the retention now, read from the log and not from the screen. [lost] tells how many of the log's days a retention does not keep, on the
 * calling thread, later; what is not known is asked about too. Of more answers than one the first counts, so that a question on the screen does not change.
 */
internal class RetentionTaps(
    private val kept: () -> Int,
    private val lost: (Int, (Int?) -> Unit) -> Unit,
    private val choose: (Int) -> Unit,
    private val ask: (ShorterLog?) -> Unit,
) {
    private var taps = 0

    fun tapped(days: Int) {
        cancelled()
        if (days >= kept()) return choose(days)
        val tap = taps
        var told = false
        lost(days) { gone ->
            if (tap == taps && !told) {
                told = true
                if (gone == 0) choose(days) else ask(ShorterLog(days, gone))
            }
        }
    }

    /** The user's yes to what [ask] showed. */
    fun confirmed(shorter: ShorterLog) {
        cancelled()
        choose(shorter.days)
    }

    /** The user's no, or what was asked no longer holds: nothing is chosen, and nothing goes. */
    fun cancelled() {
        taps++
        ask(null)
    }

    companion object {
        /** How long a tap waits for the count: the log's thread may be reading a long day. Then the question comes without a number. */
        private const val COUNT_WAITS_MS = 1_500L

        /** For a screen, over the phone's log; every call comes on the main thread. */
        fun of(context: Context, choose: (Int) -> Unit, ask: (ShorterLog?) -> Unit): RetentionTaps {
            val app = context.applicationContext
            val main = Handler(Looper.getMainLooper())
            return RetentionTaps(
                kept = { ConnectionLog.of(app).retentionDays },
                lost = { days, told ->
                    ConnectionLog.of(app).lostBy(days) { gone -> main.post { told(gone) } }
                    main.postDelayed({ told(null) }, COUNT_WAITS_MS)
                },
                choose = choose,
                ask = ask,
            )
        }
    }
}
