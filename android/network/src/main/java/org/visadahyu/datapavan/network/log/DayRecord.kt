package org.visadahyu.datapavan.network.log

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A record of the log's own on one of its days (ADR 0037, decision 1; ADR 0061, decision 4): the third kind of row under the same
 * day keys, beside the engine's [LogRecord]s and the sensor log's [SensorRecord]s, with a version of its own. Its first byte is
 * one that neither of those has ([MARK]), and each reader passes over the others' kinds. [bytes] writes it and [parse] reads it;
 * one fixture holds both (`day-records.hex` among the test resources). A record of a version, a code or a length this does not
 * know is not read, never read as another.
 *
 * The row says which local day it is of. It goes with that day, at a wipe, at retention "none" and under ADR 0047's profile, as
 * every row does.
 */
internal sealed interface DayRecord {
    /**
     * One whole hour of the day in which the network part ran and could tell the apps' states, added up; which hour is not said.
     * Six in a day make the day count where an app's days are compared.
     */
    data object Hour : DayRecord

    /** The apps, by their UIDs, that came back into the VPN on the day, having been left out of it. */
    data class Returned(val uids: Set<Int>) : DayRecord

    /**
     * What a day that is over adds up to, made from its records at the first look back at it, so that the next reads one row in
     * the place of all of them. It says less than the rows it stands beside.
     */
    data class Sums(
        /** The lists of trackers and companies that the kinds were told by, as a SHA-256 in hex: by others the sums are made anew. */
        val lists: String,
        /** How many [Hour]s the day has. */
        val hours: Int,
        /** The apps of its [Returned]. */
        val returned: Set<Int>,
        /** Each app that sent anything or had anything blocked, by its UID; null for the flows Android named no app for. */
        val apps: Map<Int?, App>,
    ) : DayRecord

    /** One app's day. */
    data class App(
        /** What it sent: [NUMBERS] numbers for each of the [State]s, in their order ([at]). */
        val sent: List<Long>,
        /** What it sent through the user's tool or a tunnel with the destination left out: it is in the totals, and in no kind. */
        val leftOut: Long = 0,
        /** The SDKs, by their Maven coordinates, whose connections tracker blocking refused. */
        val blocked: Set<String> = emptySet(),
        /**
         * What it may have sent in the background, or with no state told, to each kind, beside what it surely sent there: a DNS answer
         * alone named a tracker, no name was read in a tunnel, or a record from before version 9 of the engine's names trackers of a flow and
         * does not say whether the app itself gave them. Those bytes are in the totals.
         */
        val maybe: List<Long> = NOTHING,
    ) {
        /** What it sent in [state], in all (0) or to one kind of destination. */
        fun at(state: State, number: Int): Long = sent[state.ordinal * NUMBERS + number]
    }

    /** The app's state as it sent, in the order of its numbers; [NONE], where it was not told or says nothing of use. */
    enum class State { BACKGROUND, NONE, NOTIFICATION, IN_USE }

    /** The record as it is sealed. */
    fun bytes(): ByteArray = when (this) {
        Hour -> byteArrayOf(MARK, VERSION, HOUR)
        is Returned -> {
            require(uids.isNotEmpty())
            head(RETURNED, 4 + 4 * uids.size).also { put(it, uids) }.array()
        }
        is Sums -> {
            val names = apps.mapValues { (_, app) -> app.blocked.sorted().map { it.toByteArray(Charsets.UTF_8) } }
            val size = HASH + 4 + 4 + 4 * returned.size + 4 + apps.entries.sumOf { (uid, app) ->
                4 + 8 + 8 + 8 * numbers(app).count { it != 0L } + 4 + names.getValue(uid).sumOf { 1 + it.size }
            }
            val b = head(SUMS, size)
            require(lists.length == 2 * HASH && hours >= 0)
            b.put(lists.chunked(2).map { it.toInt(16).toByte() }.toByteArray()).putInt(hours)
            put(b, returned)
            b.putInt(apps.size)
            for ((uid, app) in apps.entries.sortedBy { it.key ?: NO_APP }) {
                require(uid == null || uid >= 0)
                val numbers = numbers(app)
                require(app.sent.size == ALL && app.maybe.size == NUMBERS && numbers.all { it >= 0 } && app.leftOut >= 0)
                b.putInt(uid ?: NO_APP).putLong(app.leftOut)
                b.putLong(numbers.withIndex().sumOf { (at, bytes) -> if (bytes == 0L) 0L else 1L shl at })
                for (bytes in numbers) if (bytes != 0L) b.putLong(bytes)
                b.putInt(app.blocked.size)
                for (name in names.getValue(uid)) {
                    require(name.size <= TEXT)
                    b.put(name.size.toByte()).put(name)
                }
            }
            check(!b.hasRemaining())
            b.array()
        }
    }

