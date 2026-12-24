package org.visadahyu.datapavan.network.outside

/**
 * Whether "Now" is on the screen, by its looks, one each second while it is. Told from more than one thread. A look after a pause is the
 * screen come back: its counts are proven anew at once, not at the next minute's turn.
 */
internal class Looks {
    private var last: Long? = null

    /** A look at [now], by the time since the phone started: whether "Now" came on the screen with it. */
    @Synchronized
    fun look(now: Long): Boolean {
        val was = last
        last = now
        return was == null || now - was > PAUSE_MS
    }

    /** The screen went off, or a wipe was made: the next look comes back, however soon. */
    @Synchronized
    fun gone() {
        last = null
    }

    /** Whether "Now" has left the screen by [now]: the next look is then one that comes back. */
    @Synchronized
    fun left(now: Long): Boolean {
        val was = last ?: return true
        if (now - was > PAUSE_MS) last = null
        return last == null
    }

    private companion object {
        const val PAUSE_MS = 5_000L
    }
}
