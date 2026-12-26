package org.visadahyu.datapavan.network.sensors

import org.visadahyu.datapavan.record.RecordedAccess

/** Android's record beside a [SensorBench]: each recording and camera by the app it is of, an access from its beginning, or its sound, to its end. */
internal class BenchRecord(private val phone: SensorBench, private val app: (Any) -> String) {
    private class Runs(val began: Long, val since: Long, var count: Int)

    private val over = HashMap<Pair<SensorKind, String>, RecordedAccess>()
    private val runs = HashMap<Pair<SensorKind, String>, Runs>()
    private var writing = emptySet<Int>()
    private val streams = HashMap<String, Long>()

    init {
        phone.namedNow = phone.namedNow.copy(record = true)
        phone.recorded = { kind -> Reading(read(kind), phone.wall, phone.elapsed) }
        phone.slow = 5
    }

    /** Android lists [listed] now: the record follows, and the log is told. */
    fun recordings(listed: List<SensorLog.Recording>) {
        heard(listed)
        phone.recordings(*listed.toTypedArray())
    }

    /** The record alone follows. */
    fun heard(listed: List<SensorLog.Recording>) {
        val now = listed.filter { !it.silenced || phone.sdk < Naming.SOUND_ONLY }.map { it.audioSession }.toSet()
        for (one in writing - now) ends(SensorKind.MICROPHONE, app(one))
        for (one in now - writing) begins(SensorKind.MICROPHONE, app(one))
        writing = now
    }

    /** A camera's stream begins 0.3 s after its opening. */
    fun camera(id: String, inUse: Boolean) {
        if (inUse) streams[id] = phone.elapsed else streams.remove(id)?.let { if (phone.elapsed - it > STREAMS_MS) over[SensorKind.CAMERA to app(id)] = access(SensorKind.CAMERA, app(id), it + STREAMS_MS) }
        phone.camera(id, inUse)
    }

    private fun begins(kind: SensorKind, app: String) {
        runs[kind to app]?.let { it.count++; return }
        runs[kind to app] = Runs(phone.wall, phone.elapsed, 1)
    }

    private fun ends(kind: SensorKind, app: String) {
        val one = runs.getValue(kind to app)
        if (--one.count > 0) return
        runs.remove(kind to app)
        over[kind to app] = access(kind, app, one.since)
    }

    private fun access(kind: SensorKind, app: String, since: Long, runs: Boolean = false) =
        RecordedAccess(app, 10_000 + (app + kind).hashCode().mod(5_000), 200, 8, phone.wall - (phone.elapsed - since), phone.wall, phone.elapsed - since, runs)

    private fun read(kind: SensorKind): List<RecordedAccess> {
        val all = HashMap(over)
        for ((key, one) in runs) all[key] = access(key.first, key.second, one.since, runs = true)
        for ((id, at) in streams) if (phone.elapsed - at > STREAMS_MS) all[SensorKind.CAMERA to app(id)] = access(SensorKind.CAMERA, app(id), at + STREAMS_MS, runs = true)
        return all.filterKeys { it.first == kind }.values.toList()
    }

    private companion object {
        const val STREAMS_MS = 300L
    }
}
