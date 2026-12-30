package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.internet.InternetChoice.Use
import org.visadahyu.datapavan.network.internet.InternetHandover.Phone

/** The choice of an app's internet (ADR 0067, decisions 1 and 7): kept by package, read back whole, the strictest for a UID. */
class InternetChoicesTest {
    private val onlyInUse = InternetChoice(Use.IN_USE)

    @Test
    fun every_choice_comes_back_as_it_was_kept() {
        for (use in Use.entries) for (wifi in listOf(false, true)) for (mobile in listOf(false, true)) for (shown in listOf(false, true)) {
            val choice = InternetChoice(use, wifi, mobile, shown)
            val read = InternetChoices.read(setOf(InternetChoices.line("org.example.app", choice)))
            assertEquals("$choice", if (choice.plain().cuts) mapOf("org.example.app" to choice.plain()) else emptyMap<String, InternetChoice>(), read)
        }
    }

    @Test
    fun kept_off_both_kinds_of_network_is_no_internet() {
        assertEquals(InternetChoice.NONE, InternetChoice(offWifi = true, offMobile = true).plain())
        assertEquals(InternetChoice.NONE, InternetChoice(Use.IN_USE, offWifi = true, offMobile = true, whileShown = true).plain())
    }

    @Test
    fun a_line_that_is_no_choice_is_counted_and_never_read_as_one() {
        val broken = setOf("org.example.app", "org.example.app\tnever", "org.example.app\tsometimes\t", "\tnever\t", "org.example.app\tnever\tx", "a\tnever\t\tb")
        assertEquals(emptyMap<String, InternetChoice>(), InternetChoices.read(broken))
        assertEquals(broken.size, InternetChoices.unread(broken))
        assertEquals(0, InternetChoices.unread(setOf(InternetChoices.line("org.example.app", InternetChoice.NONE))))
    }

    @Test
    fun a_shared_uid_takes_the_strictest_of_its_packages() {
        assertEquals(InternetChoice.ALLOWED, InternetChoices.together(emptyList()))
        assertEquals(InternetChoice.NONE, InternetChoices.together(listOf(InternetChoice.ALLOWED, InternetChoice.NONE)))
        assertEquals(InternetChoice(Use.IN_USE, offMobile = true), InternetChoices.together(listOf(onlyInUse, InternetChoice(offMobile = true))))
        assertEquals(InternetChoice.NONE, InternetChoices.together(listOf(InternetChoice(offWifi = true), InternetChoice(offMobile = true))))
    }

    @Test
    fun a_notification_lets_a_shared_uid_through_only_where_each_that_is_kept_to_its_use_says_so() {
        val shown = onlyInUse.copy(whileShown = true)
        assertTrue(InternetChoices.together(listOf(shown, InternetChoice.ALLOWED)).whileShown)
        assertTrue(InternetChoices.together(listOf(InternetChoice.ALLOWED, shown)).whileShown)
        assertFalse(InternetChoices.together(listOf(shown, onlyInUse)).whileShown)
        assertFalse(InternetChoices.together(listOf(onlyInUse, shown)).whileShown)
    }

    @Test
    fun the_engine_is_handed_each_cut_uid_with_what_it_is_kept_off() {
        val text = InternetHandover.text(
            mapOf(10_200 to InternetChoice(offMobile = true), 10_100 to InternetChoice.NONE, 10_300 to onlyInUse, 10_400 to InternetChoice.ALLOWED, 10_500 to InternetChoice(Use.IN_USE, offWifi = true)),
            left = mapOf(10_100 to 5_000L, 10_200 to 99 * InternetHandover.HOUR_MS, 10_300 to -4L), Phone(paced = true, kind = 3, handle = 77),
        )
        assertEquals("unnamed 1\npaced 1\nnetwork 3 77\ncut 10100 3 5000\ncut 10200 2 3600000\ncut 10300 4 0\ncut 10500 5 0", text)
    }

