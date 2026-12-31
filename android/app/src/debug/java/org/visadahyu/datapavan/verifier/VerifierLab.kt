package org.visadahyu.datapavan.verifier

/**
 * Debug builds alone take the answers of test phones (ADR 0071, decision 6): from an emulator, whose keys lie under Google's
 * test root or AOSP's published one and in software, and from a Datapavan that is signed with another key than a release's.
 * Without them no emulator could show a check from end to end. Release builds have `false` in its place (src/release), and
 * verifyApkRelease fails for an APK that holds [MARK].
 */
internal object VerifierLab {
    /** What a debug APK holds and a release APK must not; build.gradle.kts names it too. */
    const val MARK = "DatapavanVerifierLab"

    /** Read from the mark, so that no build has one without the other. */
    val TEST_ANSWERS_COUNT: Boolean = MARK.isNotEmpty()
}
