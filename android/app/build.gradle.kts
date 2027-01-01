import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The edition (ADR 0045; ADR 0031 for Google Play), chosen with -Pdatapavan.edition:
// - "basic", the default: Datapavan Basic, which never has network access;
// - "play": Datapavan Basic for Google Play, under its own package, which Google signs: org.visadahyu.datapavan.lite,
//   which Google Play holds, so the package keeps its name;
// - "advanced": Datapavan Advanced, which adds the network part's tunnel, log and chain (the :network library).
// A property rather than a product flavour, so that every task, output path and recipe (F-Droid,
// scripts/reproducible.sh, CI) still builds Basic exactly as before.
val edition = providers.gradleProperty("datapavan.edition").orNull ?: "basic"
check(edition in setOf("basic", "play", "advanced")) { "-Pdatapavan.edition is basic, play or advanced, not '$edition'" }
val editionName = edition
val play = edition == "play"
val advanced = edition == "advanced"
val editionApplicationId = when (edition) {
    "play" -> "org.visadahyu.datapavan.lite"
    "advanced" -> "org.visadahyu.datapavan.advanced"
    else -> "org.visadahyu.datapavan"
}

// -Pdatapavan.labPackage=true: Advanced's debug build under a package of its own, org.visadahyu.datapavan.advanced.lab,
// named "Datapavan Advanced lab", so that it installs beside a released Advanced and deletes nothing: BH2's spike of the
// sensor log on the maintainer's own Galaxy A56, which keeps its Advanced 0.2.1 (the maintainer, 2026-12-21;
// lab/sensor-log/run.sh --calls). Only the debug build type takes the suffix, so no release task can make it; it needs
// the lab's trace, which only a debug build has (network/build.gradle.kts). Everything Android keys on the package
// follows it: the two providers' authorities and the removed permission are ${applicationId}'s, ":network" is the
// package's own process, and the app defines no permission (below).
val labPackage = providers.gradleProperty("datapavan.labPackage").orNull == "true"
check(!labPackage || advanced) { "-Pdatapavan.labPackage=true is for Advanced only (-Pdatapavan.edition=advanced)" }
check(!labPackage || providers.gradleProperty("datapavan.labTrace").orNull == "true") {
    "-Pdatapavan.labPackage=true is the lab's build: it needs -Pdatapavan.labTrace=true (and -Pdatapavan.rustRelease=true)"
}

// Advanced builds in a directory of its own, so that switching editions rebuilds nothing of the other's,
// and Basic's outputs stay where every script and recipe looks for them. Each edition also keeps a task
// history of its own (Gradle's project cache): with one history, a task that runs again for one edition
// deletes the outputs it made for the other, such as the other edition's APK.
if (advanced) layout.buildDirectory.set(layout.projectDirectory.dir("build-advanced"))
val advancedCache = ".gradle-advanced"
check((gradle.startParameter.projectCacheDir?.name == advancedCache) == advanced) {
    if (advanced) "Build Advanced with --project-cache-dir $advancedCache, so that it keeps a task history of its own"
    else "--project-cache-dir $advancedCache is for Advanced only (-Pdatapavan.edition=advanced)"
}

// One allowlist per edition (ADR 0045, decision 9), checked on the merged manifest, so that no library adds
// a permission, an app query or an open door unnoticed. Fewer is fine; anything else fails the build. Each
// permission maps to the android:maxSdkVersion it must carry, or "" for none.
val basicPermissions = mapOf(
    // Every installed app; an audit with a filtered list would be incomplete by design (ADR 0014).
    "android.permission.QUERY_ALL_PACKAGES" to "",
    // Usage access, special access that the user grants in Settings (ADR 0022).
    "android.permission.PACKAGE_USAGE_STATS" to "",
    // Which networks there are, and whether a VPN is active.
    "android.permission.ACCESS_NETWORK_STATE" to "",
    // Hides other apps' overlays from Datapavan's windows, Android 12 and later (ADR 0040).
    "android.permission.HIDE_OVERLAY_WINDOWS" to "",
    // Android 14 and 15 tell the app of a screenshot of its screen or a recording of it, which it says calmly (ADR 0040,
    // decisions 1 and 4; W9's threat model's fixes, M8). Normal; neither reads the picture.
    "android.permission.DETECT_SCREEN_CAPTURE" to "",
    "android.permission.DETECT_SCREEN_RECORDING" to "",
)
// What the network part adds in Advanced (ADR 0034).
val networkPermissions = mapOf(
    // Sockets, to pass each app's traffic on to where it was going.
    "android.permission.INTERNET" to "",
    // Only Android 10 and 11 need it, to follow the network under the tunnel.
    "android.permission.CHANGE_NETWORK_STATE" to "30",
    "android.permission.POST_NOTIFICATIONS" to "",
    // Android 17: other apps' traffic to the local network leaves through the network part's sockets.
    "android.permission.ACCESS_LOCAL_NETWORK" to "",
)
// The development permission of Android's own record of last use, which the user gives once over USB (ADR 0060, decision 4), and
// the manifest that declares it. Not in Basic for Google Play: its list does not hold it, so an upload that declares it cannot be
// built, and its release APK may name neither call it opens (below; scripts/check-record.py --absent reads the bundle itself).
val grantPermissions: Map<String, String> = if (play) emptyMap() else mapOf("android.permission.GET_APP_OPS_STATS" to "")
val grantManifest = "src/grant/AndroidManifest.xml"
// The live camera that reads another phone's codes (ADR 0071, unit 2b), and the manifest that declares it: in Basic, from Google Play too, and never in Advanced,
// which has the internet and is only ever the phone that is checked.
val cameraPermissions: Map<String, String> = if (advanced) emptyMap() else mapOf("android.permission.CAMERA" to "")
val cameraManifest = "src/camera/AndroidManifest.xml"
val allowedPermissions = basicPermissions + grantPermissions + cameraPermissions + if (advanced) networkPermissions else emptyMap()
// What users are taught each edition never holds (ADR 0045, decisions 1, 3 and 4). The build refuses them by
// name as well, so that a wider allowlist cannot quietly break the sentence.
val neverRequested = if (advanced) {
    listOf(
        "CAMERA", "RECORD_AUDIO",
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS",
        "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH",
        "READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS",
    ).map { "android.permission.$it" }
} else {
    listOf("android.permission.INTERNET")
}
// And what no edition asks for, by name: DUMP opens every system service's own dump, notifications and accounts among them, to a
// computer's grant as the one above does (ADR 0060, decision 4). The profile installer is guarded by it, which is no request.
val refusedPermissions = neverRequested + "android.permission.DUMP"
check(refusedPermissions.none { it in allowedPermissions }) { "The $edition allowlist holds a permission the edition never requests" }
// The permissions the editions define: none (ADR 0049, decision 3, as decided on 2026-11-30). A permission the app
// defines is one its old signing key must keep through a key rotation, or Android refuses the update; with none, a
// rotation takes from a key that leaked every capability but installed data, on each phone that installs the rotated
// release. androidx.core's DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION is
// removed in app/src/main/AndroidManifest.xml, and receivers registered at run time take only protected system
// broadcasts (shared/.../safety/SystemBroadcasts.kt, scripts/check-receivers.py).
val allowedPermissionDefinitions = emptyList<String>()
// Exported components, each with the permission that guards it ("" for none): the launcher entry, the PanicKit
// responder, which any app may send a trigger and which reads nothing of the intent but its action and its sender (ADR
// 0047, decision 7; W9, part 1), and androidx's profile installer, which only the shell's DUMP may reach. Advanced's
// debug builds also export the network screen for the emulator checks (network/src/debug).
val allowedExported = mapOf(
    "org.visadahyu.datapavan.MainActivity" to "",
    "org.visadahyu.datapavan.panic.PanicActivity" to "",
    "androidx.profileinstaller.ProfileInstallReceiver" to "android.permission.DUMP",
)
// Advanced's own exported components beyond the shared ones (W9, part 2; ADR 0034): its two Quick Settings tiles, which
// only SystemUI may bind, and the long press's way to "Now", which SystemUI starts for QS_TILE_PREFERENCES and which
// reads nothing of its intent; and the home-screen widget's receiver (ADR 0046, decision 2 (b)), which reads nothing of it either.
val allowedExportedAdvanced: Map<String, String> = mapOf(
    "org.visadahyu.datapavan.network.tiles.NetworkTile" to "android.permission.BIND_QUICK_SETTINGS_TILE",
    "org.visadahyu.datapavan.network.tiles.PauseTile" to "android.permission.BIND_QUICK_SETTINGS_TILE",
    "org.visadahyu.datapavan.network.tiles.TilePreferencesActivity" to "",
    "org.visadahyu.datapavan.network.widget.NowWidget" to "",
)
val allowedExportedInDebug = if (advanced) {
    mapOf(
        "org.visadahyu.datapavan.network.MainActivity" to "", "org.visadahyu.datapavan.network.setup.SetupActivity" to "",
        "org.visadahyu.datapavan.network.GuideActivity" to "", "org.visadahyu.datapavan.network.ProfileActivity" to "",
        "org.visadahyu.datapavan.network.ChosenActivity" to "",
    )
} else {
    emptyMap()
}

