package org.visadahyu.datapavan.network.sensors

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.DIALER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.RINGTONE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/**
 * What the sensor log tells outside the app (ADR 0060, decision 3, amended 2026-12-25), the summary's line and the notice's number: at an
 * unlock, once, and nothing of a phone call.
 */
class OutsideTest {
    private val second = 1_000L
    private val minute = 60 * second
    private val hour = 60 * minute

    /** A phone in use, whose recorder runs a service. */
    private fun phone(interactive: Boolean = true, profile: Boolean = false) = SensorBench(interactive = interactive, profile = profile, heard = false).also {
        it.service(FIXTURE, Candidates.TYPE_MICROPHONE)
        it.pass(minute)
    }

    /** The screen comes on and the phone is unlocked: what is told then. */
    private fun SensorBench.wake(): SensorBench.Outside {
        screen(true)
        unlock()
        return outside.last()
    }

    /** Of the microphone and the cameras, in minutes. */
    private fun told(line: ScreenOffLine?) = line?.let { Triple(it.minutes, it.microphone, it.camera) }

    private fun SensorBench.call(length: Long, vararg beside: SensorLog.Recording) {
        service(DIALER, Candidates.TYPE_MICROPHONE)
        mode(IN_CALL)
        recordings(*beside)
        pass(length)
        mode(NORMAL)
    }

    /** By steps, rounded up, and never above the time with the screen off, however long that was. */
    @Test
    fun theLineGoesByStepsUpToTheTimeWithTheScreenOff() {
        fun line(off: Long, used: Long): Triple<Int, Int, Int>? {
            val phone = phone()
            phone.screen(false)
            phone.pass(off - used)
            phone.recordings(sound(17))
            phone.pass(used)
            return told(phone.wake().line)
        }
        assertEquals(Triple(20, 1, 0), line(20 * minute, 30 * second))
        assertEquals(Triple(20, 5, 0), line(20 * minute, minute + 1))
        assertEquals(Triple(20, 5, 0), line(20 * minute, 5 * minute))
        assertEquals(Triple(20, 15, 0), line(20 * minute, 5 * minute + 1))
        assertEquals("not above the time itself", Triple(20, 20, 0), line(20 * minute, 16 * minute))
        assertEquals(Triple(3, 3, 0), line(3 * minute + 40 * second, 2 * minute))
        assertEquals("less than a minute is one", Triple(1, 1, 0), line(40 * second, 30 * second))
        assertEquals("whole hours from one on", Triple(485, 480, 0), line(485 * minute, 7 * hour + minute))
        assertEquals(Triple(485, 485, 0), line(485 * minute, 485 * minute))
    }

    /** The windows since the last unlock are one, whatever lights the screen between them; the next unlock begins anew. */
    @Test
    fun theLineIsOfTheTimeSinceTheLastUnlock() {
        val phone = phone()
        phone.screen(false)
        phone.pass(minute)
        phone.recordings(sound(17))
        phone.pass(3 * hour)
        phone.recordings()
        phone.pass(hour)
        phone.screen(true)
        phone.pass(20 * second)
        assertEquals("the alarm lights the screen: nothing yet", emptyList<SensorBench.Outside>(), phone.outside)
        assertNull(phone.now().line)
        phone.screen(false)
        phone.pass(9 * minute)
        val first = phone.wake()
        assertEquals("a night and ten minutes, without the seconds the screen was on", Triple(250, 180, 0), told(first.line))
        assertTrue(first.more)
        phone.unlock()
        assertEquals("unlocked once more, the screen not off since: nothing new", 1, phone.outside.size)
        phone.pass(minute)
        phone.screen(false)
        phone.pass(minute)
        assertNull("the next time had none", phone.wake().line)
        assertFalse(phone.outside.last().more)
        assertEquals(2, phone.outside.size)
    }

    /** With no lock, or before it falls, the screen's coming on is the unlock. */
    @Test
    fun withNoLockTheScreensComingOnIsTheUnlock() {
        val phone = phone()
        phone.recordings(sound(17))
        phone.screen(false)
        phone.pass(4 * minute)
        phone.locked = false
        phone.screen(true)
        assertEquals(Triple(4, 4, 0), told(phone.outside.single().line))
        phone.unlock()
        assertEquals(1, phone.outside.size)
    }

    /**
     * The three recordings around a call that the lab makes too: one that runs through it, its time just over a step, counts whole, as
     * without the call; one that the call cuts, and one that begins in it and ends seconds after it, are not in the line and no event.
     */
    @Test
    fun aRecordingThroughACallCountsWholeAndOneItTouchesNotAtAll() {
        fun through(call: Boolean): SensorBench.Outside {
            val phone = phone()
            phone.screen(false)
            phone.pass(15 * second)
            phone.recordings(sound(17))
            phone.pass(2 * minute)
            if (call) phone.call(20 * second, silence(17), sound(90, VOICE_COMMUNICATION)) else phone.pass(20 * second)
            phone.recordings(sound(17))
            phone.pass(2 * minute + 50 * second)
            phone.recordings()
            phone.pass(15 * minute)
            return phone.wake()
        }
        assertEquals("5 min 10 s, and the step says so", Triple(20, 15, 0), told(through(call = false).line))
        assertEquals(through(call = false), through(call = true))

        val cut = phone()
        cut.screen(false)
        cut.recordings(sound(17))
        cut.pass(4 * minute)
        cut.call(20 * second)
        cut.pass(minute)
        assertEquals(null to 0, cut.wake().let { it.line to it.new })

        val begun = phone()
        begun.screen(false)
        begun.pass(minute)
        begun.call(20 * second, sound(17))
        begun.pass(5 * second)
        begun.recordings()
        begun.pass(minute)
        assertEquals(null to 0, begun.wake().let { it.line to it.new })
    }

    /**
     * A call alone gives neither a line nor an event, though the log's own minutes have some: where its mode changes in its middle and where a
     * headset is taken up ([CallEndsTest]), and as the Galaxy A56 shows a carrier's call.
     */
    @Test
    fun aCallAloneIsNotTold() {
        val dialers = sound(90, VOICE_COMMUNICATION)
        val ways = mapOf<String, SensorBench.() -> Unit>(
            "its mode changes in its middle" to {
                mode(IN_CALL)
                pass(20 * second)
                recordings(dialers)
                pass(40 * second)
                mode(IN_COMMUNICATION)
                pass(minute)
                recordings()
                pass(1_800)
            },
            "a headset taken up" to {
                mode(IN_CALL)
                pass(second)
                mode(IN_COMMUNICATION)
                pass(3 * second)
                recordings(dialers)
                pass(26 * second)
                recordings()
                pass(5 * second)
                recordings(sound(91, VOICE_COMMUNICATION))
                pass(30 * second)
                recordings()
                pass(1_800)
            },
            "as the A56 shows it" to {
                mode(IN_CALL)
                pass(second)
                mode(IN_COMMUNICATION)
                pass(3 * second)
                recordings(dialers)
                pass(10 * minute)
                recordings()
                pass(1_800)
            },
            "its recording ends after the mode" to {
                mode(IN_CALL)
                recordings(dialers)
                pass(10 * minute)
                mode(NORMAL)
                pass(8 * second)
                recordings()
            },
        )
        for ((way, steps) in ways) {
            val phone = phone()
            phone.service(DIALER, Candidates.TYPE_MICROPHONE)
            phone.screen(false)
            phone.pass(minute)
            phone.steps()
            phone.mode(NORMAL)
            phone.pass(minute)
            val minutes = phone.now().screenOff!!.let { it.microphoneMs + it.callMicrophoneMs }
            assertTrue("$way: the log has its minutes", minutes > 0)
            assertEquals(way, null to 0, phone.wake().let { it.line to it.new })
            for (hours in 1..4) {
                phone.screen(false)
                phone.pass(7 * hour)
                assertEquals("$way: nor hours later", null to 0, phone.wake().let { it.line to it.new })
            }
        }
    }

