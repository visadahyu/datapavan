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
import org.visadahyu.datapavan.network.outside.LeftOutLine
import org.visadahyu.datapavan.network.outside.Ways
import org.visadahyu.datapavan.ui.isolateLtr

/** The words of what went outside the tunnel (BH4, DESIGN §13.3), as functions the JVM tests hold; what they show is below. */
internal object OutsideWords {
    enum class App(val text: Int) {
        COUNTED(R.string.outside_app),
        ABOUT(R.string.outside_app_about),
        BETWEEN(R.string.outside_app_between),
        NONE(R.string.outside_app_none),
        WAITS(R.string.outside_app_waits),
    }

    /** Which words an app left out has; [high] whether this phone's Android counts sent bytes too high ([countsHigh]). */
    fun app(line: LeftOutLine, high: Boolean): App = when {
        line.most == null || line.to == null -> App.WAITS
        line.most == Ways() -> App.NONE
        !line.one -> App.BETWEEN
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
     * Whether Android here counts sent bytes with `xt_qtaguid`, resent and unsent ones among them: 10 to 29 % high on the lab's
     * Galaxy A40 (the guided check's spike). A kernel below 4.9 always; on Android 10 and 11 one below 4.14 too, since Android 10 still
     * counts so on a phone that first came out with Android 8, and Android 11 with a kernel of 4.9 (netd's `bpfloader`). An unknown
     * version is taken as new.
     */
    fun countsHigh(sdk: Int, kernel: String?): Boolean {
        val (major, minor) = Regex("""^(\d+)\.(\d+)""").find(kernel.orEmpty())?.destructured ?: return false
        val below = { a: Int, b: Int -> major.toInt() < a || (major.toInt() == a && minor.toInt() < b) }
        return below(4, 9) || (sdk <= Build.VERSION_CODES.R && below(4, 14))
    }

    /** The limits of "Now" about what goes around the VPN: before Android 12 no app is told what a VPN's interface dropped. */
    fun limits(sdk: Int): List<Int> =
        listOf(if (sdk < Build.VERSION_CODES.S) R.string.cannot_see_around_old else R.string.cannot_see_around, R.string.cannot_see_shared)
}

/**
 * The apps the user left out of the running tunnel, in the order of their names, each with what Android counted of it outside: all of
 * them, or the one that "Now" shows alone. Nothing while the tunnel is off, when every app is outside.
 */
@Composable
internal fun OutsideApps(view: NowView, onAllowAccess: () -> Unit) {
    val lines = view.outside.lines.filter { view.only == null || view.only in it.packages }
    if (!view.running || lines.isEmpty()) return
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
            OutlinedButton(onClick = onAllowAccess) { Text(stringResource(R.string.now_allow_access)) }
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
    val words = OutsideWords.app(line, OutsideWords.countsHigh(Build.VERSION.SDK_INT, System.getProperty("os.version")))
    val from = whenText(context, clockOf(line.from))
    val to = whenText(context, clockOf(line.to ?: line.from))
    val most = line.most ?: Ways()
    return when (words) {
        OutsideWords.App.WAITS -> stringResource(words.text, from)
        OutsideWords.App.NONE -> stringResource(words.text, from, to)
        OutsideWords.App.COUNTED, OutsideWords.App.ABOUT ->
            stringResource(words.text, size(context, most.sent), size(context, most.received), from, to)
        OutsideWords.App.BETWEEN -> stringResource(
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
    val ways = moved?.ways ?: Ways()
    Text(
        when (words) {
            R.string.now_stretch_moved -> stringResource(words, size(context, ways.sent), size(context, ways.received))
            R.string.now_stretch_sent -> stringResource(words, size(context, ways.sent))
            R.string.now_stretch_received -> stringResource(words, size(context, ways.received))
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
