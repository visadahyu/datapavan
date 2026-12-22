package org.visadahyu.datapavan.network.owner

/**
 * What Datapavan asks Android, and what the user is told, on a phone whose Android 10 loses a descriptor at each question
 * whose a connection is, or may ([OwnerLeak]; ADR 0066, accepted by the maintainer on 2026-12-22). Android's system process
 * has 32,768, and with none left the first window that comes to the front ends it: the phone's Android starts again by
 * itself (docs, runs 51065094649 and 51073287719). So the questions end well before: rules without Android, for the JVM
 * tests; [Owners] and the service act on them.
 */
internal object OwnerStages {
    enum class Stage {
        /** Every question is asked, but for a lookup to the network part's own address ([answer]). */
        ALL,

        /** Only while a rule of the user's needs the app: a tool, a configuration or tracker blocking. */
        NEEDED,

        /** None, but the tool's port's ([PortWatch]), until the phone starts again. */
        STOPPED,
    }

    /**
     * How many questions since Android's system process started: [warn], from which only what a rule needs is asked and the
     * user is told at the latest; [stop], from which none is; [reserve], up to which the tool's port may still be asked
     * for; and [unseen], what another VPN app is taken to have asked where it may have. Debug builds may lower them.
     */
    data class Bounds(val warn: Long = 16_000, val stop: Long = 24_000, val reserve: Long = 30_000, val unseen: Long = 8_000) {
        /** From here on the tool is left out of the tunnel, so that it is out when the questions stop. */
        val turn: Long get() = stop - (stop - warn) / 8
    }

    fun stage(count: Long, bounds: Bounds): Stage = when {
        count >= bounds.stop -> Stage.STOPPED
        count >= bounds.warn -> Stage.NEEDED
        else -> Stage.ALL
    }

    /** What the user chose that depends on a flow's app: apps through the [tool], through a [tunnel], [blocking]. */
    data class Rules(val tool: Boolean = false, val tunnel: Boolean = false, val blocking: Boolean = false) {
        val routed: Boolean get() = tool || tunnel
    }

    enum class Answer {
        /** Android is asked. */
        ASK,

        /** Not asked: Android's own resolver, which on Android 10 sends every app's lookups (ADR 0058). */
        RESOLVER,

        /** Not asked: no app. */
        NONE,
    }

    /**
     * How a flow is answered at [stage], [lookup] being one to the network part's own DNS address on port 53. Such a
     * lookup is not asked about while no app is routed: it goes the same way whoever sent it. While one is, it is, since
     * an app that sends its own lookups has a way of its own then, which Android's resolver's are not given.
     */
    fun answer(stage: Stage, lookup: Boolean, rules: Rules): Answer = when {
        lookup && !rules.routed -> Answer.RESOLVER
        stage == Stage.ALL -> Answer.ASK
        stage == Stage.NEEDED && (rules.routed || rules.blocking) -> Answer.ASK
        else -> Answer.NONE
    }

    /**
     * Where new flows without a name go once the questions stopped. Through the tool, itself left out of the tunnel, where
     * apps are sent through it (the maintainer, 2026-12-22); by the default configuration where apps are sent through one,
     * as before (ADR 0035, question 7); nowhere where both are, since neither way holds for the other's apps.
     */
    enum class Way { DIRECT, TOOL, TUNNEL, NOWHERE }

    fun way(rules: Rules): Way = when {
        rules.tool && rules.tunnel -> Way.NOWHERE
        rules.tool -> Way.TOOL
        rules.tunnel -> Way.TUNNEL
        else -> Way.DIRECT
    }

    /** Whether the tool is left out of the tunnel now: from [Bounds.turn] on, where [way] is the tool. */
    fun toolOut(count: Long, bounds: Bounds, rules: Rules): Boolean = count >= bounds.turn && way(rules) == Way.TOOL

    /** The phone's own rate, in questions a day, from [asked] in [forMs]; null before a quarter of a day was seen. */
    fun perDay(asked: Long, forMs: Long): Long? = if (forMs < DAY_MS / 4) null else asked * DAY_MS / forMs

    /** Whether the user is told now: at [Bounds.warn], or two days before the stop at the phone's own rate. */
    fun warns(count: Long, perDay: Long?, bounds: Bounds): Boolean =
        count >= bounds.warn || (perDay != null && bounds.stop - count <= 2 * perDay)

