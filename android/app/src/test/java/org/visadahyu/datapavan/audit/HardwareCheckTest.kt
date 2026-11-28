package org.visadahyu.datapavan.audit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The hardware check's wiring, with a keystore that answers with real phones' chains from Google's test data and
 * a parser that answers with what the test says, so that what DeviceCollector runs is tested without a phone.
 */
class HardwareCheckTest {
    private fun corpus(path: String): List<X509Certificate> =
        File("../../core/engine/testdata/keyattestation/$path").inputStream().use { input ->
            CertificateFactory.getInstance("X.509").generateCertificates(input).map { it as X509Certificate }
        }

    private val google = File("../../data/attestation/google-roots.pem").inputStream().use { roots ->
        AttestationChain.load(roots, "".byteInputStream(), "retrieved: 2026-10-29T15:10:29Z\n".byteInputStream())
    }

    private val sony = corpus("sony-xperia10-iii/sdk33/TEE_EC.pem")
    private val walleye = corpus("walleye/sdk27/TEE_EC_NONE.pem")
    private val validDate = Date(maxOf(sony[1].notBefore.time, walleye[1].notBefore.time) + 60_000)

    /** A keystore that hands out [chains] in turn, one per key, and remembers each key's challenge. */
    private open inner class FakeKeystore(vararg chains: List<X509Certificate>) : AttestationKeystore {
        private val queue = ArrayDeque(chains.toList())
        val keys = mutableMapOf<String, Pair<List<X509Certificate>, ByteArray>>()
        val generated = mutableListOf<String>()
        /** Whether each key in [generated], in turn, asked for the device's properties. */
        val properties = mutableListOf<Boolean>()
        val challenges = mutableListOf<ByteArray>()
        val deleted = mutableListOf<String>()

        override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey = synchronized(this) {
            val chain = queue.removeFirst().also { queue.addLast(it) }
            keys[alias] = chain to challenge.copyOf()
            generated += alias
            properties += deviceProperties
            challenges += challenge.copyOf()
            chain.first().publicKey
        }

        override fun chain(alias: String) = synchronized(this) { keys[alias]?.first.orEmpty() }

        override fun aliases() = synchronized(this) { keys.keys.toList() }

        override fun delete(alias: String) = synchronized(this) {
            keys.remove(alias)
            deleted += alias
            Unit
        }

        /** The challenge the key whose leaf has [extension] was generated with. */
        fun challengeOf(extension: ByteArray): ByteArray? = synchronized(this) {
            keys.values.firstOrNull { (chain, _) ->
                chain.first().getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID).contentEquals(extension)
            }?.second
        }
    }

    /**
     * What the parsers' process decodes from the corpus's leaves: a locked, verified TEE, with [challenge], and the
     * Xperia 10 III's maker and model when [ids], at attestation [version]: KeyMint 3's 300 by default, so that a
     * second key's answer is one that can confirm (the Xperia's own leaf is Keymaster 4's version 3, which cannot).
     */
    private fun fields(challenge: ByteArray, ids: Boolean = false, level: Int = 1, version: Long = 300) = AttestationFields(
        attestationVersion = version, securityLevel = level, deviceLocked = true, verifiedBoot = 0, osVersion = 130_000,
        osPatchLevel = 202_307, vendorPatchLevel = 202_307, bootPatchLevel = 202_307, challenge = challenge,
        verifiedBootKey = byteArrayOf(1, 2), verifiedBootHash = null,
        brand = "docomo".takeIf { ids }, device = "SO-52B".takeIf { ids }, product = "SO-52B".takeIf { ids },
        manufacturer = "Sony".takeIf { ids }, model = "SO-52B".takeIf { ids },
    )

    /** The parsers' answer for a key of [keystore]: [fields] at [version], with the IDs when the key asked for them. */
    private fun answer(keystore: FakeKeystore, ids: Boolean = true, version: Long = 300) = { extension: ByteArray ->
        keystore.challengeOf(extension)?.let { fields(it, ids = ids && keystore.properties.lastOrNull() == true, version = version) }
    }

    private fun check(
        keystore: FakeKeystore,
        parse: (ByteArray) -> AttestationFields? = { extension -> keystore.challengeOf(extension)?.let(::fields) },
        failure: (Exception) -> IntegrityFailure = { IntegrityFailure.FAILED },
        random: (ByteArray) -> Unit = { bytes -> bytes.fill(7) },
        lab: (AttestationSeen) -> Unit = {},
        chains: () -> AttestationChain = { google },
        sdk: Int = 30,
        codes: (Exception) -> List<Int> = { emptyList() },
        labModel: Boolean = false,
    ) = HardwareCheck(
        keystore = keystore,
        chains = chains,
        parse = parse,
        random = random,
        now = { validDate },
        failure = failure,
        lab = lab,
        sdk = sdk,
        codes = codes,
        labModel = labModel,
    )

    @Test
    fun `a sound phone's check is trusted, and its key is deleted`() {
        val keystore = FakeKeystore(sony)
        val result = check(keystore).run()
        assertEquals(AttestationTrust.GOOGLE_ROOT, result.integrity?.trust)
        assertEquals(true, result.integrity?.deviceLocked)
        assertEquals("0102", result.integrity?.verifiedBootKey)
        assertEquals(java.time.LocalDate.of(2026, 10, 29), result.integrity?.revocationListDate)
        assertNull(result.failure)
        assertEquals(keystore.generated, keystore.deleted)
        assertTrue(keystore.aliases().isEmpty())
    }

    @Test
    fun `each check sends sixteen fresh random bytes as its challenge`() {
        val keystore = FakeKeystore(sony)
        var draws = 0
        val random = { bytes: ByteArray -> draws++; bytes.indices.forEach { bytes[it] = (draws * 32 + it).toByte() } }
        check(keystore, random = random).run()
        check(keystore, random = random).run()
        assertEquals(2, draws)
        assertArrayEquals(ByteArray(HardwareCheck.CHALLENGE_BYTES) { (32 + it).toByte() }, keystore.challenges[0])
        assertArrayEquals(ByteArray(HardwareCheck.CHALLENGE_BYTES) { (64 + it).toByte() }, keystore.challenges[1])
        assertEquals(16, HardwareCheck.CHALLENGE_BYTES)
    }

    @Test
    fun `each check tells the lab record what it saw, once`() {
        val seen = mutableListOf<AttestationSeen>()
        val keystore = FakeKeystore(sony)
        check(keystore, lab = { seen += it }).run()
        assertEquals(listOf("GOOGLE_ROOT"), seen.map { it.verdict })
        assertEquals(AttestationTrust.GOOGLE_ROOT, seen.single().chainTrust)
        assertEquals(1, seen.single().securityLevel)
        assertEquals(sony, seen.single().chain)
        // Another challenge: the chain is Google's, the verdict is not.
        seen.clear()
        check(FakeKeystore(sony), parse = { fields("another challenge".toByteArray()) }, lab = { seen += it }).run()
        assertEquals(listOf("FORGED" to AttestationTrust.GOOGLE_ROOT), seen.map { it.verdict to it.chainTrust })
        // A forged chain, an unreadable attestation and a failing keystore.
        seen.clear()
        check(FakeKeystore(listOf(sony[0]) + sony), lab = { seen += it }).run()
        check(FakeKeystore(sony), parse = { null }, lab = { seen += it }).run()
        check(FakeKeystore(sony.drop(1)), lab = { seen += it }).run()
        val failing = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey = throw IllegalStateException("keystore")
        }
        check(failing, lab = { seen += it }).run()
        assertEquals(
            listOf("FORGED", "failed: attestation unreadable", "failed: no attestation", "failed: FAILED (IllegalStateException)"),
            seen.map { it.verdict },
        )
        assertEquals(listOf(sony.size + 1, sony.size, sony.size - 1, 0), seen.map { it.chain.size })
        assertEquals(listOf(null, null, null, null), seen.map { it.securityLevel })
    }

    @Test
    fun `a check that fails after the keystore answered is recorded with the chain it gave`() {
        // The data pack cannot be read, or the parsers' process fails: the chain is the keystore's, whole.
        val seen = mutableListOf<AttestationSeen>()
        val noData = check(FakeKeystore(sony), lab = { seen += it }, chains = { throw java.io.IOException("data pack") }).run()
        assertEquals(IntegrityFailure.FAILED, noData.failure)
        val noParser = check(FakeKeystore(sony), lab = { seen += it }, parse = { throw IllegalStateException("parsers") }).run()
        assertEquals(IntegrityFailure.FAILED, noParser.failure)
        assertEquals(listOf("failed: FAILED (IOException)", "failed: FAILED (IllegalStateException)"), seen.map { it.verdict })
        assertEquals(listOf(sony, sony), seen.map { it.chain })
    }

    @Test
    fun `the lab record cannot change the check's result`() {
        val throwing = { _: AttestationSeen -> throw IllegalStateException("record") }
        val sound = check(FakeKeystore(sony), lab = throwing).run()
        assertEquals(AttestationTrust.GOOGLE_ROOT, sound.integrity?.trust)
        assertNull(sound.failure)
        val failing = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey = throw IllegalStateException("keystore")
        }
        // A record that throws while a failure is told does not escape the check either.
        assertEquals(IntegrityFailure.FAILED, check(failing, lab = throwing).run().failure)
        HardwareCheck.tell(throwing, AttestationSeen("x", null, null, emptyList()))
    }

    @Test
    fun `an answer to another challenge is forged`() {
        val keystore = FakeKeystore(sony)
        val result = check(keystore, parse = { fields("another challenge".toByteArray()) }).run()
        assertEquals(AttestationTrust.FORGED, result.integrity?.trust)
    }

    @Test
    fun `a forged chain is not even decoded`() {
        // A certificate below the leaf, carrying an extension of its own.
        val keystore = FakeKeystore(listOf(sony[0]) + sony)
        var decoded = false
        val result = check(keystore, parse = { decoded = true; null }).run()
        assertEquals(Integrity.forged(), result.integrity)
        assertFalse(decoded)
    }

    @Test
    fun `no extension, an unreadable one, or a failing keystore is a failed check`() {
        assertEquals(IntegrityFailure.FAILED, check(FakeKeystore(sony.drop(1))).run().failure)
        assertEquals(IntegrityFailure.FAILED, check(FakeKeystore(sony), parse = { null }).run().failure)
        val failing = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey = throw IllegalStateException("keystore")
        }
        var seen: Exception? = null
        val result = check(failing, failure = { seen = it; IntegrityFailure.FAILED }).run()
        assertEquals(IntegrityFailure.FAILED, result.failure)
        assertEquals("keystore", seen?.message)
    }

    @Test
    fun `a check waits for Google only where the keystore says it can be mended by reaching Google`() {
        // android.security.KeyStoreException's values: the codes ERROR_ATTESTATION_KEYS_UNAVAILABLE (16) and, hidden,
        // ERROR_DEVICE_REQUIRES_UPGRADE_FOR_ATTESTATION (17), and the retry policies never, with backoff, when
        // online again, and after the next reboot.
        val keysUnavailable = 16
        val upgradeRequired = 17
        val never = 1
        val backoff = 2
        val online = 3
        val reboot = 4
        val other = 4_000
        fun failure(vararg errors: KeystoreError) = HardwareCheck.failureOf(errors.asSequence())
        // No key until the phone reaches Google's provisioning server, or the server could not be reached.
        assertEquals(IntegrityFailure.KEYS_UNAVAILABLE, failure(KeystoreError(keysUnavailable, online)))
        assertEquals(IntegrityFailure.KEYS_UNAVAILABLE, failure(KeystoreError(keysUnavailable, backoff)))
        assertEquals(IntegrityFailure.KEYS_UNAVAILABLE, failure(KeystoreError(other, online)))
        // Google's server refused this phone for good (RKP_SERVER_REFUSED_ISSUANCE, OUT_OF_KEYS_PERMANENT_ERROR):
        // no connection mends it, so it is not called waiting, but told as a refusal.
        assertEquals(IntegrityFailure.KEYS_REFUSED, failure(KeystoreError(keysUnavailable, never)))
        // Keys only after a system update and a restart (OUT_OF_KEYS_REQUIRES_SYSTEM_UPGRADE, and
        // RKP_FETCHING_PENDING_SOFTWARE_REBOOT).
        assertEquals(IntegrityFailure.UPDATE_REQUIRED, failure(KeystoreError(upgradeRequired, reboot)))
        assertEquals(IntegrityFailure.UPDATE_REQUIRED, failure(KeystoreError(keysUnavailable, reboot)))
        // Anything else is a failure: other errors, whatever their policy.
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(other, reboot)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(other, backoff)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(other, never)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(upgradeRequired, never)))
        // A refusal for good anywhere among the causes decides, whatever the others say: the keys' own refusal
        // over every other answer, and any other error's over a wait.
        assertEquals(IntegrityFailure.KEYS_REFUSED, failure(KeystoreError(keysUnavailable, online), KeystoreError(keysUnavailable, never)))
        assertEquals(IntegrityFailure.KEYS_REFUSED, failure(KeystoreError(keysUnavailable, never), KeystoreError(keysUnavailable, online)))
        assertEquals(IntegrityFailure.KEYS_REFUSED, failure(KeystoreError(other, never), KeystoreError(keysUnavailable, never)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(other, never), KeystoreError(keysUnavailable, online)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(keysUnavailable, online), KeystoreError(other, never)))
        assertEquals(IntegrityFailure.FAILED, failure(KeystoreError(other, never), KeystoreError(upgradeRequired, reboot)))
        // A system update outranks a wait; an error that names neither changes nothing.
        assertEquals(IntegrityFailure.UPDATE_REQUIRED, failure(KeystoreError(keysUnavailable, online), KeystoreError(upgradeRequired, reboot)))
        assertEquals(IntegrityFailure.KEYS_UNAVAILABLE, failure(KeystoreError(other, reboot), KeystoreError(keysUnavailable, online)))
        assertEquals(IntegrityFailure.FAILED, failure())
    }

    @Test
    fun `secure hardware is what the package manager declares, of either kind`() {
        val declared = { features: Set<String> -> HardwareCheck.declaresHardware { it in features } }
        assertTrue(declared(setOf("android.hardware.hardware_keystore")))
        assertTrue(declared(setOf("android.hardware.strongbox_keystore")))
        assertTrue(declared(setOf("android.hardware.hardware_keystore", "android.hardware.strongbox_keystore")))
        assertFalse(declared(emptySet()))
        assertFalse(declared(setOf("android.hardware.keystore.app_attest_key", "android.software.device_id_attestation")))
    }

    @Test
    fun `each check has an alias of its own, and leftovers are swept`() {
        val keystore = FakeKeystore(sony)
        keystore.keys[HardwareCheck.ALIAS_PREFIX] = sony to ByteArray(0)
        keystore.keys["${HardwareCheck.ALIAS_PREFIX}-left-by-a-killed-check"] = sony to ByteArray(0)
        keystore.keys["another app's key"] = sony to ByteArray(0)
        // Only the check's own aliases: not another key whose name merely starts alike.
        keystore.keys["${HardwareCheck.ALIAS_PREFIX}s-of-another-feature"] = sony to ByteArray(0)
        check(keystore).run()
        check(keystore).run()
        assertEquals(2, keystore.generated.toSet().size)
        assertTrue(keystore.generated.all { it.startsWith("${HardwareCheck.ALIAS_PREFIX}-") })
        assertEquals(listOf("another app's key", "${HardwareCheck.ALIAS_PREFIX}s-of-another-feature"), keystore.aliases())
    }

    @Test
    fun `two checks at once do not read each other's keys`() {
        // A configuration change can start a second check while the first still waits on the keystore. Each
        // key here gets another phone's chain, so a check that read the other's would see a key and a challenge
        // that are not its own, and call a sound phone's check forged.
        val inside = AtomicInteger()
        var most = 0
        val second = CountDownLatch(1)
        val keystore = object : FakeKeystore(sony, walleye) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey {
                val now = inside.incrementAndGet()
                synchronized(this) { most = maxOf(most, now) }
                // The first waits for the second; with one check at a time, the second never comes, and the
                // first goes on after the wait.
                if (generated.isEmpty()) second.await(500, TimeUnit.MILLISECONDS) else second.countDown()
                try {
                    return super.generate(alias, challenge, deviceProperties)
                } finally {
                    inside.decrementAndGet()
                }
            }
        }
        val found = mutableListOf<IntegrityResult>()
        // On Android 12, so that each check makes its second key too, under the same lock.
        val threads = List(2) { Thread { check(keystore, sdk = 31).run().also { synchronized(found) { found += it } } } }
        threads.forEach(Thread::start)
        threads.forEach { it.join(5_000) }
        assertEquals(1, most)
        assertEquals(listOf(AttestationTrust.GOOGLE_ROOT, AttestationTrust.GOOGLE_ROOT), found.map { it.integrity?.trust })
        assertEquals(4, keystore.generated.size)
    }

    private val otherPhone = corpus("../emulator/sdk35.pem")

    @Test
    fun `the second key confirms the maker and model of a confirmed hardware answer`() {
        val keystore = FakeKeystore(sony)
        val result = check(keystore, parse = answer(keystore), sdk = 31).run()
        assertEquals(ModelCheck.Confirmed("Sony", "SO-52B"), result.model)
        assertEquals(AttestationTrust.GOOGLE_ROOT, result.integrity?.trust)
        assertEquals(listOf(false, true), keystore.properties)
        // A fresh challenge of its own, under an alias of the check's prefix, and both keys deleted.
        assertEquals(2, keystore.challenges.size)
        assertTrue(keystore.generated.all { it.startsWith("${HardwareCheck.ALIAS_PREFIX}-") })
        assertEquals(2, keystore.generated.toSet().size)
        assertEquals(keystore.generated, keystore.deleted)
        assertTrue(keystore.aliases().isEmpty())
    }

    @Test
    fun `the second key runs only on Android 12 and later after a confirmed hardware answer`() {
        // Android 11: unavailable, no second key.
        FakeKeystore(sony).let { keystore ->
            assertEquals(ModelCheck.Unavailable, check(keystore, parse = answer(keystore), sdk = 30).run().model)
            assertEquals(listOf(false), keystore.properties)
        }
        // A software answer, a forged one, a failed check: not run.
        FakeKeystore(sony).let { keystore ->
            val software = { extension: ByteArray -> keystore.challengeOf(extension)?.let { fields(it, level = 0) } }
            assertEquals(ModelCheck.NotRun, check(keystore, parse = software, sdk = 31).run().model)
            assertEquals(listOf(false), keystore.properties)
        }
        FakeKeystore(listOf(sony[0]) + sony).let { keystore ->
            assertEquals(ModelCheck.NotRun, check(keystore, parse = answer(keystore), sdk = 31).run().model)
            assertEquals(listOf(false), keystore.properties)
        }
        val failing = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey = throw IllegalStateException("keystore")
        }
        assertEquals(ModelCheck.NotRun, check(failing, sdk = 31).run().model)
        assertTrue(failing.generated.isEmpty())
    }

    @Test
    fun `a second key that fails leaves the first answer as it was and keeps nothing of the exception`() {
        val marker = "MARKER-brand=google model=Pixel challenge=0011"
        val keystore = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey {
                if (deviceProperties) {
                    generated += alias
                    throw java.security.ProviderException("Failed", IllegalStateException(marker))
                }
                return super.generate(alias, challenge, false)
            }
        }
        val seen = mutableListOf<AttestationSeen>()
        val result = check(keystore, parse = answer(keystore), sdk = 31, lab = { seen += it }, codes = { listOf(8) }).run()
        val alone = FakeKeystore(sony).let { check(it, parse = answer(it), sdk = 30).run() }
        assertEquals(alone.integrity, result.integrity)
        assertNull(result.failure)
        assertEquals(ModelCheck.NotConfirmed, result.model)
        // Both keys deleted, the second also though it threw.
        assertEquals(keystore.generated, keystore.deleted)
        assertEquals(2, keystore.deleted.size)
        val ids = seen.single().ids
        assertEquals(listOf("NotConfirmed", "NotConfirmed"), listOf(ids?.outcome, ids?.kept))
        assertEquals(listOf(8), ids?.codes)
        val record = listOf(seen.single().verdict, ids?.outcome, ids?.kept, ids?.codes.toString())
        assertTrue(record.none { it.orEmpty().contains("MARKER") || it.orEmpty().contains("Pixel") })
    }

    @Test
    fun `a second answer that the hardware does not confirm is not confirmed`() {
        // The second key's chain forged, under another root, answering another challenge, in software, or
        // without the manufacturer or the model.
        fun second(chain: List<X509Certificate>, parse: (FakeKeystore) -> (ByteArray) -> AttestationFields?): ModelCheck {
            val keystore = FakeKeystore(sony, chain)
            return check(keystore, parse = parse(keystore), sdk = 31).run().model
        }
        assertEquals(ModelCheck.NotConfirmed, second(listOf(sony[0]) + sony, ::answer))
        assertEquals(ModelCheck.NotConfirmed, second(otherPhone, ::answer))
        val another = { keystore: FakeKeystore ->
            { extension: ByteArray ->
                keystore.challengeOf(extension)?.let { if (keystore.properties.last()) fields("another".toByteArray(), ids = true) else fields(it) }
            }
        }
        assertEquals(ModelCheck.NotConfirmed, second(sony, another))
        val software = { keystore: FakeKeystore ->
            { extension: ByteArray ->
                keystore.challengeOf(extension)?.let { fields(it, ids = keystore.properties.last(), level = if (keystore.properties.last()) 0 else 1) }
            }
        }
        assertEquals(ModelCheck.NotConfirmed, second(sony, software))
        for (drop in listOf("manufacturer", "model")) {
            val without = { keystore: FakeKeystore ->
                { extension: ByteArray ->
                    keystore.challengeOf(extension)?.let { challenge ->
                        val full = fields(challenge, ids = keystore.properties.last())
                        AttestationFields(
                            full.attestationVersion, full.securityLevel, full.deviceLocked, full.verifiedBoot, full.osVersion,
                            full.osPatchLevel, full.vendorPatchLevel, full.bootPatchLevel, full.challenge, full.verifiedBootKey,
                            full.verifiedBootHash, full.brand, full.device, full.product,
                            manufacturer = full.manufacturer.takeIf { drop != "manufacturer" },
                            model = full.model.takeIf { drop != "model" },
                        )
                    }
                }
            }
            assertEquals(drop, ModelCheck.NotConfirmed, second(sony, without))
        }
        // And the positive case through the same path.
        assertEquals(ModelCheck.Confirmed("Sony", "SO-52B"), second(sony, ::answer))
    }

    @Test
    fun `only KeyMint's attestation confirms the maker and model, never Keymaster's`() {
        // Keymaster 3 and 4 write attestation versions 3 and 4, and may echo the IDs the framework sent; KeyMint 1 to
        // 4 write 100 to 400 (the review's m4).
        for ((version, expected) in listOf(3L, 4L).map { it to ModelCheck.NotConfirmed } +
            listOf(100L, 200L, 300L, 400L).map { it to ModelCheck.Confirmed("Sony", "SO-52B") }
        ) {
            val keystore = FakeKeystore(sony)
            val result = check(keystore, parse = answer(keystore, version = version), sdk = 31).run()
            assertEquals("version $version", expected, result.model)
            // The first answer, whatever its version, is the same.
            assertEquals("version $version", AttestationTrust.GOOGLE_ROOT, result.integrity?.trust)
            assertEquals(keystore.generated, keystore.deleted)
        }
    }

    @Test
    fun `the lab's switch runs the second key on an unconfirmed answer for the record alone`() {
        val keystore = object : FakeKeystore(sony) {
            override fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean): PublicKey {
                if (deviceProperties) {
                    generated += alias
                    throw java.security.ProviderException("Unable to attest device ids")
                }
                return super.generate(alias, challenge, false)
            }
        }
        val software = { extension: ByteArray -> keystore.challengeOf(extension)?.let { fields(it, level = 0) } }
        val seen = mutableListOf<AttestationSeen>()
        val result = check(keystore, parse = software, sdk = 31, lab = { seen += it }, codes = { listOf(8) }, labModel = true).run()
        assertEquals(ModelCheck.NotRun, result.model)
        assertEquals(2, keystore.generated.size)
        assertEquals(keystore.generated, keystore.deleted)
        val ids = seen.single().ids
        assertEquals(Triple("NotConfirmed", listOf(8), "NotRun"), Triple(ids?.outcome, ids?.codes, ids?.kept))
        // Without the switch, as in a release build: no second key, nothing recorded of it.
        val plain = FakeKeystore(sony)
        seen.clear()
        check(plain, parse = { e -> plain.challengeOf(e)?.let { fields(it, level = 0) } }, sdk = 31, lab = { seen += it }).run()
        assertEquals(1, plain.generated.size)
        assertNull(seen.single().ids)
    }
}
