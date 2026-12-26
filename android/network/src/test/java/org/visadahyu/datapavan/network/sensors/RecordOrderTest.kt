package org.visadahyu.datapavan.network.sensors

import java.util.PriorityQueue
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.Recorded.Answer
import org.visadahyu.datapavan.record.RecordedAccess

/**
 * The rule that names a use's app (ADR 0060, decision 4), on a second made-up phone, by the review of BH3's build and apart from [RecordPhone]: it does each
 * step in the order in which Android does it, and lets happen between them what a phone's day has. `startInput` begins the app's operation, then takes the
 * sound from the others and says so, and only then has the new recording in the list; `stopInput` gives the sound back, ends the operation, and takes the
 * recording out of the list last [code: `AudioPolicyInterfaceImpl.cpp`, android14-release; lab: 4 to 12 ms between the two words, in every kept run]. An app is
 * removed with its record while its recording runs; the log begins in the middle of a use; a reading fails, or comes seconds late; the clock is set; and the
 * record has the end of a use only after the log was told of it, as late as BH3's spike found an ended access whole (227 ms); or the log's own thread is
 * behind, but by less than the second that the rule waits, so that each of its times is.
 */
class RecordOrderTest {
    private enum class Day { SYSTEM, REMOVED, RESTART, LATE, FAILS, CLOCK_BACK, CLOCK, STATE, NOTED, BEHIND, BUSY, CAMERA }

    private class Use(val app: String, val kind: SensorKind, val from: Long) {
        var until = Long.MAX_VALUE
        var silent = false
        var listed = false

        /** When Android's word that it runs is sent: that it does not run any more comes after it, however short it was. */
        var said = 0L
    }

    private class Seen(val use: Use, val naming: Naming, val open: Long) {
        var end: Long? = null
        var early: Recorded? = null
    }

    private class Phone(private val sdk: Int, private val random: Random, private val days: Set<Day>) {
        private class Event(val at: Long, val order: Int, val what: () -> Unit)
        private class Runs(var wall: Long, var elapsed: Long, var count: Int, var state: Int, var changed: Boolean)

        private val events = PriorityQueue<Event>(compareBy({ it.at }, { it.order }))
        private var order = 0
        private var now = 0L
        private var offset = 1_797_000_000_000L

        val made = ArrayList<Use>()
        val seen = ArrayList<Seen>()
        private val live = LinkedHashMap<Use, Seen>()
        private val silent = HashMap<Use, Boolean>()

        /** Recordings that are out of Android's list; apps that are no more on the phone; and what apps said of themselves. */
        private val out = HashSet<Use>()
        val gone = HashSet<String>()
        val words = ArrayList<Pair<String, Long>>()
        private val namings = Namings(sdk, user = 0)

        private val over = HashMap<Triple<SensorKind, String, Int>, RecordedAccess>()
        private val runs = HashMap<Pair<SensorKind, String>, Runs>()
        private val states = HashMap<String, Int>()
        private var front = ""

        /** Android's words that are under way to the log, and when its thread is free. */
        private var told = 0L

        /** When the log began. */
        private var began = 0L

        val time: Long get() = now

        fun at(at: Long, what: () -> Unit) {
            events += Event(at, order++, what)
        }

        fun run() {
            while (true) {
                val next = events.poll() ?: return
                now = maxOf(now, next.at)
                next.what()
            }
        }

        // The record.
        private fun uid(app: String) = if (app == SYSTEM) 1_000 else 10_000 + app[0].code
        private fun state(app: String) = states[app] ?: 200
        private fun starts(kind: SensorKind, app: String) {
            if (app == SYSTEM && (sdk >= 30 || kind == SensorKind.CAMERA)) return
            runs[kind to app]?.let { it.count++; return }
            runs[kind to app] = Runs(now + offset, now, 1, state(app), false)
        }

        /** An operation ends as the use does, or a moment later. */
        private fun ended(kind: SensorKind, app: String) = if (Day.BEHIND in days) at(now + random.nextInt(227)) { stops(kind, app) } else stops(kind, app)

        private fun stops(kind: SensorKind, app: String) {
            val one = runs[kind to app] ?: return
            if (--one.count > 0) return
            runs.remove(kind to app)
            put(kind, app, one)
        }

        private fun put(kind: SensorKind, app: String, one: Runs) {
            val length = (now - one.elapsed).takeUnless { sdk < 30 && (one.changed || it == 0L) }
            val (began, ended) = if (sdk >= 30) one.wall to one.wall + (length ?: 0) else now + offset - (length ?: 0) to now + offset
            over[Triple(kind, app, one.state)] = RecordedAccess(app, uid(app), one.state, 1, began, ended, length, runs = false)
        }

