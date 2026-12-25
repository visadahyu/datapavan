package org.visadahyu.datapavan.network.outside

/**
 * The clears of what was read, for the readings, which are made on another thread: one that began before a clear, or while it went on,
 * says nothing after it. The engine's own count goes to nought in the midst of the clear, so a reading beside that would compare
 * what Android counted before with what the engine counted after, and call the tunnel's traffic outside. So would one that began just
 * after it: what the readings are compared with is of that other thread's, and cleared there in its turn ([done]).
 */
internal class Clears {
    private var count = 0
    private var done = 0

    /** What a reading that begins now keeps, for [since]; null for none, while a clear's own turn on the readings' thread has not come. */
    @Synchronized
    fun begin(): Int? = count.takeIf { it == done }

    /** Does [work], and whether it did: not where anything was cleared since [at] was kept. No clear goes on meanwhile. */
    @Synchronized
    fun since(at: Int?, work: () -> Unit): Boolean {
        if (at != count) return false
        work()
        return true
    }

    /** A clear: the [engine]'s, then what else is to go, [then]; which one it was, for [done]. */
    fun clear(engine: () -> Unit, then: () -> Unit): Int {
        raise {}
        engine()
        return raise(then)
    }

    @Synchronized
    private fun raise(then: () -> Unit): Int {
        then()
        return ++count
    }

    /** What the readings are compared with is cleared too, for the clear that [clear] gave as [at] and all before it. */
    @Synchronized
    fun done(at: Int) {
        done = maxOf(done, at)
    }
}
