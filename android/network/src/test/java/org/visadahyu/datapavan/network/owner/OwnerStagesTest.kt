package org.visadahyu.datapavan.network.owner

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.owner.OwnerStages.Answer
import org.visadahyu.datapavan.network.owner.OwnerStages.Bounds
import org.visadahyu.datapavan.network.owner.OwnerStages.DAY_MS
import org.visadahyu.datapavan.network.owner.OwnerStages.Line
import org.visadahyu.datapavan.network.owner.OwnerStages.NOBODY
import org.visadahyu.datapavan.network.owner.OwnerStages.Rules
import org.visadahyu.datapavan.network.owner.OwnerStages.Stage
import org.visadahyu.datapavan.network.owner.OwnerStages.Unnamed
import org.visadahyu.datapavan.network.owner.OwnerStages.Way

/** What is asked of an Android 10 that loses descriptors, when the user is told, and where flows go after (ADR 0066). */
class OwnerStagesTest {
    private val bounds = Bounds()
    private val none = Rules()
    private val tool = Rules(tool = true)
    private val tunnel = Rules(tunnel = true)
    private val both = Rules(tool = true, tunnel = true)
    private val blocking = Rules(blocking = true)
    private val locked = Rules(tool = true, lockdown = true)

    /** The bounds the maintainer accepted, each on its edge; the reserve ends below what Android has, 32,768. */
    @Test
    fun theStagesBeginOnTheirBounds() {
        assertEquals(Bounds(16_000, 24_000, 30_000, 16_000), bounds)
        assertEquals(23_000L, bounds.turn)
        val at = listOf(0L, 15_999, 16_000, 23_999, 24_000, 40_000).map { OwnerStages.stage(it, bounds) }
        assertEquals(listOf(Stage.ALL, Stage.ALL, Stage.NEEDED, Stage.NEEDED, Stage.STOPPED, Stage.STOPPED), at)
    }

    /** Android 10 alone, and not before its code was read: a sound one with a high count is never taken for one that stopped. */
    @Test
    fun onlyAnAndroid10WhoseCodeWasReadIsTakenForOneThatLoses() {
        for (reading in listOf(OwnerLeak.Reading.LEAKS, OwnerLeak.Reading.CANNOT_TELL)) {
            assertTrue("$reading", OwnerStages.loses(29, reading))
            for (sdk in listOf(30, 31, 36)) assertFalse("Android $sdk", OwnerStages.loses(sdk, reading))
        }
        assertFalse(OwnerStages.loses(29, OwnerLeak.Reading.CLOSES))
        assertFalse("not read yet", OwnerStages.loses(29, null))
    }

    @Test
    fun onlyWhatARuleNeedsIsAskedInTheSecondStageAndNothingInTheThird() {
        fun flow(stage: Stage, rules: Rules) = OwnerStages.answer(stage, lookup = false, rules)
        for (rules in listOf(none, tool, tunnel, blocking)) {
            assertEquals(Answer.ASK, flow(Stage.ALL, rules))
            assertEquals(Answer.NONE, flow(Stage.STOPPED, rules))
        }
        assertEquals(Answer.NONE, flow(Stage.NEEDED, none))
        for (rules in listOf(tool, tunnel, blocking)) assertEquals("$rules", Answer.ASK, flow(Stage.NEEDED, rules))
    }

    /** A lookup is not asked about, except where an app has a way of its own, which its own lookups keep. */
    @Test
    fun aLookupIsAskedAboutOnlyWhileAnAppIsRouted() {
        fun lookup(stage: Stage, rules: Rules) = OwnerStages.answer(stage, lookup = true, rules)
        for (stage in Stage.entries) {
            assertEquals(Answer.RESOLVER, lookup(stage, none))
            assertEquals(Answer.RESOLVER, lookup(stage, blocking))
        }
        for (rules in listOf(tool, tunnel, both)) {
            assertEquals(Answer.ASK, lookup(Stage.ALL, rules))
            assertEquals(Answer.ASK, lookup(Stage.NEEDED, rules))
            assertEquals("never Android's resolver's looser way", Answer.NONE, lookup(Stage.STOPPED, rules))
        }
    }

