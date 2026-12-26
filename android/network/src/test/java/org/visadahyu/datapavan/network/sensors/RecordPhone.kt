package org.visadahyu.datapavan.network.sensors

import java.util.PriorityQueue
import java.util.Random
import org.visadahyu.datapavan.record.RecordedAccess

/**
 * Android's record as it is kept, for the made-up phones and for a run that is played again ([KeptRunsTest]): by each app and state its last access, put there
 * as that finishes; what runs shows in its place, so that of an app that begins again at once the access before is gone; and one operation by a count, however
 * many of an app's recordings it is for. [wall]: the wall clock at a time since the phone started; [uid], an app's.
 */
internal class RecordStore(private val sdk: Int, private val wall: (Long) -> Long, private val name: (String) -> String = { it }, private val uid: (String) -> Int) {
    private class Held(var began: Long, var beganElapsed: Long, val state: Int, var count: Int, val changed: Boolean)

    private val over = HashMap<String, HashMap<Int, RecordedAccess>>()
    private val runs = HashMap<String, HashMap<String, Held>>()
    private val state = HashMap<String, Int>()

    private fun stateOf(app: String) = state[app] ?: FIRST

    fun start(app: String, client: String, at: Long) {
        val held = runs.getOrPut(app) { HashMap() }
        held[client]?.let { it.count++; return }
        held[client] = Held(wall(at), at, stateOf(app), 1, changed = false)
    }

    fun finish(app: String, client: String, at: Long) {
        val held = runs[app]?.get(client) ?: return
        if (--held.count > 0) return
        runs.getValue(app).remove(client)
        put(app, held, at)
    }

    private fun put(app: String, held: Held, at: Long) {
        val length = (at - held.beganElapsed).takeUnless { sdk < 30 && (held.changed || it == 0L) }
        val access = if (sdk >= 30) access(app, held.state, held.began, held.began + (length ?: 0), length) else access(app, held.state, wall(at) - (length ?: 0), wall(at), length)
        over.getOrPut(app) { HashMap() }[held.state] = access
    }

    private fun access(app: String, state: Int, began: Long, ended: Long, length: Long?, runs: Boolean = false) =
        RecordedAccess(name(app), uid(app), state, if (app == "SYS") 1 else 8, began, ended, length, runs)

    fun changed(app: String, at: Long, to: Int) {
        if (stateOf(app) == to) return
        state[app] = to
        for ((client, held) in runs[app].orEmpty().toList()) {
            put(app, held, at)
            runs.getValue(app)[client] = Held(wall(at), at, to, held.count, changed = true)
        }
    }

    /** [app]'s own word that it used the sensor, at one moment. */
    fun noted(app: String, at: Long) {
        over.getOrPut(app) { HashMap() }[stateOf(app)] = access(app, stateOf(app), wall(at), wall(at), null).copy(noted = true)
    }

    /** The record at [at], by the phone's clock. */
    fun read(at: Long): Reading {
        val all = over.flatMap { (app, by) -> by.entries.map { (app to it.key) to it.value } }.toMap(HashMap())
        for ((app, held) in runs) for (one in held.values) {
            all[app to one.state] = access(app, one.state, one.began, maxOf(wall(at), one.began), at - one.beganElapsed, runs = true)
        }
        return Reading(all.values.toList(), wall(at), at)
    }

    companion object {
        const val FIRST = 200
    }
}

/**
 * A made-up phone for the tests of the rule that names an app from Android's record (ADR 0060, decision 4): apps that record and use
 * cameras, Android that gives one of them sound, writes its record and tells the log, each a little late. Written from AOSP by the audit of
 * BH3's design and brought here from its script; **far busier than a phone is, so no count of it says anything of a phone's share.**
 *
 * What of Android is in it: an access is kept by the app's state, one each, put there as it finishes, and a change of the state ends one and
 * begins another; all of the audio server's recordings of one app are one by a count; from Android 12 a recording's access ends as
 * Android silences it and begins anew with the sound, and `stopInput` ends it once more on 12 to 15; nothing is written of the system's own from
 * 11 nor of the source VOICE_DOWNLINK from 12, though the log sees both; from 12 a camera's access follows its stream, on 10 and 11 it runs
 * from the opening, and a native client of the system has none. On Android 10 an access that is over has its end alone, and no length once
 * the app's state changed in it; and **its list leaves out a recording that begins while another runs**, until Android next gives that one sound or takes it
 * away: the audio policy sends no configuration for it, and the list has only those with one [code: `AudioInputDescriptor.cpp`,
 * `updateClientRecordingConfiguration`, and `RecordingActivityMonitor.java`, `isActiveConfiguration`, android10-release; lab: both of its runs].
 */
internal class RecordPhone(private val random: Random, val sdk: Int, private val hazards: Set<Hazard>, private val log: Told) {
    enum class Hazard {
        /** An app comes to the front, and Android gives another sound. */
        FRONT,

        /** An accessibility service, which has sound beside any other. */
        ACCESSIBILITY,

        /** An app's state changes. */
        STATE,

        /** Android's own parts record too. */
        SYSTEM,

