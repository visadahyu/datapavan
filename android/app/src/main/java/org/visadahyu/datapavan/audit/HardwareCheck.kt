package org.visadahyu.datapavan.audit

import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.security.KeyStoreException
import java.security.PublicKey
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The keystore operations the hardware check needs; AndroidKeyStore on the phone, a fake in tests. */
interface AttestationKeystore {
    /**
     * Generates a signing key under [alias] whose attestation carries [challenge], and returns its public key. With
     * [deviceProperties] (Android 12 and later), the attestation also carries the device's brand, device, product,
     * manufacturer and model, which the secure hardware compares with its factory copy.
     */
    fun generate(alias: String, challenge: ByteArray, deviceProperties: Boolean = false): PublicKey

    /** The certificate chain of the key under [alias], leaf first; empty when there is none. */
    fun chain(alias: String): List<X509Certificate>

    fun aliases(): List<String>

    fun delete(alias: String)
}

/**
 * What the keystore said about a failure, on Android 13 and later (android.security.KeyStoreException): its
 * public error code and its retry policy.
 */
data class KeystoreError(val code: Int, val retryPolicy: Int)

/**
 * What the second key gave (the identity unit, ADR 0056), for the lab's record alone: [outcome], a [ModelCheck]'s
 * name; [codes], the keystore's numeric error codes among a failure's causes (Android 13 and later); [kept], the
 * name of what the check returned. Nothing of an exception's text: on Android 17 the keystore's message echoes the
 * IDs the system sent, the challenge and the package.
 */
class ModelSeen(val outcome: String, val codes: List<Int>, val kept: String)

/**
 * What one hardware check saw, for the lab's record that debug builds alone keep (AttestationLab, ADR 0040): the
 * certificates are public data, and nothing else of the phone is in it.
 */
class AttestationSeen(
    /** The result: an [AttestationTrust]'s name, or why there is none. */
    val verdict: String,
    /** The chain check's verdict, before the challenge is compared; null when there was none. */
    val chainTrust: AttestationTrust?,
    /** The weaker of the attestation's and KeyMint's security levels, as the parser reads them; null when not read. */
    val securityLevel: Int?,
    /** The certificate chain, leaf first, as the keystore gave it; empty when it gave none. */
    val chain: List<X509Certificate>,
    /** What the second key gave, where it ran; its chain is not kept. */
    val ids: ModelSeen? = null,
)

/**
 * The hardware check: creates a throwaway key with a fresh random challenge, checks its certificate chain
 * ([AttestationChain]), decodes the leaf's KeyDescription with [parse] (the parsers' isolated process on the
 * phone), compares its challenge with the one sent ([AttestationChain.verdict]), and deletes the key again.
 *
 * Then, on Android 12 and later and only where that answer is confirmed (Google's root, secure hardware), a
 * second throwaway key the same way, with the device's properties ([ModelCheck], the identity unit, ADR 0056): a
 * model "confirmed" under any other root or in software would be the system's word. Its failures never reach
 * [failure] and cannot change the first answer; nothing reads an exception's message.
 *
 * One check runs at a time in the process, each under an alias of its own. Before both, a configuration change
 * that recreated the screen during a check could start a second one under the same alias: it could read the
 * first check's chain, whose challenge and key are not its own, and call a sound phone's check tampered with,
 * or have its key deleted by the first and call the check failed.
 */
