package org.visadahyu.datapavan.network.internet

import org.visadahyu.datapavan.network.blocking.Allowances

/**
 * What the user chose for one app's internet (ADR 0067, decision 1): [use], and the kinds of network it is kept off.
 * An app with no choice has none kept: [ALLOWED].
 */
data class InternetChoice(val use: Use = Use.ALWAYS, val offWifi: Boolean = false, val offMobile: Boolean = false, val whileShown: Boolean = false) {
    enum class Use(val word: String) {
        /** "Internet allowed". */
        ALWAYS("always"),

        /** "Internet only while you use it". */
        IN_USE("in-use"),

        /** "No internet". */
        NEVER("never"),
    }

    /** Whether the engine has anything to refuse for it. */
    val cuts: Boolean get() = use != Use.ALWAYS || offWifi || offMobile

    /**
     * The same choice with nothing in it that says a thing twice: kept off both kinds of network is "No internet", and
     * what stands under a choice that is not made any more goes with it.
     */
    fun plain(): InternetChoice = when {
        use == Use.NEVER || offWifi && offMobile -> NONE
        use == Use.ALWAYS -> copy(whileShown = false)
        else -> this
    }

    companion object {
        val ALLOWED = InternetChoice()
        val NONE = InternetChoice(Use.NEVER)
    }
}

/**
 * The choices of every app, by package and never by UID, which an app gets anew when it is installed again (ADR 0067, decision 7), as
 * lines of text for the store: `package TAB use TAB flags`. A line that is not one is no choice, and the app it named is told
 * by [unread], so that a choice lost to a fault is never read as "allowed" in silence.
 */
object InternetChoices {
    private const val OFF_WIFI = 'w'
    private const val OFF_MOBILE = 'm'
    private const val WHILE_SHOWN = 's'

    fun line(packageName: String, choice: InternetChoice): String = with(choice.plain()) {
        val flags = buildString {
            if (offWifi) append(OFF_WIFI)
            if (offMobile) append(OFF_MOBILE)
            if (whileShown) append(WHILE_SHOWN)
        }
        "$packageName\t${use.word}\t$flags"
    }

    /** The choices in [lines]; those that cut nothing are left out. */
    fun read(lines: Set<String>): Map<String, InternetChoice> = lines.mapNotNull(::parse).filter { it.second.cuts }.toMap()

    /** How many of [lines] are no choice at all. */
    fun unread(lines: Set<String>): Int = lines.count { parse(it) == null }

    private fun parse(line: String): Pair<String, InternetChoice>? {
        val parts = line.split('\t')
        if (parts.size != 3 || parts[0].isEmpty() || parts[2].any { it !in "$OFF_WIFI$OFF_MOBILE$WHILE_SHOWN" }) return null
        val use = InternetChoice.Use.entries.firstOrNull { it.word == parts[1] } ?: return null
        return parts[0] to InternetChoice(use, OFF_WIFI in parts[2], OFF_MOBILE in parts[2], WHILE_SHOWN in parts[2]).plain()
    }

    /**
     * The choice that holds for a UID whose packages chose [choices]: the strictest of each part, since Android tells whose a
     * connection is by the UID alone, and a cut the user set on one of them must hold.
     */
    fun together(choices: Collection<InternetChoice>): InternetChoice = choices.map { it.plain() }.fold(InternetChoice.ALLOWED) { all, one ->
        InternetChoice(
            use = maxOf(all.use, one.use),
            offWifi = all.offWifi || one.offWifi,
            offMobile = all.offMobile || one.offMobile,
            // The notification lets it through only where every package that is kept to its use has the switch on.
            whileShown = listOf(all, one).filter { it.use == InternetChoice.Use.IN_USE }.let { kept -> kept.isNotEmpty() && kept.all { it.whileShown } },
        )
    }.plain()
}

/**
 * The text the engine is handed the choices in ([org.visadahyu.datapavan.network.Engine.nativeInternet]), whole each time: `unnamed 1` while what
 * Android names no app for is refused; `paced 1` on a phone where each question to Android costs a descriptor, so that an app that is refused again and again gets its
 * resets later and later; `network KIND HANDLE`, the network beneath; then a line for each UID that is cut, `cut UID KINDS LEFT`: KINDS the sum of 1 for Wi-Fi and every other
 * network but mobile data, 2 for mobile data, 4 for "only while you use it"; LEFT the milliseconds left of "Allow for an hour", 0 for none.
 */
object InternetHandover {
    const val WIFI = 1
    const val MOBILE = 2
    const val IN_USE = 4

    fun kinds(choice: InternetChoice): Int = with(choice.plain()) {
        when (use) {
            InternetChoice.Use.NEVER -> WIFI + MOBILE
            else -> (if (offWifi) WIFI else 0) + (if (offMobile) MOBILE else 0) + (if (use == InternetChoice.Use.IN_USE) IN_USE else 0)
        }
    }

