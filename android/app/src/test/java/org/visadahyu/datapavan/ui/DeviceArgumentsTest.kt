package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.audit.AttestationTrust
import org.visadahyu.datapavan.audit.DeviceFacts
import org.visadahyu.datapavan.audit.FindingKind
import org.visadahyu.datapavan.audit.Integrity
import org.visadahyu.datapavan.audit.ModelCheck
import org.visadahyu.datapavan.audit.PartitionBuild
import java.io.File

/**
 * The values a phone finding's body names (deviceArguments): what each holds, and that each body, in every language
 * whose strings hold it, has as many placeholders as its kind gives values (the audit's m14).
 */
class DeviceArgumentsTest {
    private val device = DeviceFacts(
        usbDebugging = false, wirelessDebugging = false, userCertificateAuthorities = emptyList(), vpnActive = false,
        integrity = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_609, trust = AttestationTrust.GOOGLE_ROOT),
        model = ModelCheck.Confirmed("Sony", "SO-52B"),
        systemManufacturer = "Sony‮", systemModel = "XQ-BT52",
        securityPatch = 202_612,
        systemBuild = PartitionBuild("UP1A.231005.007", "eng.generic"),
        vendorBuild = PartitionBuild("62.0.A.3.109", "062000A003010900"),
    )

    @Test
    fun `each kind names the phone's own values, shown as they may be`() {
        assertEquals(listOf("Sony", "XQ-BT52", "Sony", "SO-52B"), deviceArguments(FindingKind.MODEL_NOT_AS_ATTESTED, device))
        assertEquals(listOf("2026-12", "2026-09"), deviceArguments(FindingKind.PATCH_NOT_AS_ATTESTED, device))
        assertEquals(
            listOf("UP1A.231005.007/eng.generic", "62.0.A.3.109/062000A003010900"),
            deviceArguments(FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD, device),
        )
        assertEquals(emptyList<String>(), deviceArguments(FindingKind.USB_DEBUGGING, device))
        assertEquals(emptyList<String>(), deviceArguments(FindingKind.DEVELOPER_OPTIONS, device))
    }

    @Test
    fun `each body holds as many placeholders as its kind gives values, in every language`() {
        val files = File("src/main/res").listFiles { dir -> dir.name.startsWith("values") }.orEmpty()
            .flatMap { dir -> dir.listFiles { file -> file.name.startsWith("strings") && file.name.endsWith(".xml") }.orEmpty().toList() }
        val bodies = mapOf(
            "finding_model_not_as_attested_body" to FindingKind.MODEL_NOT_AS_ATTESTED,
            "finding_patch_not_as_attested_body" to FindingKind.PATCH_NOT_AS_ATTESTED,
            "finding_system_not_from_vendor_build_body" to FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD,
            "finding_developer_options_body" to FindingKind.DEVELOPER_OPTIONS,
        )
        var found = 0
        for (file in files) {
            val text = file.readText()
            for ((name, kind) in bodies) {
                val body = Regex("<string name=\"$name\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).find(text)?.groupValues?.get(1) ?: continue
                found++
                val placeholders = Regex("%([0-9]+)\\\$s").findAll(body).map { it.groupValues[1].toInt() }.toSet()
                val count = deviceArguments(kind, device).size
                assertEquals("${file.parentFile.name}/${file.name}: $name", (1..count).toSet(), placeholders)
            }
        }
        // At least the English of each, wherever it waits.
        assertEquals(true, found >= bodies.size)
        // The identity button's spoken name takes the card's title alone (the review's n8).
        val named = files.mapNotNull { file ->
            Regex("<string name=\"identity_open_named\">(.*?)</string>").find(file.readText())?.groupValues?.get(1)
        }
        assertEquals(true, named.isNotEmpty())
        for (text in named) assertEquals(text, listOf("1"), Regex("%([0-9]+)\\\$s").findAll(text).map { it.groupValues[1] }.toList())
    }
}