    /**
     * After the stop: through the tool where apps go through it, by the configuration, nowhere with both, and nowhere where
     * Android blocks connections without a VPN: a tool left out would have none itself (the review's major 4).
     */
    @Test
    fun noWayAfterTheStopIsLooserThanARule() {
        assertEquals(
            listOf(Way.DIRECT, Way.TOOL, Way.TUNNEL, Way.NOWHERE, Way.LOCKED),
            listOf(none, tool, tunnel, both, locked).map(OwnerStages::way),
        )
        assertEquals("the default configuration is Datapavan's own way out", Way.TUNNEL, OwnerStages.way(tunnel.copy(lockdown = true)))
        assertEquals(Way.DIRECT, OwnerStages.way(blocking.copy(lockdown = true)))
        assertEquals(NOBODY, OwnerStages.leaves(22_999, bounds, tool, TOOL))
        assertEquals(TOOL, OwnerStages.leaves(23_000, bounds, tool, TOOL))
        for (rules in listOf(none, tunnel, both, blocking, locked)) {
            assertEquals("$rules", NOBODY, OwnerStages.leaves(40_000, bounds, rules, TOOL))
        }
    }

    /**
     * What the engine is told of flows without a name: nothing while the stop is far or no tool is used; through the tool only
     * once it is out of the tunnel; else nowhere, with a configuration beside the tool among them (the review's critical 1).
     */
    @Test
    fun flowsWithoutANameGoToAToolThatIsOutOrNowhere() {
        for (rules in listOf(none, tool, tunnel, both, blocking, locked)) for (out in listOf(false, true)) {
            assertEquals(Unnamed.AS_BEFORE, OwnerStages.unnamed(near = false, rules, out))
        }
        for (rules in listOf(none, tunnel, blocking)) assertEquals("$rules", Unnamed.AS_BEFORE, OwnerStages.unnamed(true, rules, false))
        assertEquals(Unnamed.TOOL, OwnerStages.unnamed(true, tool, toolIsOut = true))
        assertEquals("a tool inside would get its own back", Unnamed.NOWHERE, OwnerStages.unnamed(true, tool, toolIsOut = false))
        for (rules in listOf(both, locked, both.copy(lockdown = true))) for (out in listOf(false, true)) {
            assertEquals("$rules $out", Unnamed.NOWHERE, OwnerStages.unnamed(true, rules, out))
        }
        // The marks the engine reads them by (core/net/src/engine: blocks::UNNAMED, chain::NOWHERE; the bridge's own test).
        assertEquals(listOf(null, -1, -2), Unnamed.entries.map { it.mark })
        val installed = { intArrayOf(10_001, TOOL) }
        assertArrayEquals(intArrayOf(10_001), OwnerStages.chained(intArrayOf(10_001), Unnamed.AS_BEFORE, installed))
        assertNull("every app", OwnerStages.chained(null, Unnamed.AS_BEFORE, installed))
        assertArrayEquals(intArrayOf(10_001, -1), OwnerStages.chained(intArrayOf(10_001), Unnamed.TOOL, installed))
        assertArrayEquals("every app, by name", intArrayOf(10_001, TOOL, -2), OwnerStages.chained(null, Unnamed.NOWHERE, installed))
        assertArrayEquals(intArrayOf(-2), OwnerStages.chained(intArrayOf(), Unnamed.NOWHERE, installed))
    }

