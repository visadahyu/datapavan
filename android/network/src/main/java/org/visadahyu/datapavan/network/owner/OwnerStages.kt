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

        /** None, but the tool's port's ([PortWatch]) and a search's for the tool, until the phone starts again. */
        STOPPED,
    }

    /**
     * How many questions since Android's system process started: [warn], from which only what a rule needs is asked and the
     * user is told at the latest; [stop], from which none is; [reserve], up to which the tool's port may still be asked
     * for. [usual] is what a phone is taken to ask in a day until its own rate is known: a little above the estimate for
     * one in ordinary use. Debug builds may lower them.
     */
    data class Bounds(val warn: Long = 16_000, val stop: Long = 24_000, val reserve: Long = 30_000, val usual: Long = 16_000) {
        /**
         * From here on what comes with the stop is made ready: the tool left out of the tunnel, and the engine told what
         * flows without a name do, so that all of it stands when the questions stop.
         */
        val turn: Long get() = stop - (stop - warn) / 8
    }

    /**
     * Whether what follows holds on this phone: on Android 10 alone ([sdk]), where its code loses the descriptor or cannot be
     * told not to. While it is not [reading] yet, for some milliseconds of a first start, it is asked as any phone: a sound
     * one whose count is high would else read as stopped until then.
     */
    fun loses(sdk: Int, reading: OwnerLeak.Reading?): Boolean = sdk == ANDROID_10 && reading != null && reading != OwnerLeak.Reading.CLOSES

    fun stage(count: Long, bounds: Bounds): Stage = when {
        count >= bounds.stop -> Stage.STOPPED
        count >= bounds.warn -> Stage.NEEDED
        else -> Stage.ALL
    }

    /**
     * What the user chose that depends on a flow's app: apps through the [tool], through a [tunnel], [blocking], and an app
     * whose internet is cut ([cut], ADR 0067, decision 2 (g)). And what
     * decides how it goes on after the stop: whether Android blocks connections without a VPN ([lockdown]), and whether
     * the tool carries UDP ([udp]), which is off unless the user turned it on.
     */
    data class Rules(
        val tool: Boolean = false,
        val tunnel: Boolean = false,
        val blocking: Boolean = false,
        val cut: Boolean = false,
        val lockdown: Boolean = false,
        val udp: Boolean = false,
    ) {
        val routed: Boolean get() = tool || tunnel

        /** Whether any of them needs a flow's app, so that Android is asked to the stop, not to the first stage's end alone. */
        val ask: Boolean get() = routed || blocking || cut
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
        // An app that sends its own lookups is asked about while any app is cut too: its names must not go out (ADR 0067).
        lookup && !rules.routed && !rules.cut -> Answer.RESOLVER
        stage == Stage.ALL -> Answer.ASK
        stage == Stage.NEEDED && rules.ask -> Answer.ASK
        else -> Answer.NONE
    }

    /**
     * Where new flows without a name go once the questions stopped. Through the tool, itself left out of the tunnel, where
     * apps are sent through it (the maintainer, 2026-12-22); by the default configuration where apps are sent through one,
     * as before (ADR 0035, question 7); nowhere where both are, since neither way holds for the other's apps; and nowhere
     * where Android blocks connections without a VPN, since an app left out of the tunnel has none then: the tool stays
     * inside, where its own connections cannot be told from the apps'.
     */
    enum class Way { DIRECT, TOOL, TUNNEL, NOWHERE, LOCKED }

    fun way(rules: Rules): Way = when {
        rules.tool && rules.tunnel -> Way.NOWHERE
        rules.tool && rules.lockdown -> Way.LOCKED
        rules.tool -> Way.TOOL
        rules.tunnel -> Way.TUNNEL
        else -> Way.DIRECT
    }

    /** The app's UID to leave out of the tunnel now: [tool]'s from [Bounds.turn] on, where [way] is the tool; else [NOBODY]. */
    fun leaves(count: Long, bounds: Bounds, rules: Rules, tool: Int): Int =
        if (count >= bounds.turn && way(rules) == Way.TOOL) tool else NOBODY

    /**
     * Whether the set-up that leaves the tool out may wait for a quiet moment: while Android is still asked ([stage]), so that
     * flows have names and the tool's own never go back to it. The one that takes an app in again never waits.
     */
    fun waits(leaves: Int, stage: Stage): Boolean = leaves != NOBODY && stage != Stage.STOPPED

    /** What the engine does with a flow of no named app while a chain is on: its [mark] goes among the chain's apps. */
    enum class Unnamed(val mark: Int?) {
        /** As ever: refused, or by the default configuration. */
        AS_BEFORE(null),

        /** Through the tool, as a chained app's (the engine's `blocks::UNNAMED`). */
        TOOL(-1),

        /** Nowhere, before any configuration is looked at (the engine's `chain::NOWHERE`). */
        NOWHERE(-2),
    }

    /**
     * What the engine is told of flows without a name: from [Bounds.turn] on ([near]), so that nothing is left to do when the
     * questions stop. Through the tool only where the tunnel that runs has this very tool left out ([toolIsOut]): one inside
     * it would have its own connections sent back to itself. With the tool in use and that not so, nowhere: with a
     * configuration beside it they would leave by the default one, a chained app's among them.
     */
    fun unnamed(near: Boolean, rules: Rules, toolIsOut: Boolean): Unnamed = when {
        !near || !rules.tool -> Unnamed.AS_BEFORE
        way(rules) == Way.TOOL && toolIsOut -> Unnamed.TOOL
        else -> Unnamed.NOWHERE
    }

    /** The chain's apps as the engine takes them: the [chosen] ones, or null for every app, with [unnamed]'s mark. */
    fun chained(chosen: IntArray?, unnamed: Unnamed, installed: () -> IntArray): IntArray? {
        val mark = unnamed.mark ?: return chosen
        return (chosen ?: installed()) + mark
    }

    /** The apps left out of the tunnel: the user's own list, and the [tool] while it is to be out; none while every app is held. */
    fun leftOut(held: Boolean, chosen: Set<String>, tool: String?): Set<String> = if (held) emptySet() else chosen + setOfNotNull(tool)

    /**
     * Takes the tunnel and the engine to where they are to be, in an order that lets no flow go a wrong way: the engine is told
     * first ([hand]), so that it sends nothing to the tool any more before that is inside the tunnel again; then the tunnel
     * is set up ([setUp]) where another app is to be out of it than the last set-up was for ([asked]), told apart by UID,
     * since a tool taken in another's place, or installed anew, is another; then the engine again, where that changed what
     * it is to do.
     */
    fun turn(leaves: () -> Int, asked: () -> Int, unnamed: () -> Unnamed, handed: () -> Unnamed, hand: () -> Unit, setUp: () -> Unit) {
        if (unnamed() != handed()) hand()
        if (leaves() == asked()) return
        setUp()
        if (unnamed() != handed()) hand()
    }

    /** The phone's own rate, in questions a day, from [asked] in [forMs]; null before a quarter of a day was seen. */
    fun perDay(asked: Long, forMs: Long): Long? = if (forMs < DAY_MS / 4) null else asked * DAY_MS / forMs

    /**
     * The questions taken for a time in which nobody counted ([OwnerQuestions.missedMs]), at the phone's own rate; while
     * that is not known, at the usual one, but then at most as many as end the first stage: nothing is stopped by a guess.
     */
    fun missed(ms: Long, perDay: Long?, bounds: Bounds): Long =
        if (perDay != null) ms * perDay / DAY_MS else minOf(ms * bounds.usual / DAY_MS, bounds.warn)

    /** Whether so many were [missed] that the user is told of it: an eighth of the first stage, not a short pause's. */
    fun unseen(missed: Long, bounds: Bounds): Boolean = missed > bounds.warn / 8

    /** Whether the user is told now: at [Bounds.warn], or two days before the stop at the phone's own rate. */
    fun warns(count: Long, perDay: Long?, bounds: Bounds): Boolean =
        count >= bounds.warn || (perDay != null && bounds.stop - count <= 2 * perDay)

    /**
     * How long Android is still asked, at the phone's own rate, or at the usual one while that is not known: to the stop, or for
     * a user without a rule that needs it ([rules]) to the first stage's end; 0 once that is there, and null at no rate.
     */
    fun leftMs(count: Long, perDay: Long?, bounds: Bounds, rules: Rules?): Long? {
        val rate = perDay ?: bounds.usual
        val end = if (rules?.ask == false) bounds.warn else bounds.stop
        return if (count >= end) 0 else if (rate <= 0) null else (end - count) * DAY_MS / rate
    }

    /** What the screens and the notification say, in this order. */
    enum class Line {
        WHY, WHY_MAYBE, UNSEEN, BY, TODAY, SOON, UNNAMED,
        THEN, THEN_TOOL, THEN_TUNNEL, THEN_NOWHERE, THEN_LOCKED, THEN_NO_UDP, THEN_BLOCKING, THEN_CUT,
        STOPPED, STOPPED_TOOL, STOPPED_TUNNEL, STOPPED_NOWHERE, STOPPED_LOCKED, STOPPED_NO_UDP, STOPPED_BLOCKING, STOPPED_CUT,

        /** In the notification alone: where to read what it changes ([notice]). */
        MORE,

        /** What repairs it for good, a newer Android: always the last, since a restart is what every such phone can have. */
        CURE,
    }

    /**
     * The lines for a phone that loses descriptors, or may ([sure] false), [warned] or not yet: why, and that a restart gives
     * the room back; then the restart, by when, and what the stop changes for this user's own choices, before it comes and once
     * it has; and last the newer Android that repairs it.
     * [rules] is null while the tunnel is off, when nothing changes for any of them.
     */
    fun lines(sure: Boolean, stage: Stage, warned: Boolean, leftMs: Long?, rules: Rules?, unseen: Boolean): List<Line> =
        untilRestart(sure, stage, warned, leftMs, rules, unseen) + Line.CURE

    private fun untilRestart(sure: Boolean, stage: Stage, warned: Boolean, leftMs: Long?, rules: Rules?, unseen: Boolean): List<Line> = buildList {
        add(if (sure) Line.WHY else Line.WHY_MAYBE)
        if (unseen) add(Line.UNSEEN)
        val stopped = stage == Stage.STOPPED
        if (!stopped && !warned) return@buildList
        if (stage == Stage.NEEDED && rules?.ask == false) {
            // Nothing is asked any more, so that the count stands and no day can be told.
            add(Line.SOON)
            add(Line.UNNAMED)
            return@buildList
        }
        if (!stopped) add(if (leftMs == null) Line.SOON else if (leftMs < DAY_MS) Line.TODAY else Line.BY)
        if (rules == null) {
            if (stopped) add(Line.STOPPED)
            return@buildList
        }
        val way = way(rules)
        add(
            when (way) {
                Way.DIRECT -> if (stopped) Line.STOPPED else Line.THEN
                Way.TOOL -> if (stopped) Line.STOPPED_TOOL else Line.THEN_TOOL
                Way.TUNNEL -> if (stopped) Line.STOPPED_TUNNEL else Line.THEN_TUNNEL
                Way.NOWHERE -> if (stopped) Line.STOPPED_NOWHERE else Line.THEN_NOWHERE
                Way.LOCKED -> if (stopped) Line.STOPPED_LOCKED else Line.THEN_LOCKED
            },
        )
        if (way == Way.NOWHERE || way == Way.LOCKED) return@buildList
        if (way == Way.TOOL && !rules.udp) add(if (stopped) Line.STOPPED_NO_UDP else Line.THEN_NO_UDP)
        if (rules.blocking) add(if (stopped) Line.STOPPED_BLOCKING else Line.THEN_BLOCKING)
        if (rules.cut) add(if (stopped) Line.STOPPED_CUT else Line.THEN_CUT)
    }

    /**
     * The notification's lines, from the screens' [lines]: those that say nothing of what the user chose, since anyone who
     * holds the phone may read it, ADR 0047's profile on or off; what the stop changes is on the network screen.
     */
    fun notice(lines: List<Line>): List<Line> = buildList {
        addAll(lines.filter { it in NEUTRAL })
        if (Line.STOPPED !in lines && lines.any { it in STOPPED }) add(Line.STOPPED)
        add(Line.MORE)
        add(Line.CURE)
    }

    private val NEUTRAL = setOf(Line.WHY, Line.WHY_MAYBE, Line.UNSEEN, Line.BY, Line.TODAY, Line.SOON, Line.STOPPED)
    private val STOPPED = setOf(Line.STOPPED_TOOL, Line.STOPPED_TUNNEL, Line.STOPPED_NOWHERE, Line.STOPPED_LOCKED)

    private const val ANDROID_10 = 29
    const val DAY_MS = 86_400_000L

    /** No app's UID. */
    const val NOBODY = -1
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
        if (!mayAsk) return OwnerStages.NOBODY
        val said = ask()
        if (said >= 0 && said != tool) return said.also { good = Long.MIN_VALUE }
        good = now
        return tool
    }

    companion object {
        const val HOLDS_MS = 60_000L
    }
}
