package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When "Now" is on the screen (BH4). */
class LooksTest {
    private val looks = Looks()

    @Test
    fun aRowOfLooksIsOneShowing() {
        assertTrue("before the first", looks.left(0))
        assertTrue(looks.look(1_000))
        for (second in 2..60L) {
            assertFalse(looks.look(second * 1_000))
            assertFalse(looks.left(second * 1_000 + 900))
        }
        assertFalse("a slow second is no pause", looks.look(65_000))
        assertTrue(looks.left(70_001))
        assertTrue(looks.left(70_002))
        assertTrue(looks.look(70_100))
    }

    /** Also where nothing was due meanwhile, so that nobody had asked whether it left. */
    @Test
    fun aLookAfterAPauseIsTheScreenComeBack() {
        assertTrue(looks.look(1_000))
        assertTrue(looks.look(6_001))
        assertFalse(looks.look(7_000))
    }

    @Test
    fun afterTheScreenWentOffTheNextLookComesBackHoweverSoon() {
        assertTrue(looks.look(1_000))
        looks.gone()
        assertTrue(looks.left(1_100))
        assertTrue(looks.look(1_200))
        assertFalse(looks.look(2_200))
    }

    /** What [Outside] does with a look that comes back: the end is proven again some 35 seconds after it, not two minutes. */
    @Test
    fun aScreenComeBackHasItsEndProvenAnew() {
        val phone = MadeUpPhone()
        val moves = { phone.move(MadeUpPhone.VIDEO, 1_000, 100) }
        phone.start(MadeUpPhone.VIDEO_OUT)
        phone.ledger.shown(phone.now)
        phone.pass(100_000, moves)
        val back = phone.now
        phone.ledger.shown(back)
        phone.pass(36_000, moves)
        val told = phone.ledger.told().single()
        assertTrue("${told.to} is before $back", told.to!! >= back)
        assertEquals("then once a minute again", 2, phone.readings.let { before -> phone.pass(125_000, moves); phone.readings - before })
    }
}
