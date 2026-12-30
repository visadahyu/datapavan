package org.visadahyu.datapavan.network.log

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.core.content.edit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random
import org.visadahyu.datapavan.network.activity.DayMarks
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.CallDay
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.SensorHistory
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorUse
import org.visadahyu.datapavan.network.sensors.UseDay

/**
 * Debug builds only (scripts/verify-log.sh): a model-based test of the connection log, run inside the network part
 * on the phone, with Android's own SQLite and the phone's own Keystore.
 *
 * From a seed it draws a sequence of what can happen to the log: writes, reads, the clock moving on,
 * back and past midnight, a change of time zone, the process starting again, the phone locked and
 * unlocked, a change of retention, the wipe, ADR 0047's switch turned on and off and its full wipe (W9, part 1),
 * Android's expiry job, a database that is full, a batch that
 * fails once after its key rows, and a Keystore that fails. The sensor log's own queue for the history
 * ([org.visadahyu.datapavan.network.sensors.SensorHistory]) stands beside the log all the while, with uses of made-up recordings
 * and cameras, days that end and a tunnel that stops (ADR 0060, decision 3). It applies each to a log of its own (its own file, preferences and Keystore key,
 * never the user's) and checks the log against a small model of what it must give back and what it must
 * not:
 *
 * - nothing past retention or wiped is ever read again, even after the clock is set back;
 * - after any moment the network part runs expiry, the file holds no day past retention, and with retention 0 there
 *   is no file and no key;
 * - an earlier day does not open on a locked phone;
 * - every record written while nothing failed is read back whole on an unlocked phone, so a failure
 *   cannot leave the log broken once it has passed; a record written while something failed is read back
 *   whole or not at all, and if not at all, the log counted a failure;
 * - nothing is counted as a failure while nothing fails, and nothing the log does ends the process;
 * - the sensor log's records are held to all of this too, and neither kind is ever read as the other: a use with its times is
 *   in the file from the next write, cut at each midnight; a day's record, with all else of it, only where the log ran for six
 *   hours of the day, never with a retention of a day, of one length, and from the end of a tunnel or the first write a
 *   quarter of an hour after that day's end, once the usage events of that time were read, the day's record first and the
 *   others by their bytes; and what waited at a wipe, at a restart or before a retention was chosen, never;
 * - the log's own rows of its days ([org.visadahyu.datapavan.network.activity.DayMarks], ADR 0061 decision 4) are held to it too, and
 *   are in the file only where it keeps its days for 30; and what a day adds up to is at every moment what its records and rows add up
 *   to, records that came late among them, by whichever of two lists it is asked: from a row of its own, one for a day, once the day is
 *   over and was looked at, with no record counted again; and whoever holds what was read of the days is told that it goes, at every
 *   wipe and every choice of a retention, before the log says that it is done;
 * - the sums of all days read at once ([ConnectionLog.keptSums]) are those of each day by itself, whatever became of the keys that are kept
 *   for it: swapped, spoilt, gone, half written on a full disk. A second reading costs one use of the Keystore's key, on a locked phone there is
 *   none, and what is kept goes with its day.
 */
object LogModel {
    private val state = AtomicReference("log-model idle")
    private var running = false

    /** Starts a run in the background and says so; [result] says how it ended. */
    fun start(context: Context, seed: Long, steps: Int): String {
        synchronized(this) {
            if (running) return "log-model busy"
            running = true
        }
        state.set("log-model running seed $seed step 0/$steps")
        thread(name = "network-log-model") {
            val outcome = try {
                Run(context.applicationContext, seed, steps, state).go()
            } catch (e: Exception) {
                "log-model failed seed $seed: the run itself failed: ${e.javaClass.name}: ${e.message}"
            }
            state.set(outcome)
            synchronized(this) { running = false }
        }
        return "log-model started seed $seed steps $steps"
    }

    fun result(): String = state.get()
}

private class Violation(message: String) : Exception(message)

/** A record the model expects: [sure] when written while nothing failed, else it may be missing. */
private data class Expected(val id: Long, val uid: Int?, val start: Long, val day: Long, val sure: Boolean, val failuresBefore: Int)

/** A record of the sensor log the model expects, as [Expected]; each is made unlike every other, so that it is its own id. */
private data class ExpectedSensor(val record: SensorRecord, val day: Long)

/** Counts the model's records by their ids, [times] over: another number for each of two lists. */
private class IdCount(private val times: Long, private val took: (Int) -> Unit = {}, private val wentOn: () -> Unit = {}) : DayCount {
    private class Ids(val of: HashMap<Int?, Long>) : DayCount.Counted

    private var ids = HashMap<Int?, Long>()

    override fun counted(): DayCount.Counted = Ids(ids)

    override fun goOn(counted: DayCount.Counted): Boolean {
        ids = (counted as Ids).of
        wentOn()
        return true
    }

    override fun take(records: List<LogRecord>) {
        took(records.size)
        for (record in records) ids[record.uid] = (ids[record.uid] ?: 0) + (record as LogRecord.Lookups).count * times
    }

    override fun apps(): Map<Int?, DayRecord.App> = ids.mapValues { (_, sum) -> DayRecord.App(List(DayRecord.ALL) { if (it == 0) sum else 0L }) }
}

private class ModelClock(var now: Long, var zone: ZoneId) : LogClock {
    override fun now(): Long = now

    override fun zone(): ZoneId = zone
}

private enum class Fault { RUNTIME, CHECKED }

/**
 * The real Keystore wrap, with a phone that can be locked and a Keystore that can fail. A runtime
 * failure is what some makers' Keystores throw; a checked one is what [KeystoreWrap] already handles.
 */
private class FaultyWrap(private val inner: KeyWrap) : KeyWrap {
    var locked = false
    var fault: Fault? = null

    /** How often the key pair was asked to open something. */
    var opened = 0

    override fun wrap(dayKey: ByteArray): ByteArray {
        when (fault) {
            Fault.RUNTIME -> throw ProviderException("model: the Keystore failed")
            Fault.CHECKED -> throw GeneralSecurityException("model: the Keystore failed")
            null -> Unit
        }
        return inner.wrap(dayKey)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray? = when (fault) {
        Fault.RUNTIME -> throw ProviderException("model: the Keystore failed")
        // KeystoreWrap answers a checked failure with null, as for a locked phone.
        Fault.CHECKED -> null
        null -> if (locked) null else inner.unwrap(wrapped).also { opened++ }
    }

    override fun destroy() {
        when (fault) {
            Fault.RUNTIME -> throw ProviderException("model: the Keystore failed")
            // KeystoreWrap logs a checked failure and goes on; the key pair stays.
            Fault.CHECKED -> Unit
            null -> inner.destroy()
        }
    }

    override fun exists(): Boolean = inner.exists()

    /** The key pair is gone, and with it what it wrapped, as where a phone's Keystore lost it: the next wrap makes another. */
    fun lose() = inner.destroy()
}

private class Run(private val context: Context, private val seed: Long, private val steps: Int, private val state: AtomicReference<String>) {
    private val random = Random(seed)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) // Stores: LOG_MODEL_PREFS
    private val wrap = FaultyWrap(KeystoreWrap(prefs, org.visadahyu.datapavan.safety.Stores.LOG_MODEL_KEY.name, screenLockOf(context)))
    private val clock = ModelClock(System.currentTimeMillis(), ZoneId.systemDefault())
    private lateinit var log: ConnectionLog

