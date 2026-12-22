package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.log.AppState

/** When a changed list of the apps left out is taken (ADR 0041, amended on 2026-12-22). */
class LeftOutTurnTest {
    /** "At the next start" was told of a new network as the one exception, not of an update of Advanced. */
    @Test
    fun aSetupForTheRoutesAloneLeavesTheListAsItWaits() {
        assertTrue(LeftOutTurn.takes(differs = true, forRoutes = false))
        assertFalse(LeftOutTurn.takes(differs = true, forRoutes = true))
        assertFalse("the same list", LeftOutTurn.takes(differs = false, forRoutes = false))
    }

    /** The seconds, from the first look on, after which the moment is there, for the totals [looks]; null for never. */
    private fun quietAfter(vararg looks: Map<String, Long>, seconds: Int = 3): Int? {
        val moment = QuietMoment(seconds)
        return looks.indexOfFirst { moment.next(it) }.takeIf { it >= 0 }
    }

    private fun moved(vararg totals: Long) = totals.map { mapOf("a" to it, "b" to 7L) }.toTypedArray()

    @Test
    fun theMomentIsSomeSecondsInARowInWhichNothingMoved() {
        assertEquals("three seconds after the first look", 3, quietAfter(*moved(5, 5, 5, 5, 5)))
        assertEquals("a byte moved in the third begins it anew", 6, quietAfter(*moved(5, 5, 5, 6, 6, 6, 6)))
        assertEquals("an app that goes on moves it away for good", null, quietAfter(*moved(5, 6, 7, 8, 9, 10, 11, 12)))
        assertEquals("the first look alone says nothing", null, quietAfter(*moved(5, 5), seconds = 2))
        assertEquals(5, QuietMoment.SECONDS)
    }

    @Test
    fun aTotalThatFellIsNoTraffic() {
        // A minute that left its window, or the live memory cleared at a screen-off.
        assertEquals(3, quietAfter(*moved(500, 20, 0, 0)))
        assertEquals("but an app first seen is", 4, quietAfter(mapOf("a" to 5L), mapOf("a" to 5L, "c" to 1L), mapOf("a" to 5L, "c" to 1L), mapOf("a" to 5L, "c" to 1L), mapOf("a" to 5L, "c" to 1L)))
    }

    /** An app's row with [bytes] up in the window [window] and the column [column]. */
    private fun app(uid: Int?, window: Int, column: Int, bytes: Long) = Snapshot.App(
        uid, AppState.NOT_YET, isTool = false, throughTool = true,
        bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2).also { it[(window * Snapshot.COLUMNS + column) * 2] = bytes },
        destinations = emptyList(),
    )

    private fun snapshot(vararg apps: Snapshot.App) = Snapshot(1, 0, 0, 0, 0, 0, 0, apps.toList())

    @Test
    fun onlyTheAppsThatGoThroughAToolOrATunnelAreLookedAt() {
        val routed = { uid: Int -> uid == 10_001 }
        val seen = QuietMoment.moved(
            snapshot(
                app(10_001, Snapshot.HOUR, AppState.NOT_YET, 40), app(10_002, Snapshot.HOUR, AppState.IN_USE, 9), app(null, Snapshot.HOUR, AppState.IN_USE, 3),
            ),
            routed,
        )
        assertEquals("the routed app, its bytes of this second told yet or not", mapOf("10001 ${Snapshot.HOUR}" to 40L, "10001 ${Snapshot.SINCE_SCREEN_ON}" to 0L), seen)
        assertEquals("a minute that leaves the hour hides nothing: the screen's window has it too", 12L,
            QuietMoment.moved(snapshot(app(10_001, Snapshot.SINCE_SCREEN_ON, AppState.BACKGROUND, 12)), routed)["10001 ${Snapshot.SINCE_SCREEN_ON}"])
        assertEquals("the bytes in no state are counted once, not again by why", 0L,
            QuietMoment.moved(snapshot(app(10_001, Snapshot.HOUR, Snapshot.reasonColumn(AppState.NO_ACCESS), 5)), routed)["10001 ${Snapshot.HOUR}"])
    }

    @Test
    fun aTurnGoesToTheServiceByItsWord() {
        for (turn in LeftOutTurn.entries) assertEquals(turn, LeftOutTurn.of(turn.word))
        assertEquals("no word, as from a check of before", LeftOutTurn.NOW, LeftOutTurn.of(null))
        assertTrue(LeftOutTurn.entries.map { it.word }.toSet().size == LeftOutTurn.entries.size)
        assertFalse(LeftOutTurn.of("anything") == LeftOutTurn.NEXT_START)
    }
}
