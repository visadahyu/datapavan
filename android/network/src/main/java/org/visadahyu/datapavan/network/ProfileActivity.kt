package org.visadahyu.datapavan.network

import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.lock.AppLock
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockCore
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.lock.SetCodeScreen
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.network.ui.Text
import org.visadahyu.datapavan.safety.PanicActions
import org.visadahyu.datapavan.safety.PanicConnect
import org.visadahyu.datapavan.safety.PanicSection
import org.visadahyu.datapavan.safety.PanicView
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProfileSection
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.safety.WipeButton

/**
 * Advanced's screen for ADR 0047's switch, "Keep nothing on this phone", with Advanced's own code and the PanicKit
 * settings (W9, part 1, decisions 1, 5 and 6), in the network process and behind the lock. The audit's settings open
 * it by an intent that is not exported, as the network screen is. Turning the switch on asks for a code in the same
 * flow where none is set; the code cannot be removed while it is on, and turning it off leaves the code as it is.
 */
class ProfileActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        setTitle(org.visadahyu.datapavan.shared.R.string.profile_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        val testBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        ScreenProtection.attach(this, screenshotsForTests = testBuild && intent.getBooleanExtra(EXTRA_SCREENSHOTS, false))
        LockGate.guard(this) {
            setContent {
                NetworkTheme {
                    ProtectedContent {
                        Guarded { ProfileScreen(this) }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_SCREENSHOTS = "screenshots_for_tests"
    }
}

@Composable
private fun ProfileScreen(activity: ComponentActivity) {
    remember { Profile.on(activity) }
    val on by Profile.state.collectAsState()
    val gate by AppLock.gate.collectAsState()
    var reads by remember { mutableIntStateOf(0) }
    var setting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var panic by remember { mutableStateOf<PanicView?>(null) }
    val lock = remember { AppLock.of(activity) }
    LaunchedEffect(reads, on, gate) { panic = withContext(Dispatchers.IO) { PanicConnect.view(activity) } }
    setting?.let { after ->
        SetCodeScreen(onSet = {
            setting = null
            after()
            reads++
        }, onCancel = { setting = null })
        return
    }
    val hasCode = remember(reads, gate) { lock.hasCode }
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(org.visadahyu.datapavan.shared.R.string.profile_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            ProfileSection(
                on = on,
                advanced = true,
                onTurnOn = {
                    // A code in the same flow, twice, where none is set (decision 6).
                    if (lock.hasCode) Profile.set(activity, true) else setting = { Profile.set(activity, true) }
                },
                onTurnOff = { Profile.set(activity, false) },
            )
            // The home-screen widget cannot be added now, and one that was shows the app's mark alone (ADR 0047, decision 3).
            if (on) Text(stringResource(R.string.widget_remove), style = MaterialTheme.typography.bodyMedium)
            if (on) WipeButton(advanced = true) { Wipe.start(activity, Wipe.Kind.FULL) }
            // Turned off, the retention is asked again (W9, part 2; ADR 0047, decision 4): the log keeps nothing until then.
            var retentionAsked by remember(on) { mutableStateOf(org.visadahyu.datapavan.network.log.ConnectionLog.of(activity).retentionAsked) }
            if (!on && !retentionAsked) {
                Text(stringResource(R.string.setup_retention_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.setup_retention_again), style = MaterialTheme.typography.bodyMedium)
                org.visadahyu.datapavan.network.setup.RetentionChoice(null) { days ->
                    org.visadahyu.datapavan.network.log.ConnectionLog.of(activity).choose(days)
                    retentionAsked = true
                }
            }
            HorizontalDivider()
            LockSettings(on, hasCode, lock, onSet = { setting = {} }, onChanged = {
                AppLock.refresh(activity)
                reads++
            })
            HorizontalDivider()
            panic?.let { view ->
                PanicSection(
                    view,
                    PanicActions(
                        onConnect = { name ->
                            PanicConnect.connect(activity, name)
                            reads++
                        },
                        onDisconnect = {
                            PanicConnect.disconnect(activity, notify = true)
                            reads++
                        },
                        onAnswer = {
                            PanicConnect.answer(activity, it)
                            reads++
                        },
                    ),
                    codeSet = hasCode,
                )
            }
        }
    }
}

/** The code's settings: set or change it, remove it while the profile is off, and the timeout after leaving. */
@Composable
private fun LockSettings(profile: Boolean, hasCode: Boolean, lock: LockCore, onSet: () -> Unit, onChanged: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.lock_settings_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        if (!hasCode) {
            Text(stringResource(R.string.lock_settings_none), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onSet, modifier = Modifier.testTag("lock-set")) { Text(stringResource(R.string.lock_set_save)) }
            return@Column
        }
        var failed by remember { mutableStateOf(false) }
        Text(stringResource(R.string.lock_settings_set), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onSet, modifier = Modifier.testTag("lock-change")) { Text(stringResource(R.string.lock_change)) }
        OutlinedButton(
            onClick = {
                lock.remove()
                onChanged()
            },
            enabled = !profile,
            modifier = Modifier.testTag("lock-remove"),
        ) { Text(stringResource(R.string.lock_remove)) }
        if (profile) Text(stringResource(R.string.lock_profile_needs), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.lock_timeout_title), style = MaterialTheme.typography.titleSmall)
        val chosen = if (profile) 0 else lock.timeoutMinutes
        Column(Modifier.selectableGroup()) {
            for (minutes in LockCore.TIMEOUTS) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = chosen == minutes, enabled = !profile, role = Role.RadioButton) {
                            // A file that cannot be written now is said, never the end of `:network` (review N10).
                            failed = !lock.setTimeout(minutes)
                            onChanged()
                        }
                        .padding(vertical = 4.dp)
                        .testTag("lock-timeout-$minutes"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = chosen == minutes, onClick = null, enabled = !profile)
                    Text(
                        if (minutes == 0) stringResource(R.string.lock_timeout_now) else pluralStringResource(R.plurals.lock_timeout_minutes, minutes, minutes),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        if (failed) Text(stringResource(R.string.lock_not_saved), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        if (profile) Text(stringResource(org.visadahyu.datapavan.shared.R.string.profile_sets_this), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.lock_screen_off), style = MaterialTheme.typography.bodyMedium)
    }
}
