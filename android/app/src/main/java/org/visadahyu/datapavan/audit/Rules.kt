package org.visadahyu.datapavan.audit

/** How urgently a finding needs the user's attention, most urgent first. */
enum class Severity { HIGH, MEDIUM, LOW, INFO }

/**
 * The levels of what an install's record leaves open, in one place: the maintainer set them on 2026-12-22 (ADR 0023 and
 * ADR 0050, "Amended by the maintainer on 2026-12-22").
 */
internal object InstallLevels {
    /** The installer on record did not install the app: Android's shell did. */
    val RECORD_OVER_ADB = Severity.LOW

    /** The same where another app did, or where only the dates say so. */
    val RECORD_ANOTHER_APP = Severity.INFO

    /** A leaked or public key whose source nothing confirms: a test key, or another maker's. */
    val KEY_OF_ANOTHER = Severity.MEDIUM

    /** This phone's own leaked key, on an app installed after the phone was made. */
    val KEY_OF_THIS_PHONE = Severity.LOW

    /** Any such key on an update of an app that came with the phone. */
    val KEY_OF_AN_UPDATE = Severity.INFO
}

/** Everything the audit can report. Wording lives in string resources, keyed by these names. */
enum class FindingKind(val severity: Severity) {
    // Apps
    UNTRUSTED_SYSTEM_KEY(Severity.HIGH),
    MODIFIED_APP(Severity.HIGH),
    VPN_WITH_REMOTE_CONTROL(Severity.HIGH),
    REMOTE_CONTROL(Severity.MEDIUM),
    PREINSTALLED_COLLECTOR(Severity.MEDIUM),
    INSTALLS_APPS(Severity.MEDIUM),
    /**
     * Recorded by the phone as the installer of installed apps, where Android refuses to say whether it may still install
     * apps (ADR 0059, point 5): at the severity of [INSTALLS_APPS], which claims the grant and so is never given then.
     */
    INSTALLED_APPS(Severity.MEDIUM),
    SENSORS(Severity.LOW),
    TRACKERS(Severity.LOW),
    TRAFFIC_SHARING(Severity.MEDIUM),
    REMOTE_SUPPORT(Severity.LOW),
    SCREEN_RECORDING(Severity.LOW),
    /** Signed now with a recorded key that leaked (ADR 0049, decision 3): not modified, since genuine copies carried it. */
    SIGNER_COMPROMISED(Severity.MEDIUM),
    /** The same, under another package name than the app whose key it is: a build under another name, or anything. */
    SIGNER_COMPROMISED_OTHER_NAME(Severity.MEDIUM),
    UNKNOWN_SOURCE(Severity.INFO),
    /** The phone's own software ran the app's install ([PhoneInstall.Ran], ADR 0050, decision 1), in place of [UNKNOWN_SOURCE]. */
    INSTALLED_BY_PHONE(Severity.INFO),
    /**
     * Android names the phone's own software as the installer of record and not which app ran the install
     * ([PhoneInstall.OnRecord]): under [UNKNOWN_SOURCE]'s title, with words that say what cannot be told.
     */
    PHONE_ON_RECORD(Severity.INFO),
    /** The app that manages the phone or its work profile, installed by Android's work set-up ([PhoneInstalls.WORK_SETUP]). */
    INSTALLED_BY_WORK_SETUP(Severity.INFO),
    /** An app under a store's package name ran the install, and nothing shows that it is the store ([StoreRecord.NOT_PROVEN]). */
    STORE_NOT_PROVEN(Severity.INFO),
    /** An installer is on record, and Android names the shell as the one that ran the install (adb, Android 14 and later). */
    RECORD_OVER_ADB(InstallLevels.RECORD_OVER_ADB),
    /** An installer is on record that did not run the install, by the package source ([Refuted.BY_SOURCE]). */
    RECORD_REFUTED(InstallLevels.RECORD_OVER_ADB),
    /** The same by the dates alone ([Refuted.BY_DATES]), which no phone has confirmed yet. */
    RECORD_REFUTED_BY_DATES(InstallLevels.RECORD_ANOTHER_APP),
    /** A store is on record as the installer, and Android names another app that ran the install ([StoreRecord.ANOTHER_RAN]). */
    RECORD_ANOTHER_APP(InstallLevels.RECORD_ANOTHER_APP),
    SIGNER_UNKNOWN(Severity.INFO),
    LEAKED_KEY_FROM_STORE(Severity.INFO),
    /**
     * [UNTRUSTED_SYSTEM_KEY]'s key on an app whose source nothing confirms: a store that is only on record
     * ([StoreRecord.UNCONFIRMED]), or nothing at all ([KeyFacts.nothingOnRecord]). Neither the store's nor an unknown one's,
     * and said so, with no card in the plan. By whose key it is, this one for a test key or another maker's, which this
     * phone's store has no reason to carry.
     */
    KEY_UNCONFIRMED(InstallLevels.KEY_OF_ANOTHER),
    /** The same with this phone's own system key, which leaked and which its maker still signs its apps with. */
    KEY_UNCONFIRMED_OWN(InstallLevels.KEY_OF_THIS_PHONE),
    /** The same on an update of an app that came with the phone; the phone's own card counts these. */
    KEY_UNCONFIRMED_UPDATE(InstallLevels.KEY_OF_AN_UPDATE),