// The services that parse untrusted input, which must stay in an isolated process (ADR 0045, decision 9): the audit's
// parsers and the readers of a check from a second phone (ADR 0071) in every edition, and in Advanced the QR decoder of a WireGuard configuration's picture (W7, part 2).
val isolatedServices = buildList {
    add("org.visadahyu.datapavan.audit.ParserService")
    add("org.visadahyu.datapavan.verifier.SecondPhoneService")
    if (advanced) add("org.visadahyu.datapavan.network.tunnel.qr.QrService")
}

// The native libraries each APK must carry, with the JNI symbol each must export (core/jni and NativeCore.kt;
// core/network-jni and Engine.kt), and those it must not: Basic never carries the network part's engine. One name
// for both lists, so that the check of Basic cannot drift from the library Advanced carries.
val networkLibrary = "libdatapavan_network.so"
val requiredLibraries = buildMap {
    put("libdatapavan.so", "Java_org_visadahyu_datapavan_core_NativeCore_version")
    if (advanced) put(networkLibrary, "Java_org_visadahyu_datapavan_network_Engine_nativeStart")
}
val forbiddenLibraries = if (advanced) emptyList() else listOf(networkLibrary)
// The native libraries the Java and Kotlin dependencies bring, which an APK may carry beside those above:
// androidx.graphics:graphics-path's, which Compose's ui-graphics brings. Any other fails the APK check.
val dependencyNativeLibraries = listOf("libandroidx.graphics.path.so")
// The methods of NetworkVpnService that the network part's library calls back by name (core/network-jni/src/lib.rs),
// which R8 must neither remove nor rename (network/proguard-rules.pro): read from the library's source itself, each
// `jni_str!` name with the `jni_sig!` after it, so that the check cannot drift from the calls (W9, the threat model's
// fixes, K-1: a list written here missed `localAllowed` and `toolRefused`, which release builds then lost).
val jniCallbackSource: File? = if (advanced) rootProject.file("../core/network-jni/src/lib.rs") else null
val jniCallbackClass = "Lorg/visadahyu/datapavan/network/NetworkVpnService;"

// The licence texts every APK carries under assets/licences/ (NOTICE, W7's fix round, review M4): NOTICE, LICENSE,
// and the texts of every crate inside its native libraries (licences/, scripts/licences.py); Advanced adds the network
// part's library's, with GotaTun's, whose package carries none. scripts/check.sh android checks the release APKs hold
// them. The licence screen offers them in this order and reads its list of components from them (ui/LicenceList.kt),
// with the table of the Java and Kotlin libraries, which checkJvmComponents holds to each variant's classpath (W7, part
// 2).
val licenceFiles = buildList {
    add("NOTICE")
    add("LICENSE")
    add("licences/native-core.txt")
    if (advanced) {
        add("licences/native-network.txt")
        add("licences/MPL-2.0.txt")
        add("licences/gotatun-BSD-3-Clause.txt")
    }
    add("licences/jvm-components.tsv")
}

