package org.visadahyu.datapavan.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.visadahyu.datapavan.BuildConfig
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppSigning
import org.visadahyu.datapavan.audit.SignatureVerdict
import org.visadahyu.datapavan.safety.HostCheck
import org.visadahyu.datapavan.safety.HostReading
import org.visadahyu.datapavan.safety.SayWrongLine
import org.visadahyu.datapavan.safety.ScreenWatch
import org.visadahyu.datapavan.text.inAppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Whether this copy of Datapavan is genuine (ADR 0024): its own signing key, judged against its
 * own entry in `data/app-signers` like any other app, and whether it asks for what its edition never
 * asks for: the internet in Basic; the camera, microphone, location, contacts, messages or call log in
 * Advanced, which has the internet for its apps' traffic (ADR 0045, decision 4; review b2 of W5's second
 * part, fresh, M0: Advanced's genuine copy was told it was not). Both are a speed bump only, since a
 * forger controls this screen too; the screen says that the real check compares the key from outside.
 */
@Composable
internal fun OwnCopyScreen(signing: AppSigning?, verdict: SignatureVerdict?, insets: PaddingValues, held: Held, onBack: () -> Unit, onWrong: () -> Unit) {
    val context = LocalContext.current
    val requested = remember { requestedPermissions(context) }
    val refused = asksForWhatItNever(requested, neverRequested())
    // Advanced also compares the whole list with its build's allowlist; Basic keeps its own check line.
    val beyond = BuildConfig.ADVANCED && asksBeyond(requested, allowedPermissions())
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(insets),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.own_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        }
        item {
            Text(
                // ADR 0045 decision 4's sentence, in both editions from 0.2.0 (the maintainer, 2026-11-18).
                stringResource(R.string.own_teach_advanced),
                style = MaterialTheme.typography.bodyLarge,
            )
            // The sentence on the grant over USB, which comes with it in 0.3.0 (ADR 0060, "Settled by the maintainer", item 1); not in the build for
            // Google Play, which has neither the permission nor the guide.
            if (teachesUsb(BuildConfig.PLAY)) Text(stringResource(R.string.own_teach_usb), style = MaterialTheme.typography.bodyLarge)
        }
        item {
            val check = when {
                BuildConfig.ADVANCED && refused -> R.string.own_permissions_present_advanced
                beyond -> R.string.own_permissions_extra
                BuildConfig.ADVANCED -> R.string.own_permissions_none_advanced
                refused -> R.string.own_internet_present
                else -> R.string.own_internet_none
            }
            Text(
                stringResource(check),
                style = MaterialTheme.typography.bodyMedium,
                color = if (refused || beyond) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        item {
            SectionTitle(R.string.own_key_label)
            SelectionContainer {
                TextAsIs(
                    signing?.current?.joinToString("\n") { fingerprint(it) } ?: stringResource(R.string.own_key_unknown),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                )
            }
        }
        if (signing != null) item {
            Text(
                when {
                    signing.debug -> stringResource(R.string.own_debug)
                    // The same rules as for any app (ADR 0049, decision 3): a key that leaked confirms nothing.
                    verdict is SignatureVerdict.Compromised -> stringResource(R.string.own_compromised, verdict.since)
                    verdict is SignatureVerdict.Genuine -> stringResource(R.string.own_genuine)
                    verdict is SignatureVerdict.Modified || verdict is SignatureVerdict.UnknownKey -> stringResource(R.string.own_not_genuine)
                    else -> stringResource(R.string.own_no_record)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            // After a key change, until the data or the app is updated (ADR 0049, decision 3, "The transition").
            if (!signing.debug && verdict is SignatureVerdict.Genuine && verdict.pastKeyOnly) {
                Text(stringResource(R.string.own_past_key), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { RecordSection(held) }
        item { HostSection(held) }
        item { Note(stringResource(R.string.own_updates)) }
        item { Note(stringResource(R.string.own_limit)) }
        item { SayWrongLine(onWrong) }
    }
}

/**
 * ADR 0040 decision 4's calm signals about where this copy runs (W9's threat model's fixes, M8): a debugger, an app
 * cloner that runs it inside itself, hooking frameworks' traces, and the screen recorded or in a screenshot, each in
 * words as a sign, never as proof, with what it means for what the app shows; and, as a plain fact, an Android profile
 * or user other than the phone's first, in which the audit sees only that space's apps (the audit's J12; ADR 0047,
 * decision 8). Each process reads its own: in Advanced the network part answers for itself while it runs. Read again
 * each time the page opens, or at "Look again"; nothing locks and nothing is kept or sent. Back from the page over this one, what was read
 * ([held]) stands.
 */
@Composable
private fun HostSection(held: Held) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    val reading by produceState(held.host, round) {
        if (round == 0 && held.host != null) return@produceState
        value = null
        held.host = null
        value = withContext(Dispatchers.IO) { HostCheck.read(context.applicationContext) }
        held.host = value
    }
    var waited by remember(round) { mutableStateOf(round == 0 && held.waited) }
    LaunchedEffect(round) {
        if (BuildConfig.ADVANCED && !waited) {
            held.waited = false
            HostCheck.askNetwork(context.applicationContext)
            delay(NETWORK_ANSWER_MS)
            waited = true
            held.waited = true
        }
    }
    val network by HostCheck.network.collectAsState()
    val recording by ScreenWatch.recording.collectAsState()
    val screenshots by ScreenWatch.screenshots.collectAsState()
    Column(Modifier.testTag("own-host"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(R.string.own_host_title)
        Text(stringResource(R.string.own_host_intro), style = MaterialTheme.typography.bodyMedium)
        if (remember { HostCheck.inOtherSpace(context) }) Text(stringResource(R.string.own_host_profile), style = MaterialTheme.typography.bodyMedium)
        reading?.let { Signals(it, "own-host-audit") }
        if (recording) Text(stringResource(R.string.own_host_recording), style = MaterialTheme.typography.bodyMedium)
        if (screenshots > 0) {
            Text(pluralStringResource(R.plurals.own_host_screenshots, screenshots, screenshots), style = MaterialTheme.typography.bodyMedium)
        }
        if (BuildConfig.ADVANCED) {
            Column(Modifier.testTag("own-host-network"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.own_host_network), style = MaterialTheme.typography.titleSmall)
                when (val part = network) {
                    is HostCheck.Network.Read -> {
                        Signals(part.reading, "own-host-network-read")
                        // The network part's screens' screenshots, which its process counts (review O m3).
                        val counted = part.reading.screenshots
                        if (counted > 0) {
                            Text(
                                pluralStringResource(R.plurals.own_host_network_screenshots, counted, counted),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    HostCheck.Network.NotRunning -> Text(stringResource(R.string.own_host_network_off), style = MaterialTheme.typography.bodyMedium)
                    HostCheck.Network.NotRead -> Text(stringResource(R.string.own_host_network_unread), style = MaterialTheme.typography.bodyMedium)
                    is HostCheck.Network.Asked, HostCheck.Network.Unknown -> Text(
                        stringResource(if (waited) R.string.own_host_network_silent else R.string.own_host_network_waiting),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        TextButton(onClick = { round += 1 }, modifier = Modifier.testTag("own-host-again")) { Text(stringResource(R.string.own_host_again)) }
    }
}

/** What each signal says, with the list of what showed it. */
private fun signalTexts(reading: HostReading): List<Pair<List<String>, Int>> = listOf(
    reading.debugger to R.string.own_host_debugger,
    reading.cloner to R.string.own_host_cloner,
    reading.hooks to R.string.own_host_hooks,
)

/** One process's signals, each with what showed it, or that none was found. */
@Composable
private fun Signals(reading: HostReading, tag: String) {
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (reading.clear) Text(stringResource(R.string.own_host_none), style = MaterialTheme.typography.bodyMedium)
        for (signal in signalTexts(reading)) {
            if (signal.first.isEmpty()) continue
            Text(stringResource(signal.second), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            val evidence = signal.first.joinToString("; ")
            // Shown and copied as found; said with its label in the app's language and the evidence in the phone's, as
            // the other texts are (W9 part 4, round B's TalkBack walk: the translated label was said in the phone's voice).
            val spoken = stringResource(R.string.own_host_seen, isolateLtr(evidence))
            val language = stringResource(R.string.text_language)
            SelectionContainer {
                TextAsIs(
                    stringResource(R.string.own_host_seen, evidence),
                    modifier = Modifier.clearAndSetSemantics { text = inAppLanguage(spoken, language) },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                )
            }
        }
    }
}

/** How long the page waits for the network part's answer before it says that none came. */
private const val NETWORK_ANSWER_MS = 3_000L

/**
 * A certificate's SHA-256 as AppVerifier shows it, upper case in pairs separated by colons, with eight
 * pairs on each line so that no pair breaks.
 */
internal fun fingerprint(sha256: String): String =
    sha256.uppercase(Locale.ROOT).chunked(2).chunked(8).joinToString(":\n") { it.joinToString(":") }

/** What this edition never asks for, the build's own list: its build fails if anything adds one of them. */
internal fun neverRequested(): List<String> = BuildConfig.NEVER_REQUESTED.split(',').filter { it.isNotEmpty() }

/** All this edition may ask for, the build's allowlist, which its build checks the manifest against. */
internal fun allowedPermissions(): List<String> = BuildConfig.ALLOWED_PERMISSIONS.split(',').filter { it.isNotEmpty() }

/** Whether the sentence on the grant over USB is said: in no build for Google Play ([play]), as the page about the record is in none. */
internal fun teachesUsb(play: Boolean): Boolean = !play

/** Whether `requested` asks for any permission beyond `allowed`, as a repackaged copy that adds one would. */
internal fun asksBeyond(requested: Collection<String>, allowed: Collection<String>): Boolean =
    requested.any { it !in allowed }

/** Whether `requested`, the permissions a copy's manifest asks for, holds any of `never`. */
internal fun asksForWhatItNever(requested: Collection<String>, never: Collection<String>): Boolean =
    requested.any { it in never }

/** The permissions this copy's manifest asks for. */
private fun requestedPermissions(context: Context): List<String> {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
    }
    return info.requestedPermissions?.toList().orEmpty()
}
