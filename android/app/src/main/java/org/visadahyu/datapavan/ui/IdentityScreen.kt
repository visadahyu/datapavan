package org.visadahyu.datapavan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.R

/**
 * "The phone's identity" (the identity unit, ADR 0056): what the IMEI is, what Datapavan can and cannot see of a
 * phone whose identity was changed, what the owner can check, and bringing back the maker's system. Static text: it
 * reads nothing, links nowhere (Basic has no Internet permission), names no country and chooses nothing from the SIM,
 * the location or the language (ADR 0047). Per-maker restore guides and the registries wait for their own decisions.
 */
internal val IDENTITY_SECTIONS = listOf(
    R.string.identity_imei_title to R.string.identity_imei_body,
    R.string.identity_sees_title to R.string.identity_sees_body,
    R.string.identity_limits_title to R.string.identity_limits_body,
    R.string.identity_check_title to R.string.identity_check_body,
    R.string.identity_restore_title to R.string.identity_restore_body,
)

@Composable
internal fun IdentityScreen(insets: PaddingValues, onBack: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets).testTag("identity-page"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.identity_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        items(IDENTITY_SECTIONS) { (title, body) ->
            Column(Modifier.testTag("identity-section")) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
            }
        }
        item { Text(stringResource(R.string.identity_kept), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("identity-section")) }
    }
}