    /** However long the call is: what still runs in it is not known yet to have run on, whether the screen was on or off as it began. */
    @Test
    fun aRecordingOfALongCallIsNotTold() {
        for (dark in listOf(false, true)) {
            val phone = phone()
            if (dark) phone.screen(false)
            phone.mode(IN_CALL)
            phone.recordings(sound(90, VOICE_COMMUNICATION))
            for (hours in listOf(1, 6, 7, 7)) {
                phone.screen(false)
                phone.pass(hours * hour)
                assertEquals("begun with the screen off: $dark", null to 0, phone.wake().let { it.line to it.new })
            }
            phone.recordings()
            phone.mode(NORMAL)
            phone.screen(false)
            phone.pass(7 * hour)
            assertEquals("both its edges are the call's", 0, phone.wake().new)
        }
    }

    /** What a call gave silence or sound is not told: a recording counts, through the call and its ring, with what it had just before. */
    @Test
    fun aCallsSilenceIsNotTold() {
        fun line(call: Boolean, own: SensorLog.Recording, inCall: SensorLog.Recording, lead: Long = 0, ring: Long = 0): ScreenOffLine? {
            val phone = phone()
            phone.screen(false)
            phone.pass(minute)
            phone.recordings(sound(17))
            phone.pass(minute)
            phone.recordings(own)
            phone.pass(20 * minute)
            if (call) {
                // Android may silence it a moment before it tells of the call, and take that back a moment after; or as the phone begins to ring.
                if (ring > 0) phone.mode(RINGTONE)
                phone.recordings(inCall)
                phone.pass(ring + lead)
                phone.call(12 * minute, inCall)
                phone.pass(lead)
                phone.recordings(own)
            } else {
                phone.pass(12 * minute + 2 * lead + ring)
            }
            phone.pass(20 * minute)
            phone.screen(true)
            phone.unlock()
            return phone.now().line
        }
        assertEquals("a minute of sound and silence for the rest", ScreenOffLine(4_300_000, 54, 1, 0, 54), line(call = false, silence(17), silence(17)))
        for (ring in listOf(0L, 40 * second)) for (lead in listOf(0L, 400L)) {
            for ((own, inCall) in listOf(silence(17) to silence(17), silence(17) to sound(17), sound(17) to silence(17), sound(17) to sound(17))) {
                assertEquals("$own, in the call $inCall, rung for $ring", line(call = false, own, inCall, lead, ring), line(call = true, own, inCall, lead, ring))
            }
        }
    }

    /** At an unlock in a call, a recorder between two of its pieces counts as at one without: another piece may yet go on from the one that ended. */
    @Test
    fun aRecorderBetweenTwoPiecesCountsAtAnUnlockInACallToo() {
        fun wakes(call: Boolean): List<Pair<Triple<Int, Int, Int>?, Int>> {
            val phone = phone()
            phone.screen(false)
            phone.recordings(sound(17))
            phone.pass(5 * minute)
            if (call) {
                phone.service(DIALER, Candidates.TYPE_MICROPHONE)
                phone.mode(IN_CALL)
            }
            phone.pass(2 * minute)
            phone.recordings()
            phone.pass(5 * second)
            val first = phone.wake()
            phone.recordings(sound(18))
            phone.screen(false)
            phone.pass(3 * minute)
            if (call) phone.mode(NORMAL)
            phone.pass(3 * minute)
            return listOf(first, phone.wake()).map { told(it.line) to it.new }
        }
        assertEquals("the recorder and its sound, once", listOf(Triple(7, 7, 0) to 1, Triple(6, 6, 0) to 1), wakes(call = false))
        assertEquals(wakes(call = false), wakes(call = true))
    }

    /** Two at once count once, one's silence hides no sound of the other, and the cameras have a time of their own. */
    @Test
    fun twoAtOnceCountOnce() {
        val phone = phone()
        phone.screen(false)
        phone.recordings(sound(17), silence(18, SensorBench.CAMCORDER))
        phone.pass(10 * minute)
        phone.camera("0", inUse = true)
        phone.recordings(sound(17), sound(18, SensorBench.CAMCORDER))
        phone.pass(4 * minute)
        phone.recordings(silence(18, SensorBench.CAMCORDER))
        phone.pass(10 * minute)
        phone.camera("0", inUse = false)
        phone.camera("1", inUse = true)
        phone.recordings()
        phone.pass(20 * minute)
        phone.wake()
        assertEquals(ScreenOffLine(phone.elapsed, 44, 15, 44, 15), phone.now().line)
    }

    /** Pieces that follow each other are one use, the pauses between them its own, whether the call lies among them or not. */
    @Test
    fun theLineHasTheWholeOfAUseInPieces() {
        fun line(call: Boolean, pause: Long, unlockIn: Long): ScreenOffLine? {
            val phone = phone()
            phone.screen(false)
            val pieces = 60
            repeat(pieces) { i ->
                phone.pass(pause)
                if (call && i == 30) phone.mode(IN_CALL)
                if (call && i == 40) phone.mode(NORMAL)
                phone.recordings(sound(100 + i))
                phone.pass(minute - pause)
                phone.recordings()
            }
            phone.pass(unlockIn)
            return phone.wake().line
        }
        for (pause in listOf(20L, 5 * second)) for (unlockIn in listOf(second, 9 * second, 12 * second, 5 * minute)) {
            val without = line(call = false, pause, unlockIn)
            assertEquals("$pause, $unlockIn: an hour less the first pause", 60, without!!.microphone)
            assertEquals("$pause, $unlockIn", without, line(call = true, pause, unlockIn))
        }
        val phone = phone()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(50 * second)
        phone.recordings()
        phone.pass(20 * second)
        phone.recordings(sound(18))
        phone.pass(9 * second)
        phone.recordings()
        phone.pass(10 * minute)
        assertEquals("no pause is counted after the last", 1, phone.wake().line!!.microphone)

        val justOver = phone()
        justOver.screen(false)
        justOver.pass(20 * minute)
        justOver.recordings(sound(17))
        justOver.pass(5 * minute)
        justOver.recordings()
        justOver.pass(10 * second + 500)
        assertEquals("nor one of which it is only just known that no piece ended it: five minutes, no more", 5, justOver.wake().line!!.microphone)
    }

    /** Where one piece ends in the next, the one with sound and the other given silence, the moment both ran had sound. */
    @Test
    fun soundBesideSilenceInOneUseIsSound() {
        val phone = phone()
        phone.screen(false)
        // Ten seconds of sound and ten of silence by turns, nine tenths of a second of both at each change.
        repeat(16) { i ->
            val (before, next) = if (i % 2 == 0) silence(100 + i) to sound(101 + i) else sound(100 + i) to silence(101 + i)
            phone.recordings(before)
            phone.pass(10 * second)
            phone.recordings(before, next)
            phone.pass(900)
        }
        phone.recordings()
        phone.pass(30 * minute)
        val line = phone.wake().let {
            assertEquals("all of it is one use", 1, it.new)
            it.line!!
        }
        assertEquals("eight times ten seconds, and sixteen of nine tenths", 5, line.microphone)
    }

