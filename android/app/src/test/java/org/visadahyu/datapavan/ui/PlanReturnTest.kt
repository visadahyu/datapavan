package org.visadahyu.datapavan.ui

import androidx.lifecycle.Lifecycle
import java.io.File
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

    /**
     * Back from "If Datapavan is wrong", in whose place the plan's screen was not there to see the user go: a card that opened a system screen is read
     * again, and so says what was changed meanwhile, and the journal has it. The state it begins with is this one's word.
     */
    @Test
    fun aCardThatOpenedAScreenIsReadAgainAsThePlanComesBack() {
        assertTrue(rereadsCard(onCard = true, opened = true))
        assertFalse("nothing was opened, and nothing is told", rereadsCard(onCard = true, opened = false))
        assertFalse("no card is shown", rereadsCard(onCard = false, opened = true))
        val plan = File("src/main/java/org/visadahyu/datapavan/ui/Plan.kt").readText().substringAfter("internal fun PlanScreen(")
        assertTrue("var reading by remember { mutableStateOf(rereadsCard(stage == PlanStage.CARD, opened.isNotEmpty())) }" in plan)
        assertTrue("what it goes by outlives the page", "var opened by rememberSaveable" in plan && "var stage by rememberSaveable" in plan)
    }

    @Test
    fun onlyThePauseLeavesTheCard() {
        // The stop that follows a pause on a long visit adds nothing: the pause already left the card.
        for (event in Lifecycle.Event.entries.filter { it != Lifecycle.Event.ON_PAUSE }) {
            assertFalse(event.name, leavesCard(event, opened = true))
        }
    }
}