        fun changes(app: String, to: Int) {
            if (state(app) == to) return
            states[app] = to
            for ((of, one) in runs.toList()) if (of.second == app) {
                put(of.first, app, one)
                runs[of] = Runs(now + offset, now, one.count, to, true)
            }
        }

        fun says(app: String) {
            words += app to now
            over[Triple(SensorKind.MICROPHONE, app, state(app))] = RecordedAccess(app, uid(app), state(app), 1, now + offset, now + offset, null, runs = false, noted = true)
        }

        private fun read(kind: SensorKind): Reading {
            val all = over.filterKeys { it.first == kind }.mapKeys { it.key.second to it.key.third }.toMutableMap()
            for ((of, one) in runs) if (of.first == kind) {
                all[of.second to one.state] = RecordedAccess(of.second, uid(of.second), one.state, 1, one.wall, maxOf(now + offset, one.wall), now - one.elapsed, runs = true)
            }
            return Reading(all.values.toList(), now + offset, now)
        }

        // Android's own steps.
        private fun recording() = made.filter { it.kind == SensorKind.MICROPHONE && it.from <= now && it.until == Long.MAX_VALUE }
        private fun silences(): Boolean {
            val all = recording()
            val has = (all.filter { it.app == front }.ifEmpty { all }).maxByOrNull { it.from }?.app
            var any = false
            for (one in all) {
                val silent = one.app != has
                if (silent == one.silent) continue
                one.silent = silent
                any = true
                if (sdk < 30) one.listed = true
                if (sdk >= 31) if (silent) stops(one.kind, one.app) else starts(one.kind, one.app)
            }
            return any
        }

        fun begins(app: String): Use {
            val use = Use(app, SensorKind.MICROPHONE, now)
            starts(use.kind, app)
            val first = recording().isEmpty()
            made += use
            if (silences()) list()
            use.said = now + 3 + random.nextInt(if (random.nextInt(10) == 0) 200 else 10)
            at(use.said) {
                if (sdk >= 30 || first) use.listed = true
                list()
            }
            return use
        }

        fun ends(use: Use) {
            if (use.until < Long.MAX_VALUE) return
            use.until = now
            if (silences()) list()
            if (!use.silent || sdk < 31) ended(use.kind, use.app)
            at(maxOf(now, use.said) + 1 + random.nextInt(8)) {
                out += use
                list()
            }
        }

        private fun list() {
            val listed = made.filter { it.kind == SensorKind.MICROPHONE && it.listed && it !in out }.associateWith { it.silent }
            word { heard(listed) }
        }

        fun toFront(app: String) {
            front = app
            if (silences()) list()
        }

        fun camera(app: String, length: Long, stream: LongRange?) {
            val use = Use(app, SensorKind.CAMERA, now).also { made += it }
            var streams = false
            fun stream(on: Boolean) {
                if (on == streams || on && use.until < Long.MAX_VALUE) return
                streams = on
                if (on) starts(use.kind, app) else ended(use.kind, app)
            }
            if (sdk < 31) stream(true) else if (stream != null) {
                at(now + stream.first) { stream(true) }
                at(now + stream.last) { stream(false) }
            }
            word { opens(use) }
            at(now + length) {
                stream(false)
                use.until = now
                word { closes(use) }
            }
        }

        /** [app] is removed from the phone: its recordings end, and its record goes. */
        fun removed(app: String) {
            for (use in recording().filter { it.app == app }) ends(use)
            over.keys.removeAll { it.second == app }
            runs.keys.removeAll { it.second == app }
            gone += app
        }

        fun clock(by: Long) {
            offset += by
        }

        // The log, on its own thread; and its readings, on another.
        private fun word(what: () -> Unit) {
            told = maxOf(told, now + 1 + random.nextInt(3) + if (Day.BUSY in days && random.nextInt(100) < 15) 50L + random.nextInt(700) else 0)
            // What was under way to a log that is no more reaches none.
            val to = began
            at(told) { if (to == began) what() }
        }

        private fun moment() = Moment(now + offset, now, interactive = true, locked = false, mode = 0)
        private fun log(what: () -> Unit = {}) {
            namings.settle(moment())
            for (one in seen) if (one.early == null && !one.naming.told) one.early = one.naming.now
            what()
            for (ask in namings.asks()) {
                val late = if (Day.LATE in days && random.nextInt(3) == 0) 200L + random.nextInt(20_000) else 1L + random.nextInt(4)
                val fails = Day.FAILS in days && random.nextInt(3) == 0
                at(now + late) {
                    val read = if (fails) RecordRead.Failed else read(ask.kind)
                    log { namings.answered(ask, read, now) }
                }
            }
            namings.next()?.let { at(maxOf(it, now) + 1) { log() } }
        }

