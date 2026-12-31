package org.visadahyu.datapavan.network.internet

import java.util.concurrent.ConcurrentHashMap
import org.visadahyu.datapavan.network.internet.InternetChoice.Use

/**
 * Apps installed from now on (ADR 0070): which of the installed apps are new, and what each starts with. Pure functions over what the phone says; [NewAppsPhone] reads it,
 * and [InternetSettings] keeps it.
 */
internal object NewApps {
    /** A package that asks for the internet permission, by its first install time [since], which an update keeps and a new installation does not. */
    data class Installed(val name: String, val uid: Int, val since: Long)

    /** Why an app stands among the new ones that the user has not looked at yet. */
    enum class Why(val word: String) {
        /** It got the choice for new apps. */
        LIMITED("limited"),

        /** It came while the VPN was off and was opened since, so that nothing was taken from it (decision 3 (d)). */
        OPENED("opened"),
    }

    /** The apps that are new, and the names and times to keep from now on, whole. */
    data class Found(val new: List<Installed>, val keep: Map<String, Long>)

    /**
     * Which of the [installed] are new beside those [kept], null where none were: then all are taken as they are, and nothing is new. Never one of [never], one of Android's own
     * parts, or one that shares its UID with an app that is not new, since Android names a connection by the UID alone. An older app whose update asks for the internet for the first time was not
     * among those kept, and is new.
     */
    fun find(kept: Map<String, Long>?, installed: List<Installed>, never: Set<String>): Found {
        val keep = installed.associate { it.name to it.since }
        if (kept == null) return Found(emptyList(), keep)
        fun old(app: Installed) = kept[app.name] == app.since
        val old = installed.filter(::old).mapTo(HashSet()) { it.uid }
        return Found(installed.filter { !old(it) && it.uid !in old && it.uid % USER >= FIRST_APP && it.name !in never }, keep)
    }

    /** What a new app starts with: the [setting], or the choice kept from [before] it was removed where that is as strict; the kinds of network it was kept off hold either way. */
    fun start(setting: Use, before: InternetChoice?): InternetChoice = when {
        before == null -> InternetChoice(setting)
        before.plain().use >= setting -> before.plain()
        else -> InternetChoice(setting, before.offWifi, before.offMobile).plain()
    }

    fun line(app: Map.Entry<String, Long>): String = "${app.key}\t${app.value}"

    /** The names and times in [lines]; null where there are none, which says that none were kept yet: a phone has always some. */
    fun read(lines: Set<String>): Map<String, Long>? = lines.mapNotNull { line ->
        val parts = line.split('\t')
        val since = parts.getOrNull(1)?.toLongOrNull()
        if (parts.size == 2 && parts[0].isNotEmpty() && since != null) parts[0] to since else null
    }.toMap().ifEmpty { null }

    /** Android's own parts have the UIDs below this one (`Process.FIRST_APPLICATION_UID`), in each user's hundred thousand. */
    private const val FIRST_APP = 10_000
    private const val USER = 100_000

    /**
     * What the running tunnel knows of the apps since it last read them, while a setting for new ones stands (decision 4): every [uids] it read, and of the new ones that are limited
     * those that [waiting] for their first try. The engine is told of the first without the second, so that it asks about both a new app's first flow and one of an app that came since.
     * Read and changed by the engine's threads.
     */
    class Reading(val uids: Set<Int>, waiting: Set<Int>) {
        private val waiting: MutableSet<Int> = ConcurrentHashMap.newKeySet<Int>().apply { addAll(waiting) }

        /** The UIDs that the engine needs to ask nobody about. */
        fun known(): IntArray = uids.filter { it !in waiting }.toIntArray()

        /** Whether this is the first try of the new app [uid]: true once. */
        fun firstTry(uid: Int): Boolean = waiting.remove(uid)

        /** The new apps that have not tried yet. */
        fun waits(): Set<Int> = waiting.toSet()
    }
}
