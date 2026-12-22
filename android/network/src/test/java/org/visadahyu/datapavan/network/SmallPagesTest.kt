package org.visadahyu.datapavan.network

import android.system.ErrnoException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The network process asks the kernel for small pages (SmallPages), and lives on where the kernel refuses. */
class SmallPagesTest {
    @Test
    fun asksTheKernelToGiveNoHugePages() {
        // <linux/prctl.h>: PR_SET_THP_DISABLE is 41, and 1 turns huge pages off; 0 would turn them on again.
        val asked = mutableListOf<Pair<Int, Long>>()
        assertTrue(SmallPages.ask { option, value -> asked.add(option to value); 0 })
        assertEquals(listOf(41 to 1L), asked)
    }

    @Test
    fun aRefusalEndsNothing() {
        assertFalse(SmallPages.ask { _, _ -> throw ErrnoException("prctl", 22) })
        assertFalse(SmallPages.held { _, _ -> throw ErrnoException("prctl", 22) })
    }

    @Test
    fun heldIsWhatTheKernelSays() {
        val asked = mutableListOf<Int>()
        assertTrue(SmallPages.held { option, _ -> asked.add(option); 1 })
        assertFalse(SmallPages.held { _, _ -> 0 })
        assertEquals(listOf(42), asked)
    }
}
