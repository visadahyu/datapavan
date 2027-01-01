package org.visadahyu.datapavan.verifier

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The yes of this phone's user to something being remembered from now on: on the checked phone a lasting key (ADR 0071, decision 5), on the one that checks
 * the other phone (decision 7). Whoever makes a lasting key or writes a phone down asks for one, and only the button that says so gives it: a test names each
 * place that does (SecondPhoneSourcesTest).
 *
 * It does not outlive what it was said to: once everything was forgotten, by a wipe, the setting "Keep nothing on this phone", a screen that went dark
 * under it or the user, a yes from before holds no more, so that nothing that was under way then is written after it.
 */
internal class Yes private constructor(private val turn: Int) {
    val holds: Boolean get() = turn == turns.get()
    private val used = AtomicBoolean()

    /** Whether it may be acted on now: it holds, and nobody acted on it before. One tap is a yes to one thing. */
    fun use(): Boolean = holds && used.compareAndSet(false, true)

    companion object {
        private val turns = AtomicInteger()

        fun given() = Yes(turns.get())

        /** Ends every yes that was given until now: before anything is forgotten, so that nothing comes after. */
        fun endAll() {
            turns.incrementAndGet()
        }
    }
}