    /** The retention as stored; under ADR 0047's profile the log keeps none, whatever is stored. */
    private var stored = 30
    private var profile = false
    private val retention: Int get() = if (profile) 0 else stored
    private var diskFull = false

    /** How often the log had what was read of its days forgotten. */
    private val forgets = java.util.concurrent.atomic.AtomicInteger()

    /** The next batch fails once, after its key rows and before its records: a disk that fills in the middle. */
    @Volatile
    private var failOnce = false

    /** Records that may still be in the log, by id; what is gone leaves this map for [gone]. */
    private val expected = LinkedHashMap<Long, Expected>()
    private val gone = HashSet<Long>()
    private var nextId = 1L

    /**
     * The sensor log's part: draws of its own, so that a seed's other events stay what they were; the queue of the product; and
     * the plain model of it: the uses that wait with their times, and by day what waits for the day's end.
     */
    private val sensorRandom = Random(seed xor SENSORS)
    private var history = SensorHistory(clock)
    private var closing = false

    /** Whether the log has said since the last look that what it was given is written: else it is held, and comes again. */
    private var wrote = false

    /** Up to when the usage events were read: often a while ago, as after a sleep. */
    private var readUntil = 0L
    private val beside = object : HeldRows {
        override fun due() = history.due(clock.now, readUntil = readUntil, closing = closing)
        override fun written() {
            history.written()
            wrote = true
        }

        override fun forget() = if (profile) history.forget() else history.begin(today())
    }

    /** A day of the plain model: how long the log ran, and all that its record is to say, in sets and sums. */
    private class WaitingDay {
        var ran = 0L
        val counted = SensorKind.entries.associateWith { HashSet<Long>() }
        val uses = SensorKind.entries.associateWith { 0 }.toMutableMap()
        val touched = sortedMapOf<Pair<SensorKind, String>, LongArray>(compareBy({ it.first }, { it.second }))
        val running = java.util.TreeSet<Pair<SensorKind, String>>(compareBy({ it.first }, { it.second }))

        /** Of each app of those, what the phone was set to: all that is told of why it is one. */
        val settings = HashMap<Pair<SensorKind, String>, Set<Reason>>()

        /** One more use of [most], for [reasons]. */
        fun why(most: Pair<SensorKind, String>, reasons: Set<Reason>) {
            val kept = reasons - setOf(Reason.SERVICE_OF_SENSOR, Reason.IN_USE, Reason.SERVICE, Reason.JUST_LEFT)
            settings[most] = settings[most].orEmpty() + kept
        }

        fun add(other: WaitingDay) {
            for (kind in SensorKind.entries) {
                counted.getValue(kind) += other.counted.getValue(kind)
                uses[kind] = uses.getValue(kind) + other.uses.getValue(kind)
            }
            for ((most, ms) in other.touched) touched.getOrPut(most) { LongArray(3) }.let { for (i in ms.indices) it[i] += ms[i] }
            running += other.running
            for ((most, reasons) in other.settings) why(most, reasons)
        }

        /** Whole minutes, in the steps the record says them in. */
        private fun steps(minutes: Long): Int = when {
            minutes <= 1 -> minutes
            minutes <= 5 -> 5
            minutes <= 15 -> 15
            minutes <= 30 -> 30
            else -> (minutes + 59) / 60 * 60
        }.toInt()

        fun record(): SensorRecord.Day {
            fun app(most: Pair<SensorKind, String>) =
                Inferred(Basis.EVENTS, listOf(Candidate(most.second, settings[most].orEmpty(), granted = true)))
            val (microphone, camera) = SensorKind.MICROPHONE to SensorKind.CAMERA
            return SensorRecord.Day(
                uses.getValue(microphone), counted.getValue(microphone).size, uses.getValue(camera), counted.getValue(camera).size, 0,
                touched.map { (most, ms) -> SensorRecord.Touched(most.first, steps(ms[0]), steps(ms[1]), steps(ms[2]), app(most)) },
                running.map { SensorRecord.Running(it.first, app(it)) },
            )
        }
    }

    private val waitingTimed = mutableListOf<Triple<Int, Long, Long>>()

    /** The days that are over and wait for their record, and the one the log runs in; null while ADR 0047's profile is on. */
    private val waitingDays = sortedMapOf<Long, WaitingDay>()
    private var openDay: WaitingDay? = null
    private var sensorDay = 0L

    /** The wall clock and the time gone by as the sensor log last looked, for the hours it ran, and the time gone by now. */
    private var lookedWall = 0L
    private var lookedElapsed = 0L
    private var elapsed = 0L
    private val expectedSensors = mutableListOf<ExpectedSensor>()
    private val goneSensors = HashSet<SensorRecord>()
    private var sensorId = 1
    private var ending = ""

    /** The log's own rows of its days: draws of their own; the product's marks; and the model's of what waits and what is in the file. */
    private val dayRandom = Random(seed xor DAYS)
    private var marks = DayMarks(clock)
    private val waitingDayRows = mutableListOf<Pair<Long, DayRecord>>()
    private val expectedDayRows = mutableListOf<Pair<Long, DayRecord>>()

    /** The days whose sums have a row in the file; false where it may have failed. */
    private val sumRows = HashMap<Long, Boolean>()
    private var dayRows = 0
    private var sumsRead = 0

    /** How often all days were read at once, and how often by one use of the key. */
    /** All days read at once, by draws of its own too. */
    private val pastRandom = Random(seed xor PAST)
    private var together = 0

    /** How far days were counted by the log of now, handed to it again at some looks, and how often it went on from there. */
    private val farRandom = Random(seed xor FAR)
    private val soFar = HashMap<Long, SoFar>()
    private var wentOn = 0
    private var byOneUse = 0

    /** Whether this step spoilt what is kept of the sums' keys: the log may count a failure for it. */
    private var spoilt = false

    /** All that is held beside the log, as the service has it. */
    private val heldBeside = HeldTogether(
        listOf(
            beside,
            object : HeldRows {
                override fun due() = marks.due()
                override fun written() = marks.written()
                override fun forget() = marks.forget()
            },
        ),
    )
    private var sensorRows = 0

    /** Failures of the logs this run closed, and of the one open. */
    private var pastFailures = 0
    private val failures get() = pastFailures + log.failures

    private val trail = ArrayDeque<String>()
    private val events = sortedMapOf<String, Int>()
    private var written = 0
    private var lostUnderFaults = 0
    private var keptUnderFaults = 0

