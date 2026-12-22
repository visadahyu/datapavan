package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.Return.After.DEATH
import org.visadahyu.datapavan.network.Return.After.UNTOLD
import org.visadahyu.datapavan.network.Return.After.UPDATE
import org.visadahyu.datapavan.network.Return.Next.GIVE_UP
import org.visadahyu.datapavan.network.Return.Next.START
import org.visadahyu.datapavan.network.Return.Next.STAY_OFF

/** When the tunnel starts again by itself (ADR 0034, amended on 2026-12-22). */
class ReturnTest {
    private fun next(after: Return.After, meant: Boolean? = true, setupDone: Boolean = true, inARow: Int = 0, carried: Boolean = false, ran: Boolean = false) =
        Return.next(after, meant, setupDone, inARow, carried, ran)

    @Test
    fun onlyATunnelMeantToRunComesBack() {
        for (after in Return.After.entries) {
            assertEquals("$after", START, next(after))
            assertEquals("$after, stopped by the user or taken by another VPN", STAY_OFF, next(after, meant = false))
        }
        assertEquals("the settings closed: Android made a running tunnel's service again", START, next(DEATH, meant = null))
        assertEquals("the settings closed: Android ran a running tunnel's job", START, next(UNTOLD, meant = null))
        assertEquals("the settings closed: nothing says that it ran", STAY_OFF, next(UPDATE, meant = null))
        assertEquals("the settings closed, the job says that it ran until the update: off, and said", GIVE_UP, next(UPDATE, meant = null, ran = true))
        assertEquals("after a wipe an update says nothing", STAY_OFF, next(UPDATE, meant = null, setupDone = false, ran = true))
        assertEquals("the job tells nothing against the user's stop", STAY_OFF, next(UPDATE, meant = false, ran = true))
    }

    /** After a wipe while the tunnel ran (ADR 0047, decision 7, amended on 2026-12-22): the disk says nothing of it. */
    @Test
    fun afterAWipeADeathComesBackAndAnUpdateDoesNot() {
        for (meant in listOf(true, false, null)) {
            for (after in listOf(DEATH, UNTOLD)) {
                assertEquals("$after, the frozen copy back: as it was", START, next(after, meant, setupDone = false, carried = true))
                assertEquals("$after with no copy: it comes back and holds every app", START, next(after, meant, setupDone = false))
            }
            assertEquals("an update", STAY_OFF, next(UPDATE, meant, setupDone = false))
        }
        assertTrue("no copy: held", HeldStart.holds(HeldStart.byUser(null), setupDone = false, frozen = false))
        assertFalse("the copy back: not held", HeldStart.holds(HeldStart.byUser(null), setupDone = false, frozen = true))
        assertEquals("the copy came back, the wipe's own mark on onboarding not yet made", START, next(DEATH, meant = false, carried = true))
        for (carried in listOf(true, false)) {
            assertEquals("the bound holds there too", listOf(START, START, START, GIVE_UP), (0..3).map { next(DEATH, false, setupDone = false, it, carried) })
        }
    }

    @Test
    fun threeStartsInARowAreTheMost() {
        for (after in Return.After.entries) {
            assertEquals(listOf(START, START, START, GIVE_UP, GIVE_UP), (0..4).map { next(after, inARow = it) })
            assertEquals("not meant to run: nothing to give up", STAY_OFF, next(after, meant = false, inARow = 3))
        }
    }

