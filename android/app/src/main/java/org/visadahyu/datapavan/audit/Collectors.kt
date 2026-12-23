package org.visadahyu.datapavan.audit

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.annotation.RequiresApi
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.ResolveInfo
import android.net.ConnectivityManager
import android.net.Uri
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager
import android.service.wallpaper.WallpaperService
import android.view.inputmethod.InputMethod
import android.view.inputmethod.InputMethodManager
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.visadahyu.datapavan.core.NativePacks
import org.visadahyu.datapavan.datapack.DataPackStore
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PublicKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import org.visadahyu.datapavan.safety.capabilitiesOrNull

/** The sensor that a runtime permission gives access to, if any. */
fun sensorOf(permission: String): Sensor? = SENSOR_PERMISSIONS[permission]

private val SENSOR_PERMISSIONS = mapOf(
    Manifest.permission.RECORD_AUDIO to Sensor.MICROPHONE,
    Manifest.permission.CAMERA to Sensor.CAMERA,
    Manifest.permission.ACCESS_FINE_LOCATION to Sensor.LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION to Sensor.LOCATION,
)

/**
 * The special access read from another app's app-ops, by the permission it requests and the op: what Android 10 refuses
 * to show of another app (ADR 0059). Each has a page of its own in the plan (Plan.screenOf), a test holds.
 */
internal val APP_OP_ACCESS = listOf(
    Triple(Manifest.permission.SYSTEM_ALERT_WINDOW, AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, SpecialAccess.OVERLAY),
    Triple(Manifest.permission.PACKAGE_USAGE_STATS, AppOpsManager.OPSTR_GET_USAGE_STATS, SpecialAccess.USAGE_ACCESS),
    Triple(Manifest.permission.REQUEST_INSTALL_PACKAGES, "android:request_install_packages", SpecialAccess.INSTALL_UNKNOWN_APPS),
    Triple("android.permission.MANAGE_EXTERNAL_STORAGE", "android:manage_external_storage", SpecialAccess.ALL_FILES),
)

/**
 * Reads what an unprivileged app can learn about the installed apps. Every API used here was
 * checked in the M2 spike (docs/spikes/2026-10-m2-access.md). Components are found by their
 * binding permission, because intent queries miss services that are not exported.
 */
class AppCollector(private val context: Context) {
    private val pm = context.packageManager
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val dangerous = ConcurrentHashMap<String, Boolean>()
    private val installerFacts = ConcurrentHashMap<String, Optional<InstallerFacts>>()

    /**
     * Collects all apps in parallel, without labels. Nearly all the time goes into blocking calls to
     * system services, so the work is split into one chunk per core on the IO dispatcher. Labels are
     * the slowest part (5.7 of 8.4 seconds on the A40, sequentially), so [withLabels] loads them
     * separately: first for the apps on screen, then for the rest.
     */
    suspend fun collect(): List<AppFacts> = coroutineScope {
        val accessibility = enabledAccessibilityPackages()
        val listeners = enabledNotificationListenerPackages()
        val admins = context.getSystemService(DevicePolicyManager::class.java)
            .activeAdmins.orEmpty().map { it.packageName }.toSet()
        val launchable = launchablePackages()
        val roles = roleHolders()
        val quiet = quietRoles()
        val vpns = vpnInUse()
        val packages = installedPackages()
        val installers = packageInstallers()
        val apps = packages.inParallel { info ->
            facts(info, accessibility, listeners, admins, vpns, installers)?.let { app ->
                app.copy(
                    launcherIcon = app.packageName in launchable,
                    worksUnopened = app.packageName in roles || app.isVpnApp || app.special.any { it in BOUND_ACCESS },
                    quietRole = quiet[app.packageName],
                )
            }
        }
        InstallRecords.judged(apps)
    }

    /** Fills in the labels of [apps], in parallel. */
    suspend fun withLabels(apps: List<AppFacts>): List<AppFacts> = apps.inParallel { app ->
        val label = try {
            pm.getApplicationInfo(app.packageName, 0).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null // Uninstalled since the audit ran.
        }
        app.copy(label = label)
    }

