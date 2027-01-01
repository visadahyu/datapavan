package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.PhoneInstall
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.audit.Rules
import org.visadahyu.datapavan.audit.neverUpdated
import java.text.DateFormat
import java.util.Date

/**
 * What the card of an app that the phone's own software installed says (ADR 0050, decision 1): the text, the dates it
 * takes after the installer's name, the other app on Android's record if there is one, and whether the lines on how such
 * installs come about follow.
 */
internal data class PhoneInstallWords(
    @StringRes val text: Int,
    val installer: String,
    val dates: List<Long> = emptyList(),
    val onRecord: String? = null,
    val why: Boolean = false,
)

/**
 * The words for [app], or null where its install is not the phone's software's. The date is the first install's only where
 * the app was never updated since; otherwise the installer put the present version there, and the text says so.
 */
internal fun phoneInstallWords(app: AppFacts): PhoneInstallWords? = when (val install = app.phoneInstall) {
    null -> null
    is PhoneInstall.OnRecord -> PhoneInstallWords(R.string.finding_phone_on_record_body, install.installer)
    // A person chose what Android's work set-up installed, and the text says who does that.
    is PhoneInstall.Ran if install.installer == PhoneInstalls.WORK_SETUP ->
        PhoneInstallWords(R.string.finding_work_setup_body, install.installer, listOf(app.lastUpdate))
    is PhoneInstall.Ran -> {
        val fresh = PhoneInstalls.neverUpdated(app)
        PhoneInstallWords(
            text = if (fresh) R.string.finding_phone_install_body else R.string.finding_phone_update_body,
            installer = install.installer,
            dates = if (fresh) listOf(app.firstInstall) else listOf(app.lastUpdate, app.firstInstall),
            onRecord = app.installer?.takeIf { it != install.installer },
            // Those lines end with "ask who did" and "uninstall it": the two things that somebody who is watched should not do first.
            why = !Rules.holdsControl(app),
        )
    }
}

/** [phoneInstallWords] as the card shows them; [labels] gives an app's name on this phone, null while it is not loaded. */
@Composable
internal fun phoneInstallText(words: PhoneInstallWords, labels: (String) -> String?): String {
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
    val arguments = listOf(installerNamed(words.installer, labels(words.installer))) + words.dates.map { isolate(date.format(Date(it))) }
    return listOfNotNull(
        stringResource(words.text, *arguments.toTypedArray()),
        words.onRecord?.let { stringResource(R.string.finding_phone_install_record, installerNamed(it, labels(it))) },
        if (words.why) stringResource(R.string.finding_phone_install_why) else null,
    ).joinToString(" ")
}

/** An installer by its name on this phone, which is its own choice, and its package name, which always shows. */
@Composable
internal fun installerNamed(packageName: String, label: String?): String =
    label?.takeIf { it.isNotBlank() && it != packageName }?.let { stringResource(R.string.installer_named, isolate(it), isolateLtr(packageName)) }
        ?: isolateLtr(packageName)