android {
    namespace = "org.visadahyu.datapavan"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = editionApplicationId
        minSdk = 29
        targetSdk = 37
        // Basic's version, on lines of their own: docs/RELEASE.md and the release scripts read them.
        versionCode = 7
        versionName = "0.3.0"
        // Advanced's version, on one line that the release scripts read as it is. Basic and Advanced share one
        // version line: Datapavan Advanced 0.3.0 comes from the same commit as Datapavan Basic 0.3.0, and
        // scripts/prepare-signing.sh refuses Advanced at another versionName (ADR 0045; the maintainer, 2026-11-14).
        // 0.2.0, at codes 4 and 1, was tagged and never released (CHANGELOG.md).
        if (advanced) { versionCode = 4; versionName = "0.3.0" }
        // Basic on Google Play (ADR 0031; the maintainer, 2026-11-29): a code line of its own, since the closed test's
        // uploads took codes ahead of the open channels' (0.1.3-ct1 at 4, 0.2.0-ct2 at 5); each upload takes the next
        // code, and a release carries the release's versionName (scripts/prepare-signing.sh). Code 6 went to 0.2.0,
        // tagged and never uploaded, and 7 to 0.2.1.
        if (play) { versionCode = 9; versionName = "0.3.0" }
        // The release's date, set with the version (docs/RELEASE.md, step 1). The app has no internet
        // access, so this date is all it knows of how old it is (Release.kt).
        buildConfigField("String", "RELEASE_DATE", "\"2027-01-06\"")
        // Basic on Google Play ("play"): Google Play updates it, so it says nothing of newer versions; About
        // names both editions.
        buildConfigField("boolean", "PLAY", play.toString())
        // Whether the network part is in this build: the audit then opens it from its network page.
        buildConfigField("boolean", "ADVANCED", advanced.toString())
        // What users are taught this edition never asks for, the build's own list, for the page "Is this copy
        // genuine?" (ADR 0045, decision 4).
        buildConfigField("String", "NEVER_REQUESTED", "\"${neverRequested.joinToString(",")}\"")
        // And all it may ask for, the build's allowlist: in Advanced, a copy that asks for anything else is not
        // genuine (review b3 of W5's second part, R11).
        buildConfigField("String", "ALLOWED_PERMISSIONS", "\"${allowedPermissions.keys.joinToString(",")}\"")
        // The files the APK carries under assets/licences/, by name and in order, for the licence screen.
        buildConfigField("String", "LICENCE_FILES", "\"${licenceFiles.joinToString(",") { it.substringAfterLast('/') }}\"")
        // Every edition's name carries Datapavan and the edition, in Latin letters in every language,
        // Google Play included, so that no one takes Basic for the full app (ADR 0045, decision 1).
        resValue("string", "app_name", if (advanced) "Datapavan Advanced" else "Datapavan Basic")
        manifestPlaceholders["appIcon"] = if (advanced) "@mipmap/ic_launcher_advanced" else "@mipmap/ic_launcher"
        // The ABIs we ship: arm64 for real phones; 32-bit ARM for the many low-cost phones whose
        // Android is 32-bit although their processor is not; x86_64 for the emulator and ChromeOS.
        // This list is the single source of truth; the Rust build reads it in finalizeDsl.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    buildTypes {
        debug {
            isPseudoLocalesEnabled = true
            // The lab's package beside a released Advanced (-Pdatapavan.labPackage, above), with a name of its own in the
            // launcher and Settings.
            if (labPackage) {
                applicationIdSuffix = ".lab"
                resValue("string", "app_name", "Datapavan Advanced lab")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        // app_name differs by edition (above).
        resValues = true
        // The interface to the parsers' isolated process (src/main/aidl, audit/ParserService.kt).
        aidl = true
    }

    androidResources {
        // Advanced: the network part's table from address to organisation (ADR 0036) is read in place, which needs
        // it stored.
        if (advanced) noCompress += "bin"
        generateLocaleConfig = true
        // Ship only the languages we translate. Without this, library translations for ~85
        // languages are bundled and the UI would mix languages on unsupported locales.
        localeFilters += listOf("en", "fr", "de", "fa", "ru", "zh-rCN", "es", "ar")
        // No source pool in the protobuf resources that go into the Play bundle: AGP names each resource's origin by
        // its folder's place among all resource folders sorted by absolute path, the Gradle home's included, so the
        // numbers moved with where the checkout lies (W9 part 4, the release workflow's first dry run). Nothing in the
        // project reads the pool, and aapt2 leaves it out of an APK's binary resources: both editions' APKs kept their
        // bytes with this set.
        additionalParameters += "--exclude-sources"
    }

    // The language can be chosen in the app (ADR 0027), so every install carries all of them, also
    // from an app bundle.
    bundle {
        language {
            enableSplit = false
        }
    }

    // Google's encrypted dependency report is opaque to users and rejected by F-Droid.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // These checks need network access and only say "a newer version exists".
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

// R8's mapping alone in the Play bundle: the Compose plugin otherwise appends its group-key mapping, which reads class
// files in the file system's order and keeps the last of keys that several classes share, so two builds of one commit
// wrote different maps (W9 part 4, the release workflow's first dry run; KT-91927). Play's deobfuscation of Compose's
// group-key stack traces goes with it; R8's own deobfuscation stays.
composeCompiler {
    includeComposeMappingFile = false
}

dependencies {
    implementation(project(":shared"))
    if (advanced) implementation(project(":network"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.startup.runtime)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    testImplementation(libs.junit)
}

/**
 * Builds the Rust JNI library for every shipped ABI with cargo-ndk.
 *
 * The cargo environment is controlled: inherited flags that could change the output are dropped, and
 * absolute paths (the cargo registry, the workspace) are remapped, so the library neither leaks the
 * builder's home directory nor differs between machines.
 *
 * Only the crate's own library is kept: cargo-ndk copies every cdylib the build makes, a dependency's too
 * (network/build.gradle.kts's task says what that cost Advanced until the size pass, ADR 0053).
 */
abstract class CargoNdkTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val workspaceDir: DirectoryProperty

    /** The file name of the crate's library, the one file kept for each ABI. */
    @get:Input
    abstract val library: Property<String>

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val platformLevel: Property<Int>

    @get:Input
    abstract val release: Property<Boolean>

    @get:Input
    abstract val cargo: Property<String>

    @get:Input
    abstract val cargoNdkVersion: Property<String>

    @get:Input
    abstract val ndkPath: Property<String>

    @get:Input
    abstract val rustFlags: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val args = mutableListOf(cargo.get(), "ndk")
        abis.get().forEach { args += listOf("-t", it) }
        args += listOf("--platform", platformLevel.get().toString(), "-o", out.absolutePath)
        args += listOf("build", "--locked", "-p", "datapavan-jni")
        if (release.get()) args += "--release"

        val dropped = setOf(
            "RUSTFLAGS", "CARGO_BUILD_RUSTFLAGS", "CARGO_ENCODED_RUSTFLAGS",
            "CARGO_TARGET_DIR", "CARGO_BUILD_TARGET_DIR",
        )
        val environment = System.getenv().filterKeys { it !in dropped && !it.startsWith("CARGO_PROFILE_") } +
            mapOf(
                "ANDROID_NDK_HOME" to ndkPath.get(),
                "CARGO_ENCODED_RUSTFLAGS" to rustFlags.get().joinToString("\u001f"),
            )
        execOperations.exec {
            workingDir = workspaceDir.get().asFile
            setEnvironment(environment)
            commandLine(args)
        }
        abis.get().forEach { abi ->
            val kept = out.resolve("$abi/${library.get()}")
            if (!kept.isFile) throw GradleException("cargo-ndk left no ${library.get()} for $abi in $out")
            kept.parentFile.listFiles().orEmpty().filter { it != kept }.forEach { other ->
                if (!other.delete()) throw GradleException("could not remove $other from the native libraries")
            }
        }
    }
}

/**
 * Copies the licence texts ([licenceFiles]) into the assets, under `licences/`, each by its own name, once
 * [JvmComponentsCheck] has passed for the variant: the table of Java and Kotlin libraries reaches no APK unchecked.
 */
abstract class LicenceTexts : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val texts: ConfigurableFileCollection

    /** The report of the variant's [JvmComponentsCheck], which so runs before the texts are copied. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val checked: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile.resolve("licences")
        outputDir.get().asFile.deleteRecursively()
        out.mkdirs()
        texts.files.forEach { it.copyTo(out.resolve(it.name)) }
    }
}

/**
 * Holds `licences/jvm-components.tsv`, the licence screen's list of the Java and Kotlin libraries, to the variant's
 * runtime classpath (W7, part 2): it fails for a module no row of the edition covers, so that a library added later
 * cannot be missing from the screen, and for a row of the edition that covers no module, so that the screen lists
 * nothing the APK does not carry. BOMs and other platforms are not modules of the APK; the project's own modules
 * (`:shared`, `:network`) are Datapavan's, under LICENSE. A row's licence text must be one of the files the APK carries.
 */
abstract class JvmComponentsCheck : DefaultTask() {
    @get:Input
    abstract val edition: Property<String>

    /** The variant's runtime classpath, resolved: each module as `group:artifact:version`. */
    @get:Input
    abstract val modules: ListProperty<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val table: RegularFileProperty

    /** The names of the files the APK carries under `assets/licences/`. */
    @get:Input
    abstract val texts: ListProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val editions = setOf("basic", "play", "advanced")
        val problems = mutableListOf<String>()
        data class Row(val line: Int, val pattern: String, val name: String, val licence: String, val editions: Set<String>, val text: String)
        val rows = table.get().asFile.readLines().withIndex()
            .filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }
            .mapNotNull { (index, line) ->
                val fields = line.split('\t')
                if (fields.size != 5 || fields.any { it.isBlank() }) {
                    problems += "line ${index + 1} is not five fields by tabs: $line"
                    return@mapNotNull null
                }
                val named = if (fields[3] == "all") editions else fields[3].split(',').toSet()
                if (named.isEmpty() || !editions.containsAll(named)) problems += "line ${index + 1} names an unknown edition: ${fields[3]}"
                if (fields[4] !in texts.get()) problems += "line ${index + 1}'s licence text ${fields[4]} is not one the APK carries"
                Row(index + 1, fields[0], fields[1], fields[2], named, fields[4])
            }
            .filter { edition.get() in it.editions }
        fun Row.covers(module: String): Boolean {
            val group = module.substringBefore(':')
            return when {
                ':' in pattern -> module == pattern
                pattern.endsWith(".*") -> pattern.removeSuffix(".*").let { group == it || group.startsWith("$it.") }
                else -> group == pattern
            }
        }
        // The report keeps each module's resolved version too: scripts/sbom.py reads it as the edition's classpath.
        val lines = mutableListOf<String>()
        val named = modules.get().map { it.substringBeforeLast(':') }
        for ((coordinates, module) in modules.get().zip(named)) {
            val row = rows.firstOrNull { it.covers(module) }
            if (row == null) problems += "the module $module has no row" else lines += "OK $coordinates: ${row.name}, ${row.licence}"
        }
        for (row in rows.filter { row -> named.none { row.covers(it) } }) {
            problems += "line ${row.line} (${row.pattern}) covers no module of the ${edition.get()} edition"
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "licences/jvm-components.tsv does not match the ${edition.get()} edition's runtime classpath (the licence screen's list, W7):\n  " +
                    problems.joinToString("\n  "),
            )
        }
        report.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

/**
 * The modules of a resolved classpath, as `group:artifact:version`: every component reached through real dependencies (not
 * constraints alone) that Maven Central or Google's repository serves, but platforms (BOMs), which put nothing in
 * the APK.
 */
