package org.visadahyu.datapavan.network.ui

import java.io.File
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.BenchRecord
import org.visadahyu.datapavan.network.sensors.Candidates
import org.visadahyu.datapavan.network.sensors.SensorBench
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound
import org.visadahyu.datapavan.network.sensors.SensorKind

/** What "Now" holds of the sensor log, along uses that begin, a clear, a wipe and a day being read while a page is open. */
class SensorsHeldTest {
    private val microphone = SensorsAsked(SensorKind.MICROPHONE)
    private val hour = 3_600_000L

    private fun phone(bench: SensorBench, vararg apps: String) =
        SensorUses.Phone(apps.associateWith { SensorUses.OnPhone(it, 10_201, withPhone = false) }, emptyMap(), bench.wall, ZoneOffset.UTC)

    /** The activity's second: a look, and a copy where it is wanted; whether one was taken. */
    private fun SensorsHeld.second(bench: SensorBench, during: () -> Unit = {}): Boolean {
        val clears = clears
        val changes = bench.watch.look()
        if (!wants(changes, bench.wall)) return false
        val now = bench.watch.snapshot()
        during()
        took(clears, changes, now, phone(bench, FIXTURE), profile = false)
        return true
    }

    private fun SensorsHeld.uses() = sensorPage(view, checkNotNull(view.asked), open = false).filterIsInstance<Part.Use>().map { it.card.number }

    private fun recorder() = SensorBench().also {
        it.service(FIXTURE, Candidates.TYPE_MICROPHONE)
        it.recordings(sound(17))
        it.pass(20_000)
        it.recordings()
        it.pass(20_000)
    }