    /**
     * At the unlock it is not known yet whether a call begins: what began in the ten seconds before is left out, what ended in them counts
     * as one that runs, and the line stands for its five minutes whatever comes.
     */
    @Test
    fun theLineStandsWhateverComesAfterIt() {
        val ways = mapOf<String, SensorBench.() -> Unit>(
            "nothing" to {},
            "a call at once" to { call(2 * minute, silence(17)) },
            "a ring, then a call" to {
                mode(RINGTONE)
                pass(20 * second)
                call(2 * minute)
            },
            "one that ends in it" to {
                call(minute, silence(17))
                recordings()
            },
        )
        fun line(begins: Long, ends: Long?, after: SensorBench.() -> Unit): ScreenOffLine? {
            val phone = phone()
            phone.screen(false)
            phone.pass(6 * minute - begins)
            phone.recordings(sound(17))
            phone.pass(begins - (ends ?: 0))
            if (ends != null) phone.recordings()
            phone.pass(ends ?: 0)
            val line = phone.wake().line
            val from = phone.elapsed
            phone.pass(3 * second)
            phone.after()
            while (phone.elapsed - from < 5 * minute) {
                assertEquals("${phone.elapsed - from} ms after", line, phone.watch.line())
                phone.pass(second)
            }
            assertNull("the five minutes are over", phone.watch.line())
            return line
        }
        for ((begins, ends, minutes) in listOf(Triple(9 * second, null, null), Triple(10 * second + 1, null, 1), Triple(4 * minute, 5 * second, 5), Triple(4 * minute, 3 * minute + 5 * second, 1))) {
            for ((way, after) in ways) assertEquals("$way, begun $begins ms before and ended $ends", minutes, line(begins, ends, after)?.microphone)
        }
    }

    /** While the phone rings what began since is left out: once taken, the call makes it its own. */
    @Test
    fun atAnUnlockWhileThePhoneRingsWhatBeganSinceIsLeftOut() {
        val phone = phone()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(3 * minute)
        phone.mode(RINGTONE)
        phone.camera("0", inUse = true)
        phone.pass(40 * second)
        assertEquals("the one that ran before, and no camera", Triple(3, 3, 0) to 1, phone.wake().let { told(it.line) to it.new })
        phone.call(minute)
        phone.pass(7 * hour)
        assertEquals("its beginning is the call's", listOf(null), phone.now().uses.filter { it.kind == SensorKind.CAMERA }.map { it.start })
    }

    /** What began in the ten seconds before the unlock is in no number yet, as in no line: a call that is still to come could make it its own. */
    @Test
    fun aUseBegunJustBeforeTheUnlockCountsAtTheNext() {
        fun wakes(before: Long): List<Int> {
            val phone = phone()
            phone.screen(false)
            phone.pass(30 * minute)
            phone.recordings(sound(17))
            phone.pass(before)
            val first = phone.wake()
            assertEquals(if (first.new == 0) null else 1, first.line?.microphone)
            phone.screen(false)
            phone.pass(minute)
            return listOf(first, phone.wake()).map { it.new }
        }
        assertEquals(listOf(0, 1), wakes(9 * second))
        assertEquals("begun away from any call that may come", listOf(1, 1), wakes(11 * second))
    }

    /** Who locks the phone with the camera open, or wakes it with a face unlock, reads nothing of it; ten seconds with the screen off count. */
    @Test
    fun aUseBegunWithTheScreenOnCountsOnceItRanOn() {
        fun camera(on: Long): SensorBench.Outside {
            val phone = phone()
            phone.camera("0", inUse = true)
            phone.pass(minute)
            phone.screen(false)
            phone.pass(on)
            phone.camera("0", inUse = false)
            phone.pass(hour)
            return phone.wake()
        }
        assertEquals(null to 0, camera(574).let { told(it.line) to it.new })
        assertEquals(null to 0, camera(10 * second - 1).let { told(it.line) to it.new })
        assertEquals(Triple(60, 0, 1) to 1, camera(10 * second).let { told(it.line) to it.new })

        val face = phone()
        face.screen(false)
        face.pass(hour)
        face.interactive = true
        face.camera("1", inUse = true)
        face.pass(300)
        face.screen(true)
        face.pass(second)
        face.camera("1", inUse = false)
        face.pass(20 * second)
        face.unlock()
        assertEquals("one that opens as the screen comes on, before the broadcast says so", null to 0, face.outside.single().let { it.line to it.new })

        val runs = phone()
        runs.recordings(sound(17))
        runs.pass(minute)
        runs.screen(false)
        runs.pass(9 * second)
        assertEquals("it still runs", null to 0, runs.wake().let { it.line to it.new })
        runs.screen(false)
        runs.pass(second)
        assertEquals("ten seconds in all", Triple(1, 1, 0) to 1, runs.wake().let { told(it.line) to it.new })
    }

    /** Each use counts once: its pieces as one, and not again after a look, nor at the next unlock while it runs on. */
    @Test
    fun aUseIsAnEventOnce() {
        val phone = phone()
        phone.screen(false)
        repeat(40) { i ->
            phone.recordings(sound(100 + i))
            phone.pass(30 * second)
        }
        assertEquals(1 to true, phone.wake().let { it.new to it.more })
        phone.pass(minute)
        phone.recordings(sound(200))
        phone.screen(false)
        phone.pass(hour)
        assertEquals("another piece of it", 1 to false, phone.wake().let { it.new to it.more })
        phone.watch.looked(phone.now().events)
        assertEquals(0, phone.watch.new())
        phone.screen(false)
        phone.pass(hour)
        assertEquals("it runs on", 0 to false, phone.wake().let { it.new to it.more })
        phone.screen(false)
        phone.recordings()
        phone.pass(minute)
        phone.recordings(silence(300))
        phone.pass(2 * second)
        phone.recordings()
        phone.pass(minute)
        assertEquals("another, though Android gave it silence and it lasted two seconds", 1 to true, phone.wake().let { it.new to it.more })
        assertNull("silence is in no line", phone.outside.last().line)
        phone.watch.looked(1)
        assertEquals("a look of before does not take the later one with it", 1, phone.watch.new())
    }

    /** A film is one event, not two; and an app that keeps a camera open hides no later recording. */
    @Test
    fun theMicrophoneAndACameraAtOnceAreOne() {
        val phone = phone()
        phone.screen(false)
        phone.camera("0", inUse = true)
        phone.pass(80)
        phone.recordings(sound(17))
        phone.pass(minute)
        phone.recordings()
        phone.pass(minute)
        phone.recordings(sound(18))
        phone.pass(minute)
        phone.recordings()
        assertEquals("the camera, and two recordings while it ran", 1, phone.wake().new)

        val apart = phone()
        apart.screen(false)
        apart.camera("0", inUse = true)
        apart.pass(minute)
        apart.camera("0", inUse = false)
        apart.pass(minute)
        apart.recordings(sound(17))
        apart.pass(minute)
        assertEquals("the one a minute after the other, at one unlock", 2, apart.wake().new)
        phone.screen(false)
        phone.pass(minute)
        phone.recordings(sound(19))
        phone.pass(minute)
        assertEquals("counted at another unlock", 2 to true, phone.wake().let { it.new to it.more })
        phone.screen(false)
        phone.pass(minute)
        phone.recordings(sound(19), sound(20, SensorBench.CAMCORDER))
        phone.pass(minute)
        phone.recordings(sound(19), sound(20, SensorBench.CAMCORDER), sound(21, VOICE_COMMUNICATION))
        phone.pass(minute)
        assertEquals("two recordings at once are two", 4, phone.wake().new)
    }

