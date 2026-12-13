package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which tasks a screen-off handed over late ends (BH1; docs/ci-flakes.md, 2026-12-12): those this process had a screen in
 * before it last had none started, never one it first had a screen in since.
 */
class ScreenTasksTest {
    @Test
    fun `a task of before the process last showed nothing ends, one opened since stays`() {
        val tasks = ScreenTasks()
        // The audit's screen in task 7, then Home: the process shows nothing, and Android may freeze it.
        tasks.started(7)
        tasks.stopped(changing = false)
        assertEquals(setOf(7), tasks.before())
        // The screen off and on while it was held, then a screen opened in a new task as the process wakes, before the
        // held screen-off reaches it.
        tasks.shown(9)
        tasks.started(9)
        assertEquals("only the task of before", setOf(7), tasks.before())
        tasks.forget(setOf(7))
        assertEquals(emptySet<Int>(), tasks.before())
    }

    @Test
    fun `a process that never had a screen ends nothing of the other process's`() {
        // The audit's process with no screen of its own, as on 2026-12-12: the network screen's task is never its own.
        assertEquals(emptySet<Int>(), ScreenTasks().before())
    }

    @Test
    fun `a task brought back after the screen came on still ends`() {
        val tasks = ScreenTasks()
        tasks.started(3)
        tasks.stopped(changing = false)
        // The launcher brings the same task back as the held screen-off reaches the process: its screen is from before.
        tasks.started(3)
        assertEquals(setOf(3), tasks.before())
    }

    @Test
    fun `the screen in front when the screen turns off is from before, as Android stops it`() {
        val tasks = ScreenTasks()
        tasks.started(4)
        // Going to sleep stops the screen in front; a screen-off that reaches the process once the screen is on again
        // ends its task.
        tasks.stopped(changing = false)
        tasks.started(4)
        assertEquals(setOf(4), tasks.before())
    }

    @Test
    fun `a rotation is not a time with no screen, nor a move between two screens of the process`() {
        val tasks = ScreenTasks()
        tasks.started(5)
        tasks.stopped(changing = true)
        tasks.shown(5)
        tasks.started(5)
        assertEquals("a screen recreated for a new configuration", emptySet<Int>(), tasks.before())
        // A second screen starts before the first stops: the process always shows one.
        tasks.started(6)
        tasks.stopped(changing = false)
        assertEquals(emptySet<Int>(), tasks.before())
        tasks.stopped(changing = false)
        assertEquals("both are from before once none is started", setOf(5, 6), tasks.before())
    }

    @Test
    fun `a task recreated in an old task keeps its first count, and all forgotten at a screen-off on time`() {
        val tasks = ScreenTasks()
        tasks.started(8)
        tasks.stopped(changing = false)
        // A screen created again in task 8 (Android restored it) is still in a task of before.
        tasks.shown(8)
        assertEquals(setOf(8), tasks.before())
        tasks.forgetAll()
        assertEquals(emptySet<Int>(), tasks.before())
        // More stops than starts never count below none.
        tasks.stopped(changing = false)
        tasks.started(2)
        assertEquals(emptySet<Int>(), tasks.before())
    }
}
