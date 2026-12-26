package org.visadahyu.datapavan.network.summary

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.R

/**
 * The form of what the running tunnel shows of the phone's use outside the app, the summary and the opt-in notice (ADR 0046, decisions 2 (a)
 * and 4): low importance, silent, no badge, hidden on the lock screen (`VISIBILITY_SECRET`), local only (`FLAG_LOCAL_ONLY`, which Wear OS's
 * bridge honours), an update never alerting again. A tap opens "Now", behind Advanced's own lock.
 */
internal object QuietNotice {
    fun channel(context: Context, channel: String, @StringRes name: Int) =
        NotificationChannel(channel, context.getString(name), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }

    /** Posts [texts], each on a line of its own and folded the first alone, in place of what [id] showed. */
    fun post(context: Context, manager: NotificationManager, id: Int, channel: NotificationChannel, texts: List<String>) {
        manager.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            context,
            id,
            NowActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notice = Notification.Builder(context, channel.id)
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
        manager.notify(id, notice)
    }
}
