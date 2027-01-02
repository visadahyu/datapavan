package org.visadahyu.datapavan.network.activity

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.InetAddress
import java.util.Locale
import org.visadahyu.datapavan.network.log.LogRecord

/**
 * What apps tried in the last ten minutes and that "Now" cannot show, since no byte of theirs passed: the connections that never opened, and those that Datapavan itself
 * refused (ADR 0073, decision 10). For each, its app, its place, its way and its minute, beside what "Now" holds and for the page "This app does not work" alone.
 *
 * They come with the records that the engine makes for the connection log, whatever the log keeps, none among it. A record comes late: the one of a server that said
 * nothing a minute after the try and up to some 35 seconds more, so that it can come after a clear. One that began before the clear is dropped.
 *
 * **In memory alone,** ten minutes at most, no more than [PER_APP] for one app and [ALL] together. Past a bound the oldest gives way, and [Held.more] says of which app
 * that was, so that the page gives no number that would be too small. All of it goes as the tunnel stops ([end]), with the live view ([forget]), and as the phone's
 * clock is set, since the minutes are that clock's; [Held.lost] then says so for the ten minutes after, in which the live view beside it still has what was there before.
 *
 * One for the process ([current]), over an engine set up again.
 */
internal class TriedPlaces(
    /** The phone's clock, and the time since it started, sleep counted, which nobody sets. */
    private val wall: () -> Long,
    private val elapsed: () -> Long,
    /** Runs a task after so many milliseconds; wakes no phone. */
    private val later: (Long, () -> Unit) -> Unit,
) {
    enum class How {
        /** The connection never opened: refused, no answer, or no road to it. The record does not tell which for sure. */
        UNANSWERED,

        /** The same of datagrams, of which not every one expects an answer. */
        DATAGRAM,

        /** Datapavan refused it: the user limited the app's internet. */
        LIMITED,

        /** Datapavan refused it: a tracker. */
        BLOCKED,
    }

    /** One place that [uid] tried, null where its destination is not kept, by its way as the log codes it, and when last; [local], where it is on the user's own network. */
    data class Tried(val uid: Int, val place: String?, val how: How, val via: Int, val tunnel: Long, val minute: Long, val local: Boolean = false)

    /**
     * What is held now: [since] when it is watched, by the phone's clock, and for an app that came back into the VPN since, [back], from when;
     * the apps of which [more] was tried than is held; and whether tries of the window are [lost] since the phone's clock was set.
     */
    data class Held(val since: Long, val back: Map<Int, Long>, val tried: List<Tried>, val more: Set<Int>, val lost: Boolean = false)

    private data class Key(val uid: Int, val place: String?, val how: How, val via: Int, val tunnel: Long, val local: Boolean)

    /** Each with the minute of its last try; in the order of their coming, so that the first is the one to give way. */
    private val tried = LinkedHashMap<Key, Long>()

    /** The apps of which one gave way, with its minute. */
    private val more = HashMap<Int, Long>()

    /** When an app came back into the VPN, by [elapsed]. */
    private val back = HashMap<Int, Long>()

    /** From when on it is watched, by [elapsed]; null while no tunnel runs. And when the phone's clock was last set, by [elapsed]. */
    private var began: Long? = null
    private var setAt: Long? = null

    /** By the phone's clock: what began before it is of before a clear, or of the clock that was set. */
    private var from = 0L

    /** The two clocks as they were read last. */
    private var lastWall = 0L
    private var lastElapsed = 0L

    /** Whether a look at what is too old waits already. */
    private var waits = false

    /** The tunnel runs from now on. */
    @Synchronized
    fun begin() = anew(wall(), elapsed())

    /** Everything goes, and it is watched from now on, where it is at all: with the live view, whose clear it is. */
    @Synchronized
    fun forget() {
        if (began != null) anew(wall(), elapsed())
    }

    /** The tunnel stopped, with the engine's last batch. */
    @Synchronized
    fun end() {
        clear()
        began = null
    }

    /** All goes, and it is watched from now on. */
    private fun anew(now: Long, up: Long) {
        clear()
        began = up
        from = now
        lastWall = now
        lastElapsed = up
    }

    private fun clear() {
        tried.clear()
        more.clear()
        back.clear()
        setAt = null
    }

    /** The apps [uids], which the user had left out, came back into the VPN. */
    @Synchronized
    fun returned(uids: Collection<Int>) {
        if (began != null) for (uid in uids) back[uid] = elapsed()
    }

    /** Takes a batch of the log's records, as the engine makes it. Any thread. */
    fun take(batch: ByteArray) = take(LogRecord.batch(batch).map { it.first })

    @Synchronized
    internal fun take(records: List<LogRecord>) {
        val now = look() ?: return
        for (record in records) {
            val uid = record.uid ?: continue
            val how = (record as? LogRecord.Segment)?.let(::howOf) ?: continue
            // Of before the last clear, or of a clock that was set since.
            if (record.start < from || record.start >= now + ReadingRules.SET_BACK_MS) continue
            val place = placeOf(record.name, record.namedBy, record.dnsName, record.address)
            hold(Key(uid, place, how, record.via, record.tunnel, place != null && ProxyFacts.isLocal(record.address)), record.start / MINUTE_MS)
        }
        tidy(now)
    }

    private fun hold(key: Key, minute: Long) {
        // The last in the order from now on; a record of before the one held does not take its minute back.
        val at = maxOf(minute, tried.remove(key) ?: minute)
        if (tried.keys.count { it.uid == key.uid } >= PER_APP) giveWay { it.uid == key.uid } else if (tried.size >= ALL) giveWay { true }
        tried[key] = at
    }

    private fun giveWay(of: (Key) -> Boolean) {
        val gone = tried.keys.first(of)
        val minute = tried.remove(gone) ?: return
        more[gone.uid] = maxOf(minute, more[gone.uid] ?: minute)
    }

    /** What is held now, null while no tunnel runs. */
    @Synchronized
    fun held(): Held? {
        val now = look() ?: return null
        tidy(now)
        val up = elapsed()
        return Held(
            since = now - (up - checkNotNull(began)), back = back.mapValues { (_, at) -> now - (up - at) },
            tried = tried.map { (key, minute) -> Tried(key.uid, key.place, key.how, key.via, key.tunnel, minute, key.local) }, more = more.keys.toSet(),
            lost = setAt?.let { up - it < MINUTES * MINUTE_MS } == true,
        )
    }

    /** Looks at the clocks: where the phone's was set, the tries go, and since when it is watched stays. The phone's time; null while no tunnel runs. */
    @Synchronized
    fun look(): Long? {
        if (began == null) return null
        val now = wall()
        val up = elapsed()
        if (ReadingRules.step(lastWall, lastElapsed, now, up) != 0L) {
            tried.clear()
            more.clear()
            setAt = up
            from = now
        }
        lastWall = now
        lastElapsed = up
        return now
    }

    /** What is older than the window goes, and is looked for again once the next one is. */
    private fun tidy(now: Long) {
        val first = firstMinute(now)
        tried.values.removeIf { it < first }
        more.values.removeIf { it < first }
        back.values.removeIf { elapsed() - it >= MINUTES * MINUTE_MS }
        val next = (tried.values + more.values).minOrNull() ?: return
        if (waits) return
        waits = true
        later((next + MINUTES) * MINUTE_MS - now) {
            synchronized(this) {
                waits = false
                look()?.let(::tidy)
            }
        }
    }

    companion object {
        /** The window, as "Now" has it: this minute and the nine before it. */
        const val MINUTES = 10L
        const val MINUTE_MS = 60_000L

        /** As the engine bounds the places of its live view. */
        const val PER_APP = 128
        const val ALL = 2_048

        /** The first minute of the window at [now], of the phone's clock since 1970. */
        fun firstMinute(now: Long): Long = now / MINUTE_MS - (MINUTES - 1)

        /** Where a name is that of the organisation behind an address ([LogRecord.Segment.namedBy]), and names no host. */
        private const val BY_ORGANISATION = 3
        private const val TCP = 6

        /** What a record says of a try that nothing came back from; null for one that opened, of which "Now" has what passed. */
        private fun howOf(record: LogRecord.Segment): How? = when {
            record.cut -> How.LIMITED
            record.blocked -> How.BLOCKED
            record.outcome == 0 || record.down > 0 -> null
            record.protocol == TCP -> How.UNANSWERED
            else -> How.DATAGRAM
        }

        /**
         * A place, by which a try and what "Now" shows are told to be one: its name, however it was learned, and the address only where it has none. Null where the
         * destination is not kept.
         */
        fun placeOf(name: String, namedBy: Int, dnsName: String, address: InetAddress): String? {
            val named = name.takeIf { namedBy != BY_ORGANISATION && it.isNotEmpty() } ?: dnsName
            return if (named.isNotEmpty()) named.removeSuffix(".").lowercase(Locale.ROOT) else address.takeIf { !it.isAnyLocalAddress }?.hostAddress
        }

        /** The process's own. */
        val current = TriedPlaces(System::currentTimeMillis, SystemClock::elapsedRealtime) { ms, task -> Handler(Looper.getMainLooper()).postDelayed(task, ms) }
    }
}
