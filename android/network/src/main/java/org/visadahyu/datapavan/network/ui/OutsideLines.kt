package org.visadahyu.datapavan.network.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.Stretches
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.outside.LeftOutLine
import org.visadahyu.datapavan.network.outside.Ways
import org.visadahyu.datapavan.network.outside.countsHigh
import org.visadahyu.datapavan.ui.isolateLtr

/** The words of what went outside the tunnel (BH4, DESIGN §13.3), as functions the JVM tests hold; what they show is below. */
internal object OutsideWords {
    enum class App(val text: Int) {
        COUNTED(R.string.outside_app),
        ABOUT(R.string.outside_app_about),
        BETWEEN(R.string.outside_app_between),
        BETWEEN_ABOUT(R.string.outside_app_between_about),
        NONE(R.string.outside_app_none),
        WAITS(R.string.outside_app_waits),
    }

    /** Which words an app left out has; [high] whether this phone's Android counts sent bytes too high ([countsHigh]). */
    fun app(line: LeftOutLine, high: Boolean): App = when {
        line.most == null -> App.WAITS
        line.most == Ways() -> App.NONE
        !line.one -> if (high) App.BETWEEN_ABOUT else App.BETWEEN
        high -> App.ABOUT
        else -> App.COUNTED
    }

    /** The words under a stretch, null for none: nothing is said of one that has no sum yet, nor of a way with nothing counted. */
    fun stretch(moved: Stretches.Moved?): Int? {
        val ways = (moved ?: return null).ways ?: return R.string.now_stretch_moved_unknown
        return when {
            ways.sent > 0 && ways.received > 0 -> R.string.now_stretch_moved
            ways.sent > 0 -> R.string.now_stretch_sent
            ways.received > 0 -> R.string.now_stretch_received
            else -> R.string.now_stretch_moved_unknown
        }
    }

    /**
     * What an amount said as "at least" is written from: [bytes] with its first three digits alone, since Android's own writing of a size
     * (`Formatter.formatFileSize`) rounds the rest, up as often as down; two above 900, which it writes as 0.9 and more of the next unit.
     */
    fun atLeast(bytes: Long): Long {
        var unit = 1L
        while (bytes / unit >= 1_000) unit *= 10
        val digits = bytes / unit
        return (if (digits > 900) digits / 10 * 10 else digits) * unit
    }

    /** Whether the line of the app that [packages] shares its number with is shown in "Now" opened for [only]; every line is without one. */
    fun shown(line: LeftOutLine, packages: List<String>, only: String?): Boolean = only == null || only in line.packages || only in packages

    /** What "Now" says where no row has traffic: beside apps left out ([outside]), which used the network all the same, of the others alone. */
    fun empty(outside: Boolean): Int = if (outside) R.string.now_empty_carried else R.string.now_empty

    /** That no app sent while the screen was off: beside apps left out ([outside]), whose traffic Datapavan does not see, only that it saw none. */
    fun noneWhileOff(outside: Boolean): Int = if (outside) R.string.while_off_not_seen else R.string.now_off_none

    /** The limits of "Now" about what goes around the VPN: before Android 12 no app is told what a VPN's interface dropped. */
    fun limits(sdk: Int): List<Int> =
        listOf(if (sdk < Build.VERSION_CODES.S) R.string.cannot_see_around_old else R.string.cannot_see_around, R.string.cannot_see_shared)
}

/** The apps left out that [view] shows: all of them, or the one that "Now" shows alone; none while the tunnel is off, when every app is outside. */
internal fun outsideLines(view: NowView): List<LeftOutLine> =
    if (view.running) view.outside.lines.filter { OutsideWords.shown(it, view.names[it.uid]?.packages.orEmpty(), view.only) } else emptyList()

/**
 * The apps the user left out of the running tunnel, in the order of their names, each with what Android counted of it outside
 * ([outsideLines]).
 */
@Composable
internal fun OutsideApps(view: NowView, onAllowAccess: () -> Unit) {
    val lines = outsideLines(view)
    if (lines.isEmpty()) return
    val context = LocalContext.current
    Column(Modifier.testTag("now-outside"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.outside_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.outside_note), style = MaterialTheme.typography.bodyMedium)
        if (!view.outside.access) {
            Text(stringResource(R.string.outside_no_access), style = MaterialTheme.typography.bodyMedium)
            // Where the apps' states are missing for it too, the button stands at the top already.
            if (view.snapshot?.known != Snapshot.NO_ACCESS) {
                OutlinedButton(onClick = onAllowAccess) { Text(stringResource(R.string.now_allow_access)) }
            }
        }
        for ((line, name) in lines.map { it to label(view.names[it.uid], it.uid) }.sortedWith(compareBy({ it.second.lowercase() }, { it.first.uid }))) {
            Column(Modifier.testTag("now-outside-app")) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                val together = view.names[line.uid]?.packages.orEmpty()
                if (together.size > 1) {
                    Text(
                        stringResource(R.string.now_app_together, together.joinToString(", ") { isolateLtr(it) }),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (view.outside.access) Text(outsideText(context, line), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun outsideText(context: Context, line: LeftOutLine): String {
    val words = OutsideWords.app(line, countsHigh())
    val from = whenText(context, clockOf(line.from))
    val to = whenText(context, clockOf(line.to ?: line.from))
    val most = line.most ?: Ways()
    return when (words) {
        OutsideWords.App.WAITS -> stringResource(words.text, from)
        OutsideWords.App.NONE -> stringResource(words.text, from, to)
        OutsideWords.App.COUNTED, OutsideWords.App.ABOUT ->
            stringResource(words.text, size(context, most.sent), size(context, most.received), from, to)
        OutsideWords.App.BETWEEN, OutsideWords.App.BETWEEN_ABOUT -> stringResource(
            words.text, size(context, line.least.sent), size(context, most.sent),
            size(context, line.least.received), size(context, most.received), from, to,
        )
    }
}

/** [boot], by the time since the phone started, by the clock as it is set now. */
private fun clockOf(boot: Long): Long = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - boot)

/** What the apps moved in a stretch without the tunnel, under its own line; nothing while it is not known yet. */
@Composable
internal fun StretchMoved(moved: Stretches.Moved?) {
    val words = OutsideWords.stretch(moved) ?: return
    val context = LocalContext.current
    val sent = size(context, OutsideWords.atLeast(moved?.ways?.sent ?: 0))
    val received = size(context, OutsideWords.atLeast(moved?.ways?.received ?: 0))
    Text(
        when (words) {
            R.string.now_stretch_moved -> stringResource(words, sent, received)
            R.string.now_stretch_sent -> stringResource(words, sent)
            R.string.now_stretch_received -> stringResource(words, received)
            else -> stringResource(words)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** What "Now" cannot see of what goes around the VPN, as lines of its last section. */
@Composable
internal fun CannotSeeOutside() {
    for (line in OutsideWords.limits(Build.VERSION.SDK_INT)) {
        Text("• " + stringResource(line, Build.VERSION.RELEASE), style = MaterialTheme.typography.bodyMedium)
    }
}