    /** Nothing of it exists under the profile, and a wipe takes all of it; what ran with the screen off before the switch is not told after it. */
    @Test
    fun theProfileAndAWipeLeaveNothing() {
        val profile = phone(profile = true)
        profile.recordings(sound(17))
        profile.screen(false)
        profile.pass(hour)
        profile.screen(true)
        profile.unlock()
        assertEquals(emptyList<SensorBench.Outside>(), profile.outside)
        assertEquals(null to 0, profile.now().let { it.line to it.events })

        val phone = phone()
        phone.recordings(sound(17))
        phone.screen(false)
        phone.pass(hour)
        assertNotNull(phone.wake().line)
        phone.clear()
        assertNull(phone.watch.line())
        assertEquals(0, phone.watch.new())
        phone.screen(false)
        phone.pass(20 * minute)
        assertEquals("a wipe begins it anew", Triple(20, 20, 0) to 1, phone.wake().let { told(it.line) to it.new })
        phone.screen(false)
        phone.pass(20 * minute)
        phone.watch.follow(true)
        phone.screen(true)
        phone.unlock()
        assertEquals("the switch turned on while the screen was off", 2, phone.outside.size)
        assertNull(phone.watch.line())

        val asleep = phone(interactive = false)
        asleep.recordings(sound(17))
        asleep.pass(20 * minute)
        assertEquals("a log begun with the screen off counts from then", Triple(21, 21, 0), told(asleep.wake().line))
        asleep.watch.stop()
        assertEquals("the tunnel stopped", null to 0, asleep.watch.line() to asleep.watch.new())
    }

    /** A clock that is set changes neither the lengths nor the five minutes. */
    @Test
    fun aClockSetChangesNothing() {
        val phone = phone()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(10 * minute)
        phone.setClock(-5 * hour)
        phone.pass(10 * minute)
        assertEquals(Triple(20, 20, 0), told(phone.wake().line))
        assertEquals("nor that it was of twenty minutes", 20 * minute, phone.now().screenOff!!.let { it.until!! - it.from })
        phone.setClock(9 * hour)
        phone.pass(4 * minute)
        assertNotNull(phone.watch.line())
        assertTrue("and Now still tells it to the minute", phone.now().exact)
        phone.pass(minute)
        assertNull(phone.watch.line())
    }

    /** "Now" tells the time with the screen off to the minute for fifty minutes, where it was one; else by the line, whether a call was or not. */
    @Test
    fun nowTellsToTheMinuteForFiftyMinutesAlone() {
        fun exact(off: List<Long>, call: Boolean, later: Long): Boolean {
            val phone = phone()
            for (ms in off) {
                phone.screen(false)
                if (call) phone.call(ms / 2) else phone.pass(ms / 2)
                phone.pass(ms - ms / 2)
                phone.screen(true)
                phone.pass(second)
            }
            phone.unlock()
            val changes = phone.watch.look()
            phone.pass(later)
            val now = phone.now()
            if (now.exact) assertNotNull("to the minute, by what the log still has", now.screenOff)
            if (!now.exact && later > second) assertTrue("the page hears of it by the time alone", phone.watch.look()!! > changes!!)
            return now.exact
        }
        for (call in listOf(false, true)) {
            assertTrue(exact(listOf(20 * minute), call, second))
            assertTrue("$call", exact(listOf(20 * minute), call, 30 * minute - 2 * second))
            assertFalse("$call: begun an hour ago, less the ten minutes that a call before it may have", exact(listOf(20 * minute), call, 30 * minute - second))
            assertFalse(exact(listOf(61 * minute), call, second))
            assertFalse("two since the last unlock", exact(listOf(5 * minute, 5 * minute), call, second))
        }
    }

    /**
     * The form of it goes by that time's own age also where an app held the mode of a call on that was over minutes before the screen went off:
     * were it lost with the call's hour, its lack would tell when the call ended.
     */
    @Test
    fun theFormInNowTellsNoCallWhoseModeWasHeldOn() {
        fun forms(call: Boolean, after: Long): List<Pair<Int, Boolean>> {
            val phone = phone()
            if (call) phone.mode(IN_CALL)
            phone.pass(10 * minute)
            phone.mode(IN_COMMUNICATION)
            phone.pass(after)
            phone.screen(false)
            phone.pass(30 * minute)
            phone.recordings(sound(17))
            phone.pass(5 * minute)
            phone.recordings()
            phone.wake()
            return (35..75).map { age -> phone.now().let { age to (it.exact && it.screenOff != null) }.also { phone.pass(minute) } }
        }
        for (after in listOf(0, 3 * minute, 8 * minute, 10 * minute - second)) {
            assertEquals("$after", (35..75).map { it to (it < 50) }, forms(call = false, after))
            assertEquals("$after", forms(call = false, after), forms(call = true, after))
        }
    }

    /** A flood of recordings, begun and silenced by turns, keeps its bound and hides nothing. */
    @Test
    fun aFloodKeepsItsBound() {
        val phone = phone()
        phone.screen(false)
        phone.recordings(sound(17))
        phone.pass(hour)
        val random = Random(1)
        repeat(3_000) {
            phone.recordings(sound(17), *(1..12).filter { random.nextBoolean() }.map { SensorLog.Recording(it, 100 + it, random.nextBoolean()) }.toTypedArray())
            phone.pass(100)
        }
        val line = phone.wake()
        assertEquals(Triple(65, 65, 0), told(line.line))
        assertTrue("${line.new}", line.new >= 13)

        // A quarter of an hour and six seconds, all of it the flood's: none of its time is lost with the groups that are let go.
        val alone = phone()
        alone.screen(false)
        repeat(3_020) { i ->
            alone.recordings(*(1..12).filter { it == 1 + i % 12 || random.nextBoolean() }.map { SensorLog.Recording(it, 100 + it, random.nextBoolean()) }.toTypedArray())
            alone.pass(300)
        }
        alone.recordings()
        alone.pass(hour)
        val told = alone.wake().line!!
        assertEquals("with sound or without, all of it", 30, maxOf(told.microphone, told.silent))
    }

    // The number, of the uses that a call began or cut.

    /** Plays [steps] by the time since the log began, whose screen is off, and wakes the phone at each of [unlocks]: the number at each. */
    private fun numbers(unlocks: List<Long>, steps: SensorBench.() -> List<Pair<Long, () -> Unit>>): List<Int> = tellings(unlocks, steps).map { it.first }

    /** With the line as "Now" has it, silence too. */
    private fun tellings(unlocks: List<Long>, steps: SensorBench.() -> List<Pair<Long, () -> Unit>>): List<Pair<Int, ScreenOffLine>> {
        val told = ArrayList<Pair<Int, ScreenOffLine>>()
        val phone = SensorBench(heard = false).also { it.service(FIXTURE, Candidates.TYPE_MICROPHONE) }
        phone.screen(false)
        val waking = unlocks.map { it to { told += phone.wake().new to phone.now().line!!.copy(at = 0).also { phone.screen(false) } } }
        for ((time, step) in (phone.steps() + waking).sortedBy { it.first }) {
            phone.pass(1_000_000 + time - phone.elapsed)
            step()
        }
        return told
    }

