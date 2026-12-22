package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.owner.OwnerWords
import org.visadahyu.datapavan.network.owner.Owners

/**
 * What a phone whose Android 10 loses a descriptor at each question whose a connection is, or may, comes to, and what
 * repairs it (ADR 0066): nothing on every other phone. In "Now" once the user is told of it ([always] false), in the
 * checklist from the start, whose item has its own title ([titled] false).
 */
@Composable
internal fun OwnerLines(always: Boolean, titled: Boolean = true) {
    val view by Owners.view.collectAsState()
    val shown = view?.takeIf { always || it.warned || it.unseen } ?: return
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("owner-lines")) {
        if (titled) {
            Text(
                stringResource(R.string.owners_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        // The label is read from the phone only where a line quotes it.
        val lockdown = if (shown.lines.any { it in OwnerWords.QUOTING }) quotedLabel("lockdown_vpn") else ""
        OwnerWords.lines(context, shown, lockdown).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