    /**
     * One app's facts, read again when the user comes back from a system screen of the remediation plan (ADR 0026);
     * null once it is gone. The plan takes what the app holds from them (ItemState.of), and a VPN permission Android
     * no longer shows as it was (Journal.reread, the review's M2 of ADR 0059).
     */
    fun reread(packageName: String): AppFacts? {
        val info = try {
            packageInfo(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val admins = context.getSystemService(DevicePolicyManager::class.java).activeAdmins.orEmpty().map { it.packageName }.toSet()
        return facts(info, enabledAccessibilityPackages(), enabledNotificationListenerPackages(), admins, vpnInUse(), packageInstallers())
    }

    /**
     * The apps that the safety floor protects on this phone (ADR 0026, point 5), apart from its
     * deny-list: the default home, phone, SMS and browser apps, every enabled keyboard, the screen
     * readers in use, the device or profile owner and preinstalled device admins, the package installer
     * and permission controller, and Datapavan. [apps] tells preinstalled admins apart.
     */
    fun protectedApps(apps: List<AppFacts>): Map<String, FloorReason> = buildMap {
        fun protect(packageName: String?, reason: FloorReason) {
            // "android" resolves an intent that has no default, with its chooser.
            if (packageName != null && packageName != PLATFORM && packageName !in this) put(packageName, reason)
        }
        protect(context.packageName, FloorReason.DATAPAVAN)
        protect(defaultActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))?.activityInfo?.packageName, FloorReason.HOME)
        protect(context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage, FloorReason.PHONE)
        protect(Telephony.Sms.getDefaultSmsPackage(context), FloorReason.SMS)
        val web = Intent(Intent.ACTION_VIEW, "https://example.org/".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        protect(defaultActivity(web)?.activityInfo?.packageName, FloorReason.BROWSER)
        context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.forEach { protect(it.packageName, FloorReason.KEYBOARD) }
        val accessibility = context.getSystemService(AccessibilityManager::class.java)
        // Only while a screen reader is on, so that an app cannot hide from the plan by declaring speech.
        if (accessibility.isTouchExplorationEnabled) {
            accessibility.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE)
                .forEach { protect(it.resolveInfo.serviceInfo.packageName, FloorReason.SCREEN_READER) }
        }
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        val system = apps.filter { it.isSystem }.map { it.packageName }.toSet()
        for (admin in policy.activeAdmins.orEmpty().map { it.packageName }.distinct()) {
            when {
                policy.isDeviceOwnerApp(admin) || policy.isProfileOwnerApp(admin) -> protect(admin, FloorReason.DEVICE_OWNER)
                admin in system -> protect(admin, FloorReason.PREINSTALLED_ADMIN)
            }
        }
        packageInstallers().forEach { protect(it, FloorReason.INSTALLER) }
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, Uri.fromParts("package", context.packageName, null))
        } else {
            Intent(ACTION_MANAGE_PERMISSIONS)
        }
        protect(defaultActivity(permissions)?.activityInfo?.packageName, FloorReason.PERMISSION_CONTROLLER)
    }

    /** The phone's package installer, by what opens an APK and what uninstalls an app ([PhoneInstalls.packageInstallers]). */
    private fun packageInstallers(): Set<String> = listOf(
        Intent(Intent.ACTION_VIEW).setDataAndType("content://org.visadahyu.datapavan/app.apk".toUri(), APK_TYPE),
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", context.packageName, null)),
    ).map { defaultActivity(it)?.activityInfo?.packageName }.let(PhoneInstalls::packageInstallers)

    private fun packageInfo(packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PACKAGE_FLAGS)
        }

    private suspend fun <T, R : Any> List<T>.inParallel(transform: (T) -> R?): List<R> = coroutineScope {
        val chunk = size / Runtime.getRuntime().availableProcessors() + 1
        chunked(chunk).map { part -> async(Dispatchers.IO) { part.mapNotNull(transform) } }.awaitAll().flatten()
    }

    /**
     * One app's facts. [vpns] are the VPN apps that Android still shows to be allowed where it refuses their op
     * ([vpnInUse], ADR 0059, point 6); [installers] is the phone's package installer ([packageInstallers]).
     */
    private fun facts(
        info: PackageInfo,
        accessibility: Set<String>,
        listeners: Set<String>,
        admins: Set<String>,
        vpns: Set<String>,
        installers: Set<String>,
    ): AppFacts? {
        val app = info.applicationInfo ?: return null
        val isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val source = installSource(info.packageName)
        val granted = grantedDangerous(info)
        // Only an access the app requests in its manifest is read, or said unread (ADR 0059, point 1).
        val requested = info.requestedPermissions.orEmpty().toSet()
        val (allowed, unread) = OpReads.special(
            APP_OP_ACCESS.filter { (permission, _, _) -> permission in requested }
                .associate { (permission, op, access) -> access to opState(op, permission, app.uid, info.packageName) },
        )
        val special = buildSet {
            if (info.packageName in accessibility) add(SpecialAccess.ACCESSIBILITY)
            if (info.packageName in listeners) add(SpecialAccess.NOTIFICATION_LISTENER)
            if (info.packageName in admins) add(SpecialAccess.DEVICE_ADMIN)
            addAll(allowed)
            if (power.isIgnoringBatteryOptimizations(info.packageName)) add(SpecialAccess.BATTERY_EXEMPT)
        }
        val isVpnApp = info.services.orEmpty().any { it.permission == Manifest.permission.BIND_VPN_SERVICE }
        val vpn = OpReads.vpn(
            OpReads.state({ appOps.unsafeCheckOpNoThrow(OP_ACTIVATE_VPN, app.uid, info.packageName) }, granted = { false }),
            isVpnApp,
            inUse = isVpnApp && info.packageName in vpns,
        )
        return AppFacts(
            packageName = info.packageName,
            label = null,
            isSystem = isSystem,
            enabled = app.enabled,
            updatedSystemApp = app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0,
            installer = source.installer,
            firstInstall = info.firstInstallTime,
            lastUpdate = info.lastUpdateTime,
            grantedDangerous = granted,
            sensors = SENSOR_PERMISSIONS.filterKeys { it in granted }.values.toSet(),
            special = special,
            isVpnApp = isVpnApp,
            vpnAuthorised = vpn.authorised,
            signing = appSigning(info),
            uid = app.uid,
            unread = unread,
            vpnUnread = vpn.unread,
            phoneInstall = PhoneInstalls.judge(
                isSystem, source.installer, source.initiating, installers, SystemKeys.makerStores(Build.MANUFACTURER.orEmpty()), ::installerFacts,
            ),
            initiating = source.initiating,
            initiatingProven = source.initiating?.let { Stores.isStore(it, installerFacts(it)?.isSystem == true, source.initiatingSigning) } == true,
            packageSource = source.packageSource,
        )
    }

    /**
     * The VPN apps that Android still shows to be allowed to start a VPN where it refuses their op (ADR 0059, point 6):
     * the always-on VPN app, where the phone lets it be read (Android 12 and later refuse an app that targets them, as
     * the M2 spike saw on Android 17), and the app of the VPN running now, where Android names it.
     */
    private fun vpnInUse(): Set<String> = buildSet {
        secure(SETTING_ALWAYS_ON_VPN)?.takeIf { it.isNotBlank() }?.let(::add)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) addAll(runningVpnApps())
    }

    /**
     * The packages of the VPN that carries this app's traffic now, by its owner's UID: public from Android 11, and on
     * stock Android given only to the owner itself, so that it names another app only where a system gives more. Android
     * 10 has no public way to name it.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun runningVpnApps(): List<String> {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = cm.capabilitiesOrNull(cm.activeNetwork) ?: return emptyList()
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return emptyList()
        val owner = capabilities.ownerUid
        if (owner == android.os.Process.INVALID_UID) return emptyList()
        return pm.getPackagesForUid(owner)?.toList().orEmpty()
    }

    private fun launchablePackages(): Set<String> =
        activities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)).map { it.activityInfo.packageName }.toSet()

    private fun activities(intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

    /** The activity that [intent] opens by default, or null when the user has not chosen one. */
    private fun defaultActivity(intent: Intent): ResolveInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

    /**
     * Apps that work without being opened because of a role the user gave them: the enabled keyboards,
     * the home screen, the default SMS and phone apps, the live wallpaper, and every app that offers a
     * widget (whether one is placed cannot be read).
     */
    private fun roleHolders(): Set<String> = buildSet {
        context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.mapTo(this) { it.packageName }
        defaultActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))?.activityInfo?.packageName?.let(::add)
        Telephony.Sms.getDefaultSmsPackage(context)?.let(::add)
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add)
        try {
            WallpaperManager.getInstance(context).wallpaperInfo?.packageName?.let(::add)
        } catch (_: SecurityException) {
            // Some versions guard the wallpaper; a live wallpaper is then not known.
        }
        AppWidgetManager.getInstance(context)?.installedProviders.orEmpty().mapTo(this) { it.provider.packageName }
    }

    /**
     * Apps whose manifests declare a keyboard, a live wallpaper or a home screen, in use or not: roles
     * that need no network (ADR 0025). An app with several gets the first in that order.
     */
    private fun quietRoles(): Map<String, QuietRole> = buildMap {
        for (home in activities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))) put(home.activityInfo.packageName, QuietRole.HOME)
        for (wallpaper in services(Intent(WallpaperService.SERVICE_INTERFACE))) put(wallpaper.serviceInfo.packageName, QuietRole.LIVE_WALLPAPER)
        for (keyboard in services(Intent(InputMethod.SERVICE_INTERFACE))) put(keyboard.serviceInfo.packageName, QuietRole.KEYBOARD)
    }

    private fun services(intent: Intent): List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentServices(intent, 0)
        }

    /** System label of a permission in the user's language, e.g. "Microphone" for `RECORD_AUDIO`. */
    fun permissionLabel(permission: String): String = try {
        pm.getPermissionInfo(permission, 0).loadLabel(pm).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        permission.substringAfterLast('.')
    }

    private fun installedPackages(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(PACKAGE_FLAGS)
        }

    private fun grantedDangerous(info: PackageInfo): List<String> {
        val requested = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags ?: return emptyList()
        return requested.filterIndexed { i, permission ->
            flags.getOrNull(i)?.let { it and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 } == true && isDangerous(permission)
        }
    }

    private fun isDangerous(permission: String): Boolean = dangerous.getOrPut(permission) {
        try {
            pm.getPermissionInfo(permission, 0).protection == PermissionInfo.PROTECTION_DANGEROUS
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * The installer of record; the app that ran the install with its signing as Android recorded it then, which Android 10
     * does not tell; and the package source, from Android 13 on.
     */
    private class InstallSourceRead(
        val installer: String?,
        val initiating: String? = null,
        val initiatingSigning: AppSigning? = null,
        val packageSource: Int? = null,
    )

    private fun installSource(packageName: String): InstallSourceRead = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(packageName).let { source ->
                InstallSourceRead(
                    source.installingPackageName, source.initiatingPackageName,
                    // Read only for a store's name: nothing else is judged by its key.
                    source.initiatingPackageSigningInfo?.takeIf { source.initiatingPackageName in Stores.names }?.let(::appSigning),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) source.packageSource else null,
                )
            }
        } else {
            @Suppress("DEPRECATION")
            InstallSourceRead(pm.getInstallerPackageName(packageName))
        }
    } catch (_: PackageManager.NameNotFoundException) {
        InstallSourceRead(null)
    }

    /** An installer's facts, read once each: a few apps install all the others. Null when it is not on the phone. */
    private fun installerFacts(packageName: String): InstallerFacts? = installerFacts.getOrPut(packageName) {
        val app = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return@getOrPut Optional.empty()
        }
        Optional.of(InstallerFacts.of(app.flags, pm.checkPermission(Manifest.permission.INSTALL_PACKAGES, packageName)))
    }.orElse(null)

    /**
     * One op of another app, as [OpReads.state] judges its check: allowed by the rule system Settings uses (an explicit
     * allow, or the default mode with the permission granted), not allowed, refused, or not on this phone. Android 10
     * refuses every such check of another app (ADR 0059), and the audit no longer takes the refusal as "not granted".
     */
    private fun opState(op: String, permission: String, uid: Int, packageName: String): OpState = OpReads.state(
        check = { appOps.unsafeCheckOpNoThrow(op, uid, packageName) },
        granted = { pm.checkPermission(permission, packageName) == PackageManager.PERMISSION_GRANTED },
    )

    private fun secure(key: String): String? = try {
        Settings.Secure.getString(context.contentResolver, key)
    } catch (_: SecurityException) {
        null
    }

    /**
     * Services the system has bound, plus the user's setting. The setting matters because Android
     * hides bound services from other apps while a UI automation session runs (as in our own
     * end-to-end checks), and it is what the user actually switched on.
     */
    private fun enabledAccessibilityPackages(): Set<String> =
        context.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .map { it.resolveInfo.serviceInfo.packageName }
            .toSet() + componentPackages(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)

    private fun enabledNotificationListenerPackages(): Set<String> = componentPackages(SETTING_NOTIFICATION_LISTENERS)

    /** Packages in a secure setting that lists components as `package/class:package/class`. */
    private fun componentPackages(key: String): Set<String> =
        secure(key).orEmpty().split(':').mapNotNull { it.substringBefore('/').takeIf(String::isNotBlank) }.toSet()

    private companion object {
        const val SETTING_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
        const val SETTING_ALWAYS_ON_VPN = "always_on_vpn_app"
        const val OP_ACTIVATE_VPN = "android:activate_vpn"
        const val PLATFORM = "android"
        const val PACKAGE_FLAGS = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_SIGNING_CERTIFICATES
        const val APK_TYPE = "application/vnd.android.package-archive"

        /** The permission controller's own action on Android 10, which has no public one. */
        const val ACTION_MANAGE_PERMISSIONS = "android.intent.action.MANAGE_PERMISSIONS"

        /** Special access through which the system keeps an app running without it being opened. */
        val BOUND_ACCESS = setOf(SpecialAccess.ACCESSIBILITY, SpecialAccess.NOTIFICATION_LISTENER, SpecialAccess.DEVICE_ADMIN)
    }
}