    /** Of a use that a call began or cut the number rises by a step of six hours, and never at the unlock after the call. */
    @Test
    fun aUseThatACallTouchedCountsHoursLater() {
        val quarters = (1L..160).map { it * 15 * minute + second }
        fun rises(begins: Long, ends: Long?, call: Long): Long? {
            val unlocks = quarters.filter { it > call + 5 * minute }
            val numbers = numbers(unlocks) {
                listOfNotNull(
                    begins to { recordings(sound(17)) }, ends?.let { it to { recordings() } }, call to { mode(IN_CALL) }, call + 5 * minute to { mode(NORMAL) },
                )
            }
            assertTrue(numbers.all { it <= 1 })
            return numbers.indexOf(1).takeIf { it >= 0 }?.let { unlocks[it] - second }
        }
        assertEquals("begun at 7:01, it runs: not at 12:00, but the step after", 18 * hour, rises(7 * hour + minute, null, 7 * hour))
        assertEquals("over at 7:40: the next step, whenever before that the call was", 12 * hour, rises(7 * hour + minute, 7 * hour + 40 * minute, 7 * hour))
        assertEquals(12 * hour, rises(minute, 7 * hour + 40 * minute, 0))
        assertEquals("cut at 7:02 and passed over at 7:15", 12 * hour, rises(hour, 7 * hour + 2 * minute, 7 * hour))
        assertEquals("both its edges the call's", null, rises(7 * hour + minute, 7 * hour + 2 * minute, 7 * hour))
        assertEquals("neither: at once", 7 * hour + 15 * minute, rises(hour, 8 * hour, 7 * hour))
    }

    /**
     * **Who has the number and the line of every unlock, and the edge that the card tells,** knows the call no closer than to six hours, or than the card
     * and the first unlock without the use tell in any case: over each time at which the call can have been, those with the same numbers and lines are
     * never all within less.
     */
    @Test
    fun theNumberAndTheLineDateACallNoCloserThanSixHours() {
        val step = 10 * minute
        fun check(what: String, calls: LongProgression, unlocks: List<Long>, steps: SensorBench.(call: Long) -> List<Pair<Long, () -> Unit>>) {
            for ((numbers, same) in calls.groupBy { call ->
                tellings(unlocks) { listOf(call to { mode(IN_CALL) }, call + minute to { mode(NORMAL) }) + steps(call) }
            }) {
                val width = same.last() - same.first() + step
                assertTrue("$what: calls from ${same.first()} to ${same.last()} alone read $numbers", width >= 6 * hour || same.size == calls.count())
            }
        }
        val often = (1L..72).map { it * 37 * minute }
        check("it runs on", 0L..24 * hour - step step step, often) { call -> listOf(call + second to { recordings(sound(17)) }) }
        // Unlocks as far apart as nights: how long the use ran in the time told is then the call's hour, were it told.
        for (nights in listOf(List(4) { (it + 1) * 13 * hour + 20 * minute }, listOf(21 * hour, 45 * hour), List(8) { (it + 1) * 6 * hour + minute })) {
            for (own in listOf(sound(17), silence(17))) check("it runs on, unlocked at $nights", 0L..24 * hour - step step step, nights) { call -> listOf(call + second to { recordings(own) }) }
            for (edge in listOf(12 * hour + 5 * minute, 13 * hour, 20 * hour + 30 * minute)) check("over at $edge, unlocked at $nights", 0L..edge - 5 * minute step step, nights) { call ->
                listOf(call + second to { recordings(sound(17)) }, edge to { recordings() })
            }
        }
        for (edge in listOf(40 * minute, 5 * hour + 50 * minute, 6 * hour + 10 * minute, 12 * hour + 5 * minute, 12 * hour + 40 * minute, 17 * hour)) {
            check("over at $edge", 0L..edge - 5 * minute step step, often) { call ->
                listOf(call + second to { recordings(sound(17)) }, edge to { recordings() })
            }
            for (first in listOf(hour, 7 * hour, 13 * hour)) {
                check("begun at $edge, the first unlock $first after", edge + minute..edge + first - 5 * minute step step, often.map { edge + first + it - often.first() }) { call ->
                    listOf(edge to { recordings(sound(17)) }, call + second to { recordings() })
                }
            }
        }
    }

    /**
     * A recorder that a call began, or that ran under a mode which looks like a call's as the log began, does not stay out of the line for good: once
     * it ran for hours it is told, first as the whole time with the screen off, then for as long as it runs, until its own end.
     */
    @Test
    fun aRecorderThatACallBeganIsInTheLineOnceItRanForHours() {
        val unlocks = listOf(5 * hour, 11 * hour + 50 * minute, 15 * hour, 20 * hour, 24 * hour, 25 * hour)
        fun lines(own: SensorLog.Recording, more: SensorBench.() -> List<Pair<Long, () -> Unit>> = { emptyList() }) =
            tellings(unlocks) { listOf(hour to { mode(IN_CALL) }, hour + minute to { recordings(own) }, hour + 2 * minute to { mode(NORMAL) }) + more() }.map { it.second }
        fun line(minutes: Int, microphone: Int = 0, silent: Int = 0) = ScreenOffLine(0, minutes, microphone, 0, silent)
        val before = listOf(line(300), line(410))
        assertEquals("over by itself at 21:00", before + line(190, 190) + line(300, 300) + line(240, 60) + line(60), lines(sound(17)) { listOf(21 * hour to { recordings() }) })
        assertEquals("it ran on past the step, but not to the unlock", before + line(190, 190) + line(300) + line(240) + line(60), lines(sound(17)) { listOf(12 * hour + minute to { recordings() }) })
        assertEquals("over before the step", before + line(190) + line(300) + line(240) + line(60), lines(sound(17)) { listOf(12 * hour - minute to { recordings() }) })
        assertEquals("with silence alone", before + line(190, silent = 190) + line(300, silent = 300) + line(240, silent = 240) + line(60, silent = 60), lines(silence(17)))
        assertEquals("another call cut it", before + line(190, 190) + line(300) + line(240) + line(60), lines(sound(17)) {
            listOf(18 * hour to { mode(IN_CALL) }, 18 * hour + minute to { recordings() }, 18 * hour + 2 * minute to { mode(NORMAL) })
        })

        val held = SensorBench(heard = false, mode = IN_COMMUNICATION)
        held.service(FIXTURE, Candidates.TYPE_MICROPHONE)
        held.recordings(sound(17), already = true)
        val told = (1..5).map {
            held.screen(false)
            held.pass(4 * hour)
            held.wake().let { (told(it.line)?.second ?: 0) to it.new }
        }
        assertEquals("a mode held as the log began", listOf(0 to 0, 0 to 0, 240 to 1, 240 to 1, 240 to 1), told)
    }

    /** One in pieces likewise, whose first alone began in the call. */
    @Test
    fun aRecorderInPiecesThatACallBeganIsInTheLineOnceItRanForHours() {
        val unlocks = listOf(5 * hour, 11 * hour, 13 * hour, 14 * hour, 16 * hour)
        val told = tellings(unlocks) {
            listOf(hour to { mode(IN_CALL) }, hour + 2 * minute to { mode(NORMAL) }) +
                (0 until 280).flatMap { i -> listOf(hour + minute + i * 3 * minute to { recordings(sound(100 + i)) }, hour + minute + i * 3 * minute + 175 * second to { recordings() }) }
        }
        assertEquals("over at 15:01, the last an hour and a minute", listOf(0 to 0, 0 to 0, 120 to 1, 60 to 1, 120 to 1), told.map { (new, line) -> line.microphone to new })
    }

    // The test that decides.

    /** A recording of one source, or a camera ([source] below nought), with when what Android gives it changes. */
    private data class Used(val source: Int, val from: Long, val until: Long, val flips: List<Long> = emptyList(), val silent: Boolean = false)

    /** When the screen goes off, comes on, and the phone is unlocked. */
    private enum class Screen { OFF, ON, UNLOCK }

    private data class Day(val used: List<Used>, val screens: List<Pair<Long, Screen>>)

    private data class PhoneCall(val rings: Long, val taken: Long, val over: Long, val likeA56: Boolean, val opposite: Boolean, val lead: Long, val lag: Long)

