package org.visadahyu.datapavan

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import java.io.FileDescriptor
import java.io.PrintWriter
import org.visadahyu.datapavan.audit.AuditProcess
import org.visadahyu.datapavan.core.NativeCore
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.setup.Setup
import org.visadahyu.datapavan.ui.AndroidLabels
import org.visadahyu.datapavan.ui.AppPreferences
import org.visadahyu.datapavan.ui.DatapavanApp
import org.visadahyu.datapavan.ui.DatapavanTheme
import org.visadahyu.datapavan.ui.Languages
import org.visadahyu.datapavan.ui.LabelsLab
import org.visadahyu.datapavan.ui.LaunchTarget
import org.visadahyu.datapavan.ui.LocalAndroidLabels
import org.visadahyu.datapavan.ui.ThemeMode
import org.visadahyu.datapavan.ui.applyNightMode
import org.visadahyu.datapavan.ui.isDark
import org.visadahyu.datapavan.verifier.VerifierDump

class MainActivity : ComponentActivity() {
    /** The screen a launcher shortcut asked for, until the app has opened it (ui/Shortcuts.kt). */
    private val launch = mutableStateOf<LaunchTarget?>(null)

    /** Before Android 13, the language chosen in the settings (ADR 0027). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Languages.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ADR 0047's profile and a wipe left unfinished, before anything is read (W9, part 1).
        AuditProcess.ensure(this)
        val preferences = AppPreferences(this)
        edgeToEdge(preferences.theme)
        val engineVersion = NativeCore.version()
        // Debug builds only: the end and length of the usage period, so that a cycle of Settings'
        // data-usage screen can be compared (scripts/compare-usage.sh). Release builds always read the
        // last 30 or 7 days up to now.
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val usageUntil = intent.getLongExtra(EXTRA_USAGE_UNTIL, 0).takeIf { debuggable && it > 0 }
        val usageDays = intent.getIntExtra(EXTRA_USAGE_DAYS, 0).takeIf { debuggable && it > 0 }
        // Debug builds only: a screen opened directly for scripts/talkback-walk.sh, which cannot scroll to the way in
        // while TalkBack keeps its focus in a list. Release builds never read it.
        val testScreen = intent.getStringExtra(EXTRA_TEST_SCREEN).takeIf { debuggable && savedInstanceState == null }
        // Every screen is protected (ADR 0040). Debug builds may keep it off for the screenshots of
        // scripts/screenshots.sh, never release builds.
        ScreenProtection.attach(this, screenshotsForTests = debuggable && intent.getBooleanExtra(EXTRA_SCREENSHOTS, false))
        // An activity restored after a rotation or a language change keeps the screen it showed.
        if (savedInstanceState == null) launch.value = LaunchTarget.of(intent.action)
        // Datapavan Advanced's first start: its onboarding, in the network part, until it has run to its end (W9, part 2).
        // Basic keeps its own first screen.
        if (savedInstanceState == null && testScreen == null && Profile.advanced(this) && !Setup.done(this)) {
            try {
                startActivity(Intent().setClassName(this, Setup.ONBOARDING_CLASS))
            } catch (e: android.content.ActivityNotFoundException) {
                // Not in this build.
            }
        }
        setContent {
            var theme by remember { mutableStateOf(preferences.theme) }
            // Android's own labels, read from the phone once for this screen's languages (ADR 0054).
            val locales = LocalConfiguration.current.locales
            val labels = remember(locales) { AndroidLabels.of(this) }
            DatapavanTheme(theme) {
                ProtectedContent {
                    CompositionLocalProvider(LocalAndroidLabels provides labels) {
                        DatapavanApp(
                            engineVersion = engineVersion, usageUntil = usageUntil, usageDays = usageDays, theme = theme,
                            launch = launch.value, onLaunched = { launch.value = null }, testScreen = testScreen,
                            onTheme = {
                                theme = it
                                preferences.theme = it
                                edgeToEdge(it)
                                applyNightMode(this, it)
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * Launchers start a shortcut in a fresh task, so this runs only when another app sends one of the
     * shortcuts' actions to a running Datapavan.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        LaunchTarget.of(intent.action)?.let { launch.value = it }
    }

    /**
     * Debug builds only, for scripts/verify-labels.sh and the coordinator's reading of a maker's names (ADR 0054):
     * `adb shell dumpsys activity org.visadahyu.datapavan/.MainActivity labels-read` and `labels-find`, in
     * [LabelsLab]; and for scripts/verify-second-phone.sh and verify-second-memory.sh the check from a second phone (ADR 0071) beside its pages,
     * `verifier-ask` and the others, in [VerifierDump]. Release builds carry neither. Every other dump is Android's own.
     */
    override fun dump(prefix: String, fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && args?.firstOrNull()?.startsWith("labels-") == true) {
            LabelsLab.dump(this, args.toList(), writer)
            return
        }
        if (debuggable && args?.firstOrNull()?.startsWith("verifier-") == true) {
            VerifierDump.dump(this, args.toList(), writer)
            return
        }
        super.dump(prefix, fd, writer, args)
    }

    /** The system bars' icons in the colours of the chosen appearance. */
    private fun edgeToEdge(mode: ThemeMode) {
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (mode.isDark(systemDark)) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private companion object {
        const val EXTRA_USAGE_UNTIL = "usage_until"
        const val EXTRA_USAGE_DAYS = "usage_days"
        const val EXTRA_SCREENSHOTS = "screenshots_for_tests"

        /** Debug builds only: settings[:page], review, journal, app:package or check:package (scripts/talkback-walk.sh). */
        const val EXTRA_TEST_SCREEN = "screen_for_tests"
    }
}