object ClasspathModules {
    fun of(root: org.gradle.api.artifacts.result.ResolvedComponentResult): List<String> {
        val seen = mutableSetOf<org.gradle.api.artifacts.component.ComponentIdentifier>()
        val found = sortedSetOf<String>()
        val stack = ArrayDeque(listOf(root))
        while (stack.isNotEmpty()) {
            val component = stack.removeLast()
            if (!seen.add(component.id)) continue
            val id = component.id
            if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier) {
                val platform = component.variants.any { variant ->
                    @Suppress("UNCHECKED_CAST")
                    val category = variant.attributes.keySet().firstOrNull { it.name == "org.gradle.category" }
                        as org.gradle.api.attributes.Attribute<Any>?
                    category != null && variant.attributes.getAttribute(category).toString() in setOf("platform", "enforced-platform")
                }
                if (!platform) found += "${id.group}:${id.module}:${id.version}"
            }
            component.dependencies
                .filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                .filter { !it.isConstraint }
                .forEach { stack += it.selected }
        }
        return found.toList()
    }
}

/**
 * Builds the payload of the data pack (ADR 0015 and 0017, docs/DATA-PACKS.md) from `data/`: a header
 * with the sequence, date and keys from `data/PACK` and one line per file, then the files. Every
 * dataset goes in with its LICENSE, SOURCE and REUSE sidecar files, but not the scripts that produce
 * it. The APK carries the payload as `assets/data/bundled.payload`, and a published pack is the same
 * payload, signed. Files are sorted by path, so the same data always gives the same bytes.
 */
abstract class BundledDataTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dataDir: DirectoryProperty

    /** Keys trusted in addition to those in `data/PACK`: the test key, in debug builds only. */
    @get:Input
    abstract val extraKeys: ListProperty<String>

    /**
     * A policy of the public record held in addition to those of `data/transparency` (ADR 0062, decision 5): the made-up
     * log's, whose keys are public, in debug builds only. It gets a row of its own at the end of `policies.tsv`.
     */
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val extraPolicy: RegularFileProperty

    /**
     * Whether this is a pack to publish (`dataPayload`), which must be dated no earlier than any dataset it holds:
     * the app refuses an imported pack whose attestation list is dated after the pack (ADR 0040), and no pack can
     * have been made before the data in it was fetched. The APK's own pack is not held to it, since `data/PACK`'s
     * date is the last published pack's, while the datasets are updated between releases.
     */
    @get:Input
    abstract val publishing: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun build() {
        val source = dataDir.get().asFile
        val fields = source.resolve("PACK").readLines()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.substringBefore(' ') to it.substringAfter(' ', "") }
        fun all(name: String) = fields.filter { it.first == name }.map { it.second }
        fun single(name: String, format: Regex) = all(name).singleOrNull()?.takeIf(format::matches)
            ?: throw GradleException("data/PACK needs one '$name' line matching $format")
        val unknown = fields.map { it.first }.toSet() - setOf("sequence", "date", "key", "revoked")
        if (unknown.isNotEmpty()) throw GradleException("data/PACK has unknown lines: $unknown")
        val key = Regex("RW[A-Za-z0-9+/]{54}")
        val keys = (all("key") + extraKeys.get()).distinct()
        val revoked = all("revoked")
        (keys + revoked).firstOrNull { !key.matches(it) }?.let { throw GradleException("data/PACK: not a signify public key: $it") }

        // The same rules as the Rust reader (core/engine/src/datapack.rs), checked here so that a
        // bad name fails the build rather than the app.
        val path = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*(/[A-Za-z0-9_-][A-Za-z0-9._-]*)*")
        val files = source.walkTopDown()
            .filter { it.isFile && it.parentFile != source && it.extension !in setOf("py", "sh") && !it.name.startsWith(".") }
            // Datasets that only the network part uses go into Advanced's APK, not the audit app's (ADR 0036): the
            // organisation table (its converter in dbip-asn, the table itself in the asn-table submodule), and the
            // resolvers and the messengers (ADR 0052) compiled into the network part's engine.
            .filter {
                it.relativeTo(source).invariantSeparatorsPath.substringBefore('/') !in setOf("dbip-asn", "asn-table", "resolvers", "messengers")
            }
            .map { it.relativeTo(source).invariantSeparatorsPath to it }
            .sortedBy { it.first }
            .toList()
        files.firstOrNull { (name, _) -> !path.matches(name) || name.length > 128 }
            ?.let { throw GradleException("data/${it.first}: the name cannot go into a data pack") }

        val date = single("date", Regex("[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])"))
        if (publishing.get()) {
            val made = try {
                LocalDate.parse(date)
            } catch (_: DateTimeParseException) {
                throw GradleException("data/PACK: the date $date is no day of the calendar")
            }
            // As the app reads a SOURCE (DataPackRules.retrieved): the date that starts its first retrieved: line.
            val late = files.filter { (name, _) -> name.endsWith("/SOURCE") }.mapNotNull { (name, file) ->
                val line = file.readLines().firstOrNull { it.startsWith("retrieved:") }
                val retrieved = line?.substringAfter(':')?.trim()?.take(10)
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                when {
                    retrieved == null -> "data/$name has no retrieved: date"
                    retrieved.isAfter(made) -> "data/$name was retrieved on $retrieved, after the pack's date $date"
                    else -> null
                }
            }
            if (late.isNotEmpty()) {
                throw GradleException(
                    "This pack cannot be published: ${late.joinToString("; ")}. Set data/PACK's date to the day the " +
                        "pack is made, and raise its sequence (docs/DATA-PACKS.md, \"Publishing a pack\").",
                )
            }
        }
        val contents = files.associateTo(sortedMapOf()) { (name, file) -> name to file.readBytes() }
        extraPolicy.orNull?.asFile?.let { policy ->
            val text = policy.readBytes()
            val sha256 = MessageDigest.getInstance("SHA-256").digest(text).joinToString("") { "%02x".format(it) }
            val table = "transparency/policies.tsv"
            contents["transparency/${policy.name}"] = text
            contents[table] = contents.getValue(table) +
                "${policy.nameWithoutExtension.removePrefix("policy-")}\t$sha256\t-\n".toByteArray(Charsets.US_ASCII)
        }
        val header = buildString {
            append("datapavan-data-pack 1\n")
            append("sequence ${single("sequence", Regex("[1-9][0-9]{0,8}"))}\n")
            append("date $date\n")
            keys.forEach { append("key $it\n") }
            revoked.forEach { append("revoked $it\n") }
            contents.forEach { (name, bytes) -> append("file $name ${bytes.size}\n") }
            append("end\n")
        }
        outputDir.get().asFile.deleteRecursively()
        val target = outputDir.get().asFile.resolve("data/bundled.payload")
        target.parentFile.mkdirs()
        target.outputStream().use { out ->
            out.write(header.toByteArray(Charsets.US_ASCII))
            contents.values.forEach(out::write)
        }
    }
}

/**
 * Verifies the merged manifest against the edition's allowlist and passes it on unchanged. Wired as a
 * transform of MERGED_MANIFEST, so every consumer (APK, bundle, install) depends on it and cannot bypass
 * it. It checks <uses-permission> and <uses-permission-sdk-23> (with their maxSdkVersion), the permissions
 * the edition never requests, <permission> definitions (signature only), <queries> (the one launcher
 * intent, nothing else), every exported component with the permission that guards it, that no phone is
 * kept from installing it by a part that it lacks (<uses-feature>, which the camera's permission asks for
 * where the manifest does not say otherwise), that no
 * package shares this one's UID, and that no <instrumentation> is declared: on Android 11 to 16 an app that holds
 * GET_APP_OPS_STATS and instruments itself reads every app's history of use, which Datapavan says it does not do
 * (ADR 0060, amended 2026-12-22), and Android starts only a declared one.
 */
