package org.visadahyu.datapavan.ui

import android.app.Activity
import android.app.LocaleManager
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import java.text.DateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Date
import java.util.Locale
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.Release
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.text.inLanguage

/** The appearance the user picked (ADR 0027, point 3). */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** The app's languages; [tag] is null for the system's. */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null), ENGLISH("en"), FRENCH("fr"), GERMAN("de"), SPANISH("es"), RUSSIAN("ru"), CHINESE("zh-CN"), ARABIC("ar"), PERSIAN("fa")
}

/**
 * The settings, in app-private storage that backups exclude like all of Datapavan's data. The language
 * is stored here only before Android 13; later versions keep it as the system's per-app language.
 */
class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(org.visadahyu.datapavan.safety.Stores.SETTINGS.name, Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = ThemeMode.entries.firstOrNull { it.name == prefs.getString(THEME, null) } ?: ThemeMode.SYSTEM
        set(value) = prefs.edit { putString(THEME, value.name) }

    var languageTag: String?
        get() = prefs.getString(LANGUAGE, null)
        set(value) = prefs.edit { if (value == null) remove(LANGUAGE) else putString(LANGUAGE, value) }

    private companion object {
        const val THEME = "theme"
        const val LANGUAGE = "language"
    }
}

/** Sets the language on every supported Android version (ADR 0027, point 3). */
object Languages {
    fun current(context: Context): AppLanguage {
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language
        } else {
            AppPreferences(context).languageTag
        }
        return AppLanguage.entries.firstOrNull { it.tag != null && it.tag == tag } ?: AppLanguage.SYSTEM
    }

    /** Android 13 and later recreate the activity themselves; before, it is recreated here. */
    fun set(activity: Activity, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            AppPreferences(activity).languageTag = language.tag
            activity.recreate()
        }
    }

    /** Before Android 13: the activity's context in the chosen language, for attachBaseContext. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = AppPreferences(base).languageTag ?: return base
        val configuration = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return base.createConfigurationContext(configuration)
    }
}

/** Whether the app is dark, given the choice and the system's. */
internal fun ThemeMode.isDark(systemDark: Boolean) = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** From Android 12 the system also knows the app's choice, so its own screens and bars follow it. */
internal fun applyNightMode(context: Context, mode: ThemeMode) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
        when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        },
    )
}

/** What the settings screen leads to. */
enum class SettingsPage { DATA_SOURCES, RECORD, OWN_COPY, PRIVACY, LICENCES, ABOUT }

/** Settings (ADR 0027, point 3): appearance, language, and the pages about the app itself. */
@Composable
internal fun SettingsScreen(
    theme: ThemeMode, insets: PaddingValues, onTheme: (ThemeMode) -> Unit, onPage: (SettingsPage) -> Unit, onSecond: (SecondRole) -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    val language = Languages.current(context)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        item {
            SectionTitle(R.string.settings_appearance)
            Choices(ThemeMode.entries, theme, { stringResource(themeName(it)) }, onPick = onTheme)
        }
        item {
            SectionTitle(R.string.settings_language)
            Choices(AppLanguage.entries, language, { languageName(it) }, { it.tag }) { choice ->
                if (choice != language) (context as? Activity)?.let { Languages.set(it, choice) }
            }
        }
        item {
            SectionTitle(R.string.screenshots_title)
            ScreenshotSetting()
        }
        item { HorizontalDivider() }
        item { ProfileSettings() }
        item { HorizontalDivider() }
        // Datapavan Advanced can be checked by a second phone and does not check (ADR 0071); second_ask leads here by the two names.
        if (BuildConfig.ADVANCED) {
            item {
                SectionTitle(R.string.section_device)
                SettingsRow(R.string.second_be_checked, "second-be-checked") { onSecond(SecondRole.CHECKED) }
            }
            item { HorizontalDivider() }
        }
        // Android's record of last use: not in Basic for Google Play, whose copy cannot have the permission (ADR 0060, decision 4).
        items(SettingsPage.entries.filter { it != SettingsPage.RECORD || !BuildConfig.PLAY }) { page ->
            SettingsRow(pageName(page), "settings-page-${page.name.lowercase()}") { onPage(page) }
        }
    }
}

/** A row that leads to a page. */
@Composable
private fun SettingsRow(@StringRes name: Int, tag: String, onClick: () -> Unit) {
    Text(
        stringResource(name),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(vertical = 12.dp),
    )
}

