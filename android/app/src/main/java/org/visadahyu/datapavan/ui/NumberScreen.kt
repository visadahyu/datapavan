package org.visadahyu.datapavan.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.Release
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** The page's copy on the website, which gives its sources, in the language of the app's own text ([tag], text_language). */
internal fun numberPageAddress(tag: String): String =
    Release.homePage(Locale.forLanguageTag(tag)).removePrefix("https://") + "your-number/"

/** One part of a section of [NUMBER_SECTIONS]. */
internal sealed interface NumberPart {
    data class Paragraph(@StringRes val text: Int) : NumberPart

    /** A line of a list. */
    data class Item(@StringRes val text: Int) : NumberPart

    /** A messenger's own help page on its second step, by the messenger's [name]. */
    data class HelpPage(val name: String, val address: String) : NumberPart

    /** Android's security settings, where the SIM's PIN is set. */
    data object SecuritySettings : NumberPart

    /** When the messengers' help pages were last read. */
    data class ReadOn(@StringRes val text: Int, val date: String) : NumberPart
}

internal data class NumberSection(@StringRes val title: Int, val parts: List<NumberPart>)

/** The day the messengers' help pages were read for the texts below (docs/YOUR-NUMBER.md). */
internal const val HELP_PAGES_READ = "2026-12-23"

/**
 * "Your number and your SIM" (ADR 0050, decision 3): what a code by SMS proves and what to use in its place, each
 * messenger's own second step, a PIN for the SIM, and what an operator and a SIM can and cannot do. Static text, the same
 * for everyone: it reads nothing, names no country and no operator, and chooses nothing from the SIM, the location or the
 * language (ADR 0047). A link opens in the user's browser, at a tap; Datapavan Basic has no Internet permission.
 *
 * docs/YOUR-NUMBER.md is its record: the source of every claim and the day it was read. The website shows the same page
 * from these strings, in this order (scripts/number-page.py, which reads this list and holds it to the record).
 */
internal val NUMBER_SECTIONS = listOf(
    NumberSection(R.string.number_codes_title, listOf(NumberPart.Paragraph(R.string.number_codes_body))),
    NumberSection(
        R.string.number_instead_title,
        listOf(
            NumberPart.Paragraph(R.string.number_instead_body),
            NumberPart.Item(R.string.number_instead_passkey),
            NumberPart.Item(R.string.number_instead_app),
            NumberPart.Item(R.string.number_instead_sms),
            NumberPart.Paragraph(R.string.number_instead_after),
        ),
    ),
    NumberSection(
        R.string.number_messengers_title,
        listOf(
            NumberPart.Paragraph(R.string.number_messengers_body),
            NumberPart.Item(R.string.number_telegram),
            NumberPart.HelpPage("Telegram", "https://telegram.org/faq#q-how-does-2-step-verification-work"),
            NumberPart.Item(R.string.number_whatsapp),
            NumberPart.HelpPage("WhatsApp", "https://faq.whatsapp.com/1920866721452534"),
            NumberPart.Item(R.string.number_signal),
            NumberPart.HelpPage("Signal", "https://support.signal.org/hc/en-us/articles/360007059792-Signal-PIN"),
            NumberPart.Paragraph(R.string.number_messengers_other),
            NumberPart.ReadOn(R.string.number_messengers_read, HELP_PAGES_READ),
        ),
    ),
    NumberSection(
        R.string.number_accounts_title,
        listOf(
            NumberPart.Item(R.string.number_accounts_recovery),
            NumberPart.Item(R.string.number_accounts_never),
            NumberPart.Item(R.string.number_accounts_operator),
        ),
    ),
    NumberSection(
        R.string.number_pin_title,
        listOf(
            NumberPart.Paragraph(R.string.number_pin_body),
            NumberPart.Paragraph(R.string.number_pin_where),
            NumberPart.Paragraph(R.string.number_pin_care),
            NumberPart.Paragraph(R.string.number_pin_after),
            NumberPart.SecuritySettings,
        ),
    ),
    NumberSection(
        R.string.number_can_title,
        listOf(
            NumberPart.Item(R.string.number_can_cell),
            NumberPart.Item(R.string.number_can_sms),
            NumberPart.Item(R.string.number_can_copy),
            NumberPart.Item(R.string.number_can_update),
            NumberPart.Item(R.string.number_can_commands),
        ),
    ),
    NumberSection(
        R.string.number_cannot_title,
        listOf(NumberPart.Item(R.string.number_cannot_read), NumberPart.Item(R.string.number_cannot_call)),
    ),
    NumberSection(
        R.string.number_signs_title,
        listOf(
            NumberPart.Item(R.string.number_signs_signal),
            NumberPart.Item(R.string.number_signs_airplane),
            NumberPart.Paragraph(R.string.number_signs_limits),
        ),
    ),
)

@Composable
internal fun NumberScreen(insets: PaddingValues, onBack: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets).testTag("number-page"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.number_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.number_intro), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
        }
        items(NUMBER_SECTIONS) { section ->
            Column(Modifier.testTag("number-section"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(section.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                section.parts.forEach { NumberPartView(it) }
            }
        }
        item {
            val address = numberPageAddress(stringResource(R.string.text_language))
            Text(stringResource(R.string.number_sources, isolateLtr(address)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun NumberPartView(part: NumberPart) {
    val context = LocalContext.current
    when (part) {
        is NumberPart.Paragraph -> Text(stringResource(part.text), style = MaterialTheme.typography.bodyLarge)
        is NumberPart.Item -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The mark of a list's line, which a screen reader leaves out.
            Text("•", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.clearAndSetSemantics {})
            Text(stringResource(part.text), style = MaterialTheme.typography.bodyLarge)
        }
        is NumberPart.HelpPage -> TextButton(onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, part.address.toUri()))
            } catch (_: ActivityNotFoundException) {
                // No browser: the text above says where the setting is.
            }
        }) { Text(stringResource(R.string.number_help_page, isolateLtr(part.name))) }
        NumberPart.SecuritySettings -> TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }) {
            Text(stringResource(R.string.action_security_settings))
        }
        is NumberPart.ReadOn -> {
            val day = Date.from(LocalDate.parse(part.date).atStartOfDay(ZoneId.systemDefault()).toInstant())
            Text(stringResource(part.text, isolate(DateFormat.getDateInstance(DateFormat.MEDIUM).format(day))), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
