package org.visadahyu.datapavan.network.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.DIALER
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.silence
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.sound

/**
 * The two ends of a phone's call along a recorder's session, and what the history is handed (ADR 0060, decisions 1 and 3,
 * amended 2026-12-22): no time of a call, no recorder's name lost, and its hours in the minutes and the notice.
 */
class CallEndsTest {
    private val microphone = Candidates.TYPE_MICROPHONE
    private val dialers = sound(90, VOICE_COMMUNICATION)

    /** The screen off, and a service of the fixture's that records. */
    private fun recorder() = SensorBench().apply {
        service(FIXTURE, microphone)
        pass(10_000)
        screen(false)
    }

    /** A carrier's call as the Galaxy A56 showed two: the phone's mode for a second, its own recording from four. */
    private fun SensorBench.a56Call(vararg beside: SensorLog.Recording, ms: Long) {
        service(DIALER, microphone)
        mode(IN_CALL)
        pass(1_000)
        mode(IN_COMMUNICATION)
        pass(3_000)
        recordings(*beside, dialers)
        pass(ms - 4_000)
        recordings(*beside)
    }

    /**
     * A recorder that holds the communication mode over a call and goes on for hours: on a phone that shows its own mode to
     * the call's end, and on one like the A56. Android never reports a normal mode while it records.
     */
    @Test
    fun aRecorderThatHoldsTheModeOverACallHidesNoMinuteAndNoName() {
        for (likeA56 in listOf(false, true)) {
            val phone = recorder()
            phone.mode(IN_COMMUNICATION)
            phone.recordings(sound(17))
            phone.pass(60_000)
            if (likeA56) {
                phone.a56Call(silence(17), ms = 60_000)
                phone.recordings(sound(17))
            } else {
                phone.mode(IN_CALL)
                phone.recordings(silence(17))
                phone.pass(60_000)
                phone.mode(IN_COMMUNICATION)
                phone.recordings(sound(17))
            }
            phone.pass(3 * 3_600_000)
            val off = phone.snapshot().screenOff!!
            // On the A56 the sign takes three seconds to tell.
            assertEquals("$likeA56", 60_000L + 3 * 3_600_000 - if (likeA56) 3_000 else 0, off.microphoneMs)
            assertTrue("$likeA56", off.events >= 1)
            val now = phone.sessions().last { it.audioSession == 17 }
            assertEquals("Now shows it with its times, and says what it may be", InCall.MAYBE to null, now.inCall to now.end)
            assertNull("no time is handed over before a normal mode", phone.uses.find { it.times != null })
            phone.recordings()
            phone.pass(60_000)
            phone.snapshot()
            val use = phone.uses.single { it.inferred.candidates.first().app == FIXTURE }
            assertNull(use.times)
            assertEquals(false to true, use.startInCall to use.endInCall)
            assertEquals("its minutes, before the call and where it may have been one", 60_000L, use.days.sumOf { it.outsideMs })
            assertTrue(use.days.sumOf { it.maybeMs } >= 3 * 3_600_000)
        }
    }

    /** The same, ended after the mode was normal again: the history then has its two times, and nothing of a call. */
    @Test
    fun onceTheModeIsNormalARecordingAcrossACallHasItsOwnTimes() {
        val phone = recorder()
        phone.recordings(sound(17))
        val start = phone.wall
        phone.pass(60_000)
        phone.a56Call(silence(17), ms = 60_000)
        phone.pass(1_800)
        phone.mode(NORMAL)
        phone.recordings(sound(17))
        phone.pass(60_000)
        val end = phone.wall
        phone.recordings()
        phone.pass(60_000)
        phone.snapshot()
        val use = phone.uses.single { it.times != null }
        assertEquals(start to end, use.times?.let { it.start.wall to it.end.wall })
        assertEquals("no minutes, which would leave out the call's", emptyList<UseDay>(), use.days)
        assertEquals("Android silenced it in the call: that is not said, since it would tell of one", SensorUse.Silence.NEVER, use.silence)
        assertEquals(false to false, use.startInCall to use.endInCall)
        val dialer = phone.uses.single { it.times == null }
        assertEquals("the call's own recording: its minutes, and who", DIALER to 56_000L, dialer.inferred.candidates.first().app to dialer.days.single().maybeMs)
    }

