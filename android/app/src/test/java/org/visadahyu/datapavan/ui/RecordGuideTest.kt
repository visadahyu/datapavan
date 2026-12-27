package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.Debugging
import org.visadahyu.datapavan.record.RecordChoice.State
import org.visadahyu.datapavan.ui.RecordGuide.Asked

/** The page on Android's record (ADR 0060, decision 4): what stands above what, in each state, and what is never said. */
class RecordGuideTest {
    private val package0 = "org.visadahyu.datapavan"
    private fun phone(sdk: Int = 34, maker: String = "Google", advanced: Boolean = false) =
        GuidePhone(sdk, maker, if (advanced) "$package0.advanced" else package0, advanced)

    private val phones = (29..38).flatMap { sdk ->
        listOf("Google", "samsung", "Xiaomi", "OPPO", "OnePlus", "Meizu", "HUAWEI").flatMap { maker -> listOf(true, false).map { phone(sdk, maker, it) } }
    }.flatMap { listOf(it, it.copy(debugging = Debugging(usb = true, options = true, wireless = false)), it.copy(debugging = Debugging(usb = false, options = false, wireless = true))) }
    private val answers = listOf(true, false).flatMap { a -> listOf(true, false).flatMap { b -> listOf(Asked(a, b, leftOn = false), Asked(a, b, leftOn = true), Asked(a, b, looked = true)) } }

    private fun List<GuideItem>.words() = mapNotNull { if (it is GuideItem.Line) it.words else if (it is GuideItem.Heading) it.words else null }
    private fun List<GuideItem>.place(words: Int) = indexOfFirst { it is GuideItem.Line && it.words == words || it is GuideItem.Heading && it.words == words }
    private fun List<GuideItem>.acts() = filterIsInstance<GuideItem.Button>().map { it.act }

    /** What must be read before anything is done, in its order; and nothing that is done stands above any of it. */
    private val first = listOf(R.string.record_safety, R.string.record_what, R.string.record_who_sees, R.string.record_searched, R.string.record_opens, R.string.record_reads, R.string.record_stays)

    @Test
    fun theWordsOfCareStandAboveEveryStep() {
        for (state in State.entries) for (phone in phones) for (asked in answers) {
            val page = RecordGuide.page(state, phone, asked)
            val places = first.map { page.place(it) }
            assertTrue("$state $phone: all there", places.none { it < 0 })
            assertEquals("$state $phone: in their order", places.sorted(), places)
            assertEquals("the first of all", 0, places.first())
            val done = page.indexOfFirst { it is GuideItem.Button || it is GuideItem.Command || it is GuideItem.Line && it.words in STEPS }
            assertTrue("$state $phone $asked: $done", done > places.last())
            if (phone.advanced) assertTrue(listOf(R.string.record_who_sees_advanced, R.string.record_internet).all { page.place(it) in 0 until done })
            if (state == State.NEVER || state == State.GONE) assertTrue("what the computer can do, before the steps", page.place(R.string.record_computer) in 0 until done)
        }
    }

    /** Whoever finds the permission held and did not give it reads so, whatever was chosen since. */
    @Test
    fun whoDidNotGiveItIsTold() {
        for (state in State.entries) for (phone in phones) {
            val page = RecordGuide.page(state, phone)
            val held = state !in setOf(State.NEVER, State.GONE)
            assertEquals("$state", held, page.place(R.string.record_given_not_you) >= 0)
            if (held) assertTrue(page.place(R.string.record_given_not_you) < page.indexOfFirst { it is GuideItem.Button || it is GuideItem.Command })
            assertEquals("$state: how to take it back", held, page.any { it is GuideItem.Command && " revoke " in it.line })
        }
    }

    @Test
    fun eachStateSaysItsOwn() {
        val own = mapOf(
            State.NEVER to R.string.record_none, State.GIVEN to R.string.record_given, State.ON to R.string.record_on, State.OFF to R.string.record_off_stays,
            State.CLOSED to R.string.record_not_here, State.GONE to R.string.record_gone,
        )
        for ((state, words) in own) for (asked in answers) {
            val page = RecordGuide.page(state, phone(), asked)
            assertEquals("$state", listOf(words), own.values.filter { it in page.words() })
        }
        assertEquals(listOf(GuideAct.STOP, GuideAct.SHOW_BACK), RecordGuide.page(State.ON, phone()).acts())
        assertTrue(RecordGuide.page(State.ON, phone()).let { it.place(R.string.record_stop_seen) in 0 until it.indexOfFirst { item -> item is GuideItem.Button } })
        assertEquals(listOf(GuideAct.SHOW, GuideAct.SHOW_BACK), RecordGuide.page(State.OFF, phone()).acts())
        assertEquals("nothing to choose where the phone does not give it", listOf(GuideAct.SHOW_BACK), RecordGuide.page(State.CLOSED, phone()).acts())
    }

