package org.visadahyu.datapavan.network.internet

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import org.visadahyu.datapavan.audit.hasUsageAccess
import org.visadahyu.datapavan.network.LeftOut
import org.visadahyu.datapavan.network.activity.AppNames
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.proxy.ProxyChoice
import org.visadahyu.datapavan.network.ui.AppInternet
import org.visadahyu.datapavan.network.ui.InternetOffer

/**
 * The choices of internet per app as the screens read them (ADR 0067, decision 5): each app's [choices], its hour's end ([allowed]), what the
 * running engine refused by UID since the screen came on ([tries], null while none runs), and what decides which choice can be offered.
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
    /** The apps with a choice that are installed, one for each UID, as the screens name them. */
    val limited: List<AppNames.Named> = emptyList(),
) {
    /** What Android named no app for and was refused since the screen came on. */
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
                // Only where the engine counts for them: the network screen, which reads this each second, names its list itself.
                limited = if (tries == null) emptyList() else choices.keys.mapNotNullTo(sortedSetOf()) { uidOf(context, it) }.map(names::of),
            )
        }
    }
}