    /** A call whose mode changes in its middle, as with its bearer: a notice too many, and no time written. */
    @Test
    fun aCallWhoseModeChangesInItsMiddleWritesNoTime() {
        val phone = recorder()
        phone.service(DIALER, microphone)
        phone.mode(IN_CALL)
        phone.pass(20_000)
        phone.recordings(dialers)
        phone.pass(40_000)
        phone.mode(IN_COMMUNICATION)
        phone.pass(60_000)
        phone.recordings()
        phone.pass(1_800)
        phone.mode(NORMAL)
        phone.pass(60_000)
        val now = phone.snapshot()
        assertEquals("the first part a call's, the rest taken for none", 40_000L to 60_000L, now.screenOff!!.let { it.callMicrophoneMs to it.microphoneMs })
        assertEquals(1, now.screenOff.events)
        assertEquals("the day's count has what ran under the phone's mode", 1 to 40_000L, now.calls!!.let { it.recordings to it.microphoneMs })
        val use = phone.uses.single()
        assertNull(use.times)
        assertEquals(60_000L, use.days.single().maybeMs)
    }

    /** What stays (decision 1): one opened like the call's as the call's ends keeps out of the minutes, not of the history. */
    @Test
    fun aCallLikeRecordingOpenedAsTheCallsEndsIsStillNamed() {
        val phone = recorder()
        phone.a56Call(ms = 60_000)
        phone.pass(500)
        phone.recordings(sound(17, VOICE_COMMUNICATION))
        phone.pass(3_600_000)
        assertEquals(0L to 0, phone.snapshot().screenOff!!.let { it.microphoneMs to it.events })
        phone.recordings()
        phone.pass(60_000)
        phone.snapshot()
        val use = phone.uses.last()
        assertNull(use.times)
        assertEquals("with the call's own, which it follows at once: the same app may have made both", 56_000L + 3_600_000L, use.days.sumOf { it.maybeMs })
        assertTrue(FIXTURE in use.inferred.candidates.map { it.app })
        // Its own end is a sign like the call's: what records after it counts again.
        phone.recordings(sound(18))
        phone.pass(10_000)
        assertEquals(10_000L to 1, phone.snapshot().screenOff!!.let { it.microphoneMs to it.events })
    }

    /** A headset taken up in a call: its recording ends and begins again at once, and the call goes on. */
    @Test
    fun aRouteChangeEndsNoCall() {
        for ((gap, goesOn) in listOf(120L to true, 5_000L to false)) {
            val phone = recorder()
            phone.a56Call(ms = 30_000)
            phone.pass(gap)
            phone.recordings(sound(91, VOICE_COMMUNICATION))
            phone.pass(30_000)
            val off = phone.snapshot().screenOff!!
            assertEquals("$gap", if (goesOn) 56_000L to 0L else 26_000L to 30_000L, off.callMicrophoneMs to off.microphoneMs)
            assertEquals("$gap", if (goesOn) 0 else 1, off.events)
        }
    }

