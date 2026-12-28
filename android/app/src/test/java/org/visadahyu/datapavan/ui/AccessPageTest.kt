package org.visadahyu.datapavan.ui

import androidx.compose.runtime.snapshots.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.SpecialAccess
import org.visadahyu.datapavan.audit.UnreadOp

/** What a visit to Android's own page of an access gives on Android 10 (ADR 0059, point 8): a word only where something was heard. */
class AccessPageTest {
    /** The watches begun and not ended, each with what it calls. */
    private val open = LinkedHashMap<Pair<UnreadOp, String>, () -> Unit>()
    private val waiting = ArrayDeque<() -> Unit>()
    private val page = AccessPage(
        watch = { access, name, heard -> open[access to name] = heard; { open.remove(access to name) } },
        later = { waiting += it },
    )
    private val one = asks("org.example.one")
    private val two = asks("org.example.two")

    /** An app that asks for two of the kinds and is a VPN app, all of which this phone refused to show. */
    private fun asks(name: String) = AppFacts(
        packageName = name, label = name, isSystem = false, enabled = true, installer = null, firstInstall = 0, lastUpdate = 0,
        grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(), isVpnApp = true, vpnAuthorised = false, uid = 10_123,
        unread = setOf(SpecialAccess.OVERLAY, SpecialAccess.USAGE_ACCESS), vpnUnread = true,
    )

    private fun moment() { while (waiting.isNotEmpty()) waiting.removeFirst()() }

    @Test
    fun eachOfTheFourPagesHasItsOp() {
        assertEquals(
            mapOf(Screen.OVERLAY to UnreadOp.OVERLAY, Screen.USAGE_ACCESS to UnreadOp.USAGE_ACCESS, Screen.INSTALL_UNKNOWN_APPS to UnreadOp.INSTALL_UNKNOWN_APPS, Screen.VPN to UnreadOp.VPN),
            Screen.entries.mapNotNull { screen -> opOf(screen)?.let { screen to it } }.toMap(),
        )
    }

    @Test
    fun aChangeOnThePageIsSaidOfThatPageAndApp() {
        page.left(one, Screen.OVERLAY)
        assertEquals(setOf(UnreadOp.OVERLAY to one.packageName), open.keys)
        assertFalse(page.heard(one.packageName, Screen.OVERLAY))
        open.values.single()()
        page.back()
        moment()
        assertTrue(page.heard(one.packageName, Screen.OVERLAY))
        assertFalse("another page", page.heard(one.packageName, Screen.USAGE_ACCESS))
        assertFalse("another app", page.heard(two.packageName, Screen.OVERLAY))
        assertFalse("no app", page.heard(null, Screen.OVERLAY))
        assertTrue("nothing listens on", open.isEmpty())
    }

    /**
     * A page is drawn before the user leaves it, and Compose draws again only what read a state that changed: so the question whether anything
     * was heard reads one from the first, of any app and page, and that one changes with the word (CI run 52147373519, Android 10).
     */
    @Test
    fun aPageDrawnBeforeTheVisitIsDrawnAgain() {
        fun reads(name: String?, screen: Screen): Set<Any> {
            val read = mutableSetOf<Any>()
            Snapshot.observe(readObserver = { read += it }) { page.heard(name, screen) }
            return read
        }
        val before = reads(one.packageName, Screen.OVERLAY)
        assertEquals("a page drawn before any visit reads the state", 1, before.size)
        assertEquals("of every app and page", listOf(before, before), listOf(reads(two.packageName, Screen.VPN), reads(null, Screen.ACCESSIBILITY)))
        val written = mutableSetOf<Any>()
        page.left(one, Screen.OVERLAY)
        val snapshot = Snapshot.takeMutableSnapshot(writeObserver = { written += it })
        snapshot.enter { open.values.single()() }
        snapshot.apply().check()
        assertEquals("the word changes what was read", before, written)
        assertTrue(page.heard(one.packageName, Screen.OVERLAY))
    }

    /** A change a moment before the return is still told; one after it is of no visit. */
    @Test
    fun theWatchEndsAMomentAfterTheReturn() {
        page.left(one, Screen.VPN)
        page.back()
        val heard = open.values.single()
        heard()
        assertTrue(page.heard(one.packageName, Screen.VPN))
        moment()
        assertTrue(open.isEmpty())
        // The user went on to a second page before the first watch ended: that end is not the second one's.
        page.left(one, Screen.OVERLAY)
        page.back()
        page.left(one, Screen.USAGE_ACCESS)
        moment()
        assertEquals(setOf(UnreadOp.USAGE_ACCESS to one.packageName), open.keys)
    }

    @Test
    fun aNewVisitBeginsAnewAndASecondAppForgetsTheFirst() {
        page.left(one, Screen.OVERLAY)
        val late = open.values.single()
        late()
        page.left(one, Screen.USAGE_ACCESS)
        assertTrue("the card's other page keeps what was heard", page.heard(one.packageName, Screen.OVERLAY))
        page.left(one, Screen.OVERLAY)
        assertFalse("the same page opened again", page.heard(one.packageName, Screen.OVERLAY))
        page.left(two, Screen.OVERLAY)
        late()
        assertFalse("a late word of the first app is not the second's", page.heard(two.packageName, Screen.OVERLAY))
        assertFalse(page.heard(one.packageName, Screen.OVERLAY))
    }

    /** An access that this phone shows is read, and a page with no such access is none to listen for. */
    @Test
    fun nothingListensWhereThePhoneShowsTheAccess() {
        page.left(one.copy(unread = emptySet(), vpnUnread = false), Screen.OVERLAY)
        page.left(one, Screen.ACCESSIBILITY)
        page.left(one, Screen.INSTALL_UNKNOWN_APPS)
        page.back()
        assertTrue(open.isEmpty() && waiting.isEmpty())
    }
}
