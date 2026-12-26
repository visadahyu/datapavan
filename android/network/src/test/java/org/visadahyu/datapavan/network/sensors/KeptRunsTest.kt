package org.visadahyu.datapavan.network.sensors

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.Recorded.Answer
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.FIXTURE
import org.visadahyu.datapavan.network.sensors.SensorBench.Companion.SECOND

/**
 * The emulators' runs of `lab/sensor-log/run.sh --record`, played again through the product's whole log: Android's own events as each version told them, and
 * the fixtures' own lines of who used what, kept by `check_record.py --keep`. A run keeps no copy of Android's record, so [RecordStore] makes it from those
 * lines, by what BH3's spike read of it on each version; and since nobody knows how late each reading came, each run is played with several. What is asked is
 * what check_record.py asks of a run, by the recording's own number and not only by its times.
 */
class KeptRunsTest {
    /** One use as its fixture told it; [key], the recording's number or the camera's; from 12 on a camera is in the record from [streams] until [idle]. */
    private class Made(val case: String, val app: String, val user: Int, val kind: SensorKind, val key: String, val from: Long, val until: Long, val streams: Long?, val idle: Long?) {
        /** Whether Android listed it, and whether it had sound in any moment by Android's list. */
        var listed = false
        var sounded = false
        val name: String get() = "$case, ${app.substringAfterLast('.')}'s $kind $key"
    }

    private class Run(file: File) {
        val lines = file.readLines().map { it.split(' ') }
        val name = file.nameWithoutExtension
        val sdk = lines.first()[5].toInt()
        val from = lines.first()[7].toLong()
        val made = lines.mapNotNull {
            when (it[0]) {
                "mic" -> Made(it[1], it[2], it[3].toInt(), SensorKind.MICROPHONE, it[4], it[5].toLong(), it[6].toLong(), null, null)
                "cam" -> Made(it[1], it[2], it[3].toInt(), SensorKind.CAMERA, it[4], it[5].toLong(), it[6].toLong(), it[7].toLongOrNull(), it[8].toLongOrNull())
                else -> null
            }
        }
    }

    /** A use the log holds, the recordings it is made of, and the other apps that used the sensor in its time. */
    private class Told(val use: SeenUse, val own: List<Made>, val others: List<Made>, val word: String)
    private class Played(val told: List<Told>, val later: List<SeenUse>)

    private fun word(use: SeenUse) = (use.recorded?.let { "${it.answer} ${it.apps.joinToString(" ") { app -> app.substringAfterLast('.') }}".trim() } ?: "-") + if (use.recordWaits) ", waits" else ""

