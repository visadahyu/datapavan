package org.visadahyu.datapavan.network

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.visadahyu.datapavan.safety.Stores

/**
 * The apps the user left out of the network part's tunnel (ADR 0041, decision 2): when an app does not work with
 * the network part, or refuses to run while a VPN is on, it goes to the internet directly. Android then does not
 * give it the VPN as its network, and the network part neither sees nor records its connections. The network part
 * itself is never left out: its engine needs it inside its own tunnel (ADR 0012).
 */
class LeftOut private constructor(private val prefs: SharedPreferences, private val self: String) {
    /** The packages left out, the network part's own never among them. */
    var apps: Set<String>
        get() = prefs.getStringSet(APPS, emptySet()).orEmpty() - self
        set(value) = prefs.edit { putStringSet(APPS, value - self) }

    companion object {
        private const val APPS = "apps"

        /**
         * ADR 0047's wipe (decision 7): every app left out, on the disk, through the preferences; a copy [Frozen] took for
         * the running tunnel stays until it stops.
         */
        fun wipeDisk(context: Context) {
            val prefs = context.applicationContext.getSharedPreferences(Stores.LEFT_OUT.name, Context.MODE_PRIVATE)
            if (prefs.all.isNotEmpty()) prefs.edit(commit = true) { clear() }
        }

        /** The apps left out: after a wipe while the tunnel runs, as they were ([Frozen]) until it stops. */
        fun of(context: Context) =
            over(context.applicationContext.getSharedPreferences(Stores.LEFT_OUT.name, Context.MODE_PRIVATE), context.packageName)

        /** The same over [disk], for the JVM tests too. */
        internal fun over(disk: SharedPreferences, self: String = "") = LeftOut(Frozen.leftOut ?: disk, self)
    }
}
