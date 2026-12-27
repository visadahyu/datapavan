package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which of Android 10's callbacks on a changed op count (ADR 0059; the spike of December 2026). */
class UnreadOpTest {
    private val here = setOf("org.example.app", OWN)

    private fun told(op: String?, packageName: String?) = UnreadOp.told(op, packageName, OWN) { it in here }

    @Test
    fun eachOfTheFourIsToldByItsOwnName() {
        val names = listOf("android:system_alert_window", "android:get_usage_stats", "android:request_install_packages", "android:activate_vpn")
        assertEquals(UnreadOp.entries, names.map { told(it, "org.example.app") })
        assertNull("another op", told("android:camera", "org.example.app"))
        assertNull("no op", told(null, "org.example.app"))
    }

    /** Datapavan's own access is read as any app reads its own; a package that is not here for this user is no app of the user's. */
    @Test
    fun datapavansOwnAndUnknownPackagesAreDropped() {
        assertNull(told("android:get_usage_stats", OWN))
        assertNull(told("android:get_usage_stats", "org.example.elsewhere"))
        assertNull(told("android:get_usage_stats", null))
    }

    private companion object {
        const val OWN = "org.visadahyu.datapavan"
    }
}
