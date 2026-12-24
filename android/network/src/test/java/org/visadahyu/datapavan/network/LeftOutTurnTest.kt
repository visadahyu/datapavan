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
        val moment = QuietMoment(seconds = seconds)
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

    private val tool = { uid: Int -> uid == 10_001 }

    @Test
    fun whereAnAppGoesThroughAToolOnlyThoseAreLookedAtInTheEnd() {
        val routed = QuietMoment.spares(through = tool, everyApp = false, leaving = setOf(10_001))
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

    /** When the moment is there while the apps [uids] go on sending; null for never. */
    private fun looks(spare: (Int?) -> Boolean, vararg uids: Int?) = quietAfter(
        *(0L..7L).map { second -> QuietMoment.moved(snapshot(*uids.map { app(it, Snapshot.HOUR, AppState.BACKGROUND, second) }.toTypedArray()), spare) }.toTypedArray(),
    )

    /** Every app has a call, a download or an upload to lose by a setup: "at once" cut them on 2026-12-23 (runs 51209061008, 51237755030). */
    @Test
    fun whereNoneDoesEveryAppIsLookedAt() {
        for (everyApp in listOf(true, false)) {
            val every = QuietMoment.spares(through = null, everyApp)
            assertEquals("a download goes on", null, looks(every, 10_002))
            assertEquals("one that Android named no app for", null, looks(every, null))
            assertEquals("no app at all", 3, looks(every))
            val list = QuietMoment.spares(through = null, everyApp, leaving = setOf(10_002))
            assertEquals("the app that the user leaves out now does not put it off", 3, looks(list, 10_002))
            assertEquals("another beside it does", null, looks(list, 10_002, 10_003))
            assertEquals("nor does it hide one without a name", null, looks(list, 10_002, null))
        }
    }

    /** A browser that goes through a tool lies idle, and a call runs in an app that does not. */
    @Test
    fun whereAnAppGoesThroughAToolTheOthersAreSparedFirst() {
        val first = QuietMoment.spares(through = tool, everyApp = true)
        assertEquals("the call goes on", null, looks(first, 10_002))
        assertEquals("the routed app does", null, looks(first, 10_001))
        val then = QuietMoment.spares(through = tool, everyApp = false)
        assertEquals("not for the call for good", 3, looks(then, 10_002, null))
        assertEquals("but for the routed app", null, looks(then, 10_001))
        val leaves = QuietMoment.spares(through = tool, everyApp = true, leaving = setOf(10_001, 10_002))
        assertEquals("one that is left out now does not put it off", 3, looks(leaves, 10_002))
        assertEquals("unless it goes through the tool until then", null, looks(leaves, 10_001))
    }

    /** What a wait costs decides whether it has an end. */
    @Test
    fun onlyAChangeThatTakesAnAppBackHasAnEnd() {
        val minute = 60_000L
        assertEquals(null, LeftOutTurn.most(takesBack = false, routed = false))
        assertEquals(null, LeftOutTurn.most(takesBack = false, routed = true))
        assertEquals("the app goes out past Datapavan until then", 10 * minute, LeftOutTurn.most(takesBack = true, routed = false))
        assertEquals("the routed app would go out past its tool at a busy moment", 60 * minute, LeftOutTurn.most(takesBack = true, routed = true))
        assertEquals(QuietMoment.Due.QUIET, QuietMoment.due(waited = 100 * minute, most = null))
        assertEquals(QuietMoment.Due.QUIET, QuietMoment.due(waited = 9 * minute, most = 10 * minute))
        assertEquals("the first still second in the last half a minute", QuietMoment.Due.SOON, QuietMoment.due(waited = 10 * minute - 30_000, most = 10 * minute))
        assertEquals("ten minutes are ten minutes", QuietMoment.Due.NOW, QuietMoment.due(waited = 10 * minute, most = 10 * minute))
    }

    @Test
    fun aWaitWithoutAnEndLooksOnceAMinuteInTheEnd() {
        val moment = QuietMoment(seconds = 2)
        fun look(total: Long) = moment.next(mapOf("a" to total))
        val late = QuietMoment.SPARE_MS
        assertFalse(look(1))
        assertFalse(look(2))
        assertFalse(moment.isStill)
        assertEquals("each second at first", 1_000L, moment.again(late - 1, bounded = false))
        assertEquals("and for as long as it has an end", 1_000L, moment.again(late * 5, bounded = true))
        assertEquals(60_000L, moment.again(late, bounded = false))
        assertFalse("what moved in the minute is not held against it", look(900))
        assertEquals("then second by second while nothing moves", 1_000L, moment.again(late, bounded = false))
        assertFalse(look(900))
        assertTrue(moment.isStill)
        assertEquals(1_000L, moment.again(late, bounded = false))
        assertTrue(look(900))
    }

    @Test
    fun aTurnGoesToTheServiceByItsWord() {
        for (turn in LeftOutTurn.entries) assertEquals(turn, LeftOutTurn.of(turn.word))
        assertEquals("no word, as from a check of before", LeftOutTurn.NOW, LeftOutTurn.of(null))
        assertTrue(LeftOutTurn.entries.map { it.word }.toSet().size == LeftOutTurn.entries.size)
        assertFalse(LeftOutTurn.of("anything") == LeftOutTurn.NEXT_START)
    }
}
