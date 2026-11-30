package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.safety.PanicDecision.Response

/**
 * The PanicKit responder's rules (W9, part 1, decision 5, and its audit's major 3): who may make Datapavan wipe, lock,
 * close, connect or disconnect. Nothing of the intent is read but its action, its sender and the forwarded flag, so
 * extras cannot change an answer: there is no parameter for them.
 */
class PanicDecisionTest {
    private val ripple = "info.guardianproject.ripple"
    private val pin = PanicPin(ripple, "a".repeat(64))
    private val wiping = pin.copy(answer = PanicAnswer.WIPE)

    private fun decide(
        action: String?,
        caller: String? = ripple,
        signedByPin: Boolean = true,
        forwarded: Boolean = false,
        pin: PanicPin? = this.pin,
        profile: Boolean = false,
        advanced: Boolean = true,
    ) = PanicDecision.decide(action, caller, PanicDecision.pinned(caller, pin) { _, _ -> signedByPin }, forwarded, pin, profile, advanced)

    /**
     * The signer check (W9, part 1, review C9): the connected app is its package signed by the pinned certificate; the
     * certificate is asked of that package and that fingerprint alone, and of no other caller.
     */
    @Test
    fun the_connected_app_is_its_package_and_its_certificate() {
        val asked = mutableListOf<Pair<String, String>>()
        fun signed(by: Boolean) = { name: String, sha256: String -> asked += name to sha256; by }
        assertEquals(true, PanicDecision.pinned(ripple, pin, signed(true)))
        assertEquals(listOf(ripple to pin.sha256), asked)
        assertEquals(false, PanicDecision.pinned(ripple, pin, signed(false)))
        asked.clear()
        assertEquals(false, PanicDecision.pinned("org.example.stranger", pin, signed(true)))
        assertEquals(false, PanicDecision.pinned(null, pin, signed(true)))
        assertEquals(false, PanicDecision.pinned(ripple, null, signed(true)))
        assertEquals("no other caller's certificate is asked", emptyList<Pair<String, String>>(), asked)
    }

    /** No caller (a plain startActivity), a stranger, the pinned package under another certificate: Advanced only locks. */
    @Test
    fun only_the_connected_app_can_make_it_wipe() {
        for (profile in listOf(true, false)) {
            assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER, caller = null, profile = profile))
            assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER, caller = "org.example.stranger", profile = profile))
            assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER, signedByPin = false, profile = profile))
            // Basic has no lock, and closing its screens would let any app close it.
            assertEquals(Response.NOTHING, decide(PanicKit.ACTION_TRIGGER, caller = null, profile = profile, advanced = false))
            assertEquals(Response.NOTHING, decide(PanicKit.ACTION_TRIGGER, caller = "org.example.stranger", profile = profile, advanced = false))
            assertEquals(Response.NOTHING, decide(PanicKit.ACTION_TRIGGER, signedByPin = false, profile = profile, advanced = false))
        }
    }

    /** The pinned app: under the profile the wipe; without it, the user's answer, lock or close by default. */
    @Test
    fun the_connected_app_gets_the_users_answer() {
        assertEquals(Response.WIPE, decide(PanicKit.ACTION_TRIGGER, profile = true))
        assertEquals(Response.WIPE, decide(PanicKit.ACTION_TRIGGER, profile = true, advanced = false))
        assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER))
        assertEquals(Response.CLOSE, decide(PanicKit.ACTION_TRIGGER, advanced = false))
        assertEquals(Response.WIPE, decide(PanicKit.ACTION_TRIGGER, pin = wiping))
        assertEquals(Response.WIPE, decide(PanicKit.ACTION_TRIGGER, pin = wiping, advanced = false))
        // No app connected: nobody's trigger wipes.
        assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER, pin = null, profile = true))
    }

    /** Ripple's launch passed on by another responder with FLAG_ACTIVITY_FORWARD_RESULT names Ripple as its sender: refused. */
    @Test
    fun a_forwarded_intent_is_never_the_connected_apps() {
        assertEquals(Response.LOCK, decide(PanicKit.ACTION_TRIGGER, forwarded = true, profile = true))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_TRIGGER, forwarded = true, profile = true, advanced = false))
        assertEquals(Response.REFUSED, decide(PanicKit.ACTION_CONNECT, forwarded = true, pin = null))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_DISCONNECT, forwarded = true))
    }

    /** A connection is never replaced from outside, never made without a sender, and asked of the user otherwise. */
    @Test
    fun connect_is_refused_while_another_app_is_connected() {
        assertEquals(Response.ASK_CONNECT, decide(PanicKit.ACTION_CONNECT, pin = null))
        assertEquals(Response.REFUSED, decide(PanicKit.ACTION_CONNECT, caller = null, pin = null))
        assertEquals(Response.REFUSED, decide(PanicKit.ACTION_CONNECT, caller = "org.example.stranger"))
        // The pinned package under another certificate is a stranger too.
        assertEquals(Response.REFUSED, decide(PanicKit.ACTION_CONNECT, signedByPin = false))
        // The connected app asking again (installed again, say) is told yes, and nothing changes.
        assertEquals(Response.CONNECTED, decide(PanicKit.ACTION_CONNECT))
    }

    /** Only the connected app's DISCONNECT is asked of the user, behind the lock; any other is ignored. */
    @Test
    fun a_strangers_disconnect_is_ignored() {
        assertEquals(Response.ASK_DISCONNECT, decide(PanicKit.ACTION_DISCONNECT))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_DISCONNECT, caller = "org.example.stranger"))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_DISCONNECT, caller = null))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_DISCONNECT, signedByPin = false))
        assertEquals(Response.NOTHING, decide(PanicKit.ACTION_DISCONNECT, pin = null))
    }

    /** Any other action, or none, does nothing. */
    @Test
    fun other_actions_do_nothing() {
        for (action in listOf(null, "android.intent.action.MAIN", "info.guardianproject.panic.action.TRIGGERED")) {
            assertEquals(Response.NOTHING, decide(action, profile = true))
        }
    }

    /** The pin's file: package, signer and answer; anything else reads as no pin. */
    @Test
    fun the_pin_reads_back_and_refuses_what_is_not_one() {
        assertEquals(wiping, PanicPin.decode(wiping.encode()))
        assertEquals(pin, PanicPin.decode("package $ripple\nsha256 ${"a".repeat(64)}\n".toByteArray()))
        assertNull(PanicPin.decode(null))
        assertNull(PanicPin.decode("package not a package\nsha256 ${"a".repeat(64)}\n".toByteArray()))
        assertNull(PanicPin.decode("package $ripple\nsha256 abc\n".toByteArray()))
        assertNull(PanicPin.decode("sha256 ${"a".repeat(64)}\n".toByteArray()))
    }
}