    /** The yes comes once debugging is off, or the person leaves it on; from Android 17, which never tells, once they say that they looked or will not now. */
    @Test
    fun theYesComesAfterTheTurningOff() {
        for (sdk in 29..36) {
            val on = phone(sdk).copy(debugging = Debugging(usb = true, options = true, wireless = false))
            assertEquals("$sdk", listOf(GuideAct.LEAVE_ON, GuideAct.SHOW_BACK), RecordGuide.page(State.GIVEN, on).acts())
            assertEquals("$sdk", listOf(GuideAct.SHOW, GuideAct.STOP, GuideAct.SHOW_BACK), RecordGuide.page(State.GIVEN, on, Asked(leftOn = true)).acts())
            val off = RecordGuide.page(State.GIVEN, phone(sdk))
            assertEquals("$sdk", listOf(GuideAct.SHOW, GuideAct.STOP, GuideAct.SHOW_BACK), off.acts())
            assertTrue("the turning off stands above the yes", off.place(R.string.record_undo_title) in 0 until off.indexOfFirst { it is GuideItem.Button })
        }
        for (sdk in 37..38) {
            assertEquals("$sdk", listOf(GuideAct.LOOKED, GuideAct.LEAVE_ON, GuideAct.SHOW_BACK), RecordGuide.page(State.GIVEN, phone(sdk)).acts())
            for (asked in listOf(Asked(looked = true), Asked(leftOn = true))) assertEquals("$sdk", listOf(GuideAct.SHOW, GuideAct.STOP, GuideAct.SHOW_BACK), RecordGuide.page(State.GIVEN, phone(sdk), asked).acts())
            assertEquals("a 1 is believed", listOf(GuideAct.LEAVE_ON, GuideAct.SHOW_BACK), RecordGuide.page(State.GIVEN, phone(sdk).copy(debugging = Debugging(usb = true, options = false, wireless = false))).acts())
        }
    }

    /** From Android 17 a "0" is never told as off, in no state; and with the mode on the page goes on to say that it is not told. */
    @Test
    fun onAndroid17NothingSaysThatItIsOff() {
        for (state in State.entries) for (phone in phones.filter { it.sdk >= 37 }) for (asked in answers) {
            val page = RecordGuide.page(state, phone, asked)
            if (!phone.debugging.usb) assertFalse("$state $phone", R.string.record_all_off in page.words())
            if (phone.untold && state in setOf(State.GIVEN, State.ON, State.CLOSED)) {
                val line = page.filterIsInstance<GuideItem.Line>().single { it.words == R.string.record_cannot_tell }
                assertEquals(listOf((phone.sdk - 20).toString()) to listOf("developer_options"), line.text to line.labels)
            }
        }
        for (phone in phones.filter { it.sdk < 37 }) assertFalse(R.string.record_cannot_tell in RecordGuide.page(State.GIVEN, phone).words())
    }

    /** Who stopped half way finds the turning off before the steps, as long as the phone says that something is on. */
    @Test
    fun whatWasLeftOnIsTurnedOffFirst() {
        val left = phone().copy(debugging = Debugging(usb = true, options = false, wireless = false))
        val page = RecordGuide.page(State.NEVER, left)
        assertTrue(page.place(R.string.record_undo_title) in 0 until page.indexOfFirst { it is GuideItem.Button })
        assertTrue(R.string.record_debugging_on in page.words())
        assertFalse(R.string.record_undo_title in RecordGuide.page(State.NEVER, phone()).words())
        val steps = RecordGuide.page(State.NEVER, phone(), Asked(steps = true))
        assertTrue("said above the first step", steps.place(R.string.record_if_you_stop) in 0 until steps.place(R.string.record_phone_1))
    }

    /** "Do the last steps all the same" is said above the steps: so they stand below them, before the permission is there too, once something is on. */
    @Test
    fun whoStopsHalfWayHasTheLastSteps() {
        for (state in listOf(State.NEVER, State.GONE)) for (phone in phones) for (trouble in listOf(true, false)) {
            val page = RecordGuide.page(state, phone, Asked(steps = true, trouble = trouble))
            val undo = page.place(R.string.record_undo_title)
            assertEquals("$phone", phone.untold || phone.debugging.any, undo > page.indexOfFirst { it is GuideItem.Button && it.act == GuideAct.CHECK })
            assertEquals("once", if (undo < 0) 0 else 1, page.count { it is GuideItem.Heading && it.words == R.string.record_undo_title })
        }
    }

