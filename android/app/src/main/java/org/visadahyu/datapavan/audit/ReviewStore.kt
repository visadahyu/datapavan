package org.visadahyu.datapavan.audit

import android.content.Context
import androidx.core.content.edit
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * Remembers, in app-private storage, which sensor access the user had when they reviewed an app.
 * Nothing leaves the phone, and backups exclude this file like all of Datapavan's data. With ADR 0047's profile on it
 * is held in memory alone ([SessionMemory]), and the preferences are not written.
 */
class ReviewStore(private val context: Context) {
    private val prefs = context.getSharedPreferences(Stores.SENSOR_REVIEW.name, Context.MODE_PRIVATE)

    fun all(): Map<String, Set<Sensor>> {
        val stored: Map<String, String> = if (Profile.on(context)) {
            HashMap(SessionMemory.reviews)
        } else {
            prefs.all.mapNotNull { (pkg, value) -> (value as? String)?.let { pkg to it } }.toMap()
        }
        return stored.mapValues { (_, value) -> decode(value) }
    }

    fun markReviewed(packageName: String, sensors: Set<Sensor>) {
        val value = sensors.joinToString(",") { it.name }
        if (Profile.on(context)) SessionMemory.reviews[packageName] = value else prefs.edit { putString(packageName, value) }
    }

    fun clear(packageName: String) {
        if (Profile.on(context)) SessionMemory.reviews.remove(packageName) else prefs.edit { remove(packageName) }
    }

    /**
     * Forgets every review on the disk, through the preferences, so that their copy in memory writes nothing back: as
     * turning the profile on and a wipe do. The wipe's sweep deletes the file.
     */
    fun forgetDisk() {
        if (prefs.all.isNotEmpty()) prefs.edit(commit = true) { clear() }
        context.deleteSharedPreferences(Stores.SENSOR_REVIEW.name)
    }

    private fun decode(value: String): Set<Sensor> =
        value.split(',').mapNotNull { name -> Sensor.entries.firstOrNull { it.name == name } }.toSet()
}
