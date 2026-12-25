package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The candidates of a session and their order (ADR 0060, decision 2; BH2's spike). */
class CandidatesTest {
    private val types = mutableMapOf<Service, Int>()
    private val denied = mutableSetOf<String>()
    private val phone = object : Phone {
        override val own = "advanced"
        override fun granted(app: String, kind: SensorKind) = app !in denied
        override fun types(service: Service) = types[service] ?: 0
    }

    private fun service(app: String, type: Int) = Service(app, "$app.S").also { types[it] = type }

    private fun rank(apps: Apps, named: Named = Named(), interactive: Boolean = true, kind: SensorKind = SensorKind.MICROPHONE) =
        Candidates.rank(kind, interactive, apps, named, phone)

    private fun names(inferred: Inferred) = inferred.candidates.map { it.app }

    @Test
    fun theTiersInTheirOrder() {
        val ranked = rank(
            Apps(
                inUse = mapOf("shown" to 10L),
                services = mapOf(service("recorder", Candidates.TYPE_MICROPHONE) to 5L, service("music", 2) to 20L, service("advanced", 128) to 30L),
                left = mapOf("left" to 9L),
            ),
            Named(assistant = "assistant", accessibility = setOf("reader"), keyboard = "keys"),
        )
        assertEquals(listOf("recorder", "shown", "music", "left", "reader", "assistant", "keys"), names(ranked))
        assertEquals("an app just left and an accessibility service are equal", ranked.candidates[3].tier, ranked.candidates[4].tier)
        assertEquals(Said.ONE_OF_THESE, ranked.said)
    }

    @Test
    fun aCameraWantsTheCamerasType() {
        val apps = Apps(services = mapOf(service("recorder", Candidates.TYPE_MICROPHONE) to 5L, service("scanner", Candidates.TYPE_CAMERA) to 1L))
        assertEquals(listOf("scanner", "recorder"), names(rank(apps, kind = SensorKind.CAMERA)))
        assertEquals(listOf("recorder", "scanner"), names(rank(apps)))
    }

    @Test
    fun withTheScreenOffTheAppInUseAndTheKeyboardFallAway() {
        val apps = Apps(inUse = mapOf("shown" to 10L), services = mapOf(service("music", 2) to 5L))
        assertEquals(listOf("music", "assistant"), names(rank(apps, Named(assistant = "assistant", keyboard = "keys"), interactive = false)))
    }

    @Test
    fun oneAppIsOneCandidateWithEveryReasonAndTheLatestComesFirstInItsTier() {
        val ranked = rank(Apps(inUse = mapOf("a" to 30L, "b" to 40L), services = mapOf(service("a", 0) to 1L)))
        assertEquals(listOf("b", "a"), names(ranked))
        assertEquals(setOf(Reason.IN_USE, Reason.SERVICE), ranked.candidates[1].reasons)
    }

    /** Equal means equal: listed by package, whichever left last. */
    @Test
    fun theEqualTierHasNoOrderOfItsOwn() {
        val ranked = rank(Apps(left = mapOf("z.left" to 90L, "m.left" to 10L)), Named(accessibility = setOf("a.reader")), interactive = false)
        assertEquals(listOf("a.reader", "m.left", "z.left"), names(ranked))
    }

    @Test
    fun anAppWithoutThePermissionGoesBelowEveryOneWithIt() {
        denied += "shown"
        val ranked = rank(Apps(inUse = mapOf("shown" to 10L)), Named(keyboard = "keys"))
        assertEquals(listOf("keys", "shown"), names(ranked))
        assertFalse(ranked.candidates.last().granted)
    }

    /** Nothing explains the session: said as such, never as "no app"; and with no usage access never as that either. */
    @Test
    fun whatIsSaidWhereNoAppCanBeNamed() {
        assertEquals(Said.NO_CANDIDATE, rank(Apps()).said)
        assertEquals(Said.NOT_YET, Inferred(Basis.NOT_YET).said)
        assertEquals(Said.NO_USAGE_ACCESS, Inferred(Basis.NO_ACCESS).said)
        assertEquals(Said.BEFORE_UNLOCK, Inferred(Basis.LOCKED).said)
        assertEquals("access is given, and Android did not answer", Said.NOT_ANSWERED, Inferred(Basis.REFUSED).said)
        denied += "launcher"
        assertEquals("none of them may record", Said.NONE_MAY, rank(Apps(inUse = mapOf("launcher" to 1L))).said)
        assertEquals(Said.ONE_OF_THESE, rank(Apps(inUse = mapOf("launcher" to 1L, "app" to 2L))).said)
    }

    @Test
    fun theBoundLeavesOutTheLeastLikelyAndSaysHowMany() {
        val ranked = rank(Apps(inUse = (1..40).associate { "app%02d".format(it) to it.toLong() }))
        assertEquals(Candidates.MOST, ranked.candidates.size)
        assertEquals("app40", ranked.candidates.first().app)
        assertEquals(40 - Candidates.MOST, ranked.more)
    }

    /** Two apps at once: Android gives the one on screen sound, else the one whose service started last. */
    @Test
    fun theAppAndroidGivesSoundTo() {
        val apps = Apps(inUse = mapOf("shown" to 10L), services = mapOf(service("early", 128) to 5L, service("late", 128) to 9L, service("music", 2) to 20L))
        val ranked = rank(apps).candidates
        assertEquals("shown", Candidates.favoured(ranked, true, apps, phone))
        val off = rank(apps, interactive = false).candidates
        assertEquals("late", Candidates.favoured(off, false, apps, phone))
        denied += "shown"
        assertEquals("one that may not record is not the one", "late", Candidates.favoured(rank(apps).candidates, true, apps, phone))
        assertEquals(null, Candidates.favoured(emptyList(), true, apps, phone))
    }

    @Test
    fun theSessionWithSoundNamesItFirstAndTheSilencedOneTheOthers() {
        denied += "denied"
        val apps = Apps(inUse = mapOf("shown" to 10L, "denied" to 11L), services = mapOf(service("late", 128) to 9L))
        val ranked = rank(apps).candidates
        assertEquals(listOf("late", "shown", "denied"), ranked.map { it.app })
        assertEquals(listOf("shown", "late", "denied"), Candidates.contested(ranked, "shown", silenced = false).map { it.app })
        assertEquals(listOf("shown", "late", "denied"), Candidates.contested(ranked, "late", silenced = true).map { it.app })
        assertEquals("one not among them changes nothing", ranked, Candidates.contested(ranked, "gone", silenced = false))
        assertTrue(Candidates.contested(ranked.take(1), "late", silenced = true).single().app == "late")
    }
}
