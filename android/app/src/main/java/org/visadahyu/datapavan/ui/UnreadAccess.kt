package org.visadahyu.datapavan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Plan
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.UnreadCounts

/**
 * The kinds the phone's item names (ADR 0059, point 4), each with Android's own list of it and its count: the kinds of
 * special access first, then the VPN apps' permission.
 */
internal fun unreadKinds(counts: UnreadCounts): List<Pair<Screen, Int>> =
    counts.special.mapNotNull { (access, count) -> Plan.screenOf(access)?.let { it to count } } +
        listOfNotNull(counts.vpn?.let { Screen.VPN to it })

/**
 * The phone's item where Android on this phone refused to show some apps' access (ADR 0059, point 4): each kind by
 * Android's label with how many apps that are not system apps ask for it, the VPN apps for the VPN permission, and a
 * button to Android's own list of that kind, which shows which apps have it.
 */
@Composable
internal fun UnreadKinds(counts: UnreadCounts) {
    val context = LocalContext.current
    val kinds = unreadKinds(counts).filter { (screen, _) -> screenAvailable(screen) && screenLabel(screen) != null }
    Column {
        for ((screen, count) in kinds) {
            val key = screenLabel(screen) ?: continue
            val line = if (screen == Screen.VPN) R.plurals.access_unread_vpn_count else R.plurals.access_unread_count
            Text(pluralStringResource(line, count, labelInList(key), count), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { openScreen(context, screen, null) }) { Text(labelAlone(key)) }
        }
        AndroidLabelsNote(kinds.mapNotNull { screenLabel(it.first) })
    }
}

/**
 * The Access section's kinds that Android on this phone refused to show (ADR 0059, point 3): each beside Android's label
 * as "cannot be read on this phone", a VPN app's permission as one that may still be allowed, each with a button to
 * Android's page for this app and that kind (the plan's per-app pages), and for the VPN permission Android's VPN settings. Back from
 * there, a row says that Android noted a change meanwhile, where it did ([AccessPage]).
 */
@Composable
internal fun UnreadRows(app: AppFacts) {
    val context = LocalContext.current
    val screens = Plan.unreadScreens(app).filter { screenAvailable(it) && screenLabel(it) != null }
    if (screens.isEmpty()) return
    val page = rememberAccessPage()
    Column {
        for (screen in screens) key(screen) {
            val key = screenLabel(screen).orEmpty()
            val care = rememberCareStep(app, "unread ${screen.name}") { page.left(app, screen); openScreen(context, screen, app.packageName) }
            Text(
                if (screen == Screen.VPN) stringResource(R.string.access_vpn_unread) else stringResource(R.string.access_unread_line, labelInList(key)),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = care::tapped) { Text(labelAlone(key)) }
            CareWords(care)
            if (page.heard(app.packageName, screen)) Text(stringResource(R.string.access_heard), style = MaterialTheme.typography.bodyMedium)
        }
        Note(stringResource(R.string.access_unread_note))
        AndroidLabelsNote(screens.mapNotNull(::screenLabel))
    }
}

/**
 * The buttons of an unused app that may still hold access Android on this phone refused to show (ADR 0059, point 7):
 * Android's page for the app and each such kind, below the part of its card that opens its page (the review's m8).
 */
@Composable
internal fun UnreadButtons(app: AppFacts, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val screens = Plan.unreadScreens(app).filter { screenAvailable(it) && screenLabel(it) != null }
    if (screens.isEmpty()) return
    val page = rememberAccessPage()
    val steps = screens.map { screen -> key(screen) { rememberCareStep(app, "unused ${screen.name}") { page.left(app, screen); openScreen(context, screen, app.packageName) } } }
    Column(modifier = modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((screen, care) in screens.zip(steps)) {
                val key = screenLabel(screen) ?: continue
                TextButton(onClick = care::tapped) { Text(labelAlone(key)) }
            }
        }
        for (care in steps) CareWords(care)
        if (screens.any { page.heard(app.packageName, it) }) Text(stringResource(R.string.access_heard), style = MaterialTheme.typography.bodyMedium)
    }
}
