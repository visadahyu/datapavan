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
        val longs = mutableMapOf<String, Long>()
        override fun long(key: String) = longs[key] ?: 0L
        override fun putLong(key: String, value: Long) { longs[key] = value }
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

    private fun app(name: String, uid: Int, since: Long = 1) = NewApps.Installed("org.example.$name", uid, since)
    private fun found(vararg new: NewApps.Installed, there: List<NewApps.Installed> = emptyList()) = NewApps.Found(new.toList(), (there + new).associate { it.name to it.since })

    /** ADR 0070: a new app has the setting as a choice of its own, stands among the new ones until it was looked at, and one that was opened with the VPN off is only told of. */
    @Test
    fun a_new_app_gets_the_choice_for_new_ones_and_stands_there_until_it_is_looked_at() {
        settings.forNew = Use.IN_USE
        settings.welcome(found(app("new", 10_300), app("used", 10_301), there = listOf(app("old", 10_100))), opened = setOf("org.example.used"))
        assertEquals(mapOf("org.example.new" to InternetChoice(Use.IN_USE)), settings.choices())
        assertEquals(mapOf("org.example.new" to NewApps.Why.LIMITED, "org.example.used" to NewApps.Why.OPENED), settings.newcomers())
        assertEquals(mapOf("org.example.old" to 1L, "org.example.new" to 1L, "org.example.used" to 1L), settings.there())
        settings.looked(listOf("org.example.used"))
        assertEquals(setOf("org.example.new"), settings.newcomers().keys)
        settings.choose(listOf("org.example.new"), InternetChoice.ALLOWED)
        assertEquals("a choice of the user's own is a look at it", emptySet<String>(), settings.newcomers().keys)
    }

    /** "Allow internet for all" is for those that the setting limited: not for an app that the user limited themself, and it does not turn the setting off. */
    @Test
    fun internet_for_all_new_ones_takes_no_choice_of_the_users_own() {
        settings.choose(listOf("org.example.mine"), InternetChoice.NONE)
        settings.forNew = Use.NEVER
        settings.welcome(found(app("a", 10_300), app("b", 10_301)), opened = emptySet())
        settings.allowNew()
        assertEquals(mapOf("org.example.mine" to InternetChoice.NONE), settings.choices())
        assertEquals(emptyMap<String, NewApps.Why>(), settings.newcomers())
        assertEquals(Use.NEVER, settings.forNew)
    }

    /** What has no name is refused from the moment the setting is on, so the user's word that it goes through stays while the setting does, with no app limited yet; turned off, the names of the apps go. */
    @Test
    fun the_setting_limits_from_the_moment_it_is_on() {
        assertEquals(false, settings.limits)
        settings.forNew = Use.NEVER
        settings.unnamedLet = true
        assertEquals(true, settings.limits)
        settings.choose(listOf("org.example.a"), InternetChoice.ALLOWED)
        assertEquals(true, settings.unnamedLet)
        settings.welcome(found(there = listOf(app("old", 10_100))), opened = emptySet())
        settings.forNew = Use.ALWAYS
        assertEquals(listOf(false, false, null), listOf(settings.limits, settings.unnamedLet, settings.there()))
        assertEquals(emptySet<String>(), memory.strings[InternetSettings.THERE].orEmpty())
    }

    /** An app that is gone is no newcomer any more; its choice stays for the day it is installed again. */
    @Test
    fun an_app_that_was_removed_is_no_newcomer() {
        settings.forNew = Use.NEVER
        settings.welcome(found(app("a", 10_300)), opened = emptySet())
        settings.welcome(found(there = listOf(app("old", 10_100))), opened = emptySet())
        assertEquals(emptyMap<String, NewApps.Why>(), settings.newcomers())
        assertEquals(setOf("org.example.a"), settings.choices().keys)
    }

    /** ADR 0070, decision 9: under the profile the list is in memory alone, and goes there from the disk as the profile is turned on; and back. */
    @Test
    fun under_the_profile_the_list_of_apps_is_never_on_the_disk() {
        var profile = false
        val kept = InternetSettings(memory, self = "org.example.self") { profile }
        kept.forNew = Use.NEVER
        kept.welcome(found(there = listOf(app("old", 10_100))), opened = emptySet())
        assertEquals(1, memory.strings[InternetSettings.THERE].orEmpty().size)
        profile = true
        kept.moveThere()
        assertEquals(0, memory.strings[InternetSettings.THERE].orEmpty().size)
        kept.welcome(found(app("b", 10_300), app("c", 10_301), there = listOf(app("old", 10_100))), opened = setOf("org.example.c"))
        assertEquals(setOf("org.example.old", "org.example.b", "org.example.c"), kept.there()?.keys)
        assertEquals(mapOf("org.example.b" to NewApps.Why.LIMITED, "org.example.c" to NewApps.Why.OPENED), kept.newcomers())
        assertEquals("nor which of them was opened", listOf(0, 0), listOf(InternetSettings.THERE, InternetSettings.NEWCOMERS).map { memory.strings[it].orEmpty().size })
        profile = false
        kept.moveThere()
        assertEquals(listOf(3, 2), listOf(InternetSettings.THERE, InternetSettings.NEWCOMERS).map { memory.strings[it].orEmpty().size })
        InternetSettings.forgetThere()
    }

    /** A wipe while the tunnel runs: the setting goes on in the copy, the list does not, and once it is taken anew the next app that is installed is new, as before the wipe. */
    @Test
    fun after_a_wipe_the_next_app_is_new_once_the_list_was_taken_anew() {
        val copy = InternetSettings(memory, self = "org.example.self") { true }
        copy.forNew = Use.NEVER
        InternetSettings.forgetThere()
        assertEquals(null, copy.there())
        val old = app("old", 10_100)
        copy.welcome(NewApps.find(copy.there(), listOf(old)), opened = emptySet())
        copy.welcome(NewApps.find(copy.there(), listOf(old, app("new", 10_300))), opened = emptySet())
        assertEquals(mapOf("org.example.new" to InternetChoice.NONE), copy.choices())
        InternetSettings.forgetThere()
    }

    /** An hour that an app was allowed before it was removed is not that of another installation of its name. */
    @Test
    fun an_hour_from_before_does_not_hold_for_a_new_installation() {
        settings.forNew = Use.NEVER
        settings.allow(listOf("org.example.a"), 1_000)
        settings.welcome(found(app("a", 10_300)), opened = emptySet())
        assertEquals(emptyMap<String, Long>(), settings.allowed(1_000))
    }
}