    /** [run] through the log, each reading of the record made [late] ms after it was asked. */
    private fun play(run: Run, late: Long): Played {
        val phone = SensorBench(toldEveryMode = run.sdk >= Naming.SOUND_ONLY, start = run.from - 1_000, sdk = run.sdk)
        val zero = phone.elapsed + 1_000
        phone.namedNow = phone.namedNow.copy(record = true)
        phone.behind = late
        val clock = { at: Long -> phone.wall + (at - phone.elapsed) }
        fun key(app: String, user: Int) = "$app@$user"
        val stores = SensorKind.entries.associateWith { RecordStore(run.sdk, clock, { it.substringBefore('@') }) { key -> key.substringAfter('@').toInt() * Naming.PER_USER + if (SECOND in key) 10_146 else 10_145 } }
        phone.recorded = { stores.getValue(it).read(phone.elapsed) }

        // What the phone does and what Android says of it, in the order of its times. What the fixture's own thread notes a moment after Android's list has it is
        // put just before that: an operation begins before the list says so, and is over before it is out of it.
        val events = ArrayList<Pair<Long, () -> Unit>>()
        fun at(time: Long, what: () -> Unit) { events += time to what }
        val lists = run.lines.filter { it[0] == "list" }.map { it[1].toLong() to if (it[2] == "-") emptyList() else it[2].split(',').map { one -> one.split(':') } }
        fun microphone(one: Made) {
            val store = stores.getValue(SensorKind.MICROPHONE)
            val app = key(one.app, one.user)
            val seen = lists.filter { (time, listed) -> time in one.from - 200..one.until + 200 && listed.any { it[0] == one.key } }
            one.listed = seen.isNotEmpty()
            val gone = lists.firstOrNull { (time, listed) -> time > (seen.lastOrNull()?.first ?: Long.MAX_VALUE) && listed.none { it[0] == one.key } }?.first
            val from = minOf(one.from, (seen.firstOrNull()?.first ?: Long.MAX_VALUE) - 1)
            val until = minOf(one.until, (gone ?: Long.MAX_VALUE) - 1)
            // By the list, when Android gives it sound: from 12 on it is in the record only then.
            var sounds = false
            fun sound(on: Boolean, time: Long) {
                if (on != sounds) at(time) { if (on) store.start(app, "audio", phone.elapsed) else store.finish(app, "audio", phone.elapsed) }
                sounds = on
            }
            val steps = seen.map { (time, listed) -> time to (listed.first { it[0] == one.key }[2] == "false") }
            one.sounded = !one.listed || steps.any { it.second }
            if (run.sdk < Naming.SOUND_ONLY) sound(true, from) else for ((i, step) in steps.withIndex()) sound(step.second, if (i == 0) from else step.first - 1)
            sound(false, until)
        }
        fun camera(one: Made) {
            val store = stores.getValue(SensorKind.CAMERA)
            val app = key(one.app, one.user)
            one.listed = true
            one.sounded = true
            val (from, until) = if (run.sdk < Naming.SOUND_ONLY) one.from to one.until - 1 else (one.streams ?: return) to minOf(one.idle ?: one.until, one.until - 1)
            val client = if (run.sdk < Naming.SOUND_ONLY) "camera${one.key}" else "camera"
            at(from) { store.start(app, client, phone.elapsed) }
            at(until) { store.finish(app, client, phone.elapsed) }
        }
        for (one in run.made) if (one.kind == SensorKind.MICROPHONE) microphone(one) else camera(one)
        for ((time, listed) in lists) at(time) { phone.recordings(*listed.map { SensorLog.Recording(it[0].toInt(), if (it[1] == "MIC") 1 else 6, it[2] == "true") }.toTypedArray()) }
        for (line in run.lines.drop(1)) when (line[0]) {
            "camera" -> at(line[1].toLong()) { phone.camera(line[2], inUse = line[3] == "used") }
            "mode" -> at(line[1].toLong()) { phone.mode(listOf("NORMAL", "RINGTONE", "IN_CALL", "IN_COMMUNICATION", "CALL_SCREENING").indexOf(line[2])) }
            "call" -> if (run.sdk < Naming.SOUND_ONLY) at(line[1].toLong()) { phone.calls(line[2] == "up") }
            // An app that reports a use of the microphone of its own, beside what it records.
            "says" -> stores.getValue(SensorKind.MICROPHONE).let { store ->
                at(line[4].toLong()) { store.start(key(line[2], line[3].toInt()), "own", phone.elapsed) }
                at(line[5].toLong()) { store.finish(key(line[2], line[3].toInt()), "own", phone.elapsed) }
            }
        }
        for ((time, what) in events.sortedBy { it.first }) {
            phone.pass((zero + time - phone.elapsed).coerceAtLeast(0))
            what()
        }
        phone.pass(20_000)
        val (now, sessions) = phone.snapshot().let { it.now.uses to it.sessions }
        val told = now.map { use ->
            val (start, end) = checkNotNull(use.start).elapsed to checkNotNull(use.end).elapsed
            val within = sessions.filter { it.kind == use.kind && it.camera == use.camera && it.start.elapsed >= start && checkNotNull(it.end).elapsed <= end }
            // Two that overlap are each of one piece here, but for those that Android 10 lists one after another.
            val mine = within.filter { use.pieces == 1 && (it.start.elapsed == start || it.end?.elapsed == end) }.ifEmpty { within }
            val own = mine.mapNotNull { one -> run.made.filter { it.kind == use.kind && it.key == (one.audioSession?.toString() ?: one.camera) && zero + it.from <= one.end!!.elapsed && zero + it.until >= one.start.elapsed }
                .minByOrNull { kotlin.math.abs(zero + it.from - one.start.elapsed) } }.distinct()
            val others = run.made.filter { it.kind == use.kind && it !in own && zero + it.from < end && zero + it.until > start && it.app to it.user !in own.map { one -> one.app to one.user } }
            Told(use, own, others, "${run.name}, $late ms late, ${own.joinToString { it.name }}: ${word(use)}")
        }
        phone.pass(70 * 60_000L)
        return Played(told, phone.now().uses)
    }

    private val runs = checkNotNull(javaClass.getResource("/record-runs")).let { File(it.toURI()) }.listFiles().orEmpty().sorted().map(::Run)

