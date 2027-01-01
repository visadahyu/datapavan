package org.visadahyu.datapavan.verifier

import android.content.Context
import org.visadahyu.datapavan.safety.Stores
import java.io.File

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

    /**
     * Whether they count now: only while the lab has put [SWITCH] into its folder of the app's files (`adb shell run-as`), so that a debug
     * build given to a tester refuses what a release build refuses. The isolated process has no files, and is told.
     */
    fun testAnswersCount(context: Context): Boolean = File(folder(context), SWITCH).isFile

    /**
     * Whether a test phone may be remembered though it is unlocked, as every emulator says it is: only while the lab has put [UNLOCKED] into its folder, so that the emulator's check sees
     * the refusal first. Of a phone that is no test's it is never asked.
     */
    fun unlockedCounts(context: Context): Boolean = File(folder(context), UNLOCKED).isFile

    /** The lab's folder: its pictures, its results and its switch. */
    fun folder(context: Context) = File(context.filesDir, Stores.VERIFIER_LAB.name)

    const val SWITCH = "test-answers-count"
    const val UNLOCKED = "unlocked-phones-count"
}