    fun go(): String {
        clean()
        log = newLog()
        // The model starts from 30 days, whatever the log's own default (none, ADR 0040).
        log.retentionDays = stored
        // A retention chosen after none forgets what waits: done before anything does.
        log.settle(SETTLE)
        beginDay()
        try {
            for (step in 1..steps) {
                if (step % 10 == 0) state.set("log-model running seed $seed step $step/$steps")
                try {
                    step()
                } catch (e: Violation) {
                    return "log-model failed seed $seed step $step: ${e.message} | last: ${trail.joinToString("; ")}"
                }
            }
            // At the end nothing fails and the phone is unlocked: every record left must read back.
            try {
                wrap.locked = false
                wrap.fault = null
                failOnce = false
                setDiskFull(false)
                note("end")
                readAll()
                checkFile()
                everySpoil()
                checkFile()
                lostPair()
                growing()
                pastDay()
            } catch (e: Violation) {
                return "log-model failed seed $seed at the end: ${e.message} | last: ${trail.joinToString("; ")}"
            }
            return "log-model passed seed $seed steps $steps written $written lost-under-faults $lostUnderFaults " +
                "kept-under-faults $keptUnderFaults failures $failures sensor-rows $sensorRows day-rows $dayRows sums $sumsRead at-once $together by-one-use $byOneUse went-on $wentOn events ${events.entries.joinToString(",") { "${it.key}:${it.value}" }}"
        } finally {
            wrap.locked = false
            wrap.fault = null
            log.wipe()
            log.close()
            clean()
        }
    }

    private fun clean() {
        context.deleteDatabase(NAME) // Stores: LOG_MODEL_DB
        KeystoreWrap(prefs, org.visadahyu.datapavan.safety.Stores.LOG_MODEL_KEY.name).destroy()
        prefs.edit { clear() }
    }

    private fun newLog() = ConnectionLog(context, NAME, prefs, wrap, clock, {}, { profile }, { forgets.incrementAndGet() }).also {
        // Only the process that counted can go on.
        soFar.clear()
        it.beside = heldBeside
        it.partRows = 3
        it.beforeRecord = {
            if (failOnce) {
                failOnce = false
                throw SQLiteFullException("model: the disk filled")
            }
        }
    }

    private fun step() {
        val faultBefore = faulty()
        val failuresBefore = failures
        spoilt = false
        if (diskFull) limitPages()
        if (sensorRandom.nextInt(3) == 0) use()
        if (sensorRandom.nextInt(3) > 0) readUntil = clock.now
        if (dayRandom.nextInt(3) == 0) mark()
        val roll = random.nextInt(100)
        val maintained = when {
            roll < 30 -> write()
            roll < 52 -> read()
            roll < 66 -> advance()
            roll < 70 -> back()
            roll < 74 -> zone()
            roll < 80 -> restart()
            roll < 85 -> lock()
            roll < 88 -> keystoreFault()
            roll < 91 -> diskFault()
            roll < 94 -> retention()
            roll < 96 -> wipe()
            roll < 97 -> fullWipe()
            roll < 98 -> profile()
            else -> job()
        }
        if (maintained && !faulty()) checkFile()
        if (!faultBefore && !faulty() && !spoilt && failures != failuresBefore) {
            throw Violation("${failures - failuresBefore} failures counted while nothing failed")
        }
    }

    private fun faulty() = diskFull || failOnce || wrap.fault != null

    private fun note(event: String) {
        trail.addLast(event)
        if (trail.size > 25) trail.removeFirst()
        val kind = event.substringBefore(' ')
        events[kind] = (events[kind] ?: 0) + 1
    }

    private fun dayOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(clock.zone).toLocalDate().toEpochDay()

    private fun today() = dayOf(clock.now)

    private fun firstKept() = today() - retention + 1

    /** What the network part's expiry does, as the model sees it: days past retention, or everything, are gone. */
    private fun expireModel() {
        val first = firstKept()
        val leaving = expected.values.filter { retention == 0 || it.day < first }
        for (record in leaving) {
            expected.remove(record.id)
            gone += record.id
        }
        val leavingSensors = expectedSensors.filter { retention == 0 || it.day < first }
        expectedSensors -= leavingSensors.toSet()
        goneSensors += leavingSensors.map { it.record }
        expectedDayRows.removeAll { (day, _) -> retention == 0 || day < first }
        sumRows.keys.removeAll { retention == 0 || it < first }
    }

    // The sensor log's part.

    private fun startOf(day: Long) = LocalDate.ofEpochDay(day).atStartOfDay(clock.zone).toInstant().toEpochMilli()

    /** The history begins now, and the hours of its first day count from here. */
    private fun beginDay() {
        history.begin(today())
        openDay = WaitingDay()
        sensorDay = today()
        lookedWall = clock.now
        lookedElapsed = elapsed
    }

    /** Why an app is a candidate of use [id]: some of all the reasons, others for each, with no draw of the seed's. */
    private fun reasons(id: Int): Set<Reason> = Random(id).nextInt(1, 1 shl Reason.entries.size).let { bits -> Reason.entries.filter { bits shr it.ordinal and 1 == 1 }.toSet() }

    /** A recording or a camera that ended now: with its times, up to three days long, or without. */
    private fun use() {
        turnDay()
        val waits = openDay ?: return
        val id = sensorId++
        val apps = Inferred(Basis.EVENTS, listOf(Candidate("app.$id", setOf(Reason.SERVICE), granted = true)))
        if (sensorRandom.nextBoolean()) {
            val length = when (sensorRandom.nextInt(3)) {
                0 -> sensorRandom.nextLong(0, 2 * MINUTE)
                1 -> sensorRandom.nextLong(0, 20 * HOUR)
                else -> sensorRandom.nextLong(0, 3 * DAY)
            }
            fun moment(wall: Long, elapsed: Long) = Moment(wall, elapsed, interactive = false, locked = true, mode = 0)
            val times = SensorUse.Times(moment(clock.now - length, 0), Edge.SENSOR, moment(clock.now, length), Edge.LOG)
            history.use(SensorUse(SensorKind.CAMERA, null, "$id", apps, null, times, false, false, today(), emptyList()))
            waitingTimed += Triple(id, clock.now - length, clock.now)
            note("use timed $id ${length / MINUTE}m")
        } else {
            // Of a few apps, so that several of a day are told together; in a call for some minutes, two at once now and then.
            val kind = SensorKind.entries[sensorRandom.nextInt(2)]
            val app = "touched.${sensorRandom.nextInt(3)}"
            val ms = LongArray(3) { sensorRandom.nextLong(0, 50) }
            if (ms[0] + ms[1] == 0L) ms[0] = 1
            val from = sensorRandom.nextLong(0, 200)
            val until = from + sensorRandom.nextLong(0, 40)
            val inCalls = if (sensorRandom.nextBoolean()) listOf(SensorUse.Span(from * MINUTE, until * MINUTE)) else emptyList()
            val names = apps.copy(candidates = listOf(Candidate(app, reasons(id), granted = true)))
            val day = UseDay(today(), ms[0] * MINUTE, ms[1] * MINUTE, ms[2] * MINUTE)
            history.use(SensorUse(kind, null, null, names, null, null, true, false, today(), listOf(day), inCalls))
            waits.touched.getOrPut(kind to app) { LongArray(3) }.let { for (i in ms.indices) it[i] += ms[i] }
            waits.why(kind to app, reasons(id))
            if (inCalls.isNotEmpty()) {
                waits.uses[kind] = waits.uses.getValue(kind) + 1
                waits.counted.getValue(kind) += from until until
            }
            note("use untimed $id@${today()}")
        }
    }

