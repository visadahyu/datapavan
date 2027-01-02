package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the network part says of Private DNS, from its own network's properties and those of the network beneath (the values alone). */
class PrivateDnsTest {
    private val provider = PrivateDns.Strict("dns.example")

    @Test
    fun aProviderIsReadFromEitherNetwork() {
        assertEquals(provider, PrivateDns.of("dns.example", true, "dns.example"))
        // Android 16: the VPN came up while the provider did not answer, and its properties never say it.
        assertEquals(provider, PrivateDns.of(null, false, "dns.example"))
        assertEquals(provider, PrivateDns.of("dns.example", true, null))
        // Changed a moment ago: what Android says of the network part's own network goes first.
        assertEquals(provider, PrivateDns.of("dns.example", true, "old.example"))
    }

    @Test
    fun automaticIsReadFromTheOwnNetworkAlone() {
        assertEquals(PrivateDns.Network, PrivateDns.of(null, true, null))
        assertEquals(PrivateDns.Plain, PrivateDns.of(null, false, null))
    }

    /** Read in the service's source: both callbacks hand on what they got, and only from the network that is followed. */
    @Test
    fun bothNetworksPropertiesAreRead() {
        val service = File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readText()
        val beneath = service.substringAfter("private val network = object").substringBefore("private val ownNetwork = object")
        assertTrue(Regex("""if \(network != current\) return\s+beneathProperties = properties\s+readPrivateDns\(\)""").containsMatchIn(beneath))
        val own = service.substringAfter("private val ownNetwork = object").substringBefore("private val main = ")
        assertTrue(Regex("""ownProperties = properties\s+readPrivateDns\(\)""").containsMatchIn(own))
        assertEquals("one place writes it, one clears it", 2, Regex("""dnsState\.value = """).findAll(service).count())
        assertTrue("both networks", "PrivateDns.of(own, beneathProperties)" in service.substringAfter("private fun readPrivateDns()").substringBefore("private val ownNetwork"))
        assertTrue("a lost network's go", Regex("""beneathState\.value = false\s+beneathProperties = null""").containsMatchIn(beneath))
        assertTrue("both go with the run", Regex("""ownProperties = null\s+beneathProperties = null\s+dnsState\.value = null""").containsMatchIn(service))
    }
}
