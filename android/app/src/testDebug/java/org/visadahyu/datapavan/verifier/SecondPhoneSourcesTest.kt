package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Who may call what in the check from a second phone, since the types alone do not say it: the check takes a bare question and reads a
 * stranger's bytes, so it is made in the isolated process alone, and the app reaches it only through an [Asked], which holds the 30
 * minutes and the one answer. Every place in the sources that names one of these is listed here.
 */
class SecondPhoneSourcesTest {
    /** The product's own sources of the module and of the shared one, without comments. */
    private val sources = listOf("src/main", "../shared/src/main").flatMap { root -> File(root).walkTopDown().filter { it.extension == "kt" }.toList() }
        .associate { file -> file.name to file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }.joinToString("\n") { it.substringBefore("//") } }

    private fun naming(what: String) = sources.filterValues { Regex(what).containsMatchIn(it) }.keys.sorted()

    @Test
    fun theCheckIsMadeInTheIsolatedProcessAlone() {
        assertTrue(sources.size > 100)
        assertEquals(listOf("AnswerCheck.kt", "SecondPhoneService.kt"), naming("""\bAnswerCheck\("""))
        assertEquals(listOf("SecondPhoneService.kt"), naming("""NativeCore\W+readAnswer"""))
        assertEquals(listOf("SecondPhoneLink.kt"), naming("""\bSecondPhoneService::class"""))
        assertEquals(listOf("SecondPhoneService.kt"), naming("""\bAnswerCodes\.Gathering\(\)"""))
        // The unpacking too, which AnswerCheck does by its default.
        assertEquals(listOf("AnswerCheck.kt"), naming("""AnswerPacking\W+unpack\b"""))
    }

    @Test
    fun theAppReachesItThroughAnAskedQuestion() {
        assertEquals(listOf("AnswerReading.kt", "SecondPhoneLink.kt"), naming("""\bSecondPhoneLink\("""))
        assertEquals(listOf("AnswerReading.kt"), naming("""\basked\.take\b"""))
        // Its processes and lists are Android's: only a test gives it others.
        assertEquals(1, Regex("""\bconstructor\(context: Context, asked: Asked\) : this\(""").findAll(sources.getValue("AnswerReading.kt")).count())
        // Made with the one clock that its own function gives.
        assertEquals(listOf("Asked.kt"), naming("""\bAsked\((Question|question)"""))
        assertEquals(1, Regex("""SystemClock::elapsedRealtime""").findAll(sources.getValue("Asked.kt")).count())
    }

    /** What outlives a page is in the state that Android keeps for it, never in a file; and the pages leave what is kept to the two flows. */
    @Test
    fun thePagesWriteNoFile() {
        val pages = listOf("CheckedFlow.kt", "CheckingFlow.kt", "SecondPhoneScreens.kt", "SecondPhoneWords.kt")
        val writes = Regex("""\b(File|FileOutputStream|openFileOutput|getSharedPreferences|AppPreferences|Stores|writeText|writeBytes)\b""")
        for (page in pages) assertEquals(page, null, writes.find(sources.getValue(page))?.value)
        // The one file is the camera's photo, whose name alone is kept (SecondPhonePictures.kt).
        assertEquals(listOf("CheckedFlow.kt", "CheckingFlow.kt", "SecondPhoneScreens.kt"), naming("""\bsaved\(\)"""))
        assertEquals(1, Regex("""rememberSaveable\b.*mutableState""").findAll(sources.getValue("SecondPhonePictures.kt")).count())
        assertEquals(0, Regex("""rememberSaveable\b.*mutableState""").findAll(sources.getValue("SecondPhoneScreens.kt")).count())
    }

    /**
     * The two flows end when their page tells them to, and no test here lays a page out: that each page does, on the checked phone whatever ends it, on the
     * checking one only where nobody comes back to it. The emulator's check sees both (scripts/verify-second-phone.sh).
     */
    @Test
    fun eachPageEndsItsFlow() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        fun page(name: String) = pages.substringAfter("private fun $name(").substringBefore("\n}\n").also { assertTrue(name, it.length in 200 until pages.length / 2) }
        assertTrue("WhenLeftForGood(flow) { if (model.checked === flow) model.end() }" in page("CheckedPage"))
        assertTrue("WhenLeftForGood(flow) { if (model.checking === flow) model.end() }" in page("CheckingPage"))
        assertTrue("onDispose { if (leftForGood(activity, owner)) end() }" in sources.getValue("SecondPhonePictures.kt"))
    }

    /**
     * What Compose does with a page, and no test here can lay out, held to how it is written: nine changes of these lines were caught by no test (the review
     * of 2026-12-31, 12). SecondPhoneModelTest holds the two on the model, and the emulator's check walks most of the others.
     */
    @Test
    fun whatNoTestLaysOutStandsAsItWasReviewed() {
        val pages = sources.getValue("SecondPhoneScreens.kt")
        val pictures = sources.getValue("SecondPhonePictures.kt")
        fun stands(what: String, line: String, source: String) = assertEquals(what, 1, Regex(Regex.escape(line)).findAll(source).count())
        stands("the typed digits outlive a rotation", "Checked.Step.DIGITS -> DigitsPage(now, flow, model.typed, insets, onLeave)", pages)
        stands("the typed digits outlive a rotation", "    var text by typed\n", pages)
        stands("the codes change by themselves", "flow.codes { later() }", pages)
        stands("and not for whom nothing is to move", "!ValueAnimator.areAnimatorsEnabled() || context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled", pages)
        stands("the screen stays on over a code", ".keepScreenOn()", pictures)
        stands("the awaited photo is not swept as the page comes back", "photos.deleteLeftovers(context, keep = waiting)", pictures)
        stands("the camera's grant is taken back first", "        waiting = null\n        photos.revoke(context, photos.uri(context, file))\n", pictures)
        stands("a photo goes to its reader", "if (photo != null) onPhoto(Picture(photo::close) { photo }) else if (taken) onPhoto(Picture { null })", pictures)
        stands("one photo at a time", "if (waiting != null) return@open", pictures)
    }

    /** A process that a stranger's answer took over must not read the audit's next APK. */
    @Test
    fun theAuditsParsersAreNotUsed() {
        val verifier = File("src/main/java/org/visadahyu/datapavan/verifier").list().orEmpty().toSet()
        assertTrue(verifier.size > 5)
        assertEquals(emptyList<String>(), naming("""\b(ParserService|IParser|Parsers)\b""").filter { it in verifier })
    }

    /** The switch that lets test answers count: read where the app asks and where the check is made, and nowhere set by hand. */
    @Test
    fun onlyTheTwoSidesReadTheLabsSwitch() {
        assertEquals(listOf("AnswerReading.kt", "SecondPhoneService.kt"), naming("""\bVerifierLab\b"""))
        assertEquals(emptyList<String>(), naming("""testAnswersCount\s*=\s*true"""))
        // The app only tells the process what the lab asks for: a release build's process has no such switch, whoever calls it.
        val service = sources.getValue("SecondPhoneService.kt")
        assertEquals(1, Regex("""testAnswersCount && VerifierLab\.TEST_ANSWERS_COUNT""").findAll(service).count())
        assertEquals(1, Regex("""\bchecked\(answer,""").findAll(service).count())
    }
}
