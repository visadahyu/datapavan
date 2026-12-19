package org.visadahyu.datapavan.ui

import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a plan card that opened a system screen reads again what it concerns: on its resume after a pause, whether or not
 * Android also stopped it (CI run 50055542414, Android 12: Settings was in front for 1.3 s, the plan's screen was never
 * stopped, and the card read nothing again, so it never said that the accessibility service was turned off).
 */
class PlanReturnTest {
    @Test
    fun aPauseAfterOpeningAScreenLeavesTheCardWithNoStop() {
        // The short visit: Android pauses the plan's screen, and brings it back before it stops it.
        assertTrue(leavesCard(Lifecycle.Event.ON_PAUSE, opened = true))
    }

    @Test
    fun nothingLeavesACardThatOpenedNoScreen() {
        for (event in Lifecycle.Event.entries) assertFalse(event.name, leavesCard(event, opened = false))
    }

    @Test
    fun onlyThePauseLeavesTheCard() {
        // The stop that follows a pause on a long visit adds nothing: the pause already left the card.
        for (event in Lifecycle.Event.entries.filter { it != Lifecycle.Event.ON_PAUSE }) {
            assertFalse(event.name, leavesCard(event, opened = true))
        }
    }
}