    companion object {
        /** What a record of this kind begins with; the engine's begin with their version, from 1 up, and a sensor's with [SensorRecord.MARK]. */
        const val MARK: Byte = 0x44
        const val VERSION: Byte = 1

        /**
         * The numbers of a state: in all, to each of the seven kinds of tracker, to trackers of the app's own company, and to what
         * is not on the list or had no name seen.
         */
        const val NUMBERS = 10

        /** All that an app sent, by its state. */
        val ALL = NUMBERS * State.entries.size

        /** No bytes to any kind. */
        val NOTHING = List(NUMBERS) { 0L }

        /** An app's numbers as they are written: those of each state, and behind them what it may have sent. */
        private fun numbers(app: App): List<Long> = app.sent + app.maybe

        private const val HOUR: Byte = 1
        private const val RETURNED: Byte = 2
        private const val SUMS: Byte = 3

        private const val HASH = 32
        private const val NO_APP = -1

        /** The longest text, by the byte that says how long, as in the engine's records. */
        private const val TEXT = 255

        /** Whether [bytes] are a record of this kind, of whatever version. */
        fun isOne(bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes[0] == MARK

        /** The record in [bytes], or null if it is not one this reads. */
        fun parse(bytes: ByteArray): DayRecord? = try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(b.get() == MARK && b.get() == VERSION)
            val record = when (b.get()) {
                HOUR -> Hour
                RETURNED -> Returned(uids(b).also { require(it.isNotEmpty()) })
                SUMS -> Sums(
                    lists = ByteArray(HASH).also { b.get(it) }.joinToString("") { "%02x".format(it) },
                    hours = b.int.also { require(it >= 0) },
                    returned = uids(b),
                    apps = LinkedHashMap<Int?, App>().also { apps ->
                        repeat(count(b)) {
                            val uid = b.int.also { require(it >= NO_APP) }.takeIf { it != NO_APP }
                            require(apps.put(uid, app(b)) == null)
                        }
                    },
                )
                else -> null
            }
            record.takeIf { !b.hasRemaining() }
        } catch (e: java.nio.BufferUnderflowException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

        private fun app(b: ByteBuffer): App {
            val leftOut = b.long
            val there = b.long
            require(leftOut >= 0 && there ushr (ALL + NUMBERS) == 0L)
            val numbers = List(ALL + NUMBERS) { at -> if (there and (1L shl at) == 0L) 0L else b.long.also { require(it > 0) } }
            val blocked = List(count(b)) { String(ByteArray(b.get().toInt() and 0xff).also { b.get(it) }, Charsets.UTF_8) }
            return App(numbers.take(ALL), leftOut, blocked.toSet().also { require(it.size == blocked.size) }, numbers.drop(ALL))
        }

        private fun head(kind: Byte, more: Int): ByteBuffer = ByteBuffer.allocate(3 + more).order(ByteOrder.LITTLE_ENDIAN).put(MARK).put(VERSION).put(kind)

        private fun put(b: ByteBuffer, uids: Set<Int>) {
            require(uids.all { it >= 0 })
            b.putInt(uids.size)
            uids.sorted().forEach(b::putInt)
        }

        private fun uids(b: ByteBuffer): Set<Int> = List(count(b)) { b.int }.let { uids -> uids.toSet().also { require(it.size == uids.size && it.all { uid -> uid >= 0 }) } }

        /** A count, refused where it says more than the bytes left could hold. */
        private fun count(b: ByteBuffer): Int = b.int.also { require(it in 0..b.remaining()) }
    }
}