    /** The day the log runs in ends: held for its record where the log ran six hours of it, or where an earlier part of it waits. */
    private fun endDay() {
        val ends = openDay ?: return
        openDay = null
        if (ends.ran >= 6 * HOUR || sensorDay in waitingDays) waitingDays[sensorDay]?.add(ends) ?: waitingDays.put(sensorDay, ends)
    }

    /** The time gone by since the last look, by its days; and the day turned, if it did: the one before is over. */
    private fun turnDay() {
        val waits = openDay ?: return
        val today = today()
        val ran = elapsed - lookedElapsed
        val before = if (today > sensorDay) (startOf(sensorDay + 1) - lookedWall).coerceIn(0, ran) else if (today == sensorDay) ran else 0
        lookedWall = clock.now
        lookedElapsed = elapsed
        history.ran(before)
        waits.ran += before
        if (today == sensorDay) return
        // What runs on as the day ends has a name of its own, by which the day's record is unlike every other.
        val id = sensorId++
        val name = "on.$id"
        val apps = Inferred(Basis.EVENTS, listOf(Candidate(name, reasons(id), granted = true)))
        history.running(sensorDay, SensorKind.MICROPHONE) { apps }
        waits.running += SensorKind.MICROPHONE to name
        waits.why(SensorKind.MICROPHONE to name, reasons(id))
        history.turn(today)
        endDay()
        note("day-over $sensorDay ran ${waits.ran / HOUR}h")
        openDay = WaitingDay().also { it.ran = ran - before }
        history.ran(ran - before)
        sensorDay = today
    }

    /** Whole hours in which the states were known, as many as the day still has room for; or an app or two that came back into the VPN. */
    private fun mark() {
        val hours = minOf(dayRandom.nextLong(0, 4), (startOf(today() + 1) - clock.now) / HOUR)
        if (hours > 0) {
            marks.begin()
            marks.known(clock.now - MINUTE, clock.now + hours * HOUR)
            repeat(hours.toInt()) { waitingDayRows += today() to DayRecord.Hour }
        } else {
            val back = List(dayRandom.nextInt(1, 3)) { dayRandom.nextInt(10_000, 10_010) }.toSet()
            marks.returned(back)
            waitingDayRows += today() to DayRecord.Returned(back)
        }
        note("mark $hours@${today()}")
    }

    /** What a write at this moment takes of what waits, by the model: each record with its day. */
    private fun dueSensors(): List<Pair<Long, SensorRecord>> {
        val due = mutableListOf<Pair<Long, SensorRecord>>()
        for ((id, start, end) in waitingTimed) {
            val apps = Inferred(Basis.EVENTS, listOf(Candidate("app.$id", setOf(Reason.SERVICE), granted = true)))
            for (day in dayOf(start)..maxOf(dayOf(start), dayOf(end - 1))) {
                val from = if (day == dayOf(start)) SensorRecord.Side(start, Edge.SENSOR, false, true) else SensorRecord.Side(startOf(day), null)
                val to = if (startOf(day + 1) >= end) SensorRecord.Side(end, Edge.LOG, false, true) else SensorRecord.Side(startOf(day + 1), null)
                due += day to SensorRecord.Session(SensorKind.CAMERA, null, "$id", from, to, null, apps)
            }
        }
        waitingTimed.clear()
        if (closing) endDay()
        for (day in waitingDays.keys.filter { closing || minOf(clock.now, readUntil) - startOf(it + 1) >= 15 * MINUTE }) {
            waitingDays.remove(day)?.let { due += day to it.record() }
        }
        return due
    }

    /**
     * A moment the log may have written what was due: what it said is written is in the file for sure, a failing disk or
     * Keystore or not; the rest waits as before, and a failure was counted.
     */
    private fun wroteSensors(sure: Boolean, failuresBefore: Int) {
        val took = wrote
        wrote = false
        if (!took && sure) throw Violation("what the sensor log held was not written while nothing failed")
        if (!took && failures == failuresBefore) throw Violation("what the sensor log held was not written and no failure was counted")
        if (!took) return
        val first = firstKept()
        for ((day, record) in dueSensors()) if (day >= first && (retention > 1 || (retention == 1 && record !is SensorRecord.Day))) {
            expectedSensors += ExpectedSensor(record, day)
            sensorRows++
        } else {
            goneSensors += record
        }
        val rows = waitingDayRows.filter { (day, _) -> day >= first && retention >= 30 }
        waitingDayRows.clear()
        expectedDayRows += rows
        dayRows += rows.size
    }

    /** What waited is forgotten, and the history begins anew: a wipe, a retention chosen after none, a new process, the profile. */
    private fun newHistory() {
        waitingTimed.clear()
        waitingDays.clear()
        openDay = null
        waitingDayRows.clear()
        if (profile) history.forget() else beginDay()
    }

    // Events. Each answers whether it is a moment at which the network part runs expiry.

    private fun write(): Boolean {
        val count = 1 + random.nextInt(5)
        return write(
            (0 until count).map {
                val back = if (random.nextInt(10) == 0) random.nextLong(DAY, 3 * DAY) else random.nextLong(0, 25 * MINUTE)
                val start = clock.now - back
                Expected(nextId++, APPS[random.nextInt(APPS.size)], start, dayOf(start), !faulty(), failures)
            },
        )
    }

    private fun write(batch: List<Expected>): Boolean {
        val failuresBefore = failures
        val sure = !faulty()
        note("write ${batch.joinToString(",") { "${it.id}@${it.day}" }}${if (sure) "" else " (faulty)"}")
        turnDay()
        log.write(encode(batch))
        log.settle(SETTLE)
        expireModel()
        wroteSensors(sure, failuresBefore)
        if (retention > 0) {
            val first = firstKept()
            for (record in batch.filter { it.day >= first }) {
                expected[record.id] = record
                written++
            }
        }
        return true
    }

    private fun read(): Boolean {
        val days = sortedSetOf(today(), firstKept() - 1 - random.nextInt(3))
        expected.values.map { it.day }.distinct().takeIf { it.isNotEmpty() }?.let { days += it[random.nextInt(it.size)] }
        expectedSensors.map { it.day }.distinct().takeIf { it.isNotEmpty() }?.let { days += it[sensorRandom.nextInt(it.size)] }
        if (random.nextInt(8) == 0) days += expected.values.map { it.day }
        note("read ${days.joinToString(",")}")
        expireModel()
        days.forEach(::readDay)
        if (pastRandom.nextInt(4) == 0) {
            spoil(pastRandom.nextInt(12))
            readTogether()
        }
        return true
    }

