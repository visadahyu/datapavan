package org.visadahyu.datapavan.network.setup

import android.Manifest
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.PrivateDns
import org.visadahyu.datapavan.network.PrivateDnsSetting
import org.visadahyu.datapavan.network.TunnelState
import org.visadahyu.datapavan.network.activity.BaselineStore
import org.visadahyu.datapavan.network.chain.ToolSearch
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.summary.EventsNotice
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.network.tiles.Tiles
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.setup.Setup

/**
 * The checklist's facts, read from the phone (W9, part 2), each without a permission: Android's grants, the battery
 * manager's hold, Private DNS before and under the tunnel, always-on as the running tunnel read it. Blocking reads
 * (the package manager, the settings): off the main thread.
 */
internal object PhoneFacts {
    fun read(context: Context, search: ToolSearch?): Checklist.Facts {
        val running = NetworkVpnService.running.value
        // Read again from the running tunnel, which Android does not restart when they change (review O5).
        val (alwaysOn, lockdown) = TunnelState.read(context)
        val answers = Setup.read(context)
        return Checklist.Facts(
            losesDescriptors = org.visadahyu.datapavan.network.owner.Owners.view.value?.let { it.warned || it.unseen },
            sdk = Build.VERSION.SDK_INT,
            running = running,
            profile = Profile.on(context),
            retentionAsked = ConnectionLog.of(context).retentionAsked,
            summary = answers.summary,
            sensors = answers.sensors,
            events = answers.events,
            marks = answers.marks,
            marksHistory = ConnectionLog.of(context).retentionDays >= ConnectionLog.KEPT_TO_COMPARE || BaselineStore.of(context).on,
            marksStopped = answers.marks && NoticeMarks.of(context).stopped(ConnectionLog.of(context).today()),
            eventsReach = EventsNotice.reach(context),
            notificationsAllowed = notificationsAllowed(context),
            localNetwork = localNetwork(context),
            dns = Checklist.dns(running, NetworkVpnService.privateDns.value, strictBefore = strictBefore(context)),
            alwaysOn = alwaysOn,
            lockdown = lockdown,
            otherVpn = TunnelState.otherVpnUp(context),
            toolInProxyMode = search is ToolSearch.Answering,
            offSinceRestart = TunnelState.offSinceRestart(context, running),
            battery = battery(context),
            tilesAdded = TunnelState.tileAdded(context, Tiles.NETWORK) && TunnelState.tileAdded(context, Tiles.PAUSE),
            leftOut = org.visadahyu.datapavan.network.LeftOut.of(context).apps.size,
        )
    }

    fun notificationsAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Android 17's grant; null before 17. */
    fun localNetwork(context: Context): Boolean? = if (Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK) {
        null
    } else {
        context.checkSelfPermission(NetworkVpnService.LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    }

    /** Before the tunnel, only strict can be known: by Android's setting, else the active network's provider (the audit's minor 10). */
    private fun strictBefore(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity?.getLinkProperties(connectivity.activeNetwork)
        // As the network beneath, which it is about to be: a provider left behind on it is not the tunnel's.
        return PrivateDns.of(PrivateDnsSetting.read(context), null, active) is PrivateDns.Strict
    }

    fun battery(context: Context): Checklist.Battery {
        val power = context.getSystemService(PowerManager::class.java)
        val activity = context.getSystemService(ActivityManager::class.java)
        val usage = context.getSystemService(UsageStatsManager::class.java)
        return Checklist.Battery(
            ignoringOptimisations = power?.isIgnoringBatteryOptimizations(context.packageName) == true,
            backgroundRestricted = activity?.isBackgroundRestricted == true,
            bucket = usage?.appStandbyBucket,
            // Android 11's switch only takes back runtime permissions, of which Advanced holds none there: from 12, where
            // it also stops a hibernated app (the claims review's minor).
            pauseIfUnusedOff = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.packageManager.isAutoRevokeWhitelisted else null,
        )
    }

    /** Android 17, API 37, which brought `ACCESS_LOCAL_NETWORK`. */
    const val LOCAL_NETWORK_SDK = 37

    /** Opens [intent], else Advanced's own app page, else Settings. */
    fun open(context: Context, intent: Intent) {
        for (candidate in listOf(intent, appPage(context), Intent(Settings.ACTION_SETTINGS))) {
            try {
                context.startActivity(candidate)
                return
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
        }
    }

    fun appPage(context: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    /** Android's list of apps whose battery use is not optimised: no permission needed, unlike the one-app dialog. */
    fun batteryList() = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    /** "Pause app activity if unused" for Advanced: Android 11 and later, on Advanced's own page. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    fun pauseIfUnused(context: Context) = Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, Uri.fromParts("package", context.packageName, null))

    fun vpnSettings() = Intent(Settings.ACTION_VPN_SETTINGS)

    /** Android's notification settings for Advanced. */
    fun notificationSettings(context: Context) =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /** Android's settings for the notice of the sensors' uses alone. */
    fun eventsSettings(context: Context) = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, EventsNotice.CHANNEL)

    /**
     * The network settings, where Android keeps Private DNS, with its row marked where Android's own Settings app
     * understands the request (as the network screen opens them).
     */
    fun privateDnsSettings(): Intent {
        val row = "private_dns_settings"
        return Intent(Settings.ACTION_WIRELESS_SETTINGS)
            .putExtra(":settings:fragment_args_key", row)
            .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", row) })
    }
}
