package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.internet.InternetChoice.Use
import org.visadahyu.datapavan.network.internet.NewApps.Installed
import org.visadahyu.datapavan.network.internet.NewApps.Who

/** Which app is new, and what it starts with (ADR 0070, decisions 3 and 4). */
class NewAppsTest {
    private val there = mapOf("old" to 5L, "shared.a" to 5L)

    private fun new(vararg installed: Installed, kept: Map<String, Long>? = there) = NewApps.find(kept, installed.toList()).new.map { it.name }

    @Test
    fun an_app_is_new_by_its_name_or_by_another_time_of_its_first_installation() {
        val old = Installed("old", 10_100, 5)
        assertEquals("an update keeps the time", emptyList<String>(), new(old))
        assertEquals(listOf("new"), new(old, Installed("new", 10_200, 9)))
        assertEquals("removed and installed again, by whomever", listOf("old"), new(Installed("old", 10_300, 9)))
        assertEquals("a clock set back meanwhile", listOf("old"), new(Installed("old", 10_300, 2)))
    }

    @Test
    fun nothing_is_new_where_no_list_was_kept_yet() {
        val all = listOf(Installed("a", 10_100, 5), Installed("b", 10_200, 6))
        assertEquals(NewApps.Found(emptyList(), mapOf("a" to 5L, "b" to 6L)), NewApps.find(null, all))
        assertEquals("an empty store is one with no list", null, NewApps.read(emptySet()))
    }

    @Test
    fun some_are_never_new() {
        assertEquals("Android's own part", emptyList<String>(), new(Installed("part", 1_001, 9), Installed("part.of.another.user", 1_001_001, 9)))
        assertEquals("beside an older app of its UID", emptyList<String>(), new(Installed("shared.a", 10_400, 5), Installed("shared.b", 10_400, 9)))
        assertEquals("both of a UID are new", listOf("x", "y"), new(Installed("x", 10_500, 9), Installed("y", 10_500, 9)))
        assertEquals("what came with the phone, or with an update of Android", listOf("new"), new(Installed("part", 10_600, 9, phone = true), Installed("new", 10_700, 9)))
    }

    /** An app that is archived, or was removed with its data kept, has no permissions in Android's word of it: it is kept by its name, and comes back as the app it was, whatever its time says then. */
    @Test
    fun an_app_that_was_away_is_not_new_when_it_comes_back() {
        val away = NewApps.find(there, listOf(Installed("old", 10_100, 5, here = false), Installed("never.seen", 10_200, 7, here = false)))
        assertEquals(NewApps.Found(emptyList(), mapOf("old" to NewApps.AWAY, "never.seen" to NewApps.AWAY)), away)
        assertEquals(emptyList<String>(), new(Installed("old", 10_100, 5), Installed("never.seen", 10_200, 9), kept = away.keep))
    }

    /** Android writing its records anew, as an update of the system may, makes no app new; a few that were installed again are. */
    @Test
    fun apps_that_all_have_another_time_at_once_are_not_new() {
        val many = (1..30).associate { "app$it" to 5L }
        fun again(count: Int) = (1..30).map { Installed("app$it", 10_100 + it, if (it <= count) 9 else 5) }.toTypedArray()
        assertEquals(10, new(*again(10), kept = many).size)
        assertEquals(0, new(*again(11), kept = many).size)
        assertEquals("on a phone of few apps", 5, new(*again(5).take(6).toTypedArray(), kept = many.filterKeys { it in setOf("app1", "app2", "app3", "app4", "app5", "app6") }).size)
    }

    /** What is kept is every app there is, the new and the excepted too, and none that is gone. */
    @Test
    fun the_list_is_kept_whole() {
        val found = NewApps.find(there, listOf(Installed("old", 10_100, 5), Installed("tool", 10_600, 9)))
        assertEquals(mapOf("old" to 5L, "tool" to 9L), found.keep)
        assertEquals(found.keep, NewApps.read(found.keep.entries.mapTo(HashSet(), NewApps::line)))
        assertEquals("a line that is none", mapOf("a" to 1L), NewApps.read(setOf("a\t1", "b", "c\tx", "\t3")))
    }