    /**
     * The Galaxy A56's calls of 2026-12-21 as Android told them (BH2's spike, run r20261221151443; milliseconds, the audio
     * modes, and the recordings by audio session and source): two carrier calls, two of WhatsApp and four of IMO, here with
     * the screen off. The normal mode after the long IMO call is not in the run's files, which keep only its cases' windows,
     * and is put a second after that recording's end. The minutes of the carrier's two recordings are a call's to their end, the others' none, and in the
     * history the carrier's have no time and each messenger's its own, but for the two parts of a WhatsApp call made half a
     * minute after the first carrier's: the call's screen was still among the apps just left. Two of IMO's, six seconds apart, are one.
     */
    @Test
    fun theA56sCallsAsAndroidToldThem() {
        val phone = SensorBench(interactive = false)
        val told = """
            12242 mode 3|34116 mode 0|52798 mode 2|53775 mode 3|64506 list 16257:7|133444 list|135254 mode 0|161054 mode 3
            161602 list 16289:7|169293 list|169409 list 16297:1|346437 list|347139 mode 0|380725 list 16329:7|381320 mode 3
            403695 list|404688 mode 0|423028 mode 3|436047 list 16353:7|610580 list|611560 mode 0|613037 mode 1
            613646 list 16401:16|613996 mode 0|616300 list 16401:16 16409:7|617488 list 16409:7|617500 mode 3|1461188 list
            1462188 mode 0|1488891 mode 3|1488977 list 16449:7|1507245 list|1508220 mode 0|1520604 mode 1|1521062 list 16489:16
            1522050 mode 0|1523988 list 16489:16 16497:7|1525395 mode 3|1525403 list 16497:7|1605606 list|1606564 mode 0
            1638609 mode 2|1639662 mode 3|1642628 list 16537:7|1702425 list|1704081 mode 0
        """.trimIndent().split('|', '\n').map { it.trim().split(' ') }
        var now = 0L
        for (word in told) {
            phone.pass(word[0].toLong() - now)
            now = word[0].toLong()
            if (word[1] == "mode") {
                phone.mode(word[2].toInt())
            } else {
                phone.recordings(*word.drop(2).map { it.split(':') }.map { (id, source) -> sound(id.toInt(), source.toInt()) }.toTypedArray())
            }
        }
        phone.pass(60_000)
        val off = phone.snapshot().screenOff!!
        val carriers = (133_444L - 64_506) + (1_702_425L - 1_642_628)
        assertEquals("to the end of each, no sign having come before the normal mode", carriers, off.callMicrophoneMs)
        assertEquals(9, off.events)
        assertEquals(listOf(16257, 16537), phone.sessions().filter { it.inCall != InCall.NO }.map { it.audioSession })
        assertEquals("the carrier's two alone may have been a call's", carriers, phone.uses.sumOf { use -> use.days.sumOf { it.maybeMs } })
        assertEquals(listOf(true, true, true, false, false, false, false, false, false, true), phone.uses.map { it.times == null })
        assertEquals("no recording ran under the phone's own mode", 0, phone.snapshot().calls!!.recordings)
    }

    /** Which of a recording's two edges are a call's, however the call lies to them. */
    @Test
    fun anEdgeInsideACallHasNoTime() {
        fun use(before: Long, inside: Long, after: Long): SensorUse {
            val phone = recorder()
            if (before > 0) phone.recordings(sound(17))
            phone.pass(before)
            phone.mode(IN_CALL)
            if (before == 0L) phone.recordings(silence(17))
            phone.pass(inside)
            if (after == 0L) phone.recordings()
            phone.mode(NORMAL)
            phone.pass(after)
            if (after > 0) phone.recordings()
            phone.pass(60_000)
            phone.snapshot()
            return phone.uses.single()
        }
        assertNotNull("before it and after it", use(20_000, 60_000, 20_000).times)
        val begunIn = use(0, 60_000, 3 * 3_600_000)
        assertNull("a recorder that starts within a call and goes on for hours", begunIn.times)
        assertEquals(true to false, begunIn.startInCall to begunIn.endInCall)
        assertEquals("has its day, its app and its hours", 3 * 3_600_000L, begunIn.days.sumOf { it.outsideMs })
        assertEquals(FIXTURE, begunIn.inferred.candidates.first().app)
        assertEquals(false to true, use(60_000, 60_000, 0).let { it.startInCall to it.endInCall })
        val within = use(0, 60_000, 0)
        assertEquals("all of it in the call: the day's count alone", false, within.hasRow)
    }

    /** An edge within seconds of a call, outside it, would date it as well: it is taken for the call's, on each side. */
    @Test
    fun anEdgeWithinSecondsOfACallIsTheCalls() {
        fun recording(from: Long, to: Long): SensorUse {
            val phone = recorder()
            // A call from 100 s to 200 s.
            val steps = mapOf<Long, () -> Unit>(100_000L to { phone.mode(IN_CALL) }, 200_000L to { phone.mode(NORMAL) }) +
                mapOf(from to { phone.recordings(sound(17)) }, to to { phone.recordings() })
            var now = 0L
            for ((at, step) in steps.toSortedMap()) {
                phone.pass(at - now)
                now = at
                step()
            }
            phone.pass(60_000)
            phone.snapshot()
            return phone.uses.single()
        }
        fun edges(from: Long, to: Long) = recording(from, to).let { it.startInCall to it.endInCall }
        assertEquals("ends as the phone rings", false to true, edges(20_000, 95_000))
        assertEquals(false to false, edges(20_000, 89_000))
        assertEquals("starts as it rings, and ends an hour after", true to false, edges(95_000, 3_800_000))
        assertEquals(true to true, edges(92_000, 97_000))
        assertEquals("starts as it ends", true to false, edges(205_000, 300_000))
        assertEquals("ends just after it", false to true, edges(20_000, 205_000))
        assertEquals(false to false, edges(20_000, 211_000))
        assertEquals("the call's screen is still one just left, and would be named beside its time", true to false, edges(319_000, 400_000))
        assertEquals(false to false, edges(321_000, 400_000))
    }

