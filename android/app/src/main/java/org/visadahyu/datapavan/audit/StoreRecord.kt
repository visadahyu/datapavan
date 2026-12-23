package org.visadahyu.datapavan.audit

/**
 * What Android's record says of a store and an app's install. The installer of record is only a name: an install over adb
 * sets it to any app's (adb's option -i), the phone's package installer passes on the one it is given with an APK, and from
 * Android 14 on any app that holds INSTALL_PACKAGES names another. The app that ran the install, the initiating package that
 * Android 11 and later keep, cannot be set, so a store is believed by that alone, and only where it is that store
 * ([Stores.isStore]; docs/spikes/2026-12-bh10-install-sources.md).
 */
enum class StoreRecord {
    /** Android names a store as the app that ran the install, and it is that store. */
    RAN,

    /** An app with a store's package name ran the install, and nothing shows that it is the store. */
    NOT_PROVEN,

    /**
     * A store is on record, and Android names no app that ran the install: on Android 10 always, on Android 11 and later
     * for an app Android 10 installed and nothing has updated since, and on 11 to 13 for an install over adb. Which of
     * these it was cannot be told, unless the package source or the dates tell it ([Refuted]).
     */
    UNCONFIRMED,

    /** A store is on record, but Android names another app as the one that ran the install, or its source shows it. */
    ANOTHER_RAN,

    /** No store is on record, and none ran the install. */
    NONE;

    /** The two sets of stores the rules know, as one: what either set confirms holds. */
    fun or(other: StoreRecord): StoreRecord = if (this == RAN || other == RAN) RAN else if (this != NONE) this else other

    companion object {
        /** Of [app]'s record, with [stores] the packages that count. */
        fun of(app: AppFacts, stores: Set<String>): StoreRecord = when {
            app.initiating in stores -> if (app.initiatingProven) RAN else NOT_PROVEN
            app.installer !in stores -> NONE
            app.initiating != null || app.refuted == Refuted.BY_SOURCE -> ANOTHER_RAN
            else -> UNCONFIRMED
        }
    }
}

/** Where an app came from, said in one line on its page. */
sealed interface InstallSource {
    /** Came with the phone, with no installer recorded. */
    data object Preinstalled : InstallSource

    /** Came with the phone and was installed over since, as [update] says of its last update. */
    data class PreinstalledUpdated(val update: InstallSource) : InstallSource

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
         * Who installed [app], or its last update where it came with the phone. That is said by the app that ran the install
         * alone: the installer of record is only a name. [label] gives an installed app's name.
         */
        fun of(app: AppFacts, label: (String) -> String?): InstallSource {
            fun named(name: String) = label(name)?.takeIf { it.isNotBlank() && it != name }
            val installer = app.installer
            val initiating = app.initiating
            val source = when {
                initiating != null && initiating in Stores.names && app.initiatingProven -> FromStore(Stores.names.getValue(initiating))
                initiating == PhoneInstalls.SHELL -> ByDebugging
                initiating != null -> ByApp(named(initiating), initiating)
                installer != null -> OnRecord(Stores.names[installer], named(installer), installer)
                else -> Unknown
            }
            return when {
                !app.isSystem -> source
                source == Unknown -> Preinstalled
                else -> PreinstalledUpdated(source)
            }
        }
    }
}