    /**
     * Each way in which what is kept of the sums' keys can be spoilt, one after another, over four days that are over, which are there whatever
     * the seed left: a seed that ended with nothing kept would say nothing of it.
     */
    private fun everySpoil() {
        if (profile) profile()
        if (retention != 30) retention(30)
        write((1..4).map { today() - it }.map { Expected(nextId++, APPS[1], startOf(it) + 6 * HOUR, it, sure = true, failuresBefore = failures) })
        readTogether()
        val (began, spoilsBefore) = byOneUse to (events["spoil"] ?: 0)
        for (how in 0 until SPOILS) {
            spoil(how)
            readTogether()
            failOnce = false
            readTogether()
        }
        // After each the days are read by one use again; the one with the failing disk is not asked at once.
        val spoils = (events["spoil"] ?: 0) - spoilsBefore
        if (spoils != SPOILS || byOneUse - began < 2 * SPOILS - 1) throw Violation("$spoils ways of spoiling were tried, and ${byOneUse - began} readings took one use of the key")
        readAll()
    }

    /** What is kept of the sums' keys is not as the log left it, or the disk fails as it is written. */
    private fun spoil(how: Int) {
        // Asked of a log that has a file: to ask makes one.
        if (!log.hasFile || log.onConnection("SELECT COUNT(*) FROM sqlite_master WHERE name = 'past_days'") != 1L) return
        val sql = when (how) {
            // Each key in the row of the next one's day.
            0 -> "UPDATE past_days SET sealed = (SELECT sealed FROM past_days AS other WHERE other.key != past_days.key LIMIT 1) WHERE (SELECT COUNT(*) FROM past_days) > 1"
            1 -> "UPDATE past_days SET sealed = x'00'"
            2 -> "UPDATE past_key SET wrapped = x'00'"
            3 -> "DELETE FROM past_key"
            4 -> "DELETE FROM past_days WHERE key = (SELECT MAX(key) FROM past_days)"
            5 -> "DROP TABLE past_days"
            6 -> "DROP TABLE past_key"
            // The keys are to be kept anew, and the disk fails in the middle of it.
            7 -> "UPDATE past_days SET sealed = x'01'".also { failOnce = true }
            else -> return
        }
        spoilt = true
        note("spoil ${sql.take(24)}")
        log.onConnection(sql)
    }

    /**
     * Every day as the comparison of days reads it, and once more: the same as each by itself. The second time nothing but today is read by a
     * key of its own, where nothing fails.
     */
    private fun readTogether() {
        val lists = if (pastRandom.nextBoolean()) "2".repeat(64) to 2L else "1".repeat(64) to 1L
        fun days() = (firstKept()..today()).toList().takeIf { retention > 0 }.orEmpty()
        fun reading(): Map<Long, DayRecord.Sums?> {
            val met = SumsKeys.Met()
            val kept = log.keptSums(lists.first, met)
            if (wrap.locked && kept.isNotEmpty()) throw Violation("the sums of days ${kept.keys} opened on a locked phone")
            kept.keys.firstOrNull { it !in days() || it >= today() }?.let { throw Violation("day $it, which is not over or not kept any more, was read with the others") }
            val read = days().associateWith { day -> kept[day] ?: log.sums(day, lists.first, met) { IdCount(lists.second) } }
            if (null !in read.values) log.keepKeys(met)
            met.forget()
            return read
        }
        val quiet = !faulty() && !wrap.locked
        together++
        val alone = days().associateWith { day -> log.sums(day, lists.first) { IdCount(lists.second) } }
        for (at in 1..2) {
            val read = reading()
            for ((day, sums) in read) if (quiet && sums != alone[day]) throw Violation("day $day, read with the others for the ${at}th time, added up to $sums, not to ${alone[day]}")
        }
        val rows = log.stored().first
        for (day in alone.keys) if (quiet && day < today() && rows[day] != null) sumRows[day] = true else if (day < today() && rows[day] != null) sumRows.putIfAbsent(day, false)
        if (!quiet || faulty()) return
        val before = wrap.opened
        val kept = log.keptSums(lists.first, SumsKeys.Met())
        val over = days().filter { it < today() && rows[it] != null }
        if (kept.keys != over.toSet()) throw Violation("the days ${over - kept.keys} were not read with the others, though their keys were kept")
        if (over.isNotEmpty()) {
            if (wrap.opened - before != 1) throw Violation("${over.size} days took ${wrap.opened - before} uses of the key, not one")
            byOneUse++
        }
        // The phone is locked now: nothing opens, whatever was read a moment ago.
        wrap.locked = true
        if (log.keptSums(lists.first, SumsKeys.Met()).isNotEmpty()) throw Violation("the days' sums opened on a phone that was locked after they were read")
        wrap.locked = false
        checkKept()
    }

    /** What is kept of the sums' keys: one key of the past, and none for a day key that is gone. */
    private fun checkKept() {
        if (!log.hasFile || log.onConnection("SELECT COUNT(*) FROM sqlite_master WHERE name IN ('past_key', 'past_days')") != 2L) return
        log.onConnection("SELECT COUNT(*) FROM past_key").let { if (it > 1) throw Violation("$it keys of the past are kept") }
        log.onConnection("SELECT COUNT(*) FROM past_days WHERE key NOT IN (SELECT id FROM day_keys)").let { if (it != 0L) throw Violation("$it keys of days that are gone are kept") }
    }

    private fun readAll() {
        expireModel()
        (expected.values.map { it.day } + expectedSensors.map { it.day } + expectedDayRows.map { it.first } + today()).toSortedSet().forEach(::readDay)
    }

    /** Everything that can be read of [day], each kind of row by its own reader. */
    private fun readDay(day: Long) {
        val read = log.read(day)
        check(day, read)
        checkApps(day, read)
        checkSensors(day, log.sensors(day))
        checkSums(day, read)
    }

    /** One app's records of [day] read by themselves ([ConnectionLog.readOf]) are those of the day's [read] that are its own, and close where they do. */
    private fun checkApps(day: Long, read: List<LogRecord>?) {
        for (uid in APPS.filterNotNull() + 10_104) {
            val got = log.readOf(day, uid)
            if (got != read?.filter { it.uid == uid }) {
                throw Violation("day $day of the app $uid gave ${got?.size} records by itself, and ${read?.count { it.uid == uid }} with the others")
            }
        }
    }

