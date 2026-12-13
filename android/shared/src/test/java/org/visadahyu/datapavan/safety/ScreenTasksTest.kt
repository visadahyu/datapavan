package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.safety.ScreenOffEnd.KEEP
import org.visadahyu.datapavan.safety.ScreenOffEnd.OWN_SCREENS
import org.visadahyu.datapavan.safety.ScreenOffEnd.TASK
import org.visadahyu.datapavan.safety.TaskPlace.BEFORE
import org.visadahyu.datapavan.safety.TaskPlace.NEVER
import org.visadahyu.datapavan.safety.TaskPlace.SINCE

/**
 * Which tasks a screen-off ends (BH1; docs/ci-flakes.md, 2026-12-12): on time every task; handed over late, every task of
 * before, of either process, and never a screen opened since.
 */
class ScreenTasksTest {
    @Test
    fun `a task of before the process last showed nothing is before, one opened since is since`() {
        val tasks = ScreenTasks()
        // The audit's screen in task 7, then Home: the process shows nothing, and Android may freeze it.
        tasks.started(7)
        tasks.stopped(changing = false)
        assertEquals(BEFORE, tasks.place(7))
        // The screen off and on while it was held, then a screen opened in a new task as the process wakes, before the
        // held screen-off reaches it.
        tasks.shown(9)
        tasks.started(9)
        assertEquals(BEFORE, tasks.place(7))
        assertEquals(SINCE, tasks.place(9))
        assertEquals("a task this process never had a screen in", NEVER, tasks.place(11))
        tasks.forget(7)
        assertEquals(NEVER, tasks.place(7))
    }

    @Test
    fun `a task brought back after the screen came on is still before`() {
        val tasks = ScreenTasks()
        tasks.started(3)
        tasks.stopped(changing = false)
        // The launcher brings the same task back as the held screen-off reaches the process: its screen is from before.
        tasks.started(3)
        assertEquals(BEFORE, tasks.place(3))
    }

    @Test
    fun `the screen in front when the screen turns off is before, as Android stops it`() {
        val tasks = ScreenTasks()
        tasks.started(4)
        // Going to sleep stops the screen in front; a screen-off that reaches the process once the screen is on again
        // ends its task.
        tasks.stopped(changing = false)
        tasks.started(4)
        assertEquals(BEFORE, tasks.place(4))
    }

    @Test
    fun `a rotation is not a time with no screen, nor a move between two screens of the process`() {
        val tasks = ScreenTasks()
        tasks.started(5)
        tasks.stopped(changing = true)
        tasks.shown(5)
        tasks.started(5)
        assertEquals("a screen recreated for a new configuration", SINCE, tasks.place(5))
        // A second screen starts before the first stops: the process always shows one.
        tasks.started(6)
        tasks.stopped(changing = false)
        assertEquals(SINCE, tasks.place(6))
        tasks.stopped(changing = false)
        assertEquals("both are before once none is started", BEFORE, tasks.place(5))
        assertEquals(BEFORE, tasks.place(6))
    }

    @Test
    fun `a screen recreated in an old task keeps its first count, and all is forgotten at a screen-off on time`() {
        val tasks = ScreenTasks()
        tasks.started(8)
        tasks.stopped(changing = false)
        // A screen created again in task 8 (Android restored it) is still in a task of before.
        tasks.shown(8)
        assertEquals(BEFORE, tasks.place(8))
        tasks.forgetAll()
        assertEquals(NEVER, tasks.place(8))
        // A stop with no screen started still counts a time with none, which only makes more tasks before; a task first
        // shown after it is since.
        tasks.stopped(changing = false)
        tasks.started(2)
        assertEquals(SINCE, tasks.place(2))
    }

    @Test
    fun `on time every task ends, whatever the process had in it`() {
        assertEquals(listOf(TASK, TASK, TASK), screenOffEnds(late = false, inFront = true, listOf(SINCE, BEFORE, NEVER)))
        assertEquals(listOf(TASK), screenOffEnds(late = false, inFront = false, listOf(SINCE)))
    }

    @Test
    fun `held for the audit until the network screen opened in a task of its own, as on 2026-12-12`() {
        // Step 3b: the network screen's new task first and in front, the audit's task of before behind it (step 3c).
        assertEquals(listOf(KEEP), screenOffEnds(late = true, inFront = true, listOf(NEVER)))
        assertEquals(listOf(KEEP, TASK), screenOffEnds(late = true, inFront = true, listOf(NEVER, BEFORE)))
    }

    @Test
    fun `a network screen that joined the audit's task of before stays, the audit's screens of before end`() {
        // Step 3c's plain start: Android put the network screen on the audit's task of before, which is now in front.
        assertEquals(listOf(OWN_SCREENS), screenOffEnds(late = true, inFront = true, listOf(BEFORE)))
    }

    @Test
    fun `the other process's tasks of before end once nothing of the app is in front`() {
        // The network process made active by the tile's service, the audit's task of before first in Android's list:
        // nothing of the app is in front, so it is of before and ends, as at 880a9905 (review 1(d)).
        assertEquals(listOf(TASK, TASK), screenOffEnds(late = true, inFront = false, listOf(NEVER, BEFORE)))
        // The process's own screen opened since stays wherever it is listed.
        assertEquals(listOf(TASK, KEEP), screenOffEnds(late = true, inFront = false, listOf(NEVER, SINCE)))
        assertEquals(listOf(KEEP, TASK, TASK), screenOffEnds(late = true, inFront = true, listOf(SINCE, BEFORE, NEVER)))
    }
}
