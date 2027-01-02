package org.visadahyu.datapavan.network

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.provider.Settings
import java.util.concurrent.Executor

/**
 * Android's own setting of Private DNS, one for the whole phone. Android 10 to 17 let every app read its keys: up to Android 11 nothing
 * is asked of who reads a global setting, and from 12 on each is marked `@Readable` for every target (AOSP's `Settings.java`, at each
 * version's release tag). No public name of the keys exists, so they stand here as text.
 */
internal object PrivateDnsSetting {
    private const val MODE = "private_dns_mode"
    private const val DEFAULT_MODE = "private_dns_default_mode"
    private const val SPECIFIER = "private_dns_specifier"

    /**
     * The setting now, or null where this phone does not let it be read: [PrivateDns.of] then goes by the networks' properties. Nothing is
     * logged, neither the refusal nor the name. Asks Android's settings provider, so off the main thread.
     */
    fun read(context: Context): PrivateDns.Setting? = read { Settings.Global.getString(context.contentResolver, it) }

    /** The same, by what [value] says of each key. */
    internal fun read(value: (String) -> String?): PrivateDns.Setting? = try {
        PrivateDns.Setting.of(value(MODE), value(DEFAULT_MODE), value(SPECIFIER))
    } catch (e: RuntimeException) {
        // A SecurityException, or what else a maker's settings provider throws to the app that asks.
        null
    }

    /** Has [changed] run on [handler] at each change of a key, as Android's own `ConnectivityService` hears them; ended by what it returns. */
    fun follow(context: Context, handler: Handler, changed: () -> Unit): () -> Unit {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) = changed()
        }
        try {
            for (key in listOf(MODE, DEFAULT_MODE, SPECIFIER)) resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        } catch (e: SecurityException) {
            // Not told of a change then: it is read again at each change of a network's properties ([PrivateDnsWatch.look]).
        }
        return { resolver.unregisterContentObserver(observer) }
    }
}

/**
 * The setting while the tunnel runs, one object a run. It is [read] on [reader], one reading at a time and in order; [main] hears only of the
 * first one and of a change, and [changed] runs there. All else is the main thread's.
 */
internal class PrivateDnsWatch(
    private val read: () -> PrivateDns.Setting?,
    private val reader: Executor,
    private val main: Executor,
    private val changed: () -> Unit,
) {
    /** A reading: its [setting] is null where the setting could not be read. */
    class Reading(val setting: PrivateDns.Setting?)

    /** The last reading, null until the first has come, and after [end]. */
    var last: Reading? = null
        private set

    private var ended = false

    /** What was handed to [main] last; [reader]'s alone. */
    private var handed: Reading? = null

    /**
     * Reads the setting again. Asked at the start, as Android says that it changed, and as a network's properties change: Android tells an
     * app in the background of a changed setting ten seconds late (`ContentService`, Android 11 and later).
     */
    fun look() {
        if (ended) return
        reader.execute {
            val now = read()
            if (handed.let { it != null && it.setting == now }) return@execute
            val reading = Reading(now)
            handed = reading
            main.execute {
                if (!ended) {
                    last = reading
                    changed()
                }
            }
        }
    }

    fun end() {
        ended = true
        last = null
    }
}