        /** A maker's recorder of the phone's downlink. */
        DOWNLINK,

        /** An app says of itself that it used it, for one moment. */
        NOTED,

        /** The clock is set while all this goes on; or it stood an hour ahead as an app used it, and was set back before. */
        CLOCK,
        CLOCK_BEFORE,

        /** The log's thread is behind by up to a second, and a reading takes its time. */
        BUSY,
        CAMERA,

        /** A camera is held open and idle, or never streams. */
        IDLE,
        NATIVE,

        /** One of the apps is another user's of the phone. */
        OTHER_USER,
    }

    /** One recording in Android's list. */
    data class Listed(val app: String, val source: Int, val silenced: Boolean)

    /** What hears of it: the log, on its own thread. Each is told the moment by the time since the phone started. */
    interface Told {
        fun listed(at: Long, recordings: Map<Int, Listed>)
        fun camera(at: Long, use: Int, app: String, inUse: Boolean)
    }

    private class Client(val app: String, val source: Int, val since: Long, val camera: String? = null, var on: Boolean = true, var silent: Boolean = false, var streams: Boolean = false, var listed: Boolean = true)
    private class Event(val at: Long, val order: Int, val what: () -> Unit)

    private val events = PriorityQueue<Event>(compareBy({ it.at }, { it.order }))
    private var order = 0
    private val steps = ArrayList<Pair<Long, Long>>()
    private val record = RecordStore(sdk, ::wall, uid = ::uid)
    private val clients = LinkedHashMap<Int, Client>()
    private val open = HashMap<String, Int>()
    private var front: String? = null
    private var told = 0L
    private var free = 0L
    private var now = 0L

    fun wall(at: Long) = WALL + at + steps.sumOf { (since, by) -> if (since <= at) by else 0 }

    private fun push(at: Long, what: () -> Unit) {
        events += Event(at, order++, what)
    }

    fun uid(app: String) = when (app) {
        "SYS" -> 1_000
        "C" -> if (Hazard.OTHER_USER in hazards) 1_010_003 else 10_003
        else -> 10_001 + (app[0] - 'A')
    }

    /** The record at [at], by the phone's clock. */
    fun read(at: Long): Reading = record.read(at)

    private fun start(app: String, client: String, at: Long) = record.start(app, client, at)
    private fun finish(app: String, client: String, at: Long) = record.finish(app, client, at)

    private fun writes(client: Client) = !(client.app == "SYS" && sdk >= 30) && !(client.source == Naming.VOICE_DOWNLINK && sdk >= 31)

    private fun arbitrate(at: Long) {
        val live = clients.values.filter { it.on && it.camera == null }
        fun beside(it: Client) = it.source != 1 || Hazard.ACCESSIBILITY in hazards && it.app == "C"
        val own = live.filterNot(::beside)
        val best = (own.filter { it.app == front }.ifEmpty { own }).maxByOrNull { it.since }?.app
        for (client in live) {
            val silent = !beside(client) && client.app != best
            if (silent == client.silent) continue
            client.silent = silent
            client.listed = true
            if (sdk >= 31 && writes(client)) if (silent) finish(client.app, "audio", at) else start(client.app, "audio", at)
        }
    }

    /** Android's word, on the log's thread, in order. */
    private fun post(at: Long, what: (Long) -> Unit) {
        told = maxOf(told, at + 1 + random.nextInt(6))
        push(told) {
            free = maxOf(free, now + if (Hazard.BUSY in hazards && random.nextInt(100) < 15) 50L + random.nextInt(850) else 0L)
            val at0 = free
            push(at0) { what(at0) }
        }
    }

    private fun tell(at: Long) {
        val listed = clients.filterValues { it.on && it.camera == null && it.listed }.mapValues { (_, it) -> Listed(it.app, it.source, it.silent) }
        post(at) { log.listed(it, listed) }
    }

    /** How long a reading takes, on a thread that is not the log's. */
    fun took(): Long = if (Hazard.BUSY in hazards) listOf(1L, 2L, 20L, 195L)[random.nextInt(4)] else 1L

    /** Runs [what] at [at], on the log's behalf. */
    fun later(at: Long, what: () -> Unit) = push(at, what)

    /** Every recording made, in Android's list or not: by whom, and from when until when. */
    val made = ArrayList<Triple<String, Long, Long>>()

    fun record(at: Long, n: Int, app: String, source: Int = 1, length: Long) {
        made += Triple(app, at, at + length)
        push(at) {
            val client = Client(app, source, at)
            val first = clients.values.none { it.on && it.camera == null }
            clients[n] = client
            if (writes(client)) start(app, "audio", at)
            arbitrate(at)
            if (sdk < WHOLE_LIST) client.listed = first
            tell(at)
        }
        push(at + length) {
            val client = clients.getValue(n)
            client.on = false
            arbitrate(at + length)
            if (writes(client) && (!client.silent || sdk in 29..34)) finish(app, "audio", at + length)
            tell(at + length)
        }
    }

