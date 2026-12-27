package org.visadahyu.datapavan.network.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import org.visadahyu.datapavan.network.Engine
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.network.summary.Summary
import org.visadahyu.datapavan.network.summary.SummaryNotice
import org.visadahyu.datapavan.network.tiles.TileModel
import org.visadahyu.datapavan.network.tiles.Tiles
import org.visadahyu.datapavan.safety.Profile

/**
 * What the home-screen widget shows (ADR 0046, decision 2 (b)): the network part's [state], and while it runs the summary's [line], the same counts
 * and sizes, with no app's name, no destination, no mark and no colour. Both null is the app's mark alone, as under ADR 0047's profile and
 * before its question is answered.
 */
internal data class WidgetView(val state: TileModel.Subtitle? = null, val line: Summary.Line? = null) {
    companion object {
        /** By the tile's own rules, on an unlocked phone: a home screen shows on no other. */
        fun of(facts: TileModel.Facts): WidgetView {
            if (facts.profile || !facts.answered) return WidgetView()
            return when (val said = TileModel.network(facts.copy(locked = false)).subtitle) {
                is TileModel.Subtitle.Counts -> WidgetView(TileModel.Subtitle.On, said.line)
                else -> WidgetView(said)
            }
        }
    }
}

/**
 * The widget's drawing, by `RemoteViews`, in the network process. While the tunnel runs it is looked at every five minutes with the screen on, and
 * once as the screen comes on; it is drawn anew where its words changed, and nothing of it runs while none is placed. No alarm and no period of
 * Android's: nothing here wakes the phone.
 */
internal object Widget {
    /** ADR 0046's table: at most every five minutes. */
    const val EVERY_MS = 5 * 60_000L

    /** The number of the widget's own way to "Now", beside those of the notices. */
    private const val OPENS = 7_303

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var running: Runnable? = null

    /** What the widgets show: the state's words and the counts'. */
    private var shown: Pair<String?, String?>? = null

    /** The tunnel began. Main thread. */
    fun start(service: Context) {
        val context = service.applicationContext
        running?.let(main::removeCallbacks)
        running = object : Runnable {
            override fun run() {
                if (NetworkProcess.screen.value.on) draw(context)
                main.postDelayed(this, EVERY_MS)
            }
        }.also(main::post)
    }

    /** The tunnel stopped: the widget says so. Main thread. */
    fun stop(service: Context) {
        running?.let(main::removeCallbacks)
        running = null
        draw(service.applicationContext)
    }

    /** The screen came on. */
    fun again(context: Context) {
        if (running != null) main.post { draw(context) }
    }

    /**
     * Brings the widget into line with ADR 0047's profile, at the process's start and at each change of the switch: offered only once its question is
     * answered with "No". Else its provider is disabled, so that none can be added; one that is placed shows the app's mark alone first, and only
     * the user can take it off the home screen.
     */
    fun follow(context: Context) {
        val offered = Profile.value(context).let { Steps.answered(it) } && !Profile.on(context)
        if (!offered) draw(context)
        val (component, packages) = ComponentName(context, NowWidget::class.java) to context.packageManager
        val wanted = if (offered) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (packages.getComponentEnabledSetting(component) != wanted) packages.setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)
        if (offered) draw(context)
    }

    /** Draws every widget that is placed, where its words changed or [again]. Any thread. */
    @Synchronized
    fun draw(context: Context, again: Boolean = false) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val placed = manager.getAppWidgetIds(ComponentName(context, NowWidget::class.java))
        if (placed.isEmpty()) {
            shown = null
            return
        }
        val view = WidgetView.of(facts(context))
        val texts = view.state?.let { Tiles.subtitle(context, it) } to view.line?.let { SummaryNotice.words(context, it) }
        if (texts == shown && !again) return
        manager.updateAppWidget(placed, views(context, texts))
        shown = texts
    }

    /** What the tile's rules read, the engine's memory only where a count may show. */
    private fun facts(context: Context): TileModel.Facts {
        val running = NetworkVpnService.running.value
        val (profile, answered) = Profile.on(context) to Steps.answered(Profile.value(context))
        val now = System.currentTimeMillis()
        val counts = running && !profile && answered
        return TileModel.Facts(
            running = running,
            locked = false,
            profile = profile,
            answered = answered,
            offSinceRestart = TunnelState.offSinceRestart(context, running),
            line = if (counts) Snapshot.parse(Engine.nativeActivity())?.let { Summary.line(it, now, Owners.asks, NetworkVpnService.outsideUntil) } else null,
            blockingOn = false,
            pausedUntil = null,
            now = now,
        )
    }

    private fun views(context: Context, texts: Pair<String?, String?>) = RemoteViews(context.packageName, R.layout.widget_now).apply {
        fun say(id: Int, text: String?) {
            setTextViewText(id, text.orEmpty())
            setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
        }
        say(R.id.widget_state, texts.first)
        say(R.id.widget_counts, texts.second)
        // "Now", behind Advanced's own lock, as the summary opens it; the mark alone opens nothing, not what it opened before either.
        val open = NowActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).takeIf { texts.first != null }
            ?.let { PendingIntent.getActivity(context, OPENS, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        setOnClickPendingIntent(R.id.widget, open)
    }
}

/**
 * The widget's receiver, exported as widget receivers are (ADR 0034; ADR 0046, decision 2 (b)): Android calls it as a widget is placed, after a
 * restart and after an update of Advanced. **It reads nothing of the intent,** whoever sent it, and only draws Advanced's own numbers on its own widgets.
 */
class NowWidget : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NetworkProcess.ensure(context)
        Widget.draw(context.applicationContext, again = true)
    }
}
