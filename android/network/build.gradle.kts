import java.security.MessageDigest
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

// The network part (ADR 0045): the tunnel, its log and the chain, as a library that only Datapavan Advanced
// includes, so that Datapavan Basic never carries the Rust engine or a reason to hold INTERNET. The
// application's build (app/build.gradle.kts) checks the merged manifest of each edition against its own
// allowlist, and that Advanced's APK holds this library's native code and keeps the methods it calls back.
android {
    namespace = "org.visadahyu.datapavan.network"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        minSdk = 29
        // The application's ABIs (app/build.gradle.kts), read by the Rust build in finalizeDsl.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        // The methods the Rust library calls back by name, which R8 must keep in the application.
        consumerProguardFiles("proguard-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // The interface to the QR decoder's isolated process (src/main/aidl, tunnel/qr/QrService.kt).
        aidl = true
    }

    testOptions {
        // OkHttp's Android platform asks android.util.Log whether to log as it starts (W8, part 1): the JVM tests of
        // the encrypted resolver's transport (dns/ExchangerTest.kt) get Android's defaults rather than a stub's error.
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        // These checks need network access and only say "a newer version exists".
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.startup.runtime)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    // OkHttp 5 (Apache-2.0), pinned, with Okio (Apache-2.0): DoH and Oblivious DoH for direct apps' names over HTTP/2
    // on Android's own TLS, from sockets the network part protects and binds to the network beneath (W8, part 1; ADR
    // 0042). No User-Agent, no Accept-Encoding, no cookies, no cache (dns/Exchanger.kt).
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    // ZXing's core library (Apache-2.0) reads the QR code of a WireGuard configuration through :shared (qr/QrPixels.kt; W7, part 2; ADR
    // 0035, question 10); the tests draw such codes with it.
    testImplementation(libs.zxing.core)
    // The JVM tests of DoH and Oblivious DoH over OkHttp (W8's fix round, review R-M4): OkHttp's own test server,
    // with TLS and HTTP/2, the same version, in tests only.
    testImplementation(libs.okhttp.mockwebserver)
}

// OkHttp's Android build starts its Android platform, which the JVM of the unit tests lacks: they get OkHttp's JVM
// build of the same version instead, on the JDK's TLS (W8's fix round, review R-M4). The app keeps the Android build.
configurations.configureEach {
    if (name.endsWith("UnitTestRuntimeClasspath") || name.endsWith("UnitTestCompileClasspath")) {
        resolutionStrategy.dependencySubstitution {
            substitute(module("com.squareup.okhttp3:okhttp-android"))
                .using(module("com.squareup.okhttp3:okhttp-jvm:${libs.versions.okhttp.get()}"))
        }
    }
}

/**
 * Builds the network part's Rust JNI library (`core/network-jni`) for every shipped ABI with cargo-ndk: the audit
 * app's task (app/build.gradle.kts), with the crate as an input.
 *
 * The cargo environment is controlled: inherited flags that could change the output are dropped, and
 * absolute paths (the cargo registry, the workspace) are remapped, so the library neither leaks the
 * builder's home directory nor differs between machines.
 *
 * Only the crate's own library is kept: cargo-ndk copies every cdylib the build makes, a dependency's too, and
 * GotaTun declares one, which nothing loads. Until the size pass (2026-11-24, ADR 0053) every Advanced APK carried
 * it beside the engine: 324,064 bytes on x86_64, 304,968 on arm64-v8a and 11,808 on armeabi-v7a.
 *
 * The crate's [features] are passed after it, none but for a lab's debug build (`lab-trace` for the A40 real-apps lab,
 * `standins-b` for option B's prototype); a task given a [refusal] fails when it runs, not when Gradle configures it, so
 * that a build of other variants goes on.
 */
