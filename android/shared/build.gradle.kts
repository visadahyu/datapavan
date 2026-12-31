plugins {
    alias(libs.plugins.android.library)
    // The root composable of every screen (safety/ProtectedContent.kt) and the screens both editions share for ADR
    // 0047's profile and PanicKit (W9, part 1).
    alias(libs.plugins.kotlin.compose)
}

// Code every edition shares (ADR 0045, decision 10): the rules that judge a copy's signing key (ADR 0018),
// the protection of every screen (ADR 0040), and ADR 0047's profile, its wipes and the PanicKit responder's rules. A
// library rather than a source directory added to each module, since Advanced includes the network part's module and
// would otherwise compile the same classes twice.
android {
    namespace = "org.visadahyu.datapavan.shared"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // The keyboard's flag is set on an EditorInfo, a plain holder of fields: Android's defaults in the JVM tests
        // rather than a stub's error (safety/ProtectedContentTest.kt).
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
    // The same versions as the application's, through Compose's bill of materials.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    // Reads and draws QR codes, in both editions (qr/): the check from a second phone (ADR 0071, decision 11), and Advanced's import of
    // a WireGuard configuration (ADR 0035, question 10), which brought it. No dependencies of its own.
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
}

// The page "If Datapavan is wrong" is held to its English words and to the project's published address (safety/SayWrongTest.kt), so a change to any
// of them must run the tests again.
tasks.withType<Test>().configureEach {
    inputs.dir(layout.projectDirectory.dir("src/main/res/values")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("englishStrings")
    inputs.files(listOf("SECURITY.md", "docs/REVIEW.md").map { rootProject.layout.projectDirectory.file("../$it") })
        .withPathSensitivity(PathSensitivity.NAME_ONLY).withPropertyName("publishedAddress")
    // The certificates that the dictionary of the Verifier's answers holds (verifier/AnswerPackingTest.kt).
    inputs.dir(rootProject.layout.projectDirectory.dir("../core/engine/testdata/keyattestation")).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("attestationCorpus")
    inputs.file(rootProject.layout.projectDirectory.file("../docs/site/privacy/index.html")).withPathSensitivity(PathSensitivity.NONE).withPropertyName("privacyPage")
}