    private fun advance(): Boolean {
        val roll = random.nextInt(100)
        val by = when {
            roll < 40 -> random.nextLong(MINUTE, 30 * MINUTE)
            roll < 65 -> random.nextLong(HOUR, 6 * HOUR)
            roll < 85 -> {
                val midnight = Instant.ofEpochMilli(clock.now).atZone(clock.zone).toLocalDate().plusDays(1)
                    .atStartOfDay(clock.zone).toInstant().toEpochMilli()
                midnight - clock.now + random.nextLong(5_000, 90_000)
            }
            roll < 97 -> random.nextLong(DAY, 3 * DAY)
            else -> random.nextLong(20 * DAY, 40 * DAY)
        }
        clock.now += by
        elapsed += by
        note("advance ${by / MINUTE}m to day ${today()}")
        return false
    }

    private fun back(): Boolean {
        val by = if (random.nextInt(10) < 6) random.nextLong(10 * MINUTE, 12 * HOUR) else random.nextLong(DAY, 3 * DAY)
        clock.now -= by
        note("back ${by / MINUTE}m to day ${today()}")
        return false
    }

    private fun zone(): Boolean {
        clock.zone = ZoneId.of(ZONES[random.nextInt(ZONES.size)])
        note("zone ${clock.zone} day ${today()}")
        return false
    }

    private fun restart(): Boolean {
        if (sensorRandom.nextBoolean()) {
            // The tunnel stopped first: every day that is over is written, and this one's part is lost.
            note("stop")
            val (sure, failuresBefore) = !faulty() to failures
            turnDay()
            // As a day's end, so that no two records are alike.
            val id = sensorId++
            ending = "end.$id"
            val apps = Inferred(Basis.EVENTS, listOf(Candidate(ending, reasons(id), granted = true)))
            history.running(sensorDay, SensorKind.MICROPHONE) { apps }
            openDay?.let {
                it.running += SensorKind.MICROPHONE to ending
                it.why(SensorKind.MICROPHONE to ending, reasons(id))
            }
            closing = true
            log.last(heldBeside)
            log.settle(SETTLE)
            expireModel()
            wroteSensors(sure, failuresBefore)
            closing = false
            if (log.beside != null) throw Violation("a sensor log that ended is still asked")
        }
        history = SensorHistory(clock)
        marks = DayMarks(clock)
        newHistory()
        note("restart")
        pastFailures += log.failures
        log.close()
        log = newLog()
        if (diskFull) limitPages()
        log.settle(SETTLE)
        expireModel()
        return true
    }

    private fun lock(): Boolean {
        wrap.locked = !wrap.locked
        note(if (wrap.locked) "lock" else "unlock")
        return false
    }

    private fun keystoreFault(): Boolean {
        wrap.fault = if (wrap.fault != null) null else Fault.entries[random.nextInt(Fault.entries.size)]
        note("keystore ${wrap.fault ?: "works"}")
        return false
    }

    private fun diskFault(): Boolean {
        if (!diskFull && random.nextBoolean()) {
            failOnce = true
            note("disk fails-once")
        } else {
            setDiskFull(!diskFull)
            note(if (diskFull) "disk full" else "disk free")
        }
        return false
    }

    /**
     * A full disk, as SQLite meets it: once VACUUM has left no free page in the file, the database may
     * not grow by a page.
     */
    private fun setDiskFull(full: Boolean) {
        diskFull = full
        if (!log.hasFile) return
        if (full) {
            log.onConnection("VACUUM")
            limitPages()
        } else {
            log.onConnection("PRAGMA max_page_count = $MAX_PAGES")
        }
    }

    /** The limit again, on whatever connection the log has now (a wipe or a restart opens a new one). */
    private fun limitPages() {
        if (!log.hasFile) return
        log.onConnection("PRAGMA max_page_count = ${log.onConnection("PRAGMA page_count")}")
    }

    /** The log's own count of the days that a retention of [days] does not keep, which lets expiry run first, as any read does. */
    private fun lostBy(days: Int): Int? {
        var told: Int? = null
        log.lostBy(days) { told = it }
        log.settle(SETTLE)
        expireModel()
        return told
    }

    private fun retention(days: Int = ConnectionLog.RETENTION_CHOICES.filter { it != retention }.let { it[random.nextInt(it.size)] }): Boolean {
        note("retention $days")
        // What the screen says before a shorter one is chosen ([ConnectionLog.lostBy]) is what goes then: the days the file held and holds no more.
        val told = if (days < retention) lostBy(days) else null
        val failuresBefore = failures
        val held = log.stored().first.keys
        val begins = stored == 0
        val forgotten = forgets.get()
        log.retentionDays = days
        if (forgets.get() == forgotten) throw Violation("a retention of $days was chosen, and what was read of the days was not forgotten")
        stored = days
        log.settle(SETTLE)
        val went = (held - log.stored().first.keys).size
        if (told != null && failures == failuresBefore && told != went) throw Violation("a retention of $days was said to delete $told days, and $went went")
        if (begins) newHistory()
        expireModel()
        return true
    }

    /** The user's wipe of the log; [run] does it, given the log's answer, and is the full wipe's own for [fullWipe]. */
    private fun wipe(run: ((Boolean) -> Unit) -> Unit = { answer -> log.wipe(answer) }): Boolean {
        note("wipe")
        val failuresBefore = failures
        val forgotten = forgets.get()
        var done: Boolean? = null
        run {
            done = it
            if (forgets.get() == forgotten) done = null
        }
        log.settle(SETTLE)
        for (id in expected.keys) gone += id
        expected.clear()
        goneSensors += expectedSensors.map { it.record }
        expectedSensors.clear()
        expectedDayRows.clear()
        sumRows.clear()
        newHistory()
        when {
            done == null -> throw Violation("the wipe did not finish, or what was read of the days was not forgotten before it did")
            !faulty() && done != true -> throw Violation("the wipe left something while nothing failed")
            done != true && failures == failuresBefore -> throw Violation("the wipe left something and counted no failure")
        }
        return true
    }

    /**
     * ADR 0047's switch (W9, part 1): on, as the network process brings the log into line, retention 0 stored and what
     * is left gone; off, nothing restored, the stored 0 kept. The network process's own sequence runs on this model's
     * log ([NetworkProcess.logFollows], W9 part 3, review K10), and the stored retention is checked against the model's.
     */
    private fun profile(): Boolean {
        profile = !profile
        note("profile ${if (profile) "on" else "off"}")
        org.visadahyu.datapavan.network.NetworkProcess.logFollows(log, profile)
        if (profile) stored = 0
        log.settle(SETTLE)
        // As the network process does either way, with the sensor log ([org.visadahyu.datapavan.network.sensors.SensorWatch.follow]) and
        // with the days' marks.
        newHistory()
        marks.forget()
        checkStored()
        expireModel()
        return true
    }

    /**
     * ADR 0047's full wipe: the log's wipe and its settings with it, the retention back to none, by the network
     * process's own sequence ([NetworkProcess.wipeLog], review K10).
     */
    private fun fullWipe(): Boolean {
        val maintained = wipe { answer -> org.visadahyu.datapavan.network.NetworkProcess.wipeLog(log, answer) }
        note("full-wipe")
        stored = 0
        checkStored()
        return maintained
    }