    // Device
    SYSTEM_KEY_PUBLIC(Severity.HIGH),
    USER_CERTIFICATE_AUTHORITY(Severity.HIGH),
    WIRELESS_DEBUGGING(Severity.HIGH),
    BOOTLOADER_UNLOCKED(Severity.HIGH),
    BOOT_NOT_VERIFIED(Severity.HIGH),
    ATTESTATION_REVOKED(Severity.HIGH),
    ATTESTATION_FORGED(Severity.HIGH),
    ATTESTATION_SOFTWARE_ANSWER(Severity.HIGH),
    ATTESTATION_PUBLIC_ROOT(Severity.HIGH),
    ATTESTATION_TEST_ROOT(Severity.HIGH),
    ATTESTATION_TEST_ROOT_BEFORE_12(Severity.HIGH),
    ATTESTATION_UNCONFIRMED(Severity.MEDIUM),
    ATTESTATION_INCOMPLETE(Severity.MEDIUM),
    ATTESTATION_OUT_OF_DATE(Severity.MEDIUM),
    ATTESTATION_BROKEN(Severity.MEDIUM),
    ATTESTATION_KEYS_UNAVAILABLE(Severity.MEDIUM),
    ATTESTATION_UPDATE_REQUIRED(Severity.MEDIUM),
    ATTESTATION_KEYS_REFUSED(Severity.MEDIUM),
    ATTESTATION_SOFTWARE_ANDROID_12(Severity.MEDIUM),
    INTEGRITY_EMULATOR(Severity.MEDIUM),
    INTEGRITY_SOFTWARE_ONLY(Severity.MEDIUM),
    SYSTEM_KEY_LEAKED(Severity.MEDIUM),
    USB_DEBUGGING(Severity.MEDIUM),
    OLD_SECURITY_PATCH(Severity.MEDIUM),
    ATTESTATION_FAILED(Severity.MEDIUM),
    SYSTEM_OWN_KEY(Severity.MEDIUM),
    // The identity unit (ADR 0056): told only where the secure hardware says the boot is open (Rules.bootOpen).
    MODEL_NOT_AS_ATTESTED(Severity.MEDIUM),
    PATCH_NOT_AS_ATTESTED(Severity.MEDIUM),
    SYSTEM_NOT_FROM_VENDOR_BUILD(Severity.MEDIUM),
    DEVELOPER_OPTIONS(Severity.INFO),
    VPN_ACTIVE(Severity.INFO),
    SYSTEM_KEY_DEVELOPMENT(Severity.INFO),
    /**
     * Android on this phone refused to show the special access or VPN permission of some apps that are not system apps
     * (ADR 0059, point 4): one item among the phone's own, with each kind's count ([UnreadCounts]); no plan item.
     */
    ACCESS_UNREAD(Severity.INFO),

    /** Android 17 and later tell no app whether USB debugging and developer options are on ([Debugging.untold]); no plan item. */
    DEBUGGING_UNTOLD(Severity.INFO),
}

/**
 * Companies whose business is collecting data, recognised by package name. Device makers ship some
 * of their apps as system apps (for example Meta's app manager and services on Samsung phones).
 * Bundled for now; from M3 the list arrives as a signed data file.
 */