    /** How long until the stop at the phone's own rate, or null where that is not known; 0 once it is there. */
    fun leftMs(count: Long, perDay: Long?, bounds: Bounds): Long? = when {
        count >= bounds.stop -> 0
        perDay == null || perDay <= 0 -> null
        else -> (bounds.stop - count) * DAY_MS / perDay
    }

    /**
     * Whether another VPN app may have asked since Android's system process started, which nothing tells: only with one on
     * the phone ([others]), and where the network part did not hold Android's one VPN slot all along: it starts now for the
     * first time since ([counted] false) later than [SOON_MS] after the phone, or the slot was taken from it ([taken]).
     */
    fun unseen(others: Boolean, counted: Boolean, sinceBootMs: Long, taken: Boolean): Boolean =
        others && (taken || !counted && sinceBootMs > SOON_MS)

    /** What the screens and the notification say, in this order. */
    enum class Line {
        CURE, WHY, WHY_MAYBE, BY, TODAY, SOON, UNSEEN, UNNAMED, THEN, THEN_TOOL, THEN_TUNNEL, THEN_NOWHERE, THEN_BLOCKING,
        STOPPED, STOPPED_TOOL, STOPPED_TUNNEL, STOPPED_NOWHERE, STOPPED_BLOCKING,
    }

    /**
     * The lines for a phone that loses descriptors, or may ([sure] false), [warned] or not yet: the repair first, then why,
     * then the restart, by when, and what the stop changes for this user's own choices, before it comes and once it has.
     */
    fun lines(sure: Boolean, stage: Stage, warned: Boolean, leftMs: Long?, rules: Rules, unseen: Boolean): List<Line> = buildList {
        add(Line.CURE)
        add(if (sure) Line.WHY else Line.WHY_MAYBE)
        if (unseen) add(Line.UNSEEN)
        val way = way(rules)
        if (stage == Stage.STOPPED) {
            add(
                when (way) {
                    Way.DIRECT -> Line.STOPPED
                    Way.TOOL -> Line.STOPPED_TOOL
                    Way.TUNNEL -> Line.STOPPED_TUNNEL
                    Way.NOWHERE -> Line.STOPPED_NOWHERE
                },
            )
            if (rules.blocking && way != Way.NOWHERE) add(Line.STOPPED_BLOCKING)
            return@buildList
        }
        if (!warned) return@buildList
        add(if (leftMs == null) Line.SOON else if (leftMs < DAY_MS) Line.TODAY else Line.BY)
        if (stage == Stage.NEEDED && !rules.routed && !rules.blocking) {
            add(Line.UNNAMED)
            return@buildList
        }
        add(
            when (way) {
                Way.DIRECT -> Line.THEN
                Way.TOOL -> Line.THEN_TOOL
                Way.TUNNEL -> Line.THEN_TUNNEL
                Way.NOWHERE -> Line.THEN_NOWHERE
            },
        )
        if (rules.blocking && way != Way.NOWHERE) add(Line.THEN_BLOCKING)
    }

    const val DAY_MS = 86_400_000L

    /** A start this soon after the phone's is its start's own, as Android's always-on VPN is. */
    const val SOON_MS = 15 * 60_000L
}

/**
 * Who holds the tool's port while the tool is left out of the tunnel (ADR 0066, decision 5). Android then names no owner of
 * it, as of any app outside: so an app inside that took the port is still named, and refused as before, and none is taken
 * for the tool. That is less than the name was: another app the user left out, or one of another user of the phone, reads
 * as none too. Each session would cost a question, so that an answer that names no stranger holds for [HOLDS_MS], and is
 * forgotten once the engine or a search found the port not the tool's ([forget]).
 */
internal class PortWatch(private val clock: () -> Long) {
    private var good = Long.MIN_VALUE

    @Synchronized
    fun forget() {
        good = Long.MIN_VALUE
    }

    /** The UID to give for the port's end: [tool] where nothing speaks against it, else what Android said; -1 past the reserve. */
    @Synchronized
    fun owner(tool: Int, mayAsk: Boolean, ask: () -> Int): Int {
        val now = clock()
        if (good != Long.MIN_VALUE && now - good < HOLDS_MS) return tool
        if (!mayAsk) return NONE
        val said = ask()
        if (said >= 0 && said != tool) return said.also { good = Long.MIN_VALUE }
        good = now
        return tool
    }

    companion object {
        const val HOLDS_MS = 60_000L
        const val NONE = -1
    }
}