    /** The retention the log stores is the model's (review K10). */
    private fun checkStored() {
        if (log.storedRetentionDays != stored) throw Violation("retention stored ${log.storedRetentionDays}, the model's $stored")
    }

    private fun job(): Boolean {
        note("job")
        var done = false
        val (sure, failuresBefore) = !faulty() to failures
        turnDay()
        log.expireAndWrite { done = true }
        log.settle(SETTLE)
        if (!done) throw Violation("the expiry job did not finish")
        expireModel()
        wroteSensors(sure, failuresBefore)
        return true
    }

    // Checks.

    /**
     * The log's key pair is lost and another made, last but one of all: no day of before opens again. Until there is another the days are only
     * closed; from then on each is as one that was not kept, and closes none of the others, and one with records under both counts for nothing.
     */
    private fun lostPair() {
        if (retention == 0) return
        log.close()
        pastFailures += log.failures
        wrap.lose()
        log = newLog()
        // One hour of today comes with the next batch, under the new key.
        var hours = listOf(HeldRow(today(), DayRecord.Hour.bytes(), forComparing = true))
        log.beside = object : HeldRows {
            override fun due() = hours
            override fun written() {
                hours = emptyList()
            }

            override fun forget() = Unit
        }
        val before = (firstKept()..today()).filter { log.stored().first[it] != null }
        fun sums(day: Long, count: Long) = log.sums(day, "3".repeat(64)) { IdCount(count) }
        fun kept() = log.keptSums("1".repeat(64), SumsKeys.Met()) + log.keptSums("2".repeat(64), SumsKeys.Met())
        if (kept().isNotEmpty()) throw Violation("the sums of days ${kept().keys} opened with no key pair")
        for (day in before) sums(day, 1)?.let { throw Violation("day $day added up to $it with no key pair") }
        val record = Expected(nextId++, APPS[0], clock.now, today(), sure = true, failuresBefore = failures)
        log.write(encode(listOf(record)))
        log.settle(SETTLE)
        if (kept().isNotEmpty()) throw Violation("the sums of days ${kept().keys} opened with another key pair")
        for (day in firstKept()..today()) {
            val want = if (day == today()) IdCount(1).also { it.take(LogRecord.batch(encode(listOf(record))).map { of -> of.first }) }.apps() else emptyMap()
            val got = sums(day, 1) ?: throw Violation("day $day does not open, and no other did")
            val counts = if (day == today() && day !in before && retention >= ConnectionLog.KEPT_TO_COMPARE) 1 else 0
            if (got.apps != want || got.returned.isNotEmpty() || got.hours != counts) throw Violation("day $day, whose key is lost, added up to $got")
        }
        // The rest of the model is of a log with one key pair.
        log.beside = null
        log.wipe()
        log.settle(SETTLE)
        expected.clear()
        expectedSensors.clear()
        expectedDayRows.clear()
        sumRows.clear()
    }

    /**
     * Today as "Now" asks for it each minute: only what was written since is opened, and it adds up as if all had been; not so after a wipe. After
     * a restart the key of what was written before it is asked of the Keystore each time, and on a locked phone nothing is gone on from.
     */
    private fun growing() {
        if (retention == 0) return
        val far = SoFar()
        var took = 0
        fun sums(from: SoFar?) = log.sums(today(), "4".repeat(64), soFar = from) { IdCount(1, { took += it }, { wentOn++ }) }
        fun put(records: Int) = repeat(records) {
            log.write(encode(listOf(Expected(nextId++, APPS[it % 2], clock.now, today(), sure = true, failuresBefore = failures))))
            log.settle(SETTLE)
        }
        fun check(written: Int, opened: Int, why: String, locked: Boolean = false) {
            put(written)
            took = 0
            val got = sums(far)
            if (took != opened) throw Violation("$why: $took records of today were opened for a count, not $opened")
            val anew = sums(null)
            if ((got == null) != locked || got != anew) throw Violation("$why: today added up to $got, and counted anew to $anew")
        }
        val before = wentOn
        check(5, 5, "at the first look")
        check(0, 0, "with nothing written since")
        check(4, 4, "with four written since")
        pastFailures += log.failures
        log.close()
        log = newLog()
        far.forget()
        check(2, 11, "at the first look after a restart")
        check(3, 3, "with three written since the restart")
        wrap.locked = true
        check(1, 0, "on a locked phone", locked = true)
        wrap.locked = false
        check(0, 15, "once it is unlocked")
        if (wentOn != before + 3) throw Violation("a look went on ${wentOn - before} times, not three")
        log.wipe()
        log.settle(SETTLE)
        check(7, 7, "after a wipe")
        log.wipe()
        log.settle(SETTLE)
    }

    /** What the file still holds of a day past retention, as an expiry that failed leaves it, is not read by anyone: put back by hand, last of all. */
    private fun pastDay() {
        if (retention == 0) return
        val day = firstKept() - 1
        log.beside = null
        log.write(encode(listOf(Expected(nextId++, APPS[0], startOf(day) + 6 * HOUR, day, sure = true, failuresBefore = failures))), pastRetention = true)
        log.settle(SETTLE)
        if (log.stored().first[day] != 1) throw Violation("the record put back on day $day is not in the file")
        opened(day, log.read(day))
        val sums = log.sums(day, "1".repeat(64)) { IdCount(1) }
        if (sums == null || sums.apps.isNotEmpty() || sums.hours != 0) throw Violation("day $day, past retention, added up to $sums")
    }

    /** The file, as it is: no day past retention, and with retention 0 neither file nor key. */
    private fun checkFile() {
        // Every record here is one its reader knows, and neither reader is given the other's.
        if (log.skippedRecords != 0) throw Violation("${log.skippedRecords} records were skipped")
        if (retention == 0) {
            if (log.hasFile || log.hasKey) throw Violation("retention 0, yet file ${log.hasFile} key ${log.hasKey}")
            return
        }
        checkKept()
        val (rows, keyRows) = log.stored()
        val first = firstKept()
        rows.keys.firstOrNull { it < first }?.let { throw Violation("day $it, past retention, still has ${rows[it]} rows") }
        keyRows.keys.firstOrNull { it < first }?.let { throw Violation("day $it, past retention, still has a key row") }
        for ((day, count) in rows) {
            val held = expectedSensors.count { it.day == day } + expectedDayRows.count { it.first == day }
            val all = expected.values.count { it.day == day } + held + if (day in sumRows) 1 else 0
            val sure = expected.values.count { it.day == day && it.sure } + held + if (sumRows[day] == true) 1 else 0
            if (count !in sure..all) throw Violation("day $day has $count rows, the model $sure to $all")
        }
    }

