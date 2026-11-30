package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemBroadcastsTest {
    @Test
    fun `only the protected system broadcasts the editions use may be registered`() {
        // ADR 0049, decision 3 (2026-11-30): each a protected-broadcast in AOSP's core manifest.
        assertEquals(
            setOf(
                "android.intent.action.SCREEN_ON", "android.intent.action.SCREEN_OFF", "android.intent.action.USER_PRESENT",
                "android.intent.action.TIME_SET", "android.intent.action.PACKAGE_ADDED", "android.intent.action.PACKAGE_REMOVED",
                "android.intent.action.PACKAGE_REPLACED", "android.intent.action.PROXY_CHANGE",
            ),
            SystemBroadcasts.PROTECTED,
        )
        assertEquals(emptyList<String>(), SystemBroadcasts.unprotected(listOf("android.intent.action.SCREEN_OFF")))
        // An action any app can send, and one of the app's own, are refused.
        assertEquals(
            listOf("android.intent.action.VIEW", "org.visadahyu.datapavan.SOMETHING"),
            SystemBroadcasts.unprotected(listOf("android.intent.action.VIEW", "android.intent.action.SCREEN_ON", "org.visadahyu.datapavan.SOMETHING")),
        )
    }
}