abstract class CargoNdkTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val workspaceDir: DirectoryProperty

    @get:Input
    abstract val crate: Property<String>

    /** The crate's Cargo features, after `-p crate`: none, but a lab's ([labExports]) for its debug build. */
    @get:Input
    abstract val features: ListProperty<String>

    /** Why this task must not build, as for a release variant asked for the lab's trace; none to build. */
    @get:Input
    @get:Optional
    abstract val refusal: Property<String>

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

    /**
     * Each lab's Cargo feature of the network crate, with what only a library built with it holds: its JNI export, and for
     * option B's prototype a name of the engine's part too (`ALWAYS_REAL`, core/net/src/engine/standins_b.rs), since a
     * library whose engine alone was built with it has no export and carries the prototype all the same (BH8's review, m8).
     */
    private val labExports = mapOf(
        "lab-trace" to listOf("nativeLabTrace"),
        "standins-b" to listOf("nativeStandInsB", "detectportal.firefox.com"),
    )

    @TaskAction
    fun build() {
        refusal.orNull?.let { throw GradleException(it) }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val args = mutableListOf(cargo.get(), "ndk")
        abis.get().forEach { args += listOf("-t", it) }
        args += listOf("--platform", platformLevel.get().toString(), "-o", out.absolutePath)
        args += listOf("build", "--locked", "-p", crate.get())
        if (features.get().isNotEmpty()) args += listOf("--features", features.get().joinToString(","))
        if (release.get()) args += "--release"

        val dropped = setOf(
            "RUSTFLAGS", "CARGO_BUILD_RUSTFLAGS", "CARGO_ENCODED_RUSTFLAGS",
            "CARGO_TARGET_DIR", "CARGO_BUILD_TARGET_DIR",
        )
        val environment = System.getenv().filterKeys { it !in dropped && !it.startsWith("CARGO_PROFILE_") } +
            mapOf(
                "ANDROID_NDK_HOME" to ndkPath.get(),
                "CARGO_ENCODED_RUSTFLAGS" to rustFlags.get().joinToString("\u001f"),
            ) +
            // A lab's build in a target directory of its own, one for each set of features: cargo-ndk builds every ABI
            // before it copies the uplifted libraries from the target directory, so a release build beside it in the
            // shared one could otherwise swap a lab library into a release APK, or the other way round
            // (review-T-engine M1). The lab-trace build keeps the directory it always had.
            if (features.get().isEmpty()) emptyMap() else mapOf(
                "CARGO_TARGET_DIR" to workspaceDir.get().asFile.resolve("target/" + features.get().sorted().joinToString("+"))
                    .absolutePath,
            )
        execOperations.exec {
            workingDir = workspaceDir.get().asFile
            setEnvironment(environment)
            commandLine(args)
        }
        abis.get().forEach { abi ->
            val kept = out.resolve("$abi/${library.get()}")
            if (!kept.isFile) throw GradleException("cargo-ndk left no ${library.get()} for $abi in $out")
            // The library copied must be the one these features build: each lab's export in a build with its
            // feature, never in another (review-T-engine M1).
            val text = String(kept.readBytes(), Charsets.ISO_8859_1)
            labExports.flatMap { (feature, words) -> words.map { feature to it } }.forEach { (feature, word) ->
                val lab = text.contains(word)
                if (lab != feature in features.get()) {
                    throw GradleException("$kept ${if (lab) "carries" else "lacks"} $word, against this build's features")
                }
            }
            kept.parentFile.listFiles().orEmpty().filter { it != kept }.forEach { other ->
                if (!other.delete()) throw GradleException("could not remove $other from the native libraries")
            }
        }
    }
}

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

/**
 * Copies the table of tools (data/tools, W6) into the assets, for the network part to find the user's tool, and its
 * guides (W8, part 3b).
 */
abstract class ToolTable : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val table: RegularFileProperty

    /** data/app-signers' apps.tsv, signers.tsv and SOURCE: the official keys of the tools (ADR 0018). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val signers: ConfigurableFileCollection

    /** data/tools' guides.tsv, guide-steps.tsv and guide-labels.tsv: the per-tool guides for proxy mode (W8, part 3b). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val guides: ConfigurableFileCollection

    /** data/battery/steps.tsv: the makers' battery managers, step by step, for the setup checklist (W9, part 2). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val battery: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        table.get().asFile.copyTo(out.resolve("tools.tsv"))
        battery.get().asFile.copyTo(out.resolve("battery-steps.tsv"))
        signers.files.forEach { it.copyTo(out.resolve("app-signers/${it.name}")) }
        guides.files.forEach { it.copyTo(out.resolve(it.name)) }
    }
}

/**
 * Copies the table from address to organisation into the assets: the one the submodule data/asn-table pins, which
 * must be the table data/dbip-asn/SOURCE names by its SHA-256 (ADR 0036). A checkout without the submodule has an
 * empty data/asn-table: a debug build goes on without the table, but a release build of a tree that pins the
 * submodule stops, since its APK would differ from the release's with no reason given, unless
 * -Pdatapavan.withoutOrganisationTable=true says to build without it, as no release does.
 */
