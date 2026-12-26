package org.visadahyu.datapavan.network.outside

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.CHAT
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.CHAT_APP
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.DOWNLOADS
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.MAIL
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.MAIL_APP
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.OWN
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.VIDEO
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.VIDEO_APP
import org.visadahyu.datapavan.network.outside.MadeUpPhone.Companion.VIDEO_OUT

/** What is said to have gone outside the tunnel, on a made-up phone (BH4; the audit of its design, findings 1 to 4, 10, 12 and 14). */
class LedgerTest {
    private val phone = MadeUpPhone()
    private val ledger get() = phone.ledger
    private val line get() = ledger.told().single()

    /** Something always moves on a phone. */
    private val life = { phone.move(MAIL, 40, 10) }

    // --- A stretch without the tunnel ---------------------------------------------------------------------------------

    /** Stops the tunnel for [ms], in which [each] happens every second, and starts it again; what is said of it 40 s after. */
    private fun stretch(ms: Long, after: () -> Unit = life, each: () -> Unit): Ways? {
        phone.stop()
        phone.pass(ms, each)
        phone.start(phone.outside, "stretch")
        phone.pass(40_000, after)
        assertTrue("the stretch waits for its sum for good", "stretch" in phone.told)
        return phone.told["stretch"]
    }

    @Test
    fun aMinuteWithoutTheTunnelHasWhatMovedInIt() {
        phone.start()
        phone.pass(5_000) { phone.move(VIDEO, 500_000, 10_000) }
        val ways = stretch(60_000) { phone.move(VIDEO, 1_000_000, 50_000) }!!
        // 61 MB, less what the tunnel carried beside the first reading: what moved before the second reading, 2 s after the stop, may be missing.
        assertTrue("$ways", ways.received in 57_000_000..61_000_000 && ways.sent in 2_850_000..3_050_000)
        assertFalse("no reading is kept once nothing waits for the next", ledger.begun)
    }

