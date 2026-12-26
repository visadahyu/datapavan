package org.visadahyu.datapavan.network.sensorspike

import android.content.Context
import java.time.LocalDate
import java.time.ZoneId
import org.visadahyu.datapavan.network.log.ConnectionLog
import org.visadahyu.datapavan.network.log.HeldRow
import org.visadahyu.datapavan.network.log.HeldRows
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Moment
import org.visadahyu.datapavan.network.sensors.Reading
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.RecordRead
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorPhone
import org.visadahyu.datapavan.network.sensors.SensorUse.Silence

/**
 * Debug builds only: [phone], whose clocks the lab can set on for the sensor log alone, by the time since the phone started and by the
 * wall clock alike, so that an hour after a call and a day after a use come within a run (`sensor-ahead`, lab/sensor-log/run.sh).
 * Everything else is Android's own.
 */
internal class AheadPhone(private val phone: SensorPhone) : SensorPhone by phone {
    @Volatile
    var ahead = 0L
        set(value) {
            steps = steps + (System.currentTimeMillis() to value - field)
            field = value
        }

    /** When the clocks were set on, by Android's own, and by how much: Android's record knows nothing of it, so its times are set on alike. */
    @Volatile
    private var steps = emptyList<Pair<Long, Long>>()

    private fun ahead(at: Long) = at + steps.sumOf { (since, by) -> if (since <= at) by else 0 }

    override fun record(kind: SensorKind, then: (RecordRead) -> Unit) = phone.record(kind) { read ->
        then(
            if (read !is Reading) read else Reading(
                read.accesses.map { it.copy(began = ahead(it.began), ended = ahead(it.ended)) }, read.wall(read.elapsed) + ahead, read.elapsed + ahead,
            ),
        )
    }

    private fun Moment.ahead() = ahead.let { copy(wall = wall + it, elapsed = elapsed + it) }

    override fun moment() = phone.moment().ahead()
    override fun times() = phone.times().ahead()
}

/**
 * Debug builds only: a made-up day of the sealed history, two days ago, for the check of the page that shows a kept day (check_pages.py,
 * `kept`): three uses with their times, two of them cut at midnight, and the day's one record with its two groups. Its apps are the
 * project's own names, on no phone.
 */
internal object MadeDay {
    private fun apps(vararg apps: Pair<String, Reason?>) =
        Inferred(Basis.EVENTS, apps.map { (name, why) -> Candidate("org.visadahyu.datapavan.made.$name", setOfNotNull(why), granted = true) })

    fun of(day: Long, zone: ZoneId): List<HeldRow> {
        val midnight = LocalDate.ofEpochDay(day).atStartOfDay(zone).toInstant().toEpochMilli()
        val next = LocalDate.ofEpochDay(day + 1).atStartOfDay(zone).toInstant().toEpochMilli()
        fun side(at: Long, midnight: Boolean = false) = if (midnight) SensorRecord.Side(at, null) else SensorRecord.Side(at, Edge.SENSOR, interactive = false, locked = true)
        fun use(from: SensorRecord.Side, to: SensorRecord.Side, silence: Silence) =
            SensorRecord.Session(SensorKind.MICROPHONE, 1, null, from, to, silence, apps("recorder" to Reason.SERVICE_OF_SENSOR, "assistant" to Reason.ASSISTANT))
        val record = SensorRecord.Day(
            2, 18, 0, 0, 0,
            listOf(SensorRecord.Touched(SensorKind.MICROPHONE, 60, 0, 0, apps("recorder" to null, "assistant" to Reason.ASSISTANT))),
            listOf(SensorRecord.Running(SensorKind.MICROPHONE, apps("assistant" to Reason.ASSISTANT))),
        )
        return listOf(
            use(side(midnight, midnight = true), side(midnight + HOUR), Silence.NEVER),
            use(side(midnight + 10 * HOUR), side(midnight + 10 * HOUR + HOUR / 3), Silence.THROUGHOUT),
            use(side(next - HOUR), side(next, midnight = true), Silence.NEVER),
        ).map { HeldRow(day, it.bytes()) } + HeldRow(day, record.bytes(), ofWholeDay = true)
    }

    /** Seals it into the log, as the rows of a sensor log that ended would be, and returns how many rows it is. */
    fun seal(context: Context): Pair<Long, Int> {
        val log = ConnectionLog.of(context)
        val day = log.today() - 2
        val rows = of(day, ZoneId.systemDefault())
        log.last(object : HeldRows {
            override fun due() = rows
            override fun written() = Unit
            override fun forget() = Unit
        })
        return day to rows.size
    }

    private const val HOUR = 3_600_000L
}
