package org.visadahyu.datapavan.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the network part's screens have closed, so that what they freed goes back to the system (FreedPages, the
 * maintainer's decision of 2026-12-19): at the last started screen's stop, never while another is started.
 */
class OpenScreensTest {
    @Test
    fun theLastScreensStopIsTheClose() {
        val screens = OpenScreens()
        val network = Any()
        screens.started(network)
        assertTrue(screens.stopped(network))
    }

    @Test
    fun aScreenStillStartedKeepsThemOpen() {
        // "Now" opened over the network screen, then closed: the network screen is still started.
        val screens = OpenScreens()
        val network = Any()
        val now = Any()
        screens.started(network)
        screens.started(now)
        assertFalse(screens.stopped(now))
        assertTrue(screens.stopped(network))
    }

    @Test
    fun screensAreToldApartByIdentityNotByEquality() {
        // Two activities of one class may be equal by whatever equals they have; each is a screen of its own.
        val screens = OpenScreens()
        val first = Same()
        val second = Same()
        screens.started(first)
        screens.started(second)
        assertFalse(screens.stopped(first))
        assertTrue(screens.stopped(second))
    }

    @Test
    fun aRotationClosesNothingOnceTheNewScreenStarts() {
        // A configuration change stops the screen and starts a new one; the stop alone reads as a close, which the start
        // that follows cancels (FreedPages.Watch).
        val screens = OpenScreens()
        val before = Any()
        val after = Any()
        screens.started(before)
        assertTrue(screens.stopped(before))
        screens.started(after)
        assertFalse(screens.stopped(Any()))
        assertTrue(screens.stopped(after))
    }

    private class Same {
        override fun equals(other: Any?) = other is Same

        override fun hashCode() = 1
    }
}