object KnownCollectors {
    private val prefixes = listOf(
        "com.facebook." to "Meta",
        "com.instagram." to "Meta",
        "com.whatsapp" to "Meta",
    )

    fun companyOf(packageName: String): String? = prefixes.firstOrNull { (prefix, _) -> packageName.startsWith(prefix) }?.second
}

/** App stores whose installs are not reported as an unknown source (Stores.kt). */
private val KNOWN_STORES = Stores.names.keys

/**
 * Access that lets an app read the screen or notifications, or control the device. Drawing over
 * other apps is not on the list: browsers with a built-in VPN use it for picture-in-picture, and
 * flagging them as able to control the phone was a false alarm on the A40.
 */
private val REMOTE_CONTROL = setOf(
    SpecialAccess.ACCESSIBILITY,
    SpecialAccess.NOTIFICATION_LISTENER,
    SpecialAccess.DEVICE_ADMIN,
)

/** Where an app stands in the strict sensor review. */
enum class ReviewStatus { NOT_REVIEWED, REVIEWED, CHANGED }

/** Voice assistants that can listen for a wake word, with the settings screen that turns it off. */
object WakeWordAssistants {
    /** Package name to an intent action that opens its wake-word setting, or null for the app's own page. */
    val known = mapOf(
        "com.google.android.googlequicksearchbox" to "com.google.android.googlequicksearchbox.action.HOTWORD_DETECTION_SETTINGS",
        "com.samsung.android.bixby.agent" to null,
    )
}

/** The audit's rules: pure functions from facts to findings, ordered by severity. */
object Rules {
    /**
     * An app the user has reviewed counts as reviewed while its sensor access stays within what it
     * had at the review. Gaining access again, or new access, puts it back on the list.
     */
    fun reviewStatus(current: Set<Sensor>, reviewed: Set<Sensor>?): ReviewStatus = when {
        reviewed == null -> ReviewStatus.NOT_REVIEWED
        reviewed.containsAll(current) -> ReviewStatus.REVIEWED
        else -> ReviewStatus.CHANGED
    }

    /** Whether [app] holds access to the screen, to notifications or to manage the device, as the two findings on it say: of the system's own apps, a VPN app alone. */
    fun holdsControl(app: AppFacts): Boolean = (app.isVpnApp || !app.isSystem) && app.special.any { it in REMOTE_CONTROL }

    /**
     * [trackers] is the tracker scan of the app, or null while it is still running. [signature] is
     * the app's signature judged against the list of official certificates (ADR 0018). [sdks] are
     * the categories of the SDKs from `data/sdks` whose code the app contains (ADR 0019). [keys] is
     * what the phone's system key says about the app (ADR 0023). [installed] are the installed apps whose installer
     * the phone records as this app ([installedBy], ADR 0059, point 5).
     */
    fun forApp(
        app: AppFacts,
        trackers: AppTrackers? = null,
        signature: SignatureVerdict? = null,
        sdks: Set<SdkCategory> = emptySet(),
        keys: KeyFacts? = null,
        installed: List<String> = emptyList(),
    ): List<FindingKind> = buildList {
        keys?.untrusted?.let { kind ->
            // Code from the system image is what the phone shipped with; anything installed later, or an
            // update, could be malware posing as a system app, unless the maker's store, Play or the
            // phone's own setup put it there. A store that is only on record does not settle it: whoever installs over
            // adb writes that name.
            when {
                keys.origin == Origin.SYSTEM_IMAGE -> Unit
                keys.fromTrustedStore || keys.fromSetup -> if (kind == KeyKind.LEAKED) add(FindingKind.LEAKED_KEY_FROM_STORE)
                keys.trustedStore == StoreRecord.UNCONFIRMED || keys.nothingOnRecord -> add(unconfirmedKey(kind, keys))
                else -> add(FindingKind.UNTRUSTED_SYSTEM_KEY)
            }
        }
        if (SdkCategory.TRAFFIC_SHARING in sdks) add(FindingKind.TRAFFIC_SHARING)
        if (SdkCategory.REMOTE_SUPPORT in sdks) add(FindingKind.REMOTE_SUPPORT)
        if (SdkCategory.SCREEN_RECORDING in sdks) add(FindingKind.SCREEN_RECORDING)
        if (signature is SignatureVerdict.Modified) add(FindingKind.MODIFIED_APP)
        if (signature is SignatureVerdict.UnknownKey) add(FindingKind.SIGNER_UNKNOWN)
        if (signature is SignatureVerdict.Compromised) {
            add(if (signature.otherName) FindingKind.SIGNER_COMPROMISED_OTHER_NAME else FindingKind.SIGNER_COMPROMISED)
        }
        if (holdsControl(app)) add(if (app.isVpnApp) FindingKind.VPN_WITH_REMOTE_CONTROL else FindingKind.REMOTE_CONTROL)
        if (app.isSystem && app.enabled && KnownCollectors.companyOf(app.packageName) != null) add(FindingKind.PREINSTALLED_COLLECTOR)
        // Install unknown apps, where Android refuses to show it (ADR 0059, point 5): an app the phone records as the
        // installer of installed apps has installed apps, a finding at the same severity that claims no grant; any other
        // is information on its page and in the phone's item, never among the apps with findings, since many ordinary
        // apps ask for it and the unknown source finding already marks an app from outside the stores.
        if (!app.isSystem && SpecialAccess.INSTALL_UNKNOWN_APPS in app.special) add(FindingKind.INSTALLS_APPS)
        if (!app.isSystem && SpecialAccess.INSTALL_UNKNOWN_APPS in app.unread && installed.isNotEmpty()) add(FindingKind.INSTALLED_APPS)
        if (!app.isSystem && app.sensors.isNotEmpty()) add(FindingKind.SENSORS)
        if (trackers != null && trackers.embedded.isNotEmpty()) add(FindingKind.TRACKERS)
        if (!app.isSystem) source(app, keys)?.let(::add)
    }.sortedBy { it.severity }

