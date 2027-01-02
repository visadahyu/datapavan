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
import org.visadahyu.datapavan.verifier.Yes
import org.visadahyu.datapavan.verifier.Checked
import org.visadahyu.datapavan.verifier.Held
import org.visadahyu.datapavan.verifier.LastingKey
import org.visadahyu.datapavan.verifier.MayRemember
import org.visadahyu.datapavan.verifier.PhonesPlace
import org.visadahyu.datapavan.verifier.PhoneState
import org.visadahyu.datapavan.verifier.Recognisers
import org.visadahyu.datapavan.verifier.RememberedPhone
import org.visadahyu.datapavan.verifier.RememberedPhones
import org.visadahyu.datapavan.verifier.Told
import org.visadahyu.datapavan.verifier.Value
import org.visadahyu.datapavan.verifier.Way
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
            is SecondItem.Digits -> it.words
            is SecondItem.Model, is SecondItem.Phone, SecondItem.Test -> null
        }
    }

    /** What a check came to of a phone that nothing is remembered of, and whose answer was for now only. */
    private fun told(result: CheckResult): Told = when (result) {
        is CheckResult.NotMade -> Told.NotMade(result)
        is CheckResult.Facts -> Told.First("12345", result, MayRemember.NO_LASTING_KEY)
    }

    private fun result(result: CheckResult) = SecondPhoneWords.result(told(result), today)
    private fun result(told: Told) = SecondPhoneWords.result(told, today)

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
            WhyNot.KEY_UNFIT to setOf(R.string.second_why_key_unfit),
            WhyNot.NOT_TIED to setOf(R.string.second_why_not_tied),
            WhyNot.TWO_STATEMENTS to setOf(R.string.second_why_two_statements),
            WhyNot.NOTHING_REMEMBERED to setOf(R.string.second_why_nothing_remembered),
            // Beside a phone that is remembered it is "not recognised", and there is none beside which it could be told (Told).
            WhyNot.ANOTHER_KEY to setOf(R.string.second_why_nothing_remembered),
            WhyNot.MEMORY_CLOSED to setOf(R.string.second_why_memory_closed),
        )
        assertEquals("a reason was added: give it its words", WhyNot.entries.toSet(), expected.keys)
        assertEquals(expected, notMade.groupBy({ it.why }, { SecondPhoneWords.why(it).words }).mapValues { it.value.toSet() })
        for (result in notMade) {
            val reasons = words(result(result)).filter { names.getValue(it).startsWith("second_why_") }
            assertEquals("$result", listOf(SecondPhoneWords.why(result).words), reasons)
            val means = words(result(result)).filter { names.getValue(it).startsWith("second_not_made_") }
            assertEquals("$result: and one sentence on what it means", 1, means.size)
        }
        // Two reasons share a text only where the way on is the same.
        assertEquals(listOf(R.string.second_why_newer, R.string.second_why_nothing_remembered), notMade.distinctBy { it.why to SecondPhoneWords.why(it).words }.groupBy { SecondPhoneWords.why(it).words }.filter { it.value.size > 1 }.keys.toList())
    }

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
        // And where the keystore did not say whether the phone that asks can recognise this one, which is no failure of an answer.
        assertEquals(R.string.second_list_unread, SecondPhoneWords.noAnswer(Checked(Checked.Step.NO_ANSWER, untold = true)))
        assertEquals(R.string.second_refused, SecondPhoneWords.noAnswer(Checked(Checked.Step.NO_ANSWER, why = IntegrityFailure.KEYS_REFUSED)))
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
            val words = words(SecondPhoneWords.beforeScanning(held, sdk))
            assertEquals(R.string.second_scan_how, words.first())
            assertEquals("$sdk $held", !held, R.string.second_scan_asks in words)
            assertTrue(R.string.second_scan_uses in words)
            assertEquals("$sdk: Android takes it back from 13 on", if (sdk >= 33) listOf(R.string.second_scan_back) else listOf(R.string.second_scan_stays), words.filter { it == R.string.second_scan_back || it == R.string.second_scan_stays })
            assertEquals("$sdk: its dashboard came with 12", sdk >= 31, R.string.second_scan_trace in words)
        }
        val asks = text(R.string.second_scan_asks) + text(R.string.second_scan_uses)
        assertTrue("only to read these codes" in asks && "only while you scan" in asks && "keeps no picture" in asks)
        // With a result that cannot come back the permission stays until that button, so nothing else is promised (CheckingFlow.isOver).
        assertEquals(listOf(R.string.second_done), SecondPhoneWords.beforeScanning(true, 33).single { it.words == R.string.second_scan_back }.names)
        assertTrue("gives the permission back once you tap \"%1${'$'}s\" under the result" in text(R.string.second_scan_back))
        // And after a no: what goes on, and what Android keeps from an app that asks for the camera and does not have it.
        val refused = text(R.string.second_scan_refused)
        assertTrue("keeps it from opening your camera app" in refused && "Android's settings" in refused)
    }

    /** It was not Android alone that closed the page, and "Go on" begins a first check: what is said names the list instead, and nobody as who did it. */
    @Test
    fun `where a result is gone the page says what happened and where to check that phone again`() {
        val gone = SecondPhoneWords.gone()
        assertEquals(SecondItem.Line(R.string.second_result_gone, names = listOf(R.string.second_phones)), gone)
        val words = text(gone.words)
        assertTrue(words, words.startsWith("The last result is gone: this phone does not keep such a result once its page is closed."))
        assertTrue(words, "If this phone remembers that one, begin with \"%1${'$'}s\"" in words)
        assertFalse(words, "Android" in words || Regex("""\byou (left|closed)\b""").containsMatchIn(words))
    }

    /** What could not be made is never shown as a result, nor a result as what could not be made. */
    @Test
    fun `the two kinds of result share nothing but the words of care and the limits`() {
        val facts = states.flatMap { words(result(it)) }.toSet()
        val not = notMade.flatMap { words(result(it)) }.toSet()
        assertEquals(setOf(R.string.second_safety, R.string.second_limits), facts intersect not)
        assertEquals(setOf(R.string.second_first_title), states.map { SecondPhoneWords.title(told(it)) }.toSet())
        assertEquals(setOf(R.string.second_not_made_title), notMade.map { SecondPhoneWords.title(told(it)) }.toSet())
    }

    @Test
    fun `the limits stand on the first page of each role and under every result`() {
        val pages = listOf(SecondPhoneWords.beforeAnswering(), SecondPhoneWords.beforeAsking()) + (states + notMade).map { result(it) } + later.map { result(it) }
        for (page in pages) assertEquals(1, words(page).count { it == R.string.second_limits })
    }

    @Test
    fun `the words of care stand first on both phones, and above what is or may be a serious sign`() {
        val answering = words(SecondPhoneWords.beforeAnswering())
        assertEquals(R.string.second_safety_here, answering.first())
        assertEquals("whoever is pressed reads last that nothing was shown yet", R.string.second_consent, answering.last())
        assertTrue("a second phone with Advanced alone has no way to check", R.string.second_needs_basic in answering)
        assertEquals(R.string.second_safety, words(SecondPhoneWords.beforeAsking()).first())
        for (result in (states + notMade).map(::told) + later) {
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
        assertTrue(notMade.flatMap { result(it) }.none { it is SecondItem.Line && it.alarm })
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
        val pages = listOf(SecondPhoneWords.beforeAnswering(), SecondPhoneWords.beforeAsking(), listOf(SecondPhoneWords.gone()), SecondPhoneWords.beforeScanning(false, 29), SecondPhoneWords.beforeScanning(false, 37)) +
            (states + notMade).map { result(it) } + later.map { result(it) } +
            later.flatMap { told -> listOf(true, false).map { SecondPhoneWords.offer(told, it) } } + listOf(true, false).map(SecondPhoneWords::choice) +
            listOf(today, null).map { SecondPhoneWords.known(Recognisers.Known(it), today) } + listOf(SecondPhoneWords.phone(phone, listOf(phone), today), Checked.Kept.entries.map(SecondPhoneWords::after)) +
            listOf(SecondPhoneWords.underTheDigits(), listOf(SecondPhoneWords.noChoice()), listOf(true, false).map(SecondPhoneWords::asNew), Checked.Kept.entries.mapNotNull(SecondPhoneWords::showing), SecondPhoneWords.recognisers(listOf("12345")))
        for (item in pages.flatten().distinct()) {
            val (words, values) = when (item) {
                is SecondItem.Heading -> item.words to 0
                is SecondItem.Listed -> item.words to 0
                is SecondItem.Line -> item.words to (if (item.value == null) item.names.size else 1)
                is SecondItem.Key -> item.words to 1
                is SecondItem.Digits -> item.words to 1
                is SecondItem.Model, is SecondItem.Phone, SecondItem.Test -> continue
            }
            assertEquals(names.getValue(words), values, Regex("""%\d\${'$'}[sd]""").findAll(text(words)).count())
        }
    }

    /** Counted alone, the names of two buttons can be exchanged, and the sentence sends people to a list that is not there. */
    @Test
    fun `each sentence names the buttons in the order in which they are tapped`() {
        fun said(item: SecondItem?) = read(listOfNotNull(item)).single()
        val there = "tap \"Have this phone checked\", then \"Phones that can recognise this one\", and forget"
        assertTrue(there in said(SecondPhoneWords.choice(renews = false).single { it is SecondItem.Line && it.words == R.string.second_choice_undo }))
        assertTrue(there in said(SecondPhoneWords.after(Checked.Kept.NEW_KEY)))
        assertTrue("nobody taps \"Remember this from now on\" there" in said(SecondPhoneWords.choice(renews = true).single { it is SecondItem.Line && it.words == R.string.second_choice_renews }))
        assertTrue("tap \"Answer as a new phone\" and \"Let that phone recognise this one\" there" in said(result(notRecognised.last()).single { it is SecondItem.Line && it.words == R.string.second_not_another_key }))
        assertTrue("begin with \"Phones that this one remembers\"" in said(SecondPhoneWords.beforeAsking().last()))
        assertTrue("begin with \"Phones that this one remembers\"" in said(SecondPhoneWords.gone()))
        assertTrue("under \"Phones that this one remembers\"" in said(SecondPhoneWords.offer(firsts[0], false).last()))
        assertTrue("tap \"Scan\" and hold" in said(SecondPhoneWords.beforeScanning(false, 33).first()).replaceFirstChar(Char::lowercase))
        assertTrue("once you tap \"Done\" under" in said(SecondPhoneWords.beforeScanning(false, 33).single { it.words == R.string.second_scan_back }))
        assertTrue("someone has to tap \"Let that phone recognise this one\" on the other phone" in said(result(told(sound)).single { it is SecondItem.Line && it.words == R.string.second_first_how }))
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
            // The phone that is checked says why it cannot be recognised; the one that checks never names the setting (decision 8).
            assertEquals(name, name == "second_here_setting", "Keep nothing" in text)
            assertFalse(name, Regex("""\b(owner|you have changed|you changed (that|this) phone)\b""").containsMatchIn(text))
        }
    }

    private val key = LastingKey(Way.ATTESTS, "", listOf("1"), test = false)
    private val day = LocalDate.of(2026, 12, 1)
    private val phone = RememberedPhone("12345", 3, "Maryam", key, PhoneState(sound), day, day.plusDays(9))
    private val same = sound.copy(tied = CheckResult.Tied.Known)
    private val new = sound.copy(tied = CheckResult.Tied.New(key))
    private fun beside(facts: CheckResult.Facts, before: RememberedPhone = phone) = Told.of(before.pair, before, facts) {
        if (it.tied == null) MayRemember.NO_LASTING_KEY else if (PhoneState(it).isVouchedFor) MayRemember.YES else MayRemember.NOT_VOUCHED_FOR
    }

    /** Each change alone, as it can come of one check. */
    private val changes = mapOf(
        Value.LOCK_STATE to same.copy(deviceLocked = false), Value.BOOT_STATE to same.copy(verifiedBoot = 1), Value.BOOT_KEY to same.copy(bootKey = "cc"), Value.MODEL to same.copy(model = CheckResult.Model("Sony", "x")),
        Value.ANDROID to same.copy(osVersion = 150_000), Value.SYSTEM_PATCH to same.copy(osPatchLevel = 202_611), Value.VENDOR_PATCH to same.copy(vendorPatchLevel = 202_601),
        Value.BOOT_PATCH to same.copy(bootPatchLevel = 202_601), Value.BOOT_HASH to same.copy(bootHash = "ee"),
    )

    /** For now only from the chip, of a phone whose lasting key is in the trusted environment: a sound phone may answer so each time. */
    private val elsewhere = beside(sound.copy(chip = true))
    private val untoldNow = same.copy(model = null, osVersion = null, osPatchLevel = null, vendorPatchLevel = null, bootPatchLevel = null)
    private val noChange = listOf(
        beside(same), (beside(same) as Told.NoChange).copy(isWritten = true), beside(same.copy(osPatchLevel = 202_701, osVersion = 170_000, bootHash = "ee")), beside(same, phone.copy(last = today.plusDays(1))),
    )
    private val changed = changes.values.map { beside(it) } + beside(untoldNow)
    private val notRecognised = listOf(
        beside(sound), beside(new), beside(new.copy(chip = true, edition = AnswerEdition.PLAY, osPatchLevel = 202_601)), beside(new.copy(deviceLocked = false)), beside(same.copy(chip = true)),
        beside(same.copy(edition = AnswerEdition.PLAY)), elsewhere, Told.of(phone.pair, phone, CheckResult.NotMade(WhyNot.ANOTHER_KEY)) { MayRemember.YES },
    )
    private val firsts = listOf(Told.First("12345", new, MayRemember.YES), Told.First("12345", new.copy(deviceLocked = false), MayRemember.NOT_VOUCHED_FOR), Told.First("12345", new.copy(verifiedBoot = 2), MayRemember.NOT_VOUCHED_FOR))
    private val later = noChange + changed + notRecognised + firsts

    /** Decision 9's kinds can never be taken for one another: by title, by the page's own tag, and by what stands first under the title. */
    @Test
    fun `no kind of result looks like another`() {
        assertTrue(noChange.all { it is Told.NoChange } && changed.all { it is Told.Changed } && notRecognised.all { it is Told.NotRecognised })
        val kinds = listOf(noChange, changed, notRecognised, firsts, notMade.map(::told))
        val titles = kinds.map { kind -> kind.map(SecondPhoneWords::title).toSet() }
        assertEquals(listOf("No change seen", "Something changed", "Not recognised", "What the other phone answered", "The check could not be made"), titles.map { text(it.single()) })
        assertEquals(listOf("second-no-change", "second-changed", "second-not-recognised", "second-result", "second-not-made"), kinds.map { kind -> kind.map(::resultTag).toSet().single() })
        // The words of no change stand under no other result, in no form; nor does any other say that a phone stayed as it was.
        val none = setOf(R.string.second_no_change_title, R.string.second_no_change, R.string.second_no_change_from, R.string.second_not_written)
        for (told in kinds.drop(1).flatten()) {
            assertEquals("$told", emptySet<Int>(), words(result(told)).toSet() intersect none)
            assertFalse("$told", words(result(told)).any { NOTHING_CHANGED.containsMatchIn(text(it)) })
        }
        for (told in noChange) assertEquals("$told", 1, words(result(told)).count { it == R.string.second_no_change || it == R.string.second_no_change_from })
        // And what was not recognised says so before anything that its hardware says.
        for (told in notRecognised) {
            val page = words(result(told))
            val why = page.indexOfFirst { NOT_THE_ONE.containsMatchIn(text(it)) }
            assertTrue("$told", why in 0..3 && (R.string.second_says !in page || why < page.indexOf(R.string.second_says)))
        }
        assertEquals("each way in which it was not has its own words", 5, notRecognised.mapNotNull { told -> words(result(told)).firstOrNull { NOT_THE_ONE.containsMatchIn(text(it)) } }.toSet().size)
    }

    /** What is remembered, in this test's memory alone, and the day on this phone. */
    private val place = object : PhonesPlace {
        var phones = emptyList<RememberedPhone>()
        override fun read() = Held.Phones(phones)
        override fun write(phones: List<RememberedPhone>): Boolean {
            this.phones = phones
            return true
        }

        override fun forget() = write(emptyList())
    }
    private var now = LocalDate.of(2027, 3, 12)
    private val memory = RememberedPhones({ place }, { now })

    /** A check on the day [month]/[day] of the one phone that is remembered, or of a new one, as the pages have it told. */
    private fun check(month: Int, day: Int, facts: CheckResult.Facts): Told {
        now = LocalDate.of(2027, month, day)
        return memory.told("12345", place.phones.singleOrNull(), facts)
    }

    /** [items] as they are read, with their days and values in them. */
    private fun read(items: List<SecondItem>): List<String> = items.mapNotNull { item ->
        when (item) {
            is SecondItem.Line -> (listOfNotNull(item.value) + item.names.map(::text)).foldIndexed(text(item.words)) { at, words, value -> words.replace("%${at + 1}${'$'}s", value) }
            is SecondItem.Digits -> text(item.words).replace("%1${'$'}s", item.digits)
            else -> words(listOf(item)).singleOrNull()?.let(::text)
        }
    }

    private fun phonesPage() = read(SecondPhoneWords.phone(place.phones.single(), place.phones, now))
    private val days = Regex("""\d{4}-\d{2}-\d{2}""")

    /**
     * A check that finds a change, or does not recognise the phone, writes nothing down until the user accepts it. So no later page knows of it, and none may speak as if it did: each day
     * that is said is the one of the check that is meant, and nothing says that there was no change from one day to another (the review of 3b, 1).
     */
    @Test
    fun `no day is said of a time in which a change may have been found`() {
        fun days(anew: String, of: String) = listOf("Remembered, or remembered anew, on: $anew", "The lines below are of the check on: $of")
        fun page(anew: String, of: String) {
            val page = phonesPage()
            assertEquals("the page's first two lines", days(anew, of), page.take(2))
            assertTrue("and no other day: $page", page.drop(2).none(days::containsMatchIn))
            assertFalse("$page", page.any { NOTHING_CHANGED.containsMatchIn(it) || "since" in it || "without a change" in it })
        }
        // After a first check, which compared nothing.
        assertEquals(RememberedPhones.Remembering.DONE, memory.remember(check(3, 12, new), Yes.given()))
        page("2027-03-12", "2027-03-12")
        fun same(month: Int, day: Int, from: String) {
            val told = check(month, day, same)
            assertTrue("$told", told is Told.NoChange)
            val result = read(SecondPhoneWords.result(told, now))
            assertTrue("$result", "The same key answered. Nothing but updates differs from the check of $from." in result)
            assertEquals("the second is the list's of withdrawn keys", listOf(from, "2026-12-30"), result.flatMap { line -> days.findAll(line).map { it.value } })
        }
        same(3, 15, from = "2027-03-12")
        page("2027-03-12", "2027-03-15")
        // A change that was not accepted, and the page straight after it.
        val older = check(3, 20, same.copy(osPatchLevel = 202_601))
        assertTrue(older is Told.Changed)
        assertTrue("with the day of what is remembered", "The same key answered, but what that phone's hardware says differs from the check of 2027-03-15." in read(SecondPhoneWords.result(older, now)))
        page("2027-03-12", "2027-03-15")
        // A phone that was not recognised: for now only, and with a key that nobody accepted.
        for (facts in listOf(sound, new)) assertTrue(check(3, 25, facts) is Told.NotRecognised)
        page("2027-03-12", "2027-03-15")
        // It was brought up to date again. The change of 20 March is known to nobody here, and no sentence reaches over it.
        same(4, 1, from = "2027-03-15")
        page("2027-03-12", "2027-04-01")
        // "Remember this from now on": of the check that found the change, and so no day without one.
        assertEquals(RememberedPhones.Remembering.DONE, memory.remember(check(4, 5, same.copy(bootKey = "cc")), Yes.given()))
        page("2027-04-05", "2027-04-05")
        assertTrue("the values from before are not taken back in silence", check(4, 9, same) is Told.Changed)
        page("2027-04-05", "2027-04-05")
    }

    /** What is remembered is not the last check, where that one found a change which nobody accepted. */
    @Test
    fun `nothing is compared with the last check in words`() {
        for ((name, text) in texts) if (name.startsWith("second_")) assertFalse(name, "last check" in text)
    }

    @Test
    fun `no change says from which check, whose key it was, and what it does not say`() {
        val page = result(noChange.first())
        assertEquals(listOf(SecondItem.Line(R.string.second_compared), SecondItem.Phone("Maryam", 3), SecondItem.Line(R.string.second_no_change_from, "2026-12-10"), SecondItem.Line(R.string.second_not_written)), page.take(4))
        assertTrue(SecondItem.Line(R.string.second_same_key) in page)
        assertFalse("what was written down is not spoken of", R.string.second_not_written in words(result(noChange[1])))
        assertFalse("nor that nothing is newer", R.string.second_newer in words(page))
        // What an update brings stands apart, under what is said of the check, and after what the hardware says.
        val updated = result(noChange[2])
        val newer = updated.indexOf(SecondItem.Line(R.string.second_newer))
        assertEquals(listOf(SecondItem.Listed(R.string.second_value_android), SecondItem.Listed(R.string.second_value_patch)), updated.subList(newer + 1, newer + 3))
        assertTrue(newer > updated.indexOf(SecondItem.Heading(R.string.second_about_title)))
        // A day that has not come is none.
        assertEquals(SecondItem.Line(R.string.second_no_change), result(noChange[3])[2])
    }

    /** Each by itself, with its ordinary causes, before what the hardware says now; and none that says who did it. */
    @Test
    fun `each change is told by itself and with a cause`() {
        val own = mapOf(
            Value.LOCK_STATE to R.string.second_change_lock, Value.BOOT_STATE to R.string.second_change_start, Value.BOOT_KEY to R.string.second_change_key, Value.MODEL to R.string.second_change_model,
            Value.BOOT_HASH to R.string.second_change_build,
        )
        for ((value, facts) in changes) {
            val page = result(beside(facts))
            val all = own.values + R.string.second_older + R.string.second_untold
            assertEquals("$value", listOf(own[value] ?: R.string.second_older), words(page).filter { it in all })
            assertTrue("$value", words(page).indexOf(own[value] ?: R.string.second_older) < words(page).indexOf(R.string.second_says))
            assertEquals("$value", 1, words(page).count { it == R.string.second_changed_means })
        }
        // An older one with both numbers.
        val older = result(beside(changes.getValue(Value.ANDROID)))
        val at = older.indexOf(SecondItem.Heading(R.string.second_older))
        assertEquals(listOf(SecondItem.Line(R.string.second_android, "15"), SecondItem.Line(R.string.second_before, "16"), SecondItem.Line(R.string.second_older_why)), older.subList(at + 1, at + 4))
        // Another key with both, and the one of now once.
        val keys = result(beside(changes.getValue(Value.BOOT_KEY))).filterIsInstance<SecondItem.Key>()
        assertEquals(listOf(SecondItem.Key(R.string.second_change_key_before, sound.bootKey), SecondItem.Key(R.string.device_boot_key, "cc")), keys)
        val untold = result(beside(untoldNow))
        assertEquals(
            listOf(R.string.second_value_model, R.string.second_value_android, R.string.second_value_patch, R.string.second_value_vendor, R.string.second_value_boot),
            untold.subList(0, untold.indexOf(SecondItem.Line(R.string.second_untold_why))).filterIsInstance<SecondItem.Listed>().map { it.words },
        )
        for (name in texts.keys.filter { it.startsWith("second_change") || it.startsWith("second_not_") }) assertFalse(name, Regex("""\b(you (have )?(changed|installed|unlocked|did)|your fault)\b""").containsMatchIn(texts.getValue(name)))
    }

    /** After a new key nothing else would say that the phone answers from another place; and that nothing differs is not said of a phone that was not recognised. */
    @Test
    fun `what differs beside a phone that was not recognised is told, and that nothing does is not`() {
        val page = words(result(notRecognised[2]))
        assertEquals(listOf(R.string.second_beside, R.string.second_change_chip, R.string.second_change_edition, R.string.second_older), page.filter { it in setOf(R.string.second_beside, R.string.second_change_chip, R.string.second_change_edition, R.string.second_older) })
        assertFalse(R.string.second_beside in words(result(notRecognised[1])))
        // The place alone that answered for now only is no sign, and has no cause that could be told; all else beside it is (the review of 3b, 14).
        assertFalse(R.string.second_change_chip in words(result(elsewhere)) || R.string.second_beside in words(result(elsewhere)))
        assertTrue(R.string.second_change_model in words(result(beside(sound.copy(chip = true, model = CheckResult.Model("Sony", "x"))))))
        // Where the same key answered from another place, or after a new one that looks for the chip first too, it is told.
        for (told in listOf(notRecognised[2], notRecognised[4])) assertTrue(R.string.second_change_chip in words(result(told)))
        // The way out of two phones that hold different keys.
        assertEquals(listOf(R.string.second_as_new, R.string.second_choice_open), result(notRecognised.last()).filterIsInstance<SecondItem.Line>().single { it.words == R.string.second_not_another_key }.names)
    }

    @Test
    fun `it is offered to remember only what can be, and else said why not`() {
        fun offer(told: Told) = words(SecondPhoneWords.offer(told, false))
        assertEquals(listOf(R.string.second_remember_title, R.string.second_remember_use, R.string.second_remember_kept, R.string.second_remember_seen, R.string.second_remember_undo), offer(firsts[0]))
        assertEquals(listOf(R.string.second_not_kept_unlocked), offer(firsts[1]))
        assertEquals(listOf(R.string.second_not_kept_unverified), offer(firsts[2]))
        // Of a phone that is remembered it is the answer that is not, and what was there stays.
        for (told in listOf(changed[0], notRecognised[3])) assertEquals("$told", listOf(R.string.second_not_kept_unlocked, R.string.second_not_kept_stays), offer(told))
        assertEquals(listOf(R.string.second_remember_now_title, R.string.second_remember_changed), offer(changed[1]))
        assertEquals(listOf(R.string.second_remember_now_title, R.string.second_remember_anew), offer(notRecognised[1]))
        // The same key from another part of the hardware, or by another edition: no new key takes a place.
        for (told in listOf(notRecognised[4], notRecognised[5])) assertEquals("$told", listOf(R.string.second_remember_now_title, R.string.second_remember_changed), offer(told))
        for (words in listOf(R.string.second_remember_changed, R.string.second_remember_anew)) assertTrue(text(words).let { it.startsWith("Choose this only if you know ") && "What was remembered before goes" in it })
        assertTrue("Its new key" in text(R.string.second_remember_anew) && "new key" !in text(R.string.second_remember_changed))
        for (told in noChange + notMade.map(::told) + notRecognised.first() + elsewhere + notRecognised.last() + told(sound)) assertEquals("$told", emptyList<Int>(), offer(told))
        for (told in later + notMade.map(::told)) assertEquals("$told", R.string.second_remember_title in offer(told) || R.string.second_remember_now_title in offer(told), SecondPhoneWords.isOffered(told))
        // Where it is kept until the screen turns off alone, that is said, and not why.
        for (told in listOf(firsts[0], changed[1])) assertTrue(R.string.second_remember_short in words(SecondPhoneWords.offer(told, true)) && R.string.second_remember_short !in offer(told))
        assertEquals("what became of a yes", 4, RememberedPhones.Remembering.entries.map(SecondPhoneWords::remembering).toSet().size)
        // Under the setting it is in memory and not sealed, and the page does not say which.
        assertFalse("sealed" in text(R.string.second_remember_kept))
        // Another try cannot help where the phone was renamed or forgotten meanwhile.
        assertTrue("or check that phone once more" in text(R.string.second_remember_failed))
    }

    /** Nobody is known to have changed a phone that was not recognised: it may have answered for now only, by choice, with its owner reading along (the review of 3b, 13). */
    @Test
    fun `who changed that phone is asked after a change alone`() {
        fun last(told: Told) = words(result(told)).last()
        for (told in notRecognised) assertEquals("$told", R.string.second_next_unknown, last(told))
        for (told in changed) assertEquals("$told", R.string.second_next_warning, last(told))
        assertEquals(R.string.second_next_warning, last(told(sound.copy(deviceLocked = false))))
        for (told in listOf(noChange.first(), told(sound), firsts[0])) assertEquals("$told", R.string.second_next_locked, last(told))
        assertFalse("who" in text(R.string.second_next_unknown).split(' '))
    }

    /** A key that Android ended lets nobody recognise this phone at a later check, whatever is answered now (the review of 3b, 12). */
    @Test
    fun `that the other phone can still recognise this one is said only where it can`() {
        assertEquals(listOf(R.string.second_not_known, R.string.second_as_new_now), listOf(true, false).map { SecondPhoneWords.asNew(it).words })
        assertTrue("can recognise this one at a later check" in text(R.string.second_as_new_now) && "can recognise" !in text(R.string.second_not_known))
    }

    /** With a new key and as the one that is known the page says so; the page before it said the rest (the review of 3b, 6). */
    @Test
    fun `the codes say as what this phone answers`() {
        assertEquals(
            mapOf(Checked.Kept.NOTHING to null, Checked.Kept.NEW_KEY to R.string.second_showing_new, Checked.Kept.AS_BEFORE to R.string.second_showing_known),
            Checked.Kept.entries.associateWith { SecondPhoneWords.showing(it)?.words },
        )
    }

    @Test
    fun `the yes stands under what is made, who sees it, what the other phone keeps and how to end it`() {
        val page = words(SecondPhoneWords.choice(renews = false))
        assertEquals(
            listOf(R.string.second_choice_help, R.string.second_choice_made, R.string.second_choice_seen, R.string.second_choice_other, R.string.second_choice_undo, R.string.second_choice_free), page,
        )
        assertEquals(page + R.string.second_choice_renews, words(SecondPhoneWords.choice(renews = true)).sortedBy { if (it == R.string.second_choice_renews) 1 else 0 })
        // Whoever agrees under pressure has to know before the yes that ending it is seen on the other phone, and who is told (the review of 3b, 9).
        assertTrue("that phone then says that it does not recognise this one" in text(R.string.second_choice_undo))
        assertTrue(text(R.string.second_choice_seen).startsWith("No phone but that one is told of it."))
        // Both lists of what is kept are whole: RememberedPhone's parts there, and what the key's name and Android's keystore hold here.
        for (kept in listOf("hardware said", "its model", "public half of the key", "numbers of the certificates", "five digits", "two dates", "a name")) assertTrue(kept, kept in text(R.string.second_choice_other))
        for (kept in listOf("makes a key", "Five digits", "the day")) assertTrue(kept, kept in text(R.string.second_choice_made))
        // The old key goes as the new answer is shown, and is of no use either where the other phone is not told to remember the new one.
        assertTrue("as soon as the new codes are shown" in text(R.string.second_choice_renews))
    }

    /**
     * Two people look at the page for the digits: one reads them out, and the other may have asked to be let. So it says the same with "Keep nothing on this phone" on and off, and the page
     * behind its button says what is so and not why (decided by the maintainer on 2027-01-01; the review of 3b, 11).
     */
    @Test
    fun `that there is no choice is said without the reason, and with nothing false`() {
        assertEquals(listOf(R.string.second_now_only, R.string.second_choice_help), words(SecondPhoneWords.underTheDigits()))
        val said = text(SecondPhoneWords.noChoice().words)
        assertEquals("This phone cannot let another phone recognise it. The check gives the same result without that.", said)
        // No cause that is none, and no other try: neither would help.
        for (words in listOf(said, text(R.string.second_why), text(R.string.second_here_setting))) assertFalse(words, Regex("""\b(again|error|restart|cannot be read|just now|setting)\b""", RegexOption.IGNORE_CASE).containsMatchIn(words))
        assertTrue("can guess that this is on" in text(R.string.second_here_setting))
    }

    /** Somebody afraid may find a phone there that they do not know. */
    @Test
    fun `the list of who can recognise this phone says what can stand there`() {
        assertEquals(listOf(R.string.second_list_intro, R.string.second_list_left), words(SecondPhoneWords.recognisers(listOf("12345"))))
        for (none in listOf(null, emptyList<String>())) assertEquals("$none", emptyList<SecondItem>(), SecondPhoneWords.recognisers(none))
        assertTrue("never finished" in text(R.string.second_list_left))
        // A list that cannot be read is never one without an entry, on either phone; and where there are entries neither is said.
        assertEquals(listOf(R.string.second_list_unread, R.string.second_list_none, null), listOf(null, emptyList(), listOf("12345")).map(SecondPhoneWords::noRecognisers))
        assertEquals(
            listOf(R.string.second_closed, R.string.second_lost, R.string.second_phones_none, null),
            listOf(Held.Closed, Held.Lost, Held.Phones(emptyList()), Held.Phones(listOf(phone))).map(SecondPhoneWords::noPhones),
        )
        // And the other list, empty: which of the two phones has to let the other recognise it.
        assertTrue("if that was allowed on that phone" in text(R.string.second_phones_none))
    }

    @Test
    fun `a day is said only where there is one`() {
        fun first(since: LocalDate?) = SecondPhoneWords.known(Recognisers.Known(since), today).first()
        assertEquals(SecondItem.Line(R.string.second_known_since, "2026-12-01"), first(day))
        for (none in listOf(null, today.plusDays(1))) assertEquals(SecondItem.Line(R.string.second_known_before), first(none))
        fun days(phone: RememberedPhone) = SecondPhoneWords.phone(phone, listOf(phone), today).filterIsInstance<SecondItem.Line>().filter { it.words == R.string.second_phone_first || it.words == R.string.second_phone_last }.map { it.value }
        assertEquals(listOf("2026-12-01", "2026-12-10"), days(phone))
        assertEquals(listOf("2026-12-01"), days(phone.copy(last = today.plusDays(3))))
    }

    /**
     * All five digits are the pair, by which anybody who has the phone open could compose a question, and the page of a phone that is known tells the day. So two stand in either list, and
     * more only where two entries of that list would be the same (the review of 3b, 10).
     */
    @Test
    fun `either list shows as few digits as tell its entries apart`() {
        fun shown(vararg pairs: String) = pairs.map { SecondPhoneWords.ending(it, pairs.toList()) }
        assertEquals(listOf("45"), shown("12345"))
        assertEquals(listOf("45", "46", "00"), shown("12345", "12346", "00000"))
        assertEquals("the two that end the same, and no other", listOf("345", "745", "46"), shown("12345", "12745", "12346"))
        assertEquals(listOf("2345", "0345", "745"), shown("12345", "10345", "12745"))
        assertEquals(listOf("12345", "22345"), shown("12345", "22345"))
        // On the phone that remembers, among its own; and spelled by a screen reader, for which they would be a number.
        fun on(vararg others: String) = SecondPhoneWords.phone(phone, listOf(phone) + others.map { phone.copy(pair = it) }, today).filterIsInstance<SecondItem.Digits>()
        assertEquals(listOf(SecondItem.Digits(R.string.second_phone_digits, "45")), on("54321"))
        assertEquals(listOf(SecondItem.Digits(R.string.second_phone_digits, "345")), on("54321", "00045"))
        // The two phones may show one more than the other, and the words say what to do then.
        assertTrue("compare their ends" in text(R.string.second_phone_digits) && "the same ending" in text(R.string.second_list_intro))
        // Whoever can open the other phone too can compare.
        assertTrue("this list alone does not tell whose phones they are" in text(R.string.second_list_intro))
        for (page in listOf(read(SecondPhoneWords.phone(phone, listOf(phone), today)), read(SecondPhoneWords.recognisers(listOf("12345"))))) assertTrue("$page", page.none { phone.pair in it })
    }

    @Test
    fun `a memory that cannot be read now and one that never will have words of their own`() {
        assertEquals(listOf(null, R.string.second_closed, R.string.second_lost), listOf(Held.Phones(emptyList()), Held.Closed, Held.Lost).map(SecondPhoneWords::unread))
        assertEquals(listOf(R.string.second_after, R.string.second_after_new, R.string.second_after_known), Checked.Kept.entries.map { SecondPhoneWords.after(it).words })
    }

    private companion object {
        /** That nothing changed, in the forms that a text here has for it: of a result without a change alone. */
        /** How each of the five begins that were not the phone that is remembered. */
        val NOT_THE_ONE = Regex("""^The other phone (did not answer|answered (for now only|with a new key), and not) as the one you remember\b""")
        val NOTHING_CHANGED = Regex("""\b[Nn]o change\b|not changed|\b[Nn]othing (but|else|changed|differs)\b""")
    }
}