    @Test
    fun theToolIsLeftOutBesideTheUsersOwnListAndNoneWhileEveryAppIsHeld() {
        assertEquals(setOf("a", "tool"), OwnerStages.leftOut(held = false, setOf("a"), "tool"))
        assertEquals(setOf("a"), OwnerStages.leftOut(held = false, setOf("a"), null))
        assertEquals(emptySet<String>(), OwnerStages.leftOut(held = true, setOf("a"), "tool"))
        // The setup that leaves the tool out waits for a quiet moment only while Android is still asked; one that takes it in never.
        assertTrue(OwnerStages.waits(leaves = 10_123, OwnerStages.Stage.NEEDED))
        assertFalse(OwnerStages.waits(leaves = 10_123, OwnerStages.Stage.STOPPED))
        assertFalse(OwnerStages.waits(leaves = OwnerStages.NOBODY, OwnerStages.Stage.NEEDED))
    }

    /** The phone as the turn meets it: which app the last set-up was to leave out, and what the engine was told. */
    private inner class Phone(var rules: Rules, var uid: Int, var near: Boolean = true) {
        var asked = NOBODY
        var handed = Unnamed.AS_BEFORE
        val steps = mutableListOf<String>()
        private fun leaves() = if (near) OwnerStages.leaves(bounds.stop, bounds, rules, uid) else NOBODY
        private fun unnamed() = OwnerStages.unnamed(near, rules, asked != NOBODY && asked == uid)

        fun turn(): List<String> {
            steps.clear()
            OwnerStages.turn(::leaves, { asked }, ::unnamed, { handed }, {
                handed = unnamed()
                steps += "hand $handed"
            }, {
                assertTrue("never to a tool that is inside, or was another", handed != Unnamed.TOOL)
                asked = leaves()
                steps += "out $asked"
            })
            return steps.toList()
        }
    }

    /**
     * The engine is told before the tunnel is set up and after it, so that at no moment flows without a name go to a tool that
     * is inside. A tool in another's place on the same port, or installed anew, has another UID and is left out in its turn
     * (the review's major 3); with nothing to change, nothing is done.
     */
    @Test
    fun theTurnLetsNoToolInsideGetWhatHasNoName() {
        val phone = Phone(tool, TOOL)
        assertEquals(listOf("hand NOWHERE", "out $TOOL", "hand TOOL"), phone.turn())
        assertEquals(emptyList<String>(), phone.turn())
        phone.uid = STRANGER
        assertEquals("another tool, or the same installed anew", listOf("hand NOWHERE", "out $STRANGER", "hand TOOL"), phone.turn())
        phone.rules = both
        assertEquals("a configuration beside it", listOf("hand NOWHERE", "out $NOBODY"), phone.turn())
        phone.rules = tool
        assertEquals("taken away again", listOf("out $STRANGER", "hand TOOL"), phone.turn())
        phone.rules = locked
        assertEquals("Android blocks without a VPN", listOf("hand NOWHERE", "out $NOBODY"), phone.turn())
        phone.rules = tunnel
        assertEquals(listOf("hand AS_BEFORE"), phone.turn())
        phone.near = false
        phone.rules = tool
        assertEquals("far from the stop", emptyList<String>(), phone.turn())
    }

    /** Told at 16,000, or two days before the stop at the phone's own rate, which needs a quarter of a day to be known. */
    @Test
    fun theUserIsToldAtTheBoundOrTwoDaysAhead() {
        assertNull(OwnerStages.perDay(5_000, DAY_MS / 4 - 1))
        assertEquals(20_000L, OwnerStages.perDay(5_000, DAY_MS / 4))
        assertTrue(OwnerStages.warns(16_000, null, bounds))
        assertFalse(OwnerStages.warns(15_999, null, bounds))
        assertTrue("4,000 a day: two days are 8,000", OwnerStages.warns(16_000, 4_000, bounds))
        assertFalse(OwnerStages.warns(3_999, 10_000, bounds))
        assertTrue(OwnerStages.warns(4_000, 10_000, bounds))
        for (rules in listOf(tool, tunnel, blocking, null)) {
            assertEquals("$rules", 2 * DAY_MS, OwnerStages.leftMs(4_000, 10_000, bounds, rules))
            assertEquals(0L, OwnerStages.leftMs(24_000, null, bounds, rules))
        }
        assertEquals("by the usual rate until its own is known", DAY_MS / 2, OwnerStages.leftMs(16_000, null, bounds, tool))
        assertNull(OwnerStages.leftMs(4_000, 0, bounds, tool))
        // Without a rule that needs an app, the names end with the first stage: the day told is that one.
        assertEquals(DAY_MS, OwnerStages.leftMs(6_000, 10_000, bounds, none))
        assertEquals(0L, OwnerStages.leftMs(16_000, 10_000, bounds, none))
    }

