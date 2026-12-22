package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SystemKeysTest {
    private val leaked = "3".repeat(64)
    private val test = "c".repeat(64)
    private val maker = "a".repeat(64)
    private val other = "b".repeat(64)
    private val keys = SystemKeys.parse(
        """
        # comment
        $test	aosp-test	platform	subject	url	digest	2026-10-31
        $leaked	leaked	apvi-3		url		2026-10-31
        ${"d".repeat(64)}	unknown-kind	x
        not-a-hash	leaked	x
        """.trimIndent(),
    )

    private fun app(
        packageName: String = "com.example",
        signers: List<String> = listOf(other),
        isSystem: Boolean = false,
        updated: Boolean = false,
        installer: String? = null,
        uid: Int = 10_100,
        // The app that ran the install, as Android 11 and later name it: the installer itself, unless a test says otherwise.
        initiating: String? = installer,
        proven: Boolean = true,
        likeSetup: Boolean = false,
        refuted: Refuted? = null,
    ) = AppFacts(
        packageName = packageName,
        label = packageName,
        isSystem = isSystem,
        enabled = true,
        updatedSystemApp = updated,
        installer = installer,
        firstInstall = 0,
        lastUpdate = 0,
        grantedDangerous = emptyList(),
        sensors = emptySet(),
        special = emptySet(),
        isVpnApp = false,
        vpnAuthorised = false,
        signing = AppSigning(signers, emptyList(), debug = false),
        uid = uid,
        initiating = initiating, initiatingProven = proven, likeSetup = likeSetup, refuted = refuted,
    )

    private val platform = AppSigning(listOf(maker), emptyList(), debug = false)

    @Test
    fun readsKnownKindsOnly() {
        assertEquals(KeyKind.AOSP_TEST, keys.kind(test))
        assertEquals(KeyKind.LEAKED, keys.kind(leaked))
        assertNull(keys.kind("d".repeat(64)))
        assertEquals(KeyKind.LEAKED, keys.untrusted(AppSigning(listOf(other), listOf(leaked, other), debug = false)))
    }

    @Test
    fun describesSignerOriginAndSystemUser() {
        val system = keys.facts(app(signers = listOf(maker), isSystem = true, uid = SystemKeys.SYSTEM_UID), platform, "samsung")
        assertTrue(system.systemKey)
        assertTrue(system.runsAsSystem)
        assertEquals(Origin.SYSTEM_IMAGE, system.origin)
        assertEquals(Origin.UPDATED_SYSTEM_APP, keys.facts(app(isSystem = true, updated = true), platform, "samsung").origin)
        val later = keys.facts(app(installer = "com.sec.android.app.samsungapps"), platform, "Samsung")
        assertFalse(later.systemKey)
        assertEquals(Origin.INSTALLED_LATER, later.origin)
        assertTrue(later.fromTrustedStore)
        // Another maker's store is not trusted on a Samsung phone.
        assertFalse(keys.facts(app(installer = "com.xiaomi.market"), platform, "samsung").fromTrustedStore)
    }

    @Test
    fun warnsOnlyAboutUntrustedKeysFromOutsideTheSystemAndTheStores() {
        fun findings(app: AppFacts, manufacturer: String = "samsung") =
            Rules.forApp(app, keys = keys.facts(app, platform, manufacturer))
        // Shipped in the system image: what the phone came with.
        assertFalse(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(leaked), isSystem = true)))
        // Installed from a file, or updated from elsewhere: high.
        assertTrue(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(test), installer = "com.google.android.packageinstaller")))
        assertTrue(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(leaked), isSystem = true, updated = true)))
        // From the maker's store or Google Play: a leaked key is only a note.
        val store = findings(app(signers = listOf(leaked), installer = "com.sec.android.app.samsungapps"))
        assertEquals(listOf(FindingKind.LEAKED_KEY_FROM_STORE), store)
        assertEquals(emptyList<FindingKind>(), findings(app(installer = "com.android.vending")))
    }

    @Test
    fun takesAppsWithNothingOnRecordForTheSetupsOnlyWhereSomethingSupportsIt() {
        // On the A40, Samsung's setup installed apps with no installer, signed with its leaked system key. An install over adb
        // before Android 14, and one by an app removed since, leave the same (the lab's rows).
        val leakedPlatform = AppSigning(listOf(leaked), emptyList(), debug = false)
        fun findings(app: AppFacts, platform: AppSigning = leakedPlatform) = Rules.forApp(app, keys = keys.facts(app, platform, "samsung"))
        val setup = app(signers = listOf(leaked), installer = null, likeSetup = true)
        assertTrue(keys.facts(setup, leakedPlatform, "samsung").fromSetup)
        assertEquals(listOf(FindingKind.LEAKED_KEY_FROM_STORE, FindingKind.UNKNOWN_SOURCE).sortedBy { it }, findings(setup).sortedBy { it })
        val open = app(signers = listOf(leaked), installer = null)
        assertFalse(keys.facts(open, leakedPlatform, "samsung").fromSetup)
        assertTrue(FindingKind.KEY_UNCONFIRMED_OWN in findings(open))
        assertFalse(FindingKind.LEAKED_KEY_FROM_STORE in findings(open))
        // An update of an app that came with the phone, by nobody who is named.
        assertEquals(listOf(FindingKind.KEY_UNCONFIRMED_UPDATE), findings(app(signers = listOf(leaked), isSystem = true, updated = true)))
        // The same key from a file still is high; so is another public key with no installer, which no setup of this phone's signs.
        assertTrue(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(leaked), installer = "com.google.android.packageinstaller")))
        assertTrue(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(test), installer = null)))
        assertTrue(FindingKind.UNTRUSTED_SYSTEM_KEY in findings(app(signers = listOf(test), installer = null, likeSetup = true)))
    }

    @Test
    fun takesTheMakersOwnInstallersAsItsStore() {
        // Read on the Galaxy A56 (Android 16) on 2026-12-01: Bixby and its voice wake-up updated over the system image,
        // Calendar and Clock installed after it, all signed with the leaked platform key, by Samsung's update center;
        // Samsung Kids by Samsung's OMC agent. Basic 0.1.3-ct1 called each "different from the official app".
        val leakedPlatform = AppSigning(listOf(leaked), emptyList(), debug = false)
        fun findings(app: AppFacts, manufacturer: String = "samsung") =
            Rules.forApp(app, keys = keys.facts(app, leakedPlatform, manufacturer))
        for (installer in listOf("com.samsung.android.app.updatecenter", "com.samsung.android.app.omcagent")) {
            val updated = app(signers = listOf(leaked), isSystem = true, updated = true, installer = installer)
            val later = app(signers = listOf(leaked), installer = installer)
            assertEquals(installer, listOf(FindingKind.LEAKED_KEY_FROM_STORE), findings(updated))
            assertEquals(installer, listOf(FindingKind.LEAKED_KEY_FROM_STORE), findings(later))
            // Samsung's installers are Samsung's only: on another maker's phone they are a source like any other.
            assertTrue(installer, FindingKind.UNTRUSTED_SYSTEM_KEY in findings(later, manufacturer = "xiaomi"))
        }
    }

    @Test
    fun believesAStoreForAKeyOnlyWhereItRanTheInstall() {
        val leakedPlatform = AppSigning(listOf(leaked), emptyList(), debug = false)
        val otherPlatform = AppSigning(listOf(maker), emptyList(), debug = false)
        val shell = PhoneInstalls.SHELL
        for (store in listOf("com.android.vending", "com.sec.android.app.samsungapps", "com.samsung.android.app.updatecenter")) {
            // This phone's own leaked key, another maker's leaked key, and a public test key.
            for ((key, platform) in listOf(leaked to leakedPlatform, leaked to otherPlatform, test to leakedPlatform)) {
                fun findings(app: AppFacts) = Rules.forApp(app, keys = keys.facts(app, platform, "samsung"))
                fun later(initiating: String?, proven: Boolean = true, refuted: Refuted? = null) =
                    findings(app(signers = listOf(key), installer = store, initiating = initiating, proven = proven, refuted = refuted))
                fun update(initiating: String?) = findings(app(signers = listOf(key), isSystem = true, updated = true, installer = store, initiating = initiating))
                val name = "$store $key ${platform.current}"
                // It ran the install: a note on a leaked key, nothing on the others, as before.
                val note = if (key == leaked) listOf(FindingKind.LEAKED_KEY_FROM_STORE) else emptyList()
                assertEquals(name, note, later(store))
                assertEquals(name, note, update(store))
                // Over adb with the store's name, any other app that wrote it, one that took the store's, and an install
                // whose source shows that the store did not run it: the warning, whole.
                for (other in listOf(shell, "com.example.agent")) {
                    assertTrue("$name $other", FindingKind.UNTRUSTED_SYSTEM_KEY in later(other))
                    assertEquals("$name $other", listOf(FindingKind.UNTRUSTED_SYSTEM_KEY), update(other))
                }
                assertTrue(name, FindingKind.UNTRUSTED_SYSTEM_KEY in later(store, proven = false))
                assertTrue(name, FindingKind.UNTRUSTED_SYSTEM_KEY in later(null, refuted = Refuted.BY_SOURCE))
                // Android names no app that ran it: neither the store's app nor an unknown one, and never the store's note.
                val open = if (key == leaked && platform == leakedPlatform) FindingKind.KEY_UNCONFIRMED_OWN else FindingKind.KEY_UNCONFIRMED
                assertEquals(name, listOf(open), later(null))
                assertEquals(name, listOf(FindingKind.KEY_UNCONFIRMED_UPDATE), update(null))
                // The dates alone, which no phone has confirmed, do not raise it to the warning.
                assertTrue(name, open in later(null, refuted = Refuted.BY_DATES))
                assertFalse(name, FindingKind.UNTRUSTED_SYSTEM_KEY in later(null, refuted = Refuted.BY_DATES))
            }
        }
        // What came in the system image is what the phone shipped with, whatever the record says.
        val image = app(signers = listOf(leaked), isSystem = true, installer = "com.android.vending", initiating = null)
        assertEquals(emptyList<FindingKind>(), Rules.forApp(image, keys = keys.facts(image, leakedPlatform, "samsung")))
    }

    @Test
    fun takesNoInstallOverAdbForThePhonesSetup() {
        val leakedPlatform = AppSigning(listOf(leaked), emptyList(), debug = false)
        // From Android 14 on the shell is named; an installer that cleared its name from the record is too.
        for (ran in listOf(PhoneInstalls.SHELL, "com.example.files")) {
            val app = app(signers = listOf(leaked), installer = null, initiating = ran)
            assertFalse(ran, keys.facts(app, leakedPlatform, "samsung").nothingOnRecord)
            assertTrue(ran, FindingKind.UNTRUSTED_SYSTEM_KEY in Rules.forApp(app, keys = keys.facts(app, leakedPlatform, "samsung")))
        }
    }

    @Test
    fun namesThePhonesOwnKeyAsAPhoneWideFinding() {
        val device = DeviceFacts(usbDebugging = false, wirelessDebugging = false, userCertificateAuthorities = emptyList(), vpnActive = false, integrity = null)
        assertEquals(listOf(FindingKind.SYSTEM_KEY_PUBLIC), Rules.forDevice(device, 202_610, KeyKind.AOSP_TEST))
        assertEquals(listOf(FindingKind.SYSTEM_KEY_LEAKED), Rules.forDevice(device, 202_610, KeyKind.LEAKED))
        assertEquals(listOf(FindingKind.SYSTEM_KEY_DEVELOPMENT), Rules.forDevice(device, 202_610, KeyKind.GOOGLE_DEV))
        assertEquals(emptyList<FindingKind>(), Rules.forDevice(device, 202_610, null))
    }

    @Test
    fun readsTheShippedData() {
        val shipped = SystemKeys.parse(File("../../data/system-keys/keys.tsv").readText())
        // The A40's platform key, on Google's 2022 list; the emulator's, Google's development key; AOSP's.
        assertEquals(KeyKind.LEAKED, shipped.kind("34df0e7a9f1cf1892e45c056b4973cd81ccf148a4050d11aea4ac5a65f900a42"))
        assertEquals(KeyKind.GOOGLE_DEV, shipped.kind("301aa3cb081134501c45f1422abc66c24224fd5ded5fdc8f17e697176fd866aa"))
        assertEquals(KeyKind.AOSP_TEST, shipped.kind("c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8"))
    }
}
