package org.visadahyu.datapavan.network.ui

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.audit.PhoneInstalls
import org.visadahyu.datapavan.audit.RanBy
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.ui.isolate
import org.visadahyu.datapavan.ui.isolateLtr

/**
 * One line on how an app came: its [words]; the package they are of, where the row holds several; and the app they name, a
 * store by [RanBy.Store] or any other by [RanBy.App].
 */
internal data class InstallMark(@StringRes val words: Int, val packageName: String? = null, val by: RanBy? = null)

/**
 * The mark of ADR 0050, decision 4, in an app's row of "Now": that the phone's own software installed the version the phone
 * has now, as Android records it, or that Android's work set-up did, which a person chose. It says how the app came, and
 * nothing of its traffic: never whose app it is, nor who reads what it sends. Where Android names no app that ran the install,
 * as on Android 10, there is no mark, since the installer on record is only a name. An app that came with the phone has none
 * here, whoever updated it: its history says so ([historyMarks]).
 */
internal fun rowMarks(named: AppNames.Named?): List<InstallMark> = named?.came.orEmpty().filterValues { !it.withPhone }
    .mapNotNull { (packageName, came) -> came.by?.let { ranBy(it, packageName.takeIf { several(named) }) } }

/**
 * How an app came, over its history: the row's mark, and of an app that came with the phone that it did, on every version of
 * Android, and beside that who installed the version it has now, where it was updated since and Android names one (ADR 0050,
 * amended on 2026-12-23). Where all the apps of a UID came with the phone, one line says it of them all.
 */
internal fun historyMarks(named: AppNames.Named?): List<InstallMark> {
    val came = named?.came.orEmpty()
    val together = several(named) && named?.packages.orEmpty().all { came[it]?.withPhone == true }
    return listOfNotNull(InstallMark(R.string.history_apps_came_with_phone).takeIf { together }) + came.flatMap { (name, how) ->
        val packageName = name.takeIf { several(named) }
        listOfNotNull(
            InstallMark(R.string.history_came_with_phone, packageName).takeIf { how.withPhone && !together },
            how.by?.let { ranBy(it, packageName) },
        )
    }
}

private fun several(named: AppNames.Named?) = (named?.packages?.size ?: 0) > 1

private fun ranBy(by: RanBy, packageName: String?): InstallMark = when (by) {
    is RanBy.PhoneSoftware ->
        InstallMark(if (by.packageName == PhoneInstalls.WORK_SETUP) R.string.now_installed_by_work_setup else R.string.now_installed_by_phone, packageName)
    RanBy.Debugging -> InstallMark(R.string.history_installed_by_debugging, packageName)
    is RanBy.Store, is RanBy.App -> InstallMark(R.string.history_installed_by, packageName, by)
}

/** An app's marks in its row of "Now", whose limits "What this view cannot see" tells. */
@Composable
internal fun InstallMarkLines(named: AppNames.Named?) {
    for (mark in rowMarks(named)) Text(markText(mark), style = MaterialTheme.typography.bodyMedium)
}

/** How an app came, over its history, and under a line on an install what it does not say, since no list of limits follows. */
@Composable
internal fun HistoryMarkLines(named: AppNames.Named?) {
    val marks = historyMarks(named)
    for (mark in marks) Text(markText(mark), style = MaterialTheme.typography.bodyMedium)
    if (marks.any { it.words != R.string.history_came_with_phone && it.words != R.string.history_apps_came_with_phone }) {
        Text(stringResource(R.string.now_installed_record), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun markText(mark: InstallMark): String {
    val words = when (val by = mark.by) {
        is RanBy.Store -> stringResource(mark.words, isolate(by.name))
        is RanBy.App -> stringResource(
            mark.words,
            by.label?.let { stringResource(R.string.history_installer_named, isolate(it), isolateLtr(by.packageName)) } ?: isolateLtr(by.packageName),
        )
        else -> stringResource(mark.words)
    }
    return mark.packageName?.let { stringResource(R.string.now_installed_of, isolateLtr(it), words) } ?: words
}
