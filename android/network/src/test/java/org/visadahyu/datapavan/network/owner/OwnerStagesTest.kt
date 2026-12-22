package org.visadahyu.datapavan.network.owner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.owner.OwnerStages.Answer
import org.visadahyu.datapavan.network.owner.OwnerStages.Bounds
import org.visadahyu.datapavan.network.owner.OwnerStages.DAY_MS
import org.visadahyu.datapavan.network.owner.OwnerStages.Line
import org.visadahyu.datapavan.network.owner.OwnerStages.Rules
import org.visadahyu.datapavan.network.owner.OwnerStages.Stage
import org.visadahyu.datapavan.network.owner.OwnerStages.Way

/** What is asked of an Android 10 that loses descriptors, when the user is told, and where flows go after (ADR 0066). */
class OwnerStagesTest {
    private val bounds = Bounds()
    private val none = Rules()
    private val tool = Rules(tool = true)
    private val tunnel = Rules(tunnel = true)
    private val both = Rules(tool = true, tunnel = true)
    private val blocking = Rules(blocking = true)

    /** The bounds the maintainer accepted, each on its edge; the reserve ends below what Android has, 32,768. */
    @Test
    fun theStagesBeginOnTheirBounds() {
        assertEquals(Bounds(16_000, 24_000, 30_000, 8_000), bounds)
        assertEquals(23_000L, bounds.turn)
        val at = listOf(0L, 15_999, 16_000, 23_999, 24_000, 40_000).map { OwnerStages.stage(it, bounds) }
        assertEquals(listOf(Stage.ALL, Stage.ALL, Stage.NEEDED, Stage.NEEDED, Stage.STOPPED, Stage.STOPPED), at)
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

    /** After the stop: through the tool where apps go through it, by the configuration, and nowhere with both. */
    @Test
    fun noWayAfterTheStopIsLooserThanARule() {
        assertEquals(listOf(Way.DIRECT, Way.TOOL, Way.TUNNEL, Way.NOWHERE), listOf(none, tool, tunnel, both).map(OwnerStages::way))
        assertFalse(OwnerStages.toolOut(22_999, bounds, tool))
        assertTrue(OwnerStages.toolOut(23_000, bounds, tool))
        for (rules in listOf(none, tunnel, both, blocking)) assertFalse("$rules", OwnerStages.toolOut(40_000, bounds, rules))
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
        assertEquals(2 * DAY_MS, OwnerStages.leftMs(4_000, 10_000, bounds))
        assertEquals(0L, OwnerStages.leftMs(24_000, null, bounds))
        assertNull(OwnerStages.leftMs(4_000, null, bounds))
        assertNull(OwnerStages.leftMs(4_000, 0, bounds))
    }

    /** Another VPN app may have asked only where one is there and the network part did not hold the slot all along. */
    @Test
    fun whatAnotherVpnAppMayHaveAskedIsReckonedWith() {
        val late = OwnerStages.SOON_MS + 1
        assertTrue(OwnerStages.unseen(others = true, counted = false, sinceBootMs = late, taken = false))
        assertFalse("none on the phone", OwnerStages.unseen(false, counted = false, sinceBootMs = late, taken = true))
        assertFalse("started with the phone", OwnerStages.unseen(true, counted = false, sinceBootMs = late - 1, taken = false))
        assertFalse("counted since", OwnerStages.unseen(true, counted = true, sinceBootMs = late, taken = false))
        assertTrue("the slot was taken meanwhile", OwnerStages.unseen(true, counted = true, sinceBootMs = 1, taken = true))
    }

    /** The repair is the first line, always; then the restart; and before the stop what it changes for this user. */
    @Test
    fun theLinesSayTheRepairFirstAndWhatComes() {
        fun lines(stage: Stage, warned: Boolean, rules: Rules, left: Long? = 3 * DAY_MS, sure: Boolean = true, unseen: Boolean = false) =
            OwnerStages.lines(sure, stage, warned, left, rules, unseen)
        assertEquals(listOf(Line.CURE, Line.WHY), lines(Stage.ALL, false, tool))
        assertEquals(listOf(Line.CURE, Line.WHY_MAYBE, Line.UNSEEN), lines(Stage.ALL, false, none, sure = false, unseen = true))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.BY, Line.THEN_TOOL), lines(Stage.ALL, true, tool))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.TODAY, Line.THEN_TUNNEL), lines(Stage.NEEDED, true, tunnel, DAY_MS - 1))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.SOON, Line.UNNAMED), lines(Stage.NEEDED, true, none, null))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.BY, Line.THEN, Line.THEN_BLOCKING), lines(Stage.NEEDED, true, blocking))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.BY, Line.THEN_NOWHERE), lines(Stage.ALL, true, both.copy(blocking = true)))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.STOPPED), lines(Stage.STOPPED, true, none))
        val stopped = listOf(Line.CURE, Line.WHY, Line.STOPPED_TOOL, Line.STOPPED_BLOCKING)
        assertEquals(stopped, lines(Stage.STOPPED, true, tool.copy(blocking = true)))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.STOPPED_TUNNEL), lines(Stage.STOPPED, true, tunnel))
        assertEquals(listOf(Line.CURE, Line.WHY, Line.STOPPED_NOWHERE), lines(Stage.STOPPED, true, both))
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
        assertEquals("past the reserve nobody is the tool", PortWatch.NONE, owner(-1, mayAsk = false))
    }

    private companion object {
        const val TOOL = 10_200
        const val STRANGER = 10_300
    }
}