@Composable
private fun <T> Choices(
    options: List<T>,
    selected: T,
    name: @Composable (T) -> String,
    // A choice that names a language is read in that language's voice (the accessibility unit, part 2).
    language: (T) -> String? = { null },
    onPick: (T) -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = option == selected, onClick = { onPick(option) }, role = Role.RadioButton),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                // Marked with the language it names. TalkBack 17 still reads a choice row in the app's language (the
                // walk, 2026-11-23; docs/ACCESSIBILITY.md's known gaps); the mark is for screen readers that follow it.
                val own = language(option)
                if (own == null) {
                    Text(name(option), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                } else {
                    androidx.compose.material3.Text(inLanguage(name(option), own), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

/** Each language in its own words, so that a user who cannot read the current one still finds theirs. */
@Composable
private fun languageName(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM -> stringResource(R.string.settings_language_system)
    AppLanguage.ENGLISH -> isolate("English")
    AppLanguage.FRENCH -> isolate("Français")
    AppLanguage.GERMAN -> isolate("Deutsch")
    AppLanguage.SPANISH -> isolate("Español")
    AppLanguage.RUSSIAN -> isolate("Русский")
    AppLanguage.CHINESE -> isolate("简体中文")
    AppLanguage.ARABIC -> isolate("العربية")
    AppLanguage.PERSIAN -> isolate("فارسی")
}

@StringRes
private fun themeName(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

@StringRes
private fun pageName(page: SettingsPage) = when (page) {
    SettingsPage.DATA_SOURCES -> R.string.data_sources_title
    SettingsPage.RECORD -> R.string.record_page_title
    SettingsPage.OWN_COPY -> R.string.own_title
    SettingsPage.PRIVACY -> R.string.privacy_title
    SettingsPage.LICENCES -> R.string.licences_title
    SettingsPage.ABOUT -> R.string.about_title
}

/** A page of plain text: the privacy summary, or about. */
@Composable
internal fun TextPage(@StringRes title: Int, paragraphs: List<String>, insets: PaddingValues, onBack: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

/**
 * About (ADR 0027, point 3): the version and its date, the licence and the source, then where newer
 * versions are. The addresses are plain text in a fixed direction, without bidi marks, so that a copy of
 * one works in a browser's address bar; the button opens the website's download section in the browser,
 * and Datapavan itself still connects to nothing.
 */
@Composable
internal fun AboutPage(engineVersion: String, insets: PaddingValues, onBack: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val paragraphs = aboutParagraphs(engineVersion)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyLarge) }
        // The editions (ADR 0045), in a few calm lines, with no prompt.
        item {
            Text(stringResource(R.string.about_editions_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    when {
                        BuildConfig.PLAY -> R.string.about_editions_play
                        BuildConfig.ADVANCED -> R.string.about_editions_advanced
                        else -> R.string.about_editions_basic
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            // Both editions are previews until an independent review (ADR 0039 as amended for 0.2.0; the maintainer's
            // decision D1 of 2026-11-30), and say so in words.
            Text(stringResource(R.string.about_preview), style = MaterialTheme.typography.bodyLarge)
        }
        item {
            // Google Play updates its build of Basic, so it says nothing of newer versions and links the main page.
            if (!BuildConfig.PLAY) {
                Text(stringResource(R.string.about_updates_title), style = MaterialTheme.typography.titleMedium)
                // Advanced has the internet, for its apps' traffic only (ADR 0045, decision 4).
                val updates = if (BuildConfig.ADVANCED) R.string.about_updates_advanced else R.string.about_updates
                Text(stringResource(updates), style = MaterialTheme.typography.bodyLarge)
            }
            val address = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr)
            SelectionContainer {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(Release.WEBSITE, style = address)
                    if (!BuildConfig.PLAY) Text(Release.RELEASES, style = address)
                }
            }
            Text(stringResource(R.string.about_copy_hint), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = {
                val page = if (BuildConfig.PLAY) Release.homePage(locale) else Release.downloadPage(locale)
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
                } catch (_: ActivityNotFoundException) {
                    // No browser: the addresses above can still be copied.
                }
            }) { Text(stringResource(R.string.about_open_website)) }
        }
    }
}

/** This version's release date in the user's format, as the network period shows dates. */
internal fun releaseDateText(): String = try {
    val day = LocalDate.parse(Release.date)
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant()))
} catch (_: DateTimeParseException) {
    Release.date
}

/**
 * Every screen blocks screenshots and screen recordings (ADR 0040). A person who needs a screenshot to ask
 * for help allows it here for one minute; it is blocked again then, or when the app leaves the screen.
 */
@Composable
private fun ScreenshotSetting() {
    val lifted by ScreenProtection.lifted.collectAsState()
    // A live region only once the state has changed while the line is shown: a screen reader says the change, and not
    // the line each time the list brings it into view (the accessibility unit's part 2, the tools' review, 4).
    val first = remember { lifted }
    Text(
        stringResource(if (lifted) R.string.screenshots_allowed else R.string.screenshots_blocked),
        style = MaterialTheme.typography.bodyMedium,
        modifier = if (lifted != first) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
    )
    if (lifted) {
        OutlinedButton(onClick = ScreenProtection::protect) { Text(stringResource(R.string.screenshots_block)) }
    } else {
        OutlinedButton(onClick = ScreenProtection::lift) { Text(stringResource(R.string.screenshots_allow)) }
    }
}
