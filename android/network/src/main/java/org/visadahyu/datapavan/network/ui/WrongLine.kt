package org.visadahyu.datapavan.network.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import org.visadahyu.datapavan.network.SayWrongActivity
import org.visadahyu.datapavan.safety.SayWrongLine

/**
 * The line "Did Datapavan get something wrong?" on the network part's pages ([SayWrongLine]), which opens the page in an activity of its own. Back
 * from there it is in view again once the page beneath has read what stands above the line ([settled]; [backAtTheLine]).
 */
@Composable
internal fun WrongLine(settled: Boolean = true) {
    val context = LocalContext.current
    val line = remember { BringIntoViewRequester() }
    val leave = backAtTheLine(settled) { line.bringIntoView() }
    Box(Modifier.bringIntoViewRequester(line)) {
        SayWrongLine {
            leave()
            openSayWrong(context)
        }
    }
}

/** Opens the page, with nothing of where from: the intent names the screen and carries nothing. */
internal fun openSayWrong(context: Context) = context.startActivity(Intent(context, SayWrongActivity::class.java))

/**
 * Has [show] bring the line back into view as the user comes back from the page it opened, once the page beneath is [settled]; gives what the tap on
 * the line calls before it opens that page. Under ADR 0047's profile, and after a rotation, what a page here shows goes while it is off the screen, and
 * comes back above the line: the list is drawn short at first, and then its line is pushed off the screen.
 */
@Composable
internal fun backAtTheLine(settled: Boolean, show: suspend () -> Unit): () -> Unit {
    var left by rememberSaveable { mutableStateOf(false) }
    var back by remember { mutableStateOf(false) }
    // Not at the tap itself, whose page is still settled: at the next start.
    LifecycleStartEffect(Unit) {
        if (left) back = true
        onStopOrDispose { }
    }
    LaunchedEffect(back, settled) {
        if (!back || !settled) return@LaunchedEffect
        // Once what came is laid out: the line has its place only then.
        withFrameNanos { }
        show()
        left = false
        back = false
    }
    return { left = true }
}
