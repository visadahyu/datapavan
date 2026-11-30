package org.visadahyu.datapavan.network.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A guarded screen's count for the lock (LockGate.Count; W9 part 2's review O2): a rotation hands the count over to the
 * screen made again, so that leaving it afterwards still closes the lock under the profile, and the timeout still runs
 * from the leave; a screen that never counted (onboarding before its question) leaves the count as it is.
 */
class LockCountTest {
    private class Disk : LockCore.Store {
        var bytes: ByteArray? = null

        override fun exists() = bytes != null

        override fun read() = bytes

        override fun write(bytes: ByteArray) {
            this.bytes = bytes.copyOf()
        }

        override fun delete() {
            bytes = null
        }
    }

    private class Key : LockCore.Hmac {
        var key: ByteArray? = null

        override fun exists() = key != null

        override fun create() {
            key = ByteArray(32) { it.toByte() }
        }

        override fun mac(data: ByteArray): ByteArray {
            val k = key ?: throw LockCore.KeyLost()
            return javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(k, "HmacSHA256")) }.doFinal(data)
        }

        override fun delete() {
            key = null
        }
    }

    private var now = 1_000_000L

    private fun open(): LockCore = LockCore(Disk(), Key(), { now }) { size -> ByteArray(size) { 5 } }.also {
        it.set("246813".toCharArray(), LockCore.MIN_ITERATIONS)
        assertTrue(it.open)
    }

    @Test
    fun a_rotation_then_home_closes_the_lock_under_the_profile() {
        val lock = open()
        val before = LockGate.Count(lock)
        before.start(atOnce = true)
        // The rotation: the old screen stops while it is made again, and the new one starts.
        assertFalse(before.stop(changingConfigurations = true, atOnce = true))
        assertTrue("a rotation is no leave", lock.open)
        val after = LockGate.Count(lock)
        after.start(atOnce = true)
        // Home: the last guarded screen leaves, and the profile closes the lock at once.
        assertTrue(after.stop(changingConfigurations = false, atOnce = true))
        assertFalse(lock.open)
    }

    @Test
    fun a_rotation_does_not_hold_the_timeout_open() {
        val lock = open()
        assertTrue(lock.setTimeout(1))
        val before = LockGate.Count(lock)
        before.start(atOnce = false)
        before.stop(changingConfigurations = true, atOnce = false)
        val after = LockGate.Count(lock)
        after.start(atOnce = false)
        assertFalse(after.stop(changingConfigurations = false, atOnce = false))
        now += 61_000
        lock.expire(atOnce = false)
        assertFalse("the timeout ran from the leave after the rotation", lock.open)
    }

    @Test
    fun a_screen_that_never_counted_leaves_the_count_alone() {
        val lock = open()
        val other = LockGate.Count(lock)
        other.start(atOnce = true)
        // Onboarding before its question: not guarded, so it never counted, and its stop takes nothing from the other.
        val unguarded = LockGate.Count(lock)
        assertFalse(unguarded.stop(changingConfigurations = false, atOnce = true))
        assertTrue(lock.open)
        assertTrue(other.stop(changingConfigurations = false, atOnce = true))
        assertFalse(lock.open)
        // Started twice (its start, then its resume once guarded), stopped once: it counts once, and its leave closes the
        // lock opened on it.
        val twice = LockGate.Count(lock)
        twice.start(atOnce = true)
        lock.unlock("246813".toCharArray())
        twice.start(atOnce = true)
        assertTrue(lock.open)
        assertTrue(twice.stop(changingConfigurations = false, atOnce = true))
    }
}