    /** The finding for a key that cannot be trusted where nothing confirms or refutes the app's source (ADR 0023, decision 6). */
    private fun unconfirmedKey(kind: KeyKind, keys: KeyFacts): FindingKind = when {
        keys.origin == Origin.UPDATED_SYSTEM_APP -> FindingKind.KEY_UNCONFIRMED_UPDATE
        kind == KeyKind.LEAKED && keys.systemKey -> FindingKind.KEY_UNCONFIRMED_OWN
        else -> FindingKind.KEY_UNCONFIRMED
    }

    /**
     * What a user app's source says, or null (ADR 0050, decision 1). What the phone's own software installed is told as that,
     * whatever installer of record it named: Samsung's update center installs Calendar and Clock on the Galaxy A56. A store,
     * one of the known ones or the maker's own on its phones ([SystemKeys]), is believed where it ran the install. An
     * installer on record that did not run it is a finding. Where Android names no app that ran it and nothing refutes the
     * store on record, the page's line says so and no finding is given, since every app of an Android 10 phone is so.
     */
    private fun source(app: AppFacts, keys: KeyFacts?): FindingKind? {
        val ran = app.phoneInstall as? PhoneInstall.Ran
        val store = StoreRecord.of(app, KNOWN_STORES).or(keys?.trustedStore ?: StoreRecord.NONE)
        return when {
            ran?.installer == PhoneInstalls.WORK_SETUP -> FindingKind.INSTALLED_BY_WORK_SETUP
            ran != null -> FindingKind.INSTALLED_BY_PHONE
            store == StoreRecord.RAN -> null
            app.installer != null && app.initiating == PhoneInstalls.SHELL -> FindingKind.RECORD_OVER_ADB
            app.refuted == Refuted.BY_SOURCE -> FindingKind.RECORD_REFUTED
            app.refuted == Refuted.BY_DATES -> FindingKind.RECORD_REFUTED_BY_DATES
            store == StoreRecord.ANOTHER_RAN -> FindingKind.RECORD_ANOTHER_APP
            store == StoreRecord.UNCONFIRMED -> null
            store == StoreRecord.NOT_PROVEN -> FindingKind.STORE_NOT_PROVEN
            app.phoneInstall is PhoneInstall.OnRecord -> FindingKind.PHONE_ON_RECORD
            else -> FindingKind.UNKNOWN_SOURCE
        }
    }

    /**
     * The installed apps by the app the phone records as their installer (`getInstallerPackageName`, which also names
     * the installer of a session install; from Android 11 `getInstallSourceInfo`), for [forApp] (ADR 0059, point 5).
     */
    fun installedBy(apps: List<AppFacts>): Map<String, List<String>> = apps
        .mapNotNull { app -> app.installer?.takeIf { it != app.packageName }?.let { it to app.packageName } }
        .groupBy({ it.first }, { it.second })

