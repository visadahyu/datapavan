package org.visadahyu.datapavan.network.lock

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Advanced's own lock (ADR 0040, decision 3; ADR 0047's table; W9, part 1, decision 6), as a pure core the JVM tests
 * hold with a fake Keystore and a fake clock. [AppLock] gives it the phone's.
 *
 * **The code is never stored.** The lock's file holds a salt, a PBKDF2-HMAC-SHA256 count calibrated when the code is
 * set, and the last of several HMAC-SHA256 values computed under a Keystore key that never leaves the phone's secure
 * hardware ([Hmac]): the derivation runs PBKDF2 in [ROUNDS] parts, each part's salt carrying the previous part's
 * Keystore HMAC, so that no part can be run off the phone in advance and every try costs the phone's own hardware.
 * Files copied off the phone cannot be tried at all; with the phone and root, each try costs the KDF and the Keystore's
 * calls. The comparison is in constant time ([MessageDigest.isEqual]). The code's characters are zeroed after use, as
 * far as the JVM lets them be: it promises nothing about copies.
 *
 * **A gate, not encryption:** the tunnel reads the chain and the configurations while Advanced is locked, at boot
 * included, so the lock keeps a person from reading the screens, not a copy of the files from being read. An
 * extraction is answered by the profile keeping nothing and by ADR 0037's keys.
 *
 * **Attempts:** five tries free, then a wait before each: 30 s, 1, 2, 4, 8 and 15 minutes, then 30 minutes a try
 * ([waitAfter]). The count is saved before a code is checked, and cleared on success; a restart of the process starts
 * the wait again in full. Nothing is wiped after failures (ADR 0047, decision 10).
 */
