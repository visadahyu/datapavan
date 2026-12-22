package org.visadahyu.datapavan.audit

/**
 * App stores whose installs are not reported as an unknown source, with the names people know them by.
 * The names are proper nouns and stay untranslated. They come from this list, never from the
 * installer's own label, which any app can choose.
 */
object Stores {
    val names: Map<String, String> = mapOf(
        "com.android.vending" to "Google Play",
        "com.sec.android.app.samsungapps" to "Galaxy Store",
        "org.fdroid.fdroid" to "F-Droid",
        "org.fdroid.basic" to "F-Droid",
        // F-Droid's Privileged Extension, which runs F-Droid's installs on systems that include it as a system app
        // (https://f-droid.org/packages/org.fdroid.fdroid.privileged/, read on 2026-12-22).
        "org.fdroid.fdroid.privileged" to "F-Droid",
        "com.aurora.store" to "Aurora Store",
        "com.huawei.appmarket" to "AppGallery",
        "com.xiaomi.market" to "GetApps",
    )
}

/**
 * What Android's record says of a store and an app's install. The installer of record is only a name: an install over adb
 * sets it to anything (adb's option -i), and from Android 14 on so does any app that holds INSTALL_PACKAGES. The app that
 * ran the install, the initiating package that Android 11 and later keep, cannot be set, so a store is believed by that
 * alone (docs/spikes/2026-12-bh10-install-sources.md).
 */
enum class StoreRecord {
    /** Android names a store as the app that ran the install. */
    RAN,

    /**
     * A store is on record, and Android names no app that ran the install: on Android 10 always, on Android 11 and later
     * for an app Android 10 installed and nothing has updated since, and on 11 to 13 for an install over adb. Which of
     * these it was cannot be told.
     */
    UNCONFIRMED,

    /** A store is on record, but Android names another app as the one that ran the install. */
    ANOTHER_RAN,

    /** No store is on record, and none ran the install. */
    NONE;

    /** The two sets of stores the rules know, as one: what either set confirms holds. */
    fun or(other: StoreRecord): StoreRecord = if (this == RAN || other == RAN) RAN else if (this != NONE) this else other

    companion object {
        fun of(installer: String?, initiating: String?, stores: Set<String>): StoreRecord = when {
            initiating in stores -> RAN
            installer !in stores -> NONE
            initiating == null -> UNCONFIRMED
            else -> ANOTHER_RAN
        }
    }
}

/** Where an app came from, said in one line on its page. */
sealed interface InstallSource {
    /** Came with the phone, with no installer recorded. */
    data object Preinstalled : InstallSource

    /** Came with the phone; Android records [source] (a store's name or a package) as its installer. */
    data class PreinstalledWith(val source: String) : InstallSource

    /** Installed from one of the [Stores], which Android names as the app that ran the install. */
    data class FromStore(val store: String) : InstallSource

    /**
     * Installed by another app, such as a file manager or a browser, which Android names as the app that ran the install.
     * Its package name always shows, since its [label] is the app's own choice.
     */
    data class ByApp(val label: String?, val packageName: String) : InstallSource

    /** Installed through Android's debugging (adb): Android names the shell as the one that ran the install (Android 14 on). */
    data object ByDebugging : InstallSource

    /**
     * On Android's record as the installer, where Android names no app that ran the install: a [store]'s name, or null for
     * another app, which its [label] and package name show. It does not say that this app installed anything.
     */
    data class OnRecord(val store: String?, val label: String?, val packageName: String) : InstallSource

    /** Installed by the user, and Android names neither an installer nor an app that ran the install. */
    data object Unknown : InstallSource

    companion object {
        /**
         * [installer] is the installer of record, [initiating] the app that ran the install, null where Android names none;
         * [label] gives an installed app's name. Who installed is said by [initiating] alone: the record is only a name.
         */
        fun of(isSystem: Boolean, installer: String?, initiating: String?, label: (String) -> String?): InstallSource {
            fun named(name: String) = label(name)?.takeIf { it.isNotBlank() && it != name }
            val ran = Stores.names[initiating]
            return when {
                isSystem && installer == null -> Preinstalled
                isSystem -> PreinstalledWith(Stores.names[installer] ?: installer!!)
                ran != null -> FromStore(ran)
                initiating == PhoneInstalls.SHELL -> ByDebugging
                initiating != null -> ByApp(named(initiating), initiating)
                installer != null -> OnRecord(Stores.names[installer], named(installer), installer)
                else -> Unknown
            }
        }
    }
}