    /** The log is copied when it changed, not each second; at a day's turn too, by whose name the times are told. */
    @Test
    fun aCopyIsTakenOnlyWhenTheLogChanged() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        assertTrue(held.second(bench))
        repeat(100) {
            bench.pass(1_000)
            assertFalse("second $it", held.second(bench))
        }
        bench.camera("0", inUse = true)
        assertTrue(held.second(bench))
        bench.pass(10_000)
        held.second(bench)
        var taken = 0
        repeat(14) {
            bench.pass(hour)
            if (held.second(bench)) taken++
        }
        assertEquals("six hours of the log, and midnight", 2, taken)
        bench.watch.stop()
        assertTrue("the VPN went off", held.second(bench))
        assertNull(held.view.now)
        assertEquals(false, held.view.running)
        assertFalse("and is off still", held.second(bench))
    }

    /** A page shows the uses that were there as it opened; one that begins waits for the tap, and one shown goes on. */
    @Test
    fun aUseThatBeginsWhileThePageIsOpenWaits() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        held.open(microphone)
        held.second(bench)
        assertEquals(listOf(1L), held.uses())
        bench.recordings(sound(18, SensorBench.VOICE_COMMUNICATION))
        held.second(bench)
        assertEquals("no card moved", listOf(1L), held.uses())
        assertNull(held.press(Press.SHOW_NEW))
        assertEquals(listOf(2L, 1L), held.uses())
        held.press(Press.BACK)
        assertNull(held.view.asked)
    }

    /** How many are new stays on the screen though they were looked at by it; back on the screen there are none, until the phone is unlocked with more. */
    @Test
    fun whatIsNewIsToldForAsLongAsTheViewStands() {
        val bench = recorder()
        fun night(session: Int) {
            bench.screen(false)
            bench.pass(hour)
            bench.recordings(sound(session))
            bench.pass(20_000)
            bench.recordings()
            bench.pass(20_000)
            bench.screen(true)
            bench.unlock()
        }
        night(18)
        val held = SensorsHeld(SensorActions())
        fun new() = held.view.now!!.events - held.view.seen
        held.second(bench)
        assertEquals("the one before the screen went off is none", 1, new())
        bench.watch.looked(held.view.now!!.events)
        assertEquals("the notice goes", 0, bench.watch.new())
        bench.camera("0", inUse = true)
        assertTrue(held.second(bench))
        assertEquals("another copy, the same view", 1, new())
        held.drop()
        held.second(bench)
        assertEquals(0, new())
        night(19)
        night(20)
        held.drop()
        held.second(bench)
        assertEquals("the camera that ran on, with the recording beside it, and another recording", 2, new())
        assertFalse(held.view.offersNotice)
        held.drop()
        held.took(held.clears, 1, bench.now(), phone(bench), profile = false, noticeOn = false)
        assertTrue(held.view.offersNotice)
        held.took(held.clears, 1, bench.now(), phone(bench), profile = true, noticeOn = false)
        assertFalse("there is none under the profile", held.view.offersNotice)
    }

    /** A paused view keeps no time with the screen off to the minute past its fifty minutes, with a call in it and without: by that time's age, never by the call's. */
    @Test
    fun aPausedViewLosesTheMinutesWithTheirHour() {
        val ages = listOf(false, true).map { call ->
            val bench = recorder()
            bench.screen(false)
            bench.recordings(sound(18))
            bench.pass(600_000)
            if (call) bench.mode(SensorBench.IN_CALL)
            bench.pass(600_000)
            bench.mode(SensorBench.NORMAL)
            bench.screen(true)
            bench.unlock()
            val held = SensorsHeld(SensorActions())
            held.second(bench)
            assertTrue(held.view.now!!.exact)
            var age = 0
            while (age < 7_200 && !held.outlives(bench.watch.forgotten())) bench.pass(1_000).also { age++ }
            assertTrue(held.second(bench))
            assertFalse(held.view.now!!.exact)
            age
        }
        assertEquals("fifty minutes after it began", listOf(1_800, 1_800), ages)
    }

    /** A clear empties what is held at once, and a copy taken before it does not come back; the page and its day stay asked for. */
    @Test
    fun aClearEmptiesTheScreenAtOnce() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        held.open(microphone)
        held.second(bench)
        bench.recordings(sound(18))
        held.second(bench, during = {
            bench.clear()
            held.drop()
        })
        assertNull("read before the clear, it came after", held.view.now)
        assertEquals(emptyMap<String, SensorUses.OnPhone>(), held.view.phone.apps)
        assertEquals(SensorKind.MICROPHONE, held.view.asked?.kind)
        bench.recordings(sound(18), sound(19, SensorBench.VOICE_COMMUNICATION))
        assertTrue(held.second(bench))
        assertEquals("what runs on, from the clear, and what began before the page was drawn again: none waits", listOf(2L, 1L), held.uses())
    }

    /** A kept day that is read as a wipe lands is thrown away, and read again; so is one no longer asked for. */
    @Test
    fun aDayBeingReadIsThrownAwayByAClear() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        val records = listOf(SensorRecord.Day(1, 2, 0, 0, 0, emptyList(), emptyList()))
        held.open(microphone)
        held.second(bench)
        held.days(listOf(20_000, 19_999))
        assertEquals(0, held.press(Press.SEE_DAYS))
        assertEquals(20_000L, held.askDay(0))
        val before = held.clears
        held.drop()
        held.tookDay(before, 20_000, records, phone(bench, FIXTURE))
        assertNull(held.view.day)
        assertEquals("it is asked for again", 0, held.missingDay())
        assertEquals(20_000L, held.askDay(0))
        held.tookDay(before, 20_000, records, phone(bench, FIXTURE))
        assertTrue("what was read before the clear comes only now, for the same day", held.view.day!!.reading)
        assertNull("and once is enough", held.missingDay())
        assertEquals(1, held.press(Press.EARLIER))
        assertEquals(19_999L, held.askDay(1))
        held.tookDay(held.clears, 20_000, records, phone(bench, FIXTURE))
        assertTrue("the day before was asked for meanwhile", held.view.day!!.reading)
        held.tookDay(held.clears, 19_999, records, phone(bench, FIXTURE))
        assertEquals(records, held.view.day!!.records)
        assertEquals(0, held.press(Press.LATER))
        assertNull(held.press(Press.SEE_LAST_DAY))
        assertEquals(null to null, held.view.asked!!.day to held.view.day)
        assertNull("no such day: the last 24 hours", held.askDay(7))
        assertNull(held.view.asked!!.day)
    }

    /** Over midnight the day shown is the second of those kept, and one that is kept no more leads back to the last 24 hours. */
    @Test
    fun aPageLeftOpenOverMidnightShowsTheSameDay() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        held.open(microphone.copy(day = 0))
        held.days(listOf(20_000, 19_999))
        assertEquals("the place asked for stands till the day is known", 0, held.view.asked!!.day)
        held.askDay(0)
        held.tookDay(held.clears, 20_000, emptyList(), phone(bench, FIXTURE))
        held.days(listOf(20_001, 20_000))
        assertEquals(1 to 20_000L, held.view.asked!!.day to held.view.day!!.day)
        held.days(listOf(20_002, 20_001))
        assertEquals(null to null, held.view.asked!!.day to held.view.day)
    }

    /** A paused view keeps its copy for as long as it likes, but not what a phone call touched, once that is an hour past. */
    @Test
    fun aPausedViewDoesNotOutliveACallsHour() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        assertFalse("nothing is held", held.outlives(bench.watch.forgotten()))
        held.second(bench)
        bench.pass(3 * hour)
        assertFalse("no call", held.outlives(bench.watch.forgotten()))
        bench.mode(SensorBench.IN_CALL)
        bench.recordings(sound(18))
        bench.pass(60_000)
        bench.recordings()
        bench.mode(SensorBench.NORMAL)
        held.second(bench)
        bench.pass(hour - 1)
        assertFalse(held.outlives(bench.watch.forgotten()))
        bench.pass(1)
        assertTrue("the hour", held.outlives(bench.watch.forgotten()))
        assertTrue(held.second(bench))
        assertFalse(held.outlives(bench.watch.forgotten()))
    }

    /** An app gone or come is asked for again, though the log did not change; a day read does not put the log's own copy off. */
    @Test
    fun theAppsAreAskedForAgainOnceOneChanged() {
        val bench = recorder()
        val held = SensorsHeld(SensorActions())
        held.second(bench)
        held.open(microphone)
        held.days(listOf(20_000))
        held.askDay(0)
        held.tookDay(held.clears, 20_000, emptyList(), SensorUses.Phone(mapOf("a.b" to SensorUses.OnPhone("A", 1, true)), emptyMap(), 5, ZoneOffset.UTC))
        assertEquals("the apps of both", setOf(FIXTURE, "a.b"), held.view.phone.apps.keys)
        assertFalse(held.second(bench))
        held.appsChanged()
        assertEquals("till then the day's name stays right", bench.wall, held.view.phone.now)
        assertTrue(held.second(bench))
        held.open(microphone.copy(only = setOf(FIXTURE)))
        assertFalse("known already", held.second(bench))
        held.open(microphone.copy(only = setOf("in.no.list")))
        assertTrue("one in no list is asked for by its own page", held.second(bench))
        assertFalse(held.second(bench))
    }

    /** A tap for another day leads to where that day begins, below the words that always stand at the top. */
    @Test
    fun aTapForAnotherDayLeadsToItsHeading() {
        val view = SensorsView(days = listOf(20_000, 19_999), day = SensorDay(19_999))
        val asked = microphone.copy(day = 1)
        for (open in listOf(false, true)) {
            val parts = sensorPage(view, asked, open)
            val at = usesFrom(parts)
            assertTrue(parts.subList(0, at).none { it is Part.Heading })
            assertEquals(if (open) 3 else 0, parts.indexOfFirst { it is Part.Heading } - at)
        }
    }

    /** Its uses count as looked at once it stands on the screen, not once its row is made: in "Now" much can stand above it. */
    @Test
    fun theSectionIsLookedAtOnlyWhereItStandsOnTheScreen() {
        val section = File("src/main/java/org/visadahyu/datapavan/network/ui/SensorSection.kt").readText()
        assertTrue("if (!stood) stood = it.boundsInWindow().height > 0" in section && "if (only == null && stood)" in section)
        assertFalse("onPlaced" in section)
    }

    /**
     * In "Now" the section is one call, straight after the line on names, so that what runs now is on the first screen: above the pause,
     * the facts with the times without the VPN, and the choice of the window; and it is named by no app of the list.
     */
    @Test
    fun theSectionStandsAboveTheChoiceOfTheWindow() {
        val now = File("src/main/java/org/visadahyu/datapavan/network/ui/NowScreen.kt").readText()
        assertEquals(1, Regex("\\bSensorSection\\(").findAll(now).count())
        val order = listOf("                Names(view)\n", "SensorSection(", "now-pause", "                Facts(view, snapshot", "                WindowChoice(window").map(now::indexOf)
        assertTrue("$order", order.first() > 0 && order == order.sorted())
        assertEquals("one list of what ended while the screen was off, with apps' names", 1, Regex("\\bKeptWhileOff\\(").findAll(now).count())
        assertTrue("it stands below the apps' rows, never beside the section", now.indexOf("KeptWhileOff(view, keys.mapNotNull(byUid::get))") in now.indexOf("items(keys, key = ") until now.indexOf("item { OutsideApps("))
        assertTrue("its limits are among those of the view", "cannot_see_sensors" in now && "cannot_see_on_phone" in now)
        val history = File("src/main/java/org/visadahyu/datapavan/network/ui/HistoryScreen.kt").readText()
        assertTrue("an app outside the VPN says so before any word on its connections", history.indexOf("history_left_out") in 1 until history.indexOf("history_empty"))
    }

    /** The answer of Android's record comes some seconds after a use began: that is a change of the log too, and the page then has its app. */
    @Test
    fun theRecordsAnswerIsCopiedAsItComes() {
        val bench = SensorBench()
        val record = BenchRecord(bench) { FIXTURE }
        val held = SensorsHeld(SensorActions())
        held.open(microphone)
        // In the log's first second no opening names an app.
        bench.pass(2_000)
        held.second(bench)
        record.recordings(listOf(sound(17)))
        bench.pass(500)
        held.second(bench)
        bench.pass(5_000)
        assertTrue("the answer came", held.second(bench))
        assertEquals(listOf(FIXTURE), held.view.now?.uses?.single()?.recorded?.apps)
        assertFalse(held.second(bench))
        held.took(held.clears, 1, held.view.now, phone(bench, FIXTURE), profile = false, record = true)
        assertTrue(held.view.record)
        held.drop()
        assertFalse("read anew as the view comes back", held.view.record)
        val second = SensorsHeld(SensorActions(), recordable = false)
        second.drop()
        assertFalse("whose phone it is does not change", second.view.recordable)
    }
}
