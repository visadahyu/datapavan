package org.visadahyu.datapavan.network.summary

import android.content.Context
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.activity.Told
import org.visadahyu.datapavan.network.sensors.ScreenOffLine

/**
 * The words of the sensor log's line ([ScreenOffLine]; ADR 0060, decision 3), in the summary and in "Now" alike: how long the screen was off,
 * always, since an unlock before may have taken a part of the night; and up to how long the microphone and a camera were in use.
 */
internal object SensorLine {
    /** Null where neither was: never that they were not in use, since the log may have begun late, or Android told it nothing. */
    fun of(line: ScreenOffLine): Say? = when {
        line.microphone > 0 && line.camera > 0 -> Say(R.string.summary_sensors_both, span(line.minutes), span(line.microphone), span(line.camera))
        line.microphone > 0 -> Say(R.string.summary_sensors_microphone, span(line.minutes), span(line.microphone))
        line.camera > 0 -> Say(R.string.summary_sensors_camera, span(line.minutes), span(line.camera))
        else -> null
    }

    /** What the line leaves out, in the same words whether there was a call or not. */
    val calls = Say(R.string.summary_sensors_calls)

    /** "5 min", "8 h", "8 h 5 min". */
    fun span(minutes: Int): Say {
        val (hours, rest) = minutes / 60 to minutes % 60
        return when {
            hours == 0 -> Say(R.string.summary_minutes, Told.Number(rest))
            rest == 0 -> Say(R.string.summary_hours, Told.Number(hours))
            else -> Say(R.string.summary_hours_minutes, Told.Number(hours), Told.Number(rest))
        }
    }

    fun text(context: Context, say: Say): String {
        val with = say.with.map<Told, Any> { if (it is Say) text(context, it) else (it as Told.Number).of }.toTypedArray()
        val many = say.many ?: return context.getString(say.words, *with)
        return context.resources.getQuantityString(many, with.first() as Int, *with)
    }
}
