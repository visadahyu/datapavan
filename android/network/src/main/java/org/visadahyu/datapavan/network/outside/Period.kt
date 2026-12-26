package org.visadahyu.datapavan.network.outside

/**
 * The one period that a row of readings asks Android for, so that the difference of two is what moved between them. It begins at a
 * two-hour mark a day before the first of them, since Android keeps its counts by two hours and spreads a late one over those
 * before, and ends long after the last, so that no reading ends inside it.
 *
 * Android files what it counts by the phone's clock. A clock set far enough puts what follows outside the period, or what came before:
 * then the row is over, and what was open with it.
 */
internal class Period {
    /** Its two ends, by the phone's clock. */
    var from = 0L
        private set
    val to: Long get() = from + LONG_MS

    private var begun = 0L
    private var clock = 0L

    /** A period for the readings from now on: [now] by the time since the phone started, [wall] by its clock. */
    fun begin(now: Long, wall: Long) {
        from = Math.floorDiv(wall - DAY_MS, BUCKET_MS) * BUCKET_MS
        begun = now
        clock = wall - now
    }

    /** Whether a reading made now can no longer be compared with those before it. */
    fun over(now: Long, wall: Long): Boolean = now - begun > LASTS_MS || Math.abs(wall - now - clock) > CLOCK_MS

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1_000L
        const val BUCKET_MS = 2 * 60 * 60 * 1_000L

        /** How long the period is, and how long its readings go on, a clock set forward within [CLOCK_MS] among them. */
        const val LONG_MS = 61 * DAY_MS
        const val LASTS_MS = 50 * DAY_MS
        const val CLOCK_MS = 12 * 60 * 60 * 1_000L
    }
}
