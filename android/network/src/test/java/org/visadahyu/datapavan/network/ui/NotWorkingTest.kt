package org.visadahyu.datapavan.network.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.internet.InternetChoice
import org.visadahyu.datapavan.network.internet.InternetView

/** What an app's page names as the cause that it does not work, and in which order (ADR 0067, decision 5 (c)). */
class NotWorkingTest {
    private val cut = AppInternet(InternetChoice.NONE)
    private val free = AppInternet(InternetChoice.ALLOWED)
    private val limited = InternetView(choices = mapOf("org.example.a" to InternetChoice.NONE))

    @Test
    fun the_likeliest_cause_comes_first() {
        assertEquals(Cause.entries, causes(cut, limited, trackers = true, AppWay.Tool, namesHeld = true))
        assertEquals("another app is limited", listOf(Cause.UNNAMED), causes(free, limited, trackers = false, AppWay.Direct, namesHeld = false))
        assertEquals(listOf(Cause.WAY, Cause.NAMES), causes(free, InternetView(), trackers = false, AppWay.Tunnel(null), namesHeld = true))
    }

    @Test
    fun what_is_let_through_already_is_no_cause() {
        assertEquals(emptyList<Cause>(), causes(cut.copy(allowedUntil = 5L), limited.copy(unnamedLet = true), trackers = false, AppWay.Direct, namesHeld = false))
        assertEquals(emptyList<Cause>(), causes(free, InternetView(), trackers = false, AppWay.Direct, namesHeld = false))
    }

    /** An Android 10 that is no longer asked, and the VPN off: neither the app's limit nor what has no name is refused. */
    @Test
    fun a_limit_that_does_not_hold_is_no_cause() {
        for (loose in listOf(cut.copy(holds = false), cut.copy(running = false))) {
            assertEquals(emptyList<Cause>(), causes(loose, limited, trackers = false, AppWay.Direct, namesHeld = false))
        }
    }
}
