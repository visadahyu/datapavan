package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.internet.InternetChoice.Use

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
            left = mapOf(10_100 to 5_000L, 10_200 to 99 * InternetHandover.HOUR_MS, 10_300 to -4L), named = true,
        )
        assertEquals("unnamed 1\ncut 10100 3 5000\ncut 10200 2 3600000\ncut 10300 4 0\ncut 10500 5 0", text)
    }

    @Test
    fun what_has_no_name_is_refused_only_while_an_app_is_cut_and_android_is_asked() {
        assertEquals("unnamed 0", InternetHandover.text(emptyMap(), emptyMap(), named = true))
        assertEquals("unnamed 0", InternetHandover.text(mapOf(10_100 to InternetChoice.ALLOWED), emptyMap(), named = true))
        assertEquals("unnamed 0\ncut 10100 3 0", InternetHandover.text(mapOf(10_100 to InternetChoice.NONE), emptyMap(), named = false))
    }
}
