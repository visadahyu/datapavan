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
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate

/** AndroidKeyStore, for the answers to another phone's check: P-256 signing keys that sign nothing, each with an attestation of its own. */
class AndroidFreshKeys(context: Context) : FreshKeys {
    private val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override val hasChip = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)

    override fun make(alias: String, challenge: ByteArray, chip: Boolean, model: Boolean) {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN) // Stores: ANSWER_KEY_PREFIX
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
            .setIsStrongBoxBacked(chip)
        if (model && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) withModel(spec)
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
            initialize(spec.build())
            generateKeyPair()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun withModel(spec: KeyGenParameterSpec.Builder) {
        spec.setDevicePropertiesAttestationIncluded(true)
    }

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