abstract class ManifestAllowlistCheck : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val edition: Property<String>

    @get:Input
    abstract val permissions: MapProperty<String, String>

    @get:Input
    abstract val never: ListProperty<String>

    @get:Input
    abstract val definitions: ListProperty<String>

    @get:Input
    abstract val exported: MapProperty<String, String>

    /** Services that must run isolated and unexported: the parsers of untrusted input. */
    @get:Input
    abstract val isolated: ListProperty<String>

    @get:OutputFile
    abstract val checkedManifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val androidNs = "http://schemas.android.com/apk/res/android"
        val source = mergedManifest.get().asFile
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(source)
        fun elements(tag: String) = document.getElementsByTagName(tag).let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
        }
        fun org.w3c.dom.Element.android(name: String) = getAttributeNS(androidNs, name)
        val problems = mutableListOf<String>()
        // Packages that share a UID share their permissions: a shared UID with an app that holds INTERNET
        // would give it to this one, whatever this manifest requests (ADR 0045, decision 9).
        if (document.documentElement.getAttributeNS(androidNs, "sharedUserId").isNotEmpty()) {
            problems += "shares a UID with other packages (android:sharedUserId)"
        }
        for (element in elements("instrumentation")) {
            problems += "declares the instrumentation ${element.android("name")}, which opens Android's history of use to a holder of GET_APP_OPS_STATS (ADR 0060)"
        }
        for (element in elements("uses-permission") + elements("uses-permission-sdk-23")) {
            val name = element.android("name")
            val maxSdk = element.android("maxSdkVersion")
            when {
                name in never.get() -> problems += "requests $name, which this edition never requests"
                name !in permissions.get() -> problems += "requests $name"
                // A map cannot hold null, so "" means "no maxSdkVersion".
                maxSdk != permissions.get().getValue(name) -> problems += "requests $name with maxSdkVersion '$maxSdk'"
            }
        }
        val optional = elements("uses-feature").filter { it.android("required") == "false" }.map { it.android("name") }.toSet()
        for (element in elements("uses-feature")) {
            if (element.android("name") !in optional) problems += "needs ${element.android("name")} of a phone to be installed on it"
        }
        // Android reads these two out of the camera's permission.
        if (elements("uses-permission").any { it.android("name") == "android.permission.CAMERA" }) {
            for (name in listOf("android.hardware.camera", "android.hardware.camera.autofocus") - optional) problems += "needs $name of a phone, by the camera's permission"
        }
        for (element in elements("permission")) {
            val name = element.android("name")
            if (name !in definitions.get() || element.android("protectionLevel") != "signature") {
                problems += "defines $name (${element.android("protectionLevel")})"
            }
        }
        for (queries in elements("queries")) {
            val children = queries.childNodes.let { nodes -> (0 until nodes.length).map { nodes.item(it) } }
                .filterIsInstance<org.w3c.dom.Element>()
            for (child in children) {
                val actions = child.getElementsByTagName("action").let { n -> (0 until n.length).map { (n.item(it) as org.w3c.dom.Element).android("name") } }
                val categories = child.getElementsByTagName("category").let { n -> (0 until n.length).map { (n.item(it) as org.w3c.dom.Element).android("name") } }
                val launcher = child.tagName == "intent" && actions == listOf("android.intent.action.MAIN") &&
                    categories == listOf("android.intent.category.LAUNCHER") && child.getElementsByTagName("data").length == 0
                if (!launcher) problems += "queries <${child.tagName}> ${actions + categories}"
            }
        }
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            for (element in elements(tag).filter { it.android("exported") == "true" }) {
                val name = element.android("name")
                val guard = element.android("permission")
                if (exported.get()[name] != guard) problems += "exports $tag $name (permission '$guard')"
            }
        }
        for (name in isolated.get()) {
            val service = elements("service").firstOrNull { it.android("name") == name }
            if (service == null || service.android("isolatedProcess") != "true" || service.android("exported") != "false") {
                problems += "does not run $name isolated and unexported"
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException("The ${edition.get()} edition's merged manifest holds what its allowlist does not allow (ADR 0045):\n  " + problems.joinToString("\n  "))
        }
        source.copyTo(checkedManifest.get().asFile, overwrite = true)
    }
}

/**
 * Fails if a built APK lacks a native library the edition needs for a shipped ABI, if a library does not
 * export its JNI symbol, if it carries one the edition must not (Basic never carries the network part's engine), if it
 * carries any other native library than these and its Java and Kotlin libraries' own (a library no one named ships
 * unchecked: until the size pass of 2026-11-24, ADR 0053, every Advanced APK carried GotaTun's own cdylib beside the
 * engine), or if the APK's code lacks a method a library calls back by name: R8 would have removed or renamed it, and
 * the engine would fail at run time without a word. Fails too if the code calls any of Android's telephony but what the
 * card of the SIM reads (ADR 0050).
 */
