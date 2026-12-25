package org.visadahyu.datapavan.network

import android.content.Context
import java.io.PrintWriter
import org.visadahyu.datapavan.network.sensors.Pieces
import org.visadahyu.datapavan.network.sensors.SensorPhone

/**
 * Release builds have no observer of BH2's spike, nor BH3's reading of Android's record of use: it registers nothing and
 * reads nothing. The debug build's SensorSpike and OpsSpike are in src/debug, and the release APK check refuses their
 * names (app/build.gradle.kts, absentNames).
 */
internal object SensorSpike {
    const val PREFIX = "sensor-"

    @Suppress("UNUSED_PARAMETER")
    fun dump(context: Context, args: List<String>, writer: PrintWriter) = Unit

    fun stop() = Unit

    /** The phone as it is, by its own clocks. */
    fun phone(phone: SensorPhone): SensorPhone = phone

    /** Nobody hears the pieces of the sensor log, which holds none itself. */
    fun pieces(): Pieces? = null
}
