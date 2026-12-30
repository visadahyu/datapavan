package org.visadahyu.datapavan.network

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.activity.TrackerMarks
import org.visadahyu.datapavan.network.ask.MakerLetter
import org.visadahyu.datapavan.network.lock.Guarded
import org.visadahyu.datapavan.network.lock.LockGate
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.ui.AskMakerPage
import org.visadahyu.datapavan.network.ui.AskMakerScreen
import org.visadahyu.datapavan.network.ui.AskedApp
import org.visadahyu.datapavan.network.ui.NetworkTheme
import org.visadahyu.datapavan.network.ui.marksOf
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.ProtectedContent
import org.visadahyu.datapavan.safety.ScreenProtection
import org.visadahyu.datapavan.safety.SensitiveCopy

/**
 * "Ask the maker what was sent" (ADR 0068): from an app's page, a letter to the app's maker that the user sends. In the network process and behind Advanced's own lock, as
 * the page it is opened from. It sends nothing, looks nothing up and keeps nothing: the letter as the user changed it is in this screen's memory ([Draft]) and gone with
 * it, and is in no saved state, which Android can write down. Not there under ADR 0047's profile. Not exported.
 */
class AskMakerActivity : ComponentActivity() {
    /** What the screen holds over a turn of the phone, and no longer. */
    internal class Draft : ViewModel() {
        var page by mutableStateOf(AskMakerPage.BEFORE)
        var app by mutableStateOf<AskedApp?>(null)
        var letter by mutableStateOf<MakerLetter.Letter?>(null)
        var said by mutableStateOf<Int?>(null)
        var begun = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkProcess.ensure(this)
        val uid = intent.getIntExtra(EXTRA_UID, -1)
        if (uid < 0 || Profile.on(this)) {
            finish()
            return
        }
        // A screen reader says the window's title as it opens.
        setTitle(R.string.ask_title)
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        ScreenProtection.attach(this, screenshotsForTests = false)
        val draft = ViewModelProvider(this)[Draft::class.java]
        LockGate.guard(this) {
            setContent {
                NetworkTheme {
                    ProtectedContent {
                        Guarded {
                            Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }, color = MaterialTheme.colorScheme.background) {
                                val back = { if (draft.page == AskMakerPage.BEFORE) finish() else draft.page = AskMakerPage.BEFORE }
                                BackHandler(enabled = draft.page != AskMakerPage.BEFORE) { back() }
                                AskMakerScreen(
                                    draft.page, draft.app, draft.letter, draft.said,
                                    onBack = back,
                                    onPage = { draft.page = it },
                                    onBody = { draft.letter = draft.letter?.copy(body = it) },
                                    onMail = { draft.said = draft.letter?.let(::mail) },
                                    onCopy = {
                                        draft.letter?.let { SensitiveCopy.copy(this, getString(R.string.ask_letter_title), it.subject + "\n\n" + it.body, secret = true) }
                                        draft.said = R.string.ask_copied
                                    },
                                    onStore = { draft.said = draft.app?.let { store(it.packageName) } },
                                )
                            }
                        }
                    }
                }
            }
            if (!draft.begun) {
                draft.begun = true
                lifecycleScope.launch {
                    val (app, letter) = withContext(Dispatchers.IO) { read(applicationContext, uid) }
                    draft.app = app
                    draft.letter = letter
                }
            }
        }
    }

    /** Hands the letter to the user's mail app, with no address; what to say where none took it. */
    private fun mail(letter: MakerLetter.Letter): Int? = open(
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_SUBJECT, letter.subject).putExtra(Intent.EXTRA_TEXT, letter.body), R.string.ask_no_mail,
    )

    /** The app's page in the store it came from, or in any. */
    private fun store(packageName: String): Int? = open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")), R.string.ask_no_store)

    private fun open(intent: Intent, otherwise: Int): Int? = try {
        startActivity(intent)
        null
    } catch (e: ActivityNotFoundException) {
        otherwise
    }

    companion object {
        private const val EXTRA_UID = "uid"

        /** From the page of the app of [uid]. */
        internal fun intent(context: Context, uid: Int): Intent = Intent(context, AskMakerActivity::class.java).putExtra(EXTRA_UID, uid)

        /**
         * The app of [uid], what it was seen to contact in the days that the log keeps and in what the engine has in memory, and the letter that names it. Off the main
         * thread: the log opens day by day, and is not opened where the phone is locked.
         */
        private fun read(context: Context, uid: Int): Pair<AskedApp?, MakerLetter.Letter?> {
            val named = AppNames.of(context.packageManager, context.packageName).of(uid)
            val packageName = named.packages.firstOrNull() ?: return null to null
            NowActivity.loadTables(context)
            val log = ConnectionLog.of(context)
            val days = History.days(log.today(), log.retentionDays)
            // One list of hosts for each destination, so that a name and its address are marked as one; day by day, so that no more than one is in memory.
            val places = mutableSetOf<Set<String>>()
            val kept = mutableSetOf<Int>()
            var read = 0
            for (day in days) {
                val entries = log.read(day)?.let { History.day(day, it, uid, named.installedAt).entries } ?: continue
                if (entries.isNotEmpty()) read++
                for (entry in entries) {
                    MakerLetter.hosts(listOf(entry)).takeIf { it.isNotEmpty() }?.let(places::add)
                    if (!entry.blocked && !entry.cut) kept += entry.proxy?.trackers.orEmpty()
                }
            }
            if (NetworkVpnService.running.value) {
                Snapshot.parse(Engine.nativeActivity())?.apps?.find { it.uid == uid }?.destinations.orEmpty()
                    .filter { place -> place.bytes.any { it > 0 } }.mapTo(places) { NowActivity.hostsOf(it).toSet() }
            }
            val matches = places.flatten().distinct().chunked(NowActivity.TRACKERS_KEPT).fold(emptyMap<String, List<TrackerMarks.Match>>()) { all, part ->
                all + NowActivity.matchTrackers(part)
            }
            val group = NowActivity.groupOf(context.packageManager, named.packages)
            val marks = places.map { marksOf(it.toList(), group, matches, NowActivity.companies) } + listOf(marksOf(emptyList(), group, matches, NowActivity.companies, kept.toList()))
            val services = MakerLetter.services(marks)
            val text = try {
                DataPackStore.read(context, NetworkPacks).text(MakerLetter.PATH)
            } catch (e: RuntimeException) {
                null
            }
            val app = AskedApp(named.label ?: packageName, packageName, services, days = if (read > 0) days.size else 0)
            return app to MakerLetter.of(text, app.label, packageName, services)
        }
    }
}
