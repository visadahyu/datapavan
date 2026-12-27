package org.visadahyu.datapavan.network.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.visadahyu.datapavan.audit.UnreadOp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AccessChanges
import org.visadahyu.datapavan.ui.isolateLtr

/** The label of Android's own page of an access ([AndroidLabels]). */
internal fun accessLabel(access: UnreadOp): String = when (access) {
    UnreadOp.OVERLAY -> "overlay"
    UnreadOp.USAGE_ACCESS -> "usage_access"
    UnreadOp.INSTALL_UNKNOWN_APPS -> "install_unknown_apps"
    UnreadOp.VPN -> "vpn"
}

/**
 * That Android 10 noted a change to an access of the app ([packages]) which it lets nobody read, and when, over the app's history (ADR
 * 0059, amended on 2026-12-27): never what it is now, which only Android's own page shows, one tap away. Once the user is back from that
 * page the line goes: they have seen it, and what they changed there is no news.
 */
@Composable
internal fun AccessLines(packages: List<String>) {
    val all by AccessChanges.current.all.collectAsState()
    var opened by remember { mutableStateOf<AccessChanges.Change?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) opened?.let { AccessChanges.current.forget(it.packageName, it.access) }.also { opened = null }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val here = AccessChanges.of(all, packages)
    if (here.isEmpty()) return
    val context = LocalContext.current
    for (change in here) {
        val line = stringResource(R.string.access_changed, quotedLabel(accessLabel(change.access)), whenText(context, change.at))
        Text(
            if (packages.size > 1) stringResource(R.string.now_installed_of, isolateLtr(change.packageName), line) else line,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("history-access-" + change.access.name.lowercase(java.util.Locale.ROOT)),
        )
        if (change.access == UnreadOp.INSTALL_UNKNOWN_APPS) Text(stringResource(R.string.access_changed_install), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { if (openAccess(context, change)) opened = change }) { Text(labelAlone(accessLabel(change.access))) }
    }
    Text(stringResource(R.string.access_changed_heard), style = MaterialTheme.typography.bodySmall)
    AndroidLabelsNote(*here.map { accessLabel(it.access) }.distinct().toTypedArray())
}

/** Android's own page of the access, for the app where there is one; where a maker took it out, the app's page. Whether one opened. */
private fun openAccess(context: Context, change: AccessChanges.Change): Boolean {
    val app = Uri.fromParts("package", change.packageName, null)
    val page = when (change.access) {
        UnreadOp.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)
        UnreadOp.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, app)
        UnreadOp.INSTALL_UNKNOWN_APPS -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app)
        UnreadOp.VPN -> Intent(Settings.ACTION_VPN_SETTINGS)
    }
    for (intent in listOf(page, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))) {
        try {
            context.startActivity(intent)
            return true
        } catch (e: ActivityNotFoundException) {
            continue
        }
    }
    return false
}
