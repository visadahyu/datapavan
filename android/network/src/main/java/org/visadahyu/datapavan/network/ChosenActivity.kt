package org.visadahyu.datapavan.network

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.proxy.LoggedApps
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.network.ui.Text
import org.visadahyu.datapavan.network.ui.TextAsIs
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection

/**
 * The list of the apps and tools the user chose one by one (W9, part 3; the maintainer's decision of 2026-11-25, unit
 * C's open item): "Log where APP connects through a proxy" and "Log where TOOL connects for itself" together
 * ([LoggedApps.entries] of both kinds), each with its label and a "Stop" that ends the choice at once
 * ([LoggedApps.stop], R6). Opened from the switch's note ("See them"), in the network process and behind Advanced's own
 * lock, since the list names apps and tools a search would want. Under ADR 0047's profile it holds only this
 * screen-on's choices, which go when the screen turns off, and says so. Not exported.
 */
class ChosenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        setTitle(R.string.chosen_list_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        val testBuild = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        ScreenProtection.attach(this, screenshotsForTests = testBuild && intent.getBooleanExtra(ProfileActivity.EXTRA_SCREENSHOTS, false))
        LockGate.guard(this) {
            setContent {
                NetworkTheme {
                    ProtectedContent {
                        Guarded { ChosenScreen(this) }
                    }
                }
            }
        }
    }
}

/** The list's rows, as a pure function the JVM tests hold. */
internal object ChosenList {
    /** One package chosen, of its [kind], with the label Android gives it, or its package name where it has none. */
    data class Row(val packageName: String, val label: String, val kind: LoggedApps.Kind)

    /** The apps' rows then the tools', each by label, then by package name. */
    fun rows(apps: Set<LoggedApps.Entry>, tools: Set<LoggedApps.Entry>, label: (String) -> String?): List<Row> {
        fun of(entries: Set<LoggedApps.Entry>, kind: LoggedApps.Kind) = entries.map { Row(it.packageName, label(it.packageName) ?: it.packageName, kind) }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
        return of(apps, LoggedApps.Kind.APP) + of(tools, LoggedApps.Kind.TOOL)
    }
}

@Composable
private fun ChosenScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    var reads by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<ChosenList.Row>?>(null) }
    var profile by remember { mutableStateOf(false) }
    LaunchedEffect(reads) {
        val read = withContext(Dispatchers.IO) {
            val store = LoggedApps.of(activity)
            val manager = activity.packageManager
            Profile.on(activity) to ChosenList.rows(store.entries(LoggedApps.Kind.APP), store.entries(LoggedApps.Kind.TOOL)) { name ->
                try {
                    @Suppress("DEPRECATION")
                    manager.getApplicationLabel(manager.getApplicationInfo(name, 0)).toString()
                } catch (e: PackageManager.NameNotFoundException) {
                    null
                }
            }
        }
        profile = read.first
        rows = read.second
    }
    Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.chosen_list_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { heading() },
            )
            if (profile) Text(stringResource(R.string.chosen_list_profile), style = MaterialTheme.typography.bodyMedium)
            val shown = rows ?: return@Column
            if (shown.isEmpty()) Text(stringResource(R.string.chosen_list_none), style = MaterialTheme.typography.bodyLarge)
            for (row in shown) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextAsIs(row.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(if (row.kind == LoggedApps.Kind.APP) R.string.chosen_list_app else R.string.chosen_list_tool),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { LoggedApps.of(activity).stop(listOf(row.packageName), row.kind) }
                                reads++
                            }
                        },
                        modifier = Modifier.testTag("chosen-stop-${row.kind.name.lowercase()}-${row.packageName}"),
                    ) { Text(stringResource(R.string.chosen_list_stop)) }
                }
            }
        }
    }
}
