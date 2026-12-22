package org.visadahyu.datapavan.audit

import org.visadahyu.datapavan.datapack.SystemKeyRows

/** Why a system signing key cannot be trusted (`data/system-keys`, ADR 0023). */
enum class KeyKind {
    /** One of AOSP's test keys, whose private halves are public. */
    AOSP_TEST,

    /** One of Google's development keys, used for emulator and test images. */
    GOOGLE_DEV,

    /** A maker's platform key on Google's 2022 list of keys that signed malware. */
    LEAKED,
}

/** Where an app on the phone came from. */
enum class Origin { SYSTEM_IMAGE, UPDATED_SYSTEM_APP, INSTALLED_LATER }

/** What the phone's system key says about one app (ADR 0023). */
data class KeyFacts(
    /** Signed with the key that signs the package `android` on this phone. */
    val systemKey: Boolean,
    /** Runs as the system user, `android.uid.system`. */
    val runsAsSystem: Boolean,
    /** Why one of its signing keys cannot be trusted, or null. */
    val untrusted: KeyKind?,
    val origin: Origin,
    /** Google Play, or the phone maker's own store or installer, in Android's record of the install. */
    val trustedStore: StoreRecord,
    /**
     * Signed with this phone's system key, and nothing is on record of its install: no installer, and no app that ran it.
     * The phone's own setup leaves this, as Samsung's does for apps a user may later remove, and so do an install over adb
     * before Android 14 and one by an app that was uninstalled since (the lab's rows).
     */
    val nothingOnRecord: Boolean = false,
    /** [nothingOnRecord], and something supports that it was the setup ([InstallRecords.likeSetup]). */
    val fromSetup: Boolean = false,
) {
    /** Installed from one of them: Android names it as the app that ran the install. */
    val fromTrustedStore: Boolean get() = trustedStore == StoreRecord.RAN
}

/**
 * The fingerprints of system signing keys that cannot be trusted, and the rules that read an app's
 * signing against this phone's system key. The system key itself is read on the phone, from the
 * package `android`; no list of makers' keys is shipped (ADR 0023).
 */
class SystemKeys private constructor(private val keys: Map<String, KeyKind>) {

    fun kind(sha256: String): KeyKind? = keys[sha256]

    /** The kind of the first untrusted key among [signing]'s current and past keys. */
    fun untrusted(signing: AppSigning?): KeyKind? = signing?.let { (it.current + it.history).firstNotNullOfOrNull(keys::get) }

    /**
     * [platform] is the signing of the package `android`; [manufacturer] what the phone reports as its
     * maker, which picks the maker's store.
     */
    fun facts(app: AppFacts, platform: AppSigning?, manufacturer: String): KeyFacts {
        val systemKeys = platform?.current.orEmpty().toSet()
        val signedWithSystemKey = app.signing != null && (app.signing.current + app.signing.history).any { it in systemKeys }
        val origin = when {
            !app.isSystem -> Origin.INSTALLED_LATER
            app.updatedSystemApp -> Origin.UPDATED_SYSTEM_APP
            else -> Origin.SYSTEM_IMAGE
        }
        val stores = setOf(PLAY_STORE) + makerStores(manufacturer) + MAKER_INSTALLERS[manufacturer.lowercase()].orEmpty()
        return KeyFacts(
            signedWithSystemKey, app.uid == SYSTEM_UID, untrusted(app.signing), origin,
            trustedStore = StoreRecord.of(app, stores),
            nothingOnRecord = signedWithSystemKey && app.installer == null && app.initiating == null,
            fromSetup = signedWithSystemKey && app.likeSetup,
        )
    }

    companion object {
        const val PATH = SystemKeyRows.PATH
        const val SYSTEM_UID = 1000
        private const val PLAY_STORE = "com.android.vending"
        private val KINDS = mapOf("aosp-test" to KeyKind.AOSP_TEST, "google-dev" to KeyKind.GOOGLE_DEV, "leaked" to KeyKind.LEAKED)

        /** The makers' own app stores, by the maker the phone reports (`Build.MANUFACTURER`). */
        private val MAKER_STORES = mapOf(
            "samsung" to setOf("com.sec.android.app.samsungapps"),
            "xiaomi" to setOf("com.xiaomi.market", "com.xiaomi.mipicks"),
            "huawei" to setOf("com.huawei.appmarket"),
            "honor" to setOf("com.hihonor.appmarket"),
            "oppo" to setOf("com.heytap.market", "com.oppo.market"),
            "realme" to setOf("com.heytap.market", "com.oppo.market"),
            "oneplus" to setOf("com.heytap.market", "com.oppo.market"),
            "vivo" to setOf("com.bbk.appstore"),
        )

        /**
         * The makers' own installers that are no store. Samsung's update center and OMC agent update and install its apps
         * outside its store: on the Galaxy A56 on 2026-12-01, Bixby, its voice wake-up, Calendar, Clock and Samsung Kids,
         * all signed with the leaked platform key, which Basic 0.1.3-ct1 called different from the official app (ADR 0023,
         * decision 6). They vouch for a key as the store does, but an app they installed is one the phone's own software
         * installed (ADR 0050, decision 1; [PhoneInstalls]).
         */
        private val MAKER_INSTALLERS = mapOf(
            "samsung" to setOf("com.samsung.android.app.updatecenter", "com.samsung.android.app.omcagent"),
        )

        /** The app stores of the maker that the phone reports as [manufacturer]. */
        fun makerStores(manufacturer: String): Set<String> = MAKER_STORES[manufacturer.lowercase()].orEmpty()

        /**
         * Reads `keys.tsv` as `data/system-keys` holds it, through the reader the trust warning uses too
         * ([SystemKeyRows]). Malformed lines are skipped.
         */
        fun parse(tsv: String): SystemKeys = SystemKeys(SystemKeyRows.parse(tsv).mapValues { KINDS.getValue(it.value) })
    }
}
