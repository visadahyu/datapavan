package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The guard around getNetworkCapabilities (NetworkCapabilitiesRead.kt): Android 11's "Package android does not belong
 * to <uid>" reads as not known, as a network the platform no longer knows does; anything else still fails loudly.
 */
class NetworkCapabilitiesReadTest {
    @Test
    fun `a refusal by Android reads as not known`() {
        assertNull(refusedAsNull<String> { throw SecurityException("Package android does not belong to 10167") })
    }

    @Test
    fun `an answer passes through`() {
        assertEquals("caps", refusedAsNull { "caps" })
        assertNull(refusedAsNull<String> { null })
    }

    @Test
    fun `another failure is not hidden`() {
        assertThrows(IllegalStateException::class.java) { refusedAsNull<String> { throw IllegalStateException("bug") } }
    }
}
