package org.visadahyu.datapavan.verifier

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import org.visadahyu.datapavan.audit.HardwareCheck
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.audit.KeystoreError
import org.visadahyu.datapavan.safety.Profile
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.X509Certificate
import java.time.LocalDate
import java.time.ZoneId

/**
 * AndroidKeyStore, for the answers to another phone's check: P-256 keys, each with an attestation of its own. The fresh ones sign nothing; the lasting ones
 * ([LastingKeys]) attest a fresh one or sign an answer, and nothing else.
 */
class AndroidFreshKeys(context: Context) : LastingKeys {
    private val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override val hasChip = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

    override val hasAttestKeys = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.packageManager.hasSystemFeature(PackageManager.FEATURE_KEYSTORE_APP_ATTEST_KEY)

    override fun make(alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) = generate(alias, KeyProperties.PURPOSE_SIGN, challenge, chip) {
        if (model && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) withModel(it)
    }

    override fun makeLasting(alias: String, challenge: ByteArray, chip: Boolean, way: Way) = generate(alias, purpose(way), challenge, chip) {}

    override fun makeUnder(lasting: String, alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) = generate(alias, KeyProperties.PURPOSE_SIGN, challenge, chip) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) throw IllegalStateException("no attest keys before Android 12")
        if (model) withModel(it)
        under(it, lasting)
    }

    private fun purpose(way: Way): Int = when {
        way == Way.SIGNS -> KeyProperties.PURPOSE_SIGN
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> KeyProperties.PURPOSE_ATTEST_KEY
        else -> throw IllegalStateException("no attest keys before Android 12")
    }

    private fun generate(alias: String, purpose: Int, challenge: ByteArray, chip: Boolean, more: (KeyGenParameterSpec.Builder) -> Unit) {
        val spec = KeyGenParameterSpec.Builder(alias, purpose) // Stores: ANSWER_KEY_PREFIX, LASTING_KEY_PREFIX
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
            .setIsStrongBoxBacked(chip)
        more(spec)
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
            initialize(spec.build())
            generateKeyPair()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun withModel(spec: KeyGenParameterSpec.Builder) {
        spec.setDevicePropertiesAttestationIncluded(true)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun under(spec: KeyGenParameterSpec.Builder, lasting: String) {
        spec.setAttestKeyAlias(lasting)
    }

    override fun sign(alias: String, bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(store.getKey(alias, null) as PrivateKey)
        update(bytes)
        sign()
    }

    override fun madeOn(alias: String): LocalDate? = store.getCreationDate(alias)?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDate()

    override fun chain(alias: String): List<X509Certificate> =
        store.getCertificateChain(alias)?.filterIsInstance<X509Certificate>().orEmpty()

    override fun aliases(): List<String> = store.aliases().toList()

    override fun delete(alias: String) = store.deleteEntry(alias)

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"

        /** What a failure of the keystore means, by the errors it carries on Android 13 and later: as the audit's own check of this phone tells it. */
        fun meaning(error: Exception): IntegrityFailure = HardwareCheck.failureOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                HardwareCheck.keystoreErrors(error) { cause ->
                    (cause as? android.security.KeyStoreException)?.let { KeystoreError(it.numericErrorCode, it.retryPolicy) }
                }
            } else {
                emptySequence()
            },
        )
    }
}

/** This phone's side of a check that another phone makes of it. Opening the keystore may fail, as a GeneralSecurityException or an IOException. */
internal fun answeringOnThisPhone(context: Context): Answering =
    Answering(AndroidFreshKeys(context), AnswerEdition.of(context.packageName), Build.VERSION.SDK_INT, AndroidFreshKeys::meaning)

/** The phones that can recognise this one. Opening the keystore may fail, as above. */
internal fun recognisersOnThisPhone(context: Context): Recognisers =
    Recognisers(AndroidFreshKeys(context), AnswerEdition.of(context.packageName), Build.VERSION.SDK_INT, { Profile.on(context) }, AndroidFreshKeys::meaning)