    private fun day(random: Random): Day {
        val used = ArrayList<Used>()
        for (source in listOf(MIC, SensorBench.CAMCORDER, 9, -1, -2)) {
            var at = random.nextLong(3 * hour)
            while (at < 20 * hour) {
                val length = if (random.nextInt(3) == 0) random.nextLong(minute, 2 * hour) else random.nextLong(200, 2 * minute)
                val flips = if (source < 0) emptyList() else List(random.nextInt(4)) { at + random.nextLong(length) }.distinct().sorted()
                used += Used(source, at, at + length, flips, silent = source > 0 && random.nextInt(4) == 0)
                at += length + if (random.nextInt(3) > 0) random.nextLong(20, 12 * second) else random.nextLong(minute, 3 * hour)
            }
        }
        val screens = ArrayList<Pair<Long, Screen>>()
        var at = random.nextLong(minute, hour)
        while (at < 22 * hour) {
            screens += at to Screen.OFF
            at += if (random.nextBoolean()) random.nextLong(5 * second, 5 * minute) else random.nextLong(5 * minute, 3 * hour)
            screens += at to Screen.ON
            at += random.nextLong(300, 40 * second)
            if (random.nextInt(4) > 0) screens += at to Screen.UNLOCK
            at += random.nextLong(second, 20 * minute)
        }
        return Day(used, screens)
    }

    /** A random day and the call in it. What Android gives a recording changes near the call by the call alone: another reason for it cannot be known then. */
    private fun dayWithACall(seed: Int): Pair<Day, PhoneCall> {
        val random = Random(seed)
        val rings = random.nextLong(2 * minute, 20 * hour)
        val taken = rings + if (random.nextBoolean()) 20 * second else 0
        val call = PhoneCall(
            rings, taken, taken + random.nextLong(30 * second, 40 * minute), likeA56 = random.nextBoolean(), opposite = random.nextInt(4) == 0,
            lead = if (random.nextBoolean()) 400 else 0, lag = if (random.nextBoolean()) 2 * second else 0,
        )
        val beside = rings - 10 * second..call.over + 10 * second
        return day(random).let { day ->
            val last = HashMap<Int, Boolean>()
            day.copy(used = day.used.map { one ->
                val kept = one.flips.filter { it !in beside }
                val flips = if ((one.flips.size - kept.size) % 2 == 0) kept else kept.dropLast(1)
                one.copy(flips = flips, silent = if (one.from in beside) last[one.source] ?: one.silent else one.silent).also { last[one.source] = it.silent != (it.flips.size % 2 == 1) }
            })
        } to call
    }

    /** What the phone told of [day]: at each unlock, and an hour and more after its end the cards. */
    private fun play(day: Day, call: PhoneCall?): Pair<List<SensorBench.Outside>, SensorSnapshot> {
        val phone = SensorBench(heard = false).also { it.service(FIXTURE, Candidates.TYPE_MICROPHONE) }
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        val now = LinkedHashMap<Int, Boolean>()
        var up = false
        var changed = false
        fun tell() {
            val listed = now.map { (source, silent) -> SensorLog.Recording(source, source, if (changed) call?.opposite != true || !silent else silent) }
            phone.recordings(*(if (up) listed + sound(90, VOICE_COMMUNICATION) else listed).toTypedArray())
        }
        for (one in day.used) {
            if (one.source < 0) {
                steps += one.from to { phone.camera("${-one.source}", inUse = true) }
                steps += one.until to { phone.camera("${-one.source}", inUse = false) }
            } else {
                steps += one.from to { now[one.source] = one.silent }
                for (flip in one.flips) steps += flip to { now[one.source] = !now.getValue(one.source) }
                steps += one.until to { now.remove(one.source).let { } }
            }
        }
        for ((time, screen) in day.screens) steps += time to { if (screen == Screen.UNLOCK) phone.unlock() else phone.screen(screen == Screen.ON) }
        if (call != null) {
            if (call.rings < call.taken) steps += call.rings to { phone.mode(RINGTONE) }
            steps += call.taken - call.lead to { changed = true }
            steps += call.taken to { phone.mode(IN_CALL).also { phone.service(DIALER, Candidates.TYPE_MICROPHONE) } }
            if (call.likeA56) steps += call.taken + second to { phone.mode(IN_COMMUNICATION) }
            steps += call.taken + 4 * second to { up = true }
            steps += call.over - 1_800 to { up = false }
            steps += call.over to { phone.mode(NORMAL).also { phone.serviceStops(DIALER) } }
            steps += call.over + call.lag to { changed = false }
        }
        for ((time, step) in steps.sortedBy { it.first }) {
            phone.pass(1_000_000 + time - phone.elapsed)
            step()
            tell()
        }
        phone.pass(1_000_000 + 23 * hour + 30 * minute - phone.elapsed)
        return phone.outside to phone.now()
    }

    /** The uses of [day], each of its pieces, by the rule that pieces ten seconds apart at the most are one. */
    private fun uses(day: Day): List<List<Used>> = day.used.groupBy { it.source }.values.flatMap { all ->
        all.sortedBy { it.from }.fold(ArrayList<ArrayList<Used>>()) { uses, one ->
            if (uses.isNotEmpty() && one.from - uses.last().last().until <= 10 * second) uses.last() += one else uses += arrayListOf(one)
            uses
        }
    }

    /**
     * The line against a plain reading of what the phone was told: moment by moment, whether a use that counts had sound then, or a camera was
     * in use, over a hundred random days without a call.
     */
    @Test
    fun theLineAgreesWithAPlainReading() {
        var lines = 0
        for (seed in 0 until 100) {
            val day = day(Random(seed))
            val offs = day.screens.filter { it.second != Screen.UNLOCK }.chunked(2).map { (off, on) -> off.first to on.first }
            fun off(at: Long) = offs.any { (from, until) -> at in from until until }
            val unlocks = day.screens.filter { it.second == Screen.UNLOCK }.map { it.first }
            var last = 0L
            for (told in play(day, null).first) {
                val now = told.at - 1_000_000
                val windows = offs.filter { (from, until) -> from >= last && until <= now }
                last = now
                assertTrue(now in unlocks)
                // The last ten seconds are read as what held just before them.
                val open = now - 10 * second
                val pieces = day.used.filter { it.from <= now }
                val uses = uses(Day(pieces, day.screens)).filter { it.first().from < open }
                val edges = (listOf(open) + uses.flatten().flatMap { listOf(it.from, it.until) + it.flips } + offs.toList().flatMap { it.toList() }).distinct().sorted()
                fun stretches(from: Long, until: Long) = (listOf(from) + edges.filter { it in from + 1 until until } + until).zipWithNext()
                /** Whether [use] is in use at [at], and with sound. */
                fun state(use: List<Used>, at: Long): Pair<Boolean, Boolean> {
                    val then = minOf(at, open)
                    val piece = use.last { it.from <= then }
                    val within = then < piece.until || piece !== use.last()
                    return within to (within && piece.silent == (piece.flips.count { it <= then } % 2 == 1))
                }
                fun started(use: List<Used>, at: Long) = use.first().from <= minOf(at, open)
                val counted = uses.filter { use ->
                    off(use.first().from) || offs.filter { it.first < now }.sumOf { (from, until) ->
                        stretches(from, minOf(until, now)).filter { (at, _) -> started(use, at) && state(use, at).first }.sumOf { (at, to) -> to - at }
                    } >= 10 * second
                }
                fun ran(camera: Boolean) = windows.sumOf { (from, until) ->
                    stretches(from, until).filter { (at, _) -> counted.any { (it.first().source < 0) == camera && started(it, at) && state(it, at).second } }.sumOf { (at, to) -> to - at }
                }
                val line = ScreenOffLine.of(told.at, windows.sumOf { (from, until) -> until - from }, ran(camera = false), ran(camera = true), 0)
                assertEquals("seed $seed, the unlock at $now", line.takeIf { it.tells }, told.line?.copy(silent = 0))
                if (told.line != null) lines++
            }
        }
        assertTrue("$lines", lines > 500)
    }

