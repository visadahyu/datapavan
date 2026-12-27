package org.visadahyu.datapavan.network.activity

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.visadahyu.datapavan.network.log.DayRecord

/**
 * What the opt-in baseline keeps (ADR 0046, decision 4; ADR 0061, decision 4, amended on 2026-12-23), for a phone that keeps no log of 30
 * days, as pure functions of numbers. For each app **the most it sent in the background in one day,** in all and to each of the nine
 * kinds that are compared, in each of two stretches of 30 days that count, and what it sent today so far: ten numbers each, and no more.
 * For the phone, the dates of the stretches and of today, how many days were learned, in all and by kind, and whether today is one of them.
 * No time of day, no destination, no app's name, no day by day.
 *
 * Which days are marked is [SendMarks]' to say, with [SendMarks.Past.BASELINE]. What is here is how the numbers come about:
 * - **A stretch** ends with its thirtieth day that counts, and the one before it goes then. So one very large day is forgotten after 30
 *   to 60 such days, and "the most since" its first day stays true.
 * - **A day** joins its stretch when it is over, whether it counts or not. The day on which the baseline was turned on is not whole: it
 *   joins the most, and counts for nothing.
 * - **An app is held back** for seven calendar days from its installation, by Android's own date, which is read and not kept; and for
 *   seven days that count once it came back into the VPN: only how many of them are left is kept, and nothing after them. Its kinds are
 *   held so after a day on which its destinations were left out or a tracker was blocked in it. Which one is not kept, so that a tracker
 *   still blocked holds them too, unlike with the log ([Compared]).
 * - **Another list of trackers** starts the kinds that it tells otherwise anew, and always the joined one ([Kinds.Trackers.byPlace]).
 */
