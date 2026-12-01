package org.visadahyu.datapavan.network.chain

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.SealedSettings
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * The user's chain (W6): whether it is on, the tool it goes through and where its proxy answered last,
 * which apps go through it, and whether their destinations are logged. The last proxy is kept so that,
 * when the tool is stopped as the tunnel starts, the chained apps still wait instead of going directly.
 *
 * The password the network part offers for the tool's proxy is made here, once, and kept encrypted under a key in
 * the Android Keystore; it is shown to the user to set in the tool, and never logged. The rest is kept in the chain's
 * section of the network part's settings sealed under key A ([SealedSettings], W9, part 3b), never in a plain file.
 */
class ChainSettings private constructor(
    private val prefs: SharedPreferences,
    /** Whether the tool, its host and port live in memory alone: under ADR 0047's profile, or after a wipe ([Frozen]). */
    private val memoryOnly: () -> Boolean,
    /** Whether this is the wipe's frozen copy, whose password was opened before its key went. */
    private val frozen: Boolean = false,
    /** Whether the sealed settings are open: while they are not, the password reads as none, never made anew (S1). */
    private val opened: () -> Boolean = { true },
) {
    var on: Boolean
        get() = prefs.getBoolean(ON, false)
        set(value) = prefs.edit { putBoolean(ON, value) }

    /** Every app but the tool, or only [apps]. */
    var allApps: Boolean
        get() = prefs.getBoolean(ALL_APPS, true)
        set(value) = prefs.edit { putBoolean(ALL_APPS, value) }

    /** The package names of the apps the user chose. */
    var apps: Set<String>
        get() = prefs.getStringSet(APPS, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit { putStringSet(APPS, value) }

    /** The switch "Log where apps connect through your tool, WireGuard or a proxy" as stored; read [logDestinationsInEffect]. */
    var logDestinations: Boolean
        get() = prefs.getBoolean(LOG_DESTINATIONS, false)
        set(value) = prefs.edit { putBoolean(LOG_DESTINATIONS, value) }

    /**
     * The switch's effective value, which the engine is handed and every screen draws (W9, part 3, the audit's critical
     * 1): off under ADR 0047's profile and in a wipe's frozen copy ([memoryOnly]), whatever is stored, since the
     * profile's table never shows chained flows' destinations under the chained app's row; the stored value otherwise.
     * The profile sets the stored value off as it turns on, as it does retention, and turning it off restores nothing.
     */
    val logDestinationsInEffect: Boolean get() = !memoryOnly() && logDestinations

    /**
     * Whether the chosen apps' UDP goes through the tool too (ADR 0041, decision 5). Off unless the user turns it on:
     * no tool is known to tie its UDP relay to the app that opened it, so while the relay carries the network part's
     * datagrams, any app on the phone can send through it, password or not. Off, the chain is TCP only.
     */
    var udp: Boolean
        get() = prefs.getBoolean(UDP_CHOSEN, false)
        set(value) = prefs.edit { putBoolean(UDP_CHOSEN, value) }

    /** Whether the chain carries UDP: the tool can, and the user chose it. */
    fun carriesUdp(remembered: Remembered): Boolean = remembered.udp && udp

    /**
     * The tool whose proxy answered last, and where: under ADR 0047's profile, where it answered in this process alone
     * (W9, part 1, decision 2), found again at each start.
     */
    val lastTool: Remembered?
        get() {
            if (frozen) return Frozen.frozenTool
            if (memoryOnly()) return Frozen.tool
            // With the switch turned off while the tunnel ran, the disk has no tool until it is found again: the one
            // found in this process goes on carrying the chosen apps meanwhile (W9, part 1, review N4).
            return onDisk() ?: Frozen.tool
        }

    /** The tool as the disk holds it, or null. */
    private fun onDisk(): Remembered? {
        val tool = prefs.getString(TOOL, null) ?: return null
        val host = prefs.getString(HOST, null) ?: return null
        return Remembered(tool, host, prefs.getInt(PORT, 0), prefs.getBoolean(UDP, true))
    }

    /** Where the tool's proxy is, from the tool that answered: in memory alone under the profile. */
    fun remember(found: FoundTool) {
        val remembered = Remembered(found.tool.packageName, found.host, found.port, found.tool.udp != false)
        if (frozen) {
            Frozen.frozenTool = remembered
            return
        }
        if (memoryOnly()) {
            Frozen.tool = remembered
            return
        }
        prefs.edit {
            putString(TOOL, found.tool.packageName)
            putString(HOST, found.host)
            putInt(PORT, found.port)
            putBoolean(UDP, found.tool.udp != false)
        }
    }

    /** A tool's proxy as the network part last found it. */
    data class Remembered(val packageName: String, val host: String, val port: Int, val udp: Boolean)

    /**
     * The password the network part offers for the tool's proxy, made on first use: 20 characters of letters and
     * digits, about 116 bits, with no character a keyboard or a tool's settings could mangle. Null when
     * the Keystore cannot keep it, and while the sealed settings cannot be opened, whose empty view would otherwise make
     * a new one in place of the one the user set in the tool (W9 parts 3 and 3b's review, S1).
     */
    fun password(): String? = if (frozen) Frozen.password else if (!opened()) null else try {
        prefs.getString(PASSWORD, null)?.let(::decrypt) ?: generate(PASSWORD_LENGTH).also { made ->
            // The user name is made with it, and kept beside it (W9, the threat model's fixes, M11).
            val name = generate(USER_LENGTH)
            prefs.edit {
                putString(PASSWORD, encrypt(made))
                putString(USER_NAME, encrypt(name))
            }
        }
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    /**
     * The user name the network part offers with its password for [tool]'s proxy (W9, the threat model's fixes, M11):
     * made with the password, once, 12 letters and digits, and kept beside it, sealed the same way, so that the tool's own
     * settings do not name Datapavan. A password made before this, with no name stored, keeps [USER], which the user typed
     * in the tool; Hiddify allows only its own. In a wipe's frozen copy, the name opened before its key went; null while
     * the sealed settings cannot be opened, as the password is, never made anew then (S1).
     */
    fun user(tool: String): String? = if (tool == HIDDIFY) HIDDIFY_USER else name()

    /** The user name kept beside the password, or [USER] for a password made before it ([user]), whatever the tool. */
    fun name(): String? {
        if (frozen) return Frozen.user ?: USER
        if (password() == null) return null
        return try {
            prefs.getString(USER_NAME, null)?.let(::decrypt) ?: USER
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * Turning ADR 0047's profile on (decision 3): the tool, its host and port leave the disk; the chosen apps, UDP and
     * the password stay, since the chain cannot work without them. Writes only where something is there.
     */
    fun forgetTool() {
        // Into memory first: the running tunnel goes on through the tool it found, rather than holding the chosen apps
        // with no connectivity until the tool is found again (W9, part 1, review N4).
        if (!frozen) onDisk()?.let { Frozen.tool = it }
        if (listOf(TOOL, HOST, PORT, UDP).any(prefs::contains)) {
            prefs.edit(commit = true) {
                remove(TOOL)
                remove(HOST)
                remove(PORT)
                remove(UDP)
            }
        }
    }

    private fun generate(length: Int): String {
        val random = SecureRandom()
        return String(CharArray(length) { ALPHABET[random.nextInt(ALPHABET.length)] })
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT) // Stores: CHAIN_KEY
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(password: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(password.toByteArray())
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val sealed = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        return String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES))
    }

    companion object {
        /**
         * The user name the network part offered with its password before M11 (W9, the threat model's fixes): kept for a
         * password made then, which the user typed in the tool with it. A password made since has a random name beside it.
         */
        const val USER = "datapavan"
        private const val HIDDIFY = "app.hiddify.com"

        /** Hiddify's user name, which it fixes (data/tools). */
        private const val HIDDIFY_USER = "hiddify"

        private const val ON = "on"
        private const val ALL_APPS = "all_apps"
        private const val APPS = "apps"
        private const val LOG_DESTINATIONS = "log_destinations"
        private const val TOOL = "tool"
        private const val HOST = "host"
        private const val PORT = "port"
        private const val UDP = "udp"
        private const val UDP_CHOSEN = "udp_chosen"
        private const val PASSWORD = "password"
        private const val USER_NAME = "user"
        private const val KEYSTORE = "AndroidKeyStore"
        private val KEY_ALIAS = Stores.CHAIN_KEY.name
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val IV_BYTES = 12
        private const val PASSWORD_LENGTH = 20
        private const val USER_LENGTH = 12
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

        /**
         * ADR 0047's wipe (decision 7): every setting on the disk, through the preferences, and the password's key; a
         * copy [Frozen] took for the running tunnel stays until it stops.
         */
        fun wipeDisk(context: Context) {
            val prefs = SealedSettings.of(context).section(Stores.CHAIN)
            if (prefs.all.isNotEmpty()) prefs.edit(commit = true) { clear() }
            try {
                KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
            } catch (e: GeneralSecurityException) {
                // The sweep deletes every alias after.
            } catch (e: java.io.IOException) {
                // Likewise.
            }
            Frozen.tool = null
        }

        /**
         * The chain's settings: after a wipe while the tunnel runs, the copy [Frozen] took, until it stops; else their
         * section of the sealed settings (W9, part 3b), with the tool in memory under ADR 0047's profile.
         */
        fun of(context: Context): ChainSettings {
            val app = context.applicationContext
            val sealed = SealedSettings.of(app)
            return over(sealed.section(Stores.CHAIN), opened = { sealed.state == SealedSettings.State.OPEN }) { Profile.on(app) }
        }

        /**
         * The same over [disk], with the tool in memory while [memoryOnly] and the password read only while [opened], for
         * the JVM tests too.
         */
        internal fun over(disk: SharedPreferences, opened: () -> Boolean = { true }, memoryOnly: () -> Boolean): ChainSettings {
            Frozen.chain?.let { return ChainSettings(it, { true }, frozen = true) }
            return ChainSettings(disk, memoryOnly, opened = opened)
        }
    }
}