abstract class OrganisationTable : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val table: ConfigurableFileCollection

    /** Whether a missing table stops the build. */
    @get:Input
    abstract val required: Property<Boolean>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val file = table.files.singleOrNull()?.takeIf { it.isFile }
        if (file == null) {
            if (required.get()) {
                throw GradleException(
                    "data/asn-table/asn.bin is missing, but this tree pins data/asn-table as a submodule, and a release of " +
                        "Datapavan Advanced carries its organisation table (ADR 0036): git submodule update --init data/asn-table " +
                        "(or clone with --recurse-submodules). -Pdatapavan.withoutOrganisationTable=true builds without it, " +
                        "into an APK that is not the release's.",
                )
            }
            return
        }
        val pinned = source.get().asFile.readLines().firstOrNull { it.startsWith("table-sha256: ") }?.substringAfter(": ")?.trim()
        val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        if (actual != pinned) {
            throw GradleException(
                "data/asn-table/asn.bin is not the table data/dbip-asn/SOURCE names (table-sha256 $pinned, the file $actual): " +
                    "check out the pinned commit (git submodule update data/asn-table), or pin the new one (data/dbip-asn/update.py)",
            )
        }
        file.copyTo(out.resolve("asn.bin"))
    }
}

var shippedAbis: List<String> = emptyList()

// -Pdatapavan.labTrace=true: the A40 real-apps lab's burst trace in the engine (core/net/src/engine/labtrace.rs) and its
// JNI entry, for a debug variant alone; the lab's APK is Advanced's debug variant, built with
// -Pdatapavan.rustRelease=true too so that the engine runs as it ships. A release variant's Rust task refuses it.
val labTrace = providers.gradleProperty("datapavan.labTrace").orNull == "true"

// -Pdatapavan.standInsB=true: option B's prototype in the engine (ADR 0058, point 9; core/net/src/engine/standins_b.rs)
// and its JNI entry, for a debug variant alone, built with -Pdatapavan.rustRelease=true so that the lab measures the
// engine as it ships. A release variant's Rust task refuses it.
val standInsB = providers.gradleProperty("datapavan.standInsB").orNull == "true"

// Whether this tree pins the organisation table as the submodule data/asn-table (.gitmodules), and whether the build
// was told to go on without it (OrganisationTable).
val tablePinned = providers.fileContents(repositoryRoot.file(".gitmodules")).asText.orElse("").get()
    .lines().any { it.replace(" ", "").replace("\t", "") == "path=data/asn-table" }
val withoutTable = providers.gradleProperty("datapavan.withoutOrganisationTable").orNull == "true"

