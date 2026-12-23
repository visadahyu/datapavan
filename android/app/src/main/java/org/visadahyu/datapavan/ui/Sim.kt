package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.SimCollector
import org.visadahyu.datapavan.audit.SimFacts
import org.visadahyu.datapavan.audit.SimState
import java.util.Locale

/** A line about the SIM: its string and what fills it. */
internal data class SimLine(@StringRes val text: Int, val arguments: List<String> = emptyList())

/**
 * What the list of the apps that the phone's software installed says of the SIM (ADR 0050, decision 1): the default SIM's
 * operator as Android gives it now, the self-check of carrier privileges, and the limits, always.
 * [countryName] names a country in the app's language from its two letters.
 */
internal fun simLines(sim: SimFacts, countryName: (String) -> String): List<SimLine> = buildList {
    when (sim.state) {
        SimState.NO_RADIO -> add(SimLine(R.string.sim_no_radio))
        SimState.ABSENT -> add(SimLine(R.string.sim_absent))
        SimState.LOCKED -> add(SimLine(R.string.sim_locked))
        SimState.UNREADABLE -> add(SimLine(if (sim.airplaneMode) R.string.sim_unreadable_airplane else R.string.sim_unreadable))
        SimState.READY -> {
            sim.operatorName?.let { add(SimLine(R.string.sim_operator, listOf(isolate(it)))) }
            sim.carrierName?.let { add(SimLine(R.string.sim_carrier, listOf(isolate(it)))) }
            if (sim.mcc != null && sim.mnc != null) add(SimLine(R.string.sim_codes, listOf(isolateLtr(sim.mcc), isolateLtr(sim.mnc))))
            sim.country?.let { add(SimLine(R.string.sim_country, listOf(isolate(countryName(it))))) }
            if (isEmpty()) add(SimLine(R.string.sim_no_operator))
        }
    }
    when (sim.carrierPrivileges) {
        true -> add(SimLine(R.string.sim_privileges_held))
        false -> add(SimLine(R.string.sim_privileges_none))
        null -> Unit
    }
    // A device without a mobile radio has no SIM to say this of.
    if (sim.state != SimState.NO_RADIO) add(SimLine(R.string.sim_limits))
}

/**
 * The card of [simLines]. It says "now", so the SIM is read when the card comes on the screen and again at each return to
 * it: from another app, and from what Android draws over it, as the quick settings with airplane mode's switch, which takes
 * the window's focus and no more. The audit itself does not read the SIM.
 */
@Composable
internal fun SimCard() {
    val context = LocalContext.current.applicationContext
    val locale = LocalConfiguration.current.locales[0]
    var returns by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        returns++
        onPauseOrDispose { }
    }
    val sim by produceState<SimFacts?>(initialValue = null, returns, LocalWindowInfo.current.isWindowFocused) {
        value = withContext(Dispatchers.IO) { SimCollector(context).collect() }
    }
    Card(modifier = Modifier.fillMaxWidth().testTag("sim-card")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.sim_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            val read = sim
            if (read == null) {
                Text(stringResource(R.string.audit_loading), style = MaterialTheme.typography.bodyMedium)
            } else {
                simLines(read) { Locale.Builder().setRegion(it).build().getDisplayCountry(locale) }.forEach { line ->
                    Text(stringResource(line.text, *line.arguments.toTypedArray()), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
