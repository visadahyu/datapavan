package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the rule for what a page asks Android for ([org.visadahyu.datapavan.network.lock.Asked], held by AskedTest) is tied to the
 * page, the screen's turning off and the switch, read in the sources: those run on a phone alone.
 * `scripts/verify-import-locked.sh` shows it done.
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

    /** The file a configuration was added from (ADR 0072, decision 1), whose own rule PickedFilesTest holds. */
    @Test
    fun theFileOfAConfigurationIsRememberedOnlyInThePageAndGoesWithWhatEndsARequest() {
        val page = source("MainActivity.kt")
        // What it is picked in is read before the thread that reads the file starts; remembered only where it can be deleted.
        page.body("private fun importFile(").has("val era = model.files.era", "reading {", "if (PickedDocument.mayDelete(this, uri)) PickedFile.of(", "got.bytes, era) else null")
        // By the one thread that writes the store, so that the mark is this saving's; and only what was saved counts.
        page.body("private fun savePending()").has("worker.execute {", "Changes.save(store, pending,", "is Changes.Saved.Not -> null", "store::mark", "if (slot != null) model.files.saved(slot, pending.file, mark)", "refreshTunnels()")
        page.body("private fun refreshTunnels()").has("TunnelStore.StateLost", "model.files.only(emptyList())", "model.files.only(state.order)")
        page.body("private fun readStates()").has("model.files.saw(c.slot, NetworkVpnService.tunnelsTaken[c.slot], line?.handshakeMs, now)", "model.files.standing(c.slot, store.mark(c.slot)) != null")
        page.body("override fun forgetAsked()").has("model.files.forget()", "question = null")
        source("TunnelModel.kt").body("public override fun onCleared()").has("files.end()")
        assertTrue("never in the saved state", "files" !in page.body("override fun onSaveInstanceState("))
        // The service reads which writing it takes before the text, and the time before the engine has the tunnel.
        source("NetworkVpnService.kt").body("private fun applyTunnels()").has("store.mark(slot)", "store.text(slot)", "PickedFiles.Taken(mark,", "Engine.nativeTunnelSet(", "tunnelsTaken[slot] = taken")
    }

    /** The one act that cannot be undone: only after a yes, of the file that the question named, and of no other. */
    @Test
    fun aFileIsDeletedOnlyByTheYesOfItsOwnQuestion() {
        val page = source("MainActivity.kt")
        fun count(text: String, part: String) = text.split(part).size - 1
        // The button asks, and the answer alone deletes, where it is yes.
        assertEquals(
            "private fun askAboutFile(slot: Int) { val file = model.files.standing(slot, TunnelStore.of(this).mark(slot)) ?: return " +
                "tunnels.value = tunnels.value.copy(question = FileQuestion(slot, file), fileSaid = null)",
            page.body("private fun askAboutFile("),
        )
        assertEquals(
            "private fun answerAboutFile(delete: Boolean) { val question = tunnels.value.question ?: return " +
                "tunnels.value = tunnels.value.copy(question = null) if (delete) deleteFile(question)",
            page.body("private fun answerAboutFile("),
        )
        assertEquals("the answer alone deletes", 2, page.count { "deleteFile(" in it })
        assertEquals("the button asks", 1, page.count { it.trim() == "onFile = ::askAboutFile," })
        assertEquals("the question answers", 1, page.count { it.trim() == "onFileAnswer = ::answerAboutFile," })
        page.body("private fun deleteFile(asked: FileQuestion)").has("model.files.take(asked.slot, TunnelStore.of(this).mark(asked.slot), asked.file) ?: return", "reading {", "PickedDocument.delete(this, file)")
        assertEquals("one place deletes", 1, page.count { "PickedDocument.delete(" in it })
        // The question goes with that very file's button.
        page.body("private fun readStates()").has("view.question?.takeIf { asked -> model.files.standing(asked.slot, store.mark(asked.slot)) === asked.file }", "question = question")
        // Its three answers: a tap beside it and "Cancel" keep the file, the one other button deletes it.
        val dialog = source("ui/Tunnels.kt").body("private fun DeleteFileDialog(")
        dialog.has("onDismissRequest = { onAnswer(false) },", "confirmButton = {", "onClick = { onAnswer(true) }", "R.string.tunnel_file_confirm", "dismissButton = {", "onClick = { onAnswer(false) }", "R.string.tunnels_cancel")
        assertEquals("one yes", 1, count(dialog, "onAnswer(true)"))
        assertEquals("no other answer", 3, count(dialog, "onAnswer("))
        // On Android 10 and 11, no touch where another app's window lies over it, asked of its window's root.
        dialog.has("if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) LaunchedEffect(view) { view.rootView.filterTouchesWhenObscured = true }")
        // A name that whoever wrote the file chose is in none of Datapavan's sentences.
        val screen = source("ui/Tunnels.kt").joinToString(" ")
        for (words in listOf("tunnel_file_title", "tunnel_file_title_unnamed", "import_file_name", "import_file_name_note")) assertFalse(words, Regex("R\\.string\\.$words,").containsMatchIn(screen))
    }

    /** What Android is asked for the rule (PickedFile.mayDelete, held by PickedFilesTest), which answers on a phone alone. */
    @Test
    fun whatTheRuleAsksOfAndroidIsAskedOfIt() {
        val document = source("tunnel/PickedDocument.kt")
        document.body("fun mayDelete(").has(
            "PickedFile.mayDelete( uri.authority,",
            "document = { if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else null },",
            "context.packageManager.resolveContentProvider(authority, 0)?.applicationInfo app != null && app.flags and ApplicationInfo.FLAG_SYSTEM != 0 },",
            "supportsDelete = { flags(context, uri) and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0 },",
            "link = { link(context, uri) }, ) } catch (e: Exception) { false",
        )
        document.body("private fun flags(").has("DocumentsContract.Document.COLUMN_FLAGS", "if (cursor.moveToFirst()) cursor.getInt(0) else 0 } ?: 0")
        document.joinToString(" ") { it.trim() }.has("private fun link(context: Context, uri: Uri): String? = context.contentResolver.openFileDescriptor(uri, \"r\")?.use { Os.readlink(\"/proc/self/fd/\${it.fd}\") }")
        // Asked again just before the deletion, and the bytes read again.
        document.body("fun delete(").has("return file.delete( mayDelete = { mayDelete(context, uri) }, read = { read(context, uri) }, delete = { DocumentsContract.deleteDocument(context.contentResolver, uri) }, )")
        for (name in listOf("tunnel/PickedDocument.kt", "tunnel/PickedFiles.kt")) {
            assertEquals("nothing of a file is logged or printed", emptyList<String>(), source(name).filter { Regex("\\bLog\\b|println|Trace\\b|Slog\\b").containsMatchIn(it) })
        }
    }

    @Test
    fun noLastingLeaveToADocumentIsTakenAndNoneIsLookedFor() {
        val code = File("..").listFiles { dir -> File(dir, "src/main/java").isDirectory }!!.flatMap { File(it, "src/main/java").walk().filter { f -> f.extension == "kt" || f.extension == "java" } }
        assertTrue("the sources are read", code.size > 100)
        for (word in listOf("takePersistableUriPermission", "ACTION_OPEN_DOCUMENT_TREE", "OpenDocumentTree", "buildChildDocumentsUri", "buildSearchDocumentsUri")) {
            assertEquals(word, emptyList<String>(), code.filter { word in it.readText() }.map { it.name })
        }
        assertEquals("one place deletes a document", listOf("PickedDocument.kt"), code.filter { "deleteDocument(" in it.readText() }.map { it.name })
    }
}