/**
 * `Build.HARDWARE` (ro.hardware) of Android's emulator: "ranchu" since 2015, "goldfish" before. The system sets it,
 * so a modified one can claim it on a phone. The claim counts only for the answers the emulator gives (software,
 * under a root that vouches for nothing), and its finding is medium, level with the other answers a system with
 * root can give, and says in words what the claim means on a real phone.
 */
internal val EMULATOR_HARDWARE = setOf("ranchu", "goldfish")

/**
 * The device's facts from what [DeviceCollector] read from the system: [hardware] is `Build.HARDWARE` and [sdk]
 * `Build.VERSION.SDK_INT`. Apart from the reads, so that how they are judged is tested (CollectorWiringTest).
 */
internal fun deviceFacts(
    usbDebugging: Boolean,
    wirelessDebugging: Boolean,
    userCertificateAuthorities: List<String>,
    vpnActive: Boolean,
    check: IntegrityResult,
    hardwareKeystore: Boolean,
    hardware: String,
    sdk: Int,
    systemManufacturer: String = "",
    systemModel: String = "",
    securityPatch: String? = null,
    partitions: List<Pair<String, String>> = emptyList(),
    developerOptions: String? = null,
    sim: SimFacts = SimFacts(SimState.UNREADABLE),
) = DeviceFacts(
    usbDebugging = usbDebugging,
    wirelessDebugging = wirelessDebugging,
    userCertificateAuthorities = userCertificateAuthorities,
    vpnActive = vpnActive,
    integrity = check.integrity,
    integrityFailure = check.failure,
    hardwareKeystore = hardwareKeystore,
    emulator = hardware in EMULATOR_HARDWARE,
    sdk = sdk,
    model = check.model,
    systemManufacturer = systemManufacturer,
    systemModel = systemModel,
    securityPatch = securityPatchMonth(securityPatch),
    systemBuild = systemAndVendor(partitions).first,
    vendorBuild = systemAndVendor(partitions).second,
    // "1" alone is on: a fresh emulator leaves the setting unset while USB debugging is on.
    developerOptions = developerOptions == "1",
    sim = sim,
)