abstract class ApkNativeLibraryCheck : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val loader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val abis: ListProperty<String>

    /** Each library the APK must carry, with the JNI symbol it must export. */
    @get:Input
    abstract val libraries: MapProperty<String, String>

    /** Files of the project's own that the APK must carry unchanged, which nothing else would miss: each by its path in the APK and its SHA-256. */
    @get:Input
    abstract val carried: MapProperty<String, String>

    @get:Input
    abstract val forbidden: ListProperty<String>

    /** The native libraries of the APK's Java and Kotlin dependencies, which it may carry beside [libraries]. */
    @get:Input
    abstract val dependencyLibraries: ListProperty<String>

    /**
     * The network part's JNI library's source (core/network-jni/src/lib.rs), whose calls back into [callbackClass] this
     * check reads ([jniCallbacks]); unset for an edition without that library.
     */
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val callbackSource: RegularFileProperty

    /** The class those calls go to, as a dex type descriptor. */
    @get:Input
    abstract val callbackClass: Property<String>

    /** The debug builds' lab record's logcat tag (src/debug/.../AttestationLab.kt), and whether this APK holds it. */
    @get:Input
    abstract val labTag: Property<String>

    @get:Input
    abstract val labTagExpected: Property<Boolean>

    /**
     * Names neither the APK's native libraries nor its code may hold: for a release APK the A40 real-apps lab's trace
     * (`nativeLabTrace`), which only the lab's debug build has (android/network/build.gradle.kts, -Pdatapavan.labTrace),
     * option B's prototype (`nativeStandInsB`, the dump's word `standins-b`, and a name of its engine's part, which a
     * library built with that part alone holds; -Pdatapavan.standInsB), the Verifier's switch (src/debug/.../VerifierLab.kt),
     * and the words of BH2's spike of the sensor log and of BH3's of Android's record of use, which only debug builds carry
     * (network/src/debug); and in Basic for Google Play the calls that read that record (ADR 0060, decision 4).
     */
    @get:Input
    abstract val absentNames: ListProperty<String>

    /**
     * Names the code of no APK may hold, debug or release, each with why: the calls that would read Android's history of
     * use with GET_APP_OPS_STATS, which Datapavan says it does not do (ADR 0060, amended 2026-12-22), and those that give
     * a phone number, an IMSI or an ICCID (ADR 0050). [ManifestAllowlistCheck] refuses the declaration they need.
     */
    @get:Input
    abstract val neverNames: MapProperty<String, String>

    /**
     * The methods of Android's telephony (`android.telephony` and all under it) that the APK's code calls, each as
     * `Lclass;->name(parameters)return`: every one must be there, which shows that this check reads them, and any other is
     * refused. So neither a number of the phone or the SIM, nor the network or the country the phone is in now, comes in
     * with a call that needs no permission (ADR 0050).
     */
    @get:Input
    abstract val telephonyMethods: SetProperty<String>

    /** Calls the check of [telephonyMethods] has to refuse, tried at every run before the APK's own. */
    @get:Input
    abstract val telephonyPlanted: SetProperty<String>

    /** What a debug APK holds of Android's telephony beside those: calls in libraries' code that R8 takes out of a release. */
    @get:Input
    abstract val telephonyOfLibraries: SetProperty<String>

    /**
     * The methods of Android's telephony among [methods] that neither set names. A class's own initialiser is no call: D8
     * writes one into a debug APK for each class newer than the oldest Android the app runs on.
     */
    private fun telephonyRefused(methods: Set<String>): List<String> = methods.filter {
        it.trimStart('[').startsWith("Landroid/telephony/") && !it.endsWith("-><clinit>()V") &&
            it !in telephonyMethods.get() && it !in telephonyOfLibraries.get()
    }.sorted()

    /**
     * The name of the made-up log's policy (scripts/testdata), and whether this APK's own data pack holds it: a debug APK
     * must, so that this check is shown to see it, and a release APK must not (ADR 0062, decision 5).
     */
    @get:Input
    abstract val testPolicy: Property<String>

    @get:Input
    abstract val testPolicyExpected: Property<Boolean>

    /**
     * Names the APK's code must hold: the positive control of [absentNames] for the words only a debug build has, so that
     * the release check is shown to look for words that exist (for Advanced's debug APK, the sensor log spike's dump).
     */
    @get:Input
    abstract val presentNames: ListProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val artifacts = loader.get().load(apkDirectory.get())
            ?: throw GradleException("No APK found in ${apkDirectory.get().asFile}")
        val lines = mutableListOf<String>()
        val planted = telephonyPlanted.get() - telephonyOfLibraries.get()
        if (telephonyRefused(telephonyMethods.get() + planted) != planted.sorted()) {
            throw GradleException("The check of Android's telephony does not refuse each of $planted, and nothing else")
        }
        artifacts.elements.forEach { element ->
            val apk = File(element.outputFile).name
            ZipFile(element.outputFile).use { zip ->
                abis.get().forEach { abi ->
                    libraries.get().forEach { (library, symbol) ->
                        val entry = zip.getEntry("lib/$abi/$library")
                            ?: throw GradleException("${element.outputFile}: lib/$abi/$library is missing")
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        if (!String(bytes, Charsets.ISO_8859_1).contains(symbol)) {
                            throw GradleException("${element.outputFile}: lib/$abi/$library does not export $symbol")
                        }
                        lines += "OK $apk lib/$abi/$library (${bytes.size} bytes)"
                    }
                }
                forbidden.get().forEach { library ->
                    zip.entries().asSequence().firstOrNull { it.name.endsWith("/$library") }?.let {
                        throw GradleException("${element.outputFile}: ${it.name} is in an edition that must not carry it")
                    }
                    lines += "OK $apk has no $library"
                }
                val expected = libraries.get().keys + dependencyLibraries.get()
                zip.entries().asSequence().filter { it.name.startsWith("lib/") && !it.isDirectory }.forEach { entry ->
                    val path = entry.name.split('/')
                    if (path.size != 3 || path[1] !in abis.get() || path[2] !in expected) {
                        throw GradleException("${element.outputFile}: ${entry.name} is no native library this edition expects")
                    }
                }
                lines += "OK $apk holds no other native library"
                carried.get().forEach { (path, sha256) ->
                    val entry = zip.getEntry(path) ?: throw GradleException("${element.outputFile}: $path is missing")
                    val sum = MessageDigest.getInstance("SHA-256").digest(zip.getInputStream(entry).use { it.readBytes() }).joinToString("") { "%02x".format(it) }
                    if (sum != sha256) throw GradleException("${element.outputFile}: $path is not the repository's: $sum")
                    lines += "OK $apk carries $path"
                }
                val dexes = zip.entries().asSequence().filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }.toList()
                val code = dexes.joinToString("") { String(it, Charsets.ISO_8859_1) }
                // Each method the library calls back, by its name and its signature, among the methods the dex files
                // declare or call: one R8 removed or renamed is in none.
                val methods = dexes.flatMapTo(HashSet()) { dexMethods(it) }
                val refused = telephonyRefused(methods)
                if (refused.isNotEmpty()) {
                    throw GradleException("${element.outputFile}: its code calls Android's telephony beyond what ADR 0050's card of the SIM reads, and in Advanced ADR 0060's sensor log: $refused")
                }
                val missing = telephonyMethods.get() - methods
                if (missing.isNotEmpty()) throw GradleException("${element.outputFile}: its code does not call $missing, so this check may not see its telephony")
                lines += "OK $apk calls ${telephonyMethods.get().size} methods of Android's telephony and no other"
                if (callbackSource.isPresent) {
                    jniCallbacks(callbackSource.get().asFile.readText()).forEach { (name, signature) ->
                        val method = "${callbackClass.get()}->$name$signature"
                        if (method !in methods) {
                            throw GradleException(
                                "${element.outputFile}: no method $name$signature in ${callbackClass.get()}; the network part's library calls it by name (network/proguard-rules.pro)",
                            )
                        }
                        lines += "OK $apk keeps $name$signature"
                    }
                }
                // The hardware check's lab record logs certificate chains: debug builds only (ADR 0040). A debug
                // APK must hold its tag, so that this check is shown to see it, and a release APK must not.
                val tag = labTag.get()
                if (code.contains(tag) != labTagExpected.get()) {
                    throw GradleException(
                        if (labTagExpected.get()) "${element.outputFile}: the lab record's tag $tag is missing, so this check cannot see it"
                        else "${element.outputFile}: holds the lab record's tag $tag, which only debug builds may (ADR 0040)",
                    )
                }
                lines += if (labTagExpected.get()) "OK $apk holds the lab record" else "OK $apk has no lab record"
                val payload = zip.getEntry("assets/data/bundled.payload")
                    ?: throw GradleException("${element.outputFile}: assets/data/bundled.payload is missing")
                val data = String(zip.getInputStream(payload).use { it.readBytes() }, Charsets.ISO_8859_1)
                if (data.contains(testPolicy.get()) != testPolicyExpected.get()) {
                    throw GradleException(
                        if (testPolicyExpected.get()) "${element.outputFile}: its data has no ${testPolicy.get()}, so this check cannot see it"
                        else "${element.outputFile}: its data holds ${testPolicy.get()}, the made-up log that only debug builds may trust (ADR 0062)",
                    )
                }
                lines += if (testPolicyExpected.get()) "OK $apk trusts the made-up log" else "OK $apk trusts no made-up log"
                // The lab's trace: neither exported by a native library nor declared in the code of a release APK.
                absentNames.get().forEach { name ->
                    zip.entries().asSequence().filter { it.name.startsWith("lib/") && !it.isDirectory }.forEach { entry ->
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        if (String(bytes, Charsets.ISO_8859_1).contains(name)) {
                            throw GradleException("${element.outputFile}: ${entry.name} names $name, which only the lab's debug build may")
                        }
                    }
                    if (code.contains(name)) throw GradleException("${element.outputFile}: its code names $name, which only the lab's debug build may")
                    lines += "OK $apk names no $name"
                }
                neverNames.get().forEach { (name, why) ->
                    if (code.contains(name)) throw GradleException("${element.outputFile}: its code names $name, which no edition may: it reads $why")
                    lines += "OK $apk never names $name"
                }
                presentNames.get().forEach { name ->
                    if (!code.contains(name)) {
                        throw GradleException("${element.outputFile}: its code does not name $name, so the release check of it cannot see it")
                    }
                    lines += "OK $apk names $name"
                }

            }
        }
        report.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }

    /**
     * The methods the network part's JNI library calls back by name, read from its source ([source], core/network-jni/src/
     * lib.rs): each `jni_str!("name")` followed by its `jni_sig!("signature")`, as `call_method` takes them. A `jni_str!`
     * written any other way fails the build, so that a call this reading misses is never left unchecked.
     */
    private fun jniCallbacks(source: String): List<Pair<String, String>> {
        val pairs = Regex("""jni_str!\("(\w+)"\)\s*,\s*jni_sig!\("([^"]+)"\)""").findAll(source)
            .map { it.groupValues[1] to it.groupValues[2] }.toList()
        val names = Regex("""jni_str!\(""").findAll(source).count()
        if (pairs.isEmpty() || pairs.size != names) {
            throw GradleException(
                "core/network-jni/src/lib.rs: ${pairs.size} calls back read of $names jni_str! names; the APK check reads only jni_str!(\"name\"), jni_sig!(\"signature\")",
            )
        }
        return pairs.distinct()
    }

    /**
     * The methods a dex file declares or calls ([dex]), each as `Lclass;->name(parameters)return`: its `method_ids` table,
     * read through `type_ids`, `proto_ids` and `string_ids` at the offsets the dex format's header gives. The names here are
     * ASCII.
     */
    private fun dexMethods(dex: ByteArray): Set<String> {
        val buffer = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        fun u4(at: Int) = buffer.getInt(at)
        fun u2(at: Int) = buffer.getShort(at).toInt() and 0xffff
        val strings = u4(0x3C)
        val types = u4(0x44)
        val protos = u4(0x4C)
        val methodCount = u4(0x58)
        val methods = u4(0x5C)
        fun string(index: Int): String {
            var at = u4(strings + 4 * index)
            while (dex[at].toInt() and 0x80 != 0) at++ // the ULEB128 length in UTF-16 units
            at++
            var end = at
            while (dex[end] != 0.toByte()) end++
            return String(dex, at, end - at, Charsets.UTF_8)
        }
        fun type(index: Int) = string(u4(types + 4 * index))
        fun proto(index: Int): String {
            val at = protos + 12 * index
            val parameters = u4(at + 8)
            val list = if (parameters == 0) "" else (0 until u4(parameters)).joinToString("") { type(u2(parameters + 4 + 2 * it)) }
            return "($list)${type(u4(at + 4))}"
        }
        return (0 until methodCount).mapTo(HashSet()) { i ->
            val at = methods + 8 * i
            "${type(u2(at))}->${string(u4(at + 4))}${proto(u2(at + 2))}"
        }
    }
}

