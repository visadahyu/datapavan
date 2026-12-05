// SPDX-License-Identifier: Apache-2.0
// Gradle's part of scripts/check.sh resolve and prepush: a task, prepushResolve, in every project, that reads the files
// of the external modules of every configuration Gradle can resolve there, so that running it resolves, and downloads
// where missing, each one, and builds nothing: the plugins' markers (resolved before any task: CI's flake of 2026-11-20, -23
// and -24), the libraries, the tests' classpaths, Kotlin's compiler and its plugins, lint's own jars. CI's build job runs
// it before its gates, with retries (check.sh resolve); the pre-push check runs it with --refresh-dependencies, which
// makes Gradle ask the repositories again for each module's metadata rather than trust its cache. Dependency
// verification (android/gradle/verification-metadata.xml) checks every artifact as in any build. AAPT2's binary, which the
// Android plugin fetches its own way while it builds, is resolved here too, in the root project, at the version the
// verification metadata pins for the Android plugin in gradle/libs.versions.toml, so that the release workflow's build
// can run offline once this has run (docs/ci-flakes.md, the row of run 47528268463). Left out: the Play SDK Index that
// lint reads, which a release build's lint vital does without when Gradle is offline.
//
// A project's own outputs are left out: Android's configurations need the consumer's attributes to choose among
// them, and they are no dependency from outside.
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

// AAPT2's binary for this computer, at the version pinned for the Android plugin: one version, or the run fails, named.
fun aapt2(project: Project): FileCollection {
    val agp = Regex("^agp = \"([^\"]+)\"$", RegexOption.MULTILINE)
        .find(project.file("gradle/libs.versions.toml").readText())?.groupValues?.get(1)
        ?: throw GradleException("prepushResolve: no agp version in gradle/libs.versions.toml")
    val pinned = Regex("<component group=\"com\\.android\\.tools\\.build\" name=\"aapt2\" version=\"(${Regex.escape(agp)}-[0-9]+)\">")
        .findAll(project.file("gradle/verification-metadata.xml").readText()).map { it.groupValues[1] }.toSet()
    val version = pinned.singleOrNull()
        ?: throw GradleException("prepushResolve: AAPT2 for the Android plugin $agp is pinned ${pinned.size} times in the verification metadata, not once")
    // The project builds on Linux on x86-64 alone (README), the one classifier the verification metadata pins.
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    if ("linux" !in os || arch !in setOf("amd64", "x86_64")) {
        throw GradleException("prepushResolve: AAPT2 is pinned for Linux on x86-64 only, not $os on $arch")
    }
    val classifier = "linux"
    val configuration = project.configurations.detachedConfiguration(
        project.dependencies.create("com.android.tools.build:aapt2:$version:$classifier"),
    )
    configuration.isTransitive = false
    return configuration
}

allprojects {
    tasks.register("prepushResolve") {
        description = "Resolves the external modules of every resolvable configuration (scripts/check.sh prepush)."
        // Configured when the task graph is made, after every plugin has added its configurations.
        val resolvable = configurations.filter { it.isCanBeResolved }
        val modules = resolvable.map { configuration ->
            configuration.incoming.artifactView {
                componentFilter { it is ModuleComponentIdentifier }
            }.files
        } + listOfNotNull(if (project == project.rootProject) aapt2(project) else null)
        // Read here, not left to Gradle's own walk of a task's inputs, which a task with no outputs may skip.
        doLast {
            val files = modules.sumOf { it.files.size }
            if (modules.isNotEmpty()) logger.quiet("$path: ${modules.size} configurations resolved, $files files")
        }
    }
}
