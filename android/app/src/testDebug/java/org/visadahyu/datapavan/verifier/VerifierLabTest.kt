package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The switch that takes test roots and test builds is in debug builds alone. What a release build has in its place stands in its source set,
 * which these tests are not compiled with, so it is read; the APK itself is held to it by verifyApkRelease, by the mark.
 */
class VerifierLabTest {
    private fun source(type: String) = File("src/$type/java/org/visadahyu/datapavan/verifier/VerifierLab.kt").readText()

    @Test
    fun onlyADebugBuildHasTheSwitch() {
        assertTrue(VerifierLab.TEST_ANSWERS_COUNT)
        val release = source("release")
        assertEquals(1, Regex("""TEST_ANSWERS_COUNT\b""").findAll(release).count())
        assertTrue("const val TEST_ANSWERS_COUNT = false\n" in release)
        assertTrue(VerifierLab.MARK in source("debug") && VerifierLab.MARK !in release)
        assertEquals("a release APK is searched for the mark, and a debug APK too", listOf("\"${VerifierLab.MARK}\""), Regex("\"${VerifierLab.MARK}\"").findAll(File("build.gradle.kts").readText()).map { it.value }.toList())
    }

    /** Nothing but the check reads it, and the check by that name. */
    @Test
    fun onlyTheCheckReadsTheSwitch() {
        val readers = File("src/main").walkTopDown().filter { it.extension == "kt" && "VerifierLab" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("AnswerCheck.kt"), readers)
    }
}