    /**
     * [nowYearMonth] is the current month as `YYYYMM`; a patch more than 12 months older is flagged.
     * [systemKey] says why the key that signs the package `android` cannot be trusted, or is null. [unread] is what
     * Android on this phone did not show of the apps' access (ADR 0059, point 4).
     */
    fun forDevice(device: DeviceFacts, nowYearMonth: Int, systemKey: KeyKind? = null, unread: UnreadCounts = UnreadCounts()): List<FindingKind> = buildList {
        when (systemKey) {
            KeyKind.AOSP_TEST -> add(FindingKind.SYSTEM_KEY_PUBLIC)
            KeyKind.LEAKED -> add(FindingKind.SYSTEM_KEY_LEAKED)
            KeyKind.GOOGLE_DEV -> add(FindingKind.SYSTEM_KEY_DEVELOPMENT)
            null -> Unit
        }
        if (device.userCertificateAuthorities.isNotEmpty()) add(FindingKind.USER_CERTIFICATE_AUTHORITY)
        if (device.wirelessDebugging) add(FindingKind.WIRELESS_DEBUGGING)
        if (device.usbDebugging) add(FindingKind.USB_DEBUGGING)
        // The system's word, beside USB and wireless debugging, which stay their own facts: no plan item, since
        // nothing an action removes is medium or above (Plan.deviceItems).
        if (device.developerOptions) add(FindingKind.DEVELOPER_OPTIONS)
        // Else that neither shows here would read as "off".
        if (device.debuggingUntold) add(FindingKind.DEBUGGING_UNTOLD)
        // A check that should work and did not is reported, so that a system cannot hide the bootloader's
        // state by breaking the check, and a fault on a sound phone comes to light. What the keystore says of
        // the cause (waiting for Google, a system update needed, keys refused) is told apart, so that the owner
        // knows what to do, at the same severity, since a hook could claim each of them too. A device that
        // calls itself an emulator changes none of this.
        if (device.integrity == null) {
            when (device.integrityFailure) {
                IntegrityFailure.FAILED -> add(FindingKind.ATTESTATION_FAILED)
                IntegrityFailure.KEYS_UNAVAILABLE -> add(FindingKind.ATTESTATION_KEYS_UNAVAILABLE)
                IntegrityFailure.UPDATE_REQUIRED -> add(FindingKind.ATTESTATION_UPDATE_REQUIRED)
                IntegrityFailure.KEYS_REFUSED -> add(FindingKind.ATTESTATION_KEYS_REFUSED)
                null -> Unit
            }
        }
        device.integrity?.let { integrity ->
            val trust = integrity.trust
            // Nothing a forged attestation says is used, not its bootloader state, not its patch level: it may be
            // another phone's answer, or whatever its forger chose.
            if (trust == AttestationTrust.FORGED) {
                add(FindingKind.ATTESTATION_FORGED)
                return@let
            }
            if (integrity.securityLevel == 0) {
                // A software answer says nothing reliable about the bootloader. No answer a system with root can give
                // is below medium (ADR 0040).
                // - Android's emulator answers in software under a root that vouches for nothing ([ROOTS_OF_NOTHING]:
                //   AOSP's software root on Android 11's image, which declares no hardware keystore; Google's test
                //   root for unregistered devices on Android 15's, which declares one), and so only such an answer of
                //   a device that calls itself one (Build.HARDWARE) is told as an emulator's: medium, since a modified
                //   system can make the claim on a phone, and the finding says in words what it means there.
                // - On Android 12 or later, every phone that meets Android's requirements answers from secure
                //   hardware, so a software answer under such a root is Android on a computer, a phone that does not
                //   meet the requirements, or a modified system: medium, whether or not the feature is declared,
                //   since Android's own keystores declare it on virtual machines too (Redroid, Waydroid) and root
                //   already reaches medium.
                // - Otherwise, on a phone that declares secure hardware for its keys, a software answer is not one
                //   a sound phone gives: a hook that answers in software must not look quieter than the unlocked
                //   bootloader it could hide.
                // - Otherwise the chain's own verdict decides: broken, another root, revoked.
                // - What is left (a software answer under a root of nothing, or under Google's, in or out of date)
                //   is medium on Android 12 or later, as above; on Android 10 and 11 under the test root, which came
                //   with Android 12's key provisioning, only a system that fakes it answers so; anything else there
                //   is "No hardware check available", medium too, since phones launched with Android 8 or later
                //   answer from secure hardware.
                add(
                    when {
                        device.emulator && trust in ROOTS_OF_NOTHING -> FindingKind.INTEGRITY_EMULATOR
                        device.sdk >= ANDROID_12 && trust in ROOTS_OF_NOTHING -> FindingKind.ATTESTATION_SOFTWARE_ANDROID_12
                        device.hardwareKeystore -> FindingKind.ATTESTATION_SOFTWARE_ANSWER
                        trust == AttestationTrust.BROKEN_CHAIN -> FindingKind.ATTESTATION_BROKEN
                        trust == AttestationTrust.OTHER_ROOT -> FindingKind.ATTESTATION_UNCONFIRMED
                        trust == AttestationTrust.REVOKED -> FindingKind.ATTESTATION_REVOKED
                        device.sdk >= ANDROID_12 -> FindingKind.ATTESTATION_SOFTWARE_ANDROID_12
                        // Key provisioning came with Android 12: before, only a system that fakes it answers so.
                        trust == AttestationTrust.TEST_ROOT -> FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12
                        else -> FindingKind.INTEGRITY_SOFTWARE_ONLY
                    },
                )
            } else {
                // A claim of secure hardware signed under a key that AOSP publishes: anyone could have made it, and
                // no sound phone does. Like a forged one, it is reported alone; what it says is its maker's choice.
                if (trust == AttestationTrust.SOFTWARE_ROOT) {
                    add(FindingKind.ATTESTATION_PUBLIC_ROOT)
                    return@let
                }
                // Likewise under Google's test root for unregistered devices: anyone who runs Android's emulator
                // holds a key under it. An unregistered device on a test build can claim hardware so; no phone
                // made for sale does.
                if (trust == AttestationTrust.TEST_ROOT) {
                    add(if (device.sdk >= ANDROID_12) FindingKind.ATTESTATION_TEST_ROOT else FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12)
                    return@let
                }
                when (trust) {
                    AttestationTrust.GOOGLE_ROOT, AttestationTrust.FORGED, AttestationTrust.SOFTWARE_ROOT, AttestationTrust.TEST_ROOT -> Unit
                    AttestationTrust.REVOKED -> add(FindingKind.ATTESTATION_REVOKED)
                    AttestationTrust.OTHER_ROOT -> add(FindingKind.ATTESTATION_UNCONFIRMED)
                    AttestationTrust.BROKEN_CHAIN -> add(FindingKind.ATTESTATION_BROKEN)
                    AttestationTrust.OUT_OF_DATE -> add(FindingKind.ATTESTATION_OUT_OF_DATE)
                }
                // A sound trusted environment or secure chip always states the bootloader and boot state
                // in the list it enforces itself, and the engine never takes them from the list the
                // system writes (ADR 0040, decision 5), so their absence is reported, not passed over.
                if (integrity.deviceLocked == null || integrity.verifiedBoot == null) add(FindingKind.ATTESTATION_INCOMPLETE)
                // The warnings of an attestation a sound phone could have made are reported, confirmed or not: a
                // forger gains nothing by them. (The two that no sound phone makes returned above.)
                if (integrity.deviceLocked == false) add(FindingKind.BOOTLOADER_UNLOCKED)
                // Locked with a key that is not the maker's (ADR 0040, decision 7): until a dataset of the keys
                // that systems such as GrapheneOS publish exists, no such key can be named, so each is a medium fact.
                if (integrity.deviceLocked == true && integrity.verifiedBoot == 1) add(FindingKind.SYSTEM_OWN_KEY)
                if (integrity.deviceLocked == true && integrity.verifiedBoot in setOf(2, 3)) add(FindingKind.BOOT_NOT_VERIFIED)
                if (bootOpen(integrity)) addAll(contradictions(device, integrity))
            }
            // An old patch level is believed from any attestation a sound phone could have made, in hardware or in
            // software, confirmed or not: no system makes itself look older than it is. The vendor's level is
            // shown, not judged: a phone may patch its vendor image and leave the level behind.
            val patch = integrity.osPatchLevel
            if (patch != null && months(nowYearMonth) - months(patch) > 12) add(FindingKind.OLD_SECURITY_PATCH)
        }
        if (device.vpnActive) add(FindingKind.VPN_ACTIVE)
        if (unread.any) add(FindingKind.ACCESS_UNREAD)
    }.sortedBy { it.severity }