    /** Camera [camera] from [at] for [length], with its [streams], each from and until. */
    fun camera(at: Long, n: Int, app: String, camera: String, length: Long, streams: List<Pair<Long, Long>>) {
        push(at) {
            open.remove(camera)?.let { cameraClosed(it, at) }
            open[camera] = n
            clients[n] = Client(app, 0, at, camera)
            post(at) { log.camera(it, n, app, inUse = true) }
            if (sdk < 31) {
                if (app != NATIVE) start(app, "camera$n", at)
            } else {
                for ((from, until) in streams) {
                    push(maxOf(from, at)) { streams(n, true) }
                    push(maxOf(until, at)) { streams(n, false) }
                }
            }
            push(at + length) { cameraClosed(n, now) }
        }
    }

    private fun streams(n: Int, on: Boolean) {
        val client = clients.getValue(n)
        if (!client.on || client.streams == on) return
        client.streams = on
        if (on) start(client.app, "camera", now) else finish(client.app, "camera", now)
    }

    private fun cameraClosed(n: Int, at: Long) {
        val client = clients.getValue(n)
        if (!client.on) return
        streams(n, false)
        client.on = false
        if (open[client.camera] == n) open.remove(client.camera)
        if (sdk < 31 && client.app != NATIVE) finish(client.app, "camera$n", at)
        post(at) { log.camera(it, n, client.app, inUse = false) }
    }

    fun clock(at: Long, by: Long) = push(at) { steps += at to by }

    fun state(at: Long, app: String, to: Int) = push(at) { record.changed(app, at, to) }

    fun front(at: Long, app: String) = push(at) {
        front = app
        arbitrate(at)
        tell(at)
    }

    /** [app]'s own word that it used the sensor, at one moment. */
    fun noted(at: Long, app: String) = push(at) { record.noted(app, at) }

    /** A use by [app] that the log never saw, for [length]. */
    fun before(at: Long, app: String, length: Long) {
        push(at) { start(app, "before", at) }
        push(at + length) { finish(app, "before", at + length) }
    }

    fun run() {
        while (true) {
            val next = events.poll() ?: return
            now = next.at
            next.what()
        }
    }

    private fun between(from: Long, until: Long) = from + (random.nextDouble() * (until - from)).toLong()
    private fun chance(percent: Int) = random.nextInt(100) < percent
    private fun <T> any(vararg of: T) = of[random.nextInt(of.size)]

    /** A script by chance, of one to four uses by two or three apps, close to one another. */
    fun script() {
        val apps = listOf("A", "B", "C").take(any(2, 3, 3))
        val before = Hazard.CLOCK_BEFORE in hazards
        val edges = ArrayList<Long>()
        for (n in 1..1 + random.nextInt(4)) {
            val at = maxOf(if (before) 6_000 else 0, any(0L, 20_000L, 40_000L) + any(between(-1_500, 1_500), between(-9_000, 9_000)) + 10_000)
            val length = any(between(100, 1_500), between(1_500, 20_000), between(1_500, 60_000))
            edges += listOf(at, at + length)
            var app = any(*apps.toTypedArray())
            if (Hazard.CAMERA !in hazards) {
                val system = Hazard.SYSTEM in hazards && chance(30)
                val downlink = !system && Hazard.DOWNLINK in hazards && chance(30)
                record(at, n, if (system) "SYS" else app, if (downlink) Naming.VOICE_DOWNLINK else 1, length)
                continue
            }
            val streams = ArrayList<Pair<Long, Long>>()
            if (Hazard.NATIVE in hazards && chance(30)) {
                app = NATIVE
            } else if (Hazard.IDLE !in hazards || !chance(30)) {
                var from = at + between(48, 678)
                while (from < at + length) {
                    val until = if (Hazard.IDLE in hazards) any(at + length, minOf(at + length, from + between(200, 15_000))) else at + length
                    streams += from to until
                    from = until + between(200, 9_000)
                }
            }
            camera(at, n, app, any("0", "1"), length, streams)
        }
        fun any(percent: Int, hazard: Hazard, what: () -> Unit) = repeat(if (hazard in hazards) 3 else 0) { if (chance(percent)) what() }
        for (app in apps) {
            any(50, Hazard.STATE) { state(between(1_000, 90_000), app, any(200, 400, 700)) }
            any(50, Hazard.FRONT) { front(between(1_000, 90_000), app) }
            any(17, Hazard.NOTED) { noted(maxOf(0, edges[random.nextInt(edges.size)] + between(-900, 900)), app) }
        }
        if (Hazard.CLOCK in hazards && chance(70)) clock(between(0, 90_000), any(-1, 1) * any(800L, 5_000L, 30_000L, 3_600_000L))
        if (before) {
            clock(100, 3_600_000)
            before(200, any(*apps.toTypedArray()), 3_000)
            clock(5_000, any(-30_000L, -3_600_000L))
        }
    }

    companion object {
        const val WALL = 1_797_000_000_000L

        /** The first version whose list has every recording, for the tests, apart from the product's own word for it. */
        const val WHOLE_LIST = 30
        /** A client of Android's own, such as a maker's face unlock: the log sees its camera, and the record has nothing of it. */
        const val NATIVE = "NATIVE"
    }
}
