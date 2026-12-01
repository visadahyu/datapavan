package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** W9, the threat model's fixes (m3; its audit's m-h): a release build's service dump says only whether the tunnel runs. */
class ServiceDumpTest {
    @Test
    fun aReleaseBuildPrintsOnlyWhetherTheTunnelRuns() {
        assertEquals(listOf("running true"), ServiceDump.releaseLines(debuggable = false, running = true))
        assertEquals(listOf("running false"), ServiceDump.releaseLines(debuggable = false, running = false))
    }

    @Test
    fun aDebugBuildPrintsItsOwn() {
        assertNull(ServiceDump.releaseLines(debuggable = true, running = true))
    }
}
