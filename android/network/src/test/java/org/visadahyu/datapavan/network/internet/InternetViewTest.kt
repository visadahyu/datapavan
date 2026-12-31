package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.AppNames.Named
import org.visadahyu.datapavan.network.ui.InternetOffer
import org.visadahyu.datapavan.network.ui.asksFirst
import org.visadahyu.datapavan.network.ui.internetLimits
import org.visadahyu.datapavan.network.ui.internetOtherwise

/** What the screens say of an app's internet (ADR 0067, decision 5). */
class InternetViewTest {
    private fun named(uid: Int, vararg packages: String) = Named(uid, packages.first(), packages.toList(), null)

    private val view = InternetView(
        choices = mapOf("cut" to InternetChoice.NONE, "calm" to InternetChoice.NONE, "hour" to InternetChoice.NONE, "seen" to InternetChoice.NONE),
        allowed = mapOf("hour" to 9_000L),
        tries = mapOf(10_100 to 3L, 20_100 to 2L, 10_400 to 7L, InternetTries.UNNAMED to 5L),
        limited = listOf(named(10_100, "cut", "beside"), named(10_200, "calm"), named(10_300, "hour"), named(10_400, "seen")),
    )

    @Test
    fun a_limited_app_with_no_row_is_told_once_it_tried_or_has_its_hour() {
        assertEquals(listOf(10_100, 10_300), view.quiet(rows = setOf(10_400, null)).map { it.uid })
        assertEquals("one app alone", listOf(10_100), view.quiet(setOf(10_400), only = "beside").map { it.uid })
        assertEquals("no engine counts", listOf(10_300), view.copy(tries = null).quiet(emptySet()).map { it.uid })
    }

    @Test
    fun the_tries_of_an_app_are_those_of_its_sandbox_too_and_of_no_name_apart() {
        assertEquals(5L, view.of(10_100, listOf("cut")).tries)
        assertEquals(5L, view.unnamedTries)
        assertEquals(0L, view.copy(tries = null).unnamedTries)
        assertEquals("no app is chosen for by no name", InternetOffer.NONE, view.of(null, emptyList()).offer)
    }

    /** Where a choice is not as it reads: usage access taken away, and Android 10 no longer asked; and nothing is said of an app with none. */
    @Test
    fun a_choice_that_does_not_hold_says_so() {
        val kept = view.copy(choices = mapOf("cut" to InternetChoice.NONE, "kept" to InternetChoice(InternetChoice.Use.IN_USE)), usageAccess = true)
        fun said(view: InternetView, name: String) = internetOtherwise(view.of(10_100, listOf(name)))
        assertEquals(listOf(null, null, null), listOf("cut", "kept", "free").map { said(kept, it) })
        assertEquals(false, kept.waits)
        val blind = kept.copy(usageAccess = false)
        assertEquals(listOf(null, R.string.internet_no_access_waits, null), listOf("cut", "kept", "free").map { said(blind, it) })
        assertEquals(true, blind.waits)
        val past = blind.copy(holds = false)
        assertEquals(listOf(R.string.internet_past, R.string.internet_past, null), listOf("cut", "kept", "free").map { said(past, it) })
        val hour = blind.copy(allowed = mapOf("kept" to 9_000L))
        assertEquals("it has internet for this hour", null, said(hour, "kept"))
        val off = blind.copy(tries = null)
        assertEquals("the VPN is off", listOf(R.string.internet_off, R.string.internet_off, null), listOf("cut", "kept", "free").map { said(off, it) })
        // An app that was left out of the VPN and is taken back in for its choice: nothing stops it until then, its hour or not.
        val out = kept.copy(outside = setOf("cut", "free"))
        assertEquals("still outside", listOf(R.string.internet_not_yet, null, null), listOf("cut", "kept", "free").map { said(out, it) })
        assertEquals("by whichever package of its UID", R.string.internet_not_yet, internetOtherwise(out.of(10_100, listOf("beside", "cut"))))
        assertEquals("with the VPN off that is what is said", R.string.internet_off, said(out.copy(tries = null), "cut"))
    }

    /** ADR 0067, 1 (d): Google Play services lose their internet after a question alone, by whichever choice; giving it back asks nothing. */
    @Test
    fun a_question_stands_before_each_step_that_takes_play_services_internet() {
        val uses = InternetChoice.Use.entries
        val asked = uses.flatMap { now -> uses.filter { asksFirst(InternetOffer.PLAY_SERVICES, now, it) }.map { now to it } }
        assertEquals(listOf(InternetChoice.Use.ALWAYS to InternetChoice.Use.IN_USE, InternetChoice.Use.ALWAYS to InternetChoice.Use.NEVER, InternetChoice.Use.IN_USE to InternetChoice.Use.NEVER), asked)
        assertEquals("both kinds of network", InternetChoice.Use.NEVER, InternetChoice(offWifi = true, offMobile = true).plain().use)
        assertEquals(false, InternetOffer.entries.filter { it != InternetOffer.PLAY_SERVICES }.any { asksFirst(it, InternetChoice.Use.ALWAYS, InternetChoice.Use.NEVER) })
    }

    /** What a choice does not stop is said where it is so, and only there. */
    @Test
    fun what_a_choice_does_not_stop_is_said_by_the_phone_and_the_settings() {
        val always = listOf(R.string.internet_limit_vpn, R.string.internet_limit_others, R.string.internet_limit_carried, R.string.internet_limit_unnamed, R.string.internet_limit_copies)
        fun said(view: InternetView, choice: InternetChoice, behind: Boolean = false) = internetLimits(view.copy(choices = mapOf("a" to choice)).of(10_100, listOf("a")), behind)
        assertEquals(always, said(view, InternetChoice.NONE, behind = true))
        val together = said(view.copy(namesTogether = true), InternetChoice.NONE)
        assertEquals("what surely goes out before what may", listOf(always[0], R.string.internet_limit_names) + always.drop(1), together)
        val let = said(view.copy(unnamedLet = true), InternetChoice.NONE)
        assertEquals(always.map { if (it == R.string.internet_limit_unnamed) R.string.internet_limit_unnamed_let else it }, let)
        val offWifi = InternetChoice(offWifi = true)
        assertEquals(always, said(view, offWifi))
        assertEquals(always.toSet() + R.string.internet_limit_network, said(view, offWifi, behind = true).toSet())
    }

    @Test
    fun a_shared_uid_has_its_hour_only_while_each_limited_package_has() {
        val two = InternetView(choices = mapOf("a" to InternetChoice.NONE, "b" to InternetChoice.NONE), allowed = mapOf("a" to 5L))
        assertEquals(null, two.of(10_100, listOf("a", "b", "free")).allowedUntil)
        assertEquals(4L, two.copy(allowed = mapOf("a" to 5L, "b" to 4L)).of(10_100, listOf("a", "b", "free")).allowedUntil)
    }
}