        private fun opens(use: Use) = log {
            val one = Seen(use, namings.began(use.kind, if (use.kind == SensorKind.MICROPHONE) 1 else null, seen.size + 1L, moment(), use.kind == SensorKind.MICROPHONE && silent[use] == true, began), now)
            seen += one
            live[use] = one
        }

        private fun closes(use: Use) = log {
            val one = live.remove(use) ?: return@log
            one.end = now
            namings.ended(one.naming, now)
        }

        private fun heard(listed: Map<Use, Boolean>) {
            for (use in live.keys.filter { it.kind == SensorKind.MICROPHONE && it !in listed }) closes(use)
            for ((use, silenced) in listed) {
                val before = silent.put(use, silenced)
                if (use !in live) opens(use) else if (before != silenced) log { namings.silence(live.getValue(use).naming, now, silenced) }
            }
        }

        /** The log begins anew: Datapavan was stopped, and starts while all this goes on. */
        fun restarts() {
            namings.clear()
            began = now
            seen.removeAll { !it.naming.told }
            live.clear()
            silent.clear()
            told = now
            for (use in made.filter { it.kind == SensorKind.CAMERA && it.until == Long.MAX_VALUE }) opens(use)
            heard(made.filter { it.kind == SensorKind.MICROPHONE && it.listed && it !in out }.associateWith { it.silent })
        }
    }

    private class Count {
        var uses = 0
        var named = 0

        /** Another app's name, and any other word of an app that did not use it then. */
        var names = 0
        val faults = ArrayList<String>()
        override fun toString() = "$uses uses, $named named, $names false names, ${faults.size} false\n  " + faults.take(3).joinToString("\n  ")
    }

    private fun script(phone: Phone, random: Random, days: Set<Day>) {
        val apps = listOf("A", "B", "C").take(2 + random.nextInt(2)) + if (Day.SYSTEM in days) listOf(SYSTEM) else emptyList()
        fun soon() = listOf(0L, 15_000L, 30_000L)[random.nextInt(3)] + if (random.nextInt(3) > 0) random.nextInt(1_500) else random.nextInt(9_000)
        val start = 4_000_000L
        if (Day.CLOCK_BACK in days) {
            val back = 40_000L + random.nextInt(40_000)
            // What each did then bears the times of what is to come.
            for (app in apps) if (random.nextInt(2) == 0) phone.at(start - back + soon()) {
                if (Day.CAMERA in days) return@at phone.camera(app, 3_000L + random.nextInt(9_000), 50L..60_000L)
                val use = phone.begins(app)
                phone.at(minOf(phone.time + 100 + random.nextInt(9_000), start - 6_000)) { phone.ends(use) }
            }
            phone.at(start - 1_000 - random.nextInt(4_000)) { phone.clock(-back) }
        }
        repeat(1 + random.nextInt(5)) {
            val app = apps[random.nextInt(apps.size)]
            val length = if (random.nextInt(3) == 0) 60L + random.nextInt(1_500) else 1_500L + random.nextInt(40_000)
            val at = start + soon()
            if (Day.CAMERA in days) {
                val from = 48L + random.nextInt(630)
                val stream = if (random.nextInt(4) == 0) null else from..from + if (random.nextBoolean()) length else random.nextInt(8_000).toLong()
                phone.at(at) { phone.camera(app, length, stream) }
            } else {
                phone.at(at) { phone.begins(app).also { use -> phone.at(at + length) { phone.ends(use) } } }
            }
        }
        val any = { start + random.nextInt(50_000) }
        for (app in apps) {
            if (random.nextBoolean()) phone.at(any()) { phone.toFront(app) }
            if (Day.STATE in days) repeat(2) { phone.at(any()) { phone.changes(app, listOf(200, 400, 700)[random.nextInt(3)]) } }
            if (Day.NOTED in days && app != SYSTEM) phone.at(any()) { phone.says(app) }
        }
        if (Day.REMOVED in days) phone.at(any()) { phone.removed("A") }
        if (Day.RESTART in days) phone.at(any()) { phone.restarts() }
        if (Day.CLOCK in days) repeat(2) { phone.at(any()) { phone.clock((if (random.nextBoolean()) 1 else -1) * listOf(700L, 5_000L, 3_600_000L)[random.nextInt(3)]) } }
        phone.at(start + 300_000) { }
    }

