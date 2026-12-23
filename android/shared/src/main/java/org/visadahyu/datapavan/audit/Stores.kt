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

    /** The makers' own app stores, by the maker the phone reports (`Build.MANUFACTURER`). */
    private val ofMakers = mapOf(
        "samsung" to setOf("com.sec.android.app.samsungapps"),
        "xiaomi" to setOf("com.xiaomi.market", "com.xiaomi.mipicks"),
        "huawei" to setOf("com.huawei.appmarket"),
        "honor" to setOf("com.hihonor.appmarket"),
        "oppo" to setOf("com.heytap.market", "com.oppo.market"),
        "realme" to setOf("com.heytap.market", "com.oppo.market"),
        "oneplus" to setOf("com.heytap.market", "com.oppo.market"),
        "vivo" to setOf("com.bbk.appstore"),
    )

    /** The app stores of the maker that the phone reports as [manufacturer]. */
    fun ofMaker(manufacturer: String): Set<String> = ofMakers[manufacturer.lowercase()].orEmpty()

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
