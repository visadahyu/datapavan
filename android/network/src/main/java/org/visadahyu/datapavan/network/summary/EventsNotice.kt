package org.visadahyu.datapavan.network.summary

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.visadahyu.datapavan.network.NetworkProcess
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.setup.Checklist.Reach
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.setup.Setup

/**
 * ADR 0046's opt-in notice (decision 4): how many events there are to look at in "Now", and nothing else, no app, no kind and no destination. In the
 * summary's quiet form ([QuietNotice]), on a channel of its own. **Two things are counted, each only by a yes of its own** ([number]): the uses of
 * the microphone and the cameras while the screen was off (ADR 0060, decision 3), by the sensor log's own rule
 * ([org.visadahyu.datapavan.network.sensors.SensorLog.unlocked]); and the days marked in what apps sent, within each phone's own bound ([NoticeMarks]).
 * The bound silences the marks alone, never the uses.
 *
 * - **It comes as the phone is unlocked,** where the number has grown since the unlock before: never while the screen is off, and not as a call or
 *   a message lights it, since Android's history keeps the time at which it came.
 * - **It goes** once "Now" showed the events, and with the switches, the tunnel and ADR 0047's profile. Swiped off, by the user or by an app that
 *   reads notifications, it stays away until the number grows; the number goes on, since the two look the same.
 * - **Its channel is there only while a switch is on,** or its name would stand in Android's settings on every phone. The name says what is counted.
 */
internal class EventsNotice(service: Context) {
    /** The application's context only, which lives as long as the process: [current] keeps this while the tunnel runs. */
    private val context: Context = service.applicationContext
    private val main = Handler(Looper.getMainLooper())

    /** Whether marks were found once the phone was locked again: they are told at the next unlock. */
    @Volatile
    private var owed = false

    /** The tunnel begins: what a run before left is of a log that is gone. */
    fun start() {
        current = this
        cancel(context)
    }

    fun stop() {
        if (current === this) current = null
        cancel(context)
    }

    /** The phone was unlocked, with [more] uses of the sensors to look at than at the unlock before; the marks are looked for now, which takes a while. */
    fun unlocked(more: Boolean) {
        if (owed || more && Steps.eventsShown(Setup.read(context), Profile.value(context))) post()
        NoticeMarks.of(context).unlocked { grown -> main.post { looked(grown) } }
    }

    private fun looked(grown: Boolean) {
        if (current !== this) return
        val open = NetworkProcess.screen.value.on && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true
        if (!grown) looked() else if (open) post() else owed = true
    }

    private fun post() {
        owed = false
        val number = number(context)
        if (number == 0 || !wanted(context) || reach(context) != Reach.SHOWS) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        QuietNotice.post(context, manager, ID, channel(context), listOf(SensorLine.text(context, words(number))))
    }

    /** "Now" showed what there was to look at of one kind, and it goes where there is none of the other. */
    fun looked() {
        if (number(context) == 0) cancel(context)
    }

    companion object {
        const val ID = 7_302
        const val CHANNEL = "network-events"

        /** Above it the notice says "more than". */
        const val MOST = 99

        /** The running tunnel's notice, for "Now"; null once it stops. */
        // It holds the application's context alone, which outlives no process.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile
        var current: EventsNotice? = null
            private set

        /** How many events there are to look at: **the one place where they are added up,** each of the two only where the user said yes to it. */
        private fun number(context: Context): Int {
            val (progress, profile) = Setup.read(context) to Profile.value(context)
            return number(
                uses = SensorWatch.current?.new()?.takeIf { Steps.eventsShown(progress, profile) },
                marks = NoticeMarks.of(context).new.takeIf { Steps.marksShown(progress, profile) },
            )
        }

        fun number(uses: Int?, marks: Int?): Int = (uses ?: 0) + (marks ?: 0)

        private fun wanted(context: Context) = Steps.noticeShown(Setup.read(context), Profile.value(context))

        private fun channel(context: Context): NotificationChannel = QuietNotice.channel(context, CHANNEL, channelName(marks = Setup.read(context).marks))

        fun channelName(marks: Boolean): Int = if (marks) R.string.events_channel_marks else R.string.events_channel

        /** Brings the channel, and what is shown, into line with the switches and the profile. */
        fun follow(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (wanted(context)) {
                manager.createNotificationChannel(channel(context))
                current?.looked()
            } else {
                cancel(context)
                manager.deleteNotificationChannel(CHANNEL)
            }
        }

        fun cancel(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(ID)
        }

        fun reach(context: Context): Reach {
            val manager = context.getSystemService(NotificationManager::class.java)
            return when {
                manager?.areNotificationsEnabled() != true -> Reach.NOT_ALLOWED
                manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE -> Reach.CHANNEL_OFF
                else -> Reach.SHOWS
            }
        }

        fun words(new: Int): Say = if (new > MOST) Say(R.string.events_notice_many) else Say.many(R.plurals.events_notice, new)
    }
}
