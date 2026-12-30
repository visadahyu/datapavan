package org.visadahyu.datapavan.network

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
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
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.visadahyu.datapavan.datapack.DataPackStore
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.activity.History
import org.visadahyu.datapavan.network.activity.Snapshot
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

        /** The look through the days ended with nothing to show: the app is gone, or the tables did not load. */
        var failed by mutableStateOf(false)
        private var begun = false

        /** Looks through the days, once, and in this holder's own scope: a turn of the phone does not end it, and leaving the screen does. */
        fun begin(context: Context, uid: Int) {
            if (begun) return
            begun = true
            viewModelScope.launch {
                val read = withContext(Dispatchers.IO) { read(context, uid) }
                app = read?.first
                letter = read?.second
                failed = read == null
            }
        }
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
                                    draft.page, draft.app, draft.failed, draft.letter, draft.said,
                                    onBack = back,
                                    onPage = { draft.page = it },
                                    onSubject = { draft.letter = draft.letter?.copy(subject = it.replace('\n', ' ')) },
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
            draft.begin(applicationContext, uid)
        }
    }

    /** Hands the letter to the user's mail app, with no address; what to say where none took it. */
    private fun mail(letter: MakerLetter.Letter): Int? = open(
        Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).putExtra(Intent.EXTRA_SUBJECT, letter.subject).putExtra(Intent.EXTRA_TEXT, letter.body), R.string.ask_no_mail,
    )

    /** The app's page in the store it came from, or in any. */
    private fun store(packageName: String): Int? = open(Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()), R.string.ask_no_store)

    /** In a task of its own: in this one, the mail app's page would show in Datapavan's picture among the recent apps, and behind its icon before the lock. */
    private fun open(intent: Intent, otherwise: Int): Int? = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: ActivityNotFoundException) {
        otherwise
    }

    companion object {
        private const val EXTRA_UID = "uid"

        /** From the page of the app of [uid]. */
        internal fun intent(context: Context, uid: Int): Intent = Intent(context, AskMakerActivity::class.java).putExtra(EXTRA_UID, uid)

        /**
         * The app of [uid], what it was seen to contact in the days that the log keeps and in what the engine has in memory, and the letter that names it; null where
         * the app is gone or the tables did not load, which is not the same as nothing found. Off the main thread: the log opens day by day, this app's records
         * alone, and is not opened where the phone is locked.
         */
        private suspend fun read(context: Context, uid: Int): Pair<AskedApp, MakerLetter.Letter?>? {
            val named = AppNames.of(context.packageManager, context.packageName).of(uid)
            // Several packages can share a UID, all of one maker: one of them, by its own name.
            val packageName = named.packages.firstOrNull() ?: return null
            val label = AppNames.label(context.packageManager, packageName) ?: packageName
            NowActivity.loadTables(context)
            val list = NowActivity.trackerList() ?: return null
            val log = ConnectionLog.of(context)
            val days = History.days(log.today(), log.retentionDays)
            var closed = 0
            val entries = days.flatMap { day ->
                currentCoroutineContext().ensureActive()
                val records = log.readOf(day, uid)
                if (records == null) closed++
                History.day(day, records.orEmpty(), uid, named.installedAt).entries
            }
            val memory = NetworkVpnService.running.value
            val now = if (memory) Snapshot.parse(Engine.nativeActivity())?.apps?.find { it.uid == uid }?.destinations.orEmpty() else emptyList()
            val seen = MakerLetter.contacted(entries, now)
            val matches = list.matching(seen.places.flatten().distinct()).mapValues { MakerLetter.certain(it.value) }
            val group = NowActivity.groupOf(context.packageManager, named.packages)
            val marks = seen.places.map { marksOf(it, group, matches, NowActivity.companies) } + listOf(marksOf(emptyList(), group, matches, NowActivity.companies, MakerLetter.certain(seen.kept).toList()))
            val services = MakerLetter.services(marks)
            val text = try {
                DataPackStore.read(context, NetworkPacks).text(MakerLetter.PATH)
            } catch (e: RuntimeException) {
                null
            }
            val app = AskedApp(label, services, MakerLetter.Looked(days.size, closed, memory, seen.untold), packageName, named.packages)
            return app to MakerLetter.of(text, label, packageName, services)
        }
    }
}
