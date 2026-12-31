package org.visadahyu.datapavan.network.internet

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import org.visadahyu.datapavan.audit.hasUsageAccess
import org.visadahyu.datapavan.network.LeftOut
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.PrivateDns
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.owner.OwnerStages
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.ui.AppInternet
import org.visadahyu.datapavan.network.ui.InternetOffer

/**
 * The choices of internet per app as the screens read them (ADR 0067, decision 5): each app's [choices], its hour's end ([allowed]), what the
 * running engine refused by UID so far ([tries], null while none runs), and what decides which choice can be offered.
 */
internal data class InternetView(
    val choices: Map<String, InternetChoice> = emptyMap(),
    val allowed: Map<String, Long> = emptyMap(),
    val tries: Map<Int, Long>? = null,
    /** The circumvention tool that other apps go through now. */
    val tool: String? = null,
    val leftOut: Set<String> = emptySet(),
    val keyboard: String? = null,
    val usageAccess: Boolean = false,
    /** Datapavan's own package. */
    val self: String = "",
    /** How many of the choices kept could not be read ([InternetSettings.unread]). */
    val unread: Int = 0,
    /** Whether the user lets through what Android names no app for ([InternetSettings.unnamedLet]). */
    val unnamedLet: Boolean = false,
    /** What apps installed from now on start with, and the new ones that the user has not looked at yet (ADR 0070). */
    val forNew: InternetChoice.Use = InternetChoice.Use.ALWAYS,
    val newcomers: Map<String, NewApps.Why> = emptyMap(),
    /** Whether the choices hold: not once Android 10 is no longer asked whose a connection is (ADR 0067, decision 2 (g)). */
    val holds: Boolean = true,
    /** The apps that the running tunnel still leaves out: one that was limited since is taken back in, and until then nothing stops it (decision 6). */
    val outside: Set<String> = emptySet(),
    /** Whether Android looks names up for all apps together, so that those of a limited app can go out: Android 10, and Private DNS with a provider. */
    val namesTogether: Boolean = false,
    /** The apps with a choice that are installed, one for each UID, as the screens name them. */
    val limited: List<AppNames.Named> = emptyList(),
) {
    /** Whether anything is limited, or a new app would be: then what has no name is refused ([InternetSettings.limits]). */
    val limits: Boolean get() = choices.isNotEmpty() || forNew != InternetChoice.Use.ALWAYS

    /** Whether a choice waits for usage access, which was taken away since: its app has no internet meanwhile (decision 3 (d)). */
    val waits: Boolean get() = !usageAccess && choices.values.any { it.plain().use == InternetChoice.Use.IN_USE }

    /** What Android named no app for and was refused so far. */
    val unnamedTries: Long get() = tries?.get(InternetTries.UNNAMED) ?: 0

    /**
     * The limited apps that "Now" has no row for, as [rows] says, since nothing of theirs passed, but that tried, or have their hour; of [only]
     * alone where the user sees one app.
     */
    fun quiet(rows: Set<Int?>, only: String? = null): List<AppNames.Named> = limited.filter { app ->
        val internet = of(app.uid, app.packages)
        app.uid !in rows && (only == null || only in app.packages) && ((internet.tries ?: 0) > 0 || internet.allowedUntil != null)
    }

    /** What the row and the page of the app of [packages], which Android names by [uid], say of its internet. */
    fun of(uid: Int?, packages: List<String>): AppInternet = AppInternet(
        choice = InternetChoices.together(packages.map { choices[it] ?: InternetChoice.ALLOWED }),
        allowedUntil = packages.mapNotNull(allowed::get).minOrNull()?.takeIf { packages.filter { name -> name in choices }.all(allowed::containsKey) },
        tries = tries?.let { counted -> if (uid == null) null else counted.filterKeys { ProxyChoice.appOf(it) == ProxyChoice.appOf(uid) }.values.sum() },
        offer = when {
            uid == null || packages.isEmpty() || self in packages || ProxyChoice.appOf(uid) % USER < FIRST_APP -> InternetOffer.NONE
            tool != null && tool in packages -> InternetOffer.TOOL
            packages.any { it in leftOut } -> InternetOffer.LEFT_OUT
            keyboard != null && keyboard in packages -> InternetOffer.KEYBOARD
            PLAY_SERVICES in packages -> InternetOffer.PLAY_SERVICES
            else -> InternetOffer.ALL
        },
        usageAccess = usageAccess,
        running = tries != null,
        holds = holds,
        outside = packages.any { it in outside },
        namesTogether = namesTogether,
        unnamedLet = unnamedLet,
    )

    companion object {
        private const val PLAY_SERVICES = "com.google.android.gms"

        /** Android's own parts have the UIDs below this one (`Process.FIRST_APPLICATION_UID`), in each user's hundred thousand. */
        private const val FIRST_APP = 10_000
        private const val USER = 100_000

        private fun uidOf(context: Context, packageName: String): Int? = try {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(packageName, 0).uid
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

        /** As the store and the phone have them at [now]; [tries] from the running engine. Off the main thread: the store may ask the Keystore. */
        fun read(context: Context, now: Long, tries: Map<Int, Long>?): InternetView {
            val settings = InternetSettings.of(context)
            val chain = ChainSettings.of(context)
            val choices = settings.choices()
            val names = AppNames.of(context.packageManager, context.packageName)
            return InternetView(
                choices = choices,
                allowed = settings.allowed(now),
                tries = tries,
                tool = chain.lastTool?.packageName?.takeIf { chain.on && (chain.allApps || chain.apps.isNotEmpty()) },
                leftOut = LeftOut.of(context).apps,
                keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/'),
                usageAccess = hasUsageAccess(context),
                self = context.packageName,
                unread = settings.unread(),
                unnamedLet = settings.unnamedLet,
                forNew = settings.forNew,
                newcomers = settings.newcomers(),
                holds = Owners.stage != OwnerStages.Stage.STOPPED,
                outside = NetworkVpnService.leftOutNow.value?.apps.orEmpty(),
                namesTogether = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || NetworkVpnService.privateDns.value is PrivateDns.Strict,
                // Only where the engine counts for them: the network screen, which reads this each second, names its list itself.
                limited = if (tries == null) emptyList() else choices.keys.mapNotNullTo(sortedSetOf()) { uidOf(context, it) }.map(names::of),
            )
        }
    }
}
