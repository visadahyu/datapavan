package org.visadahyu.datapavan.network.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** By how much the page scrolls for the field that the user types in ([HeldPlace]); scripts/verify-fields.sh asks it of the screen itself. */
class HeldPlaceTest {
    /** What the page is to scroll by with the field at [now] on a page scrolled to 3700 of 14000, the keyboard showing, unless said otherwise. */
    private fun HeldPlace.at(now: Float, shows: Boolean = true, typing: Boolean = true, scrolled: Int = 3700, end: Int = 14000) =
        scrollFor(now, shows, typing, scrolled, end)

    private fun typedIn() = HeldPlace().apply {
        focused = true
        at(4500f)
    }

    @Test
    fun `what grows above the field scrolls the page by as much, also where it pushed the field out of view`() {
        assertEquals(180f, typedIn().at(4680f))
        assertEquals(900f, typedIn().at(5400f, shows = false))
    }

    @Test
    fun `what shrinks above it scrolls the page back`() = assertEquals(-180f, typedIn().at(4320f))

    @Test
    fun `what Compose took back of a page too short for its scroll is not taken back twice`() {
        val held = HeldPlace().apply { focused = true }
        held.at(9800f, scrolled = 8500, end = 8500)
        assertEquals(0f, held.at(9500f, scrolled = 8200, end = 8200))
        held.at(9500f, scrolled = 8100, end = 8200)
        assertEquals(-100f, held.at(9200f, scrolled = 7900, end = 7900))
    }

    @Test
    fun `two changes, one before the page has scrolled by the other, are both made good`() {
        val held = typedIn()
        assertEquals(900f, held.at(5400f, shows = false))
        assertEquals(180f, held.at(5580f, shows = false))
    }

    @Test
    fun `the user's own scrolling leaves the field at its place on the page, and nothing scrolls`() {
        val held = typedIn()
        assertEquals(0f, held.at(4500f, scrolled = 3900))
        assertEquals(0f, held.at(4500f, shows = false, scrolled = 6000))
    }

    @Test
    fun `a field that the user scrolled off the screen is not held, and is held again once it is back`() {
        val held = typedIn()
        held.at(4500f, shows = false)
        assertEquals(0f, held.at(4680f, shows = false))
        held.at(4680f)
        assertEquals(20f, held.at(4700f))
    }

    @Test
    fun `a field without the focus, or with the keyboard away, is not held, and its place is known by the time it is typed in`() {
        val held = HeldPlace()
        assertEquals(0f, held.at(4500f))
        assertEquals(0f, held.at(4680f))
        held.focused = true
        assertEquals(0f, held.at(4700f, typing = false))
        assertEquals(20f, held.at(4720f))
    }

    @Test
    fun `the first place it is drawn at scrolls nothing`() {
        val held = HeldPlace().apply { focused = true }
        assertEquals(0f, held.at(4500f))
    }
}
