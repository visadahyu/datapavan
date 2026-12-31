package org.visadahyu.datapavan.network.activity

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.DayRecord.State
import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * The last seven days that are over (ADR 0069), as a pure function of the days' sums that the log keeps: what Datapavan could see of them, what is new
 * by the marks that an app's page shows, and what each app sent while it was not in use. It holds no order by number, and no app's name.
 */
internal data class Week(
    /** The first of the seven days, as days since 1970. */
    val first: Long,
    /** For how many whole hours the network part ran and could tell the apps' states, at least; and how many hours the days have. */
    val hours: Int,
    val of: Int,
    /** The days marked, the newest first ([Compared.markedOn]). */
    val marked: List<Mark>,
    /** The apps installed in these days that sent anything while not on the screen, or while it could not be told, tools among them. */
    val installed: List<New>,
    /** The apps that sent anything while not in use; the browsers among them apart, since what they send is what the websites ask for. */
    val apps: List<Sent>,
    val browsers: List<Sent>,
    /** The apps that carry others' traffic and sent anything, of whom nothing more is said. */
    val tools: Set<Int>,
    /** The apps of which some destinations were left out of the log. */
    val notKept: Set<Int>,
    /** How many more apps sent anything and stand nowhere here. */
    val more: Int,
    /** What was sent for which Android named no app, and what apps sent while it could not be told whether they were in use. */
    val unnamed: Long,
    val noState: Long,
) {
    /** An app marked on a [day]. */
    data class Mark(val uid: Int, val day: Long)

    /** An app installed on a [day], what is said of it here where it does not stand among those below ([why]), and the [last] day on which it sent anything. */
    data class New(val uid: Int, val day: Long, val why: Int?, val last: Long)

    /** What an app sent in one state: in all, on how many days, and to which kinds of destination, each by its place ([SendMarks]) and its number of days. */
    data class In(val bytes: Long, val days: Int, val kinds: List<Pair<Int, Int>>)

    /** An app that sent while not in use. */
    data class Sent(
        val uid: Int,
        val background: In?,
        val notification: In?,
        /** The kinds of tracker that it may have sent to besides, in the background or with no state told, by no name that says it for certain. */
        val may: List<Int>,
        /** Whether these are all there are but those that are sure: then its connections named none, and no kind is told by itself. */
        val mayAny: Boolean,
        val blocked: Boolean,
        val leftOut: Boolean,
        /** The day of its last update, where that is one of the seven. */
        val updated: Long?,
        /** The last of the days on which it sent while not in use, or anything: the one its page opens at. */
        val last: Long,
    )

    companion object {
        const val DAYS = 7

        /** The hours that the seven days before [today] have in [zone]: one more or less than 168 where its clocks change. */
        fun hoursOf(today: Long, zone: ZoneId): Int {
            fun start(day: Long) = LocalDate.ofEpochDay(day).atStartOfDay(zone)
            return ChronoUnit.HOURS.between(start(today - DAYS), start(today)).toInt()
        }

        /** The seven days before [today], by the [days] kept, which have [of] hours; [app] is what the phone knows of a UID, and [browses] whether it is a browser. */
        fun of(today: Long, days: Map<Long, HeldDay>, of: Int, app: (Int) -> Compared.App, browses: (Int) -> Boolean): Week {
            val week = (today - DAYS until today).mapNotNull(days::get)
            val phones = HashMap<Int, Compared.App>()
            fun phone(uid: Int) = phones.getOrPut(uid) { app(uid) }
            // Records older than the installation are another app's, which held the number.
            val by = week.flatMap { it.apps.keys }.filterNotNull().distinct().associateWith { uid ->
                val from = phone(ProxyChoice.appOf(uid)).installed ?: Long.MIN_VALUE
                week.filter { it.day >= from }.mapNotNull { day -> day.apps[uid]?.let { day.day to it } }
            }.filterValues { there -> there.any { (_, sent) -> State.entries.any { sent.at(it, SendMarks.TOTAL) > 0 } } }

            fun sent(uid: Int, there: List<Pair<Long, HeldDay.App>>): Sent {
                fun state(state: State): In? {
                    val on = there.filter { (_, sent) -> sent.at(state, SendMarks.TOTAL) > 0 }
                    if (on.isEmpty()) return null
                    val kinds = (SendMarks.FIRST_KIND until SendMarks.NUMBERS).map { place -> place to on.count { (_, sent) -> sent.at(state, place) > 0 } }
                    return In(on.sumOf { (_, sent) -> sent.at(state, SendMarks.TOTAL) }, on.size, kinds.filter { it.second > 0 })
                }
                val (background, notification) = state(State.BACKGROUND) to state(State.NOTIFICATION)
                val sure = listOfNotNull(background, notification).flatMap { it.kinds }.map { it.first }.toSet()
                fun any(sent: HeldDay.App, states: List<State>) = states.any { sent.at(it, SendMarks.TOTAL) > 0 }
                val left = (SendMarks.FIRST_KIND until SendMarks.OFF_LIST).filter { it !in sure }
                val may = left.filter { place -> there.any { (_, sent) -> sent.maybe(place) > 0 } }
                return Sent(
                    uid, background, notification,
                    may = may,
                    mayAny = may.size > 1 && may == left,
                    blocked = there.any { (_, sent) -> sent.blocked.isNotEmpty() },
                    leftOut = there.any { (_, sent) -> sent.leftOut > 0 },
                    updated = phone(uid).updated?.takeIf { it >= today - DAYS },
                    last = (there.filter { (_, sent) -> any(sent, UNUSED) }.ifEmpty { there.filter { (_, sent) -> any(sent, State.entries) } }).maxOf { it.first },
                )
            }

            val tools = by.keys.filterTo(HashSet()) { phone(it).carries }
            val sent = (by - tools).map { (uid, there) -> sent(uid, there) }
            val unused = sent.filter { it.background != null || it.notification != null }
            val (browsers, apps) = unused.partition { browses(it.uid) }
            // What an app's SDK Runtime sent is the app's, under a number of its own.
            val installed = by.keys.map(ProxyChoice::appOf).distinct().mapNotNull { uid ->
                val on = phone(uid).installed?.takeIf { it >= today - DAYS } ?: return@mapNotNull null
                val there = by.filterKeys { ProxyChoice.appOf(it) == uid }.values.flatten()
                val away = there.filter { (_, of) -> (UNUSED + State.NONE).any { of.at(it, SendMarks.TOTAL) > 0 } }
                val why = if (uid in tools) R.string.past_tool else R.string.week_no_state_only.takeIf { unused.none { it.uid == uid } }
                away.maxOfOrNull { it.first }?.let { New(uid, on, why, it) }
            }
            val told = unused.map { it.uid }.toSet() + installed.map { it.uid } + tools
            return Week(
                first = today - DAYS,
                hours = minOf(week.sumOf { it.hours }, of),
                of = of,
                marked = week.sortedByDescending { it.day }.flatMap { day -> Compared.markedOn(day.day, today, days, SendMarks.S1, ::phone).map { Mark(it, day.day) } },
                installed = installed,
                apps = apps,
                browsers = browsers,
                tools = tools,
                notKept = sent.filter { it.leftOut }.mapTo(HashSet()) { it.uid },
                more = sent.map { ProxyChoice.appOf(it.uid) }.distinct().count { it !in told },
                unnamed = week.sumOf { day -> day.apps[null]?.let { app -> State.entries.sumOf { app.at(it, SendMarks.TOTAL) } } ?: 0 },
                noState = (by - tools).values.sumOf { there -> there.sumOf { (_, of) -> of.at(State.NONE, SendMarks.TOTAL) } },
            )
        }

        private val UNUSED = listOf(State.BACKGROUND, State.NOTIFICATION)
    }
}