androidComponents {
    finalizeDsl { extension ->
        shippedAbis = extension.defaultConfig.ndk.abiFilters.sorted()
    }

    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar(Char::uppercase)

        val cargoTask = tasks.register<CargoNdkTask>("cargoNdk$suffix") {
            sources.from(fileTree(rustWorkspace) { exclude("target/**", "fuzz/**") })
            sources.from(rootProject.layout.projectDirectory.file("../rust-toolchain.toml"))
            // Tables compiled into the engine: the resolvers (core/net/src/resolvers.rs) and the
            // networks' owners (core/net/src/owners.rs).
            sources.from(repositoryRoot.file("data/resolvers/resolvers.tsv"))
            sources.from(repositoryRoot.file("data/owners/asns.tsv"), repositoryRoot.file("data/owners/entities.tsv"))
            // The messengers whose proxies the engine infers (core/net/src/messengers.rs, ADR 0052).
            sources.from(listOf("clients.tsv", "names.tsv", "telegram-cidr.txt").map { repositoryRoot.file("data/messengers/$it") })
            workspaceDir.set(rustWorkspace)
            crate.set("datapavan-network-jni")
            features.set(
                buildList {
                    if (labTrace && variant.buildType == "debug") add("lab-trace")
                    if (standInsB && variant.buildType == "debug") add("standins-b")
                },
            )
            val rustRelease = providers.gradleProperty("datapavan.rustRelease").orNull == "true"
            if (standInsB && variant.buildType != "debug") {
                refusal.set("-Pdatapavan.standInsB=true is for debug builds only: option B's prototype never ships in ${variant.name}")
            } else if (standInsB && !rustRelease) {
                refusal.set("-Pdatapavan.standInsB=true needs -Pdatapavan.rustRelease=true: the lab measures the shipped engine")
            } else if (labTrace && variant.buildType != "debug") {
                refusal.set("-Pdatapavan.labTrace=true is for debug builds only: the lab's trace never ships in ${variant.name}")
            } else if (labTrace && !rustRelease) {
                // The lab measures the engine as it ships (audit-T-plan 1.2), never the dev profile (review-T-engine m1).
                refusal.set("-Pdatapavan.labTrace=true needs -Pdatapavan.rustRelease=true: the lab measures the shipped engine")
            }
            library.set("libdatapavan_network.so")
            abis.set(shippedAbis)
            platformLevel.set(variant.minSdk.apiLevel)
            // -Pdatapavan.rustRelease=true: optimised Rust in a debug build too, so that the CPU check
            // (scripts/network-lab/measure.sh) measures the engine as it ships, with the debug build's
            // test entry.
            release.set(variant.buildType == "release" || rustRelease)
            cargo.set(cargoExecutable)
            cargoNdkVersion.set(cargoNdkVersionProvider)
            ndkPath.set(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.absolutePath })
            rustFlags.set(remappedRustFlags)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoTask, CargoNdkTask::outputDir)

        // The table from address to organisation, from the data repository this one pins as the submodule
        // data/asn-table (ADR 0036, "Where the table lives"): a checkout without the submodule builds without it.
        val tableTask = tasks.register<OrganisationTable>("organisationTable$suffix") {
            table.from(repositoryRoot.file("data/asn-table/asn.bin"))
            source.set(repositoryRoot.file("data/dbip-asn/SOURCE"))
            required.set(variant.buildType == "release" && tablePinned && !withoutTable)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(tableTask, OrganisationTable::outputDir)

        val toolsTask = tasks.register<ToolTable>("toolTable$suffix") {
            table.set(repositoryRoot.file("data/tools/tools.tsv"))
            signers.from(listOf("apps.tsv", "signers.tsv", "SOURCE").map { repositoryRoot.file("data/app-signers/$it") })
            guides.from(listOf("guides.tsv", "guide-steps.tsv", "guide-labels.tsv").map { repositoryRoot.file("data/tools/$it") })
            battery.set(repositoryRoot.file("data/battery/steps.tsv"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(toolsTask, ToolTable::outputDir)
    }
}

// The unit tests read these files while they run (the network part's English strings, the datasets, the engine's
// sources whose codes and addresses they hold Kotlin to), so a change to any of them must run the tests again:
// undeclared, Gradle took the tests as up to date when W7 part 2's strings moved out of strings_untranslated.xml, and
// only CI's fresh run found the two tests that still read it.
tasks.withType<Test>().configureEach {
    inputs.dir(layout.projectDirectory.dir("src/main/res/values")).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("englishStrings")
    // The limits of the profile that the sensor log's pages say too (ui/SensorPageTest.kt).
    inputs.dir(layout.projectDirectory.dir("../shared/src/main/res/values")).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("sharedEnglishStrings")
    inputs.dir(layout.projectDirectory.dir("src/debug/assets")).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("debugAssets")
    // W8: the DNS tables and the public suffix list (dns/DnsSettingsTest.kt, PublicSuffixesTest.kt), and the DNS
    // lab's test certificates (dns/ExchangerTest.kt).
    inputs.files(
        listOf(
            "data/app-signers", "data/tools", "data/battery", "data/odoh", "data/dns-presets", "data/public-suffix", "scripts/dnslab/certs",
            // W8, part 3b: the guides' pages, which the screen must match, and the test tool's labels.
            "docs/site/guides", "scripts/test-tool/res",
            // W8, part 3a: tracker blocking's table and exceptions, εxodus's trackers and the owners' tables (blocking/*Test.kt).
            "data/blocking", "data/exodus", "data/owners",
            // The A40 real-apps lab's forced arm: the fixture whose rewrite the engine reads too (blocking/LabForceTest.kt).
            "core/net/testdata/lab-force",
        )
            .map { repositoryRoot.dir(it) },
    ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("repositoryData")
    inputs.files(
        listOf("core/net/src/engine.rs", "core/net/src/wireguard/config.rs", "core/network-jni/src/lib.rs")
            .map { repositoryRoot.file(it) },
    ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("engineSources")
}
