package org.visadahyu.datapavan.network.outside

/**
 * The clears of what was read, for the readings, which are made on another thread: one that began before a clear, or while it went on,
 * says nothing after it. The engine's own count goes to nought in the midst of the clear, so a reading beside that would compare
 * what Android counted before with what the engine counted after, and call the tunnel's traffic outside.
 */
internal class Clears {
    private var count = 0

    /** What a reading that begins now keeps, for [since]. */
    @Synchronized
    fun now(): Int = count

    /** Does [work], and whether it did: not where anything was cleared since [at] was kept. No clear goes on meanwhile. */
    @Synchronized
    fun since(at: Int, work: () -> Unit): Boolean {
        if (at != count) return false
        work()
        return true
    }

    /** A clear: the [engine]'s, then what else is to go, [then]. */
    fun clear(engine: () -> Unit, then: () -> Unit) {
        raise {}
        engine()
        raise(then)
    }

    @Synchronized
    private fun raise(then: () -> Unit) {
        count++
        then()
    }
}