// Every call of Android's telephony that both editions make: the card of the SIM's (audit/Sim.kt, SimCollector;
// docs/YOUR-NUMBER.md). None needs a permission. A new one is a decision of ADR 0050's kind, and is added here.
val simCardCalls = setOf(
    "Landroid/telephony/SubscriptionManager;->getDefaultSubscriptionId()I",
    "Landroid/telephony/SubscriptionManager;->isUsableSubscriptionId(I)Z",
    "Landroid/telephony/TelephonyManager;->createForSubscriptionId(I)Landroid/telephony/TelephonyManager;",
    "Landroid/telephony/TelephonyManager;->getSimState()I",
    "Landroid/telephony/TelephonyManager;->getSimOperatorName()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getSimCarrierIdName()Ljava/lang/CharSequence;",
    "Landroid/telephony/TelephonyManager;->getSimOperator()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getSimCountryIso()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->hasCarrierPrivileges()Z",
)

// Advanced's alone, for its sensor log on Android 10 and 11 (SensorPhone.kt; ADR 0060, decision 1): whether any call rings or
// runs, which a listener is told with no permission. A number comes with it only for an app that holds READ_CALL_LOG, which
// this build refuses, or carrier privileges (Android's reference of onCallStateChanged; the class's note has the code read);
// the listener reads the state alone.
val sensorLogCalls = setOf(
    "Landroid/telephony/PhoneStateListener;-><init>(Ljava/util/concurrent/Executor;)V",
    "Landroid/telephony/TelephonyManager;->listen(Landroid/telephony/PhoneStateListener;I)V",
)

// AndroidX Core's own helpers for telephony (androidx.core.telephony), which nothing here calls: in debug APKs alone, since R8
// takes them out of a release, where the check allows none of them.
val androidxTelephonyCalls = setOf(
    "Landroid/telephony/SubscriptionManager;->getSlotIndex(I)I",
    "Landroid/telephony/TelephonyManager;->getImei()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getSubscriptionId()I",
    "Landroid/telephony/mbms/ServiceInfo;->getNameForLocale(Ljava/util/Locale;)Ljava/lang/CharSequence;",
    "Landroid/telephony/mbms/ServiceInfo;->getNamedContentLocales()Ljava/util/Set;",
)

// What the check above must refuse, among it the calls that the review of ADR 0050's card found passing: numbers, the
// network and the country the phone is in now, another SIM's state, and a class of a package below.
val refusedTelephonyCalls = setOf(
    "Landroid/telephony/SubscriptionManager;->getPhoneNumber(I)Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getImei()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getVoiceMailNumber()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getNetworkCountryIso()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getNetworkOperator()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getSimState(I)I",
    "Landroid/telephony/TelephonyManager;->getAllCellInfo()Ljava/util/List;",
    "Landroid/telephony/SubscriptionInfo;->getIccId()Ljava/lang/String;",
    "[Landroid/telephony/SubscriptionInfo;->clone()Ljava/lang/Object;",
    "Landroid/telephony/euicc/EuiccManager;->getEid()Ljava/lang/String;",
    "Landroid/telephony/TelephonyManager;->getCallState()I",
    "Landroid/telephony/TelephonyManager;->registerTelephonyCallback(Ljava/util/concurrent/Executor;Landroid/telephony/TelephonyCallback;)V",
)

val repositoryRoot = rootProject.layout.projectDirectory.dir("..")
val rustWorkspace = rootProject.layout.projectDirectory.dir("../core")
val cargoHome = providers.environmentVariable("CARGO_HOME")
    .orElse(providers.systemProperty("user.home").map { "$it/.cargo" })
val cargoExecutable = providers.environmentVariable("CARGO")
    .orElse(cargoHome.map { home -> File(home, "bin/cargo").let { if (it.canExecute()) it.path else "cargo" } })
val cargoNdkVersionProvider = providers.exec { commandLine(cargoExecutable.get(), "ndk", "--version") }
    .standardOutput.asText.map { it.trim() }
val remappedRustFlags = cargoHome.map { home ->
    listOf(
        "--remap-path-prefix=$home/registry/src=/cargo/registry/src",
        "--remap-path-prefix=${repositoryRoot.asFile.absolutePath}=/datapavan",
        // crates.io's sources by a short name in the panic locations, /c/<crate>-<version>/..., about 5.6 KB less per
        // ABI (the cold paths' third pass, ADR 0053). rustc applies the last remap that matches, so another registry
        // keeps the first one's name. The directory is cargo's own for crates.io with the pinned toolchain
        // (rust-toolchain.toml); scripts/check.sh android fails a library that names it again.
        "--remap-path-prefix=$home/registry/src/index.crates.io-1949cf8c6b5b557f=/c",
    )
}

