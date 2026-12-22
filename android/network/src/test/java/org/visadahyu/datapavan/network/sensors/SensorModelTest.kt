package org.visadahyu.datapavan.network.sensors

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_CALL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.IN_COMMUNICATION
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.MIC
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.NORMAL
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.VOICE_COMMUNICATION

/**
 * The real watch against a plain model, along random recordings, silences, cameras, audio modes, screens, clocks set and
 * midnights: every length is counted once, what is in use is what is open, and each use is handed over once, with its own
 * times exactly where neither edge lies in a call or near one.
 */
class SensorModelTest {
    /** A recording or camera of the model, by the time since the phone started. */
    private class Used(val start: Long, var end: Long = 0, var silenced: Boolean = false, var outsidePhonesMode: Long = 0)

    private inner class Model(seed: Int) {
        val random = Random(seed)
        val phone = SensorBench()
        val recordings = LinkedHashMap<Pair<Int, Int>, Used>()
        val cameras = LinkedHashMap<String, Used>()
        val over = mutableListOf<Used>()

        /** The calls by their careful end: from, until; and what was added up while the screen was off, and in calls. */
        val calls = mutableListOf<LongArray>()
        var heard = 0L
        var silenced = 0L
        var filmed = 0L
        var inDay = 0L

        fun pass(ms: Long) {
            if (!phone.interactive) {
                if (recordings.values.any { !it.silenced }) heard += ms else if (recordings.isNotEmpty()) silenced += ms
                if (cameras.isNotEmpty()) filmed += ms
            }
            if (phone.mode == IN_CALL) {
                if (recordings.isNotEmpty()) inDay += ms
            } else {
                (recordings.values + cameras.values).forEach { it.outsidePhonesMode += ms }
            }
            phone.pass(ms)
        }

        fun tellRecordings() = phone.recordings(
            *recordings.map { (key, used) -> SensorLog.Recording(key.first, key.second, used.silenced) }.toTypedArray(),
        )

        fun <K> flip(all: LinkedHashMap<K, Used>, key: K, silenced: Boolean = false) {
            val ended = all.remove(key)
            if (ended == null) all[key] = Used(phone.elapsed, silenced = silenced) else over += ended.also { it.end = phone.elapsed }
        }

        fun mode(mode: Int) {
            if (mode == IN_CALL && calls.lastOrNull()?.let { it[1] == Long.MAX_VALUE } != true) calls += longArrayOf(phone.elapsed, Long.MAX_VALUE)
            if (mode == NORMAL) calls.lastOrNull()?.let { if (it[1] == Long.MAX_VALUE) it[1] = phone.elapsed }
            phone.mode(mode)
        }

        fun screen(on: Boolean) {
            if (!on) {
                heard = 0
                silenced = 0
                filmed = 0
            }
            phone.screen(on)
        }

        fun step() {
            when (random.nextInt(10)) {
                0, 1, 2 -> {
                    flip(recordings, random.nextInt(1, 4) to if (random.nextBoolean()) MIC else VOICE_COMMUNICATION, random.nextBoolean())
                    tellRecordings()
                }
                3 -> {
                    recordings.values.randomOrNull(random)?.let { it.silenced = !it.silenced }
                    tellRecordings()
                }
                4 -> random.nextInt(2).toString().let { id ->
                    flip(cameras, id)
                    phone.camera(id, id in cameras)
                }
                5, 6 -> mode(listOf(NORMAL, IN_CALL, IN_COMMUNICATION).random(random))
                7 -> screen(!phone.interactive)
                8 -> phone.setClock(random.nextLong(-7_200_000, 7_200_000), found = random.nextBoolean())
            }
            pass(if (random.nextInt(8) == 0) random.nextLong(40_000_000) else random.nextLong(15_000))
        }

        fun near(edge: Long) = calls.any { edge >= it[0] - SensorLog.NEAR_CALL_MS && (it[1] == Long.MAX_VALUE || edge <= it[1] + SensorLog.NEAR_CALL_MS) }

        fun check(at: String) {
            val now = phone.snapshot()
            val open = now.sessions.filter { it.end == null }
            assertEquals(
                at, recordings.map { (key, used) -> Triple(key.first, key.second, used.silenced) }.toSet(),
                open.filter { it.kind == SensorKind.MICROPHONE }.map { Triple(it.audioSession, it.source, it.stretches.last().silenced) }.toSet(),
            )
            assertEquals(at, cameras.keys, open.mapNotNull { it.camera }.toSet())
            val up = calls.lastOrNull()?.let { it[1] == Long.MAX_VALUE } == true
            assertEquals(at, if (open.isEmpty()) emptySet() else setOf(up), open.map { it.inCall != InCall.NO }.toSet())
            now.screenOff?.takeIf { it.until == null }?.let {
                assertEquals("$at: heard", heard, it.microphoneMs + it.callMicrophoneMs)
                assertEquals("$at: silenced", silenced, it.silencedMs)
                assertEquals("$at: filmed", filmed, it.cameraMs + it.callCameraMs)
            }
            assertEquals("$at: the days' calls", inDay, phone.days.sumOf { it.microphoneMs } + now.calls!!.microphoneMs)
        }

        fun run(steps: Int, seed: Int) {
            repeat(steps) {
                step()
                check("seed $seed, step $it")
            }
            // All of it ends, and nothing more comes near.
            recordings.keys.toList().forEach { flip(recordings, it) }
            tellRecordings()
            cameras.keys.toList().forEach {
                flip(cameras, it)
                phone.camera(it, inUse = false)
            }
            pass(200_000)
            check("seed $seed, the end")
            fun edges(start: Long?, end: Long?, startIn: Boolean, endIn: Boolean, ms: Long) = listOf(start, end, startIn, endIn, ms).toString()
            val expected = over.map {
                val (first, last) = near(it.start) to near(it.end)
                val timed = !first && !last
                edges(it.start.takeIf { timed }, it.end.takeIf { timed }, first, last, if (timed) 0 else it.outsidePhonesMode)
            }
            val handed = phone.uses.map { use ->
                edges(use.times?.start?.elapsed, use.times?.end?.elapsed, use.startInCall, use.endInCall, use.days.sumOf { it.outsideMs + it.maybeMs })
            }
            assertEquals("seed $seed", expected.sorted(), handed.sorted())
        }
    }

    @Test
    fun theWatchAgreesWithThePlainModel() {
        for (seed in 0 until 400) Model(seed).run(steps = 60, seed = seed)
    }
}
