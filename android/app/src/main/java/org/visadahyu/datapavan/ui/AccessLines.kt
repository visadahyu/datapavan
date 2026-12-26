package org.visadahyu.datapavan.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppCollector
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Dormant
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.Sensor
import org.visadahyu.datapavan.audit.Severity
import org.visadahyu.datapavan.audit.SpecialAccess
import org.visadahyu.datapavan.audit.StillHolds
import org.visadahyu.datapavan.audit.sensorOf

/** One thing a sentence about an app's access names. */
internal sealed interface AccessPart {
    data class OfSensor(val sensor: Sensor) : AccessPart

    /** A dangerous permission that gives no sensor, by Android's label. */
    data class Permission(val permission: String) : AccessPart

    data class Special(val access: SpecialAccess) : AccessPart

    /** The permission to start a VPN. */
    data object Vpn : AccessPart
}

/**
 * A sentence about what an app holds (ADR 0059, point 2): [read] is what Android showed, [unread] what it refused to show,
 * said apart. [text] frames them, its placeholders the read parts and then the unread ones, each only where there are
 * some; null where the read parts stand alone. Every place that says what an app holds is built here, so that one test
 * holds them all to the rule: "none" only where nothing was read and nothing is unread either.
 */
internal data class AccessLine(@StringRes val text: Int?, val read: List<AccessPart>, val unread: List<AccessPart>)

/** What Android refused to show of [app]'s access: its unread kinds of special access, then a VPN app's permission. */
internal fun unreadParts(app: AppFacts): List<AccessPart> =
    app.unread.sortedBy { it.ordinal }.map { AccessPart.Special(it) } + listOfNotNull(AccessPart.Vpn.takeIf { app.vpnUnread })

/**
 * The plain card's reach line (ADR 0027, point 2): sensors, special access and the VPN permission Android showed, then
 * "Cannot be read on this phone:" with Android's labels of the kinds it refused to show (ADR 0059, point 3).
 */
internal fun reachLine(app: AppFacts): AccessLine {
    val read = app.sensors.sortedBy { it.ordinal }.map { AccessPart.OfSensor(it) } +
        app.special.sortedBy { it.ordinal }.map { AccessPart.Special(it) } +
        listOfNotNull(AccessPart.Vpn.takeIf { app.vpnAuthorised })
    val unread = unreadParts(app)
    val text = when {
        read.isEmpty() && unread.isEmpty() -> R.string.plain_reach_none
        unread.isEmpty() -> null
        read.isEmpty() -> R.string.plain_reach_unread_only
        else -> R.string.plain_reach_unread
    }
    return AccessLine(text, read, unread)
}

/**
 * The Access section's special access: each kind Android showed on a line, then each kind it refused to show on a line
 * of its own, as "cannot be read on this phone", with Android's page for the app and that kind (ADR 0059, point 3).
 */
internal fun specialLine(app: AppFacts): AccessLine {
    val read = app.special.sortedBy { it.ordinal }.map { AccessPart.Special(it) }
    val unread = unreadParts(app)
    return AccessLine(if (read.isEmpty() && unread.isEmpty()) R.string.detail_none else null, read, unread)
}

/**
 * The plan card's lines of what its app holds: "It holds" with what Android showed, then what it may also hold, which
 * Android on this phone does not say (ADR 0059, point 8). Neither line says "none": a card has a reason of its own.
 */
internal fun planHoldsLines(app: AppFacts): List<AccessLine> {
    val sensors = app.grantedDangerous.mapNotNull(::sensorOf).distinct().sortedBy { it.ordinal }.map { AccessPart.OfSensor(it) }
    val read = sensors +
        app.grantedDangerous.filter { sensorOf(it) == null }.distinct().map { AccessPart.Permission(it) } +
        app.special.sortedBy { it.ordinal }.map { AccessPart.Special(it) } +
        listOfNotNull(AccessPart.Vpn.takeIf { app.vpnAuthorised })
    val unread = unreadParts(app)
    return listOfNotNull(
        AccessLine(R.string.plan_holds, read, emptyList()).takeIf { read.isNotEmpty() },
        AccessLine(if (read.isEmpty()) R.string.plan_may_hold else R.string.plan_may_also_hold, emptyList(), unread).takeIf { unread.isNotEmpty() },
    )
}

/**
 * The unused apps' section's opening (ADR 0022): "none" only where no app not opened holds anything or may (ADR 0059,
 * point 2); where some may, it says that Android on this phone does not show all of it.
 */
@PluralsRes
internal fun dormantIntro(dormant: List<Dormant>): Int = when {
    dormant.isEmpty() -> R.plurals.dormant_none
    dormant.any { it.holds.any(StillHolds::may) } -> R.plurals.dormant_intro_may
    else -> R.plurals.dormant_intro
}

/**
 * One unused app's line: [text] takes the days, then what it still holds ([holds]) and what it may still hold ([may]),
 * each only where there is some (ADR 0059, point 7).
 */
internal data class DormantLine(@PluralsRes val text: Int, val holds: List<StillHolds>, val may: List<AccessPart>)

internal fun dormantLine(dormant: Dormant): DormantLine {
    val holds = dormant.holds.filterNot(StillHolds::may).sortedBy { it.ordinal }
    val may = if (dormant.holds.any(StillHolds::may)) unreadParts(dormant.app) else emptyList()
    val text = when {
        may.isEmpty() -> R.plurals.dormant_line
        holds.isEmpty() -> R.plurals.dormant_line_may_only
        else -> R.plurals.dormant_line_may
    }
    return DormantLine(text, holds, may)
}

/**
 * The overview's phone line (ADR 0026, point 7): never "No phone-wide risks found." alone while the phone's page says
 * that some access cannot be read on this phone (ADR 0059, point 4), or that Android does not tell whether USB debugging is on.
 */
internal fun phoneLine(findings: List<FindingKind>): List<Int> = listOfNotNull(
    if (findings.any { it.severity != Severity.INFO }) R.string.summary_phone_look else R.string.device_all_clear,
    R.string.summary_phone_unread.takeIf { FindingKind.ACCESS_UNREAD in findings },
    R.string.summary_phone_untold.takeIf { FindingKind.DEBUGGING_UNTOLD in findings },
)

/**
 * One part's words: a sensor's short name, a permission's or a kind's label as Android names it, the VPN permission. A
 * permission's label needs [collector]; the lines without permissions pass none.
 */
@Composable
internal fun accessName(part: AccessPart, collector: AppCollector? = null): String = when (part) {
    is AccessPart.OfSensor -> stringResource(sensorName(part.sensor))
    is AccessPart.Permission -> collector?.permissionLabel(part.permission) ?: part.permission
    is AccessPart.Special -> specialText(part.access)
    AccessPart.Vpn -> stringResource(R.string.dormant_vpn)
}

/** [line] in the user's language; [each] shapes each part's words, as the plan isolates them. */
@Composable
internal fun accessText(line: AccessLine, collector: AppCollector? = null, each: (String) -> String = { it }): String {
    val read = line.read.map { each(accessName(it, collector)) }.distinct().joinedForUser()
    val unread = line.unread.map { each(accessName(it, collector)) }.joinedForUser()
    val arguments = listOfNotNull(read.takeIf { line.read.isNotEmpty() }, unread.takeIf { line.unread.isNotEmpty() })
    return line.text?.let { stringResource(it, *arguments.toTypedArray()) } ?: read
}