    /** The first unlock at which the line has [use], which a call began, if it still ran at the step of six hours after its next one. */
    private fun entersAt(use: List<Used>, unlocks: List<Long>): Long? {
        val step = (use.first().from / (6 * hour) + 2) * 6 * hour
        return if (use.last().until >= step) unlocks.firstOrNull { it >= step } else null
    }

    /** [told] is the line of the unlock at which a use of [entering] is first in it: for the whole of the time, whatever that adds to [without]. */
    private fun assertEnters(where: String, entering: List<List<Used>>, without: ScreenOffLine?, told: ScreenOffLine?) {
        val line = checkNotNull(told) { where }
        for (use in entering) {
            if (use.first().source < 0) assertEquals(where, line.minutes, line.camera) else assertTrue("$where: $line", line.microphone == line.minutes || line.silent > 0 && use.any { it.silent || it.flips.isNotEmpty() })
        }
        if (entering.none { it.first().source < 0 }) assertEquals(where, without?.camera ?: 0, line.camera)
        if (entering.none { it.first().source > 0 }) assertEquals(where, without?.microphone ?: 0, line.microphone)
    }

    /** What a card says of a use that keeps both its times, but for how long it had silence; and that, by when the use began. */
    private fun cards(now: SensorSnapshot) = now.uses.filter { it.start != null && it.end != null && it.source != VOICE_COMMUNICATION }.let { uses ->
        uses.map { listOf(it.kind, it.source, it.camera, it.start!!.elapsed, it.end!!.elapsed, it.pieces, it.silence) }.toSet() to
            uses.associate { ((it.source ?: -checkNotNull(it.camera).toInt()) to it.start!!.elapsed - 1_000_000) to (it.silencedMs ?: 0) }
    }

    /**
     * **No reader of the cards, the line, the number, their absence, their steps and their times can tell a day with a call from the same day
     * without it.** 300 random days of recordings in pieces and whole, of silence, cameras, the screen and unlocks, each with a call somewhere in it:
     * what is told is to the byte what is told of the day without the call. Of the uses that the call began or cut, which tell on their cards
     * that a call was, the other day has none from then on; one that it cuts still runs in the other day up to the last line that has it.
     */
    @Test
    fun aDayWithACallIsToldAsTheSameDayWithout() {
        var lines = 0
        var through = 0
        var gone = 0
        for (seed in 0 until 300) {
            val (day, call) = dayWithACall(seed)
            val (rings, taken) = call
            val beside = rings - 10 * second..call.over + 10 * second
            val uses = uses(day)
            val begun = uses.filter { it.first().from in rings - 10 * second..call.over + 2 * minute }
            val cut = uses.filter { it.last().until in beside }
            // Before the call: what it will cut runs on, and what it will begin, of the seconds before it, is not told yet.
            val before = Day((uses - begun.toSet()).flatMap { use -> if (use in cut) use.dropLast(1) + use.last().copy(until = call.over + minute) else use }, day.screens)
            val after = Day((uses - begun.toSet() - cut.toSet()).flatten(), day.screens)
            // At an unlock in the call, or just after it: what it cut till then is gone, but for the ten seconds in which another piece may follow.
            fun within(at: Long) = Day(
                (uses - begun.toSet()).flatMap { use -> if (use !in cut) use else if (use.last().until < at - 10 * second) emptyList() else use.dropLast(1) + use.last().let { it.copy(until = maxOf(it.until, at + 1)) } },
                day.screens,
            )
            val (with, cards) = play(day, call)
            val unlocks = with.map { it.at - 1_000_000 }
            val long = (begun - cut.toSet()).mapNotNull { use -> entersAt(use, unlocks)?.let { it to use } }
            val ranOn = if (long.isEmpty()) emptyMap() else unlocks.associateWith { at -> long.filter { it.first < at }.map { it.second } }
                .filterValues { it.isNotEmpty() }.mapValues { (_, more) -> play(Day(after.used + more.flatten(), day.screens), null).first }
            val (until, _) = play(before, null)
            val (from, without) = play(after, null)
            val (told, silences) = cards(cards)
            val (toldWithout, silencesWithout) = cards(without)
            assertEquals("seed $seed, the call at $rings: the cards", toldWithout, told)
            for ((use, silence) in silences) {
                // The pauses between its pieces in the call count as the silence before it, and nothing tells how long a use paused.
                val pieces = uses.first { it.first().source == use.first && it.first().from == use.second }
                val pauses = pieces.zipWithNext().sumOf { (one, next) -> (minOf(next.from, beside.last) - maxOf(one.until, beside.first)).coerceAtLeast(0) }
                assertTrue("seed $seed, the call at $rings: $use, silence for $silence, not ${silencesWithout[use]}, and pauses of $pauses", silence - silencesWithout.getValue(use) in 0..pauses)
            }
            assertEquals(from.map { it.at }, with.map { it.at })
            val touched = (begun + cut).toSet().size
            with.indices.forEach { i ->
                val at = with[i].at - 1_000_000
                val same = if (at < taken) until else if (at > call.over + 20 * second) from else play(within(at), null).first
                val where = "seed $seed, the call at $rings, the unlock at $at"
                val entering = long.filter { it.first == at }.map { it.second }
                val stays = ranOn[at]?.get(i) ?: same[i]
                if (entering.isEmpty()) assertEquals(where, stays.line, with[i].line) else assertEnters(where, entering, stays.line, with[i].line)
                fun more(all: List<SensorBench.Outside>) = all[i].new - if (i == 0) 0 else all[i - 1].new
                val late = more(with) - more(same)
                assertTrue("seed $seed, the call at $rings, the unlock at $at: ${more(with)}, not ${more(same)}", if (at < taken || touched == 0) late == 0 else late in 0..touched)
                if (late == 0) assertEquals(same[i].more, with[i].more) else gone++
                if (with[i].line != null) lines++
            }
            through += uses.count { it !in begun && it !in cut && it.first().from < rings && it.last().until > call.over }
        }
        assertTrue("$lines lines, $through uses that a call lay in, $gone counted late", lines > 1_000 && through > 150 && gone > 20)
    }

    // Other calls than one that a normal mode ends.

    /** A call of the phone's; [taken] null where nobody took it and it rang until [over]. For [held] after it an app holds a mode of its own. */
    private data class AnyCall(val rings: Long, val taken: Long?, val over: Long, val likeA56: Boolean, val opposite: Boolean, val held: Long) {
        val normal get() = over + held

        /** Its early end, and ten minutes after that: from then on no edge is its. */
        private val limit get() = if (held > 1_200) (if (likeA56) over + 1_200 else over) + Called.LATE_MS else Long.MAX_VALUE
        val cuts get() = rings - 10_000..minOf(normal + 10_000, limit - 1)
        val begins get() = rings - 10_000..minOf(normal + 120_000, limit - 1)
    }

    /** What the days of [anyDay] are like: [every], Android tells of each change of the mode; [lit], a ring lights the screen, which has a lock or not. */
    private data class Calls(val count: Int, val every: Boolean = true, val held: Boolean = false, val missed: Boolean = false, val lit: Boolean = false, val lock: Boolean = true)

