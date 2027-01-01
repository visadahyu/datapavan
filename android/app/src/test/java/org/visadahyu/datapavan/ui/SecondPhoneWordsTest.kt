package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.verifier.AnswerCodes
import org.visadahyu.datapavan.verifier.AnswerEdition
import org.visadahyu.datapavan.verifier.CheckResult
import org.visadahyu.datapavan.verifier.Checking
import org.visadahyu.datapavan.verifier.CheckingFlow
import org.visadahyu.datapavan.verifier.PictureFailure
import org.visadahyu.datapavan.verifier.PictureRead
import org.visadahyu.datapavan.verifier.WhyNot
import java.io.File
import java.time.LocalDate

/** The words of the check from a second phone (ADR 0071, decision 9): every reason has its text, what stands above what, and what is never said. */
class SecondPhoneWordsTest {
    /** The English texts by their names, from both files: a text that is missing fails, wherever it waits for its translation. */
    private val texts: Map<String, String> = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile)
        .flatMap { file -> Regex("""<string name="([a-z0-9_]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2].replace("\\", "") } }
        .toMap()
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private fun text(words: Int): String = texts.getValue(names.getValue(words))

    private val today = LocalDate.of(2026, 12, 31)
    private val sound = CheckResult.Facts(
        edition = AnswerEdition.BASIC, chip = false, deviceLocked = true, verifiedBoot = 0, bootKey = "ab".repeat(32), bootHash = "cd".repeat(32), osVersion = 160_000,
        osPatchLevel = 202_612, vendorPatchLevel = 202_611, bootPatchLevel = 202_610, model = CheckResult.Model("Sony", "SO-52B"), withdrawnKeysOf = LocalDate.of(2026, 12, 30),
        test = false,
    )
    private val untold = sound.copy(osVersion = null, osPatchLevel = null, vendorPatchLevel = null, bootPatchLevel = null, model = null, bootHash = null, withdrawnKeysOf = null)
    private val states = listOf(sound, untold, sound.copy(edition = AnswerEdition.PLAY), sound.copy(edition = AnswerEdition.ADVANCED)).flatMap { facts ->
        listOf(true, false).flatMap { locked -> (0..3).map { facts.copy(deviceLocked = locked, verifiedBoot = it) } }
    }
    private val notMade = WhyNot.entries.flatMap { why ->
        when (why) {
            WhyNot.OTHER_FORMAT -> listOf(0, 2, 255).map { CheckResult.NotMade(why, format = it) }
            WhyNot.OTHER_ROOT, WhyNot.BROKEN_CHAIN -> listOf(CheckResult.NotMade(why), CheckResult.NotMade(why, LocalDate.of(2026, 12, 30)))
            else -> listOf(CheckResult.NotMade(why))
        }
    }

    private fun words(items: List<SecondItem>): List<Int> = items.mapNotNull {
        when (it) {
            is SecondItem.Heading -> it.words
            is SecondItem.Line -> it.words
            is SecondItem.Listed -> it.words
            is SecondItem.Key -> it.words
            is SecondItem.Model, SecondItem.Test -> null
        }
    }

    private fun result(result: CheckResult) = SecondPhoneWords.result(result, today)

    @Test
    fun `each reason that a check was not made has one text`() {
        val expected = mapOf(
            WhyNot.UNREADABLE to setOf(R.string.second_why_unreadable),
            WhyNot.READER_STOPPED to setOf(R.string.second_why_reader_stopped),
            WhyNot.OTHER_FORMAT to setOf(R.string.second_why_older, R.string.second_why_newer),
            WhyNot.KIND_TO_COME to setOf(R.string.second_why_newer),
            WhyNot.ANOTHER_QUESTION to setOf(R.string.second_why_another_question),
            WhyNot.ANSWERED_ALREADY to setOf(R.string.second_why_answered_already),
            WhyNot.TOO_LATE to setOf(R.string.second_why_too_late),
            WhyNot.FORGED to setOf(R.string.second_why_forged),
            WhyNot.BROKEN_CHAIN to setOf(R.string.second_why_broken_chain, R.string.second_why_broken_chain_undated),
            WhyNot.WITHDRAWN to setOf(R.string.second_why_withdrawn),
            WhyNot.OUT_OF_DATE to setOf(R.string.second_why_out_of_date),
            WhyNot.OTHER_ROOT to setOf(R.string.second_why_other_root, R.string.second_why_other_root_undated),
            WhyNot.TEST_KEY to setOf(R.string.second_why_test_key),
            WhyNot.NO_HARDWARE to setOf(R.string.second_why_no_hardware),
            WhyNot.APP_NOT_TOLD to setOf(R.string.second_why_app_not_told),
            WhyNot.ANOTHER_APP to setOf(R.string.second_why_another_app),
            WhyNot.ANOTHER_SIGNER to setOf(R.string.second_why_another_signer),
            WhyNot.LEAKED_SIGNER to setOf(R.string.second_why_leaked_signer),
            WhyNot.STATE_NOT_TOLD to setOf(R.string.second_why_state_not_told),
            WhyNot.FAILED_HERE to setOf(R.string.second_why_failed_here),
        ) + ofALastingKey.associateWith { setOf(R.string.second_why_unreadable) }
        assertEquals("a reason was added: give it its words", WhyNot.entries.toSet(), expected.keys)
        assertEquals(expected, notMade.groupBy({ it.why }, { SecondPhoneWords.why(it).words }).mapValues { it.value.toSet() })
        for (result in notMade) {
            val reasons = words(result(result)).filter { names.getValue(it).startsWith("second_why_") }
            assertEquals("$result", listOf(SecondPhoneWords.why(result).words), reasons)
            val means = words(result(result)).filter { names.getValue(it).startsWith("second_not_made_") }
            assertEquals("$result: and one sentence on what it means", 1, means.size)
        }
        // Two reasons share a text only where the way on is the same; and those of a lasting key, which no page is told yet.
        assertEquals(listOf(R.string.second_why_newer), notMade.filter { it.why !in ofALastingKey }.distinctBy { it.why to SecondPhoneWords.why(it).words }.groupBy { SecondPhoneWords.why(it).words }.filter { it.value.size > 1 }.keys.toList())
    }

    /**
     * What only a check beside a memory gives, and no page has one yet (ADR 0071, unit 3): an answer with a lasting key is told there as one of a newer version (LastingKeysCheckTest, and
     * that the pages ask for no more, SecondPhoneTest). Words of their own come with the pages that remember.
     */
    private val ofALastingKey = setOf(WhyNot.KEY_UNFIT, WhyNot.NOT_TIED, WhyNot.TWO_STATEMENTS, WhyNot.NOTHING_REMEMBERED, WhyNot.ANOTHER_KEY, WhyNot.MEMORY_CLOSED)

    @Test
    fun `the phone with the older version is the one that needs the update`() {
        assertEquals(R.string.second_why_older, SecondPhoneWords.why(CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = 0)).words)
        assertEquals(R.string.second_why_newer, SecondPhoneWords.why(CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = 2)).words)
        assertTrue(text(R.string.second_why_newer).endsWith("Update Datapavan on this phone."))
        assertTrue(text(R.string.second_why_older).endsWith("Update Datapavan on the other phone."))
    }

    @Test
    fun `each failure of a picture and of an answer has one text`() {
        val checking = mapOf(
            PictureFailure.NOT_A_PICTURE to R.string.second_picture_unreadable, PictureFailure.TOO_LARGE to R.string.second_picture_large, PictureFailure.NO_CODE to R.string.second_read_none,
            PictureFailure.NOT_OURS to R.string.second_read_not_ours, PictureFailure.TOO_SMALL to R.string.second_scan_closer, PictureFailure.NOT_STEADY to R.string.second_scan_still,
            PictureFailure.TOO_SLOW to R.string.second_read_stopped, PictureFailure.STOPPED to R.string.second_read_stopped,
        )
        assertEquals("a failure was added: give it its words", PictureFailure.entries.toSet(), checking.keys)
        assertEquals(checking, PictureFailure.entries.associateWith(SecondPhoneWords::picture))
        // The checked phone has read no code before, and can take the digits.
        val checked = checking + mapOf(PictureFailure.TOO_SLOW to R.string.second_photo_stopped, PictureFailure.STOPPED to R.string.second_photo_stopped)
        assertEquals(checked, PictureFailure.entries.associateWith(SecondPhoneWords::questionPicture))
        val answers = mapOf(
            IntegrityFailure.FAILED to R.string.second_failed, IntegrityFailure.KEYS_UNAVAILABLE to R.string.second_no_keys, IntegrityFailure.UPDATE_REQUIRED to R.string.second_update_needed,
            IntegrityFailure.KEYS_REFUSED to R.string.second_refused,
        )
        assertEquals("a failure was added: give it its words", IntegrityFailure.entries.toSet(), answers.keys)
        assertEquals(answers, IntegrityFailure.entries.associateWith(SecondPhoneWords::noAnswer))
        for (words in checked.values + checking.values + answers.values) assertTrue(text(words).isNotBlank())
    }

    @Test
    fun `each code that was read has its text, and a new one the count alone`() {
        fun code(read: AnswerCodes.Read) = PictureRead.Code(read, 1, 3)
        val expected = mapOf(
            AnswerCodes.Read.NEW to null, AnswerCodes.Read.KNOWN to R.string.second_read_known, AnswerCodes.Read.OF_ANOTHER_ANSWER to R.string.second_read_other,
            AnswerCodes.Read.NOT_OURS to R.string.second_read_not_ours, AnswerCodes.Read.DO_NOT_FIT to R.string.second_read_again,
        )
        assertEquals(AnswerCodes.Read.entries.toSet(), expected.keys)
        assertEquals(expected, AnswerCodes.Read.entries.associateWith { SecondPhoneWords.read(code(it)) })
        val none = PictureRead.Failed(PictureFailure.NO_CODE)
        assertEquals(listOf(R.string.second_read_none, R.string.second_read_known), SecondPhoneWords.read(listOf(none, code(AnswerCodes.Read.KNOWN), none, code(AnswerCodes.Read.KNOWN))))
        assertEquals(listOf(R.string.second_read_none), SecondPhoneWords.read(listOf(code(AnswerCodes.Read.KNOWN), none, code(AnswerCodes.Read.NEW))))
        assertEquals(emptyList<Int>(), SecondPhoneWords.read(listOf(code(AnswerCodes.Read.NEW), code(AnswerCodes.Read.KNOWN))))
        assertEquals(listOf(R.string.second_read_stopped, R.string.second_read_lost), SecondPhoneWords.read(listOf(PictureRead.Failed(PictureFailure.STOPPED)), lost = true))
    }

    /** ADR 0071, unit 2b: each thing that a frame can come to has its words, and those that a person aims by are two or three. */
    @Test
    fun `the live camera says what to do in few words`() {
        fun code(read: AnswerCodes.Read) = PictureRead.Code(read, 2, 3)
        val aims = mapOf(
            // A code that is too far away or too near may look like none, so these words help with both.
            PictureRead.Failed(PictureFailure.NO_CODE) to "No code seen. Try closer, then farther away.", PictureRead.Failed(PictureFailure.TOO_SMALL) to "Move closer",
            PictureRead.Failed(PictureFailure.NOT_STEADY) to "Hold still",
        )
        for ((read, words) in aims) assertEquals(words, text(SecondPhoneWords.aim(read)))
        assertEquals("%1${'$'}d of %2${'$'}d", text(R.string.second_scan_count))
        assertEquals(R.string.second_scan_begins, SecondPhoneWords.aim(null))
        assertEquals(
            mapOf(
                AnswerCodes.Read.KNOWN to R.string.second_read_known, AnswerCodes.Read.OF_ANOTHER_ANSWER to R.string.second_read_other, AnswerCodes.Read.NOT_OURS to R.string.second_scan_not_ours,
                AnswerCodes.Read.DO_NOT_FIT to R.string.second_read_again,
            ),
            (AnswerCodes.Read.entries - AnswerCodes.Read.NEW).associateWith { SecondPhoneWords.aim(code(it)) },
        )
        assertEquals(
            mapOf(Checking.Off.IDLE to R.string.second_scan_idle, Checking.Off.STOPPED to R.string.second_scan_stopped, Checking.Off.NO_CAMERA to R.string.second_scan_no_camera),
            Checking.Off.entries.associateWith(SecondPhoneWords::off),
        )
        val idle = text(R.string.second_scan_idle)
        assertTrue("the words name the time that the page counts", "${CheckingFlow.SCANS_MS / 60_000} minutes" in idle)
        assertTrue("and what helps a hand that is not still: the larger codes of the other phone, and pictures", "hold the phone still" in idle && "%1${'$'}s" in idle && "%2${'$'}s" in idle)
        // What was not looked at is never told as a frame without a code.
        for (why in listOf(PictureFailure.NOT_A_PICTURE, PictureFailure.TOO_LARGE, PictureFailure.TOO_SLOW, PictureFailure.STOPPED)) assertEquals(R.string.second_scan_stopped, SecondPhoneWords.aim(PictureRead.Failed(why)))
    }

    /** What the camera is for stands above the button, before Android asks; and what becomes of it afterwards, as this version of Android has it. */
    @Test
    fun `what the camera is for is said before it is asked for`() {
        for (sdk in 29..37) for (held in listOf(true, false)) {
            val words = SecondPhoneWords.beforeScanning(held, sdk)
            assertEquals(R.string.second_scan_how, words.first())
            assertEquals("$sdk $held", !held, R.string.second_scan_asks in words)
            assertTrue(R.string.second_scan_uses in words)
            assertEquals("$sdk: Android takes it back from 13 on", if (sdk >= 33) listOf(R.string.second_scan_back) else listOf(R.string.second_scan_stays), words.filter { it == R.string.second_scan_back || it == R.string.second_scan_stays })
            assertEquals("$sdk: its dashboard came with 12", sdk >= 31, R.string.second_scan_trace in words)
        }
        val asks = text(R.string.second_scan_asks) + text(R.string.second_scan_uses)
        assertTrue("only to read these codes" in asks && "only while you scan" in asks && "keeps no picture" in asks)
        // And after a no: what goes on, and what Android keeps from an app that asks for the camera and does not have it.
        val refused = text(R.string.second_scan_refused)
        assertTrue("keeps it from opening your camera app" in refused && "Android's settings" in refused)
    }

    /** What could not be made is never shown as a result, nor a result as what could not be made. */
    @Test
    fun `the two kinds of result share nothing but the words of care and the limits`() {
        val facts = states.flatMap { words(result(it)) }.toSet()
        val not = notMade.flatMap { words(result(it)) }.toSet()
        assertEquals(setOf(R.string.second_safety, R.string.second_limits), facts intersect not)
        assertEquals(setOf(R.string.second_first_title), states.map(SecondPhoneWords::title).toSet())
        assertEquals(setOf(R.string.second_not_made_title), notMade.map(SecondPhoneWords::title).toSet())
    }

    @Test
    fun `the limits stand on the first page of each role and under every result`() {
        val pages = listOf(SecondPhoneWords.beforeAnswering(), SecondPhoneWords.beforeAsking()) + (states + notMade).map(::result)
        for (page in pages) assertEquals(1, words(page).count { it == R.string.second_limits })
    }

    @Test
    fun `the words of care stand first on both phones, and above what is or may be a serious sign`() {
        val answering = words(SecondPhoneWords.beforeAnswering())
        assertEquals(R.string.second_safety_here, answering.first())
        assertEquals("whoever is pressed reads last that nothing was shown yet", R.string.second_consent, answering.last())
        assertTrue("a second phone with Advanced alone has no way to check", R.string.second_needs_basic in answering)
        assertEquals(R.string.second_safety, words(SecondPhoneWords.beforeAsking()).first())
        for (result in states + notMade) {
            val page = words(result(result))
            val serious = page.drop(1).any { "serious warning" in text(it) || "A changed system can cause this" in text(it) }
            assertEquals("$result", serious, page.first() == R.string.second_safety)
            assertEquals("$result", if (serious) 1 else 0, page.count { it == R.string.second_safety })
        }
    }

    @Test
    fun `an unlocked phone and an unverified start alone have the error colour, one for one fact`() {
        val alarms = states.associateWith { state -> result(state).filterIsInstance<SecondItem.Line>().filter { it.alarm }.map { it.words } }
        for ((state, words) in alarms) {
            val expected = when {
                !state.deviceLocked -> listOf(R.string.second_unlocked)
                state.verifiedBoot >= 2 -> listOf(R.string.second_not_verified)
                else -> emptyList()
            }
            assertEquals("$state", expected, words)
        }
        assertTrue(notMade.flatMap(::result).none { it is SecondItem.Line && it.alarm })
    }

    @Test
    fun `how the system was started is said once`() {
        fun start(state: CheckResult.Facts) = words(result(state)).filter {
            it in setOf(R.string.second_locked, R.string.second_makers, R.string.second_own_key, R.string.device_boot_key, R.string.second_unlocked, R.string.second_not_verified)
        }
        for (state in states) {
            val expected = when {
                !state.deviceLocked -> listOf(R.string.second_unlocked)
                state.verifiedBoot == 0 -> listOf(R.string.second_locked, R.string.second_makers)
                state.verifiedBoot == 1 -> listOf(R.string.second_locked, R.string.second_own_key, R.string.device_boot_key)
                else -> listOf(R.string.second_not_verified)
            }
            assertEquals("$state", expected, start(state))
            assertEquals(state.deviceLocked && state.verifiedBoot == 1, SecondItem.Key(R.string.device_boot_key, state.bootKey) in result(state))
        }
    }

    @Test
    fun `the model stands large with its question, above what the hardware says`() {
        val page = result(sound)
        val model = page.indexOf(SecondItem.Model("Sony SO-52B"))
        assertEquals(SecondItem.Line(R.string.second_model_ask), page[model + 1])
        assertEquals(SecondItem.Heading(R.string.second_says), page[model + 2])
        val none = result(untold)
        assertTrue(none.none { it is SecondItem.Model } && SecondItem.Line(R.string.second_model_ask) !in none)
        assertEquals(none.indexOf(SecondItem.Heading(R.string.second_says)) - 1, none.indexOf(SecondItem.Line(R.string.second_model_none)))
    }

    /** The edition is the word of the other phone's system, and the list this phone's own (the review of 2026-12-31, 5). */
    @Test
    fun `what the hardware does not say stands under a heading of its own`() {
        val own = setOf(R.string.second_answered_by, R.string.device_revocation_list, R.string.device_revocation_list_old, R.string.device_revocation_list_undated, R.string.second_pixel, R.string.second_first)
        for (state in states) {
            val page = result(state)
            val about = page.indexOf(SecondItem.Heading(R.string.second_about_title))
            assertTrue(page.indexOf(SecondItem.Heading(R.string.second_says)) in 0 until about)
            for ((at, item) in page.withIndex()) if (item is SecondItem.Line && item.words in own) assertTrue("$item", at > about)
        }
    }

    /** Under a key that leaked, the model can be any words: they stand large, so they neither turn the text around nor fill the page. */
    @Test
    fun `a model that is made up stays on its line`() {
        val page = result(sound.copy(model = CheckResult.Model("Go\u202eogle\n", "x".repeat(200))))
        val name = page.filterIsInstance<SecondItem.Model>().single().name
        assertEquals("Google " + "x".repeat(64), name)
    }

    @Test
    fun `each value is a line of its own, and one that was not told is left out`() {
        val values = result(sound).filterIsInstance<SecondItem.Line>().filter { it.value != null }.associate { it.words to it.value }
        assertEquals(
            mapOf(
                R.string.second_android to "16", R.string.device_patch to "2026-12", R.string.device_vendor_patch to "2026-11", R.string.second_boot_patch to "2026-10",
                R.string.second_answered_by to "Datapavan Basic", R.string.device_revocation_list to "2026-12-30",
            ),
            values,
        )
        assertEquals(mapOf(R.string.second_answered_by to "Datapavan Basic"), result(untold).filterIsInstance<SecondItem.Line>().filter { it.value != null }.associate { it.words to it.value })
        assertTrue(R.string.device_revocation_list_undated in words(result(untold)))
        // An old list is called old, as on the phone's own page.
        assertTrue(R.string.device_revocation_list_old in words(result(sound.copy(withdrawnKeysOf = LocalDate.of(2026, 6, 1)))))
        fun android(number: Int) = result(sound.copy(osVersion = number)).filterIsInstance<SecondItem.Line>().singleOrNull { it.words == R.string.second_android }?.value
        assertEquals(listOf("10", "15.1", "8.1.2", "12.0.1", null), listOf(100_000, 150_100, 80_102, 120_001, 0).map(::android))
        assertEquals(
            listOf("Datapavan Basic", "Datapavan Basic for Google Play", "Datapavan Advanced"),
            AnswerEdition.entries.map { edition -> result(sound.copy(edition = edition)).filterIsInstance<SecondItem.Line>().single { it.words == R.string.second_answered_by }.value },
        )
    }

    @Test
    fun `every text has the values that it asks for`() {
        val pages = listOf(SecondPhoneWords.beforeAnswering(), SecondPhoneWords.beforeAsking()) + (states + notMade).map(::result)
        for (item in pages.flatten().distinct()) {
            val (words, values) = when (item) {
                is SecondItem.Heading -> item.words to 0
                is SecondItem.Listed -> item.words to 0
                is SecondItem.Line -> item.words to (if (item.value == null) 0 else 1)
                is SecondItem.Key -> item.words to 1
                is SecondItem.Model, SecondItem.Test -> continue
            }
            assertEquals(names.getValue(words), values, Regex("""%\d\${'$'}[sd]""").findAll(text(words)).count())
        }
    }

    @Test
    fun `a closer check is named for a Pixel alone, and without a model's number`() {
        fun named(maker: String, name: String) = R.string.second_pixel in words(result(sound.copy(model = CheckResult.Model(maker, name))))
        assertTrue(named("Google", "Pixel 9 Pro") && named("google", "Pixel 6a"))
        assertFalse(named("Sony", "SO-52B") || named("Sony", "Pixel") || R.string.second_pixel in words(result(untold)))
        assertFalse(Regex("""\d""").containsMatchIn(text(R.string.second_pixel)))
    }

    @Test
    fun `a test phone's answer is called one`() {
        assertTrue(SecondItem.Test in result(sound.copy(test = true)))
        assertTrue(states.none { SecondItem.Test in result(it) })
    }

    /** ADR 0071, decision 9: no verdict, and never whose fault it is; the setting's name in no word of this check. */
    @Test
    fun `no text gives a verdict, names the setting or accuses the owner`() {
        val ours = texts.filterKeys { it.startsWith("second_") }
        assertTrue("${ours.size}", ours.size > 90)
        for ((name, text) in ours) {
            assertFalse(name, Regex("""\b(safe|safely|normal|normally|passed|trustworthy|genuine phone)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
            assertFalse(name, Regex("""\bsecure\b(?! (hardware|chip))""", RegexOption.IGNORE_CASE).containsMatchIn(text))
            assertFalse(name, "Keep nothing" in text)
            assertFalse(name, Regex("""\b(owner|you have changed|you changed (that|this) phone)\b""").containsMatchIn(text))
        }
    }
}