    /** Whether a read of [day], of either kind of record, is one to compare; one that should have opened, or not have, is a fault. */
    private fun opened(day: Long, got: List<Any>?): Boolean {
        if (retention == 0 || day < firstKept()) {
            if (got == null || got.isNotEmpty()) throw Violation("day $day, past retention, gave ${got?.size ?: "null"}")
            return false
        }
        val flows = expected.values.filter { it.day == day }
        val sensors = expectedSensors.filter { it.day == day }
        val ofDay = day in sumRows || expectedDayRows.any { it.first == day }
        if (got == null) {
            val excused = (wrap.locked || wrap.fault != null) && (flows.isNotEmpty() || sensors.isNotEmpty() || ofDay)
            if (!excused) throw Violation("day $day did not open (locked ${wrap.locked}, keystore ${wrap.fault ?: "works"})")
            return false
        }
        if (wrap.locked && day != today() && (got.isNotEmpty() || flows.any { it.sure } || sensors.isNotEmpty() || sumRows[day] == true || expectedDayRows.any { it.first == day })) {
            throw Violation("earlier day $day gave ${got.size} records on a locked phone")
        }
        return true
    }

    /** What a read of [day]'s sensor records gave, against the model. */
    private fun checkSensors(day: Long, got: List<SensorRecord>?) {
        got?.firstOrNull { it in goneSensors }?.let { throw Violation("$it was read after it expired, was wiped or was forgotten") }
        if (!opened(day, got) || got == null) return
        val all = expectedSensors.filter { it.day == day }
        for (record in got) if (all.none { it.record == record }) throw Violation("day $day gave $record, which the model does not hold")
        if (got.distinct().size != got.size) throw Violation("day $day gave a sensor's record twice")
        // In the order they were due, so that no row's place tells which use ended first.
        val inOrder = all.map { it.record }.filter { it in got }
        if (inOrder != got) throw Violation("day $day gave its sensor records in another order: $got")
        all.firstOrNull { it.record !in got }?.let { throw Violation("${it.record} of day $day, which the log said was written, is missing") }
    }

    /**
     * What [day] adds up to, against the records just [read] of it and the model's rows of it: by one of two lists, so that the row that
     * was kept is now and then one by the other. Asked again it comes from the row, no record being counted.
     */
    private fun checkSums(day: Long, read: List<LogRecord>?) {
        val second = dayRandom.nextBoolean()
        val (lists, times) = if (second) "2".repeat(64) to 2L else "1".repeat(64) to 1L
        val failuresBefore = failures
        val from = if (farRandom.nextInt(4) > 0) soFar.getOrPut(day) { SoFar() } else null
        val got = log.sums(day, lists, soFar = from) { IdCount(times, wentOn = { wentOn++ }) }
        if ((got == null) != (read == null)) throw Violation("day $day added up to $got, and its records were $read")
        if (got == null || read == null) return
        val rows = expectedDayRows.filter { it.first == day }.map { it.second }
        val want = DayRecord.Sums(
            lists, rows.count { it == DayRecord.Hour }, rows.filterIsInstance<DayRecord.Returned>().flatMap { it.uids }.toSet(),
            IdCount(times).also { it.take(read) }.apps(),
        )
        if (got != want) throw Violation("day $day added up to $got, not to $want")
        sumsRead++
        // A day that is not over has no row of sums, nor has one with no other row.
        if (day >= today() || log.stored().first[day] == null) return
        if (failures != failuresBefore) {
            if (sumRows[day] != true) sumRows[day] = false
            return
        }
        sumRows[day] = true
        val again = log.sums(day, lists) { throw Violation("day $day was counted again, though its sums were kept") }
        if (again != got) throw Violation("day $day added up to $again from its row, not to $got")
    }

    /** What a read of [day] gave, against the model. */
    private fun check(day: Long, read: List<LogRecord>?) {
        val got = read?.map { it as? LogRecord.Lookups ?: throw Violation("day $day gave a record that was never written") }
        got?.firstOrNull { it.count in gone }?.let { throw Violation("record ${it.count} was read after it expired or was wiped") }
        val all = expected.values.filter { it.day == day }
        if (!opened(day, got) || got == null) return
        val ids = got.map { it.count }
        if (ids.size != ids.toSet().size) throw Violation("day $day gave a record twice")
        for (record in got) {
            val want = expected[record.count] ?: throw Violation("day $day gave record ${record.count}, which the model does not hold")
            if (want.day != day || want.uid != record.uid || want.start != record.start || record.wireUp != want.id * 3) {
                throw Violation("record ${record.count} came back changed")
            }
        }
        for (want in all) {
            when {
                want.id in ids -> if (!want.sure) {
                    expected[want.id] = want.copy(sure = true)
                    keptUnderFaults++
                }
                want.sure -> throw Violation("record ${want.id} of day $day, written while nothing failed, is missing")
                failures == want.failuresBefore -> throw Violation("record ${want.id} was lost and no failure was counted")
                else -> {
                    expected.remove(want.id)
                    lostUnderFaults++
                }
            }
        }
    }

    /** A batch as the engine hands it over: lookup records (core/net/src/log.rs), the id in place of the count. */
    private fun encode(records: List<Expected>): ByteArray {
        val encoded = records.map {
            ByteBuffer.allocate(43).order(ByteOrder.LITTLE_ENDIAN).put(LogRecord.VERSION).put(2).putInt(it.uid ?: -1)
                .putLong(it.start).putLong(it.start).putInt(it.id.toInt()).putLong(it.id * 3).putLong(it.id * 5)
                .put(AppState.BACKGROUND.toByte()).array()
        }
        val batch = ByteBuffer.allocate(4 + encoded.sumOf { 2 + it.size }).order(ByteOrder.LITTLE_ENDIAN).putInt(encoded.size)
        for (record in encoded) batch.putShort(record.size.toShort()).put(record)
        return batch.array()
    }

    private companion object {
        val NAME = org.visadahyu.datapavan.safety.Stores.LOG_MODEL_DB.name
        val PREFS = org.visadahyu.datapavan.safety.Stores.LOG_MODEL_PREFS.name
        const val MAX_PAGES = 1_073_741_823L

        /** Long enough for the Keystore to make a key pair, which can take seconds on an emulator. */
        const val SETTLE = 120L

        /** Sets the sensor log's draws apart from the seed's others. */
        const val SENSORS = 0x53454e53L

        /** And the draws for the days' own rows. */
        const val DAYS = 0x44415953L

        /** And for the reading of all days at once. */
        const val PAST = 0x50415354L

        /** The draws of the counts that are gone on from: "FAR". */
        const val FAR = 0x464152L

        /** The ways of [spoil]. */
        const val SPOILS = 8
        val MINUTE = TimeUnit.MINUTES.toMillis(1)
        val HOUR = TimeUnit.HOURS.toMillis(1)
        val DAY = TimeUnit.DAYS.toMillis(1)
        val APPS = listOf(null, 2000, 10_101, 10_102, 10_103)

        /** Zones far apart, with and without summer time, and offsets of 30 and 45 minutes. */
        val ZONES = listOf(
            "UTC", "Asia/Tehran", "Pacific/Kiritimati", "Etc/GMT+12", "Asia/Kathmandu", "America/New_York",
            "Australia/Lord_Howe", "Europe/Berlin",
        )
    }
}
