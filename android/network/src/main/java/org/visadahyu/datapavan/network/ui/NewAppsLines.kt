package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.internet.InternetChoice.Use
import org.visadahyu.datapavan.network.internet.InternetView
import org.visadahyu.datapavan.network.internet.NewApps
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/** The taps on the new apps (ADR 0070): the setting, internet for all that were limited, and "leave them so". */
internal class NewAppsActions(val onChoose: (Use) -> Unit = {}, val onAllow: () -> Unit = {}, val onKeep: () -> Unit = {})

/** What stands under the setting, for each of its choices: what it holds and what it does not (decision 1). */
internal fun newAppsMeans(use: Use): Int? = when (use) {
    Use.ALWAYS -> null
    Use.IN_USE -> R.string.new_apps_in_use_means
    Use.NEVER -> R.string.new_apps_never_means
}

/** "Apps installed from now on" on the network screen, above the list of the limited apps. */
@Composable
internal fun NewAppsSection(internet: InternetView, profile: Boolean, notices: Boolean, actions: NewAppsActions, onUnnamed: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("new-apps")) {
        Text(stringResource(R.string.new_apps_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.new_apps_what), style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.selectableGroup()) {
            Choice(R.string.internet_allowed, internet.forNew == Use.ALWAYS, "new-apps-always") { actions.onChoose(Use.ALWAYS) }
            // Shown where it cannot be made too, with why.
            Choice(R.string.internet_in_use, internet.forNew == Use.IN_USE, "new-apps-in-use", enabled = internet.usageAccess) { actions.onChoose(Use.IN_USE) }
            Choice(R.string.internet_never, internet.forNew == Use.NEVER, "new-apps-never") { actions.onChoose(Use.NEVER) }
        }
        newAppsMeans(internet.forNew)?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        if (!internet.usageAccess) Text(stringResource(if (internet.forNew == Use.IN_USE) R.string.internet_no_access_waits else R.string.internet_needs_access), style = MaterialTheme.typography.bodySmall)
        if (internet.forNew == Use.ALWAYS) return@Column
        if (!internet.holds) Text(stringResource(R.string.internet_past), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        if (internet.forNew == Use.NEVER) Text(stringResource(if (profile || !notices) R.string.new_apps_no_notice else R.string.new_apps_notice_comes), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.new_apps_not), style = MaterialTheme.typography.bodySmall)
        if (internet.namesTogether) Text(stringResource(R.string.new_apps_names), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(if (profile) R.string.new_apps_keeps_profile else R.string.new_apps_keeps), style = MaterialTheme.typography.bodySmall)
        // With an app limited it stands in the list under this one.
        if (internet.choices.isEmpty()) InternetUnnamed(internet.unnamedLet, onUnnamed, R.string.new_apps_unnamed_means, R.string.new_apps_unnamed_means_let)
    }
}

/** The new apps that the user has not looked at, near the top of the network screen, where the notice leads: those that were limited, with one tap for all of them, and those that nothing was taken from. */
@Composable
internal fun Newcomers(internet: InternetView, names: Map<String, String>, noScreen: Set<String>, onApp: (String) -> Unit, actions: NewAppsActions) {
    if (internet.newcomers.isEmpty()) return
    fun of(why: NewApps.Why) = internet.newcomers.filterValues { it == why }.keys.sortedBy { names[it]?.lowercase() ?: it }
    val limited = of(NewApps.Why.LIMITED)
    val opened = of(NewApps.Why.OPENED)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("newcomers")) {
        if (limited.isNotEmpty()) {
            Text(pluralStringResource(R.plurals.new_apps_limited, limited.size, limited.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            for (name in limited) {
                NewApp(name, names, onApp) {
                    internet.choices[name]?.let { choice ->
                        Text(stringResource(internetWords(choice)), style = MaterialTheme.typography.bodyMedium)
                        // Never "in use", so that it has none at all (decision 7).
                        if (choice.plain().use == Use.IN_USE && name in noScreen) Text(stringResource(R.string.new_apps_no_screen), style = MaterialTheme.typography.bodyMedium)
                        if (choice.plain().use == Use.IN_USE && name == internet.keyboard) Text(stringResource(R.string.internet_keyboard), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            OutlinedButton(onClick = actions.onAllow, modifier = Modifier.testTag("new-apps-allow")) { Text(stringResource(R.string.new_apps_allow)) }
        }
        if (opened.isNotEmpty()) {
            Text(stringResource(R.string.new_apps_opened), style = MaterialTheme.typography.bodyMedium)
            for (name in opened) NewApp(name, names, onApp) {}
        }
        OutlinedButton(onClick = actions.onKeep, modifier = Modifier.testTag("new-apps-keep")) { Text(stringResource(R.string.new_apps_keep)) }
    }
}

@Composable
private fun NewApp(packageName: String, names: Map<String, String>, onApp: (String) -> Unit, says: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { onApp(packageName) }.padding(vertical = 4.dp).testTag("new-app")) {
        Text(names[packageName]?.let(::isolate) ?: isolateLtr(packageName), style = MaterialTheme.typography.bodyLarge)
        says()
    }
}
