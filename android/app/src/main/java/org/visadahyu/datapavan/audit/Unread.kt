package org.visadahyu.datapavan.audit

import android.app.AppOpsManager

/**
 * What one check of another app's app-op gave (ADR 0059, point 1). A refusal is a value of its own: on Android 10 an
 * ordinary app may not read another app's app-ops at all (AppOpsService's verifyIncomingUid), and an access Android
 * refused to show is neither held nor absent.
 */
enum class OpState {
    ALLOWED,
    NOT_ALLOWED,

    /** Android refused to give the state: the check threw a [SecurityException], on whatever version. */
    UNREAD,

    /** The system does not know the op (an [IllegalArgumentException]: all files access on Android 10): not on this phone. */
    NOT_ON_THIS_PHONE,
}

/** A VPN app's permission to start a VPN, as the audit reads it (ADR 0059, points 1 and 6). */
data class VpnPermission(val authorised: Boolean, val unread: Boolean)

/** How the checks' results and refusals become what the audit says (ADR 0059): pure, so that they are unit-tested. */
object OpReads {
    /**
     * The state of one op from its [check] and, where the op is at its default mode, whether the permission behind it is
     * [granted], the rule system Settings uses. The refusal decides, not the version number, so that a maker's system
     * that refuses on a later version is read the same (point 1).
     */
    fun state(check: () -> Int, granted: () -> Boolean): OpState = try {
        when (check()) {
            AppOpsManager.MODE_ALLOWED -> OpState.ALLOWED
            AppOpsManager.MODE_DEFAULT -> if (granted()) OpState.ALLOWED else OpState.NOT_ALLOWED
            else -> OpState.NOT_ALLOWED
        }
    } catch (_: SecurityException) {
        OpState.UNREAD
    } catch (_: IllegalArgumentException) {
        OpState.NOT_ON_THIS_PHONE
    }

    /**
     * A VPN permission from its op's [state]. Where Android refused it, what it still says is used (point 6): a VPN
     * app ([isVpnApp]) that is the always-on VPN app or the app of the VPN running now ([inUse]) is allowed by
     * definition; any other VPN app may still be allowed, which is said apart; an app that declares no VPN service is
     * said nothing of, even where a setting names it (the review's m6).
     */
    fun vpn(state: OpState, isVpnApp: Boolean, inUse: Boolean): VpnPermission = when (state) {
        OpState.ALLOWED -> VpnPermission(authorised = true, unread = false)
        OpState.NOT_ALLOWED, OpState.NOT_ON_THIS_PHONE -> VpnPermission(authorised = false, unread = false)
        OpState.UNREAD -> if (inUse && isVpnApp) VpnPermission(authorised = true, unread = false) else VpnPermission(authorised = false, unread = isVpnApp)
    }

    /**
     * Whether Android on this phone refused to show any app's access, a system app's included: where an app is gone, the
     * journal takes it as having refused that app's too (the review's m1).
     */
    fun refusedHere(apps: List<AppFacts>): Boolean = apps.any { it.unread.isNotEmpty() || it.vpnUnread }

    /** The kinds of special access held, and apart those Android refused to show, from each requested kind's state. */
    fun special(states: Map<SpecialAccess, OpState>): Pair<Set<SpecialAccess>, Set<SpecialAccess>> =
        states.filterValues { it == OpState.ALLOWED }.keys to states.filterValues { it == OpState.UNREAD }.keys
}

/**
 * What Android on this phone did not show of the apps' access, for the phone's item (ADR 0059, point 4): each kind of
 * special access with how many apps that are not system apps ask for it and had its state refused; [vpn] the same for
 * VPN apps' permission to start a VPN, or null. A kind only system apps ask for is left out (the coordinator, on the
 * build, 2026-12-10): the item names the apps the user can look at. The device rules take it.
 */
data class UnreadCounts(val special: Map<SpecialAccess, Int> = emptyMap(), val vpn: Int? = null) {
    /** Whether an app that is not a system app had some access refused: the phone's item shows. */
    val any: Boolean get() = special.isNotEmpty() || vpn != null

    companion object {
        fun of(apps: List<AppFacts>): UnreadCounts {
            val installed = apps.filterNot { it.isSystem }
            return UnreadCounts(
                special = SpecialAccess.entries.associateWith { kind -> installed.count { kind in it.unread } }.filterValues { it > 0 },
                vpn = installed.count { it.vpnUnread }.takeIf { it > 0 },
            )
        }
    }
}