    @Test
    fun a_choice_from_before_holds_where_it_is_as_strict() {
        assertEquals(InternetChoice(Use.IN_USE), NewApps.start(Use.IN_USE, null))
        assertEquals(InternetChoice.NONE, NewApps.start(Use.IN_USE, InternetChoice.NONE))
        val shown = InternetChoice(Use.IN_USE, whileShown = true)
        assertEquals("the user's own, whole", shown, NewApps.start(Use.IN_USE, shown))
        assertEquals("the setting is stricter", InternetChoice.NONE, NewApps.start(Use.NEVER, shown))
        assertEquals("and the kind of network stays", InternetChoice(Use.IN_USE, offMobile = true), NewApps.start(Use.IN_USE, InternetChoice(offMobile = true)))
    }

    /** Decision 4: the engine is told of nobody who came since, nor of a new app before its first try, which is told once. */
    @Test
    fun a_new_app_is_not_known_until_it_tried() {
        val reading = NewApps.Reading(setOf(1_000, 10_100, 10_300), waiting = setOf(10_300))
        assertArrayEquals(intArrayOf(1_000, 10_100), reading.known().sortedArray())
        assertEquals(listOf(Who.FIRST_TRY, Who.KNOWN, Who.KNOWN), listOf(10_300, 10_300, 10_100).map(reading::who))
        assertArrayEquals(intArrayOf(1_000, 10_100, 10_300), reading.known().sortedArray())
    }

    /** An app that came since is refused until the apps are read again; a part of Android itself, which no package has, never is: its location service (UID 1021), the media server, root. */
    @Test
    fun a_part_of_android_is_not_taken_for_an_app_that_came_since() {
        val reading = NewApps.Reading(setOf(10_100), waiting = emptySet())
        assertEquals(listOf(Who.CAME_SINCE, Who.CAME_SINCE), listOf(10_400, 1_010_100).map(reading::who))
        assertEquals(List(5) { Who.KNOWN }, listOf(0, 1_000, 1_013, 1_021, 1_001_021).map(reading::who))
    }

    /** Decision 6: the notice comes for one more new app that tried, and for no change of network. */
    @Test
    fun the_notice_comes_once_for_each_new_app_that_tried() {
        assertEquals(NewApps.Notice.SHOW, NewApps.notice(0, 1))
        assertEquals("swiped away, and the network changed", NewApps.Notice.LEAVE, NewApps.notice(1, 1))
        assertEquals(NewApps.Notice.SHOW, NewApps.notice(1, 2))
        assertEquals(NewApps.Notice.LOWER, NewApps.notice(2, 1))
        assertEquals(NewApps.Notice.TAKE_AWAY, NewApps.notice(1, 0))
        assertEquals(NewApps.Notice.LEAVE, NewApps.notice(0, 0))
    }

    /** Decision 5: with the setting on and nobody limited yet, what has no name is refused already, unless the user lets it through or Android 10 is no longer asked. */
    @Test
    fun what_has_no_name_is_refused_from_the_setting_on() {
        fun text(phone: InternetHandover.Phone, choices: Map<Int, InternetChoice> = emptyMap()) = InternetHandover.text(choices, emptyMap(), phone).lines()
        val phone = InternetHandover.Phone(new = true)
        assertEquals(listOf("unnamed 1", "paced 0", "network 0 0", "cut 9999 3 0"), text(phone))
        assertEquals("unnamed 0", text(phone.copy(unnamedLet = true)).first())
        assertEquals(listOf("unnamed 0", "paced 0", "network 0 0"), text(phone.copy(named = false)))
        assertEquals("beside one that is limited on another kind of network", listOf("cut 9999 3 0", "cut 10300 2 0"), text(phone, mapOf(10_300 to InternetChoice(offMobile = true))).drop(3))
        assertEquals("off", listOf("unnamed 0", "paced 0", "network 0 0"), text(InternetHandover.Phone()))
    }
}
