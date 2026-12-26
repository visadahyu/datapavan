package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun app(
        packageName: String = "org.example.app",
        isSystem: Boolean = false,
        enabled: Boolean = true,
        installer: String? = "com.android.vending",
        sensors: Set<Sensor> = emptySet(),
        special: Set<SpecialAccess> = emptySet(),
        isVpnApp: Boolean = false,
    ) = AppFacts(
        packageName = packageName,
        label = packageName,
        isSystem = isSystem,
        enabled = enabled,
        installer = installer,
        firstInstall = 0,
        lastUpdate = 0,
        grantedDangerous = emptyList(),
        sensors = sensors,
        special = special,
        isVpnApp = isVpnApp,
        vpnAuthorised = false,
    )

    private fun device(
        usb: Boolean = false,
        wireless: Boolean = false,
        cas: List<String> = emptyList(),
        integrity: Integrity? = Integrity(securityLevel = 1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_609, trust = AttestationTrust.GOOGLE_ROOT),
    ) = DeviceFacts(usb, wireless, cas, vpnActive = false, integrity = integrity)

    @Test
    fun `a clean app from a store has no findings`() {
        assertEquals(emptyList<FindingKind>(), Rules.forApp(app()))
    }

    @Test
    fun `a copy signed with a key that leaked is a finding of its own, not a modified copy`() {
        val compromised = SignatureVerdict.Compromised("App", "1".repeat(64), "2026-12-01")
        val findings = Rules.forApp(app(), signature = compromised)
        assertEquals(listOf(FindingKind.SIGNER_COMPROMISED), findings)
        assertEquals(Severity.MEDIUM, FindingKind.SIGNER_COMPROMISED.severity)
        // Under another package name, a finding with words of its own (the review's C-8).
        val otherName = compromised.copy(otherName = true)
        assertEquals(listOf(FindingKind.SIGNER_COMPROMISED_OTHER_NAME), Rules.forApp(app(), signature = otherName))
        assertEquals(Severity.MEDIUM, FindingKind.SIGNER_COMPROMISED_OTHER_NAME.severity)
    }

    @Test
    fun `a VPN app with accessibility is the most urgent finding`() {
        val findings = Rules.forApp(app(isVpnApp = true, special = setOf(SpecialAccess.ACCESSIBILITY), installer = null))
        assertEquals(FindingKind.VPN_WITH_REMOTE_CONTROL, findings.first())
        assertTrue(FindingKind.REMOTE_CONTROL !in findings)
    }

    @Test
    fun `drawing over other apps is not remote control, not even for a VPN app`() {
        assertTrue(FindingKind.REMOTE_CONTROL !in Rules.forApp(app(special = setOf(SpecialAccess.OVERLAY))))
        assertTrue(FindingKind.VPN_WITH_REMOTE_CONTROL !in Rules.forApp(app(isVpnApp = true, special = setOf(SpecialAccess.OVERLAY))))
    }

    @Test
    fun `enabled preinstalled Meta apps are collectors, disabled ones are not`() {
        val manager = app(packageName = "com.facebook.appmanager", isSystem = true, installer = null)
        assertEquals(listOf(FindingKind.PREINSTALLED_COLLECTOR), Rules.forApp(manager))
        assertEquals(emptyList<FindingKind>(), Rules.forApp(manager.copy(enabled = false)))
    }

    @Test
    fun `system apps are not reported for sensors or an unknown source`() {
        assertEquals(emptyList<FindingKind>(), Rules.forApp(app(isSystem = true, installer = null, sensors = setOf(Sensor.MICROPHONE))))
    }

    @Test
    fun `sideloaded apps and sensor access are reported, most severe first`() {
        val findings = Rules.forApp(app(installer = "com.google.android.packageinstaller", sensors = setOf(Sensor.CAMERA), special = setOf(SpecialAccess.INSTALL_UNKNOWN_APPS)))
        assertEquals(listOf(FindingKind.INSTALLS_APPS, FindingKind.SENSORS, FindingKind.UNKNOWN_SOURCE), findings)
    }

    @Test
    fun `a locked, verified, patched phone has no device findings`() {
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(device(), nowYearMonth = 202_610))
    }

    @Test
    fun `device risks are reported, most severe first`() {
        val findings = Rules.forDevice(
            device(usb = true, cas = listOf("CN=Test"), integrity = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_303, trust = AttestationTrust.GOOGLE_ROOT)),
            nowYearMonth = 202_610,
        )
        assertEquals(
            listOf(FindingKind.USER_CERTIFICATE_AUTHORITY, FindingKind.BOOTLOADER_UNLOCKED, FindingKind.USB_DEBUGGING, FindingKind.OLD_SECURITY_PATCH),
            findings,
        )
    }

    @Test
    fun `a patch exactly twelve months old is still accepted`() {
        val integrity = Integrity(1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_510, trust = AttestationTrust.GOOGLE_ROOT)
        assertTrue(FindingKind.OLD_SECURITY_PATCH !in Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
        assertTrue(FindingKind.OLD_SECURITY_PATCH in Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_611))
    }

    @Test
    fun `a software answer where no secure hardware is declared has no hardware check`() {
        val integrity = Integrity(0, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.GOOGLE_ROOT)
        val findings = Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610)
        assertEquals(listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), findings)
    }

    @Test
    fun `apps are ordered by their most severe finding, then by label`() {
        val quiet = app(packageName = "a.quiet") to emptyList<FindingKind>()
        val camera = app(packageName = "b.camera") to listOf(FindingKind.SENSORS)
        val vpn = app(packageName = "c.vpn") to listOf(FindingKind.VPN_WITH_REMOTE_CONTROL)
        assertEquals(listOf(vpn, camera, quiet), listOf(quiet, camera, vpn).sortedWith(Rules.byUrgency))
    }

    @Test
    fun `review status follows sensor access since the review`() {
        val mic = setOf(Sensor.MICROPHONE)
        assertEquals(ReviewStatus.NOT_REVIEWED, Rules.reviewStatus(mic, reviewed = null))
        assertEquals(ReviewStatus.REVIEWED, Rules.reviewStatus(mic, reviewed = mic))
        assertEquals(ReviewStatus.REVIEWED, Rules.reviewStatus(emptySet(), reviewed = mic))
        assertEquals(ReviewStatus.CHANGED, Rules.reviewStatus(mic + Sensor.CAMERA, reviewed = mic))
        assertEquals(ReviewStatus.CHANGED, Rules.reviewStatus(mic, reviewed = emptySet()))
    }

    @Test
    fun `a revoked attestation key is reported first, with the state it reports`() {
        val integrity = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.REVOKED)
        val findings = Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610)
        assertEquals(listOf(FindingKind.ATTESTATION_REVOKED, FindingKind.BOOTLOADER_UNLOCKED), findings)
    }

    @Test
    fun `hardware attestation that Google does not vouch for is unconfirmed, or broken`() {
        val integrity = Integrity(1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = AttestationTrust.OTHER_ROOT)
        assertEquals(listOf(FindingKind.ATTESTATION_UNCONFIRMED), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
        val broken = integrity.copy(trust = AttestationTrust.BROKEN_CHAIN)
        assertEquals(listOf(FindingKind.ATTESTATION_BROKEN), Rules.forDevice(device(integrity = broken), nowYearMonth = 202_610))
    }

    @Test
    fun `a hardware claim under AOSP's published software root is reported alone`() {
        // Anyone can sign under that root: nothing the claim says is used, not even its unlocked bootloader.
        val integrity = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 201_001, trust = AttestationTrust.SOFTWARE_ROOT)
        assertEquals(listOf(FindingKind.ATTESTATION_PUBLIC_ROOT), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
    }

    @Test
    fun `a software answer on a phone with secure hardware for keys is as loud as what it could hide`() {
        // The third review's probe: a hooked keystore answers in software, with the app's challenge and the
        // TEE's own public key, under a chain it signs itself or under AOSP's software root. Neither is forged.
        val unlocked = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.GOOGLE_ROOT)
        val worst = { facts: DeviceFacts -> Rules.forDevice(facts, nowYearMonth = 202_610).minOf { it.severity } }
        val withHardware = device(integrity = unlocked).copy(hardwareKeystore = true)
        assertEquals(Severity.HIGH, worst(withHardware))
        for (trust in listOf(AttestationTrust.BROKEN_CHAIN, AttestationTrust.SOFTWARE_ROOT, AttestationTrust.OTHER_ROOT)) {
            val hooked = withHardware.copy(integrity = unlocked.copy(securityLevel = 0, trust = trust))
            assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER), Rules.forDevice(hooked, nowYearMonth = 202_610))
            assertEquals(Severity.HIGH, worst(hooked))
        }
    }

    @Test
    fun `an emulator says it is one, even where it declares a hardware keystore`() {
        // Android 15's emulator (the CI image dp-api35-ci) declares android.hardware.hardware_keystore=300 for a
        // KeyMint that runs in software and signs under AOSP's software root.
        val emulator = DeviceFacts(
            false, false, emptyList(), vpnActive = false,
            integrity = Integrity(0, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.SOFTWARE_ROOT),
            hardwareKeystore = true, emulator = true,
        )
        assertEquals(listOf(FindingKind.INTEGRITY_EMULATOR), Rules.forDevice(emulator, nowYearMonth = 202_610))
        // The same answer on a phone that does not call itself an emulator is as loud as what it could hide.
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER), Rules.forDevice(emulator.copy(emulator = false), nowYearMonth = 202_610))
        // Calling itself an emulator changes nothing of what hardware-backed attestation says.
        val unlocked = Integrity(1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.GOOGLE_ROOT)
        assertEquals(listOf(FindingKind.BOOTLOADER_UNLOCKED), Rules.forDevice(emulator.copy(integrity = unlocked), nowYearMonth = 202_610))
        assertEquals(
            listOf(FindingKind.ATTESTATION_PUBLIC_ROOT),
            Rules.forDevice(emulator.copy(integrity = unlocked.copy(trust = AttestationTrust.SOFTWARE_ROOT)), nowYearMonth = 202_610),
        )
    }

    @Test
    fun `a software answer is judged by its chain where the phone declares no secure hardware`() {
        val software = Integrity(0, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = AttestationTrust.SOFTWARE_ROOT)
        assertEquals(listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), Rules.forDevice(device(integrity = software), nowYearMonth = 202_610))
        for ((trust, finding) in listOf(
            AttestationTrust.BROKEN_CHAIN to FindingKind.ATTESTATION_BROKEN,
            AttestationTrust.OTHER_ROOT to FindingKind.ATTESTATION_UNCONFIRMED,
            AttestationTrust.REVOKED to FindingKind.ATTESTATION_REVOKED,
        )) {
            assertEquals(listOf(finding), Rules.forDevice(device(integrity = software.copy(trust = trust)), nowYearMonth = 202_610))
        }
    }

    @Test
    fun `each finding of the hardware check is as severe as what it could hide`() {
        // What could hide an unlocked bootloader or a system not verified is high, as they are; what cannot be
        // confirmed, or failed, is medium, as is every other answer a system with root can give, an emulator's
        // claim and a software answer on Android 10 or 11 included: none is low.
        val expected = mapOf(
            FindingKind.BOOTLOADER_UNLOCKED to Severity.HIGH,
            FindingKind.BOOT_NOT_VERIFIED to Severity.HIGH,
            FindingKind.ATTESTATION_REVOKED to Severity.HIGH,
            FindingKind.ATTESTATION_FORGED to Severity.HIGH,
            FindingKind.ATTESTATION_SOFTWARE_ANSWER to Severity.HIGH,
            FindingKind.ATTESTATION_PUBLIC_ROOT to Severity.HIGH,
            FindingKind.ATTESTATION_TEST_ROOT to Severity.HIGH,
            FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12 to Severity.HIGH,
            FindingKind.ATTESTATION_UNCONFIRMED to Severity.MEDIUM,
            FindingKind.ATTESTATION_INCOMPLETE to Severity.MEDIUM,
            FindingKind.ATTESTATION_OUT_OF_DATE to Severity.MEDIUM,
            FindingKind.ATTESTATION_BROKEN to Severity.MEDIUM,
            FindingKind.ATTESTATION_KEYS_UNAVAILABLE to Severity.MEDIUM,
            FindingKind.ATTESTATION_UPDATE_REQUIRED to Severity.MEDIUM,
            FindingKind.ATTESTATION_KEYS_REFUSED to Severity.MEDIUM,
            FindingKind.ATTESTATION_SOFTWARE_ANDROID_12 to Severity.MEDIUM,
            FindingKind.ATTESTATION_FAILED to Severity.MEDIUM,
            FindingKind.SYSTEM_OWN_KEY to Severity.MEDIUM,
            FindingKind.OLD_SECURITY_PATCH to Severity.MEDIUM,
            FindingKind.INTEGRITY_EMULATOR to Severity.MEDIUM,
            FindingKind.INTEGRITY_SOFTWARE_ONLY to Severity.MEDIUM,
        )
        assertEquals(expected, expected.keys.associateWith { it.severity })
        // A new kind of the check is given a severity here too.
        val ofTheCheck = FindingKind.entries.filter { it.name.startsWith("ATTESTATION_") || it.name.startsWith("INTEGRITY_") }
        assertTrue(expected.keys.containsAll(ofTheCheck))
    }

    @Test
    fun `the emulator's claim stands only for the answer Android's emulator gives`() {
        // Android's emulator signs under AOSP's software root, whether or not its image declares a hardware
        // keystore (the Android 11 image does not; Android 15's does). Any other software chain on a device that
        // calls itself one is judged as on any other device.
        val software = Integrity(0, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_608, trust = AttestationTrust.SOFTWARE_ROOT)
        val emulator = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = software, emulator = true)
        assertEquals(listOf(FindingKind.INTEGRITY_EMULATOR), Rules.forDevice(emulator, nowYearMonth = 202_610))
        assertEquals(listOf(FindingKind.INTEGRITY_EMULATOR), Rules.forDevice(emulator.copy(hardwareKeystore = true, sdk = 35), nowYearMonth = 202_610))
        for ((trust, finding) in listOf(
            AttestationTrust.REVOKED to FindingKind.ATTESTATION_REVOKED,
            AttestationTrust.BROKEN_CHAIN to FindingKind.ATTESTATION_BROKEN,
            AttestationTrust.OTHER_ROOT to FindingKind.ATTESTATION_UNCONFIRMED,
        )) {
            val claimed = emulator.copy(integrity = software.copy(trust = trust))
            assertEquals("$trust", listOf(finding), Rules.forDevice(claimed, nowYearMonth = 202_610))
            assertEquals(
                "$trust",
                listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER),
                Rules.forDevice(claimed.copy(hardwareKeystore = true), nowYearMonth = 202_610),
            )
        }
        // The claim leaves a check that failed, or waits, as it is.
        for ((failure, finding) in listOf(
            IntegrityFailure.FAILED to FindingKind.ATTESTATION_FAILED,
            IntegrityFailure.KEYS_UNAVAILABLE to FindingKind.ATTESTATION_KEYS_UNAVAILABLE,
            IntegrityFailure.UPDATE_REQUIRED to FindingKind.ATTESTATION_UPDATE_REQUIRED,
            IntegrityFailure.KEYS_REFUSED to FindingKind.ATTESTATION_KEYS_REFUSED,
        )) {
            val failed = emulator.copy(integrity = null, integrityFailure = failure, hardwareKeystore = true)
            assertEquals("$failure", listOf(finding), Rules.forDevice(failed, nowYearMonth = 202_610))
        }
    }

    @Test
    fun `a software answer under Google's own root is judged by the version, as under a root of nothing`() {
        // Not seen on a device, and pinned: a software-level attestation under Google's root, in date or not.
        for (trust in listOf(AttestationTrust.GOOGLE_ROOT, AttestationTrust.OUT_OF_DATE)) {
            val software = Integrity(0, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = trust)
            val device = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = software, sdk = 31)
            assertEquals("$trust", listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12), Rules.forDevice(device, nowYearMonth = 202_610))
            assertEquals("$trust", listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), Rules.forDevice(device.copy(sdk = 30), nowYearMonth = 202_610))
            // Under Google's root it is not the emulator's answer, nor one AOSP's virtual machines give, so a phone
            // that declares secure hardware is answered by software, whatever the version.
            assertEquals("$trust", listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER), Rules.forDevice(device.copy(hardwareKeystore = true), nowYearMonth = 202_610))
            assertEquals("$trust", listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER), Rules.forDevice(device.copy(hardwareKeystore = true, emulator = true), nowYearMonth = 202_610))
        }
    }

    @Test
    fun `the emulator's claim stands under Google's test root as under AOSP's`() {
        // Android 15's emulator (dp-api35-ci) attests in software under Google's test root for unregistered
        // devices, with keys from Google's provisioning service; Android 11's under AOSP's software root.
        val test = Integrity(0, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_609, trust = AttestationTrust.TEST_ROOT)
        val emulator = DeviceFacts(
            false, false, emptyList(), vpnActive = false, integrity = test, hardwareKeystore = true, emulator = true, sdk = 35,
        )
        assertEquals(listOf(FindingKind.INTEGRITY_EMULATOR), Rules.forDevice(emulator, nowYearMonth = 202_611))
        // Without the claim, on Android 12 or later: the medium finding that names Android on a computer and
        // uncertified phones, whether or not the feature is declared; before, a declared one is answered by software.
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12), Rules.forDevice(emulator.copy(emulator = false), nowYearMonth = 202_611))
        val undeclared = emulator.copy(emulator = false, hardwareKeystore = false)
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12), Rules.forDevice(undeclared, nowYearMonth = 202_611))
        assertEquals(
            listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER),
            Rules.forDevice(emulator.copy(emulator = false, sdk = 30), nowYearMonth = 202_611),
        )
        // Before Android 12 there was no key provisioning: only a system that fakes it answers so, which the
        // finding's own text says.
        assertEquals(listOf(FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12), Rules.forDevice(undeclared.copy(sdk = 30), nowYearMonth = 202_611))
        assertEquals(Severity.HIGH, FindingKind.ATTESTATION_TEST_ROOT.severity)
        // A claim of secure hardware under it: an unregistered device on a test build, or a forgery; anyone can
        // obtain keys under it, so, as under AOSP's published root, nothing it says is used. Before Android 12,
        // only a forgery.
        val hardware = test.copy(securityLevel = 1, deviceLocked = false, osPatchLevel = 201_001)
        for (device in listOf(undeclared, emulator)) {
            assertEquals(listOf(FindingKind.ATTESTATION_TEST_ROOT), Rules.forDevice(device.copy(integrity = hardware), nowYearMonth = 202_611))
            assertEquals(
                listOf(FindingKind.ATTESTATION_TEST_ROOT_BEFORE_12),
                Rules.forDevice(device.copy(integrity = hardware, sdk = 30), nowYearMonth = 202_611),
            )
        }
    }

    @Test
    fun `Android 12 or later is a second declaration of secure hardware`() {
        // Every phone that meets Android's requirements and runs Android 12 or later has secure hardware for its
        // keys, so a software answer there is medium: Android on a computer, a phone that does not meet the
        // requirements, or a modified system.
        val software = Integrity(0, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = AttestationTrust.SOFTWARE_ROOT)
        val android12 = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = software, sdk = 31)
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12), Rules.forDevice(android12, nowYearMonth = 202_610))
        // Android 17 also does not tell whether USB debugging is on, which is said beside it.
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12, FindingKind.DEBUGGING_UNTOLD), Rules.forDevice(android12.copy(sdk = 37), nowYearMonth = 202_610).sortedBy { it.ordinal })
        // Declared or not: AOSP's own keystores declare the feature on virtual machines (Redroid, Waydroid), and
        // a system with root reaches medium already.
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANDROID_12), Rules.forDevice(android12.copy(hardwareKeystore = true), nowYearMonth = 202_610))
        // Android 10 and 11 run on phones that launched before attestation was required: medium too, under another
        // name, since most phones on them launched with Android 8 or later and answer from secure hardware.
        assertEquals(listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), Rules.forDevice(android12.copy(sdk = 30), nowYearMonth = 202_610))
        // A declared phone there, and a software answer under a chain of another kind on Android 12 or later, are
        // judged as before: answered by software, or by the chain's own verdict.
        assertEquals(listOf(FindingKind.ATTESTATION_SOFTWARE_ANSWER), Rules.forDevice(android12.copy(sdk = 30, hardwareKeystore = true), nowYearMonth = 202_610))
        for ((trust, finding) in listOf(
            AttestationTrust.OTHER_ROOT to FindingKind.ATTESTATION_SOFTWARE_ANSWER,
            AttestationTrust.BROKEN_CHAIN to FindingKind.ATTESTATION_SOFTWARE_ANSWER,
        )) {
            val other = android12.copy(integrity = software.copy(trust = trust), hardwareKeystore = true)
            assertEquals("$trust", listOf(finding), Rules.forDevice(other, nowYearMonth = 202_610))
        }
        assertEquals(
            listOf(FindingKind.ATTESTATION_REVOKED),
            Rules.forDevice(android12.copy(integrity = software.copy(trust = AttestationTrust.REVOKED)), nowYearMonth = 202_610),
        )
        assertEquals(listOf(FindingKind.INTEGRITY_EMULATOR), Rules.forDevice(android12.copy(emulator = true), nowYearMonth = 202_610))
        // A hardware attestation is judged by its chain, whatever the version.
        val hardware = software.copy(securityLevel = 1, trust = AttestationTrust.GOOGLE_ROOT)
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(android12.copy(integrity = hardware), nowYearMonth = 202_610))
    }

    @Test
    fun `a system update required, and keys refused, are told apart from a failed check`() {
        val update = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = null, integrityFailure = IntegrityFailure.UPDATE_REQUIRED)
        assertEquals(listOf(FindingKind.ATTESTATION_UPDATE_REQUIRED), Rules.forDevice(update, nowYearMonth = 202_610))
        val refused = update.copy(integrityFailure = IntegrityFailure.KEYS_REFUSED)
        assertEquals(listOf(FindingKind.ATTESTATION_KEYS_REFUSED), Rules.forDevice(refused, nowYearMonth = 202_610))
    }

    @Test
    fun `a phone waiting for keys from Google is told apart from a failed check`() {
        val waiting = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = null, integrityFailure = IntegrityFailure.KEYS_UNAVAILABLE)
        assertEquals(listOf(FindingKind.ATTESTATION_KEYS_UNAVAILABLE), Rules.forDevice(waiting, nowYearMonth = 202_610))
        assertEquals(Severity.MEDIUM, FindingKind.ATTESTATION_KEYS_UNAVAILABLE.severity)
    }

    @Test
    fun `a failed check is a finding, and no check made is none`() {
        val failed = DeviceFacts(false, false, emptyList(), vpnActive = false, integrity = null, integrityFailure = IntegrityFailure.FAILED)
        assertEquals(listOf(FindingKind.ATTESTATION_FAILED), Rules.forDevice(failed, nowYearMonth = 202_610))
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(failed.copy(integrityFailure = null), nowYearMonth = 202_610))
    }

    @Test
    fun `a system locked with its owner's key is a medium fact`() {
        val ownKey = Integrity(1, deviceLocked = true, verifiedBoot = 1, osPatchLevel = 202_608, trust = AttestationTrust.GOOGLE_ROOT)
        assertEquals(listOf(FindingKind.SYSTEM_OWN_KEY), Rules.forDevice(device(integrity = ownKey), nowYearMonth = 202_610))
        // A software attestation's word on it is not taken.
        assertEquals(listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), Rules.forDevice(device(integrity = ownKey.copy(securityLevel = 0)), nowYearMonth = 202_610))
    }

    @Test
    fun `a vendor patch level is shown, not judged`() {
        // A Pixel 3 in Google's test data, patched in August 2019, still stated its vendor level as September
        // 2018: a phone can patch its vendor image and leave the level behind.
        val integrity = Integrity(1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = AttestationTrust.GOOGLE_ROOT)
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(device(integrity = integrity.copy(vendorPatchLevel = 202_001)), nowYearMonth = 202_610))
    }

    @Test
    fun `a forged attestation is reported alone, whatever it says`() {
        // Not its unlocked bootloader, not its old patch: nothing a forged attestation says is used.
        val integrity = Integrity(2, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 201_001, trust = AttestationTrust.FORGED, vendorPatchLevel = 201_001)
        assertEquals(listOf(FindingKind.ATTESTATION_FORGED), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
        assertEquals(listOf(FindingKind.ATTESTATION_FORGED), Rules.forDevice(device(integrity = Integrity.forged()), nowYearMonth = 202_610))
    }

    @Test
    fun `a hardware attestation out of date cannot be confirmed`() {
        val integrity = Integrity(1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_608, trust = AttestationTrust.OUT_OF_DATE)
        assertEquals(listOf(FindingKind.ATTESTATION_OUT_OF_DATE), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
    }

    @Test
    fun `hardware attestation without the bootloader state is incomplete`() {
        // The engine reads these only from the hardware-enforced list, so null means the hardware left them out.
        val integrity = Integrity(1, deviceLocked = null, verifiedBoot = null, osPatchLevel = null, trust = AttestationTrust.GOOGLE_ROOT)
        assertEquals(listOf(FindingKind.ATTESTATION_INCOMPLETE), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
        val unconfirmed = integrity.copy(securityLevel = 2, trust = AttestationTrust.OTHER_ROOT)
        assertEquals(
            listOf(FindingKind.ATTESTATION_UNCONFIRMED, FindingKind.ATTESTATION_INCOMPLETE),
            Rules.forDevice(device(integrity = unconfirmed), nowYearMonth = 202_610),
        )
    }

    @Test
    fun `software attestation without the bootloader state is reported only as software`() {
        val integrity = Integrity(0, deviceLocked = null, verifiedBoot = null, osPatchLevel = null, trust = AttestationTrust.SOFTWARE_ROOT)
        assertEquals(listOf(FindingKind.INTEGRITY_SOFTWARE_ONLY), Rules.forDevice(device(integrity = integrity), nowYearMonth = 202_610))
    }

    @Test
    fun `embedded trackers are a finding, referenced ones are not`() {
        val app = app()
        assertTrue(FindingKind.TRACKERS !in Rules.forApp(app))
        assertTrue(FindingKind.TRACKERS !in Rules.forApp(app, AppTrackers(emptyList(), listOf(52))))
        assertTrue(FindingKind.TRACKERS in Rules.forApp(app, AppTrackers(listOf(447), emptyList())))
        assertTrue(FindingKind.TRACKERS !in Rules.forApp(app, AppTrackers(emptyList(), emptyList(), unreadable = true)))
    }

    // The identity unit (ADR 0056): the three contradictions, only where the hardware says the boot is open.

    private val confirmedUnlocked = Integrity(securityLevel = 1, deviceLocked = false, verifiedBoot = 2, osPatchLevel = 202_609, trust = AttestationTrust.GOOGLE_ROOT)
    private val confirmedLocked = Integrity(securityLevel = 1, deviceLocked = true, verifiedBoot = 0, osPatchLevel = 202_609, trust = AttestationTrust.GOOGLE_ROOT)

    /** A phone with the identity's facts: the system's and the hardware's names, patches and builds. */
    private fun identity(
        integrity: Integrity? = confirmedUnlocked,
        model: ModelCheck = ModelCheck.Confirmed("samsung", "SM-A566B"),
        manufacturer: String = "samsung",
        systemModel: String = "SM-A566B",
        patch: Int? = 202_609,
        system: PartitionBuild? = PartitionBuild("CP2A.260605.016", "A566BXXUEDZJ1"),
        vendor: PartitionBuild? = PartitionBuild("AP3A.240905.015.A2", "A566BXXUEDZJ1"),
    ) = device(integrity = integrity).copy(
        model = model, systemManufacturer = manufacturer, systemModel = systemModel, securityPatch = patch,
        systemBuild = system, vendorBuild = vendor,
    )

    private val contradictions = setOf(
        FindingKind.MODEL_NOT_AS_ATTESTED, FindingKind.PATCH_NOT_AS_ATTESTED, FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD,
    )

    private fun told(facts: DeviceFacts) = Rules.forDevice(facts, nowYearMonth = 202_610).filter { it in contradictions }.toSet()

    @Test
    fun `the three contradictions are medium and told where the hardware says the boot is open`() {
        val all = identity(
            model = ModelCheck.Confirmed("Xiaomi", "2201117TG"), patch = 202_612,
            system = PartitionBuild("UP1A.231005.007", "eng.generic"),
        )
        assertEquals(contradictions, told(all))
        assertTrue(contradictions.all { it.severity == Severity.MEDIUM })
        // Beside the high finding of the unlocked bootloader, never in its place.
        assertTrue(FindingKind.BOOTLOADER_UNLOCKED in Rules.forDevice(all, nowYearMonth = 202_610))
        // Locked, with a boot not verified or failed: open too.
        for (boot in listOf(2, 3)) {
            assertEquals(contradictions, told(all.copy(integrity = confirmedLocked.copy(verifiedBoot = boot))))
        }
        // A strongbox's answer as a trusted environment's.
        assertEquals(contradictions, told(all.copy(integrity = confirmedUnlocked.copy(securityLevel = 2))))
    }

    @Test
    fun `the contradictions are silent where the hardware does not say the boot is open`() {
        val all = identity(
            model = ModelCheck.Confirmed("Xiaomi", "2201117TG"), patch = 202_612,
            system = PartitionBuild("UP1A.231005.007", "eng.generic"),
        )
        // Locked and verified, or locked with the owner's own key: the maker's or the owner's signed partitions.
        assertEquals(emptySet<FindingKind>(), told(all.copy(integrity = confirmedLocked)))
        assertEquals(emptySet<FindingKind>(), told(all.copy(integrity = confirmedLocked.copy(verifiedBoot = 1))))
        // Unconfirmed: another root, a broken chain, revoked, out of date, forged, software, Google's test root.
        for (trust in AttestationTrust.entries - AttestationTrust.GOOGLE_ROOT) {
            assertEquals(trust.name, emptySet<FindingKind>(), told(all.copy(integrity = confirmedUnlocked.copy(trust = trust))))
        }
        assertEquals(emptySet<FindingKind>(), told(all.copy(integrity = confirmedUnlocked.copy(securityLevel = 0))))
        // No answer at all: failed, or waiting for Google.
        for (failure in IntegrityFailure.entries) {
            assertEquals(emptySet<FindingKind>(), told(all.copy(integrity = null, integrityFailure = failure)))
        }
        // The bootloader's state absent.
        assertEquals(emptySet<FindingKind>(), told(all.copy(integrity = confirmedUnlocked.copy(deviceLocked = null, verifiedBoot = null))))
    }

    @Test
    fun `the model is compared without case and space, in any language`() {
        assertEquals(emptySet<FindingKind>(), told(identity(manufacturer = " SAMSUNG ", systemModel = "sm-a566b\n")))
        val default = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            assertEquals(emptySet<FindingKind>(), told(identity(model = ModelCheck.Confirmed("XIAOMI", "MI 11"), manufacturer = "Xiaomi", systemModel = "Mi 11")))
        } finally {
            java.util.Locale.setDefault(default)
        }
        assertEquals(setOf(FindingKind.MODEL_NOT_AS_ATTESTED), told(identity(systemModel = "SM-A566E")))
        assertEquals(setOf(FindingKind.MODEL_NOT_AS_ATTESTED), told(identity(manufacturer = "Google")))
        // Only a confirmed model is compared.
        for (model in listOf(ModelCheck.NotConfirmed, ModelCheck.Unavailable, ModelCheck.NotRun)) {
            assertEquals(emptySet<FindingKind>(), told(identity(model = model, systemModel = "Other")))
        }
    }

    @Test
    fun `a difference made only of characters the display drops raises no card`() {
        // A zero-width space, a NUL, a right-to-left override: the card would show the same name or build on both sides.
        for (hidden in listOf("\u200B", "\u0000", "\u202E")) {
            assertEquals(hidden, emptySet<FindingKind>(), told(identity(manufacturer = "sam${hidden}sung", systemModel = "SM-A566B$hidden")))
            assertEquals(hidden, emptySet<FindingKind>(), told(identity(system = PartitionBuild("CP2A.260605.016", "A566BXXUEDZJ1$hidden"))))
        }
        // A visible difference still counts, past the 64 characters shown too, and a build's case is its own.
        assertEquals(setOf(FindingKind.MODEL_NOT_AS_ATTESTED), told(identity(systemModel = "SM-A566B\u200BX")))
        assertEquals(
            setOf(FindingKind.MODEL_NOT_AS_ATTESTED),
            told(identity(model = ModelCheck.Confirmed("samsung", "M".repeat(70)), systemModel = "M".repeat(69))),
        )
        assertEquals(
            setOf(FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD),
            told(identity(system = PartitionBuild("CP2A.260605.016", "a566bxxuedzj1"))),
        )
    }

    @Test
    fun `the patch is compared to the month, and an unread one is no fact`() {
        assertEquals(setOf(FindingKind.PATCH_NOT_AS_ATTESTED), told(identity(patch = 202_610)))
        assertEquals(setOf(FindingKind.PATCH_NOT_AS_ATTESTED), told(identity(patch = 202_509)))
        // The same month on both sides, whatever the day (the parser keeps the month alone).
        assertEquals(emptySet<FindingKind>(), told(identity(patch = 202_609)))
        assertEquals(emptySet<FindingKind>(), told(identity(patch = null)))
        assertEquals(emptySet<FindingKind>(), told(identity(integrity = confirmedUnlocked.copy(osPatchLevel = null), patch = 202_610)))
    }

    @Test
    fun `the builds are compared by their incremental only, and measured phones say nothing`() {
        // The A56's stock firmware (an Android 17 system over Android 15's vendor build IDs), even unlocked.
        assertEquals(emptySet<FindingKind>(), told(identity()))
        // The A40's and the Android 17 image's fingerprints.
        val a40 = partitionBuild("samsung/a40xx/a40:11/RP1A.200720.012/A405FNXXU4CWC3:user/release-keys")
        assertEquals(emptySet<FindingKind>(), told(identity(system = a40, vendor = a40)))
        val system17 = partitionBuild("google/generic_system_google/generic:17/CE2A.260420.051.A2/16418371:user/release-keys")
        val vendor17 = partitionBuild("google/sdk_gphone16k_x86_64/emu64xa16k:17/CE2A.260420.051.A2/16418371:user/release-keys")
        assertEquals(emptySet<FindingKind>(), told(identity(system = system17, vendor = vendor17)))
        // Another system over the vendor part.
        assertEquals(setOf(FindingKind.SYSTEM_NOT_FROM_VENDOR_BUILD), told(identity(system = PartitionBuild("CP2A.260605.016", "eng.20261101"))))
        // A missing partition is no fact.
        assertEquals(emptySet<FindingKind>(), told(identity(system = null, vendor = PartitionBuild("A", "1"))))
        assertEquals(emptySet<FindingKind>(), told(identity(vendor = null)))
    }

    @Test
    fun `developer options are information, on for "1" alone, beside debugging`() {
        assertEquals(Severity.INFO, FindingKind.DEVELOPER_OPTIONS.severity)
        val on = device(usb = true).copy(developerOptions = true)
        assertEquals(listOf(FindingKind.USB_DEBUGGING, FindingKind.DEVELOPER_OPTIONS), Rules.forDevice(on, nowYearMonth = 202_610))
        assertEquals(listOf(FindingKind.USB_DEBUGGING), Rules.forDevice(device(usb = true), nowYearMonth = 202_610))
    }

    /** From Android 17 both settings read "off" for every app: then that they are not told is said, and a "1" is believed. */
    @Test
    fun `on Android 17 what reads as off is said not to be told`() {
        assertEquals(Severity.INFO, FindingKind.DEBUGGING_UNTOLD.severity)
        for (sdk in 29..36) assertEquals("$sdk", emptyList<FindingKind>(), Rules.forDevice(device().copy(sdk = sdk), nowYearMonth = 202_610).filter { "DEBUG" in it.name || "DEVELOPER" in it.name })
        for (sdk in 37..38) {
            fun told(usb: Boolean = false, options: Boolean = false, wireless: Boolean = false) =
                Rules.forDevice(device(usb = usb).copy(sdk = sdk, developerOptions = options, wirelessDebugging = wireless), nowYearMonth = 202_610).filter { "DEBUG" in it.name || "DEVELOPER" in it.name }
            assertEquals(listOf(FindingKind.DEBUGGING_UNTOLD), told())
            assertEquals("wireless debugging is told there, and the two are not", listOf(FindingKind.WIRELESS_DEBUGGING, FindingKind.DEBUGGING_UNTOLD), told(wireless = true))
            assertEquals(listOf(FindingKind.USB_DEBUGGING), told(usb = true))
            assertEquals(listOf(FindingKind.DEVELOPER_OPTIONS), told(options = true))
        }
    }
}
