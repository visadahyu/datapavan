// SPDX-License-Identifier: Apache-2.0
// Maven Central's modules from Google's mirror of Maven Central, for the release workflow alone (docs/ci-flakes.md, the
// row of run 47528268463). The release build has no cache by design, so every run asks Maven Central for every module
// from the shared addresses GitHub's runners leave from, which Maven Central answers with 429 at times. When it does,
// the workflow puts this file in Gradle's init.d, and every later Gradle run of the job, the fetch's next try and the
// offline build, takes Maven Central's modules from the mirror instead.
//
// Only the address changes. The repositories' order, Google's exclusive groups and everything else in
// android/settings.gradle.kts stay as they are, and dependency verification (android/gradle/verification-metadata.xml,
// metadata included) checks every file's SHA-256 wherever it came from, so the mirror can serve only the bytes pinned.
// The project's own build files never name the mirror: F-Droid, and every other build, ask Maven Central itself.

val central = "https://repo.maven.apache.org/maven2"
val mirror = "https://maven-central.storage-download.googleapis.com/maven2/"

fun toMirror(repositories: RepositoryHandler) {
    repositories.all {
        val repository = this
        if (repository is MavenArtifactRepository && repository.url.toString().trimEnd('/') == central) {
            repository.setUrl(mirror)
            logger.lifecycle("Maven Central's modules from Google's mirror: ${repository.name} is $mirror")
        }
    }
}

beforeSettings {
    toMirror(pluginManagement.repositories)
    toMirror(dependencyResolutionManagement.repositories)
}
