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
            val opened = page.indices.filter { "$launcher.launch(" in page[it] }
            assertEquals("one place opens $launcher", 1, opened.size)
            // In the block handed to the rule: on its line, or the one after what else waits for the request.
            val call = page.subList(opened.single() - 2, opened.single() + 1).joinToString(" ") { it.trim() }
            assertTrue("through the rule: $call", Regex("askAndroid \\{( replacing = \\w+)? $launcher\\.launch\\(").containsMatchIn(call))
            page.body("private val $launcher = ").has("answered(")
        }
        // The camera's leave goes before its answer waits for the code; a choice is taken only once the screen is set up.
        page.body("private val takePhoto = ").has("Capture.revoke(", "answered(")
        page.body("private fun takeAnswer()").has("if (!ready) return", "AppLock.isOpen(this)", "asked.tellLost(open)", "asked.take(open)")
        page.body("private fun opened(").has("ready = true", "AppLock.gate.collect")
        // One request at a time, before a new photo's file takes the place of the one the camera has.
        page.body("private fun askAndroid(").has("if (model.asked.out) return", "model.asked.ask()", "launch()", "model.asked.failed()")
        page.body("private fun takeQrPhoto()").has("if (model.asked.out) return", "Capture.newFile(")
        // An answer that is not taken lets go of its photo, never of one that waits for the code.
        page.body("private fun answered(").has("model.asked.answered(choice,", "&& !model.asked.open) letGoOfPhoto()", "takeAnswer()")
        page.body("override fun onTopResumedActivityChanged(").has("model.asked.front(isTopResumedActivity)")
        // The request and the photo come back before the lock, so that they go with the screen also where no code is given.
        page.body("override fun onCreate(").has("SAVED_CAPTURE", "asked.restore(", "LockGate.guard(")
    }

    @Test
    fun theScreensTurningOffAndPanicForgetTheRequestBeforeTheTasksEnd() {
        val process = source("NetworkProcess.kt")
        process.body("private class ScreenWatch").has("AppLock.lock(context)", "if (profile) forgetAsked(context)", "ScreenProtection.finishTasksAtScreenOff(")
        process.body("if (action == Profile.ACTION_LOCK)").has("AppLock.lock(app)", "NetworkProcess.forgetAsked(app)", "ScreenProtection.finishTasks(app)")
        // With the photos that no page alive lets go of; and at the process's start those that an earlier process left.
        process.body("internal fun forgetAsked(").has("LockGate.forgetAsked()", "MainActivity.pendingCapture = null", "Capture.deleteLeftovers(context)")
        process.body("fun apply(context: Context)").has("if (on) {", "Capture.deleteLeftovers(context, keep = MainActivity.pendingCapture)", "ChainSettings.of(context)")
        source("lock/LockGate.kt").body("fun profileOn(").has("asked?.open == true", "NetworkProcess.forgetAsked(context)", "finishAndRemoveTask()")
        source("lock/LockGate.kt").body("fun forgetAsked()").has("Asked.forgotten()", "it.forgetAsked()")
        // Not at the process's start, where a page made anew still waits for its answer to say that it was not kept.
        process.body("class ProfileReceiver").has("if (action == Profile.ACTION_APPLY && Profile.on(app)) LockGate.profileOn(app)")
        assertTrue("LockGate.profileOn" !in process.body("fun apply(context: Context)"))
        source("MainActivity.kt").body("override fun forgetAsked()").has("asked.forget()", "letGoOfPhoto()")
    }
}