    @Test
    fun what_has_no_name_is_refused_only_while_an_app_is_cut_and_android_is_asked() {
        assertEquals("unnamed 0\npaced 0\nnetwork 0 0", InternetHandover.text(emptyMap(), emptyMap(), Phone()))
        assertEquals("unnamed 0\npaced 0\nnetwork 0 0", InternetHandover.text(mapOf(10_100 to InternetChoice.ALLOWED), emptyMap(), Phone()))
        assertEquals("unnamed 0\npaced 0\nnetwork 1 5\ncut 10100 3 0", InternetHandover.text(mapOf(10_100 to InternetChoice.NONE), emptyMap(), Phone(named = false, kind = 1, handle = 5)))
        assertEquals("let through by the user", "unnamed 0\npaced 0\nnetwork 0 0\ncut 10100 3 0", InternetHandover.text(mapOf(10_100 to InternetChoice.NONE), emptyMap(), Phone(unnamedLet = true)))
    }

    @Test
    fun a_choice_follows_its_package_to_the_uid_it_has_now() {
        val choices = mapOf("a" to InternetChoice.NONE, "b" to InternetChoice(offMobile = true), "gone" to InternetChoice.NONE)
        val uids = mapOf("a" to 10_100, "b" to 10_200, "b2" to 10_200)
        val packages = { uid: Int -> uids.filterValues { it == uid }.keys.toList() }
        fun text(allowed: Map<String, Long>) = InternetByUid.text(choices, allowed, now = 1_000, Phone(), uids::get, packages).lines().filter { it.startsWith("cut") }.joinToString("\n")
        assertEquals("cut 10100 3 0\ncut 10200 2 0", text(emptyMap()))
        assertEquals("cut 10100 3 0\ncut 10200 2 500", text(mapOf("b" to 1_500)))
        assertEquals("a UID whose packages Android does not tell keeps its choice", "unnamed 1\npaced 0\nnetwork 0 0\ncut 10100 3 0\ncut 10200 2 0",
            InternetByUid.text(choices, emptyMap(), 1_000, Phone(), uids::get) { emptyList() })
    }

    /** ADR 0067, 2 (b): installed again since the choices were read, an app is not named to the engine as known: it would be so with no cut. */
    @Test
    fun an_app_that_is_cut_is_known_by_the_uid_it_was_cut_under_alone() {
        val installed = intArrayOf(10_100, 10_201, 10_300)
        fun known(choices: Set<String>, handed: Set<Int>) = InternetByUid.known(installed, choices, handed, mapOf("a" to 10_100, "b" to 10_201)::get).toList()
        assertEquals("b has a new UID", listOf(10_100, 10_300), known(setOf("a", "b", "gone"), setOf(10_100, 10_200)))
        assertEquals("handed since", installed.toList(), known(setOf("a", "b"), setOf(10_100, 10_201)))
        assertEquals("nothing handed yet", listOf(10_300), known(setOf("a", "b"), emptySet()))
        assertEquals("no choice", installed.toList(), known(emptySet(), emptySet()))
    }

    @Test
    fun an_hour_for_one_package_of_a_uid_does_not_free_another() {
        val choices = mapOf("a" to InternetChoice.NONE, "a2" to InternetChoice.NONE)
        val text = InternetByUid.text(choices, mapOf("a" to 9_000), now = 1_000, Phone(), { 10_100 }) { listOf("a", "a2") }
        assertEquals("cut 10100 3 0", text.lines().last())
    }

    @Test
    fun a_notification_counts_as_use_for_the_uids_whose_choices_say_so() {
        val choices = mapOf(
            "music" to InternetChoice(Use.IN_USE, whileShown = true), "mail" to onlyInUse, "none" to InternetChoice(Use.NEVER, whileShown = true),
            "one" to InternetChoice(Use.IN_USE, whileShown = true), "other" to onlyInUse, "gone" to InternetChoice(Use.IN_USE, whileShown = true),
        )
        val uids = mapOf("music" to 10_100, "mail" to 10_200, "none" to 10_300, "one" to 10_400, "other" to 10_400)
        val packages = { uid: Int -> uids.filterValues { it == uid }.keys.toList() }
        assertEquals(setOf(10_100), InternetByUid.shown(choices, uids::get, packages))
        assertEquals("a UID whose packages Android does not tell", setOf(10_100), InternetByUid.shown(choices, uids::get) { emptyList() })
    }

    @Test
    fun the_tries_are_read_by_uid_and_what_is_no_line_is_skipped() {
        assertEquals(mapOf(10_100 to 5L, -1 to 2L), InternetTries.parse("10100\t2\t3\n4294967295\t0\t2\n\n10200\t1\nx\t1\t1\n10300\t1\t1\t1"))
        assertEquals(emptyMap<Int, Long>(), InternetTries.parse(""))
    }
}