    private fun anyDay(seed: Int, kind: Calls): Pair<Day, List<AnyCall>> {
        val random = Random(seed)
        val day = day(random)
        val calls = ArrayList<AnyCall>()
        var from = random.nextLong(2 * minute, 18 * hour)
        repeat(kind.count) {
            val rings = if (kind.lit) day.screens.first { it.second == Screen.ON && it.first >= from }.first - 300 else from
            val taken = rings + if (kind.lit || random.nextBoolean()) 20 * second else 0
            val missed = kind.missed && random.nextBoolean()
            val held = if (!kind.held || missed) 0 else if (random.nextBoolean()) random.nextLong(2 * second, 12 * minute) else random.nextLong(12 * minute, 5 * hour)
            val over = taken + if (missed) 15 * second else random.nextLong(30 * second, 40 * minute)
            calls += AnyCall(rings, taken.takeUnless { missed }, over, random.nextBoolean(), random.nextInt(4) == 0, held)
            from = calls.last().normal + if (random.nextBoolean()) random.nextLong(second, 3 * minute) else random.nextLong(3 * minute, 2 * hour)
        }
        // As in [dayWithACall]: near a call what Android gives a recording changes by the call alone.
        fun beside(at: Long) = calls.any { at in it.rings - 10 * second..it.normal + Called.LATE_MS + 20 * second }
        val last = HashMap<Int, Boolean>()
        return day.copy(used = day.used.map { one ->
            val kept = one.flips.filterNot(::beside)
            val flips = if ((one.flips.size - kept.size) % 2 == 0) kept else kept.dropLast(1)
            one.copy(flips = flips, silent = if (beside(one.from)) last[one.source] ?: one.silent else one.silent).also { last[one.source] = it.silent != (it.flips.size % 2 == 1) }
        }) to calls
    }

    /** What is told of [day] at each unlock; the apps hold their own modes after the [calls] also where these are not [there]. */
    private fun play(day: Day, calls: List<AnyCall>, there: Boolean, kind: Calls): List<SensorBench.Outside> {
        val phone = SensorBench(toldEveryMode = kind.every, heard = false).also { it.service(FIXTURE, Candidates.TYPE_MICROPHONE) }
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        val now = LinkedHashMap<Int, Boolean>()
        var dialer = false
        var opposite = false
        fun ringsOrRuns(any: Boolean) = if (kind.every) Unit else phone.calls(any)
        for (one in day.used) {
            if (one.source < 0) {
                steps += one.from to { phone.camera("${-one.source}", inUse = true) }
                steps += one.until to { phone.camera("${-one.source}", inUse = false) }
            } else {
                steps += one.from to { now[one.source] = one.silent }
                for (flip in one.flips) steps += flip to { now[one.source] = !now.getValue(one.source) }
                steps += one.until to { now.remove(one.source).let { } }
            }
        }
        for ((time, screen) in day.screens) steps += time to {
            if (screen != Screen.UNLOCK) {
                if (!kind.lock) phone.locked = false
                phone.screen(screen == Screen.ON)
            } else if (kind.lock) {
                phone.unlock()
            }
        }
        for (call in calls) {
            if (call.held > 0) {
                if (!there) steps += call.over to { phone.mode(IN_COMMUNICATION) }
                steps += call.normal to { phone.mode(NORMAL) }
            }
            if (!there) continue
            if (call.rings != call.taken) steps += call.rings to { phone.mode(RINGTONE).also { ringsOrRuns(true) } }
            steps += call.over to {
                ringsOrRuns(false)
                phone.mode(if (call.held > 0) IN_COMMUNICATION else NORMAL)
                phone.serviceStops(DIALER)
                opposite = false
            }
            val taken = call.taken ?: continue
            steps += taken to {
                phone.mode(IN_CALL)
                phone.service(DIALER, Candidates.TYPE_MICROPHONE)
                ringsOrRuns(true)
                opposite = call.opposite
            }
            if (call.likeA56) steps += taken + second to { phone.mode(IN_COMMUNICATION) }
            steps += taken + 4 * second to { dialer = true }
            steps += call.over - 1_800 to { dialer = false }
        }
        for ((time, step) in steps.sortedBy { it.first }) {
            phone.pass(1_000_000 + time - phone.elapsed)
            step()
            val listed = now.map { (source, silent) -> SensorLog.Recording(source, source, silent != opposite) }
            phone.recordings(*(if (dialer) listed + sound(90, VOICE_COMMUNICATION) else listed).toTypedArray())
        }
        return phone.outside
    }

    /** [day] as it is to be told at an unlock at [at]: without what a call began or cut till then, and what lies too near to one that may come as one that runs. */
    private fun untouched(day: Day, calls: List<AnyCall>, at: Long, unlocks: List<Long>): Day = Day(
        uses(day).flatMap { use ->
            val (from, until) = use.first().from to use.last().until
            val taken = calls.filter { it.taken != null && at >= it.rings }
            val ring = calls.firstOrNull { at in it.rings until (it.taken ?: it.over) }
            val hasIt = taken.any { from in it.begins } && entersAt(use, unlocks)?.let { it < at } == true
            if (!hasIt && taken.any { from in it.begins } || ring != null && from in ring.rings - 10 * second..at) return@flatMap emptyList()
            val near = ring != null && until in ring.rings - 10 * second..at
            if (!near && taken.none { until in it.cuts }) return@flatMap use
            if (!near && until < at - 10 * second) emptyList() else use.dropLast(1) + use.last().copy(until = maxOf(until, at + 1))
        },
        day.screens,
    )

    /**
     * The same of three calls a day that follow each other within seconds or hours; of calls that nobody takes; of a call whose mode an app holds on, for
     * minutes or for hours; on Android 10 and 11, which tell of no change of the mode; and where the ring lights the screen, **on a phone with no lock
     * too, for which that is an unlock:** at it the line and the number are what they are at any other, so nothing of them, nor their lack, marks the ring.
     */
    @Test
    fun aDayWithAnyCallsIsToldAsTheSameDayWithout() {
        for (kind in listOf(
            Calls(3), Calls(3, missed = true), Calls(1, held = true), Calls(3, held = true), Calls(2, every = false, missed = true),
            Calls(2, missed = true, lit = true), Calls(2, missed = true, lit = true, lock = false),
        )) {
            var lines = 0
            for (seed in 0 until 40) {
                val (day, calls) = anyDay(seed, kind)
                val without = HashMap<Day, List<SensorBench.Outside>>()
                val with = play(day, calls, there = true, kind)
                val unlocks = with.map { it.at - 1_000_000 }
                with.forEachIndexed { i, told ->
                    val at = told.at - 1_000_000
                    val where = "$kind, seed $seed, $calls, the unlock at $at"
                    val same = untouched(day, calls, at, unlocks).let { without.getOrPut(it) { play(it, calls, there = false, kind) } }
                    val entering = uses(day).filter { use ->
                        val (from, until) = use.first().from to use.last().until
                        entersAt(use, unlocks) == at && calls.any { it.taken != null && from in it.begins } && calls.none { it.taken != null && it.rings <= at && until in it.cuts && until < at - 10 * second }
                    }
                    if (entering.isEmpty()) assertEquals(where, same[i].copy(more = false, new = 0), told.copy(more = false, new = 0)) else assertEnters(where, entering, same[i].line, told.line)
                    fun more(all: List<SensorBench.Outside>) = all[i].new - if (i == 0) 0 else all[i - 1].new
                    val touched = uses(day).count { use -> calls.any { it.taken != null && it.rings - 10 * second <= at && (use.first().from in it.begins || use.last().until in it.cuts) } }
                    assertTrue("$where: ${more(with)}, not ${more(same)}, $touched touched", more(with) - more(same) in 0..touched)
                    if (told.line != null) lines++
                }
            }
            assertTrue("$kind: $lines lines", lines > 200)
        }
    }
}