    /** A call begins, for the edges near it, with the ring before it; a ring that comes to nothing is none, and one held on is none. */
    @Test
    fun theRingBeforeACallIsTheCalls() {
        fun edges(from: Long, to: Long, ring: Long = 40_000, answered: Boolean = true): Pair<Boolean, Boolean> {
            val phone = recorder()
            phone.pass(100_000)
            val steps = sortedMapOf<Long, () -> Unit>(
                0L to { phone.mode(SensorBench.RINGTONE) },
                ring to { phone.mode(if (answered) IN_CALL else NORMAL) },
                ring + 60_000 to { phone.mode(NORMAL) },
            )
            for ((at, what) in listOf<Pair<Long, () -> Unit>>(from to { phone.recordings(sound(17)) }, to to { phone.recordings() })) {
                steps.merge(at, what) { a, b -> { a(); b() } }
            }
            var now = steps.firstKey()
            phone.pass(100_000 + now)
            for ((at, step) in steps) {
                phone.pass(at - now)
                now = at
                step()
            }
            phone.pass(200_000)
            phone.snapshot()
            return phone.uses.single().let { it.startInCall to it.endInCall }
        }
        assertEquals("starts as it rings", true to false, edges(5_000, 3_600_000))
        assertEquals("both within the ring", true to true, edges(5_000, 9_000))
        assertEquals("ends as it begins to ring", false to true, edges(-60_000, -5_000))
        assertEquals(false to false, edges(-60_000, -11_000))
        assertEquals("a call missed", false to false, edges(5_000, 3_600_000, answered = false))
        assertEquals("longer than any call rings", false to false, edges(5_000, 9_000, ring = 200_000))
    }

    /**
     * What Android did to a recording because of a call is not said beside its times: neither its silence, which may come a
     * little before the call's mode and go a little after, nor whose recording it was told apart from.
     */
    @Test
    fun aRecordingAcrossACallSaysNothingOfIt() {
        for (call in listOf(true, false)) {
            val phone = recorder()
            phone.service("another.recorder", microphone)
            phone.pass(10_000)
            phone.recordings(sound(17))
            phone.pass(300_000)
            if (call) {
                phone.service(DIALER, microphone)
                phone.recordings(silence(17), dialers)
                phone.pass(400)
                phone.a56Call(silence(17), ms = 60_000)
                phone.pass(1_800)
                phone.mode(NORMAL)
                phone.recordings(silence(17), sound(91, VOICE_COMMUNICATION))
                phone.pass(5_000)
                phone.recordings(sound(17))
            }
            phone.pass(300_000)
            phone.recordings()
            phone.pass(80_000)
            phone.snapshot()
            val use = phone.uses.single { it.times != null }
            assertEquals("$call", SensorUse.Silence.NEVER, use.silence)
            assertEquals("$call", listOf("another.recorder", FIXTURE), use.inferred.candidates.map { it.app })
            if (call) assertEquals("Now ranks it by the call's", listOf(FIXTURE, "another.recorder"), phone.sessions().first().inferred.candidates.map { it.app })
        }
    }

