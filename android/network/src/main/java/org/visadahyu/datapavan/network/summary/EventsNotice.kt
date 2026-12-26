package org.visadahyu.datapavan.network.summary

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.sensors.SensorWatch
import org.visadahyu.datapavan.network.setup.Checklist.Reach
import org.visadahyu.datapavan.network.setup.Steps
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.setup.Setup

/**
 * ADR 0046's opt-in notice (decision 4) of the uses of the microphone and the cameras while the screen was off (ADR 0060, decision 3): their
 * number since "Now" last showed them, and nothing else; which count is the sensor log's to say
 * ([org.visadahyu.datapavan.network.sensors.SensorLog.unlocked]). In the summary's quiet form ([QuietNotice]), on a channel of its own.
 *
 * - **It comes as the phone is unlocked,** where the number has grown since the unlock before: never while the screen is off, and not as a call or
 *   a message lights it, since Android's history keeps the time at which it came.
 * - **It goes** once "Now" showed the uses, and with the switch, the tunnel and ADR 0047's profile. Swiped off, by the user or by an app that
 *   reads notifications, it stays away until the number grows; the number goes on, since the two look the same.
 * - **Its channel is there only while the switch is on,** or its name would stand in Android's settings on every phone.
 */
internal class EventsNotice(service: Context) {
    /** The application's context only, which lives as long as the process: [current] keeps this while the tunnel runs. */
    private val context: Context = service.applicationContext

    /** The tunnel begins: what a run before left is of a log that is gone. */
    fun start() {
        current = this
        cancel(context)
    }

    fun stop() {
        if (current === this) current = null
        cancel(context)
    }

    /** The phone was unlocked with [new] uses to look at, [more] than at the unlock before. */
    fun unlocked(more: Boolean, new: Int) {
        if (!more || !wanted(context) || reach(context) != Reach.SHOWS) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        QuietNotice.post(context, manager, ID, channel(context), listOf(SensorLine.text(context, words(new))))
    }

    /** "Now" showed what there was to look at. */
    fun looked(watch: SensorWatch) {
        if (watch.new() == 0) cancel(context)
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

        private fun wanted(context: Context) = Steps.eventsShown(Setup.read(context), Profile.value(context))

        private fun channel(context: Context): NotificationChannel = QuietNotice.channel(context, CHANNEL, R.string.events_channel)

        /** Brings the channel, and what is shown, into line with the switch and the profile. */
        fun follow(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (wanted(context)) {
                manager.createNotificationChannel(channel(context))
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
