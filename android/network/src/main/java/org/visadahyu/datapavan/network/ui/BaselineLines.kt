package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R

/** The baseline as its section shows it: whether it is on, that this phone did not take it, and that it began again. */
internal data class BaselineView(val on: Boolean = false, val refused: Boolean = false, val again: Boolean = false)

/** What stands before the switch, in its order: what it gives, what is kept, what is not, and what a search of the phone then learns. */
internal val BASELINE_WORDS = listOf(R.string.baseline_what, R.string.baseline_kept, R.string.baseline_not_kept, R.string.baseline_cost, R.string.baseline_today)

/**
 * Below the choice of the log's days: the baseline (ADR 0046, decision 4; ADR 0061, decision 4), off until turned on, for whoever keeps no log of
 * 30 days. Not drawn under ADR 0047's profile, where it is never kept.
 */
@Composable
internal fun BaselineSection(view: BaselineView, onChange: (Boolean) -> Unit, onAgain: () -> Unit) {
    Column(Modifier.testTag("baseline"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.baseline_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        for (words in BASELINE_WORDS) Text(stringResource(words), style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(value = view.on, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp).testTag("baseline-switch"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.baseline_switch), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = view.on, onCheckedChange = null)
        }
        if (view.on) {
            Text(stringResource(R.string.baseline_again_what), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onAgain, modifier = Modifier.testTag("baseline-again")) { Text(stringResource(R.string.baseline_again)) }
        }
        val came = if (view.refused) R.string.baseline_refused else if (view.again) R.string.baseline_begun else null
        if (came != null) {
            Text(stringResource(came), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