/** What the page of the last seven days has to show ([PastReader.week]). */
internal sealed interface WeekView {
    data object Reading : WeekView

    /** There is no week, and [why]; where the log keeps too few days, the page leads to that choice ([log]). */
    data class Not(val why: Int, val log: Boolean = false) : WeekView

    /** The week, the names of the apps that are outside the VPN now, and whether it is [off]. */
    data class Read(val week: Week, val outside: List<String>, val off: Boolean = false) : WeekView
}

/** One line of the week: its [words], for a [number] of days or by themselves, with a [size], the words of a [kind] of destination, or a [date] in them. */
internal data class WeekSay(val words: Int, val number: Int? = null, val size: Long? = null, val kind: Int? = null, val date: Long? = null)

/** The week's lines, as pure functions that the JVM tests hold. */
internal object WeekRows {
    /** How many apps stand there before "Show all". */
    const val FIRST = 5

    /** The kinds of destination in words, by [SendMarks]' places from the first kind on. */
    private val KINDS = listOf(
        R.string.week_kind_analytics, R.string.week_kind_advertising, R.string.week_kind_profiling, R.string.week_kind_identification, R.string.week_kind_location,
        R.string.week_kind_crash, R.string.week_kind_open, R.string.week_kind_same_company, R.string.week_kind_off,
    )

    fun kind(place: Int): Int = KINDS[place - SendMarks.FIRST_KIND]

    /** What is said of one app: each state by itself, with its bytes as a whole and its kinds by their days, since the bytes of kinds do not add up. */
    fun says(of: Week.Sent): List<WeekSay> = buildList {
        fun state(sent: Week.In?, words: Int) {
            if (sent == null) return
            add(WeekSay(words, sent.days, sent.bytes))
            for ((place, days) in sent.kinds) add(WeekSay(R.plurals.week_to, days, kind = kind(place)))
        }
        state(of.background, R.plurals.week_background)
        state(of.notification, R.plurals.week_notification)
        if (of.mayAny) add(WeekSay(R.string.week_may_any)) else for (place in of.may) add(WeekSay(R.string.week_may, kind = kind(place)))
        if (of.leftOut) add(WeekSay(R.string.week_left_out))
        if (of.blocked) add(WeekSay(R.string.week_blocked))
        of.updated?.let { add(WeekSay(R.string.past_updated, date = it)) }
    }

    /** What stands over the apps: that there are none only where that was seen, and never as if those named apart had sent nothing. */
    fun over(week: Week): Int = when {
        week.apps.isNotEmpty() -> R.string.week_unused_order
        week.hours == 0 -> R.string.week_unused_unknown
        week.browsers.isNotEmpty() || week.tools.isNotEmpty() -> R.string.week_unused_apart
        else -> R.string.week_unused_none
    }

    /** Whether an app of the page sent while its notification could show: what that means is said only then. */
    fun notified(week: Week): Boolean = (week.apps + week.browsers).any { it.notification != null }

    /** In the order of the alphabet, and of nothing else. */
    fun <T> sorted(of: Collection<T>, uid: (T) -> Int, name: (Int) -> String): List<T> =
        of.sortedWith(compareBy<T, String>(java.text.Collator.getInstance()) { name(uid(it)) }.thenBy { uid(it) })
}
