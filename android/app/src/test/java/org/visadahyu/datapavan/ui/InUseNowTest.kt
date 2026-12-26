package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R

/** What Basic says is in use while it is open (ADR 0060, decision 4): never by which app, and never that nothing is. */
class InUseNowTest {
    @Test
    fun whatIsInUseIsSaidAndItsLackIsNot() {
        assertTrue("nothing in use is no sentence", InUse().words.isEmpty())
        assertEquals(listOf(R.string.now_microphone, R.string.now_not_by_whom), InUse(microphone = true).words)
        val two = InUse().camera("0", inUse = true).camera("1", inUse = true)
        assertEquals(listOf(R.string.now_camera, R.string.now_not_by_whom), two.words)
        assertEquals("one of two is closed", listOf(R.string.now_camera, R.string.now_not_by_whom), two.camera("0", inUse = false).words)
        assertTrue(two.camera("0", inUse = false).camera("1", inUse = false).words.isEmpty())
        assertTrue("one that was never in use is told available first", InUse().camera("0", inUse = false).words.isEmpty())
        assertEquals(listOf(R.string.now_microphone, R.string.now_camera, R.string.now_not_by_whom), two.copy(microphone = true).words)
    }
}