    /**
     * Taking it back needs the computer again: with the permission held the steps are there on request, with the line that takes it back alone, and what
     * they turn on is turned off after them, once.
     */
    @Test
    fun theStepsAreThereToTakeItBack() {
        for (state in State.entries) for (phone in phones) for (trouble in listOf(true, false)) {
            val held = state !in setOf(State.NEVER, State.GONE)
            assertEquals("$state", held, GuideAct.SHOW_BACK in RecordGuide.page(state, phone).acts())
            if (!held) continue
            val page = RecordGuide.page(state, phone, Asked(trouble = trouble, back = true))
            val line = page.indexOfFirst { it is GuideItem.Command }
            val steps = listOf(R.string.record_take_back, R.string.record_computer, R.string.record_phone_1, R.string.record_phone_2, R.string.record_computer_1).map { page.place(it) }
            assertEquals("$state $phone", steps.sorted(), steps)
            assertTrue("$state $phone", steps.first() >= 0 && steps.last() < line)
            assertTrue("no line that gives it", page.filterIsInstance<GuideItem.Command>().let { all -> all.size == 2 && all.all { " revoke " in it.line } })
            assertFalse("no button for what is shown", GuideAct.SHOW_BACK in page.acts())
            val undo = page.place(R.string.record_undo_title)
            assertEquals("$state $phone", state == State.GIVEN || phone.untold || phone.debugging.any, undo > line)
            assertEquals("once", if (undo < 0) 0 else 1, page.count { it is GuideItem.Heading && it.words == R.string.record_undo_title })
        }
        val after = RecordGuide.page(State.GONE, phone(37), Asked(back = true))
        assertTrue("Android 17 never tells: so it is said once more when the permission is gone", after.place(R.string.record_undo_title) >= 0)
    }

    /** Whoever stops it, or finds it stopped, reads that the names already given stay; Basic has none. */
    @Test
    fun namesAlreadyGivenAreToldOf() {
        for (state in State.entries) for (phone in phones) {
            assertEquals("$state", phone.advanced && state in setOf(State.OFF, State.GONE), R.string.record_names_stay in RecordGuide.page(state, phone).words())
        }
    }

    /** The line for the computer names the copy that shows it, for each system, in the steps and nowhere before them. */
    @Test
    fun theLineNamesThisCopy() {
        for (advanced in listOf(true, false)) {
            val name = if (advanced) "$package0.advanced" else package0
            val lines = RecordGuide.page(State.NEVER, phone(advanced = advanced), Asked(steps = true)).filterIsInstance<GuideItem.Command>().map { it.line }
            assertEquals(
                listOf(".\\adb", "./adb").map { "$it shell pm grant $name android.permission.GET_APP_OPS_STATS" }, lines,
            )
            assertTrue(RecordGuide.page(State.NEVER, phone(advanced = advanced)).none { it is GuideItem.Command })
        }
    }

    /** Each maker's own switch on that maker's phones alone, with the word that the project has not tried it, and turned back at the end. */
    @Test
    fun aMakersSwitchIsNamedOnItsPhonesAlone() {
        val own = mapOf(
            "samsung" to R.string.record_samsung, "Xiaomi" to R.string.record_xiaomi, "OPPO" to R.string.record_oppo, "OnePlus" to R.string.record_oppo,
            "Meizu" to R.string.record_meizu,
        )
        for (maker in listOf("Google", "samsung", "SAMSUNG", "Xiaomi", "OPPO", "OnePlus", "Meizu", "HUAWEI", "")) {
            val steps = RecordGuide.page(State.NEVER, phone(maker = maker), Asked(steps = true)).words()
            assertEquals(maker, listOfNotNull(own[maker] ?: own[maker.lowercase()]), own.values.distinct().filter { it in steps })
            val undo = RecordGuide.page(State.GIVEN, phone(maker = maker)).words()
            assertEquals(maker, maker.lowercase() == "samsung", R.string.record_undo_2 in undo)
            assertEquals(maker, maker in setOf("Xiaomi", "OPPO", "OnePlus", "Meizu"), R.string.record_undo_2_maker in undo)
            assertEquals(maker, maker in setOf("Xiaomi", "OPPO", "OnePlus", "Meizu"), R.string.record_makers_note in steps || R.string.record_makers_untried in steps)
        }
    }

    /** In a work profile, a private space or for a second user nothing is offered. */
    @Test
    fun onlyThePhonesFirstUserIsOffered() {
        for (state in State.entries) {
            val page = RecordGuide.page(state, phone().copy(firstUser = false), Asked(steps = true))
            assertEquals(listOf(R.string.record_safety, R.string.record_what, R.string.record_other_space), page.words())
            assertEquals("$state", 3, page.size)
        }
    }

    private companion object {
        val STEPS = setOf(R.string.record_phone_1, R.string.record_phone_2, R.string.record_computer_1, R.string.record_computer_2, R.string.record_undo_1, R.string.record_undo_3, R.string.record_check)
    }
}
