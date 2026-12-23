package org.visadahyu.datapavan.network.ui

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.ui.isolateLtr

/** One line on how an app came: its words, and the package they are of where the row holds several. */
internal data class InstallMark(@StringRes val words: Int, val packageName: String? = null)

/**
 * The mark of ADR 0050, decision 4, in an app's row of "Now" and at the top of its history: that the phone's own software
 * installed the version the phone has now, as Android records it, or that Android's work set-up did, which a person chose. It
 * says how the app came, and nothing of its traffic: never whose app it is, nor who reads what it sends. Where Android names
 * no app that ran the install, as on Android 10, there is no mark, since the installer on record is only a name.
 */
internal fun installMarks(named: AppNames.Named?): List<InstallMark> {
    val several = (named?.packages?.size ?: 0) > 1
    return named?.installs.orEmpty().map { (packageName, install) ->
        val words = if (install.installer == PhoneInstalls.WORK_SETUP) R.string.now_installed_by_work_setup else R.string.now_installed_by_phone
        InstallMark(words, packageName.takeIf { several })
    }
}

/** The marks of an app, and under them, where no list of what the view cannot see follows ([alone]), what they do not say. */
@Composable
internal fun InstallMarkLines(named: AppNames.Named?, alone: Boolean = false) {
    val marks = installMarks(named)
    for (mark in marks) {
        val words = stringResource(mark.words)
        Text(
            mark.packageName?.let { stringResource(R.string.now_installed_of, isolateLtr(it), words) } ?: words,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (alone && marks.isNotEmpty()) Text(stringResource(R.string.now_installed_record), style = MaterialTheme.typography.bodySmall)
}