    /** Away from a call its silence is said, and a call beside it changes nothing of that. */
    @Test
    fun aSilenceAwayFromACallIsSaid() {
        fun silence(vararg told: Pair<Long, () -> Unit>): SensorUse.Silence? {
            val phone = recorder()
            val calls = listOf<Pair<Long, () -> Unit>>(100_000L to { phone.mode(IN_CALL) }, 200_000L to { phone.mode(NORMAL) })
            var now = 0L
            phone.recordings(sound(17))
            for ((at, step) in (told.map { (at, _) -> at to { phone.recordings(if (told.indexOfFirst { it.first == at } % 2 == 0) silence(17) else sound(17)) } } + calls).sortedBy { it.first }) {
                phone.pass(at - now)
                now = at
                step()
            }
            phone.pass(400_000 - now)
            phone.recordings()
            phone.pass(80_000)
            phone.snapshot()
            return phone.uses.single().silence
        }
        val none = {}
        assertEquals(SensorUse.Silence.NEVER, silence())
        assertEquals("long before it", SensorUse.Silence.PARTLY, silence(50_000L to none, 60_000L to none))
        assertEquals("up to it", SensorUse.Silence.PARTLY, silence(89_000L to none, 201_000L to none))
        assertEquals("as it begins", SensorUse.Silence.NEVER, silence(90_000L to none, 201_000L to none))
        assertEquals("as it ends", SensorUse.Silence.NEVER, silence(110_000L to none, 210_000L to none))
        assertEquals("well after it", SensorUse.Silence.PARTLY, silence(110_000L to none, 211_000L to none))
    }

    /** A log begun in what may be a carrier's call: no time until the mode is normal, and its minutes count (the review's minor 2). */
    @Test
    fun aLogBegunUnderAnAppsModeHandsOverNoTimeOfIt() {
        val phone = SensorBench(mode = IN_COMMUNICATION, interactive = false)
        phone.recordings(sound(17), already = true)
        phone.pass(60_000)
        phone.recordings()
        assertEquals(InCall.MAYBE, phone.sessions().single().inCall)
        assertEquals("no call was seen to begin", 60_000L, phone.snapshot().screenOff!!.microphoneMs)
        phone.mode(NORMAL)
        phone.pass(Candidates.RECENT_MS + 1)
        phone.mode(IN_COMMUNICATION)
        phone.recordings(sound(18))
        phone.pass(60_000)
        phone.recordings()
        phone.pass(60_000)
        phone.snapshot()
        assertEquals("the first none, the messenger's after a normal mode its own", listOf(true, false), phone.uses.map { it.times == null })
    }

    /** With the screen off a reading comes once a minute: a recording waits for it, and is handed over with its app. */
    @Test
    fun aUseWaitsForItsAppToBeTold() {
        val phone = recorder()
        phone.read()
        phone.recordings(sound(17))
        phone.pass(1_000)
        phone.recordings()
        phone.pass(30_000)
        phone.snapshot()
        assertEquals("its app is not told yet", emptyList<SensorUse>(), phone.uses)
        phone.pass(40_000)
        phone.snapshot()
        assertEquals(FIXTURE, phone.uses.single().inferred.candidates.single().app)
    }

    /** A use is handed over once it is over, its apps told and no call begun near its end; over midnight, each day its own. */
    @Test
    fun aUseIsHandedOverOnceNothingMoreIsToldOfIt() {
        val phone = SensorBench(start = SensorBench.START + 13 * 3_600_000 + 3_590_000)
        phone.service(FIXTURE, microphone)
        phone.mode(IN_CALL)
        phone.recordings(silence(17))
        phone.pass(1_000)
        phone.mode(NORMAL)
        phone.pass(19_000)
        phone.recordings(sound(17))
        phone.pass(10_000)
        phone.recordings()
        phone.pass(11_000)
        phone.snapshot()
        assertEquals("a call may still begin beside its end, or a piece that follows it be over as another begins", emptyList<SensorUse>(), phone.uses)
        phone.pass(1)
        phone.snapshot()
        val days = phone.uses.single().days
        assertEquals("ten seconds before midnight, one of them the call's", listOf(9_000L to 9_000L, 20_000L to 10_000L), days.map { it.outsideMs to it.silencedMs })
        assertEquals(1L, days[1].day - days[0].day)
        assertEquals(SensorUse.Silence.PARTLY, phone.uses.single().silence)
        phone.pass(Candidates.RECENT_MS)
        phone.camera("0", inUse = true)
        phone.camera("0", inUse = false)
        phone.pass(3_000)
        phone.snapshot()
        assertEquals(1, phone.uses.size)
        phone.pass(60_000)
        phone.snapshot()
        assertNull("a camera has no silence", phone.uses.last().silence)
        assertNotNull("and one over at once has its times", phone.uses.last().times)
    }
}
