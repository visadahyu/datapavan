package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.PushBuild
import org.visadahyu.datapavan.audit.SpecialAccess

/** A sentence of the card, with the push services named in it, if it names any. */
internal data class PushLine(@StringRes val words: Int, val named: List<PushBuild> = emptyList())

/**
 * The card "Push messages and battery" on an app's page (DESIGN §13.3, BH7), as a pure function the JVM tests hold: which push
 * services the app is built for, and whether Android lets it use the network while the phone sleeps, both read from the phone at
 * each audit and neither a finding. They need no network, so both editions have them; whether the app keeps a connection open
 * itself only [advanced] can see.
 */
internal fun pushLines(app: AppFacts, advanced: Boolean): List<PushLine> = listOf(
    if (app.push.isEmpty()) PushLine(R.string.push_none) else PushLine(R.string.push_built, app.push.sorted()),
    PushLine(R.string.push_note),
    PushLine(if (advanced) R.string.push_own_advanced else R.string.push_own_basic),
    PushLine(if (SpecialAccess.BATTERY_EXEMPT in app.special) R.string.push_battery_on else R.string.push_battery_off),
)

@Composable
internal fun PushSection(app: AppFacts) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("push-section")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.push_title), style = MaterialTheme.typography.titleSmall)
            for (line in pushLines(app, BuildConfig.ADVANCED)) {
                val names = line.named.map { stringResource(pushName(it)) }
                Text(
                    if (names.isEmpty()) stringResource(line.words) else stringResource(line.words, names.joinedForUser()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@StringRes
internal fun pushName(push: PushBuild): Int = when (push) {
    PushBuild.GOOGLE -> R.string.push_google
    PushBuild.UNIFIED_PUSH -> R.string.push_unified
    PushBuild.HUAWEI -> R.string.push_huawei
    PushBuild.AMAZON -> R.string.push_amazon
    PushBuild.XIAOMI -> R.string.push_xiaomi
}
