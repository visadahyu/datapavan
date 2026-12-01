package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** M1 (W9, the threat model's fixes; the audit's J4): whose grant lets an app's flow reach Android 17's local network. */
class LocalGrantsTest {
    @Test
    fun theUidsOwnGrantDecides() {
        assertEquals(true, LocalGrants.decide(listOf("org.example.printer"), sandbox = false) { true })
        assertEquals(false, LocalGrants.decide(listOf("org.example.tracker"), sandbox = false) { false })
        // A shared UID: any of its packages' grants.
        assertEquals(true, LocalGrants.decide(listOf("a.one", "a.two"), sandbox = false) { it == "a.two" })
    }

    @Test
    fun anSdkRuntimeUidIsRefusedAndAnUnknownOneUnanswered() {
        assertEquals(false, LocalGrants.decide(listOf("org.example.host"), sandbox = true) { true })
        assertNull(LocalGrants.decide(null, sandbox = false) { true })
        assertNull(LocalGrants.decide(emptyList(), sandbox = false) { true })
    }
}
