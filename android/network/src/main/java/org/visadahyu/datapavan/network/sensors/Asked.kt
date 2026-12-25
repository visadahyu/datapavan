package org.visadahyu.datapavan.network.sensors

/** A moment two recordings were told apart, and the app Android gives sound to then ([Candidates.favoured]), once read. */
internal class Apart(var contest: Contest) {
    var favoured: String? = null
    var settled = false
}

/** Which app: a [Question] and its answer, asked once for a recording or a camera's use, at its start. */
internal class Asked(val kind: SensorKind, at: Moment, val named: Named) {
    /** Its moment, by the time since the phone started, and by the wall clock as it is set now ([SensorLog.clockSet]). */
    var elapsed = at.elapsed
        private set
    var wall = at.wall
    val interactive = at.interactive

    /** The apps of the use's start, ranked. */
    var ranked = Inferred(Basis.NOT_YET)

    /**
     * The first moment it was told apart from another recording, which "Now" ranks it by; and the first such moment away
     * from any call, the one the history may show: two ranked by a call's own recording would tell of the call.
     */
    var first: Apart? = null
    var away: Apart? = null

    val shown: Inferred get() = by(first)
    val kept: Inferred get() = by(away)

    private fun by(apart: Apart?) = if (apart == null || ranked.basis != Basis.EVENTS) ranked else
        ranked.copy(candidates = Candidates.contested(ranked.candidates, apart.favoured, apart.contest.silenced))

    fun aparts(): List<Apart> = listOfNotNull(first, away).distinct()

    /** Whether [apart] is to be answered: once more too where nothing was known when it was. */
    fun open(apart: Apart) = !apart.settled || ranked.basis != Basis.EVENTS

    /** The moments still to be told of. */
    fun open(): List<Long> = listOfNotNull(wall.takeIf { ranked.basis != Basis.EVENTS }) + aparts().filter(::open).map { it.contest.wall }

    /** Of those, the ones a reading is still to come for; one that cannot be known is told as such. */
    fun waits(): List<Long> = listOfNotNull(wall.takeIf { ranked.basis == Basis.NOT_YET }) + aparts().filter { !it.settled }.map { it.contest.wall }

    /** Whether what the history gets waits for a reading. */
    val keptWaits: Boolean get() = ranked.basis == Basis.NOT_YET || away?.settled == false

    /** Goes from here on by what was away from any call, as the history does: "Now" too, once a call's hour is over (L5). */
    fun forgetCall() {
        first = away
    }

    /** Holds no moment of its own any more, where all of them are told: it began beside a call whose hour is over (L5). */
    fun forgetMoments() {
        if (open().isNotEmpty()) return
        elapsed = 0
        wall = 0
        aparts().forEach { it.contest = it.contest.copy(wall = 0, elapsed = 0) }
    }
}