    /** The most severe finding first; apps without findings last, then by label. */
    val byUrgency: Comparator<Pair<AppFacts, List<FindingKind>>> =
        compareBy<Pair<AppFacts, List<FindingKind>>> { (_, f) -> f.firstOrNull()?.severity?.ordinal ?: Int.MAX_VALUE }
            .thenByDescending { (_, f) -> f.size }
            .thenBy { (app, _) -> (app.label ?: app.packageName).lowercase() }

    private fun months(yearMonth: Int) = yearMonth / 100 * 12 + yearMonth % 100

    /**
     * Whether the secure hardware itself says this phone's boot is open: Google's root confirms a hardware answer that
     * states an unlocked bootloader, or a boot that was not verified or failed (what BOOTLOADER_UNLOCKED and
     * BOOT_NOT_VERIFIED report). Only there are the identity unit's three contradictions told (ADR 0056; the audit's
     * M1 to M3). Elsewhere each is silent:
     * - on a phone the hardware confirms locked and verified, every partition is one the maker signed, so a difference
     *   is the maker's own: Treble lets a maker update the system and the vendor part apart (a stock Galaxy A56 runs
     *   an Android 17 system over Android 15's vendor build IDs), from Android 14 the attested model is the vendor
     *   partition's or the `_for_attestation` one, and the attested patch level is the system's own property, which
     *   the secure hardware was given at boot on AOSP-derived secure environments;
     * - where the check is not confirmed (failed, waiting for Google, another root, software), both sides are the
     *   system's word, and a difference says nothing the system could not also say.
     * A phone locked with its owner's key (self-signed) is verified, and so is not open here.
     */
    internal fun bootOpen(integrity: Integrity): Boolean =
        integrity.trust == AttestationTrust.GOOGLE_ROOT && integrity.securityLevel in 1..2 &&
            (integrity.deviceLocked == false || integrity.verifiedBoot in setOf(2, 3))

