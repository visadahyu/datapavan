package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.UnreadOp
import org.visadahyu.datapavan.network.activity.AccessChanges.Change

/** What is kept of Android 10's word that an access changed (ADR 0059): the newest time, of an app that is here, and no more. */
class AccessChangesTest {
    private val changes = AccessChanges()

    private fun of(vararg packages: String) = AccessChanges.of(changes.all.value, packages.toSet())

    @Test
    fun onlyAndroid10IsAsked() {
        assertEquals(listOf(29), (26..38).filter(AccessChanges::toldAt))
    }

    @Test
    fun theNewestTimeOfEachAppAndAccessIsKept() {
        changes.heard(UnreadOp.OVERLAY, A, 1)
        changes.heard(UnreadOp.USAGE_ACCESS, A, 2)
        changes.heard(UnreadOp.OVERLAY, B, 3)
        changes.heard(UnreadOp.OVERLAY, A, 4)
        assertEquals("the newest first", listOf(Change(A, UnreadOp.OVERLAY, 4), Change(A, UnreadOp.USAGE_ACCESS, 2)), of(A))
        assertEquals(listOf(Change(B, UnreadOp.OVERLAY, 3)), of(B))
        assertEquals("the apps of one UID", 3, of(A, B).size)
        assertEquals(emptyList<Change>(), of("org.example.c"))
    }

    /** A reset of app preferences tells of every app within two milliseconds: one line for each, however often it comes. */
    @Test
    fun aBurstLeavesOneForEach() {
        repeat(3) { for (access in UnreadOp.entries) for (name in listOf(A, B)) changes.heard(access, name, it.toLong()) }
        assertEquals(8, changes.all.value.size)
        assertTrue(changes.all.value.all { it.at == 2L })
    }

    @Test
    fun whatWasLookedAtAndWhatIsGoneIsForgotten() {
        for (access in UnreadOp.entries) for (name in listOf(A, B)) changes.heard(access, name, 1)
        changes.forget(A, UnreadOp.VPN)
        assertEquals("the one looked at", UnreadOp.entries - UnreadOp.VPN, of(A).map { it.access }.sorted())
        assertEquals("not another app's", 4, of(B).size)
        changes.forget(A)
        assertEquals(emptyList<Change>(), of(A))
        changes.clear()
        assertEquals(emptyList<Change>(), changes.all.value)
    }

    /** An update takes the app out and puts it in again, and its access stays: what was heard of it does too. */
    @Test
    fun anUpdateIsNoRemoval() {
        assertTrue(AccessChanges.gone("android.intent.action.PACKAGE_REMOVED", replacing = false))
        assertFalse(AccessChanges.gone("android.intent.action.PACKAGE_REMOVED", replacing = true))
        assertFalse(AccessChanges.gone("android.intent.action.PACKAGE_ADDED", replacing = false))
        assertFalse(AccessChanges.gone(null, replacing = false))
    }

    private companion object {
        const val A = "org.example.a"
        const val B = "org.example.b"
    }
}