    /** What nobody counted, at the usual rate until the phone's own is known, and then never enough to stop by a guess. */
    @Test
    fun whatNobodyCountedIsTakenByTheTimeItLasted() {
        assertEquals(0L, OwnerStages.missed(0, null, bounds))
        assertEquals(8_000L, OwnerStages.missed(DAY_MS / 2, null, bounds))
        assertEquals("a guess ends the first stage at most", 16_000L, OwnerStages.missed(10 * DAY_MS, null, bounds))
        assertEquals("the phone's own rate is no guess", 19_000L, OwnerStages.missed(10 * DAY_MS, 1_900, bounds))
        assertEquals(60_000L, OwnerStages.missed(4 * DAY_MS, 15_000, bounds))
        assertFalse(OwnerStages.unseen(2_000, bounds))
        assertTrue(OwnerStages.unseen(2_001, bounds))
        assertFalse("ten minutes with another VPN app", OwnerStages.unseen(OwnerStages.missed(600_000, null, bounds), bounds))
    }

    /** Why, then the restart, then what the stop changes for this user, and the newer Android last, always. */
    @Test
    fun theLinesSayTheRestartFirstAndTheNewerAndroidLast() {
        fun lines(stage: Stage, warned: Boolean, rules: Rules?, left: Long? = 3 * DAY_MS, sure: Boolean = true, unseen: Boolean = false) =
            OwnerStages.lines(sure, stage, warned, left, rules, unseen)
        assertEquals(listOf(Line.WHY, Line.CURE), lines(Stage.ALL, false, tool))
        assertEquals(listOf(Line.WHY_MAYBE, Line.UNSEEN, Line.CURE), lines(Stage.ALL, false, none, sure = false, unseen = true))
        assertEquals(listOf(Line.WHY, Line.BY, Line.THEN_TOOL, Line.THEN_NO_UDP, Line.CURE), lines(Stage.ALL, true, tool))
        assertEquals("a tool that carries UDP", listOf(Line.WHY, Line.BY, Line.THEN_TOOL, Line.CURE), lines(Stage.ALL, true, tool.copy(udp = true)))
        assertEquals(listOf(Line.WHY, Line.TODAY, Line.THEN_TUNNEL, Line.CURE), lines(Stage.NEEDED, true, tunnel, DAY_MS - 1))
        assertEquals("nothing is asked: no day comes", listOf(Line.WHY, Line.SOON, Line.UNNAMED, Line.CURE), lines(Stage.NEEDED, true, none, DAY_MS))
        assertEquals(listOf(Line.WHY, Line.BY, Line.THEN, Line.THEN_BLOCKING, Line.CURE), lines(Stage.NEEDED, true, blocking))
        assertEquals(listOf(Line.WHY, Line.BY, Line.THEN_NOWHERE, Line.CURE), lines(Stage.ALL, true, both.copy(blocking = true)))
        assertEquals("said beforehand", listOf(Line.WHY, Line.BY, Line.THEN_LOCKED, Line.CURE), lines(Stage.ALL, true, locked.copy(blocking = true)))
        assertEquals(listOf(Line.WHY, Line.STOPPED, Line.CURE), lines(Stage.STOPPED, true, none))
        val stopped = listOf(Line.WHY, Line.STOPPED_TOOL, Line.STOPPED_NO_UDP, Line.STOPPED_BLOCKING, Line.CURE)
        assertEquals(stopped, lines(Stage.STOPPED, true, tool.copy(blocking = true)))
        // An app whose internet is cut has it again then, unless nobody has any.
        assertEquals(listOf(Line.WHY, Line.BY, Line.THEN, Line.THEN_CUT, Line.CURE), lines(Stage.NEEDED, true, none.copy(cut = true)))
        assertEquals(listOf(Line.WHY, Line.STOPPED, Line.STOPPED_CUT, Line.CURE), lines(Stage.STOPPED, true, none.copy(cut = true)))
        assertEquals(listOf(Line.WHY, Line.STOPPED_NOWHERE, Line.CURE), lines(Stage.STOPPED, true, both.copy(cut = true)))
        assertEquals(listOf(Line.WHY, Line.STOPPED_TUNNEL, Line.CURE), lines(Stage.STOPPED, true, tunnel))
        assertEquals(listOf(Line.WHY, Line.STOPPED_NOWHERE, Line.CURE), lines(Stage.STOPPED, true, both))
        assertEquals(listOf(Line.WHY, Line.STOPPED_LOCKED, Line.CURE), lines(Stage.STOPPED, true, locked))
        // With the tunnel off, nothing the user chose changes, nor is named.
        assertEquals(listOf(Line.WHY, Line.BY, Line.CURE), lines(Stage.ALL, true, null))
        assertEquals(listOf(Line.WHY, Line.STOPPED, Line.CURE), lines(Stage.STOPPED, true, null))
    }

