package org.visadahyu.datapavan.safety

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.shared.R

/** The page "If Datapavan is wrong" and its line of versions (0.3.0; ADR 0039, gate 7): what stands above what, and what is never on it. */
class SayWrongTest {
    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }

    /** Each English string of the page and its line, by name. */
    private val words = Regex("<string name=\"(say_wrong_[a-z_]+)\">(.*?)</string>").findAll(texts).associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'") }

    private fun english(id: Int) = words.getValue(R.string::class.java.fields.single { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }.name)

    /** The page as it reads. */
    private val page = SAY_WRONG.map { part ->
        when (part) {
            is WrongPart.Heading -> "# " + english(part.words)
            is WrongPart.Line -> (if (part.strong) "! " else "") + english(part.words).replace("%1\$s", part.address ?: "%1\$s")
            is WrongPart.Point -> "- " + english(part.words)
            WrongPart.Versions -> "="
        }
    }

    @Test
    fun theLineNamesTheBuildAndNothingOfThePhoneButItsAndroid() {
        assertEquals("Datapavan Advanced 0.3.0 (4), list 4, Android 15", versionsLine(Edition.ADVANCED, "0.3.0", 4, 4, "15"))
        assertEquals("Datapavan Basic 0.3.0 (7), list 5, Android 10", versionsLine(Edition.BASIC, "0.3.0", 7, 5, "10"))
        assertEquals("Google Play's build says so", "Datapavan Basic for Google Play 0.3.0 (9), list 4, Android 16", versionsLine(Edition.PLAY, "0.3.0", 9, 4, "16"))
        assertEquals("a pack that cannot be read", "Datapavan Basic 0.3.0 (7), Android 13", versionsLine(Edition.BASIC, "0.3.0", 7, null, "13"))
        // The page asks the phone for its Android alone: neither its maker nor its model, and no app but Datapavan itself.
        val source = File("src/main/java/org/visadahyu/datapavan/safety/SayWrong.kt").readText()
        assertEquals(listOf("Build.VERSION.RELEASE"), Regex("\\bBuild\\.[A-Z][A-Za-z_.]+").findAll(source).map { it.value }.toList())
        assertEquals(listOf("getPackageInfo(context.packageName, 0)"), Regex("get(Package|Application|Installed)[A-Za-z]*\\([^)]*\\)").findAll(source).map { it.value }.toList())
    }

    @Test
    fun thePageAsTheDesignHasIt() {
        assertEquals(
            listOf(
                "Datapavan sends its makers nothing, so it cannot tell them of a mistake. You can write to them.",
                "! If someone may be watching this phone or your mail, do not write from here.",
                "Use a phone or computer, and a mail address, that this person cannot reach. An answer can come weeks later. The project cannot see who used your phone, and it cannot help you in danger.",
                "# What helps them",
                "- What Datapavan said, and on which page.",
                "- What is not so, and how you know it.",
                "- The app's name, only if you want to tell it.",
                "- This line:",
                "=",
                "# Where",
                "Write to security@datapavan.org. Mail is not encrypted all the way, so leave out what must stay secret.",
                "Or open an issue at github.com/visadahyu/datapavan/issues. Anyone can read an issue, so leave out what others should not know. " +
                    "If the mistake could be used against people, write a mail and not an issue.",
                "The project reads what it gets, and may not be able to answer. Its privacy policy says what happens to your mail: datapavan.org/privacy.",
            ),
            page,
        )
        assertEquals("If Datapavan is wrong", words["say_wrong_title"])
        assertEquals("Datapavan is the subject, not the phone (ADR 0025)", "Did Datapavan get something wrong?", words["say_wrong_line"])
        assertEquals("it opens from many pages, so it names none", "Back", words["say_wrong_back"])
        assertEquals("every string of it is held here", words.size, SAY_WRONG.size - 1 + 3)
    }

    /** Whoever may be watched reads so before any place to write to. */
    @Test
    fun theWordsOfCareStandAboveTheAddress() {
        val care = listOf(R.string.say_wrong_not_here, R.string.say_wrong_elsewhere).map { words -> SAY_WRONG.indexOfFirst { it is WrongPart.Line && it.words == words } }
        val addresses = SAY_WRONG.indices.filter { (SAY_WRONG[it] as? WrongPart.Line)?.address != null }
        assertEquals("one under the other", care.first() + 1, care.last())
        assertTrue("$care $addresses", care.first() >= 0 && care.last() < addresses.first() && care.last() < SAY_WRONG.indexOf(WrongPart.Versions))
        assertEquals(listOf(SAY_WRONG_MAIL, SAY_WRONG_ISSUES, SAY_WRONG_PRIVACY), addresses.map { (SAY_WRONG[it] as WrongPart.Line).address })
    }

    /** Datapavan hands nothing over (ADR 0016, decision 4): the page starts no app, copies nothing itself, keeps nothing and writes no link. */
    @Test
    fun thePageOpensAndCopiesAndKeepsNothing() {
        val source = File("src/main/java/org/visadahyu/datapavan/safety/SayWrong.kt").readText()
        for (word in listOf("Intent", "startActivity", "LinkAnnotation", "UriHandler", "SensitiveCopy", "Clip", "rememberSaveable", "getSharedPreferences", "File(", "Log.", "mailto", "https:")) {
            assertFalse(word, word in source)
        }
        assertEquals("one line can be selected", 1, Regex("\\bSelectionContainer \\{").findAll(source).count())
        assertTrue("https:" !in words.values.joinToString() && "mailto" !in words.values.joinToString())
    }

    /** A copy that was changed can show another address: this one stands where people can look it up. */
    @Test
    fun theAddressIsTheOnePublished() {
        for (file in listOf("SECURITY.md", "docs/REVIEW.md")) assertTrue(file, SAY_WRONG_MAIL in File("../../$file").readText())
        assertTrue("https://$SAY_WRONG_ISSUES" in File("../../docs/REVIEW.md").readText())
        // The policy's page as the website has it, so that the address leads somewhere.
        assertTrue(SAY_WRONG_PRIVACY, SAY_WRONG_PRIVACY.startsWith("datapavan.org/") && File("../../docs/site/${SAY_WRONG_PRIVACY.substringAfter('/')}/index.html").isFile)
    }

    /**
     * What the project says of its own address holds on the page too: SECURITY.md says that such mail is not encrypted from end to end, and that a
     * weakness goes into no public issue. And someone whose mail is watched needs an address out of reach, not a device alone.
     */
    @Test
    fun thePageGivesTheAddressItsOwnRules() {
        val mail = english(R.string.say_wrong_mail)
        assertTrue(mail, "not end-to-end" in File("../../SECURITY.md").readText().replace(Regex("\\s+(> )?"), " ") && "not encrypted all the way" in mail)
        assertTrue("write a mail and not an issue" in english(R.string.say_wrong_issue))
        assertTrue("both ways of being watched", "this phone or your mail" in english(R.string.say_wrong_not_here))
        assertTrue("and out of both", "a phone or computer, and a mail address, that this person cannot reach" in english(R.string.say_wrong_elsewhere))
    }

    /** ADR 0025's words over this module's strings on what may be wrong: facts, and never a word that judges the phone or an app. */
    @Test
    fun theWordsAreFacts() {
        assertTrue("${words.size} strings", words.size >= 14)
        val judging = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spying", "spy", "spyware", "stalkerware", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe",
            "dangerous", "bad", "harmful", "score", "grade", "rank", "probably", "likely", "culprit", "listened", "eavesdrop", "certainly",
        )
        for ((name, text) in words) {
            for (word in judging) assertFalse("$name: $word", Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
            // It promises neither an answer nor help.
            for (promise in listOf("every mail", "will answer", "we will", "help you with")) assertFalse("$name: $promise", promise in text.lowercase())
        }
    }
}