    /** Android's reading takes up to 2 ms by itself, 195 at the most where the phone was busy [lab: BH3's spike]. */
    private val lates = listOf(1L, 5L, 15L, 40L, 200L)

    /** What one app alone did: named, whatever the version and however late the reading; a recorder in pieces too, whose next piece stands in the place of the last. */
    private val alone = setOf(
        "act-mic", "act-camera", "act-mic-camera", "act-mic-screenoff", "fgs-mic-on", "fgs-camera-on", "fgs-mic-off", "rec-short", "rec-pieces", "two-cam-mic", "gsm-span", "gsm-pieces",
    )

    @Test
    fun everyKeptRunIsToldRightly() {
        assertEquals(listOf(29, 29, 30, 31, 33, 34, 35, 36), runs.map { it.sdk }.sorted())
        val faults = ArrayList<String>()
        for (run in runs) for (late in lates) {
            val played = play(run, late)
            var named = 0
            for (one in played.told) {
                val said = one.use.recorded
                fun expect(what: String, right: Boolean) { if (!right) faults += "$what: ${one.word}" }
                assertTrue("${one.word}: whose it was", one.own.isNotEmpty())
                expect("told", said != null && !one.use.recordWaits)
                if (said == null) continue
                val apps = one.own.map { it.app }.toSet()
                if (said.answer == Answer.ONE) named++
                if (one.own.any { it.case in alone }) expect("2, one app's use is told as that app's", said == Recorded(Answer.ONE, apps.toList()))
                if (said.answer == Answer.ONE) {
                    expect("3, another app's alone", apps == said.apps.toSet())
                    expect("3, one app's alone, while Android left another's recording out of its list", one.others.all { it.listed })
                }
                if (said.answer == Answer.PART) expect("3, another app's for a part", apps.containsAll(said.apps) && one.others.all { it.listed })
                if (said.answer == Answer.BESIDE) expect("3, beside an app that did not use it", (apps + one.others.map { it.app }).containsAll(said.apps))
                if (run.sdk >= Naming.SOUND_ONLY && one.own.none { it.sounded }) expect("4, a recording that Android gave silence throughout has no app", said.apps.isEmpty())
                if (one.own.any { it.user != 0 } || one.others.any { it.user != 0 }) expect("6, the other user's app", SECOND !in said.apps && (one.own.none { it.user != 0 } || said.apps.isEmpty()))
            }
            assertTrue("${run.name}, $late: $named of ${played.told.size} named", named >= 14)
            if (System.getenv("BH3_TABLE") != null) for (one in played.told) println("kept ${run.sdk} ${run.name} $late | ${one.own.first().case} | ${one.own.joinToString("+") { it.app.substringAfterLast('.') + it.key }} | ${word(one.use)} | later ${played.later.firstOrNull { it.start?.elapsed == one.use.start?.elapsed && it.end?.elapsed == one.use.end?.elapsed && it.kind == one.use.kind }?.let(::word)}")
            var kept = 0
            for (after in played.later.filter { it.start != null && it.end != null }) {
                val before = played.told.single { it.use.kind == after.kind && it.use.camera == after.camera && it.use.start!!.elapsed == after.start!!.elapsed && it.use.end!!.elapsed == after.end!!.elapsed }
                kept++
                if (after.recorded != before.use.recorded && after.recorded != Recorded.UNSETTLED) faults += "7, an hour later ${word(after)}: ${before.word}"
                // A phone call in it takes no name from a recorder: it is one app's before the call's hour is over, and after it.
                if (before.own.any { it.case in alone } && after.recorded != before.use.recorded) faults += "7, an hour later without its name, ${word(after)}: ${before.word}"
            }
            assertTrue("${run.name}: uses with their times an hour later", kept > 15)
        }
        assertEquals(faults.joinToString("\n", "${faults.size} faults:\n"), 0, faults.size)
    }

    /** That the runs hold what the rule is asked: on Android 10 recordings that the list left out, on every other version none. */
    @Test
    fun android10LeavesRecordingsOutOfItsList() {
        for (run in runs) {
            play(run, 1)
            val left = run.made.filter { it.kind == SensorKind.MICROPHONE && !it.listed }.map { it.name }
            if (run.sdk == 29) assertEquals("${run.name}: $left", 5, left.size) else assertEquals("${run.name}: $left", 0, left.size)
        }
        assertTrue(runs.any { run -> run.made.any { it.app == FIXTURE } && run.made.any { it.app == SECOND } })
    }
}