    /** The notification names no tool, configuration or switch of the user's, whatever they chose (the review's major 7). */
    @Test
    fun theNotificationSaysNothingOfWhatTheUserChose() {
        val neutral = setOf(
            Line.CURE, Line.WHY, Line.WHY_MAYBE, Line.UNSEEN, Line.BY, Line.TODAY, Line.SOON, Line.STOPPED, Line.MORE,
        )
        for (stage in Stage.entries) for (chosen in 0 until 32) for (sure in listOf(false, true)) {
            val rules = Rules(chosen and 1 != 0, chosen and 2 != 0, chosen and 4 != 0, chosen and 8 != 0, chosen and 16 != 0)
            val notice = OwnerStages.notice(OwnerStages.lines(sure, stage, warned = true, DAY_MS, rules, unseen = !sure))
            assertTrue("$stage $rules: $notice", neutral.containsAll(notice))
            assertTrue("$notice", notice.first() in setOf(Line.WHY, Line.WHY_MAYBE))
            assertEquals("what it changes, then the newer Android", listOf(Line.MORE, Line.CURE), notice.takeLast(2))
            assertEquals("said that it stopped", stage == Stage.STOPPED, Line.STOPPED in notice)
            assertEquals("and else when", stage != Stage.STOPPED, notice.any { it in setOf(Line.BY, Line.TODAY, Line.SOON) })
        }
    }

    /** The tool left out has no name: none stands for it, a stranger inside the tunnel never does, and one is found again. */
    @Test
    fun aStrangerOnTheToolsPortIsRefused() {
        var now = 0L
        val watch = PortWatch { now }
        var asked = 0
        fun owner(said: Int, mayAsk: Boolean = true) = watch.owner(TOOL, mayAsk) { asked++; said }
        assertEquals("another app's name is handed on", STRANGER, owner(STRANGER))
        assertEquals("and never held for the tool's", STRANGER, owner(STRANGER))
        assertEquals("root's, of a half-open end, too", 0, owner(0))
        assertEquals(TOOL, owner(-1))
        asked = 0
        now = PortWatch.HOLDS_MS - 1
        assertEquals("held for a minute", TOOL, owner(STRANGER))
        assertEquals(0, asked)
        now = PortWatch.HOLDS_MS
        assertEquals("then asked again", STRANGER, owner(STRANGER))
        assertEquals(TOOL, owner(TOOL))
        watch.forget()
        assertEquals("asked at once where the engine refused it", STRANGER, owner(STRANGER))
        assertEquals("past the reserve nobody is the tool", NOBODY, owner(-1, mayAsk = false))
    }

    private companion object {
        const val TOOL = 10_200
        const val STRANGER = 10_300
    }
}
