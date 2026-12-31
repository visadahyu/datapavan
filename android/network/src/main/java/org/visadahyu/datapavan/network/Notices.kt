package org.visadahyu.datapavan.network

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * The network part's two notifications about its WireGuard configurations (W7, part 2, fix round; the maintainer's
 * decisions of 2026-11-20, ADR 0035), the fallback of names and the loss of its sealed settings (W9, part 3b). Each
 * names no provider, configuration, app or setting, on the lock screen or off it, whose
 * version is its title alone; each opens the network screen. From Android 13 they show only once the user allows
 * the network part's notifications, which W9's onboarding asks.
 */
internal object Notices {
    /** What a notification is for. */
    enum class Kind(val id: Int, val title: Int, val text: Int) {
        /**
         * Configurations under key B wait for the phone's unlock: with ADR 0047's profile on, the network part started
         * again while the phone is locked cannot open them, and their apps wait until the unlock, when it goes.
         */
        UNLOCK(7_201, R.string.unlock_title, R.string.unlock_text),

        /**
         * What the network part kept of its configurations can no longer be opened (key A gone for good): every app is
         * held until the user chooses on the network screen, when it goes.
         */
        LOST(7_202, R.string.lost_title, R.string.lost_text),

        /**
         * Direct apps' names go to the network's resolver, since no encrypted way answers (W8, part 1): only when
         * the user turned it on, since the network part has no tile until W9; it goes as soon as an encrypted way
         * answers.
         */
        DNS_FALLBACK(7_203, R.string.dns_fallback_title, R.string.dns_fallback_text),

        /**
         * With "Only Oblivious DoH" names get no answer on this network: only where the user has the names' notification on, and
         * never under ADR 0047's profile or after a wipe ([org.visadahyu.datapavan.network.dns.OnlyOdoh.says]). Like every other
         * here it names no setting: whoever holds the unlocked phone would read there what its owner chose.
         */
        DNS_NO_ANSWER(7_208, R.string.dns_no_answer_title, R.string.dns_no_answer_text),

        /**
         * The user's pause of it goes on: names go to operators that see the phone's address too, until a time it says. Shown
         * whenever it does, since nothing else outside the app would say so; taken away by Android itself at its end.
         */
        DNS_PAUSED(7_209, R.string.dns_paused_title, R.string.dns_paused_text),

        /**
         * The network part's small settings, sealed under key A, can no longer be opened (W9, part 3b; [SealedSettings]):
         * they went, and every app is held until the user has read so on the network screen, when it goes. Its title is
         * [LOST]'s, which names nothing either.
         */
        SETTINGS_LOST(7_204, R.string.lost_title, R.string.settings_lost_notice),

        /**
         * The tunnel stopped by itself and is off ([Return]): shown before it starts again by itself, without a sound the first
         * time in a row, taken away once it is back, and left where it stays off, until the user starts it.
         */
        STOPPED(7_205, R.string.stopped_title, R.string.stopped_text),

        /**
         * This phone's Android 10 loses a descriptor at each question whose a connection is, or may (ADR 0066): said once
         * before the questions end and once when they have, in words that name nothing the user chose
         * ([org.visadahyu.datapavan.network.owner.OwnerStages.notice]), until the tunnel stops.
         */
        OWNERS(7_206, R.string.owners_title, R.string.owners_soon),

        /**
         * Android holds Advanced itself under the filter for the apps inside its VPN, so that none of them gets an answer
         * ([OwnFilter]): until the phone restarts, or the tunnel stops.
         */
        CUT_OFF(7_207, R.string.cut_off_title, R.string.cut_off_text),

        /**
         * A choice that rests on usage access waits, since the user took the access away: its app has no internet meanwhile (ADR 0067, decision 3 (d)). It
         * names no app and no choice; the network screen, which it opens, says which. Until the access is back or the tunnel stops.
         */
        ACCESS(7_210, R.string.internet_access_title, R.string.internet_access_text),