internal data class Baseline(
    val now: Stretch,
    val before: Stretch?,
    /** The local day under way, as days since 1970, and whether it counts already. */
    val today: Long,
    val counts: Boolean,
    /** What each app sent in the background today, by its UID: ten numbers, by [SendMarks]' places. */
    val sent: Map<Int, List<Long>>,
    /** Each kind's learning, by its place less one. */
    val kinds: List<Kind>,
    /** The apps held back, or their kinds. */
    val held: Map<Int, Held>,
) {
    /** One stretch: its first day, how many of its days that are over count, and each app's most in a day. */
    data class Stretch(val first: Long, val counted: Int, val most: Map<Int, List<Long>>)

    /** Since when a kind's numbers hold, on how many days that count, at most as many as a comparison needs, and the [list] they were told by. */
    data class Kind(val list: Long, val first: Long, val learned: Int)

    /** How many days that count are left before an app is compared at all, and before its kinds are; [TODAY] where today itself holds them. */
    data class Held(val all: Int, val kinds: Int)

    /** What this process saw of one day and the baseline does not hold: [Baseline] is made of it in [with]. */
    class Seen(val day: Long, var counts: Boolean = false, val apps: MutableMap<Int, App> = HashMap()) {
        class App(
            /** Sent in the background, and with no state told. */
            var background: List<Long> = NOTHING,
            var noState: List<Long> = NOTHING,
            /** Sent through the user's tool or a tunnel, the destination left out. */
            var leftOut: Long = 0,
            var blocked: Boolean = false,
            var returned: Boolean = false,
        )

        fun app(uid: Int): App = apps.getOrPut(uid) { App() }

        /** Takes what a batch of the log's records adds up to for the day ([DayCounter]). */
        fun take(uid: Int, of: DayRecord.App) {
            val (background, noState) = listOf(DayRecord.State.BACKGROUND, DayRecord.State.NONE).map { state -> List(SendMarks.NUMBERS) { of.at(state, it) } }
            if (background.at(SendMarks.TOTAL) == 0L && noState.at(SendMarks.TOTAL) == 0L && of.leftOut == 0L && of.blocked.isEmpty()) return
            val app = app(uid)
            app.background = app.background.plus(background, Long::plus)
            app.noState = app.noState.plus(noState, Long::plus)
            app.leftOut += of.leftOut
            app.blocked = app.blocked || of.blocked.isNotEmpty()
        }
    }

    /** The first day whose most is held. */
    val first: Long get() = before?.first ?: now.first

    /** How many days that count were learned from, today not among them. */
    val learned: Int get() = now.counted + (before?.counted ?: 0)

    /**
     * The baseline with what was [seen] since it was written, on the local day [clock] and by the [lists] of now, where one was read.
     * What was seen of a day that is over already joins the most as it is. A clock that went back by a day, as on a journey, changes no
     * day; by more than one, the day under way ends as it is, and another begins. [ends] is told of each day that ends, with all it had,
     * before it joins the most.
     */
    fun with(seen: Collection<Seen>, clock: Long, lists: List<Long>?, ends: (Baseline) -> Unit = {}): Baseline {
        val days = seen.associateBy { it.day }
        var of = this
        if (clock < of.today - 1) of = of.over(days[of.today], counting = false).copy(today = clock).notAfter(clock)
        for (day in seen.sortedBy { it.day }) {
            if (day.day < of.today || day.day > maxOf(clock, of.today)) {
                of = of.late(day)
                continue
            }
            if (day.day > of.today) of = of.also(ends).over(days[of.today]).copy(today = day.day)
            of = of.plus(day)
        }
        if (clock > of.today) of = of.also(ends).over(days[of.today]).copy(today = clock)
        return if (lists == null) of else of.relisted(lists)
    }

    /** Without the apps that are [gone]. */
    fun without(gone: (Int) -> Boolean): Baseline {
        fun <V> Map<Int, V>.left() = filterKeys { !gone(it) }
        return copy(now = now.copy(most = now.most.left()), before = before?.let { it.copy(most = it.most.left()) }, sent = sent.left(), held = held.left())
    }

    /** Every app that the baseline holds anything of. */
    val apps: Set<Int> get() = now.most.keys + before?.most?.keys.orEmpty() + sent.keys + held.keys

    /** Adds to today what was seen of it. */
    private fun plus(day: Seen): Baseline {
        val more = day.apps.filterValues { it.background.any { bytes -> bytes > 0 } }
        val holds = day.apps.mapNotNull { (uid, app) ->
            val was = held[uid] ?: Held(0, 0)
            // Less than a first send to a tracker can hide none (the build's audit of 2026-12-27, M8).
            val kinds = if (app.blocked || app.leftOut >= SendMarks.FIRST_TRACKER) TODAY else was.kinds
            (uid to Held(if (app.returned) SendMarks.DAYS_HELD else was.all, kinds)).takeIf { it.second != was }
        }
        return copy(
            counts = counts || day.counts,
            sent = sent + more.mapValues { (uid, app) -> sent[uid].orEmpty().plus(app.background, Long::plus) },
            held = held + holds,
        )
    }

    /** Today is over, and [seen] is what this process saw of it with no state: it can have been sent in the background, and joins the most with the rest. */
    private fun over(seen: Seen?, counting: Boolean = true): Baseline {
        val most = HashMap(now.most)
        for (uid in sent.keys + seen?.apps?.keys.orEmpty()) {
            val day = sent[uid].orEmpty().plus(seen?.apps?.get(uid)?.noState.orEmpty(), Long::plus)
            if (day.any { it > 0 }) most[uid] = most[uid].orEmpty().plus(day, Math::max)
        }
        // The day on which the learning began was not whole.
        val counted = counts && counting && today >= now.first
        val stretch = Stretch(now.first, now.counted + if (counted) 1 else 0, most)
        val ends = stretch.counted >= SendMarks.STRETCH_DAYS
        val left = if (counted) 1 else 0
        return copy(
            now = if (ends) Stretch(today + 1, 0, emptyMap()) else stretch,
            before = if (ends) stretch else before,
            counts = false,
            sent = emptyMap(),
            kinds = kinds.map { if (counted && today >= it.first) it.copy(learned = minOf(it.learned + 1, SendMarks.DAYS_TO_COMPARE)) else it },
            held = held.mapValues { (_, it) -> Held(maxOf(it.all - left, 0), if (it.kinds == TODAY) SendMarks.DAYS_HELD else maxOf(it.kinds - left, 0)) }
                .filterValues { it.all > 0 || it.kinds > 0 },
        )
    }

    /** Joins what came of a day that is over to the most of its stretch, as it is: what the day had before is known no more. */
    private fun late(day: Seen): Baseline {
        fun Stretch.joined(): Stretch = copy(
            most = most + day.apps.mapValues { (uid, app) -> most[uid].orEmpty().plus(app.background.plus(app.noState, Long::plus), Math::max) }.filterValues { it.any { bytes -> bytes > 0 } },
        )
        return if (before != null && day.day < now.first) copy(before = before.joined()) else copy(now = now.joined())
    }

    /** By other lists the numbers of the kinds that they change go, for every app, and those begin to be learned anew with tomorrow, today not being whole. */
    private fun relisted(lists: List<Long>): Baseline {
        val changed = kinds.indices.filter { kinds[it].list != lists[it] }.toSet()
        if (changed.isEmpty()) return this
        fun Map<Int, List<Long>>.kept() = mapValues { (_, numbers) -> numbers.mapIndexed { place, bytes -> if (place - 1 in changed) 0L else bytes } }.filterValues { it.any { bytes -> bytes > 0 } }
        return copy(
            now = now.copy(most = now.most.kept()),
            before = before?.let { it.copy(most = it.most.kept()) },
            sent = sent.kept(),
            kinds = kinds.mapIndexed { at, kind -> if (at in changed) Kind(lists[at], today + 1, 0) else kind },
        )
    }

    /** No date is after [day], once the clock was set back. */
    private fun notAfter(day: Long): Baseline = copy(
        now = now.copy(first = minOf(now.first, day)), before = before?.let { it.copy(first = minOf(it.first, day)) }, kinds = kinds.map { it.copy(first = minOf(it.first, day)) },
    )

    /**
     * Today of an app beside its most, as [Compared] says it of the log's days, marked by [values]. The numbers that cannot be compared
     * have no day in [Compared.since].
     */
    fun compared(app: Compared.App, values: SendMarks.Values = SendMarks.S1): Compared {
        val day = sent[app.uid].orEmpty()
        val most = before?.most?.get(app.uid).orEmpty().plus(now.most[app.uid].orEmpty(), Math::max)
        val hold = held[app.uid] ?: Held(0, 0)
        // Android's own date, in days of the calendar.
        val installed = app.installed?.let { today - it }?.takeIf { it < SendMarks.DAYS_HELD }
        val own = minOf(learned, SendMarks.DAYS_HELD - hold.all, installed?.coerceAtLeast(0)?.toInt() ?: learned)
        val all = own >= SendMarks.DAYS_TO_COMPARE
        val byKind = List(SendMarks.NUMBERS) { place -> all && (place == SendMarks.TOTAL || hold.kinds == 0 && kinds[place - 1].learned >= SendMarks.DAYS_TO_COMPARE) }
        val held = when {
            !counts || app.carries || !all -> SendMarks.ALL_HELD
            else -> byKind.withIndex().filterNot { it.value }.sumOf { 1 shl it.index }
        }
        val beside = List(SendMarks.NUMBERS) { Compared.Beside(sent = day.at(it), background = most.at(it), most = most.at(it)) }
        return Compared(
            day = today,
            over = false,
            beside = beside,
            marks = SendMarks.judge(LongArray(SendMarks.NUMBERS) { day.at(it) }, LongArray(SendMarks.NUMBERS) { most.at(it) }, held, values),
            counted = learned,
            own = own,
            ownKinds = if (hold.kinds > 0) 0 else own,
            counts = counts,
            others = today > first,
            leftOut = hold.kinds > 0,
            unblocked = false,
            blocked = false,
            unnamed = false,
            carries = app.carries,
            updated = app.updated?.takeIf { today - it in 0..SendMarks.DAYS_HELD },
            since = List(SendMarks.NUMBERS) { place -> (if (place == SendMarks.TOTAL) first else maxOf(first, kinds[place - 1].first)).takeIf { byKind[place] } },
            relisted = kinds.filter { learned >= SendMarks.DAYS_TO_COMPARE && it.learned < SendMarks.DAYS_TO_COMPARE }.maxOfOrNull { it.first - 1 },
        )
    }

    /** The apps marked today by [values], each beside its most; [app] is asked only of those that sent anything in the background. */
    fun marked(app: (Int) -> Compared.App, values: SendMarks.Values = SendMarks.S1): Map<Int, Compared> =
        if (!counts) emptyMap() else sent.filterValues { it.at(SendMarks.TOTAL) > 0 }.mapValues { (uid, _) -> compared(app(uid), values) }.filterValues { it.marks != 0 }

    /** The baseline as it is sealed: [parse] reads it, and one fixture holds both (`baseline.hex` among the test resources). */
    fun bytes(): ByteArray {
        val all = apps.sorted()
        fun numbers(uid: Int) = listOf(sent[uid], now.most[uid], before?.most?.get(uid)).flatMap { of -> List(SendMarks.NUMBERS) { of.orEmpty().at(it) } }
        val size = 1 + 8 + 1 + STRETCH + 1 + (if (before == null) 0 else STRETCH) + KIND * kinds.size + 4 + all.sumOf { uid -> 4 + 2 + 4 + 8 * numbers(uid).count { it != 0L } }
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).put(VERSION).putLong(today).put(byteOf(counts))
        fun put(stretch: Stretch) = b.putLong(stretch.first).put(stretch.counted.toByte())
        put(now)
        b.put(byteOf(before != null))
        before?.let(::put)
        for (kind in kinds) b.putLong(kind.list).putLong(kind.first).put(kind.learned.toByte())
        b.putInt(all.size)
        for (uid in all) {
            val numbers = numbers(uid)
            require(uid >= 0 && numbers.all { it >= 0 })
            val hold = held[uid] ?: Held(0, 0)
            b.putInt(uid).put(hold.all.toByte()).put(hold.kinds.toByte())
            b.putInt(numbers.withIndex().sumOf { (at, bytes) -> if (bytes == 0L) 0 else 1 shl at })
            for (bytes in numbers) if (bytes != 0L) b.putLong(bytes)
        }
        check(!b.hasRemaining())
        return b.array()
    }

    companion object {
        const val VERSION: Byte = 1

        /** In [Held.kinds]: today itself holds them, and seven days more. */
        const val TODAY = SendMarks.DAYS_HELD + 1

        /** The kinds that are compared, the places of [SendMarks] but the first. */
        const val KINDS = SendMarks.NUMBERS - 1

        private const val STRETCH = 9
        private const val KIND = 17

        val NOTHING = List(SendMarks.NUMBERS) { 0L }

        /** The first day of a baseline, turned on in the middle of [today]: the learning begins with the day after it. */
        fun begin(today: Long, lists: List<Long>): Baseline =
            Baseline(Stretch(today + 1, 0, emptyMap()), null, today, false, emptyMap(), lists.map { Kind(it, today + 1, 0) }, emptyMap())

        private fun byteOf(yes: Boolean): Byte = if (yes) 1 else 0

        private fun List<Long>.at(place: Int): Long = getOrElse(place) { 0L }

        /** Two times ten numbers, or none for either, put together one by one. */
        private fun List<Long>.plus(other: List<Long>, by: (Long, Long) -> Long): List<Long> = List(SendMarks.NUMBERS) { by(at(it), other.at(it)) }

        /** What [bytes] hold, or null where they are none that this reads. */
        fun parse(bytes: ByteArray): Baseline? = try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(b.get() == VERSION)
            val today = b.long
            fun flag(): Boolean = b.get().toInt().also { require(it in 0..1) } == 1
            fun within(most: Int): Int = b.get().toInt().also { require(it in 0..most) }
            val counts = flag()
            fun stretch() = Stretch(b.long, within(SendMarks.STRETCH_DAYS), emptyMap())
            val now = stretch()
            val before = if (flag()) stretch() else null
            val kinds = List(KINDS) { Kind(b.long, b.long, within(SendMarks.DAYS_TO_COMPARE)) }
            val numbers = List(3) { LinkedHashMap<Int, List<Long>>() }
            val held = LinkedHashMap<Int, Held>()
            repeat(b.int.also { require(it in 0..b.remaining()) }) {
                val uid = b.int.also { uid -> require(uid >= 0 && uid !in held && numbers.none { uid in it }) }
                Held(within(SendMarks.DAYS_HELD), within(TODAY)).takeIf { it.all > 0 || it.kinds > 0 }?.let { held[uid] = it }
                val there = b.int.also { require(it ushr (3 * SendMarks.NUMBERS) == 0) }
                val all = List(3 * SendMarks.NUMBERS) { at -> if (there and (1 shl at) == 0) 0L else b.long.also { require(it > 0) } }
                all.chunked(SendMarks.NUMBERS).forEachIndexed { of, ten -> if (ten.any { it > 0 }) numbers[of][uid] = ten }
            }
            require(!b.hasRemaining() && (before != null || numbers[2].isEmpty()))
            Baseline(now.copy(most = numbers[1]), before?.copy(most = numbers[2]), today, counts, numbers[0], kinds, held)
        } catch (e: BufferUnderflowException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
