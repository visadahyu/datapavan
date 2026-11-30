package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.safety.ProfileValue

/** W9, part 3: Basic's own question and the audit's saved state under ADR 0047's profile. */
class FirstRunTest {
    /** The question comes first in Basic while the switch was never answered, never once it was, and never in Advanced. */
    @Test
    fun basicAsksOnlyWhileTheSwitchWasNeverAnswered() {
        assertTrue(AuditProcess.asks(advanced = false, value = ProfileValue.UNASKED))
        assertFalse(AuditProcess.asks(advanced = false, value = ProfileValue.ON))
        assertFalse(AuditProcess.asks(advanced = false, value = ProfileValue.OFF))
        assertFalse(AuditProcess.asks(advanced = true, value = ProfileValue.UNASKED))
    }

    /**
     * The saved state's session (the audit's major 4): the same within one memory, another after a clear, and another
     * in each process, which the next process's own number makes.
     */
    @Test
    fun aSessionIsThisProcesssMemoryAlone() {
        assertEquals(SessionMemory.session(3), SessionMemory.session(3))
        assertNotEquals(SessionMemory.session(3), SessionMemory.session(4))
        val (process, generation) = SessionMemory.session(7).split('-').let { it.dropLast(1).joinToString("-") to it.last() }
        assertEquals("7", generation)
        assertEquals(36, process.length)
    }
}
