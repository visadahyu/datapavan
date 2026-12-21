package org.visadahyu.datapavan.network

import android.content.Context
import java.io.PrintWriter

/**
 * Release builds have no observer of BH2's spike: it registers nothing and reads nothing. The debug build's SensorSpike
 * is in src/debug, and the release APK check refuses its names (app/build.gradle.kts, absentNames).
 */
internal object SensorSpike {
    const val PREFIX = "sensor-"

    @Suppress("UNUSED_PARAMETER")
    fun dump(context: Context, args: List<String>, writer: PrintWriter) = Unit

    fun stop() = Unit
}
