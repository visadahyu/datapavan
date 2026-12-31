package org.visadahyu.datapavan.network.internet

import java.util.concurrent.ConcurrentHashMap
import org.visadahyu.datapavan.network.internet.InternetChoice.Use

/**
 * Apps installed from now on (ADR 0070): which of the installed apps are new, and what each starts with. Pure functions over what the phone says; [NewAppsPhone] reads it,
 * and [InternetSettings] keeps it.
 */
internal object NewApps {
    /**
     * A package that asks for the internet permission, by its first install time [since], which an update keeps and a new installation does not. One that is not [here] now, archived or removed with its
     * data kept, is taken by its name: it comes back as the app it was. One that came with the [phone] is no app that its user installed.
     */
    data class Installed(val name: String, val uid: Int, val since: Long, val here: Boolean = true, val phone: Boolean = false)

    /** Why an app stands among the new ones that the user has not looked at yet. */
    enum class Why(val word: String) {
        /** It got the choice for new apps. */
        LIMITED("limited"),

        /** It came while the VPN was off and was opened since, so that nothing was taken from it (decision 3 (d)). */
        OPENED("opened"),
    }

    /** The apps that are new, and the names and times to keep from now on, whole. */
    data class Found(val new: List<Installed>, val keep: Map<String, Long>)

    /** The time kept of an app that is not here now: whenever it comes back, it is not new. */
    const val AWAY = 0L

    /**
     * Which of the [installed] are new beside those [kept], null where none were: then all are taken as they are, and nothing is new. Never one that came with the phone, one that is not here, one of
     * Android's own parts, or one that shares its UID with an app that is not new, since Android names a connection by the UID alone. An older app whose update asks for the internet for the first time
     * was not among those kept, and is new. Where more than a third of the apps have another time at once, it is Android that wrote its records anew, as an update of the system may, and nobody who
     * installed them: all are taken as they are.
     */
    fun find(kept: Map<String, Long>?, installed: List<Installed>): Found {
        val keep = installed.associate { it.name to if (it.here) it.since else AWAY }
        if (kept == null || installed.count { moved(kept[it.name], it) } > maxOf(FEW, kept.size / 3)) return Found(emptyList(), keep)
        fun old(app: Installed) = app.name in kept && !moved(kept[app.name], app)
        val old = installed.filter(::old).mapTo(HashSet()) { it.uid }
        return Found(installed.filter { it.here && !it.phone && !old(it) && it.uid !in old && isApp(it.uid) }, keep)
    }

    /** Whether [app] was installed again since it was kept with the time [then]. */
    private fun moved(then: Long?, app: Installed): Boolean = then != null && then != AWAY && app.here && then != app.since

    /** Up to so many apps may have been installed again between two readings on any phone. */
    private const val FEW = 5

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

    /** Whether [uid] is an app's: Android's own parts have the UIDs below 10,000 (`Process.FIRST_APPLICATION_UID`), in each user's hundred thousand. */
    fun isApp(uid: Int): Boolean = uid % USER >= FIRST_APP

    private const val FIRST_APP = 10_000
    private const val USER = 100_000

    /** Who asks, by a [Reading]. */
    enum class Who {
        /** An app that is known, or a part of Android itself, which is in no list of packages: its way is decided as ever. */
        KNOWN,

        /** A new app that is limited, at its first try. */
        FIRST_TRY,

        /** An app that came since the apps were read, or that asks for the internet since then: refused until they are read again. */
        CAME_SINCE,
    }

    /**
     * What the running tunnel knows of the apps since it last read them, while a setting for new ones stands (decision 4): the [uids] of those that ask for the internet, and of the new ones that are
     * limited those that [waiting] for their first try. The engine is told of the first without the second, so that it asks about both a new app's first flow and one of an app that came since.
     * Read and changed by the engine's threads.
     */
    class Reading(val uids: Set<Int>, waiting: Set<Int>) {
        private val waiting: MutableSet<Int> = ConcurrentHashMap.newKeySet<Int>().apply { addAll(waiting) }

        /** The UIDs that the engine needs to ask nobody about. */
        fun known(): IntArray = uids.filter { it !in waiting }.toIntArray()

        /** Who [uid] is; [Who.FIRST_TRY] once. */
        fun who(uid: Int): Who = when {
            waiting.remove(uid) -> Who.FIRST_TRY
            isApp(uid) && uid !in uids -> Who.CAME_SINCE
            else -> Who.KNOWN
        }

        /** The new apps that have not tried yet. */
        fun waits(): Set<Int> = waiting.toSet()
    }

    /**
     * What becomes of the notice of the new apps that tried (decision 6), where [before] of them stood at the last word of it and [tried] do now: shown anew only as one more tried, so that one that the
     * user swiped away does not come back at each change of network; its number brought down in silence while it stands; and taken away with the last of them.
     */
    enum class Notice { SHOW, LOWER, TAKE_AWAY, LEAVE }

    fun notice(before: Int, tried: Int): Notice = when {
        tried > before -> Notice.SHOW
        tried == before -> Notice.LEAVE
        tried == 0 -> Notice.TAKE_AWAY
        else -> Notice.LOWER
    }
}