    private fun count(sdk: Int, days: Set<Day>, phones: Int): Count {
        val count = Count()
        for (seed in 0 until phones) {
            val random = Random(1_000_003L * seed + sdk)
            val phone = Phone(sdk, random, days)
            script(phone, random, days)
            phone.run()
            for (one in phone.seen.filter { it.open > 3_990_000 }) {
                val told = checkNotNull(one.naming.now)
                count.uses++
                if (told.answer == Answer.ONE) count.named++
                val until = checkNotNull(one.end)
                // An app's own word that it used the sensor is in the record as any other.
                val used = (phone.made.map { Triple(it.app, it.kind, it.from..it.until) } + phone.words.map { (app, at) -> Triple(app, SensorKind.MICROPHONE, at..at) })
                    .filter { (_, kind, time) -> kind == one.use.kind && time.first <= until + ABOUT_MS && time.last >= one.open - ABOUT_MS }.map { it.first }.toSet()
                val name = told.answer != Answer.ONE && told.answer != Answer.PART || told.apps == listOf(one.use.app)
                // On Android 10 nor where another recorded that is on no card; one that is no more on the phone nobody can tell of.
                val alone = sdk >= 30 || one.use.kind == SensorKind.CAMERA || told.answer != Answer.ONE || phone.made.none {
                    it.app != one.use.app && it.app != SYSTEM && it.app !in phone.gone && phone.seen.none { seen -> seen.use === it } && it.from < until - 20 && it.until > one.open + 20
                }
                val early = one.early?.answer != Answer.ONE || one.early!!.apps == listOf(one.use.app)
                if (name && early && alone && used.containsAll(told.apps)) continue
                if (!name || !early) count.names++
                count.faults += "phone $seed: ${told.answer} ${told.apps}, early ${one.early}, of " + phone.seen.joinToString { "${it.use.app} ${it.open}..${it.end}" + if (it === one) " <" else "" } +
                    " in " + phone.made.joinToString { "${it.app} ${it.from}..${it.until}" }
            }
        }
        return count
    }

    /** Nothing false is told of an app: neither a name nor that it used the sensor at about that time. */
    @Test
    fun nothingFalseIsToldOfAnApp() {
        val microphone = listOf(emptySet(), setOf(Day.SYSTEM)).flatMap { with ->
            listOf(emptySet(), setOf(Day.STATE), setOf(Day.REMOVED), setOf(Day.RESTART), setOf(Day.LATE), setOf(Day.FAILS), setOf(Day.CLOCK_BACK), setOf(Day.CLOCK), setOf(Day.NOTED), setOf(Day.CLOCK_BACK, Day.FAILS), setOf(Day.REMOVED, Day.FAILS), setOf(Day.BEHIND), setOf(Day.BEHIND, Day.RESTART), setOf(Day.BUSY), setOf(Day.BUSY, Day.LATE), Day.entries.toSet() - Day.CAMERA).map { it + with }
        }.distinct()
        val faults = ArrayList<String>()
        for (sdk in listOf(29, 30, 34)) for (days in microphone + microphone.map { it + Day.CAMERA }) {
            val got = count(sdk, days, System.getenv("BH3_TABLE")?.toInt() ?: 2_500)
            println("order $sdk $days: $got")
            if (got.faults.isNotEmpty()) faults += "$sdk $days: $got"
            if (days.size < 3) assertTrue("$sdk $days names some: $got", got.named > got.uses / 20)
        }
        assertEquals(faults.joinToString("\n"), 0, faults.size)
    }

    /** What is told, by whose use it was, of all that opened from [from] on, over [steps] with each of many delays. */
    private fun told(sdk: Int, days: Set<Day>, from: Long, steps: Phone.(delay: Long) -> Unit): List<Pair<String, Recorded>> = (0..60L).flatMap { delay ->
        val phone = Phone(sdk, Random(delay), days)
        phone.steps(5 * delay)
        phone.at(400_000) { }
        phone.run()
        phone.seen.filter { it.open >= from }.map { it.use.app to checkNotNull(it.naming.now) }
    }

