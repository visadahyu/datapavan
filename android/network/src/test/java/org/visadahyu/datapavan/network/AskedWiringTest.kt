package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the rule for what a page asks Android for ([org.visadahyu.datapavan.network.lock.Asked], held by AskedTest) is tied to the
 * page, the screen's turning off and the switch, read in the sources: those run on a phone alone.
 * `scripts/verify-wireguard-import.sh`, step 9, shows it done.
 */
class AskedWiringTest {
    private fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readLines()
        .filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }

    private fun List<String>.body(start: String): String {
        val from = indexOfFirst { start in it }
        assertTrue("no $start", from >= 0)
        val indent = this[from].takeWhile { it == ' ' }
        return drop(from).let { rest -> rest.take(1 + rest.drop(1).indexOfFirst { it == "$indent}" }) }.joinToString(" ") { it.trim() }
    }

    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place, in: $this", at >= 0)
        at + part.length
    }

    @Test
    fun everyScreenOfAndroidsForAFileIsOpenedByTheRuleAndItsAnswerComesByIt() {
        val page = source("MainActivity.kt")
        for (launcher in listOf("openFile", "pickPicture", "takePhoto")) {
            val opened = page.filter { "$launcher.launch(" in it }
            assertEquals("one place opens $launcher: $opened", 1, opened.size)
            assertTrue("through the rule: $opened", "askAndroid { $launcher.launch(" in opened.single())
            page.body("private val $launcher = ").has("answered(")
        }
        // The camera's leave goes before its answer waits for the code; a choice is taken only once the screen is set up.
        page.body("private val takePhoto = ").has("Capture.revoke(", "answered(")
        page.body("private fun takeAnswer()").has("if (!ready) return", "AppLock.isOpen(this)", "asked.tellLost(open)", "asked.take(open)")
        page.body("private fun opened(").has("ready = true", "AppLock.gate.collect")
        // The request and the photo come back before the lock, so that they go with the screen also where no code is given.
        page.body("override fun onCreate(").has("SAVED_CAPTURE", "asked.restore(", "LockGate.guard(")
    }

    @Test
    fun theScreensTurningOffAndPanicForgetTheRequestBeforeTheTasksEnd() {
        val process = source("NetworkProcess.kt")
        process.body("private class ScreenWatch").has("AppLock.lock(context)", "if (profile) LockGate.forgetAsked()", "ScreenProtection.finishTasksAtScreenOff(")
        process.body("if (action == Profile.ACTION_LOCK)").has("AppLock.lock(app)", "LockGate.forgetAsked()", "ScreenProtection.finishTasks(app)")
        // Not at the process's start, where a page made anew still waits for its answer to say that it was not kept.
        process.body("class ProfileReceiver").has("if (action == Profile.ACTION_APPLY && Profile.on(app)) LockGate.profileOn(app)")
        assertTrue("LockGate.profileOn" !in process.body("fun apply(context: Context)"))
        source("MainActivity.kt").body("override fun forgetAsked()").has("asked.forget()", "letGoOfPhoto()")
    }
}