// The unit tests read these files of the repository while they run (the datasets, the attestation test data,
// the release key, the lab record's capture script), so a change to any of them must run the tests again.
tasks.withType<Test>().configureEach {
    inputs.dir(repositoryRoot.dir("data")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("repositoryData")
    inputs.dir(repositoryRoot.dir("core/engine/testdata")).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("engineTestData")
    inputs.file(repositoryRoot.file("keys/datapavan-release.pem")).withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("releaseKey")
    inputs.file(repositoryRoot.file("scripts/attestation-chain-from-logcat.py")).withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("labCaptureScript")
    // The licence screen's lists and texts (ui/LicenceList.kt), which its tests read as the APK carries them.
    inputs.dir(repositoryRoot.dir("licences")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("licenceTexts")
    inputs.files(repositoryRoot.file("NOTICE"), repositoryRoot.file("LICENSE")).withPathSensitivity(PathSensitivity.NAME_ONLY)
        .withPropertyName("noticeAndLicence")
    // The app's strings, and the website's pages on the number and the SIM that the app names (ui/NumberSectionsTest.kt).
    inputs.files(fileTree("src/main/res") { include("values*/strings.xml") }).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("appStrings")
    inputs.files(fileTree(repositoryRoot.dir("docs/site")) { include("your-number/index.html", "*/your-number/index.html") })
        .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("numberPages")
    // What the lab's fixtures declare of the push services' components (audit/PushBuildsTest.kt).
    inputs.files(fileTree(repositoryRoot.dir("lab/own-connection/fixture")) { include("push/AndroidManifest.xml", "pushes/AndroidManifest.xml") })
        .withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("pushFixtures")
}

// The data-signing test key (scripts/testdata), whose secret half is public: debug builds trust it so
// that imports can be tested, and release builds never do.
// The made-up log whose proofs debug builds take, with public, thrown-away keys (scripts/testdata/README.md, ADR 0062).
val testRecordPolicy = repositoryRoot.file("scripts/testdata/policy-datapavan-test.txt")
val testSubmitKey = repositoryRoot.file("scripts/testdata/public-record-test.tsv").asFile.readLines()
    .single { it.startsWith("submit\t") }.substringAfterLast('\t')
val testDataKey = providers.fileContents(repositoryRoot.file("scripts/testdata/datapack-test.pub"))
    .asText.map { it.lines()[1] }

// The payload of a pack to publish, without the test key; it is signed offline (docs/DATA-PACKS.md).
tasks.register<BundledDataTask>("dataPayload") {
    dataDir.set(repositoryRoot.dir("data"))
    extraKeys.set(emptyList())
    publishing.set(true)
    outputDir.set(layout.buildDirectory.dir("datapack"))
}

var shippedAbis: List<String> = emptyList()

androidComponents {
    finalizeDsl { extension ->
        shippedAbis = extension.defaultConfig.ndk.abiFilters.sorted()
        extension.buildTypes.forEach { buildType ->
            check(buildType.ndk.abiFilters.isEmpty()) {
                "Set ABIs only in defaultConfig.ndk.abiFilters; build type '${buildType.name}' overrides them."
            }
        }
    }

    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar(Char::uppercase)

        val cargoTask = tasks.register<CargoNdkTask>("cargoNdk$suffix") {
            sources.from(fileTree(rustWorkspace) { exclude("target/**", "fuzz/**") })
            sources.from(rootProject.layout.projectDirectory.file("../rust-toolchain.toml"))
            workspaceDir.set(rustWorkspace)
            library.set("libdatapavan.so")
            abis.set(shippedAbis)
            platformLevel.set(variant.minSdk.apiLevel)
            release.set(variant.buildType == "release")
            cargo.set(cargoExecutable)
            cargoNdkVersion.set(cargoNdkVersionProvider)
            ndkPath.set(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.absolutePath })
            rustFlags.set(remappedRustFlags)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoTask, CargoNdkTask::outputDir)

        // The licence screen's list of Java and Kotlin libraries against this variant's classpath (W7, part 2).
        val jvmComponents = tasks.register<JvmComponentsCheck>("checkJvmComponents$suffix") {
            edition.set(editionName)
            modules.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { ClasspathModules.of(it) })
            table.set(repositoryRoot.file("licences/jvm-components.tsv"))
            texts.set(licenceFiles.map { it.substringAfterLast('/') })
            report.set(layout.buildDirectory.file("reports/jvm-components/${variant.name}.txt"))
        }
        val licencesTask = tasks.register<LicenceTexts>("licenceTexts$suffix") {
            texts.from(licenceFiles.map { repositoryRoot.file(it) })
            checked.from(jvmComponents.flatMap { it.report })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(licencesTask, LicenceTexts::outputDir)

        val dataTask = tasks.register<BundledDataTask>("bundledData$suffix") {
            dataDir.set(repositoryRoot.dir("data"))
            extraKeys.set(if (variant.buildType == "debug") testDataKey.map(::listOf) else provider { emptyList() })
            if (variant.buildType == "debug") extraPolicy.set(testRecordPolicy)
            publishing.set(false)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(dataTask, BundledDataTask::outputDir)

        if (!play) variant.sources.manifests.addStaticManifestFile(grantManifest)
        if (!advanced) variant.sources.manifests.addStaticManifestFile(cameraManifest)
        val manifestCheck = tasks.register<ManifestAllowlistCheck>("checkManifest$suffix") {
            edition.set(editionName)
            permissions.set(allowedPermissions)
            never.set(refusedPermissions)
            definitions.set(allowedPermissionDefinitions)
            val shipped = allowedExported + if (advanced) allowedExportedAdvanced else emptyMap()
            exported.set(if (variant.buildType == "debug") shipped + allowedExportedInDebug else shipped)
            isolated.set(isolatedServices)
        }
        variant.artifacts.use(manifestCheck)
            .wiredWithFiles(ManifestAllowlistCheck::mergedManifest, ManifestAllowlistCheck::checkedManifest)
            .toTransform(SingleArtifact.MERGED_MANIFEST)

        tasks.register<ApkNativeLibraryCheck>("verifyApk$suffix") {
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            loader.set(variant.artifacts.getBuiltArtifactsLoader())
            abis.set(shippedAbis)
            libraries.set(requiredLibraries)
            forbidden.set(forbiddenLibraries)
            // The dictionary of the Verifier's answers (shared/.../verifier/AnswerPacking.kt), without which no answer is made or read.
            carried.set(
                providers.fileContents(rootProject.layout.projectDirectory.file("shared/src/main/resources/verifier/answer-1.dictionary")).asBytes
                    .map { bytes -> mapOf("verifier/answer-1.dictionary" to MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }) },
            )
            dependencyLibraries.set(dependencyNativeLibraries)
            jniCallbackSource?.let { callbackSource.set(it) }
            callbackClass.set(jniCallbackClass)
            labTag.set("DatapavanAttestationLab")
            labTagExpected.set(variant.buildType == "debug")
            testPolicy.set("policy-datapavan-test")
            testPolicyExpected.set(variant.buildType == "debug")
            // The labs' words, which only their debug builds may hold: the A40 lab's trace, and option B's prototype, its
            // export and the dump's command word (its plan's audit, m14), and a name only its engine's part holds
            // (BH8's review, m8).
            val labs = listOf("nativeLabTrace", "nativeStandInsB", "standins-b", "detectportal.firefox.com")
            // BH2's and BH3's spikes (network/src/debug/.../SensorSpike.kt and OpsSpike.kt): their
            // dump's words; and in Basic for Google Play the two calls that read the record of use, not the permission's name,
            // by which it asks Android whether Advanced holds it.
            val spikes = listOf("sensor-session", "sensor-row", "sensor-use", "sensor-ahead", "sensor-made-day", "sensor-started", "sensor-ops-read")
            val recordCalls = listOf("getPackagesForOps", "getOpsForPackage")
            // The Verifier's switch, which takes the answers of test builds and test roots (src/debug/.../VerifierLab.kt; ADR 0071, decision 6).
            val verifierLab = "DatapavanVerifierLab"
            absentNames.set(if (variant.buildType == "debug") emptyList() else labs + testSubmitKey + verifierLab + spikes + if (play) recordCalls else emptyList())
            neverNames.set(
                listOf("getHistoricalOps", "startInstrumentation").associateWith { "Android's history of use (ADR 0060)" } +
                    listOf("getLine1Number", "getSubscriberId", "getSimSerialNumber", "getIccId").associateWith { "a number of the user's SIM (ADR 0050)" },
            )
            telephonyMethods.set(simCardCalls + if (advanced) sensorLogCalls else emptySet())
            telephonyPlanted.set(refusedTelephonyCalls)
            telephonyOfLibraries.set(if (variant.buildType == "debug") androidxTelephonyCalls else emptySet())
            // Their positive control: Advanced's debug APK holds the spikes' words (Basic carries no network part), and the release APK
            // of each edition but Play's the two calls, so that Play's check is shown to look for what is there.
            presentNames.set(
                when (variant.buildType) {
                    "release" -> recordCalls.filter { !play }
                    "debug" -> listOf(testSubmitKey, verifierLab) + if (advanced) spikes else emptyList()
                    else -> emptyList()
                },
            )
            report.set(layout.buildDirectory.file("reports/apk-native/${variant.name}.txt"))
        }
    }
}