    /**
     * An app's short use that ends just as the log begins, or is cleared, and that the record still has as running: beside something of Android's own that goes
     * on, whose list and record hold nothing else, it is no name.
     */
    @Test
    fun whatEndedAsTheLogBeganNamesNothing() {
        for (sdk in listOf(30, 34)) for (camera in listOf(false, true)) {
            val all = told(sdk, setOf(Day.BEHIND), 100_600) { delay ->
                at(90_000) { if (camera) camera(SYSTEM, 60_000, null) else begins(SYSTEM).also { use -> at(150_000) { ends(use) } } }
                at(100_000) { if (camera) camera("A", 600, 20L..60_000L) else begins("A").also { use -> at(100_600) { ends(use) } } }
                at(100_612 + delay / 2) { restarts() }
            }
            assertEquals(61, all.count { it.first == SYSTEM })
            assertEquals("$sdk, a camera: $camera", emptySet<Any>(), all.filter { "A" in it.second.apps }.toSet())
        }
    }

    /** Android 10: an app removed while it records, beside another that the list never had; its opening read in time, late or not at all. */
    @Test
    fun anAppRemovedInItsUseLeavesNoOtherAlone() {
        for (day in listOf(null, Day.LATE, Day.FAILS)) {
            val all = told(29, setOfNotNull(day), 100_000) { delay ->
                at(100_000) { begins("A") }
                at(101_000) { begins("B").also { use -> at(110_000) { ends(use) } } }
                at(102_000 + delay) { removed("A") }
            }.filter { it.first == "A" }
            assertEquals(61, all.size)
            assertEquals("$day", setOf(Recorded.UNSETTLED), all.map { it.second }.toSet())
        }
    }

    /** An app's use that was over just before another recording, and that the record still has as going on until after that one's end. */
    @Test
    fun aUseThatTheRecordEndsLateIsNotTheNext() {
        for (sdk in listOf(30, 34)) for (day in listOf(Day.FAILS, null)) {
            val all = told(sdk, setOfNotNull(Day.BEHIND, day), 100_405) { delay ->
                at(100_000) { begins("A").also { use -> at(100_400) { ends(use) } } }
                at(100_410) { begins(SYSTEM).also { use -> at(100_420 + delay) { ends(use) } } }
            }.filter { it.first == SYSTEM }
            assertEquals(61, all.size)
            assertEquals("$sdk, $day", emptySet<Any>(), all.filter { it.second.answer == Answer.ONE }.toSet())
        }
    }

    /** A clock set back while an app records: from Android 11 on the end of that use is told by the clock as it was, which comes again some seconds after it. */
    @Test
    fun aUseThatTheClockWasSetBackInIsNoneOfLater() {
        for (sdk in listOf(30, 34)) {
            val all = told(sdk, emptySet(), 104_000) { delay ->
                at(80_000) { begins("A").also { use -> at(100_000) { ends(use) } } }
                at(90_000) { clock(-5_000) }
                // The log hears of the clock by the next word of anything, long before that use is over.
                at(91_000) { camera("C", 300, null) }
                at(104_900 + 2 * delay) { begins("B").also { use -> at(105_200 + 2 * delay) { ends(use) } } }
            }
            assertEquals("$sdk", listOf("B"), all.map { it.first }.distinct())
            assertEquals("$sdk", emptySet<Any>(), all.filter { "A" in it.second.apps }.toSet())
        }
    }

    /**
     * From Android 12 on an app that begins in silence has a moment's access all the same, and its recording had no sound by the list. Beside a recording of
     * Android's own that keeps the sound, and whose opening was read late or not at all, it is not that one's app.
     */
    @Test
    fun aTryThatAndroidSilencedNamesNoOther() {
        // It begins just after the other, in its middle, just before its end; and as the opening of a long one is read late.
        for (day in listOf(null, Day.LATE, Day.FAILS)) for ((length, at) in listOf(600L to 0L, 1_300L to 350L, 1_300L to 1_100L, 5_500L to 5_000L)) {
            for (short in listOf(false, true)) told(34, setOfNotNull(day), 100_000) { delay ->
                at(99_000) { toFront(SYSTEM) }
                at(100_000) { begins(SYSTEM).also { use -> at(100_000 + length) { ends(use) } } }
                // It is over before the other, having had no sound at all; or after it, whose sound it then has.
                at(100_000 + at + delay) { begins("B").also { use -> at(if (short) maxOf(time + 1, 99_999 + length) else 101_000 + length) { ends(use) } } }
            }.let { all ->
                val system = all.filter { it.first == SYSTEM }.map { it.second }
                assertEquals(61, system.size)
                assertEquals("$day, $length, $short", emptyList<Recorded>(), system.filter { it.answer == Answer.ONE || it.answer == Answer.PART })
            }
        }
    }

    private companion object {
        /** A part of Android's own, whose use of the microphone its record lacks from Android 11 on, and whose camera on every version. */
        const val SYSTEM = "SYS"

        /** "At about that time". */
        const val ABOUT_MS = 1_500L
    }
}
