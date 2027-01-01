package org.visadahyu.datapavan.verifier

/**
 * What is said to a person who aims the live camera, from what each frame came to (ADR 0071, unit 2b). Many frames come in a second, and a screen reader speaks
 * every change, so words stand for [WORDS_MS] at least before others take their place, and they are what the frames of the last [LOOK_MS] came to, not one alone.
 * That a code was read is told sooner, after [COUNT_MS]; where the next one was read meanwhile, its number alone is.
 */
internal class Aiming(private val clock: () -> Long) {
    private class Heard(val at: Long, val read: PictureRead)

    private val last = ArrayDeque<Heard>()
    private var said: PictureRead? = null
    private var since = clock()

    /** What happens once and waits to be told: that the codes did not fit together, and then how many were read. */
    private val once = ArrayDeque<PictureRead.Code>()

    /** What stands from now on, where the newest frame came to [read]; null before the first words. */
    fun heard(read: PictureRead): PictureRead? {
        val now = clock()
        last.addLast(Heard(now, read))
        while (now - last.first().at > LOOK_MS) last.removeFirst()
        if (read is PictureRead.Code && (read.read == AnswerCodes.Read.NEW || read.read == AnswerCodes.Read.DO_NOT_FIT)) {
            once.removeAll { it.read == read.read }
            once.addLast(read)
        }
        if (once.isNotEmpty()) {
            if (said == null || now - since >= COUNT_MS) say(once.removeFirst(), now)
        } else if (now - since >= if (said == null) LOOK_MS else WORDS_MS) {
            // A code is not found in every frame that it stands in, least of all one that is small or moves: a few that found it say more than the rest.
            val found = last.filter { it.read != NONE }
            val told = if (found.size >= FEW && found.size * SHARE >= last.size) found else last
            val most = told.groupingBy { it.read }.eachCount().maxBy { it.value }.key
            if (most != said) say(most, now)
        }
        return said
    }

    private fun say(read: PictureRead, now: Long) {
        said = read
        since = now
        last.clear()
    }

    companion object {
        const val WORDS_MS = 3_000L
        const val COUNT_MS = 1_000L
        const val LOOK_MS = 1_000L

        /** So many frames that found a code, and one in so many of all, are enough to speak of it. */
        private const val FEW = 2
        private const val SHARE = 4
        private val NONE = PictureRead.Failed(PictureFailure.NO_CODE)
    }
}