/** Reads device-wide settings, user certificate authorities and hardware key attestation. */
class DeviceCollector(private val context: Context) {

    fun collect(): DeviceFacts = deviceFacts(
        usbDebugging = global(Settings.Global.ADB_ENABLED) == "1",
        wirelessDebugging = global(SETTING_ADB_WIFI) == "1",
        userCertificateAuthorities = userCertificateAuthorities(),
        vpnActive = vpnActive(),
        check = integrity(),
        hardwareKeystore = hardwareKeystore(),
        hardware = Build.HARDWARE,
        sdk = Build.VERSION.SDK_INT,
        systemManufacturer = Build.MANUFACTURER,
        systemModel = Build.MODEL,
        securityPatch = Build.VERSION.SECURITY_PATCH,
        partitions = partitions(),
        developerOptions = global(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
        sim = SimCollector(context).collect(),
    )

    /** The fingerprinted partitions (API 29), as name and fingerprint; none where the system fails to give them. */
    private fun partitions(): List<Pair<String, String>> = try {
        Build.getFingerprintedPartitions().map { it.name to it.fingerprint }
    } catch (_: RuntimeException) {
        emptyList()
    }

    /**
     * Whether the phone declares secure hardware for its keys ([HardwareCheck.declaresHardware]). The package
     * manager answers this from the system server, apart from the keystore, so a hook in the keystore does not
     * change it. It is a declaration, not proof: Android's emulator declares a keystore in a trusted environment
     * for its KeyMint, which runs in software, and so it is weighed with [EMULATOR_HARDWARE]; a system modified
     * with root can also hide the declaration (the feature's file in the vendor partition), and a phone upgraded
     * to Android 12 or later whose vendor partition stayed as it shipped may not make it. Android 12 and later
     * are a second declaration (Rules): every phone that meets Android's requirements and runs them has such
     * hardware. Only on Android 10 and 11 without a secure chip does nothing say, and there the check cannot
     * tell a software answer from a phone launched before attestation was required.
     */
    private fun hardwareKeystore(): Boolean = HardwareCheck.declaresHardware(context.packageManager::hasSystemFeature)

    /** Debugging and user certificate authorities only, read again after a system screen of the plan (ADR 0026). */
    fun planState(): ItemState = ItemState(
        usbDebugging = global(Settings.Global.ADB_ENABLED) == "1",
        wirelessDebugging = global(SETTING_ADB_WIFI) == "1",
        authorities = userCertificateAuthorities().size,
    )

    private fun global(key: String): String? = try {
        Settings.Global.getString(context.contentResolver, key)
    } catch (_: SecurityException) {
        null
    }

    private fun userCertificateAuthorities(): List<String> = try {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        store.aliases().toList().filter { it.startsWith("user:") }.mapNotNull {
            (store.getCertificate(it) as? X509Certificate)?.subjectX500Principal?.name
        }
    } catch (_: java.security.GeneralSecurityException) {
        emptyList()
    } catch (_: IOException) {
        emptyList()
    }

    private fun vpnActive(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: return false
        return cm.capabilitiesOrNull(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    /**
     * The hardware check (HardwareCheck), with AndroidKeyStore, the parsers' isolated process and the phone's
     * clock.
     *
     * Every phone this app runs on can attest: Android requires it of phones that launched with Android 8 or
     * later, and the keystore of the few that launched earlier and run Android 10 attests in software, as the
     * Pixel XL's chain in Google's test data shows. No public API says which version a phone launched with, so a
     * failure counts everywhere.
     *
     * What a system that hooks the keystore can still do, so that the result is reported as what the keystore
     * states, never as proof: sign a whole chain with an attestation key that leaked and is not yet revoked; or
     * pass the challenge to another phone that it controls, locked and sound, and show that phone's answer as
     * this one's. A hook inside this app's own process can do more: make the challenge one it knows, so that a
     * captured genuine chain from any phone answers it, or hand back certificates whose signature check lies.
     * Only a check from outside the phone (ADR 0040, decision 6) closes all three.
     *
     * A hook cannot make the answer quiet, but it can still make it medium where an unlocked bootloader is high: a
     * chain at a hardware level under a root of its own (unconfirmed), a broken chain, a failed check, the errors
     * that say the keys are unavailable, need a system update or were refused, a software answer (on Android 12
     * or later under a root that vouches for nothing, declared or not; on Android 10 and 11, where most phones
     * declare nothing, with nothing else to hide), or, with root, `ro.hardware` set to the emulator's. None is
     * low (Rules). Remembering an earlier sound check on the phone would not close these (ADR 0040: unlocking
     * wipes that memory and makes the old keys unusable, and root can erase it); decision 6's check from a second
     * phone, which pins what it saw, does.
     */
    private fun integrity(): IntegrityResult {
        // Debug builds log what the check saw when the lab turns it on; release builds have a no-op (src/release).
        val lab = AttestationLab.recorder(context)
        val keystore = try {
            AndroidAttestationKeystore()
        } catch (error: java.security.GeneralSecurityException) {
            return opening(lab, error)
        } catch (error: IOException) {
            return opening(lab, error)
        }
        val random = SecureRandom()
        // Parsed in the parsers' isolated process (ParserService), like every untrusted input: one binding for the
        // check's two keys, opened at the first parse and closed once both are done.
        return Parsers(context).use { parsers ->
            HardwareCheck(
                keystore = keystore,
                chains = ::attestationChain,
                parse = parsers::parseAttestation,
                random = random::nextBytes,
                now = ::Date,
                failure = ::failureOf,
                lab = lab,
                sdk = Build.VERSION.SDK_INT,
                codes = ::codesOf,
                labModel = AttestationLab.asksForModel(context),
            ).run()
        }
    }

    /** A check that failed before it began: AndroidKeyStore could not be opened. */
    private fun opening(lab: (AttestationSeen) -> Unit, error: Exception): IntegrityResult {
        HardwareCheck.tell(lab, AttestationSeen("failed: FAILED opening the keystore (${error.javaClass.simpleName})", null, null, emptyList()))
        return IntegrityResult(failure = IntegrityFailure.FAILED)
    }

    /** What a failed check means ([HardwareCheck.failureOf]), from the keystore's errors among its causes. */
    private fun failureOf(error: Exception): IntegrityFailure {
        val errors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            HardwareCheck.keystoreErrors(error) { cause ->
                (cause as? android.security.KeyStoreException)?.let { KeystoreError(it.numericErrorCode, it.retryPolicy) }
            }
        } else {
            emptySequence()
        }
        return HardwareCheck.failureOf(errors)
    }

    /** The keystore's numeric codes among [error]'s causes (Android 13 and later), for the lab's record alone. */
    private fun codesOf(error: Exception): List<Int> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        HardwareCheck.keystoreErrors(error) { cause ->
            (cause as? android.security.KeyStoreException)?.let { KeystoreError(it.numericErrorCode, it.retryPolicy) }
        }.map { it.code }.toList()
    } else {
        emptyList()
    }

    private fun attestationChain(): AttestationChain {
        val data = DataPackStore.get(context, NativePacks)
        return AttestationChain.load(data.active, data.bundled)
    }

    private companion object {
        const val SETTING_ADB_WIFI = "adb_wifi_enabled"
    }
}

/** AndroidKeyStore, for the hardware check: P-256 signing keys, each with an attestation of its own. */
private class AndroidAttestationKeystore : AttestationKeystore {
    private val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN) // Stores: ATTESTATION_KEY_PREFIX
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
        // HardwareCheck asks for the device's properties on Android 12 and later only. No permission: keystore2
        // passes an ordinary app's request to KeyMint, which compares the values with its factory copy.
        if (deviceProperties && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) withDeviceProperties(spec)
        generator.initialize(spec.build())
        return generator.generateKeyPair().public
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun withDeviceProperties(spec: KeyGenParameterSpec.Builder) {
        spec.setDevicePropertiesAttestationIncluded(true)
    }

    override fun chain(alias: String): List<X509Certificate> =
        store.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()

    override fun aliases(): List<String> = store.aliases().toList()

    override fun delete(alias: String) = store.deleteEntry(alias)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
    }
}
