package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.internet.InternetChoice.Use

/** The store of the choices (ADR 0067, decisions 5 and 7). */
class InternetSettingsTest {
    private val hour = InternetHandover.HOUR_MS

    private class Memory : BlockingSettings.Store {
        val strings = mutableMapOf<String, Set<String>>()
        val booleans = mutableMapOf<String, Boolean>()
        override fun boolean(key: String) = booleans[key] == true
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
        override fun long(key: String) = 0L
        override fun putLong(key: String, value: Long) = Unit
        override fun strings(key: String) = strings[key].orEmpty()
        override fun putStrings(key: String, value: Set<String>) { strings[key] = value }
        override fun clear() {
            strings.clear()
            booleans.clear()
        }
    }

    private val memory = Memory()
    private val settings = InternetSettings(memory, self = "org.example.self")

    @Test
    fun a_choice_is_kept_for_every_package_of_the_uid_and_a_new_one_takes_its_place() {
        settings.choose(listOf("org.example.a", "org.example.b"), InternetChoice.NONE)
        settings.choose(listOf("org.example.c"), InternetChoice(Use.IN_USE))
        assertEquals(mapOf("org.example.a" to InternetChoice.NONE, "org.example.b" to InternetChoice.NONE, "org.example.c" to InternetChoice(Use.IN_USE)), settings.choices())
        settings.choose(listOf("org.example.a", "org.example.b"), InternetChoice(offMobile = true))
        assertEquals(InternetChoice(offMobile = true), settings.choices()["org.example.b"])
        settings.choose(listOf("org.example.a", "org.example.b"), InternetChoice.ALLOWED)
        assertEquals(setOf("org.example.c"), settings.choices().keys)
    }

    @Test
    fun a_package_whose_name_begins_as_another_s_keeps_its_own_choice() {
        settings.choose(listOf("org.example.a"), InternetChoice.NONE)
        settings.choose(listOf("org.example.ab"), InternetChoice.NONE)
        settings.choose(listOf("org.example.a"), InternetChoice.ALLOWED)
        assertEquals(setOf("org.example.ab"), settings.choices().keys)
    }

    @Test
    fun the_network_part_itself_never_has_a_choice() {
        settings.choose(listOf("org.example.self"), InternetChoice.NONE)
        settings.allow(listOf("org.example.self"), 1_000)
        assertEquals(emptyMap<String, InternetChoice>(), settings.choices())
        memory.strings["internet"] = setOf(InternetChoices.line("org.example.self", InternetChoice.NONE))
        assertEquals(emptyMap<String, InternetChoice>(), settings.choices())
        assertEquals(emptyMap<String, Long>(), settings.allowed(1_000))
    }

    @Test
    fun an_hour_ends_by_itself_by_a_tap_and_by_a_new_choice() {
        settings.choose(listOf("org.example.a", "org.example.b"), InternetChoice.NONE)
        settings.allow(listOf("org.example.a", "org.example.b"), now = 1_000)
        assertEquals(1_000 + hour, settings.allowed(2_000)["org.example.a"])
        assertEquals(emptyMap<String, Long>(), settings.allowed(1_000 + hour))
        settings.allow(listOf("org.example.a", "org.example.b"), now = 1_000)
        settings.again(listOf("org.example.a"))
        assertEquals(setOf("org.example.b"), settings.allowed(2_000).keys)
        settings.choose(listOf("org.example.b"), InternetChoice(Use.IN_USE))
        assertEquals(emptyMap<String, Long>(), settings.allowed(2_000))
    }

    @Test
    fun a_clock_set_back_does_not_stretch_the_hour() {
        settings.allow(listOf("org.example.a"), now = 100 * hour)
        assertEquals(2 * hour, settings.allowed(hour)["org.example.a"])
        assertEquals("the end is kept as it was brought back", emptyMap<String, Long>(), settings.allowed(2 * hour))
    }

    @Test
    fun a_line_that_is_no_choice_is_told() {
        memory.strings["internet"] = setOf("org.example.a\tno", InternetChoices.line("org.example.b", InternetChoice.NONE))
        assertEquals(1, settings.unread())
        assertEquals(setOf("org.example.b"), settings.choices().keys)
    }

    @Test
    fun what_has_no_name_is_let_through_only_once_the_user_says_so() {
        assertEquals(false, settings.unnamedLet)
        settings.unnamedLet = true
        settings.choose(listOf("org.example.a"), InternetChoice.NONE)
        settings.choose(listOf("org.example.b"), InternetChoice.NONE)
        assertEquals(true, settings.unnamedLet)
        settings.choose(listOf("org.example.a"), InternetChoice.ALLOWED)
        assertEquals("one is limited still", true, settings.unnamedLet)
        settings.choose(listOf("org.example.b"), InternetChoice.ALLOWED)
        assertEquals("not for the next app that is limited", false, settings.unnamedLet)
    }
}
