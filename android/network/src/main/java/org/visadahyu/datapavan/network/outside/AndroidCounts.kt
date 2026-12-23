package org.visadahyu.datapavan.network.outside

import android.Manifest
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import org.visadahyu.datapavan.audit.hasUsageAccess

/**
 * Android's own count of each app's traffic, by the calls an app may make with usage access (ADR 0022's, and ADR 0025's method):
 * each reading asks for one same period, so that the difference of two is what moved between them. Never on the main thread.
 */
internal class AndroidCounts(private val context: Context, private val engine: () -> Counted) {
    private val stats = context.getSystemService(NetworkStatsManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var from = 0L

    /**
     * The period of the readings that follow: from a two-hour mark a day before now, since Android keeps its counts by two
     * hours and spreads a late one over those before, to [PERIOD_MS] later, so that no reading ends inside it.
     */
    fun begin(now: Long = System.currentTimeMillis()) {
        from = Math.floorDiv(now - DAY_MS, BUCKET_MS) * BUCKET_MS
    }

    /**
     * One reading; null without usage access, asked before and after: without it Android answers with Datapavan's own count
     * alone, as if every other app had gone. With [interfaces], what Android counted as sent on the VPN's interfaces too, no older
     * than the engine's own count where [settled].
     */
    fun read(interfaces: Boolean, settled: Boolean): Reading? {
        if (stats == null || !hasUsageAccess(context)) return null
        val mobileFirst = onMobile()
        val before = engine()
        val began = SystemClock.elapsedRealtime()
        val order = if (mobileFirst) listOf(MOBILE, WIFI) else listOf(WIFI, MOBILE)
        val counts = order.associateWith { summary(it) ?: return null }
        val ended = SystemClock.elapsedRealtime()
        val after = engine()
        if (!hasUsageAccess(context)) return null
        val sent = if (interfaces && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) sentOnInterfaces(settled) else null
        return Reading(began, ended, counts.getValue(WIFI), counts.getValue(MOBILE), mobileFirst, before, after, sent)
    }

    /** Whether the phone is on mobile data alone, so that its count is the one that grows. */
    private fun onMobile(): Boolean {
        val on = connectivity?.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return on.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !on.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Each UID's bytes over one kind of network; a null subscriber ID asks for all SIMs together. Null where Android gave none. */
    private fun summary(type: Int): Map<Int, Ways>? = try {
        @Suppress("DEPRECATION") // The network types are the documented arguments of querySummary.
        stats?.querySummary(type, null, from, from + PERIOD_MS)?.use { buckets ->
            val totals = HashMap<Int, Ways>()
            val bucket = NetworkStats.Bucket()
            while (buckets.getNextBucket(bucket)) {
                totals.merge(bucket.uid, Ways(bucket.rxBytes, bucket.txBytes), Ways::plus)
            }
            totals
        }
    } catch (e: SecurityException) {
        Log.i(TAG, "Usage access was taken away", e)
        null
    } catch (e: RemoteException) {
        Log.w(TAG, "Android gave no count", e)
        null
    } catch (e: IllegalStateException) {
        // As NetworkStatsManager gives an answer of the service's that failed.
        Log.w(TAG, "Android gave no count", e)
        null
    }

    /**
     * What Android counted as sent on the interfaces a VPN may have, by every name one can have (`tun%d`, the first number free). From
     * Android 15 on an answer may be a second old, so one that must not be older than the engine's own count waits that long.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun sentOnInterfaces(settled: Boolean): Long {
        if (settled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) Thread.sleep(CACHED_MS)
        return (0 until INTERFACES).sumOf { TrafficStats.getTxBytes("tun$it").coerceAtLeast(0) }
    }

    /**
     * The UIDs of the apps that may have Android count their traffic under another app's (`UPDATE_DEVICE_STATS`): its download
     * provider, Google Play services and the like.
     */
    fun services(): Set<Int> = context.packageManager
        .getPackagesHoldingPermissions(arrayOf(Manifest.permission.UPDATE_DEVICE_STATS), 0)
        .mapNotNullTo(HashSet()) { it.applicationInfo?.uid }

    fun uidOf(app: String): Int? = try {
        context.packageManager.getApplicationInfo(app, 0).uid
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1_000L
        private const val BUCKET_MS = 2 * 60 * 60 * 1_000L

        /** How long the readings of one period may go on, and how long before its end they begin anew. */
        const val PERIOD_MS = 60 * DAY_MS
        const val LASTS_MS = 50 * DAY_MS

        private const val CACHED_MS = 1_100L
        private const val INTERFACES = 16

        @Suppress("DEPRECATION")
        private const val WIFI = ConnectivityManager.TYPE_WIFI

        @Suppress("DEPRECATION")
        private const val MOBILE = ConnectivityManager.TYPE_MOBILE
        private const val TAG = "NetworkOutside"
    }
}