    /**
     * The three contradictions of a phone whose boot the hardware says is open ([bootOpen]): the attested maker or
     * model against the system's, in their visible forms ([visibleValue]: without the characters the display drops,
     * trimmed), compared without case and in no locale; the attested OS patch level against the system's, to the
     * month; the system partition's incremental against the vendor's, in their visible forms. Only the
     * incremental of a build is compared: the build ID differs between the two parts on stock Samsung firmware (the
     * A56, `CP2A.260605.016` over `AP3A.240905.015.A2`, the same incremental), and the product names on stock Samsung
     * and on Google's Android 17 image.
     */
    private fun contradictions(device: DeviceFacts, integrity: Integrity): List<FindingKind> = buildList {
        val model = device.model
        if (model is ModelCheck.Confirmed &&
            !(sameName(model.manufacturer, device.systemManufacturer) && sameName(model.model, device.systemModel))
        ) {
            add(FindingKind.MODEL_NOT_AS_ATTESTED)
        }
        val attested = integrity.osPatchLevel
        val stated = device.securityPatch
        if (attested != null && stated != null && attested != stated) add(FindingKind.PATCH_NOT_AS_ATTESTED)
        val system = device.systemBuild
        val vendor = device.vendorBuild
        if (system != null && vendor != null && visibleValue(system.incremental) != visibleValue(vendor.incremental)) {
            add(FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD)
        }
    }

    /** API 31: Android 12, whose phones all have secure hardware for keys where they meet Android's requirements. */
    private const val ANDROID_12 = 31

    /**
     * The roots under which Android's emulator answers, which vouch for nothing about a phone: AOSP's software
     * root, whose key is published (Android 11's image), and Google's test root for unregistered devices, under
     * which anyone running the emulator holds a key (Android 15's image).
     */
    private val ROOTS_OF_NOTHING = setOf(AttestationTrust.SOFTWARE_ROOT, AttestationTrust.TEST_ROOT)
}