        /**
         * New apps tried to reach the internet, and by the user's setting have none (ADR 0070, decision 6): how many, and none by its name. It opens the network screen, where they stand first; until the
         * user has looked at them or the tunnel stops. Its words are always given with it.
         */
        NEW_APPS(7_211, R.string.new_apps_notice_title, R.string.new_apps_notice_title),
    }

    private const val CHANNEL = "network-unlock"

    /** The fallback's own channel, so that the user can silence it apart from the others. */
    private const val DNS_CHANNEL = "network-dns"
    private const val QUIET_GROUP = "quiet"

    /** "Only Oblivious DoH": names without an answer, and its pause. */
    private const val NAMES_CHANNEL = "network-names"

    /** What a notification ends by itself, and by one tap on it: after [afterMs], and the button's [label] and [intent] of the service. */
    class Ends(val afterMs: Long, val label: Int, val intent: Intent)

    /** New apps that were refused (ADR 0070): over the screen, since whoever opens such an app looks at it at that moment. */
    private const val NEW_APPS_CHANNEL = "network-new-apps"

    /** Android 10's lost descriptors (ADR 0066), apart from the others too. */
    private const val OWNERS_CHANNEL = "network-android-10"

    /**
     * Shows the notification [kind] while [on], with no sound and no vibration where [quiet], and with [words] in place of its own
     * where given, and with a button that ends what it tells of, and its own end, where [ends] is; takes it away otherwise.
     */
    fun show(context: Context, kind: Kind, on: Boolean, quiet: Boolean = false, words: String? = null, ends: Ends? = null) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!on) {
            manager.cancel(kind.id)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val (channel, name, importance) = when (kind) {
            Kind.DNS_FALLBACK -> Triple(DNS_CHANNEL, R.string.dns_fallback_channel, NotificationManager.IMPORTANCE_LOW)
            Kind.DNS_NO_ANSWER, Kind.DNS_PAUSED -> Triple(NAMES_CHANNEL, R.string.dns_names_channel, NotificationManager.IMPORTANCE_LOW)
            Kind.NEW_APPS -> Triple(NEW_APPS_CHANNEL, R.string.new_apps_channel, NotificationManager.IMPORTANCE_HIGH)
            Kind.OWNERS -> Triple(OWNERS_CHANNEL, R.string.owners_channel, NotificationManager.IMPORTANCE_DEFAULT)
            else -> Triple(CHANNEL, R.string.unlock_channel, NotificationManager.IMPORTANCE_DEFAULT)
        }
        manager.createNotificationChannel(NotificationChannel(channel, context.getString(name), importance))
        val title = context.getString(kind.title)
        val text = words ?: context.getString(kind.text)
        val open = PendingIntent.getActivity(
            context,
            kind.id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // The lock screen's version: the title alone, and the button, which only tightens.
        val end = ends?.let {
            val tap = PendingIntent.getService(context, kind.id, it.intent, PendingIntent.FLAG_IMMUTABLE)
            Notification.Action.Builder(null, context.getString(it.label), tap).build()
        }
        val locked = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .apply { if (end != null) setActions(end) }
            .build()
        val notice = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(locked)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
        if (end != null) notice.setActions(end).setTimeoutAfter(ends.afterMs)
        // A channel's sound is its group's summary's alone here, and there is none (as androidx's `setSilent` does it).
        if (quiet) notice.setGroup(QUIET_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        manager.notify(kind.id, notice.build())
    }

    /** Whether Android shows Advanced's notifications: the user's leave from Android 13 on, their switch in its settings before. */
    fun reach(context: Context): Boolean = context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    /** Whether the notice of a new app comes: Android shows Advanced's notifications, and the user did not turn off its channel, which is there once it was first shown. */
    fun newAppsReach(context: Context): Boolean =
        reach(context) && context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(NEW_APPS_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    /** Whether [kind] shows now, for the debug builds' dump and for what a run before left ([OwnFilter]). */
    fun shown(context: Context, kind: Kind): Boolean =
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.id == kind.id } == true
}
