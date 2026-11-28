package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The identity unit's reads (Identity.kt): the security patch, the partitions' builds, and the shown values. */
class IdentityTest {
    @Test
    fun `the security patch is read to the month, from a strict date only`() {
        assertEquals(202_303, securityPatchMonth("2023-03-01"))
        assertEquals(202_409, securityPatchMonth("2024-09-05"))
        assertEquals(202_610, securityPatchMonth("2026-10-05"))
        for (bad in listOf(null, "", "2023-3-01", "2023-13-01", "2023-00-01", "2023-03", "202303", " 2023-03-01", "2023-03-01 ", "٢٠٢٣-٠٣-٠١")) {
            assertNull(bad, securityPatchMonth(bad))
        }
    }

    @Test
    fun `a partition's build is its ID and incremental`() {
        // The Galaxy A40 (lab/A40.md): every partition the same build, another product than Build's.
        assertEquals(
            PartitionBuild("RP1A.200720.012", "A405FNXXU4CWC3"),
            partitionBuild("samsung/a40xx/a40:11/RP1A.200720.012/A405FNXXU4CWC3:user/release-keys"),
        )
        // Google's Android 17 image: system names another product, from the same build (lab/EMULATOR.md).
        val system = "google/generic_system_google/generic:17/CE2A.260420.051.A2/16418371:user/release-keys"
        val vendor = "google/sdk_gphone16k_x86_64/emu64xa16k:17/CE2A.260420.051.A2/16418371:user/release-keys"
        assertEquals(partitionBuild(vendor), partitionBuild(system))
        assertEquals(PartitionBuild("CE2A.260420.051.A2", "16418371"), partitionBuild(system))
        for (bad in listOf(
            null, "", "google/x/y:17/ID/1", "google/x/y:17/ID:user/release-keys", "google/x/y:17/ID/1/2:user/keys",
            "google/x/y:17//1:user/keys", "google/x/y:17/ID/:user/keys", "a:b:c:d",
        )) {
            assertNull(bad, partitionBuild(bad))
        }
    }

    @Test
    fun `the system and vendor builds are picked by name, in any order`() {
        val partitions = listOf(
            "odm" to "s/p/d:15/ODM.1/1:user/keys",
            "vendor" to "s/p/d:15/AP3A.240905.015.A2/A566BXXUEDZJ1:user/release-keys",
            "bootimage" to "s/p/d:17/CP2A.260605.016/A566BXXUEDZJ1:user/test-keys",
            "system" to "s/p/d:17/CP2A.260605.016/A566BXXUEDZJ1:user/release-keys",
        )
        assertEquals(
            PartitionBuild("CP2A.260605.016", "A566BXXUEDZJ1") to PartitionBuild("AP3A.240905.015.A2", "A566BXXUEDZJ1"),
            systemAndVendor(partitions),
        )
        assertEquals(null to null, systemAndVendor(emptyList()))
        assertEquals(null to null, systemAndVendor(listOf("system" to "malformed", "vendor_dlkm" to "s/p/d:1/I/2:u/k")))
        // Two partitions of one name: neither is chosen.
        assertEquals(null to PartitionBuild("I", "2"), systemAndVendor(listOf("system" to "s/p/d:1/I/2:u/k", "system" to "s/p/d:1/I/3:u/k", "vendor" to "s/p/d:1/I/2:u/k")))
    }

    @Test
    fun `a visible value drops what a shown one drops, and is never cut`() {
        assertEquals("SM-A566B", visibleValue(" SM-A566B\u200B\u0000"))
        assertEquals("x".repeat(65), visibleValue("x".repeat(65)))
        assertEquals(true, sameName("SAMSUNG", " sam\u202Esung "))
        assertEquals(false, sameName("SM-A566B", "SM-A566E"))
        assertEquals(false, sameName("x".repeat(65), "x".repeat(64)))
    }

    @Test
    fun `a shown value loses what could reorder or break the words, and is cut at 64 characters`() {
        assertEquals("Pixel 9 Pro", shownValue("Pixel 9 Pro"))
        assertEquals("evil", shownValue("e‮v⁦i\u0000l"))
        assertEquals("ab", shownValue("a b "))
        assertEquals("ab", shownValue("ab͸"))
        assertEquals("ab", shownValue("a\uD800b"))
        assertEquals("x".repeat(64), shownValue("x".repeat(65)))
        // A character outside the basic plane counts once and is never cut in half.
        assertEquals("😀".repeat(64), shownValue("😀".repeat(65)))
        assertEquals("Galaxy", shownValue("  Galaxy \n"))
    }
}