    /**
     * What brings the tunnel back after a death is Android's to make again: a started service that nothing binds, in the
     * tunnel's own process, which the process's death ends with the tunnel. The tunnel's own is not made again (run 51065722188).
     */
    @Test
    fun theServiceAndroidMakesAgainIsBesideTheTunnelsInItsProcess() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        fun service(name: String) = checkNotNull(Regex("<service\\s[^>]*android:name=\"${Regex.escape(name)}\"[^>]*>").find(manifest)) { "$name is not in the manifest" }.value
        fun process(name: String) = Regex("android:process=\"([^\"]*)\"").find(service(name))?.groupValues?.get(1)
        val keeper = ".${Return.Keeper::class.java.name.substringAfterLast('.')}"
        assertEquals(process(".NetworkVpnService"), process(keeper))
        assertEquals(":network", process(keeper))
        for (name in listOf(keeper, ".CarriedJob", ".Return\$Untold")) assertTrue(name, service(name).contains("android:exported=\"false\""))
        // Android gives up a process that crashes twice at its start, and runs no job there: the last word is another's.
        assertEquals("what comes back is the network part's", ":network", process(".Return\$Untold"))
        assertEquals("the job is in a process that no crash of the network part's ends", ":returns", process(".CarriedJob"))
        assertEquals("which nothing else shares", 1, Regex("android:process=\":returns\"").findAll(manifest).count())
        assertFalse("a service that Android could bind as a VPN's is forgotten with the tunnel", service(keeper).contains("BIND_VPN_SERVICE"))
    }

    /** Android's `stopSelf()` ends the service with a newer start waiting: Off and On at once would leave the tunnel off. */
    @Test
    fun aStopNeverTakesANewerStartWithIt() {
        val service = java.io.File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readText()
        assertFalse("a stop names the start it ends with", Regex("""stopSelf\(\s*\)""").containsMatchIn(service))
        assertTrue(service.contains("stopSelf(lastStart)"))
    }

    @Test
    fun oneDeathAloneMakesNoSoundAndItsNoticeGoesWithTheReturn() {
        assertFalse("one death alone does not sound", Return.sounds(0))
        assertEquals("and its notice goes as soon as the tunnel is back", 0L, Return.noticeStaysMs(0))
        for (row in 1..2) {
            assertTrue("$row in a row before sound", Return.sounds(row))
            assertEquals("and stay a while, in which the next may come", Return.UP_MS, Return.noticeStaysMs(row))
        }
    }

    /** A notice that stands without having sounded would keep a later one of the same kind from it. */
    @Test
    fun aNoticeThatSoundsIsHeardOnce() {
        assertTrue("the first return's own, left as the process died before its tunnel was up", Return.goesFirst(sounds = true, inARow = 1, shownQuietly = false))
        assertTrue("this process's own first word", Return.goesFirst(sounds = true, inARow = 3, shownQuietly = true))
        assertFalse("the second return's has sounded", Return.goesFirst(sounds = true, inARow = 2, shownQuietly = false))
        assertFalse("a quiet one takes nothing away", Return.goesFirst(sounds = false, inARow = 0, shownQuietly = true))
    }

    /** Android waits half an hour for a service that crashed twice within a minute, by its record: one made again gets a new one. */
    @Test
    fun theServiceMadeAgainIsStartedAnewAndNeverEndedForAStartThatIsRefused() {
        fun done(madeAgain: Boolean, vararg allowed: Boolean): Pair<Boolean, List<String>> {
            val calls = mutableListOf<String>()
            val left = allowed.toMutableList()
            val started = Return.started(madeAgain, { calls += "start"; left.removeAt(0) }, { calls += "stop" })
            return started to calls
        }
        assertEquals(true to listOf("start"), done(false, true))
        assertEquals(true to listOf("start", "stop", "start"), done(true, true, true))
        assertEquals("refused: the one that runs stays", false to listOf("start"), done(true, false))
        assertEquals("asked again later", false to listOf("start", "stop", "start"), done(true, true, false))
    }

    @Test
    fun lostOrClosedSettingsSayNothingOfTheTunnel() {
        assertEquals(true, Return.meant(open = true, lost = false) { true })
        assertEquals(false, Return.meant(open = true, lost = false) { false })
        // Lost settings are open and empty: read as an answer, they would leave the tunnel off after a death.
        assertNull("lost", Return.meant(open = true, lost = true) { false })
        assertNull("not open", Return.meant(open = false, lost = false) { false })
        assertEquals("the tunnel comes back, and holds every app", START, next(DEATH, meant = Return.meant(open = true, lost = true) { false }))
    }

    @Test
    fun meantToRunIsThisBootsTunnelThatNobodyEnded() {
        fun meant(after: Return.After, ranIn: Int = 7, now: Int = 7, slotTaken: Boolean = false, job: Boolean = true, held: Boolean = true) =
            TunnelState.meantToRun(after, ranIn, now, slotTaken, job, held)
        for (after in Return.After.entries) {
            assertTrue("$after: it ran in this boot", meant(after))
            assertFalse("$after: another VPN took the slot", meant(after, slotTaken = true))
        }
        assertFalse("in the one before", meant(UPDATE, ranIn = 6))
        assertFalse("stopped by the user, who takes the boot away", meant(UPDATE, ranIn = -1))
        assertFalse("a phone that counts no boots", meant(UPDATE, ranIn = -1, now = -1))
        // A "Force stop" takes the job and tells the app nothing; so does a stop while the settings cannot be opened, for the disk.
        assertFalse("ended with its job taken away, whatever was opened since", meant(UPDATE, job = false))
        assertTrue("Android took no job, or a build that made none was updated", meant(UPDATE, job = false, held = false))
        // Android makes the service again, and runs the job, only for a tunnel that nobody ended.
        for (after in listOf(DEATH, UNTOLD)) assertTrue("$after before the start was written down", meant(after, ranIn = -1, held = false))
    }

    /** A job left behind by an end in between would start the tunnel twenty minutes after the user's stop. */
    @Test
    fun aJobThatGoesOnIsTakenBackWhereTheTunnelEndedMeanwhile() {
        fun done(vararg runs: Boolean): Pair<Boolean, List<String>> {
            val calls = mutableListOf<String>()
            val left = runs.toMutableList()
            return Carried.goesOn({ left.removeAt(0) }, { calls += "again" }, { calls += "take away" }) to calls
        }
        assertEquals(true to listOf("again"), done(true, true))
        assertEquals("ended in between", true to listOf("again", "take away"), done(true, false))
        assertEquals("no tunnel: it says so", false to emptyList<String>(), done(false))
    }

    @Test
    fun aStartThatFailedIsToldButTheUsersOwn() {
        assertTrue("a return", Return.tellsFailure(returning = true, byUser = false))
        assertTrue("Android's always-on VPN, as after an update", Return.tellsFailure(returning = false, byUser = HeldStart.byUser("android.net.VpnService")))
        assertFalse(Return.tellsFailure(returning = false, byUser = HeldStart.byUser(NetworkVpnService.ACTION_START)))
    }

    /** `VpnService` calls `onRevoke` on a binder's thread, and what a stop changes is the main thread's. */
    @Test
    fun aSlotTakenIsReadOnTheMainThreadAndLeavesNoTraceAfterAWipe() {
        val service = java.io.File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readText()
        val body = service.substringAfter("override fun onRevoke() {").substringBefore("\n    }\n")
        assertEquals("nothing before the main thread", "main.post {", body.lines().map(String::trim).first { it.isNotEmpty() && !it.startsWith("//") })
        assertFalse("after a wipe it is not written", TunnelState.taken(leavesNoTrace = true))
        assertTrue("but known, so that no tile takes the slot back", TunnelState.takenUnwritten)
        assertTrue("else it is written", TunnelState.taken(leavesNoTrace = false))
        val prefs = MemoryPreferences(mapOf("boot" to 7))
        TunnelState.revoked(prefs)
        assertEquals(mapOf<String, Any>("slot_taken" to true), prefs.all)
    }
}
