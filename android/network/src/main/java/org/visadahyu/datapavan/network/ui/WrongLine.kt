package org.visadahyu.datapavan.network.ui

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import org.visadahyu.datapavan.network.SayWrongActivity
import org.visadahyu.datapavan.safety.SayWrongLine

/** The line "Did Datapavan get something wrong?" on the network part's pages ([SayWrongLine]), which opens the page in an activity of its own. */
@Composable
internal fun WrongLine() {
    val context = LocalContext.current
    SayWrongLine { openSayWrong(context) }
}

/** Opens the page, with nothing of where from: the intent names the screen and carries nothing. */
internal fun openSayWrong(context: Context) = context.startActivity(Intent(context, SayWrongActivity::class.java))
