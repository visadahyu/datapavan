package org.visadahyu.datapavan.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.safety.PanicActions
import org.visadahyu.datapavan.safety.PanicConnect
import org.visadahyu.datapavan.safety.PanicSection
import org.visadahyu.datapavan.safety.PanicView
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileSection
import org.visadahyu.datapavan.safety.WipeButton
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.setup.Setup
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.shared.R as SharedR

/**
 * ADR 0047's switch in the audit's settings (W9, part 1, decision 1). Basic keeps it here, with "Delete everything now"
 * while it is on and the PanicKit settings. Advanced shows its value, with a row that opens its screen in the network
 * part, behind Advanced's own lock, where the lock and the panic app are set too.
 */
@Composable
internal fun ProfileSettings() {
    val context = LocalContext.current
    val advanced = remember { Profile.advanced(context) }
    remember { Profile.on(context) }
    val on by Profile.state.collectAsState()
    if (advanced) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) {
                    try {
                        context.startActivity(Intent().setClassName(context, NETWORK_PROFILE))
                    } catch (e: ActivityNotFoundException) {
                        // Not in this build.
                    }
                }
                .testTag("profile-row")
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(SharedR.string.profile_switch), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(if (on) SharedR.string.profile_value_on else SharedR.string.profile_value_off), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(SharedR.string.profile_row_open), style = MaterialTheme.typography.bodyMedium)
        }
        // Advanced's onboarding again, and its setup checklist (W9, part 2), in the network part.
        SetupRow(R.string.setup_again_row, R.string.setup_again_row_body, "setup-again") {
            Intent().setClassName(context, Setup.ONBOARDING_CLASS).putExtra(Setup.EXTRA_AGAIN, true)
        }
        SetupRow(R.string.setup_checklist_row, R.string.setup_checklist_row_body, "setup-checklist") {
            Intent().setClassName(context, Setup.ONBOARDING_CLASS).putExtra(Setup.EXTRA_CHECKLIST, true)
        }
        return
    }
    var reads by remember { mutableIntStateOf(0) }
    var panic by remember { mutableStateOf<PanicView?>(null) }
    LaunchedEffect(reads, on) { panic = withContext(Dispatchers.IO) { PanicConnect.view(context) } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(SharedR.string.profile_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        ProfileSection(on = on, advanced = false, onTurnOn = { Profile.set(context, true) }, onTurnOff = { Profile.set(context, false) })
        if (on) WipeButton(advanced = false) { Wipe.start(context, Wipe.Kind.FULL) }
        panic?.let { view ->
            PanicSection(
                view,
                PanicActions(
                    onConnect = { name ->
                        (context as? Activity)?.let { PanicConnect.connect(it, name) }
                        reads++
                    },
                    onDisconnect = {
                        (context as? Activity)?.let { PanicConnect.disconnect(it, notify = true) }
                        reads++
                    },
                    onAnswer = {
                        PanicConnect.answer(context, it)
                        reads++
                    },
                ),
            )
        }
    }
}

/** A row of Advanced's settings that opens a screen of the network part by its class name. */
@Composable
private fun SetupRow(title: Int, body: Int, tag: String, intent: () -> Intent) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) {
                try {
                    context.startActivity(intent())
                } catch (e: ActivityNotFoundException) {
                    // Not in this build.
                }
            }
            .testTag(tag)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Advanced's screen for the switch, the lock and the panic app, in the network part. */
private const val NETWORK_PROFILE = "org.visadahyu.datapavan.network.ProfileActivity"