class HardwareCheck(
    private val keystore: AttestationKeystore,
    /** The chain check; loading it reads the data pack, which can fail. */
    private val chains: () -> AttestationChain,
    /** Decodes a KeyDescription extension; null when it is malformed. */
    private val parse: (ByteArray) -> AttestationFields?,
    /** Fills the challenge with random bytes. */
    private val random: (ByteArray) -> Unit,
    /** The phone's date. */
    private val now: () -> Date,
    /** What a failure of the keystore, the data pack or the parsers' process means. */
    private val failure: (Exception) -> IntegrityFailure,
    /**
     * Told what each check saw: AttestationLab's record in debug builds when the lab turns it on, nothing
     * otherwise. Whatever it does, it cannot change the check's result ([tell]).
     */
    private val lab: (AttestationSeen) -> Unit = {},
    /** The Android version (`Build.VERSION.SDK_INT`): device properties need Android 12 (API 31). */
    private val sdk: Int,
    /** The keystore's numeric error codes among a failure's causes, for the lab's record alone. */
    private val codes: (Exception) -> List<Int> = { emptyList() },
    /**
     * Whether the lab's record asks for the second key also where the first answer is not confirmed (debug builds
     * with AttestationLab's switch on): its result is recorded and not used, the check returning [ModelCheck.NotRun]
     * as a release build does.
     */
    private val labModel: Boolean = false,
) {
    /** The check's result: the attestation's decoded state, or why there is none. */
    fun run(): IntegrityResult = synchronized(LOCK) {
        sweep()
        val alias = "$ALIAS_PREFIX-${UUID.randomUUID()}"
        var chain = emptyList<X509Certificate>()
        var seen: AttestationSeen? = null
        var loaded: AttestationChain? = null
        val first = try {
            check(alias, { chain = it }, { seen = it }, { loaded = it })
        } catch (error: Exception) {
            // Every failure of the keystore, the data pack or the parsers' process ends the check the same way:
            // without a result, and with what it most likely means.
            val meaning = failure(error)
            seen = AttestationSeen("failed: $meaning (${error.javaClass.simpleName})", null, null, chain)
            IntegrityResult(failure = meaning)
        } finally {
            delete(alias)
        }
        val (model, ids) = model(first, loaded)
        seen?.let { tell(lab, AttestationSeen(it.verdict, it.chainTrust, it.securityLevel, it.chain, ids)) }
        first.copy(model = model)
    }

    /**
     * The second key's result for the first answer [first]: [ModelCheck.Unavailable] before Android 12,
     * [ModelCheck.NotRun] where [first] is not confirmed, else what [secondKey] gives; and what the lab's record
     * keeps of it, where the key ran.
     */
    private fun model(first: IntegrityResult, loaded: AttestationChain?): Pair<ModelCheck, ModelSeen?> {
        if (sdk < ANDROID_12) return ModelCheck.Unavailable to null
        val integrity = first.integrity
        val confirmed = integrity != null && integrity.trust == AttestationTrust.GOOGLE_ROOT && integrity.securityLevel in 1..2
        if (!confirmed && !labModel) return ModelCheck.NotRun to null
        val (outcome, errors) = secondKey(loaded)
        val kept = if (confirmed) outcome else ModelCheck.NotRun
        return kept to ModelSeen(outcome.name, errors, kept.name)
    }

    /**
     * The second key: P-256, a fresh challenge of its own, the device's properties, under an alias of the same
     * prefix (so that [sweep] removes a leftover), deleted after. [ModelCheck.Confirmed] only when its chain leads to
     * Google's root, answers its own challenge, at a hardware level, from KeyMint ([KEYMINT_ATTESTATION]), with the
     * manufacturer and model in the list the hardware enforces; [ModelCheck.NotConfirmed] for anything else, an
     * exception included ("not offered", "not provisioned" and "the system sent other values" fail alike). Returns the
     * keystore's codes of a failure too.
     */
    private fun secondKey(loaded: AttestationChain?): Pair<ModelCheck, List<Int>> {
        val alias = "$ALIAS_PREFIX-${UUID.randomUUID()}"
        return try {
            val challenge = ByteArray(CHALLENGE_BYTES).also(random)
            val key = keystore.generate(alias, challenge, deviceProperties = true)
            val chain = keystore.chain(alias)
            val trust = (loaded ?: chains()).trust(chain, key, now())
            val fields = chain.firstOrNull()?.getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID)
                ?.takeIf { trust != AttestationTrust.FORGED }?.let(parse)
            val verdict = fields?.let { AttestationChain.verdict(trust, it.challenge, challenge) }
            val manufacturer = fields?.manufacturer
            val model = fields?.model
            val confirmed = verdict == AttestationTrust.GOOGLE_ROOT && fields.securityLevel in 1..2 &&
                fields.attestationVersion >= KEYMINT_ATTESTATION
            (if (confirmed && manufacturer != null && model != null) ModelCheck.Confirmed(manufacturer, model) else ModelCheck.NotConfirmed) to emptyList()
        } catch (error: Exception) {
            ModelCheck.NotConfirmed to try {
                codes(error)
            } catch (_: Exception) {
                emptyList()
            }
        } finally {
            delete(alias)
        }
    }

    private fun check(
        alias: String,
        given: (List<X509Certificate>) -> Unit,
        record: (AttestationSeen) -> Unit,
        load: (AttestationChain) -> Unit,
    ): IntegrityResult {
        val challenge = ByteArray(CHALLENGE_BYTES).also(random)
        val key = keystore.generate(alias, challenge)
        val chain = keystore.chain(alias).also(given)
        val chains = chains().also(load)
        val trust = chains.trust(chain, key, now())
        val seen = { verdict: String, level: Int? -> record(AttestationSeen(verdict, trust, level, chain)) }
        // Nothing a forged attestation says is used, so it is not even decoded.
        if (trust == AttestationTrust.FORGED) {
            seen(trust.name, null)
            return IntegrityResult(Integrity.forged())
        }
        val extension = chain.firstOrNull()?.getExtensionValue(AttestationChain.KEY_DESCRIPTION_OID)
        val fields = extension?.let(parse)
        if (fields == null) {
            seen(if (extension == null) "failed: no attestation" else "failed: attestation unreadable", null)
            return IntegrityResult(failure = IntegrityFailure.FAILED)
        }
        val verdict = AttestationChain.verdict(trust, fields.challenge, challenge)
        seen(verdict.name, fields.securityLevel)
        return IntegrityResult(
            Integrity(
                securityLevel = fields.securityLevel,
                deviceLocked = fields.deviceLocked,
                verifiedBoot = fields.verifiedBoot,
                osPatchLevel = fields.osPatchLevel,
                trust = verdict,
                verifiedBootKey = fields.verifiedBootKey?.joinToString("") { "%02x".format(Locale.ROOT, it) },
                vendorPatchLevel = fields.vendorPatchLevel,
                revocationListDate = chains.revocationListDate,
            ),
        )
    }

    /** Deletes the keys of checks that did not finish, as when the app was killed during one. */
    private fun sweep() {
        val leftovers = try {
            keystore.aliases().filter { it == ALIAS_PREFIX || it.startsWith("$ALIAS_PREFIX-") }
        } catch (_: Exception) {
            emptyList()
        }
        leftovers.forEach(::delete)
    }

    private fun delete(alias: String) {
        try {
            keystore.delete(alias)
        } catch (_: Exception) {
            // Nothing to clean up, or a keystore that fails: the next check sweeps it.
        }
    }

    companion object {
        /** The aliases of the check's keys start with this; the bare prefix is the alias of earlier versions. */
        const val ALIAS_PREFIX = org.visadahyu.datapavan.safety.Stores.ATTESTATION_KEY_PREFIX
        const val CHALLENGE_BYTES = 16

        /** API 31: device properties in an attestation (`setDevicePropertiesAttestationIncluded`). */
        private const val ANDROID_12 = 31

        /**
         * KeyMint's first attestation version (KeyMint 1 writes 100). Below it, on Keymaster 3 and 4 (versions 3 and
         * 4), whether the attested IDs were compared with a factory copy is the maker's, since VTS's mismatch checks
         * are KeyMint's, and the IDs may be the values the framework sent, echoed: such an answer "could not confirm"
         * (ADR 0056, decision 2; the identity unit's review, m4).
         */
        internal const val KEYMINT_ATTESTATION = 100L

        /** One check at a time in the process, whichever screen asked for it. */
        private val LOCK = Any()

        /**
         * What a failed check means, from what the keystore said about it: on Android 13 and later its errors
         * carry a code and a retry policy ([KeystoreError]; AOSP's KeyStoreException.getRetryPolicy), and before,
         * nothing, so that every failure there is [IntegrityFailure.FAILED]. In this order:
         * - the keys unavailable, never to try again: Google's provisioning server refused this phone keys for
         *   good ([IntegrityFailure.KEYS_REFUSED]), as for a phone its maker did not register, which no
         *   connection mends;
         * - any other error never to try again: a failure, whatever the others say;
         * - the keys unavailable, or a system update needed, until after the next reboot: Google gives keys only
         *   once a system update is installed ([IntegrityFailure.UPDATE_REQUIRED], Android 14 and later);
         * - try again once online, or the keys unavailable for now: waiting for Google
         *   ([IntegrityFailure.KEYS_UNAVAILABLE]), as where a network blocks Google;
         * - anything else is a failure.
         */
        @SuppressLint("InlinedApi") // Constants, read on Android 13 and later only, where the errors carry them.
        fun failureOf(errors: Sequence<KeystoreError>): IntegrityFailure {
            val policies = errors.toList()
            val keys = { error: KeystoreError -> error.code == KeyStoreException.ERROR_ATTESTATION_KEYS_UNAVAILABLE }
            val never = { error: KeystoreError -> error.retryPolicy == KeyStoreException.RETRY_NEVER }
            return when {
                policies.any { keys(it) && never(it) } -> IntegrityFailure.KEYS_REFUSED
                policies.any(never) -> IntegrityFailure.FAILED
                policies.any {
                    it.retryPolicy == KeyStoreException.RETRY_AFTER_NEXT_REBOOT &&
                        (keys(it) || it.code == ERROR_DEVICE_REQUIRES_UPGRADE_FOR_ATTESTATION)
                } -> IntegrityFailure.UPDATE_REQUIRED
                policies.any {
                    it.retryPolicy == KeyStoreException.RETRY_WHEN_CONNECTIVITY_AVAILABLE ||
                        (keys(it) && it.retryPolicy == KeyStoreException.RETRY_WITH_EXPONENTIAL_BACKOFF)
                } -> IntegrityFailure.KEYS_UNAVAILABLE
                else -> IntegrityFailure.FAILED
            }
        }

        /**
         * Tells [lab] what a check saw, so that nothing it does, a throw included, changes the check's result: the
         * record is for the lab, and a debug build's check must answer as a release build's does.
         */
        fun tell(lab: (AttestationSeen) -> Unit, seen: AttestationSeen) {
            try {
                lab(seen)
            } catch (_: Exception) {
                // The record failed; the check's result stands.
            }
        }

        /** How far down an exception's causes to look; the keystore's errors are one to three deep. */
        const val MAX_CAUSES = 8

        /**
         * The keystore's errors among [error]'s causes, outermost first, as [read] (KeyStoreException's code and
         * retry policy on Android 13 and later) finds them: on Android 13, generateKeyPair throws a
         * ProviderException whose cause is the KeyStoreException, which may wrap another.
         */
        fun keystoreErrors(error: Throwable, read: (Throwable) -> KeystoreError?): Sequence<KeystoreError> =
            generateSequence(error) { it.cause }.take(MAX_CAUSES).mapNotNull(read)

        /**
         * KeyStoreException's code for "this device requires a software upgrade to use the key provisioning
         * server", hidden from the public API but returned by getNumericErrorCode (AOSP, Android 14 and later).
         */
        private const val ERROR_DEVICE_REQUIRES_UPGRADE_FOR_ATTESTATION = 17

        /**
         * Whether the phone declares secure hardware for its keys, as [declares] (the package manager) answers
         * for a system feature: a keystore backed by a trusted environment (a feature of Android 12 and later)
         * or a secure chip (Android 9 and later).
         */
        @SuppressLint("InlinedApi") // Feature names; an older system just does not declare the newer one.
        fun declaresHardware(declares: (String) -> Boolean): Boolean =
            declares(PackageManager.FEATURE_HARDWARE_KEYSTORE) || declares(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
    }
}
