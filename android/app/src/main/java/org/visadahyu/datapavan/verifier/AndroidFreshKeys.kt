package org.visadahyu.datapavan.verifier

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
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

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
    }
}