    /**
     * What the engine must know of the phone: whether Android is still asked whose a connection is ([named]), whether each question costs it a
     * descriptor ([paced]), and the network beneath, its [kind] (0 none known, 1 Wi-Fi, 2 Ethernet, 3 mobile data, 4 other) and its [handle]; and whether the
     * user lets through what Android names no app for ([unnamedLet]); and whether apps installed from now on are limited ([new], ADR 0070).
     */
    data class Phone(
        val named: Boolean = true, val paced: Boolean = false, val kind: Int = 0, val handle: Long = 0, val unnamedLet: Boolean = false, val new: Boolean = false,
    )

    /**
     * Android's UID "nobody", which no app has and no process runs under: handed as cut while new apps are limited, beside those that are, so that the engine asks whose a connection is before it dials,
     * and refuses what has no name, from the moment the setting is on, on every kind of network and in every app's hour (ADR 0070, decision 5).
     */
    const val NOBODY = 9_999

    /** [choices] by UID; [left] the time left of an allowance by UID, at most [HOUR_MS]. */
    fun text(choices: Map<Int, InternetChoice>, left: Map<Int, Long>, phone: Phone): String = buildList {
        val chosen = choices.filterValues { it.cuts }.toSortedMap()
        val cut = if (phone.new && phone.named) (chosen + (NOBODY to InternetChoice.NONE)).toSortedMap() else chosen
        add("unnamed ${if (cut.isNotEmpty() && phone.named && !phone.unnamedLet) 1 else 0}")
        add("paced ${if (phone.paced) 1 else 0}")
        add("network ${phone.kind} ${phone.handle}")
        for ((uid, choice) in cut) add("cut $uid ${kinds(choice)} ${(left[uid] ?: 0).coerceIn(0, HOUR_MS)}")
    }.joinToString("\n")

    /** How long one tap allows an app, as [Allowances] holds it. */
    const val HOUR_MS = 60 * 60 * 1000L
}

/** The choices by the UIDs that Android has for their packages now, for [InternetHandover]: a pure function over the phone's answers. */
object InternetByUid {
    /**
     * [choices] and the ends of the hours in [allowed], by package, as the engine's text at [now]; [uidOf] the UID of a package installed, null for one
     * that is not, and [packagesOf] all packages of a UID. A UID is allowed for an hour only while each of its packages with a choice is.
     */
    fun text(
        choices: Map<String, InternetChoice>,
        allowed: Map<String, Long>,
        now: Long,
        phone: InternetHandover.Phone,
        uidOf: (String) -> Int?,
        packagesOf: (Int) -> List<String>,
    ): String {
        val uids = choices.keys.mapNotNullTo(sortedSetOf()) { uidOf(it) }
        val left = HashMap<Int, Long>()
        val cut = uids.associateWith { uid ->
            val those = packagesOf(uid).ifEmpty { choices.keys.filter { uidOf(it) == uid } }
            val chosen = those.filter { it in choices }
            val ends = chosen.map { name -> allowed[name]?.let { Allowances.left(it, now, InternetHandover.HOUR_MS) } ?: 0 }
            left[uid] = ends.minOrNull() ?: 0
            InternetChoices.together(those.map { choices[it] ?: InternetChoice.ALLOWED })
        }
        return InternetHandover.text(cut, left, phone)
    }

    /**
     * Which of the [installed] apps' UIDs the engine is told of as known, so that it asks nobody about them: all but that of an app with a choice which the
     * engine does not have under this UID ([handed], the UIDs of the choices it was handed). An app that is cut and was installed again since the choices were
     * read would else be known with no cut, until its own broadcast. [installed] is to be read before this is asked: who comes after it is in no list, and asked about.
     */
    fun known(installed: IntArray, choices: Set<String>, handed: Set<Int>, uidOf: (String) -> Int?): IntArray {
        val waiting = choices.mapNotNullTo(HashSet()) { uidOf(it) } - handed
        return if (waiting.isEmpty()) installed else installed.filter { it !in waiting }.toIntArray()
    }

    /** The UIDs that may go on while they show a notification too: where every package kept to its use has the switch on ([InternetChoices.together]). */
    fun shown(choices: Map<String, InternetChoice>, uidOf: (String) -> Int?, packagesOf: (Int) -> List<String>): Set<Int> =
        choices.keys.mapNotNullTo(sortedSetOf()) { uidOf(it) }.filterTo(sortedSetOf()) { uid ->
            val those = packagesOf(uid).ifEmpty { choices.keys.filter { uidOf(it) == uid } }
            InternetChoices.together(those.map { choices[it] ?: InternetChoice.ALLOWED }).whileShown
        }
}

/** What the engine refused, as [org.visadahyu.datapavan.network.Engine.nativeInternetTries] tells it: memory only, never kept. */
object InternetTries {
    /** The UID that stands for what has no name. */
    const val UNNAMED = -1

    /** By UID, lookups and connections together; that of what has no name is [UNNAMED]. A line that is not one is skipped. */
    fun parse(text: String): Map<Int, Long> = text.lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        val uid = parts[0].toUIntOrNull()?.toInt() ?: return@mapNotNull null
        val lookups = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        val connections = parts.getOrNull(2)?.toLongOrNull() ?: return@mapNotNull null
        (uid to lookups + connections).takeIf { parts.size == 3 }
    }.toMap()
}