    /** As after a clear under the profile: "Now" has no such stretch any more. */
    @Test
    fun aStartWithNoStretchOfItsOwnLeavesNothingWaiting() {
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000, life)
        phone.start()
        assertFalse(ledger.waits)
        val asked = phone.readings
        phone.pass(3_600_000, life)
        assertEquals("nothing is to be proven", asked, phone.readings)
    }

    /** The end-to-end test's list of the apps inside: every other app is outside, and nothing is said. */
    @Test
    fun aStretchBeforeATunnelWhoseListIsNotKnownHasNoSum() {
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.start(null, "started")
        assertEquals(mapOf<Any, Ways?>("started" to null), phone.told)
        // Or one that becomes unknown before the sum is there.
        phone.countsAtChanges = false
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.start(stretch = "changed")
        assertFalse("changed" in phone.told)
        ledger.interrupted()
        ledger.changed(phone.now, null)
        assertTrue("changed" in phone.told)
        assertNull(phone.told["changed"])
    }

    /** Android's old count holds what the tunnel carried until the stop, and it is not known to be old. */
    @Test
    fun whatIsKnownOfAnEarlierTimeIsNoBeginning() {
        phone.countsAtChanges = false
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(100_000) { phone.move(MAIL, 1_000_000, 0) }
        phone.askedByAnother()
        phone.pass(5_000) {
            phone.move(MAIL, 1_000_000, 0)
            phone.askedByAnother()
        }
        phone.stop()
        phone.pass(10_000)
        phone.start(VIDEO_OUT, "stretch")
        phone.pass(60_000, life)
        assertEquals("the mail app moved nothing in it", mapOf<Any, Ways?>("stretch" to null), phone.told)
    }

    @Test
    fun aQuietPhonesStretchBeginsWithAndroidsNextCount() {
        phone.start()
        phone.pass(60_000)
        // Nothing moved as the tunnel ended, so that the two first readings are alike: the third is made 16.5 s after them.
        val ways = stretch(60_000, after = {}) { phone.move(VIDEO, 1_000_000, 0) }!!
        assertTrue("$ways", ways.received in 40_000_000..61_000_000)
    }

    @Test
    fun aShortStretchIsSaidOnlyWhereAndroidCountedByItself() {
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000_000, 0) }
        assertNotNull(stretch(5_000) { phone.move(VIDEO, 1_000_000, 0) })
        val other = MadeUpPhone(countsAtChanges = false)
        other.start()
        other.pass(20_000) { other.move(VIDEO, 1_000_000, 0) }
        other.stop()
        other.pass(5_000) { other.move(VIDEO, 1_000_000, 0) }
        other.start(stretch = "short")
        other.pass(60_000) { other.move(VIDEO, 1_000_000, 0) }
        assertEquals("nothing proves that its beginning was counted", mapOf<Any, Ways?>("short" to null), other.told)
    }

    @Test
    fun whatTheTunnelStillCarriedAsItEndedIsNoneOfIt() {
        phone.countsAtChanges = false
        phone.countsWithin = true
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000_000, 0) }
        // Android counted beside the first reading, and the tunnel carried another second's after that.
        phone.stop()
        phone.pass(60_000)
        phone.countsWithin = false
        phone.start(stretch = "stretch")
        phone.pass(40_000, life)
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
    }

    @Test
    fun aStretchTooShortForItsBeginningHasNoSum() {
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000_000, 0) }
        assertNull("its second reading was made with the start under way", stretch(1_000) { phone.move(VIDEO, 1_000_000, 0) })
        val asked = phone.readings
        phone.pass(3_600_000, life)
        assertEquals(asked, phone.readings)
    }

    @Test
    fun anEndThatIsNeverProvenLeavesTheSumUnknown() {
        phone.start()
        phone.pass(20_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.countsAtChanges = false
        phone.askedByAnother()
        phone.start(stretch = "stretch")
        phone.pass(60_000) {
            phone.move(VIDEO, 1_000_000, 0)
            phone.askedByAnother()
        }
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
        val asked = phone.readings
        phone.pass(3_600_000, life)
        assertEquals("nor is Android asked for it for good", asked, phone.readings)
    }

    @Test
    fun anInterfaceThatCountsLessThanWasReadFromItIsNotUsed() {
        phone.interfacesCount = false
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(CHAT, 1_000_000, 1_000_000) }
        phone.start(stretch = "stretch")
        phone.pass(40_000) { phone.move(CHAT, 0, 1_000) }
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
    }

    @Test
    fun anUpdateThatDownloadsAcrossTheStartIsNoneOfIt() {
        phone.start()
        phone.pass(5_000, life)
        // Nothing of an app's goes out in the stretch itself; the download provider then fetches 5 MB a second for one, in the tunnel.
        val ways = stretch(60_000, after = { phone.move(VIDEO, 5_000_000, 20_000, by = DOWNLOADS) }) {}
        assertNull("the tunnel carried all of it, for the provider", ways)
    }

    @Test
    fun aFloodAcrossTheStartIsNoneOfIt() {
        phone.start()
        phone.pass(5_000, life)
        val ways = stretch(60_000, after = {
            phone.move(CHAT, 0, 1_000_000)
            phone.flood(VIDEO, bytes = 90_000_000, from = CHAT, share = 500_000)
        }) {}
        assertNull("an app's packets that the tunnel dropped give it a share of another's", ways)
    }

    @Test
    fun whatTheInterfacesDroppedIsTakenOffWhatWasSent() {
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(CHAT, 1_000_000, 1_000_000) }
        phone.start(stretch = "stretch")
        phone.flood(VIDEO, bytes = 20_000_000, from = CHAT, share = 0)
        // What the tunnel carries meanwhile was not dropped: it is taken off once.
        phone.pass(40_000) { phone.move(MAIL, 40, 4_000_000) }
        val ways = phone.told["stretch"]!!
        assertTrue("$ways", ways.sent in 32_000_000..41_000_000 && ways.received in 56_000_000..61_000_000)
    }

    @Test
    fun anAppLeftOutIsNoneOfItOnEitherSide() {
        phone.start(VIDEO_OUT)
        phone.pass(5_000) { phone.move(VIDEO, 2_500_000, 0) }
        val streams = {
            phone.move(VIDEO, 2_500_000, 0)
            life()
        }
        val ways = stretch(60_000, after = streams, each = streams)!!
        assertTrue("the video app is outside before, in and after it: $ways", ways.received <= 2_400)
        // Left out only before it: taken back with the start.
        phone.stop()
        phone.pass(60_000, streams)
        phone.start(LeftOutside(), "taken back")
        phone.pass(40_000, streams)
        assertTrue("${phone.told["taken back"]}", (phone.told["taken back"]?.received ?: 0) <= 2_400)
        // Left out only since the start after the stretch.
        phone.stop()
        phone.pass(60_000) { phone.move(CHAT, 1_000_000, 0) }
        phone.start(LeftOutside(mapOf(CHAT_APP to CHAT), setOf(CHAT)), "second")
        phone.pass(40_000) { phone.move(CHAT, 1_000_000, 0) }
        assertNull(phone.told["second"])
        // And one the user leaves out just after the start, before the sum is known.
        phone.countsAtChanges = false
        phone.stop()
        phone.pass(60_000)
        phone.start(LeftOutside(), "third")
        phone.pass(1_000)
        phone.change(LeftOutside(mapOf(MAIL_APP to MAIL), setOf(MAIL)))
        phone.pass(40_000) { phone.move(MAIL, 1_000_000, 0) }
        assertTrue("third" in phone.told)
        assertNull(phone.told["third"])
    }

    @Test
    fun androidsOwnPartsAndSharedConnectionsAreNoApps() {
        phone.start()
        phone.pass(5_000, life)
        val ways = stretch(60_000, after = {}) {
            for (uid in listOf(0, 1_000, -5, -4, 1_001_000, OWN)) phone.move(uid, 1_000_000, 1_000_000)
        }
        assertNull(ways)
        assertFalse(Ledger.isApp(-5))
        assertTrue(Ledger.isApp(1_010_123))
        assertTrue("an app's SDK sandbox is left out with it", Ledger.isOutside(20_201, setOf(VIDEO)))
        assertFalse(Ledger.isOutside(20_202, setOf(VIDEO)))
    }

    @Test
    fun aBeginningReadTooLateIsNone() {
        phone.start()
        phone.pass(5_000, life)
        // As a process that Android froze ten seconds after the stop, and woke a minute later.
        phone.lateBy = 40_000
        phone.stop()
        phone.pass(300_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.lateBy = 0
        phone.start(stretch = "stretch")
        phone.pass(40_000, life)
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
    }

    @Test
    fun aStretchThatBeganInAnotherProcessHasNoSum() {
        phone.start(stretch = "after a death")
        assertEquals(mapOf<Any, Ways?>("after a death" to null), phone.told)
    }

    @Test
    fun anAppRemovedInItLeavesItsSumUnknown() {
        phone.start()
        phone.move(CHAT, 5_000_000, 0)
        phone.pass(20_000, life)
        val ways = stretch(60_000) {
            phone.move(VIDEO, 1_000_000, 0)
            phone.move(CHAT, -80_000, 0)
        }
        assertNull(ways)
        // Its sent bytes alone, and the whole of it.
        for (goes in listOf({ phone.move(CHAT, 0, -1) }, { phone.removed(CHAT) })) {
            phone.move(CHAT, 5_000_000, 5_000_000)
            phone.pass(20_000, life)
            phone.told.clear()
            assertNull(stretch(60_000) {
                phone.move(VIDEO, 1_000_000, 0)
                goes()
            })
        }
    }

    @Test
    fun aStopBeforeTheSumIsKnownEndsIt() {
        phone.countsAtChanges = false
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.start(stretch = "first")
        phone.stop()
        assertEquals(mapOf<Any, Ways?>("first" to null), phone.told)
    }

    /**
     * A tunnel set up again just after its start, as where the network has its addresses, lets apps out for a moment that is told as a
     * stretch of its own: what they move in it is none of the one before.
     */
    @Test
    fun aSetUpAgainBeforeTheSumIsKnownLeavesItUnknown() {
        phone.countsAtChanges = false
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(CHAT, 1_000, 0) }
        phone.start(stretch = "stretch")
        phone.pass(5_000, life)
        phone.setUpAgain { phone.move(VIDEO, 3_000_000, 0) }
        phone.pass(60_000, life)
        assertEquals("60 kB moved in it, and not three megabytes", mapOf<Any, Ways?>("stretch" to null), phone.told)
        // One made once the sum is told takes nothing back, nor one while the tunnel's end is still being proven.
        val ways = stretch(60_000) { phone.move(CHAT, 1_000, 0) }
        assertNotNull(ways)
        phone.setUpAgain { phone.move(VIDEO, 3_000_000, 0) }
        phone.pass(60_000, life)
        assertEquals(ways, phone.told["stretch"])
        phone.stop()
        ledger.interrupted()
        assertTrue("its beginning goes on", ledger.waits)
    }

    /** The phone slept as the tunnel came back: an hour later all that went around since would be told as the stretch's. */
    @Test
    fun anEndReadLongAfterItIsNone() {
        for ((late, known) in listOf(20_000L to true, 35_000L to false)) {
            val phone = MadeUpPhone()
            phone.start()
            phone.pass(5_000) { phone.move(MAIL, 40, 10) }
            phone.stop()
            phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
            phone.lateBy = late
            phone.start(stretch = "stretch")
            phone.pass(300_000) { phone.move(MAIL, 40, 10) }
            assertTrue("stretch" in phone.told)
            assertEquals("$late ms late", known, phone.told["stretch"] != null)
        }
    }

    /**
     * An old kernel counts a tenth to a third more than was sent (the lab's A40), in the tunnel too: "at least" would be false of what
     * apps sent, most of all where they sent nothing outside. What they received is counted as it is.
     */
    @Test
    fun whereAndroidCountsSentBytesTooHighOnlyWhatWasReceivedIsSaid() {
        val old = MadeUpPhone(countsHigh = true)
        val uploads = { old.move(VIDEO, 1_000, 2_000_000) }
        old.start()
        old.pass(20_000, uploads)
        old.stop()
        old.pass(60_000) {}
        old.start(stretch = "quiet")
        old.pass(40_000, uploads)
        assertEquals("nothing went outside", mapOf<Any, Ways?>("quiet" to null), old.told)
        old.stop()
        old.pass(60_000) { old.move(CHAT, 1_000_000, 1_000_000) }
        old.start(stretch = "busy")
        old.pass(40_000, uploads)
        val ways = old.told["busy"]!!
        assertTrue("$ways", ways.sent == 0L && ways.received in 57_000_000..61_000_000)
    }

    // --- The apps left out --------------------------------------------------------------------------------------------

    @Test
    fun anAppLeftOutHasWhatAndroidCountedFromAProvenBeginningToAProvenEnd() {
        val at = phone.now
        phone.start(VIDEO_OUT)
        assertNull("nothing is said before it is proven", line.most)
        phone.pass(3_600_000) { phone.move(VIDEO, 1_000, 100) }
        assertEquals("nothing reads while \"Now\" is not on the screen", at, line.from)
        ledger.shown(phone.now)
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 100) }
        val told = line
        val most = told.most!!
        assertTrue("$told", told.one && told.from - at < 20_000 && told.to!! - at in 3_600_000..3_601_000)
        // 3,600 s and what moved until it was read, less what moved before its beginning was.
        val moved = (told.to!! - told.from) / 1_000 * 1_000
        assertTrue("$told", most.received in moved - 2_000..moved + 19_000 && most.sent in moved / 10 - 200..moved / 10 + 1_900)
        phone.stop()
        assertEquals("with the tunnel off every app is outside", emptyList<LeftOutLine>(), ledger.told())
    }

    @Test
    fun overMobileDataItIsTheSame() {
        phone.mobile = true
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 100) }
        assertTrue("$line", line.most!!.received in 30_000..42_000 && line.most!!.sent in 3_000..4_200)
        phone.stop()
        phone.pass(60_000) { phone.move(CHAT, 1_000_000, 0) }
        phone.start(stretch = "stretch")
        phone.pass(40_000, life)
        assertTrue("${phone.told}", phone.told["stretch"]!!.received in 56_000_000..61_000_000)
    }

    /** The engine's count from before a reading goes with what that reading's beginning proves, not the one from after it. */
    @Test
    fun whatTheTunnelCarriedWithinAReadingIsTakenOff() {
        phone.countsAtChanges = false
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 0) }
        // As the first reading is answered, Android counts by itself, and the tunnel then carries 5 MB more for the app.
        phone.within = {
            phone.within = {}
            phone.move(MAIL, 40, 10)
            phone.count()
            phone.move(VIDEO, 5_000_000, 0)
        }
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(120_000, life)
        assertEquals("${line}", 0L, line.most!!.received)
    }

    @Test
    fun whileAnotherAppGoesOnAskingNoEndIsProven() {
        phone.start(VIDEO_OUT)
        phone.pass(60_000, life)
        ledger.shown(phone.now)
        phone.countsAtChanges = false
        // A data meter that asks every five seconds: Android goes on with an old count.
        phone.pass(600_000) {
            phone.move(VIDEO, 1_000_000, 0)
            if (phone.now % 5_000 < 1_000) phone.askedByAnother()
        }
        assertNull("ten minutes of video are not \"no traffic\", nor a smaller amount", line.most)
    }

    @Test
    fun noTrafficIsSaidOnlyBetweenProvenEnds() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000, life)
        assertEquals(Ways(), line.most)
        assertTrue(line.to!! > line.from)
    }

    @Test
    fun whatAnAppMovedInsideBeforeItWasLeftOutIsTakenOff() {
        phone.start()
        phone.pass(30_000) { phone.move(VIDEO, 5_000_000, 100_000) }
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 10) }
        assertTrue("${line.most}", line.most!!.received <= 60_000 && line.most!!.sent <= 600)
        // Taken back, it has no line; the other goes on through the setup.
        val from = line.from
        phone.change(LeftOutside(VIDEO_OUT.leftOut + (MAIL_APP to MAIL), setOf(VIDEO, MAIL)))
        phone.pass(60_000, life)
        assertEquals(from, ledger.told().first { it.uid == VIDEO }.from)
        phone.change(LeftOutside(mapOf(MAIL_APP to MAIL), setOf(MAIL)))
        assertEquals(listOf(MAIL), ledger.told().map { it.uid })
    }

    /** What Android had not counted of the app's traffic inside is not told as outside, whoever carried it for the app. */
    @Test
    fun anOldCountIsNoBeginning() {
        phone.countsAtChanges = false
        phone.start(LeftOutside(mapOf(MAIL_APP to MAIL), setOf(MAIL)))
        ledger.shown(phone.now)
        phone.pass(60_000, life)
        phone.askedByAnother()
        phone.move(VIDEO, 50_000_000, 0, by = DOWNLOADS)
        phone.change(VIDEO_OUT)
        phone.pass(120_000, life)
        assertEquals(Ways(), line.most)
    }

    @Test
    fun whatTheTunnelStillCarriedForItAsTheListChangedIsTakenOff() {
        phone.countsAtChanges = false
        phone.countsWithin = true
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 5_000_000, 0) }
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(120_000, life)
        assertEquals("the last second's 5 MB went through the tunnel", Ways(), line.most)
    }

    /**
     * An app in the middle of a download as it is left out: the tunnel carried 10 MB more for it after the first reading, which Android's
     * count at the second holds already. Taken off what it then moved outside, they would make "no traffic" of its 6 MB there.
     */
    @Test
    fun whatTheTunnelCarriedBeforeItsWindowBeginsIsNotTakenOffWhatCameAfter() {
        for (way in listOf(Ways(1, 0), Ways(0, 1))) {
            val phone = MadeUpPhone()
            fun move(bytes: Long) = phone.move(VIDEO, way.received * bytes, way.sent * bytes)
            phone.countsWithin = true
            phone.start()
            phone.pass(20_000) { move(5_000_000) }
            val at = phone.now
            // With another app, which the user takes back five seconds later: the beginning is not settled by then.
            phone.change(LeftOutside(VIDEO_OUT.leftOut + (CHAT_APP to CHAT), setOf(VIDEO, CHAT)))
            phone.pass(5_000) { move(100_000) }
            phone.countsWithin = false
            phone.change(VIDEO_OUT)
            phone.pass(3_600_000) { move(100_000) }
            phone.ledger.shown(phone.now)
            phone.pass(20_000) { move(100_000) }
            val told = phone.ledger.told().single()
            val truth = (told.to!! - told.from) * 100
            val most = told.most!!.let { it.received + it.sent }
            assertTrue("$told, of some $truth", most in truth - 200_000..truth + 2_000_000)
            assertTrue("it begins as the app was left out, not as \"Now\" was opened: $told", told.from - at < 40_000)
        }
    }

    /**
     * The same where another app goes on asking, so that Android's count does not change and nothing better than the first beginning comes:
     * the window is told from when that count was read, never from a later answer that is the same.
     */
    @Test
    fun aBeginningReadAgainWithoutANewCountIsNoLaterOne() {
        phone.countsWithin = true
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 0) }
        phone.change(VIDEO_OUT)
        val from = phone.now
        phone.pass(60_000) {
            phone.move(VIDEO, 100_000, 0)
            phone.askedByAnother()
        }
        phone.pass(600_000) { phone.move(VIDEO, 100_000, 0) }
        ledger.shown(phone.now)
        phone.pass(20_000) { phone.move(VIDEO, 100_000, 0) }
        assertTrue("$from: $line", line.from - from < 5_000 && line.most!!.received in 65_000_000..69_000_000)
    }

    /**
     * An old connection that goes on in the tunnel for as long as a beginning is looked for, while Android counts just after each reading and
     * gives that count at the next: what the tunnel carried from the count to the answer is taken off too.
     */
    @Test
    fun whatTheTunnelCarriedBetweenACountAndItsAnswerIsNotSaidAsOutside() {
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 0) }
        phone.countsAtChanges = false
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        var read = 0
        phone.pass(60_000) {
            phone.carriedStill(VIDEO, 1_000)
            if (phone.readings != read) phone.count()
            read = phone.readings
            phone.askedByAnother()
        }
        phone.pass(120_000, life)
        assertNull("$line", line.most)
    }

    /** An app taken back leaves the others' windows as they are: Android is asked once as the list changes, and nothing is to be proven. */
    @Test
    fun anAppTakenBackAsksForNoNewBeginning() {
        phone.start(LeftOutside(VIDEO_OUT.leftOut + (CHAT_APP to CHAT), setOf(VIDEO, CHAT)))
        phone.pass(60_000, life)
        val asked = phone.readings
        phone.change(VIDEO_OUT)
        phone.pass(3_600_000, life)
        assertEquals(asked + 1, phone.readings)
    }

    /** What Android counted and the tunnel carried is not "no traffic", though nothing is left of it; nor is it told as outside. */
    @Test
    fun anAppWhoseOldConnectionGoesOnInTheTunnelIsNotSaidToHaveNoTraffic() {
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 0) }
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(120_000) { phone.carriedStill(VIDEO, 1_000) }
        assertNull("$line", line.most)
        phone.pass(120_000) {
            phone.carriedStill(VIDEO, 1_000)
            phone.move(VIDEO, 1_000_000, 0)
        }
        assertTrue("$line", line.most!!.received in 50_000_000..139_000_000)
    }

    @Test
    fun whatAndroidsOwnPartsAndNobodyMovedGivesTwoBoundsToo() {
        for (by in listOf(1_051, null)) {
            val phone = MadeUpPhone()
            phone.start(VIDEO_OUT)
            phone.ledger.shown(phone.now)
            phone.pass(60_000) { phone.move(MAIL, 40, 10) }
            phone.pass(60_000) {
                phone.move(VIDEO, 100_000, 0)
                phone.move(MAIL, 90_000, 0, by = by)
            }
            assertFalse("$by: ${phone.ledger.told()}", phone.ledger.told().single().one)
        }
    }

    /**
     * Connections Android names no app for, as all are on an Android 10 that is no longer asked: what the tunnel still carried of
     * the app as it was left out is nobody's to the engine, so that the most holds it, and the least must not. And a stretch's sum has
     * none of what nobody moved.
     */
    @Test
    fun whatTheTunnelCarriedUnderNoNameIsNeverSaidAsOutsideAlone() {
        phone.countsAtChanges = false
        phone.countsWithin = true
        phone.start()
        phone.pass(20_000) { phone.move(VIDEO, 5_000_000, 0, by = null) }
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(120_000, life)
        val told = line
        assertFalse("$told", told.one)
        assertEquals("the last second's 5 MB may be the tunnel's", 0L, told.least.received)
        assertEquals(5_000_000L, told.most!!.received)
        val other = MadeUpPhone()
        other.start()
        other.pass(5_000) { other.move(MAIL, 40, 10) }
        other.stop()
        other.pass(60_000)
        other.start(stretch = "stretch")
        other.pass(40_000) { other.move(VIDEO, 5_000_000, 10_000, by = null) }
        assertEquals(mapOf<Any, Ways?>("stretch" to null), other.told)
    }

    @Test
    fun aDownloadThatAndroidMadeForItGivesTwoBounds() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(20_000, life)
        // Android's download provider is inside, and Android counts for the app that asked.
        phone.pass(60_000) {
            phone.move(VIDEO, 100_000, 0)
            phone.move(VIDEO, 100_000, 0, by = DOWNLOADS)
        }
        val told = line
        assertFalse("$told", told.one)
        assertTrue("$told", told.least.received in 0..6_000_000 && told.most!!.received >= 6_000_000)
        // What a service moved before its line began is no part of it.
        val later = MadeUpPhone()
        later.start()
        later.pass(30_000) { later.move(MAIL, 1_000_000, 0, by = DOWNLOADS) }
        later.pass(5_000) { later.move(MAIL, 40, 10) }
        later.change(VIDEO_OUT)
        later.ledger.shown(later.now)
        later.pass(60_000) { later.move(VIDEO, 1_000, 0) }
        assertTrue("${later.ledger.told()}", later.ledger.told().single().let { it.one && it.most!!.received > 20_000 })
        // A little of it is not worth two numbers.
        assertTrue(LeftOutLine(VIDEO, listOf(VIDEO_APP), 0, 1, Ways(95, 50), Ways(100, 50)).one)
        assertFalse(LeftOutLine(VIDEO, listOf(VIDEO_APP), 0, 1, Ways(100, 40), Ways(100, 50)).one)
        assertFalse(LeftOutLine(VIDEO, listOf(VIDEO_APP), 0, 1, Ways(94, 50), Ways(100, 50)).one)
    }

    /** An app's SDK sandbox has a UID of its own, 10,000 above, which Android leaves out of the VPN with the app's. */
    @Test
    fun whatItsSdkSandboxMovedIsTheApps() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 100) }
        val before = line.most!!
        phone.move(VIDEO + 10_000, 5_000_000, 70_000)
        phone.pass(61_000) { phone.move(VIDEO, 1_000, 100) }
        val more = line.most!! - before
        assertTrue("$more", more.received in 5_000_000..5_070_000 && more.sent in 70_000..77_000)
        assertTrue("one number: $line", line.one)
    }

    @Test
    fun aHoldAndAnAppInstalledAnewHaveNoLine() {
        phone.start(LeftOutside())
        assertEquals(emptyList<LeftOutLine>(), ledger.told())
        phone.change(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000, life)
        assertEquals(1, ledger.told().size)
        // Installed anew it has another UID, which is inside the running tunnel.
        phone.installed[VIDEO_APP] = 10_300
        phone.pass(60_000, life)
        assertEquals(emptyList<LeftOutLine>(), ledger.told())
    }

    @Test
    fun ofTwoAppsThatShareAUidTheOneInstalledAnewGoes() {
        phone.installed["player"] = VIDEO
        phone.start(LeftOutside(mapOf(VIDEO_APP to VIDEO, "player" to VIDEO), setOf(VIDEO)))
        ledger.shown(phone.now)
        phone.pass(40_000) { phone.move(VIDEO, 1_000, 0) }
        assertEquals(listOf("player", VIDEO_APP), line.packages)
        phone.pass(20_000) { phone.move(VIDEO, 1_000, 0) }
        val most = line.most
        assertNotNull(most)
        ledger.check { app -> if (app == "player") 10_300 else VIDEO }
        assertEquals("the other's name goes, and the amount stays", listOf(VIDEO_APP) to most, line.packages to line.most)
        // Both named by a new list, it is a line of both.
        phone.change(VIDEO_OUT)
        phone.change(LeftOutside(mapOf(VIDEO_APP to VIDEO, "player" to VIDEO), setOf(VIDEO)))
        assertEquals(listOf("player", VIDEO_APP), line.packages)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 0) }
        val told = line
        phone.installed["player"] = 10_300
        phone.pass(125_000) { phone.move(VIDEO, 1_000, 0) }
        assertEquals(listOf(VIDEO_APP), line.packages)
        assertEquals("its window goes on", told.from, line.from)
        assertTrue("$told, $line", line.most!!.received >= told.most!!.received + 60_000)
    }

    @Test
    fun aToolThatDatapavanLeftOutHasNoLineAndIsNoneOfAStretch() {
        val tool = LeftOutside(emptyMap(), setOf(CHAT))
        phone.start(tool)
        phone.pass(5_000, life)
        assertEquals(emptyList<LeftOutLine>(), ledger.told())
        assertNull(stretch(60_000, after = {}) { phone.move(CHAT, 1_000_000, 0) })
    }

    @Test
    fun aCountThatFallsBeginsAnew() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        for (less in listOf(Ways(1_000_000, 0), Ways(0, 1_000_000))) {
            phone.pass(200_000) { phone.move(VIDEO, 1_000, 1_000) }
            assertTrue("$line", line.most!!.received in 1_000..200_000 && line.most!!.sent in 1_000..200_000)
            val from = line.from
            phone.move(VIDEO, -less.received, -less.sent)
            phone.pass(61_000, life)
            assertTrue("$less: ${line.from}", line.most == null && line.from > from)
        }
    }

    // --- What is lost, and what is forgotten --------------------------------------------------------------------------

    @Test
    fun withoutUsageAccessNothingIsSaidAndAfterItAllBeginsAnew() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 0) }
        assertNotNull(line.most)
        phone.access = false
        phone.pass(120_000) { phone.move(VIDEO, 1_000, 0) }
        assertNull(line.most)
        assertTrue("it is not asked again and again", phone.readings < 12)
        phone.access = true
        val back = phone.now
        phone.pass(120_000) { phone.move(VIDEO, 1_000, 0) }
        assertTrue("$line", line.from >= back && line.most!!.received <= 120_000)
    }

    /** Back from Android's page, where the user allowed it: "Now" asks at once, and not when the wait after the last answer is over. */
    @Test
    fun aScreenComeBackAsksAtOnceWhereNothingIsKnown() {
        phone.access = false
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(2_000, life)
        val asked = phone.readings
        phone.access = true
        ledger.shown(null)
        phone.pass(6_000, life)
        assertEquals("nobody looks", asked, phone.readings)
        ledger.shown(phone.now)
        phone.pass(1, life)
        assertEquals(asked + 1, phone.readings)
    }

    @Test
    fun accessLostInAStretchLeavesItsSumUnknown() {
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(30_000) { phone.move(VIDEO, 1_000, 0) }
        phone.access = false
        phone.start(stretch = "stretch")
        phone.pass(5_000, life)
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
    }

    @Test
    fun aClearLeavesNothingOfBeforeIt() {
        phone.start(VIDEO_OUT)
        ledger.shown(phone.now)
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 1_000_000) }
        ledger.clear(phone.now, goesOn = false)
        assertNull(line.most)
        assertFalse("a reading of before it is still held", ledger.begun)
        // "Now" was on the screen as it went off, and nobody says that it left.
        val asked = phone.readings
        phone.pass(3_600_000) { phone.move(VIDEO, 1_000_000, 0) }
        assertEquals("nothing is read while the screen is off", asked, phone.readings)
        // The screen comes on: what is said is of this session, though Android's last count was made long before.
        val on = phone.now
        ledger.clear(on, goesOn = true)
        ledger.shown(on)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 10) }
        val told = line
        assertTrue("$told", told.from >= on && told.most!!.received <= 60_000 && told.most.sent <= 600)
    }

    /** At a screen-on the beginning of the new session is read, "Now" open or not, and nothing where no app is left out. */
    @Test
    fun aClearAtAScreenOnBeginsAnewByItself() {
        phone.start(VIDEO_OUT)
        phone.pass(60_000, life)
        val on = phone.now
        ledger.clear(on, goesOn = true)
        phone.pass(3_600_000) { phone.move(VIDEO, 1_000, 0) }
        ledger.shown(phone.now)
        phone.pass(40_000) { phone.move(VIDEO, 1_000, 0) }
        assertTrue("$line", line.from in on..on + 40_000 && line.most!!.received >= 3_500_000)
        // With "Now" open meanwhile, it goes on showing.
        ledger.clear(phone.now, goesOn = true)
        phone.pass(60_000) { phone.move(VIDEO, 1_000, 0) }
        assertNotNull(line.most)
        val nobody = MadeUpPhone()
        nobody.start()
        nobody.ledger.clear(nobody.now, goesOn = true)
        nobody.pass(60_000) { nobody.move(MAIL, 40, 10) }
        assertEquals(0, nobody.readings)
    }

    @Test
    fun aClearWithinAStretchLeavesItsSumUnknown() {
        phone.start()
        phone.pass(5_000, life)
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        ledger.clear(phone.now, goesOn = false)
        assertFalse(ledger.waits)
        phone.start(stretch = "stretch")
        phone.pass(40_000, life)
        assertEquals(mapOf<Any, Ways?>("stretch" to null), phone.told)
        // And one that waits for its sum as the screen goes off is told at once that there is none.
        phone.stop()
        phone.pass(60_000) { phone.move(VIDEO, 1_000_000, 0) }
        phone.start(stretch = "second")
        ledger.clear(phone.now, goesOn = false)
        assertTrue("second" in phone.told && phone.told["second"] == null)
    }

    // --- How often Android is asked ------------------------------------------------------------------------------------

    @Test
    fun aTunnelThatLeavesNobodyOutAsksNothing() {
        phone.start()
        ledger.shown(phone.now)
        phone.pass(3_600_000, life)
        assertEquals(0, phone.readings)
        phone.stop()
        phone.pass(3_600_000, life)
        assertTrue("a stop asks for its beginning alone: ${phone.readings}", phone.readings in 2..4)
    }

    @Test
    fun whileItShowsItIsReadOnceAMinuteAndElseNot() {
        phone.start(VIDEO_OUT)
        phone.pass(120_000, life)
        assertTrue("${phone.readings}", phone.readings in 2..4)
        ledger.shown(phone.now)
        val before = phone.readings
        phone.pass(3_600_000, life)
        assertTrue("${phone.readings - before}", phone.readings - before in 59..64)
        ledger.shown(null)
        val after = phone.readings
        phone.pass(3_600_000, life)
        assertEquals(after, phone.readings)
    }
}
