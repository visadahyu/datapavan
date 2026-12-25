package org.visadahyu.datapavan.network.summary

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import org.visadahyu.datapavan.network.Engine
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.activity.Snapshot
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.setup.Setup

/**
 * ADR 0046 (a)'s summary notification (W9, part 2), posted by the running tunnel: on a channel of its own, low
 * importance, silent, no badge, hidden on the lock screen (`VISIBILITY_SECRET`), local only (`FLAG_LOCAL_ONLY`, which
 * Wear OS's bridge honours: not sent to a paired Wear OS watch), computed on the phone from the engine's memory alone,
 * never naming an app or a destination, and kept nowhere by Datapavan (Android's notification history, where the user
 * turned it on, keeps it 24 hours, as it keeps every notification). Only after onboarding's
 * question was answered "No" with the summary on, never under ADR 0047's profile, and only where Android lets
 * notifications show ([Steps.summaryShown]) and the apps' states are known ([Summary.line]). A tap opens "Now", behind Advanced's own lock. Read again each minute
 * while the screen is on and at each screen-on, not while it is off, when no one sees it. The user may dismiss it; it
 * then comes back only when the network part starts again (decision 2 (a)).
 *
 * **For five minutes after an unlock it also says for how long the microphone and the cameras were in use** while the screen was off, where the
 * user said yes to that ([Steps.sensorsShown]; ADR 0060, decision 3), with the traffic's sentence or alone. The log works that out once and then
 * asks for a reading here ([SensorWatch]); it stands unchanged until it goes, since Android's history keeps each change of the text with its time.
 */
internal class SummaryNotice(service: Context) {
    /** The application's context only, which lives as long as the process: [current] keeps this while the tunnel runs. */
    private val context: Context = service.applicationContext

    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var posted = false
    private var dismissed = false
    private val tick = Runnable { tick() }

    fun start() {
        running = true
        posted = false
        dismissed = false
        current = this
        tick()
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        if (current === this) current = null
        cancel(context)
    }

    /** At a screen change or a change of the answers: read again now. */
    fun again() = main.post { if (running) tick() }

    private fun tick() {
        main.removeCallbacks(tick)
        if (!running) return
        update()
        main.postDelayed(tick, EVERY_MS)
    }

    private fun update() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val (progress, profile, allowed) = Triple(Setup.read(context), Profile.value(context), allowed(context))
        if (!Steps.summaryShown(progress, profile, allowed)) {
            cancel(context)
            posted = false
            return
        }
        // Dismissed by the user since it was posted: not again until the next start.
        if (posted && manager.activeNotifications.none { it.id == ID }) dismissed = true
        if (dismissed || !NetworkProcess.screen.value.on) return
        val snapshot = Snapshot.parse(Engine.nativeActivity()) ?: return
        val line = Summary.line(snapshot, System.currentTimeMillis(), Owners.asks)
        val sensors = SensorWatch.current?.line()?.takeIf { Steps.sensorsShown(progress, profile, allowed) }
        val parts = Summary.parts(line, sensors)
        if (parts.isEmpty()) {
            // The apps' states are not known, as without usage access (check 6): nothing is said, and what was said goes.
            cancel(context)
            posted = false
            return
        }
        val texts = parts.map {
            when (it) {
                is Summary.Part.Sensors -> SensorLine.text(context, it.say)
                is Summary.Part.Traffic -> words(context, it.line)
            }
        }
        manager.createNotificationChannel(channel(context))
        val open = PendingIntent.getActivity(
            context,
            ID,
            NowActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notice = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_datapavan)
            .setContentText(texts.first())
            .setStyle(Notification.BigTextStyle().bigText(texts.joinToString("\n")))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setNumber(0)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
            .build()
        manager.notify(ID, notice)
        posted = true
    }

    companion object {
        const val ID = 7_301
        const val CHANNEL = "network-summary"

        /** How often the summary is read again while the screen is on. */
        private const val EVERY_MS = 60_000L

        /** The running tunnel's summary, for the screen watch and the answers' changes; null once it stops. */
        // It holds the application's context alone, which outlives no process.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile
        var current: SummaryNotice? = null
            private set

        fun channel(context: Context) = NotificationChannel(
            CHANNEL,
            context.getString(R.string.summary_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

        fun cancel(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID)
        }

        fun allowed(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** The line's words: counts and sizes only. */
        fun words(context: Context, line: Summary.Line): String {
            val res = context.resources
            val apps = line.sent.apps
            val bytes = Formatter.formatShortFileSize(context, line.sent.bytes)
            val unnamed = Formatter.formatShortFileSize(context, line.sent.unnamed)
            val said = when (line) {
                is Summary.Line.TenMinutes -> when (line.sent.says) {
                    NowRows.Says.APPS -> res.getQuantityString(R.plurals.summary_ten_minutes, apps, apps, bytes)
                    NowRows.Says.UNNAMED -> context.getString(R.string.summary_ten_minutes_unnamed, unnamed)
                    NowRows.Says.UNASKED -> context.getString(R.string.summary_ten_minutes_unasked, unnamed)
                    NowRows.Says.NOT_SEEN -> context.getString(R.string.summary_ten_minutes_not_seen)
                    NowRows.Says.NONE -> context.getString(R.string.summary_ten_minutes_none)
                }
                is Summary.Line.WhileOff -> {
                    val span = duration(context, line.minutes)
                    when (line.sent.says) {
                        NowRows.Says.APPS -> res.getQuantityString(R.plurals.summary_while_off, apps, span, apps, bytes)
                        NowRows.Says.UNNAMED -> context.getString(R.string.while_off_unnamed, span, unnamed)
                        NowRows.Says.UNASKED -> context.getString(R.string.while_off_unasked, span, unnamed)
                        NowRows.Says.NOT_SEEN -> context.getString(R.string.while_off_not_seen, span)
                        NowRows.Says.NONE -> context.getString(R.string.summary_while_off_none, span)
                    }
                }
            }
            return if (line.sent.also > 0) context.getString(R.string.sent_and_unnamed, said, unnamed) else said
        }

        /** "2 h 10 min", "45 min". */
        fun duration(context: Context, minutes: Long): String {
            val hours = minutes / 60
            val rest = (minutes % 60).toInt()
            return if (hours > 0) context.getString(R.string.summary_hours_minutes, hours.toInt(), rest) else context.getString(R.string.summary_minutes, rest)
        }
    }
}