class LockCore(
    private val store: Store,
    private val hmac: Hmac,
    /** `SystemClock.elapsedRealtime()` on the phone. */
    private val clock: () -> Long,
    private val random: (Int) -> ByteArray,
) {
    /** The lock's file. */
    interface Store {
        fun read(): ByteArray?

        fun write(bytes: ByteArray)

        fun delete()
    }

    /** The Keystore key that the derivation calls. */
    interface Hmac {
        /** Whether the key is there. */
        fun exists(): Boolean

        /** Makes the key; only when a code is set, never quietly in its place. */
        fun create()

        /** The HMAC of [data] under the key; throws [KeyLost] when it is gone or can no longer be used. */
        fun mac(data: ByteArray): ByteArray

        fun delete()
    }

    /** The key is gone (the screen lock removed or changed, a Keystore reset): the code can no longer be checked. */
    class KeyLost : Exception("The lock's key is gone")

    /** What the lock's file holds. */
    data class Record(
        val salt: ByteArray,
        val iterations: Int,
        val check: ByteArray,
        val failures: Int = 0,
        val timeoutMinutes: Int = DEFAULT_TIMEOUT,
    ) {
        fun encode(): ByteArray = buildString {
            append("salt ").append(hex(salt)).append('\n')
            append("iterations ").append(iterations).append('\n')
            append("check ").append(hex(check)).append('\n')
            append("failures ").append(failures).append('\n')
            append("timeout ").append(timeoutMinutes).append('\n')
        }.toByteArray(Charsets.US_ASCII)

        companion object {
            fun decode(bytes: ByteArray?): Record? {
                val fields = bytes?.toString(Charsets.US_ASCII)?.lines().orEmpty()
                    .mapNotNull { line -> line.split(' ').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
                val salt = fields["salt"]?.let(::unhex) ?: return null
                val iterations = fields["iterations"]?.toIntOrNull()?.takeIf { it >= MIN_ITERATIONS } ?: return null
                val check = fields["check"]?.let(::unhex)?.takeIf { it.size == 32 } ?: return null
                return Record(
                    salt, iterations, check,
                    failures = fields["failures"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    timeoutMinutes = fields["timeout"]?.toIntOrNull()?.takeIf { it in TIMEOUTS } ?: DEFAULT_TIMEOUT,
                )
            }
        }

        override fun equals(other: Any?) = other is Record && salt.contentEquals(other.salt) && iterations == other.iterations &&
            check.contentEquals(other.check) && failures == other.failures && timeoutMinutes == other.timeoutMinutes

        override fun hashCode() = iterations
    }

    /** What a try said. */
    sealed interface Tried {
        data object Opened : Tried

        /** Wrong; the next try waits [waitMs]. */
        data class Wrong(val waitMs: Long) : Tried

        /** Not tried: a wait of [leftMs] is still running. */
        data class Waiting(val leftMs: Long) : Tried

        /** The key is gone: only the forgotten-code route is left. */
        data object KeyLost : Tried

        /** The Keystore could not be reached now (a busy or a locked phone): tried again later, nothing counted. */
        data object Unavailable : Tried
    }

    /** Unlocked: in memory only, so that a process starts locked. */
    @Volatile
    var open: Boolean = false
        private set

    /** When the next try may run, by [clock]; set in full at the start of each process ([waitAfter]). */
    private var waitUntil: Long = record()?.let { clock() + waitAfter(it.failures) } ?: 0L

    /** When the last guarded screen left the screen, by [clock], or null while one is shown. */
    private var leftAt: Long? = null

    /** How many guarded screens are started now. */
    private var shown = 0

    fun record(): Record? = Record.decode(store.read())

    /** Whether a code is set. */
    val hasCode: Boolean get() = record() != null

    /** Whether a code is set and its key is gone. */
    val keyLost: Boolean get() = hasCode && !hmac.exists()

    /** The timeout after the last guarded screen leaves: 0 (at once), 1, 5 or 15 minutes. */
    val timeoutMinutes: Int get() = record()?.timeoutMinutes ?: DEFAULT_TIMEOUT

    /**
     * Sets [code] as the lock's code, in place of any: a new key where there is none, a new salt, a count of [iterations]
     * (calibrated by the caller), and the lock opened. [code] is zeroed. The caller checks the length and the second
     * entry ([acceptable]).
     */
    @Synchronized
    fun set(code: CharArray, iterations: Int) {
        try {
            require(acceptable(code)) { "A code of at least $MIN_LENGTH characters" }
            if (!hmac.exists()) hmac.create()
            val salt = random(SALT_BYTES)
            val count = iterations.coerceAtLeast(MIN_ITERATIONS)
            val check = derive(code, salt, count)
            store.write(Record(salt, count, check, timeoutMinutes = record()?.timeoutMinutes ?: DEFAULT_TIMEOUT).encode())
            waitUntil = 0
            open = true
        } finally {
            code.fill('\u0000')
        }
    }

    /** Tries [code], which is zeroed after. */
    @Synchronized
    fun unlock(code: CharArray): Tried {
        try {
            val record = record() ?: return Tried.Opened.also { open = true }
            val now = clock()
            if (now < waitUntil) return Tried.Waiting(waitUntil - now)
            if (!hmac.exists()) return Tried.KeyLost
            // Counted before it is checked, so that a try cut short by killing the process still counts.
            val failures = record.failures + 1
            store.write(record.copy(failures = failures).encode())
            val derived = try {
                derive(code, record.salt, record.iterations)
            } catch (e: KeyLost) {
                return Tried.KeyLost
            } catch (e: UnavailableNow) {
                store.write(record.encode())
                return Tried.Unavailable
            }
            return if (MessageDigest.isEqual(derived, record.check)) {
                store.write(record.copy(failures = 0).encode())
                waitUntil = 0
                open = true
                Tried.Opened
            } else {
                val wait = waitAfter(failures)
                waitUntil = now + wait
                Tried.Wrong(wait)
            }
        } finally {
            code.fill('\u0000')
        }
    }

    /** How long the next try waits, if a wait is running. */
    fun waitLeft(): Long = (waitUntil - clock()).coerceAtLeast(0)

    /** Locks now: the screen turned off, "Lock now", a PanicKit trigger, a timeout. */
    fun lock() {
        open = false
    }

    /** A guarded screen started: the timeout is worked out from when the last one left ([leftAt]). */
    @Synchronized
    fun started(atOnce: Boolean) {
        val left = leftAt
        if (shown == 0 && left != null) {
            val timeout = if (atOnce) 0L else timeoutMinutes * 60_000L
            if (clock() - left >= timeout) open = false
        }
        leftAt = null
        shown++
    }

    /**
     * A guarded screen stopped to be made again at once (a rotation, a fold, a new font size or split screen): the new
     * one's [started] follows, so this counts neither as a leave nor for the timeout (W9, part 1, review N2).
     */
    @Synchronized
    fun handedOver() {
        shown = (shown - 1).coerceAtLeast(0)
    }

    /** A guarded screen stopped; [atOnce] (the profile) locks as soon as the last one has. Returns whether it locked. */
    @Synchronized
    fun stopped(atOnce: Boolean): Boolean {
        shown = (shown - 1).coerceAtLeast(0)
        if (shown > 0) return false
        leftAt = clock()
        if (atOnce && open && hasCode) {
            open = false
            return true
        }
        return false
    }

    /** Sets the timeout, one of [TIMEOUTS]. */
    @Synchronized
    fun setTimeout(minutes: Int) {
        require(minutes in TIMEOUTS)
        val record = record() ?: return
        store.write(record.copy(timeoutMinutes = minutes).encode())
    }

    /** Removes the code and its key: only while ADR 0047's profile is off, which the caller checks. */
    @Synchronized
    fun remove() {
        store.delete()
        hmac.delete()
        open = true
        waitUntil = 0
    }

    /** A wipe that takes the lock: its file and its key; the lock then reads as having no code. */
    @Synchronized
    fun wipe() {
        store.delete()
        hmac.delete()
        open = false
        waitUntil = 0
    }

    /** The Keystore could not answer now: nothing counted. */
    class UnavailableNow : Exception("The lock's key could not be used now")

    /** The derivation: [ROUNDS] parts of PBKDF2, each salted with the previous part's Keystore HMAC. */
    private fun derive(code: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        var chained = ByteArray(0)
        val each = (iterations + ROUNDS - 1) / ROUNDS
        for (round in 0 until ROUNDS) {
            val part = pbkdf2(code, salt + byteArrayOf(round.toByte()) + chained, each)
            try {
                chained = hmac.mac(part)
            } finally {
                part.fill(0)
            }
        }
        return chained
    }

    companion object {
        /** The shortest code: six characters, digits by default, letters allowed. */
        const val MIN_LENGTH = 6

        /** The least count, whatever the calibration says. */
        const val MIN_ITERATIONS = 100_000

        /** The count is calibrated so that PBKDF2 alone takes about this long on the phone. */
        const val TARGET_MS = 250L

        /** The derivation's parts, each with its own Keystore call. */
        const val ROUNDS = 4

        const val SALT_BYTES = 16

        /** The timeouts offered: at once, 1, 5 and 15 minutes; 1 by default, so that a trip to Android's settings does not ask again. */
        val TIMEOUTS = listOf(0, 1, 5, 15)
        const val DEFAULT_TIMEOUT = 1

        /** The waits after the sixth failure on: 30 s, 1, 2, 4, 8, 15 minutes, then 30 minutes a try. */
        private val WAITS_MS = listOf(30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L)
        private const val LONGEST_WAIT_MS = 1_800_000L

        /** How long the next try waits after [failures] wrong codes: none for the first five. */
        fun waitAfter(failures: Int): Long = when {
            failures < FREE_TRIES -> 0L
            else -> WAITS_MS.getOrNull(failures - FREE_TRIES) ?: LONGEST_WAIT_MS
        }

        const val FREE_TRIES = 5

        /** Whether [code] may be a code: at least [MIN_LENGTH] characters, digits or letters, nothing else. */
        fun acceptable(code: CharArray): Boolean = code.size >= MIN_LENGTH && code.all { it.isLetterOrDigit() }

        /** The count for [targetMs] from one PBKDF2 of [probe] iterations that took [probeMs], at least [MIN_ITERATIONS]. */
        fun calibrated(probe: Int, probeMs: Long, targetMs: Long = TARGET_MS): Int {
            if (probeMs <= 0) return MIN_ITERATIONS * 4
            val scaled = probe.toLong() * targetMs / probeMs
            return scaled.coerceIn(MIN_ITERATIONS.toLong(), 10_000_000L).toInt()
        }

        /** PBKDF2-HMAC-SHA256 of [code] and [salt], 32 bytes. */
        fun pbkdf2(code: CharArray, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(code, salt, iterations, 256)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        internal fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

        internal fun unhex(text: String): ByteArray? {
            if (text.length % 2 != 0 || text.isEmpty()) return null
            return try {
                ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            } catch (e: NumberFormatException) {
                null
            }
        }
    }
}
