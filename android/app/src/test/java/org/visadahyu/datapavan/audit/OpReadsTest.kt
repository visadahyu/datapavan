package org.visadahyu.datapavan.audit

import android.app.AppOpsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * ADR 0059, point 1: how a check of another app's app-op, its result or its refusal, becomes what the audit says. A
 * refusal is a value of its own, decided by the refusal and not by the version number.
 */
class OpReadsTest {
    private val overlay = SpecialAccess.OVERLAY
    private val usageAccess = SpecialAccess.USAGE_ACCESS
    private val install = SpecialAccess.INSTALL_UNKNOWN_APPS

    @Test
    fun `a check's result or its refusal becomes the state, the refusal deciding and not the version`() {
        assertEquals(OpState.ALLOWED, OpReads.state({ AppOpsManager.MODE_ALLOWED }, granted = { false }))
        assertEquals(OpState.ALLOWED, OpReads.state({ AppOpsManager.MODE_DEFAULT }, granted = { true }))
        assertEquals(OpState.NOT_ALLOWED, OpReads.state({ AppOpsManager.MODE_DEFAULT }, granted = { false }))
        assertEquals(OpState.NOT_ALLOWED, OpReads.state({ AppOpsManager.MODE_IGNORED }, granted = { true }))
        assertEquals(OpState.NOT_ALLOWED, OpReads.state({ AppOpsManager.MODE_ERRORED }, granted = { true }))
        // The permission decides at the default mode alone, as in system Settings.
        var asked = false
        OpReads.state({ AppOpsManager.MODE_ALLOWED }, granted = { asked = true; true })
        assertFalse(asked)
        // Android 10's verifyIncomingUid, or a maker's system that refuses on a later version: unread, never "not allowed".
        val refused = { throw SecurityException("uid 10123 does not have android.permission.UPDATE_APP_OPS_STATS.") }
        assertEquals(OpState.UNREAD, OpReads.state(refused, granted = { true }))
        assertEquals(OpState.UNREAD, OpReads.state(refused, granted = { false }))
        // An op the system does not know, all files access on Android 10: not on this phone, as before.
        assertEquals(OpState.NOT_ON_THIS_PHONE, OpReads.state({ throw IllegalArgumentException("Unknown operation string: android:manage_external_storage") }, granted = { true }))
        // Held, and apart unread, by kind; not allowed and not on this phone are neither.
        val (held, unread) = OpReads.special(
            mapOf(
                overlay to OpState.ALLOWED, usageAccess to OpState.UNREAD,
                install to OpState.NOT_ALLOWED, SpecialAccess.ALL_FILES to OpState.NOT_ON_THIS_PHONE,
            ),
        )
        assertEquals(setOf(overlay), held)
        assertEquals(setOf(usageAccess), unread)
    }

    @Test
    fun `a VPN app's refused permission is allowed where Android still says it is used, else it may be`() {
        assertEquals(VpnPermission(authorised = true, unread = false), OpReads.vpn(OpState.ALLOWED, isVpnApp = true, inUse = false))
        assertEquals(VpnPermission(authorised = false, unread = false), OpReads.vpn(OpState.NOT_ALLOWED, isVpnApp = true, inUse = false))
        // The always-on VPN app, or the running VPN's where Android names it, is allowed by definition.
        assertEquals(VpnPermission(authorised = true, unread = false), OpReads.vpn(OpState.UNREAD, isVpnApp = true, inUse = true))
        // Any other VPN app may still be allowed.
        assertEquals(VpnPermission(authorised = false, unread = true), OpReads.vpn(OpState.UNREAD, isVpnApp = true, inUse = false))
        // An app that declares no VPN service is said nothing of; a read state is not overruled by being in use.
        assertEquals(VpnPermission(authorised = false, unread = false), OpReads.vpn(OpState.UNREAD, isVpnApp = false, inUse = false))
        // Nor is it allowed where a setting names it: always_on_vpn_app can hold any package.
        assertEquals(VpnPermission(authorised = false, unread = false), OpReads.vpn(OpState.UNREAD, isVpnApp = false, inUse = true))
        assertEquals(VpnPermission(authorised = false, unread = false), OpReads.vpn(OpState.NOT_ALLOWED, isVpnApp = true, inUse = true))
    }
}
