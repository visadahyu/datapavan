package org.visadahyu.datapavan.network.lock

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Advanced's own lock (W9, part 1, decision 6) with a fake Keystore and a fake clock: the code is never stored, the
 * check goes through the Keystore, the waits after five wrong codes survive a restart in full, the lock closes at the
 * timeout and under the profile at once, and nothing is ever wiped after failures.
 */
class LockCoreTest {
    private class Disk : LockCore.Store {
        var bytes: ByteArray? = null
        var writes = 0

        /** A file there that cannot be read, as an IO error leaves it. */
        var unreadable = false

        /** Writes that fail, as a full disk makes them. */
        var full = false

        override fun exists() = bytes != null || unreadable

        override fun read() = if (unreadable) null else bytes

        override fun write(bytes: ByteArray) {
            if (full) throw java.io.IOException("full")
            this.bytes = bytes.copyOf()
            writes++
        }

        override fun delete() {
            bytes = null
        }
    }

    /** A Keystore key of its own: an HMAC key that the test can lose, and that counts its calls. */
    private class Keystore : LockCore.Hmac {
        var key: ByteArray? = null
        var calls = 0
        var busy = false

        override fun exists() = key != null

        override fun create() {
            key = ByteArray(32) { (it * 7 + 3).toByte() }
        }

