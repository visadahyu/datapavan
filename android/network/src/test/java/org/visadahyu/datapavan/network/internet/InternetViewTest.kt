package org.visadahyu.datapavan.network.internet

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.activity.AppNames.Named
import org.visadahyu.datapavan.network.ui.InternetOffer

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

    @Test
    fun a_shared_uid_has_its_hour_only_while_each_limited_package_has() {
        val two = InternetView(choices = mapOf("a" to InternetChoice.NONE, "b" to InternetChoice.NONE), allowed = mapOf("a" to 5L))
        assertEquals(null, two.of(10_100, listOf("a", "b", "free")).allowedUntil)
        assertEquals(4L, two.copy(allowed = mapOf("a" to 5L, "b" to 4L)).of(10_100, listOf("a", "b", "free")).allowedUntil)
    }
}
