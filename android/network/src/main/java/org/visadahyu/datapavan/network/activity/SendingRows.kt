package org.visadahyu.datapavan.network.activity

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import org.visadahyu.datapavan.network.R

/**
 * One sentence on an app that kept sending: its words, and what stands in them, in this order: a length of time in [seconds], and
 * whole [numbers]; or [many], whose words go by [times], which stands in them.
 */
internal data class SendingSay(
    @StringRes val words: Int,
    val seconds: Int? = null,
    val numbers: List<Long> = emptyList(),
    val heading: Boolean = false,
    @PluralsRes val many: Int? = null,
    val times: Int = 0,
)

/**
 * What is said of an app that kept sending, mostly in small packets (ADR 0061, decision 3), from the engine's [Snapshot.Sending]:
 * for how long, how fast and how much, and in which state; pure functions, so that the JVM tests hold every word. It tells how the
 * app sent and never what: no word of any of it names what an upload may carry (ADR 0025, decision 4), but for the one sentence of
 * limits, which stands directly below every statement and names the likely causes. No mark, no colour, and no order of the apps by
 * it. From the engine's memory alone, for the window that "Now" shows; it is written nowhere.
 */
internal object SendingRows {
    /**
     * On the app's row in "Now": only a time in some of which the app was in the background or its notification could show; [tool]
     * is whether the app is a circumvention tool, whose sending holds that of the apps sent through it.
     */
    fun now(app: Snapshot.App, window: Int, tool: Boolean): List<SendingSay> {
        val said = app.sendingAway.getOrNull(window) ?: return emptyList()
        // One in use throughout can be longer: then this is the longest of the others.
        val alone = app.sending.getOrNull(window)?.times == said.times
        return lines(said, tool, if (alone) R.plurals.sending_more else R.plurals.sending_more_away)
    }

    /**
     * On the app's own page, its history: always, whatever its state, under the time that "Now" shows. Nothing where it did not. What went
     * on for longer than that time [lasts], in seconds, began before it, and says so: else the two would read as a mistake.
     */
    fun page(app: Snapshot.App, window: Int, tool: Boolean, lasts: Long?): List<SendingSay> {
        val said = app.sending.getOrNull(window) ?: return emptyList()
        val time = when (window) {
            Snapshot.TEN_MINUTES -> R.string.now_window_ten
            Snapshot.HOUR -> R.string.now_window_hour
            else -> R.string.now_window_screen
        }
        return listOf(SendingSay(time, heading = true)) +
            lines(said, tool, R.plurals.sending_more, if (lasts != null && said.seconds > lasts) R.string.sending_kept_into else R.string.sending_kept)
    }

    /** How long a [window] of "Now" lasts, in seconds; null for one since the screen came on, while it is off. */
    fun lasts(snapshot: Snapshot, window: Int): Long? = when (window) {
        Snapshot.TEN_MINUTES -> 600
        Snapshot.HOUR -> 3_600
        else -> snapshot.screenOnSince.takeIf { it > 0 }?.let { (snapshot.taken - it) / 1_000 }
    }

    private fun lines(said: Snapshot.Sending, tool: Boolean, @PluralsRes more: Int, @StringRes kept: Int = R.string.sending_kept): List<SendingSay> = listOfNotNull(
        SendingSay(kept, said.seconds, listOf(nearest(said.packets, said.seconds), nearest(said.bytes * 8, said.seconds * 1_000L))),
        SendingSay(R.string.sending_background, said.background).takeIf { said.background > 0 },
        SendingSay(R.string.sending_notification, said.notification).takeIf { said.notification > 0 },
        SendingSay(0, many = more, times = said.times).takeIf { said.times > 1 },
        SendingSay(R.string.sending_tool).takeIf { tool },
        SendingSay(R.string.sending_limits),
    )

    /** [amount] for each of [of], to the nearest whole number. */
    private fun nearest(amount: Long, of: Number): Long = (amount + of.toLong() / 2) / of.toLong()
}