        override fun mac(data: ByteArray): ByteArray {
            calls++
            if (busy) throw LockCore.UnavailableNow()
            val k = key ?: throw LockCore.KeyLost()
            return Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(k, "HmacSHA256")) }.doFinal(data)
        }

        override fun delete() {
            key = null
        }
    }

    private var now = 1_000_000L
    private val disk = Disk()
    private val keystore = Keystore()
    private fun lock() = LockCore(disk, keystore, { now }) { size -> ByteArray(size) { 9 } }

    // The least count keeps the tests quick; the phone's is calibrated to about 250 ms.
    private val count = LockCore.MIN_ITERATIONS

    @Test
    fun the_code_is_never_stored_and_each_try_goes_through_the_keystore() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        val file = disk.bytes!!.toString(Charsets.US_ASCII)
        assertFalse("the code is not in the file", "246813" in file)
        val record = LockCore.Record.decode(disk.bytes)
        assertNotNull(record)
        assertEquals(count, record!!.iterations)
        assertEquals(LockCore.ROUNDS, keystore.calls)
        lock.lock()
        val before = keystore.calls
        assertEquals(LockCore.Tried.Opened, lock.unlock("246813".toCharArray()))
        assertEquals("every part of the derivation calls the Keystore", LockCore.ROUNDS, keystore.calls - before)
        assertTrue(lock.open)
        // Another key (the files copied to another phone) cannot check it.
        keystore.key = ByteArray(32) { 1 }
        lock.lock()
        assertTrue(lock.unlock("246813".toCharArray()) is LockCore.Tried.Wrong)
    }

    @Test
    fun a_code_is_six_digits_or_letters_at_least() {
        assertFalse(LockCore.acceptable("12345".toCharArray()))
        assertTrue(LockCore.acceptable("123456".toCharArray()))
        assertTrue(LockCore.acceptable("abc123".toCharArray()))
        assertFalse(LockCore.acceptable("123 456".toCharArray()))
        assertFalse(LockCore.acceptable("12345!".toCharArray()))
    }

    @Test
    fun the_codes_characters_are_zeroed() {
        val lock = lock()
        val code = "246813".toCharArray()
        lock.set(code, count)
        assertTrue(code.all { it == '\u0000' })
        lock.lock()
        val again = "246813".toCharArray()
        lock.unlock(again)
        assertTrue(again.all { it == '\u0000' })
    }

    /** Five tries free, then 30 s, 1, 2, 4, 8, 15 minutes, then 30 minutes a try; counted before each check. */
    @Test
    fun the_waits_grow_and_a_restart_starts_them_again_in_full() {
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L, 30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 1_800_000L, 1_800_000L), (0..12).map(LockCore::waitAfter))
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        repeat(4) { assertEquals(LockCore.Tried.Wrong(0), lock.unlock("000000".toCharArray())) }
        assertEquals(LockCore.Tried.Wrong(30_000), lock.unlock("000000".toCharArray()))
        assertEquals(LockCore.Tried.Waiting(30_000), lock.unlock("246813".toCharArray()))
        now += 10_000
        // The process ends and starts again: the wait starts again in full.
        val again = lock()
        assertFalse(again.open)
        assertEquals(LockCore.Tried.Waiting(30_000), again.unlock("246813".toCharArray()))
        now += 30_000
        assertEquals(LockCore.Tried.Wrong(60_000), again.unlock("000000".toCharArray()))
        now += 60_000
        assertEquals(LockCore.Tried.Opened, again.unlock("246813".toCharArray()))
        assertEquals(0, LockCore.Record.decode(disk.bytes)!!.failures)
    }

    /** A try is counted on the disk before the code is checked, so that killing the process mid-check still counts it. */
    @Test
    fun a_try_is_counted_before_it_is_checked() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        val counted = mutableListOf<Int>()
        val watching = object : LockCore.Hmac by keystore {
            override fun mac(data: ByteArray): ByteArray {
                counted += LockCore.Record.decode(disk.bytes)!!.failures
                return keystore.mac(data)
            }
        }
        LockCore(disk, watching, { now }) { ByteArray(it) }.unlock("000000".toCharArray())
        assertTrue("counted ${counted.first()} while checking", counted.all { it == 1 })
    }

    /** Never a wipe after failures (ADR 0047, decision 10): the verifier stays after any number of wrong codes. */
    @Test
    fun no_wipe_after_failures() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        val salt = LockCore.Record.decode(disk.bytes)!!.salt
        lock.lock()
        repeat(30) {
            now += 2_000_000
            lock.unlock("000000".toCharArray())
        }
        assertTrue(lock.hasCode)
        assertArrayEquals(salt, LockCore.Record.decode(disk.bytes)!!.salt)
        now += 2_000_000
        assertEquals(LockCore.Tried.Opened, lock.unlock("246813".toCharArray()))
    }

    /** The key gone: the code can no longer be checked, said as such, never a new key made in its place. */
    @Test
    fun a_lost_key_never_opens_and_never_makes_a_new_key() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        keystore.delete()
        assertTrue(lock.keyLost)
        assertEquals(LockCore.Tried.KeyLost, lock.unlock("246813".toCharArray()))
        assertFalse(lock.open)
        assertFalse("no key was made quietly", keystore.exists())
        // A Keystore busy now counts nothing.
        keystore.create()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        keystore.busy = true
        assertEquals(LockCore.Tried.Unavailable, lock.unlock("000000".toCharArray()))
        assertEquals(0, LockCore.Record.decode(disk.bytes)!!.failures)
    }

    /** Locked at a process start, at the timeout after the last guarded screen left, and at once under the profile. */
    @Test
    fun it_locks_at_the_timeout_and_under_the_profile_at_once() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        assertFalse("a new process starts locked", lock().open)
        // Two screens, one above the other: the first's stop does not count while the second is shown.
        lock.started(atOnce = false)
        lock.started(atOnce = false)
        assertFalse(lock.stopped(atOnce = false))
        assertFalse(lock.stopped(atOnce = false))
        now += 59_000
        lock.started(atOnce = false)
        assertTrue("within the minute", lock.open)
        lock.stopped(atOnce = false)
        now += 60_000
        lock.started(atOnce = false)
        assertFalse("after the minute", lock.open)
        assertEquals(LockCore.Tried.Opened, lock.unlock("246813".toCharArray()))
        lock.setTimeout(15)
        lock.stopped(atOnce = false)
        now += 14 * 60_000
        lock.started(atOnce = false)
        assertTrue(lock.open)
        // Under the profile, at once on leaving, whatever the timeout.
        assertTrue(lock.stopped(atOnce = true))
        assertFalse(lock.open)
    }

    /**
     * A rotation (W9, part 1, review N2): the screen stops to be made again, its new self starts, and only then does the
     * user leave. The leave locks at once under the profile and the timeout counts from it, as without the rotation;
     * the stop of a rotation counts as no leave, and no start goes without its stop.
     */
    @Test
    fun a_rotation_then_a_leave_still_locks() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.started(atOnce = true)
        lock.handedOver()
        lock.started(atOnce = true)
        assertTrue("a rotation is no leave", lock.open)
        assertTrue("the leave after a rotation locks under the profile", lock.stopped(atOnce = true))
        assertFalse(lock.open)
        // Without the profile: rotated twice, then left; the timeout runs from the leave.
        assertEquals(LockCore.Tried.Opened, lock.unlock("246813".toCharArray()))
        lock.started(atOnce = false)
        repeat(2) {
            lock.handedOver()
            now += 120_000
            lock.started(atOnce = false)
            assertTrue("a rotation starts no timeout", lock.open)
        }
        assertFalse(lock.stopped(atOnce = false))
        now += 60_000
        lock.started(atOnce = false)
        assertFalse("the timeout after the leave", lock.open)
    }

    /** The screen-off and a trigger lock; removing the code opens; a wipe that takes the lock leaves no code. */
    @Test
    fun lock_remove_and_wipe() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        assertFalse(lock.open)
        lock.unlock("246813".toCharArray())
        lock.remove()
        assertFalse(lock.hasCode)
        assertFalse(keystore.exists())
        lock.set("135790".toCharArray(), count)
        lock.wipe()
        assertFalse(lock.hasCode)
        assertFalse(keystore.exists())
        assertFalse(lock.open)
    }

    /**
     * The gate reads the switch as Advanced reads it (W9, part 1, review K1): never answered, the profile holds, so a
     * new install with no code asks for one before any screen of the network part; off, no code opens.
     */
    @Test
    fun the_gate_reads_unasked_as_on() {
        val unasked = org.visadahyu.datapavan.safety.ProfileValue.UNASKED
        val on = org.visadahyu.datapavan.safety.ProfileValue.ON
        val off = org.visadahyu.datapavan.safety.ProfileValue.OFF
        assertEquals(AppLock.Gate.SET_CODE, AppLock.gateFor(unasked, hasCode = false, keyLost = false, open = false))
        assertEquals(AppLock.Gate.SET_CODE, AppLock.gateFor(on, hasCode = false, keyLost = false, open = false))
        assertEquals(AppLock.Gate.OPEN, AppLock.gateFor(off, hasCode = false, keyLost = false, open = false))
        assertEquals(AppLock.Gate.LOCKED, AppLock.gateFor(unasked, hasCode = true, keyLost = false, open = false))
        assertEquals(AppLock.Gate.OPEN, AppLock.gateFor(unasked, hasCode = true, keyLost = false, open = true))
        assertEquals(AppLock.Gate.KEY_LOST, AppLock.gateFor(off, hasCode = true, keyLost = true, open = true))
    }

    /**
     * Leaving under the profile (W9, part 1, review N3): back into the audit, whose screen is now a task's top, only the
     * network part's screens end; Home, another app, or the network screen still on top (a picker of another app over
     * it), and every task ends.
     */
    @Test
    fun only_the_network_screens_end_when_the_user_goes_back_to_the_audit() {
        val own = "org.visadahyu.datapavan.advanced"
        val network = "$own:network"
        val processes = mapOf("org.visadahyu.datapavan.MainActivity" to own, "org.visadahyu.datapavan.network.MainActivity" to network)
        fun back(vararg tops: Pair<String, String>?) = LockGate.backInApp(tops.toList(), own, network) { processes[it] }
        assertTrue(back(own to "org.visadahyu.datapavan.MainActivity"))
        assertFalse(back(own to "org.visadahyu.datapavan.network.MainActivity"))
        assertFalse(back("com.android.documentsui" to "com.android.documentsui.picker.PickActivity"))
        assertFalse(back(null))
        assertFalse(back())
        assertFalse("a class the package does not have", back(own to "org.example.Gone"))
    }

    /**
     * A lock during a check (W9, part 1, review N7): the screen turns off while the derivation runs, and the right code
     * then finds the lock closed again and leaves it so, as does a code set meanwhile.
     */
    @Test
    fun a_lock_during_a_check_wins() {
        lateinit var lock: LockCore
        var lockDuring = false
        val slow = object : LockCore.Hmac by keystore {
            override fun mac(data: ByteArray): ByteArray {
                if (lockDuring) lock.lock()
                return keystore.mac(data)
            }
        }
        lock = LockCore(disk, slow, { now }) { size -> ByteArray(size) { 9 } }
        lock.set("246813".toCharArray(), count)
        lock.lock()
        lockDuring = true
        assertEquals(LockCore.Tried.Relocked, lock.unlock("246813".toCharArray()))
        assertFalse(lock.open)
        assertEquals("the right code still clears the count", 0, LockCore.Record.decode(disk.bytes)!!.failures)
        lock.set("135790".toCharArray(), count)
        assertFalse("a code set while the screen turned off opens nothing", lock.open)
        lockDuring = false
        assertEquals(LockCore.Tried.Opened, lock.unlock("135790".toCharArray()))
        assertTrue(lock.open)
    }

    /**
     * A lock's file that is there but cannot be read or decoded (review N8): an IO error, or a later build's least count.
     * It never reads as no code, which would open the screens or let anyone set a code under the profile: the code
     * cannot be checked, and only the forgotten-code route is left.
     */
    @Test
    fun an_unreadable_record_is_no_missing_code() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        disk.unreadable = true
        assertTrue(lock.hasCode)
        assertTrue(lock.keyLost)
        assertEquals(LockCore.Tried.KeyLost, lock.unlock("246813".toCharArray()))
        assertFalse(lock.open)
        assertEquals(AppLock.Gate.KEY_LOST, AppLock.gateFor(org.visadahyu.datapavan.safety.ProfileValue.ON, lock.hasCode, lock.keyLost, lock.open))
        disk.unreadable = false
        disk.bytes = "salt 09\niterations 99\ncheck 00\n".toByteArray()
        assertTrue(lock.hasCode)
        assertTrue(lock.keyLost)
        assertEquals(LockCore.Tried.KeyLost, lock.unlock("246813".toCharArray()))
    }

    /** A count that cannot be written is no try, and a timeout that cannot be written says so (review N10). */
    @Test
    fun a_write_that_fails_is_said_and_counts_nothing() {
        val lock = lock()
        lock.set("246813".toCharArray(), count)
        lock.lock()
        disk.full = true
        assertEquals(LockCore.Tried.Unavailable, lock.unlock("246813".toCharArray()))
        assertFalse(lock.open)
        assertFalse(lock.setTimeout(5))
        disk.full = false
        assertTrue(lock.setTimeout(5))
        assertEquals(LockCore.Tried.Opened, lock.unlock("246813".toCharArray()))
    }

    /** The count, calibrated on the phone, is never below the least. */
    @Test
    fun the_count_is_calibrated_and_bounded() {
        assertEquals(LockCore.MIN_ITERATIONS, LockCore.calibrated(20_000, 1_000))
        assertEquals(500_000, LockCore.calibrated(20_000, 10))
        assertTrue(LockCore.calibrated(20_000, 0) >= LockCore.MIN_ITERATIONS)
    }
}
