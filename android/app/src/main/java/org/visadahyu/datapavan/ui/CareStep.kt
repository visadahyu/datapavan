package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.Rules

/**
 * The way from an app's page in Datapavan to Android's page of it, where "Uninstall" and "Force stop" stand. For an app that [asks] care, since it holds what
 * somebody who watches this phone would give theirs ([Rules.holdsControl]), the plan's own words come first, as in the plan ([Care][org.visadahyu.datapavan.audit.Care]), each time: whoever put it there can notice what is changed on that page.
 */
internal class CareStep(private val asks: Boolean, private val waits: MutableState<Boolean>, private val open: () -> Unit) {
    /** Whether the words stand, and wait for a yes. */
    val stands: Boolean get() = waits.value

    /** The button that leads to Android's page. */
    fun tapped() {
        if (asks) waits.value = true else open()
    }

    /** "I understand, continue". */
    fun understood() {
        waits.value = false
        open()
    }
}

/** Each of [place]'s own: an app's page has the button more than once. [open] is another page of Android's that changes what [app] may do, where it is not the app's own. */
@Composable
internal fun rememberCareStep(app: AppFacts, place: String, open: (() -> Unit)? = null): CareStep {
    val context = LocalContext.current
    val waits = rememberSaveable(app.packageName, place) { mutableStateOf(false) }
    return CareStep(Rules.holdsControl(app), waits, open ?: { context.startActivity(appSettings(app.packageName)) })
}

@Composable
internal fun CareButton(step: CareStep, @StringRes words: Int) = OutlinedButton(onClick = step::tapped) { Text(stringResource(words)) }

/** The words and the way on, beside the button; nothing until it was tapped. Then they are brought onto the screen, below whose edge they may stand. */
@Composable
internal fun CareWords(step: CareStep) {
    if (!step.stands) return
    val sight = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { sight.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(sight), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.plan_care_control), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("care-words").semantics { liveRegion = LiveRegionMode.Polite })
        OutlinedButton(onClick = step::understood, modifier = Modifier.testTag("care-continue")) { Text(stringResource(R.string.plan_care_continue)) }
    }
}
