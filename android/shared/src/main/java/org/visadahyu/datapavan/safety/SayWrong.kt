package org.visadahyu.datapavan.safety

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.shared.R
import org.visadahyu.datapavan.ui.isolateLtr

/** The build of Datapavan, as [versionsLine] names it: in English in every language, for the project's makers read it. */
enum class Edition(internal val words: String) {
    BASIC("Datapavan Basic"),
    PLAY("Datapavan Basic for Google Play"),
    ADVANCED("Datapavan Advanced"),
}

/**
 * The one line that whoever writes to the project may send with their own words, such as "Datapavan Advanced 0.3.0 (4), list 4, Android 15": the
 * build, its version and code, the number of the data pack in use ([list], left out where none could be read) and Android's version. Never the
 * phone's maker or model, an app, or anything that Datapavan found: it would say of the writer what the page leaves to them.
 */
fun versionsLine(edition: Edition, version: String, code: Long, list: Int?, android: String): String =
    listOfNotNull("${edition.words} $version ($code)", list?.let { "list $it" }, "Android $android").joinToString(", ")

/** Where one writes. The address is the one that SECURITY.md, docs/REVIEW.md and the releases' notes name, so that a changed copy's can be told from it. */
internal const val SAY_WRONG_MAIL = "security@datapavan.org"
internal const val SAY_WRONG_ISSUES = "github.com/visadahyu/datapavan/issues"

/** Where the privacy policy says what happens to such a mail: the page "Privacy" in the app is about the app, and says that nothing goes to the project. */
internal const val SAY_WRONG_PRIVACY = "datapavan.org/privacy"

/** A part of the page, in the order it is drawn. */
internal sealed interface WrongPart {
    data class Heading(@StringRes val words: Int) : WrongPart

    /** A paragraph, in bold where [strong], with the address that it names. */
    data class Line(@StringRes val words: Int, val strong: Boolean = false, val address: String? = null) : WrongPart

    /** One of the things that help the makers. */
    data class Point(@StringRes val words: Int) : WrongPart

    /** [versionsLine], on a line of its own. */
    data object Versions : WrongPart
}

/**
 * The page's parts, a list the JVM tests hold: it takes nothing, so it cannot say from where it was opened, which app that was about or what
 * Datapavan found. The words of care stand above everything that says where to write.
 */
internal val SAY_WRONG: List<WrongPart> = listOf(
    WrongPart.Line(R.string.say_wrong_sends_nothing),
    WrongPart.Line(R.string.say_wrong_not_here, strong = true),
    WrongPart.Line(R.string.say_wrong_elsewhere),
    WrongPart.Heading(R.string.say_wrong_helps),
    WrongPart.Point(R.string.say_wrong_said),
    WrongPart.Point(R.string.say_wrong_known),
    WrongPart.Point(R.string.say_wrong_app),
    WrongPart.Point(R.string.say_wrong_versions),
    WrongPart.Versions,
    WrongPart.Heading(R.string.say_wrong_where),
    WrongPart.Line(R.string.say_wrong_mail, address = SAY_WRONG_MAIL),
    WrongPart.Line(R.string.say_wrong_issue, address = SAY_WRONG_ISSUES),
    WrongPart.Line(R.string.say_wrong_answer, address = SAY_WRONG_PRIVACY),
)

/**
 * The line that leads to [SayWrongPage], the same on each page that shows what Datapavan found (0.3.0; ADR 0039, gate 7). Its subject is
 * Datapavan's mistake: "is something wrong here?" would be read as a question about the phone (ADR 0025).
 */
@Composable
fun SayWrongLine(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag("say-wrong")) { Text(stringResource(R.string.say_wrong_line)) }
}

/**
 * The page "If Datapavan is wrong", in both editions: what to write, where, and from which phone not to. Datapavan writes no report, opens no
 * other app and copies nothing here (ADR 0016, decision 4): no address is a link, and only [versionsLine] can be selected by hand. The page is
 * the same from everywhere and keeps nothing, so it stands under ADR 0047's profile too.
 *
 * [list] reads the number of the data pack in use, by the process's own reader and off the main thread. [modifier] leaves room for the system's
 * bars, for which each host has its own way.
 */
@Composable
fun SayWrongPage(edition: Edition, list: () -> Int?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val versions by produceState<String?>(null) { value = withContext(Dispatchers.IO) { versionsOf(context, edition, list) } }
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("say-wrong-page"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("say-wrong-back")) { Text(stringResource(R.string.say_wrong_back)) }
        Text(stringResource(R.string.say_wrong_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        val body = MaterialTheme.typography.bodyLarge
        for (part in SAY_WRONG) when (part) {
            is WrongPart.Heading -> Text(
                stringResource(part.words), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp).semantics { heading() },
            )
            is WrongPart.Line -> Text(
                if (part.address == null) stringResource(part.words) else stringResource(part.words, isolateLtr(part.address)),
                style = if (part.strong) body.copy(fontWeight = FontWeight.Bold) else body,
            )
            is WrongPart.Point -> Text("• " + stringResource(part.words), style = body)
            WrongPart.Versions -> versions?.let {
                SelectionContainer {
                    EnglishText(it, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.testTag("say-wrong-versions"))
                }
            }
        }
    }
}

/** [versionsLine] of the copy that runs. A pack that cannot be read leaves its number out, and the page stands. */
private fun versionsOf(context: Context, edition: Edition, list: () -> Int?): String {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val number = try {
        list()
    } catch (_: RuntimeException) {
        null
    }
    return versionsLine(edition, info.versionName.orEmpty(), info.longVersionCode, number, Build.VERSION.RELEASE)
}
