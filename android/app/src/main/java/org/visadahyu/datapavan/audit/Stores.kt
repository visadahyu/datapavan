package org.visadahyu.datapavan.audit

/**
 * App stores whose installs are not reported as an unknown source, with the names people know them by.
 * The names are proper nouns and stay untranslated. They come from this list, never from the
 * installer's own label, which any app can choose.
 *
 * A package name is free to take on a phone that does not have the store, so the app that ran an install is a store only
 * where it is a system app or carries a certificate recorded for the store ([isStore]). The certificates and their sources
 * are in data/app-signers/stores.tsv; a test compares it with this list.
 */
object Stores {
    /** A store: its name, and the SHA-256 of its signing certificates, none where it is believed as a system app alone. */
    private class Store(val name: String, vararg val certificates: String)

    private val stores: Map<String, Store> = mapOf(
        "com.android.vending" to Store("Google Play", "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"),
        "com.sec.android.app.samsungapps" to Store("Galaxy Store"),
        "org.fdroid.fdroid" to Store("F-Droid", "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"),
        "org.fdroid.basic" to Store("F-Droid", "ef7f822b7653e2011cb8c5a7fc99e8d2ade1717e539ca56d6456295e3bc07312"),
        // F-Droid's Privileged Extension, which runs F-Droid's installs on systems that include it as a system app.
        "org.fdroid.fdroid.privileged" to Store("F-Droid"),
        "com.aurora.store" to Store("Aurora Store", "5c83c7672b929955dc0a1db89a5e6ae4389e2eae7ec939956041694e5815f532"),
        "com.huawei.appmarket" to Store("AppGallery"),
        "com.xiaomi.market" to Store("GetApps"),
    )

    val names: Map<String, String> = stores.mapValues { it.value.name }

    val certificates: Map<String, Set<String>> = stores.mapValues { it.value.certificates.toSet() }

    /**
     * Whether the app that ran an install as [packageName] is what that name says: a system app ([isSystem]), which nobody
     * who uses the phone can put there, or, for a store a person installs, one signed with the store's key now or in its
     * lineage ([signing], as Android recorded it at the install).
     */
    fun isStore(packageName: String, isSystem: Boolean, signing: AppSigning?): Boolean {
        val known = certificates[packageName].orEmpty()
        return isSystem || signing != null && signing.current.isNotEmpty() &&
            (signing.current.all { it in known } || signing.history.any { it in known })
    }
}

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
